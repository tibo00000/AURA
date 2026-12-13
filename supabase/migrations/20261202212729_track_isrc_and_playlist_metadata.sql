-- Additive ISRC storage and target metadata. No catalogue merge or audio mutation.
BEGIN;
DO $precondition$
BEGIN
 IF (SELECT md5(replace(prosrc,E'\r\n',E'\n')) FROM pg_proc
     WHERE oid='public.aura_commit_playlist_refresh(text,uuid,bigint,jsonb,jsonb,jsonb)'::regprocedure)
     NOT IN ('b6e5b9c5a49704b2ea7e1d6f94b4ca58','76b71aba8722aa55b85c75470da7cd46') THEN
   RAISE EXCEPTION 'Playlist refresh definition changed; review before replacing';
 END IF;
END
$precondition$;

ALTER TABLE public.tracks ADD COLUMN IF NOT EXISTS isrc text;
CREATE INDEX IF NOT EXISTS idx_tracks_isrc ON public.tracks(isrc);
DO $constraint$
BEGIN
 IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.tracks'::regclass AND conname='tracks_isrc_format') THEN
  ALTER TABLE public.tracks ADD CONSTRAINT tracks_isrc_format CHECK (isrc IS NULL OR (length(isrc)=12 AND isrc ~ '^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$'));
 END IF;
END
$constraint$;

CREATE OR REPLACE FUNCTION public.aura_normalize_isrc(value text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE SECURITY INVOKER SET search_path=''
AS $sql$
 WITH normalized AS (
  SELECT translate(btrim(value,E' \t\r\n'),'abcdefghijklmnopqrstuvwxyz','ABCDEFGHIJKLMNOPQRSTUVWXYZ') AS code
 )
 SELECT CASE WHEN code ~ '^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$' THEN code
             WHEN code ~ '^[A-Z]{2}-[A-Z0-9]{3}-[0-9]{2}-[0-9]{5}$' THEN replace(code,'-','') END
 FROM normalized
$sql$;

-- Preserve the existing object and code; only fill a missing target code.
CREATE OR REPLACE FUNCTION public.aura_merge_target_isrc(existing jsonb,incoming jsonb) RETURNS jsonb
LANGUAGE sql IMMUTABLE PARALLEL SAFE SECURITY INVOKER SET search_path=''
AS $sql$
 SELECT (COALESCE(existing,incoming,'{}'::jsonb)-'isrc') || jsonb_strip_nulls(jsonb_build_object('isrc',
   COALESCE(public.aura_normalize_isrc(existing->>'isrc'),public.aura_normalize_isrc(incoming->>'isrc'))))
$sql$;

CREATE OR REPLACE FUNCTION public.aura_playlist_music_relation(left_metadata jsonb,right_metadata jsonb) RETURNS text
LANGUAGE sql IMMUTABLE PARALLEL SAFE SECURITY INVOKER SET search_path=''
AS $sql$
 WITH codes AS (SELECT public.aura_normalize_isrc(left_metadata->>'isrc') AS a,
                      public.aura_normalize_isrc(right_metadata->>'isrc') AS b)
 SELECT CASE WHEN a IS NOT NULL AND b IS NOT NULL THEN
   CASE WHEN a=b THEN 'same'
        WHEN left_metadata->>'provider' IS NOT NULL AND left_metadata->>'provider_id' IS NOT NULL
          AND left_metadata->>'provider'=right_metadata->>'provider'
          AND left_metadata->>'provider_id'=right_metadata->>'provider_id' THEN 'conflict'
        ELSE 'distinct' END
   WHEN length(btrim(COALESCE(left_metadata->>'title',''))) > 0
    AND length(btrim(COALESCE(left_metadata->>'artist',''))) > 0
    AND lower(btrim(left_metadata->>'title'))=lower(btrim(right_metadata->>'title'))
    AND lower(btrim(left_metadata->>'artist'))=lower(btrim(right_metadata->>'artist')) THEN 'same'
   ELSE 'unknown' END FROM codes
$sql$;

REVOKE ALL ON FUNCTION public.aura_normalize_isrc(text),public.aura_merge_target_isrc(jsonb,jsonb),
 public.aura_playlist_music_relation(jsonb,jsonb) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.aura_normalize_isrc(text),public.aura_merge_target_isrc(jsonb,jsonb),
 public.aura_playlist_music_relation(jsonb,jsonb) TO authenticated,service_role;

CREATE OR REPLACE FUNCTION public.aura_commit_playlist_refresh(
    p_playlist_id text, p_request_id uuid, p_source_revision bigint, p_tracks jsonb,
    p_confirmed_distinct jsonb DEFAULT '[]', p_confirmed_links jsonb DEFAULT '{}'
) RETURNS jsonb
LANGUAGE plpgsql SECURITY DEFINER SET search_path = ''
AS $function$
DECLARE
    owner_id uuid := auth.uid();
    parent public.playlists%ROWTYPE;
    previous_result jsonb;
    item jsonb;
    metadata jsonb;
    incoming_track_id text;
    provider_id text;
    canonical_id text;
    occurrence_id text;
    linked_occurrence text;
    linked_item public.playlist_items%ROWTYPE;
    source_item public.playlist_items%ROWTYPE;
    target_track_id text;
    credit jsonb;
    next_position integer;
    added_count integer := 0;
    excluded_count integer := 0;
    present_count integer := 0;
    uncertain jsonb := '[]';
    isrc_conflicts jsonb := '[]';
    result jsonb;
BEGIN
    SELECT * INTO parent FROM public.playlists
    WHERE id = p_playlist_id AND user_id = owner_id FOR UPDATE;
    IF NOT FOUND THEN RETURN jsonb_build_object('status', 'not_found'); END IF;

    SELECT r.result INTO previous_result FROM public.playlist_refresh_results r
    WHERE r.playlist_id = parent.id AND r.request_id = p_request_id;
    IF FOUND THEN RETURN previous_result; END IF;
    IF parent.source_provider IS NULL OR parent.source_revision IS DISTINCT FROM p_source_revision THEN
        RETURN jsonb_build_object('status', 'conflict');
    END IF;
    IF jsonb_typeof(p_tracks) IS DISTINCT FROM 'array' OR jsonb_array_length(p_tracks) > 10000
       OR jsonb_typeof(p_confirmed_distinct) IS DISTINCT FROM 'array'
       OR jsonb_array_length(p_confirmed_distinct) > 10000
       OR jsonb_typeof(p_confirmed_links) IS DISTINCT FROM 'object' THEN
        RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Invalid source inventory';
    END IF;

    SELECT COALESCE(max(i.position), -1) + 1 INTO next_position
    FROM public.playlist_items i WHERE i.playlist_id = parent.id;
    FOR item IN SELECT value FROM jsonb_array_elements(p_tracks) LOOP
        incoming_track_id := item->>'track_id';
        provider_id := item->>'provider_id';
        canonical_id := 'trk_' || rtrim(translate(replace(encode(convert_to(
            'v1:track:' || parent.source_provider || ':' || provider_id, 'UTF8'), 'base64'), chr(10), ''), '+/', '-_'), '=');
        IF item->>'provider' IS DISTINCT FROM parent.source_provider
            OR incoming_track_id IS NULL OR incoming_track_id IS DISTINCT FROM canonical_id OR provider_id IS NULL
            OR (parent.source_provider = 'spotify' AND provider_id !~ '^[A-Za-z0-9]{22}$')
            OR (parent.source_provider = 'deezer' AND provider_id !~ '^[1-9][0-9]{0,19}$')
            OR length(btrim(COALESCE(item->>'title', ''))) NOT BETWEEN 1 AND 512
            OR length(btrim(COALESCE(item->>'artist', ''))) NOT BETWEEN 1 AND 512
            OR length(COALESCE(item->>'album', '')) > 512
            OR (item->>'duration_ms' IS NOT NULL AND item->>'duration_ms' !~ '^[0-9]{1,9}$')
            OR (item->>'cover_uri' IS NOT NULL AND (
                length(item->>'cover_uri') > 1200 OR item->>'cover_uri' !~
                    '^https://(i[.]scdn[.]co|cdn-images[.]dzcdn[.]net|e-cdns-images[.]dzcdn[.]net)/[A-Za-z0-9_./?=%&@,+-]+$'
            )) THEN
            RAISE EXCEPTION USING ERRCODE = '22023', MESSAGE = 'Invalid source track';
        END IF;
        IF jsonb_typeof(COALESCE(item->'artists','[]'::jsonb)) IS DISTINCT FROM 'array'
           OR jsonb_array_length(COALESCE(item->'artists','[]'::jsonb)) > 32 THEN
            RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='Invalid artist credits';
        END IF;
        FOR credit IN SELECT value FROM jsonb_array_elements(COALESCE(item->'artists','[]'::jsonb)) LOOP
            IF credit->>'provider' IS DISTINCT FROM parent.source_provider
               OR length(btrim(COALESCE(credit->>'name',''))) NOT BETWEEN 1 AND 512
               OR (parent.source_provider='spotify' AND COALESCE(credit->>'provider_id','') !~ '^[A-Za-z0-9]{22}$')
               OR (parent.source_provider='deezer' AND COALESCE(credit->>'provider_id','') !~ '^[1-9][0-9]{0,19}$')
               OR credit->>'id' IS DISTINCT FROM 'art_' || rtrim(translate(replace(encode(convert_to(
                    'v1:artist:' || parent.source_provider || ':' || (credit->>'provider_id'),'UTF8'),'base64'),chr(10),''),'+/','-_'),'=')
               OR COALESCE(credit->>'role','performer') NOT IN ('primary','performer','featured') THEN
                RAISE EXCEPTION USING ERRCODE='22023',MESSAGE='Invalid artist identity';
            END IF;
        END LOOP;
        IF item->>'source_added_at' IS NOT NULL THEN
            IF item->>'source_added_at' !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}([.][0-9]+)?(Z|[+-][0-9]{2}:[0-9]{2})$' THEN
                RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Invalid source addition date';
            END IF;
            BEGIN
                PERFORM (item->>'source_added_at')::timestamptz;
            EXCEPTION WHEN OTHERS THEN
                RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Invalid source addition date';
            END;
        END IF;
        metadata := jsonb_strip_nulls(jsonb_build_object(
            'provider', parent.source_provider, 'provider_id', provider_id, 'title', item->>'title',
            'artist', item->>'artist', 'album', item->>'album',
            'duration_ms', (item->>'duration_ms')::integer, 'cover_uri', item->>'cover_uri',
            'isrc', public.aura_normalize_isrc(item->>'isrc'),
            'artists', COALESCE(item->'artists','[]'::jsonb),
            'identity_decision', CASE WHEN p_confirmed_distinct ? incoming_track_id THEN 'distinct' ELSE NULL END
        ));
        IF public.aura_normalize_isrc(item->>'isrc') IS NOT NULL AND EXISTS (
            SELECT 1 FROM public.playlist_items i
            WHERE i.playlist_id=parent.id AND i.source_metadata->>'provider'=parent.source_provider
              AND i.source_metadata->>'provider_id'=provider_id
              AND public.aura_normalize_isrc(i.source_metadata->>'isrc') IS NOT NULL
              AND public.aura_normalize_isrc(i.source_metadata->>'isrc') <> public.aura_normalize_isrc(item->>'isrc')
        ) AND NOT isrc_conflicts ? incoming_track_id THEN
            isrc_conflicts := isrc_conflicts || jsonb_build_array(incoming_track_id);
        END IF;
        IF EXISTS (
            SELECT 1 FROM public.playlist_source_exclusions e WHERE e.playlist_id = parent.id
            AND (e.track_id IN (incoming_track_id, parent.source_provider || ':' || provider_id,
                'track:' || parent.source_provider || ':' || provider_id)
                OR (parent.source_provider = 'deezer' AND e.track_id IN (provider_id, 'trk_deezer_' || provider_id))
                OR (e.metadata->>'provider' = parent.source_provider AND e.metadata->>'provider_id' = provider_id))
        ) THEN
            excluded_count := excluded_count + 1;
            CONTINUE;
        END IF;
        SELECT * INTO source_item FROM public.playlist_items i
        WHERE i.playlist_id=parent.id AND (i.track_id IN (incoming_track_id, parent.source_provider || ':' || provider_id,
                'track:' || parent.source_provider || ':' || provider_id)
                OR (parent.source_provider = 'deezer' AND i.track_id IN (provider_id, 'trk_deezer_' || provider_id))
                OR (i.source_metadata->>'provider' = parent.source_provider AND i.source_metadata->>'provider_id' = provider_id)) ORDER BY i.position,i.id LIMIT 1 FOR UPDATE;
        IF FOUND THEN
            -- The occurrence owns its catalogue target; its audio Track may differ.
            UPDATE public.playlist_items i SET source_metadata=public.aura_merge_target_isrc(i.source_metadata,metadata)
            WHERE i.playlist_id=parent.id AND (
                (i.source_metadata->>'provider'=parent.source_provider AND i.source_metadata->>'provider_id'=provider_id)
                OR (i.source_metadata IS NULL AND (i.track_id IN (incoming_track_id,parent.source_provider || ':' || provider_id,
                    'track:' || parent.source_provider || ':' || provider_id)
                    OR (parent.source_provider='deezer' AND i.track_id IN (provider_id,'trk_deezer_' || provider_id))))
            );
            linked_occurrence := p_confirmed_links->>incoming_track_id;
            IF linked_occurrence IS NOT NULL THEN
                IF linked_occurrence LIKE 'aura-track-link:%' THEN
                    target_track_id := substring(linked_occurrence FROM length('aura-track-link:')+1);
                    IF length(target_track_id) NOT BETWEEN 5 AND 250 OR target_track_id !~ '^(trk_|track[:_])' THEN
                        RAISE EXCEPTION USING ERRCODE='P0409';
                    END IF;
                ELSE
                    SELECT * INTO linked_item FROM public.playlist_items WHERE id=linked_occurrence AND playlist_id=parent.id FOR UPDATE;
                    IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P0409'; END IF;
                    target_track_id := linked_item.track_id;
                END IF;
                -- Same occurrence IDs and positions; only the explicitly confirmed audio pointer changes.
                UPDATE public.playlist_items i SET track_id=target_track_id,
                    source_metadata=COALESCE(i.source_metadata,metadata)
                WHERE i.playlist_id=parent.id AND (i.track_id IN (incoming_track_id, parent.source_provider || ':' || provider_id,
                'track:' || parent.source_provider || ':' || provider_id)
                OR (parent.source_provider = 'deezer' AND i.track_id IN (provider_id, 'trk_deezer_' || provider_id))
                OR (i.source_metadata->>'provider' = parent.source_provider AND i.source_metadata->>'provider_id' = provider_id));
            ELSIF COALESCE((item->>'requires_confirmation')::boolean,false)
                  AND source_item.track_id IN (incoming_track_id,parent.source_provider || ':' || provider_id,
                    'track:' || parent.source_provider || ':' || provider_id,'trk_' || parent.source_provider || '_' || provider_id,
                    CASE WHEN parent.source_provider='deezer' THEN provider_id ELSE incoming_track_id END)
                  AND COALESCE(source_item.source_metadata->>'identity_decision','')<>'distinct'
                  AND NOT p_confirmed_distinct ? incoming_track_id THEN
                IF NOT uncertain @> jsonb_build_array(jsonb_build_object('track_id',incoming_track_id)) THEN
                    uncertain := uncertain || jsonb_build_array(metadata || jsonb_build_object('track_id',incoming_track_id));
                END IF;
            END IF;
            IF jsonb_array_length(metadata->'artists') > 0 THEN
                UPDATE public.playlist_items i SET source_metadata=COALESCE(i.source_metadata,metadata) ||
                    jsonb_build_object('artists',metadata->'artists')
                WHERE i.playlist_id=parent.id AND (i.track_id IN (incoming_track_id, parent.source_provider || ':' || provider_id,
                'track:' || parent.source_provider || ':' || provider_id)
                OR (parent.source_provider = 'deezer' AND i.track_id IN (provider_id, 'trk_deezer_' || provider_id))
                OR (i.source_metadata->>'provider' = parent.source_provider AND i.source_metadata->>'provider_id' = provider_id));
            END IF;
            IF p_confirmed_distinct ? incoming_track_id THEN
                UPDATE public.playlist_items i SET source_metadata=COALESCE(i.source_metadata,metadata) ||
                    jsonb_build_object('identity_decision','distinct')
                WHERE i.playlist_id=parent.id AND (i.track_id IN (incoming_track_id, parent.source_provider || ':' || provider_id,
                'track:' || parent.source_provider || ':' || provider_id)
                OR (parent.source_provider = 'deezer' AND i.track_id IN (provider_id, 'trk_deezer_' || provider_id))
                OR (i.source_metadata->>'provider' = parent.source_provider AND i.source_metadata->>'provider_id' = provider_id));
            END IF;
            UPDATE public.playlist_acquisition_intents SET metadata=public.aura_merge_target_isrc(
                playlist_acquisition_intents.metadata,
                CASE WHEN playlist_acquisition_intents.track_id=incoming_track_id OR
                    (playlist_acquisition_intents.metadata->>'provider'=parent.source_provider AND
                     playlist_acquisition_intents.metadata->>'provider_id'=provider_id)
                THEN jsonb_build_object('isrc',public.aura_normalize_isrc(item->>'isrc')) ELSE '{}'::jsonb END) ||
                CASE WHEN jsonb_array_length(COALESCE(item->'artists','[]'::jsonb))>0
                    THEN jsonb_build_object('artists',item->'artists') ELSE '{}'::jsonb END ||
                CASE WHEN p_confirmed_distinct ? incoming_track_id THEN jsonb_build_object('identity_decision','distinct') ELSE '{}'::jsonb END
            WHERE user_id=owner_id AND track_id=source_item.track_id
              AND (lease_until IS NULL OR lease_until<=clock_timestamp());
            IF p_confirmed_distinct ? incoming_track_id THEN
                UPDATE public.playlist_acquisition_intents SET status='pending',error_code='retry_requested',next_attempt_at=clock_timestamp()
                WHERE user_id=owner_id AND track_id=source_item.track_id AND status IN ('source_not_authorized','cancelled','failed')
                    AND (lease_until IS NULL OR lease_until<=clock_timestamp());
            END IF;
            present_count := present_count+1;
            CONTINUE;
        END IF;
        linked_occurrence := p_confirmed_links->>incoming_track_id;
        IF linked_occurrence LIKE 'aura-track-link:%' THEN
            target_track_id := substring(linked_occurrence FROM length('aura-track-link:')+1);
            IF length(target_track_id) NOT BETWEEN 5 AND 250 OR target_track_id !~ '^(trk_|track[:_])' THEN
                RAISE EXCEPTION USING ERRCODE='P0409';
            END IF;
            INSERT INTO public.playlist_items(id,playlist_id,track_id,position,added_at,
                added_from_context_type,added_from_context_id,source_metadata)
            VALUES('playlist-item:' || gen_random_uuid()::text,parent.id,target_track_id,next_position,
                clock_timestamp(),'source_refresh',parent.id,metadata);
            next_position := next_position+1;
            present_count := present_count+1;
            CONTINUE;
        END IF;
        IF linked_occurrence IS NOT NULL THEN
            SELECT * INTO linked_item FROM public.playlist_items
            WHERE id = linked_occurrence AND playlist_id = parent.id FOR UPDATE;
            IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE = 'P0409'; END IF;
            IF linked_item.source_metadata IS NULL THEN
                UPDATE public.playlist_items SET source_metadata = metadata WHERE id = linked_item.id;
                present_count := present_count + 1;
            ELSE
                -- Another catalogue edition already owns this occurrence. The user's
                -- explicit reuse confirms the audio, never replacement of that link.
                INSERT INTO public.playlist_items(id, playlist_id, track_id, position, added_at,
                    added_from_context_type, added_from_context_id, source_metadata)
                VALUES ('playlist-item:' || gen_random_uuid()::text, parent.id, linked_item.track_id,
                    next_position, clock_timestamp(), 'source_confirmation', parent.id, metadata);
                next_position := next_position + 1;
                added_count := added_count + 1;
            END IF;
            CONTINUE;
        END IF;
        IF ((item->>'requires_confirmation')::boolean IS TRUE OR EXISTS (
            SELECT 1 FROM public.playlist_source_exclusions e WHERE e.playlist_id = parent.id
            AND public.aura_playlist_music_relation(e.metadata,item) IN ('same','conflict')
        ))
           AND NOT p_confirmed_distinct @> jsonb_build_array(incoming_track_id) THEN
            IF NOT uncertain @> jsonb_build_array(jsonb_build_object('track_id', incoming_track_id)) THEN
                uncertain := uncertain || jsonb_build_array(metadata || jsonb_build_object('track_id', incoming_track_id));
            END IF;
            CONTINUE;
        END IF;

        occurrence_id := 'playlist-item:' || gen_random_uuid()::text;
        INSERT INTO public.playlist_items(id, playlist_id, track_id, position, added_at,
            added_from_context_type, added_from_context_id, source_metadata)
        VALUES(occurrence_id, parent.id, incoming_track_id, next_position, clock_timestamp(),
            'source_refresh', parent.id, metadata);
        PERFORM public.aura_enqueue_playlist_acquisition(owner_id, incoming_track_id, metadata);
        next_position := next_position + 1;
        added_count := added_count + 1;
    END LOOP;
    -- Metadata-only backfill under the existing owner/playlist lock. No item or job is created here.
    WITH source_dates AS (
        SELECT value->>'provider_id' AS provider_id, min(value->>'source_added_at') AS added_at
        FROM jsonb_array_elements(p_tracks)
        GROUP BY value->>'provider_id'
        HAVING count(DISTINCT value->>'source_added_at') = 1
           AND count(*) = count(value->>'source_added_at')
    )
    UPDATE public.playlist_items i
    SET source_metadata = i.source_metadata || jsonb_build_object('source_added_at', d.added_at)
    FROM source_dates d
    WHERE i.playlist_id = parent.id AND i.source_metadata->>'provider' = parent.source_provider
      AND i.source_metadata->>'provider_id' = d.provider_id
      AND i.source_metadata->>'source_added_at' IS DISTINCT FROM d.added_at;
    result := jsonb_build_object('status', 'applied', 'request_id', p_request_id,
        'source_revision', p_source_revision, 'completed_at', clock_timestamp(),
        'added_count', added_count, 'excluded_count', excluded_count, 'present_count', present_count,
        'uncertain', uncertain, 'isrc_conflicts', isrc_conflicts,
        'source_added_at_by_item', COALESCE((SELECT jsonb_object_agg(i.id, i.source_metadata->>'source_added_at')
            FROM public.playlist_items i WHERE i.playlist_id = parent.id
              AND i.source_metadata->>'source_added_at' IS NOT NULL), '{}'::jsonb)
    );
    INSERT INTO public.playlist_refresh_results(playlist_id, request_id, source_revision, result)
    VALUES(parent.id, p_request_id, p_source_revision, result);
    UPDATE public.playlists SET updated_at = greatest(clock_timestamp(), parent.updated_at + interval '1 microsecond')
    WHERE id = parent.id AND user_id = owner_id;
    RETURN result;
EXCEPTION WHEN SQLSTATE 'P0409' THEN
    RETURN jsonb_build_object('status', 'conflict', 'reason', 'playlist_link_changed');
END
$function$;
REVOKE ALL ON FUNCTION public.aura_commit_playlist_refresh(text,uuid,bigint,jsonb,jsonb,jsonb)
    FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.aura_commit_playlist_refresh(text,uuid,bigint,jsonb,jsonb,jsonb) TO authenticated;
COMMIT;
