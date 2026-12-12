BEGIN;

ALTER TABLE public.tracks ALTER COLUMN artist_id DROP NOT NULL;
ALTER TABLE public.tracks ALTER COLUMN album_id DROP NOT NULL;
ALTER TABLE public.albums ALTER COLUMN artist_id DROP NOT NULL;
ALTER TABLE public.tracks ADD COLUMN IF NOT EXISTS catalogue_metadata jsonb NOT NULL DEFAULT '{}'::jsonb;

CREATE TABLE public.audio_catalogue_assets (
    storage_key text PRIMARY KEY CHECK (storage_key ~ '^[0-9a-f]{64}$'),
    track_id text REFERENCES public.tracks(id) ON DELETE RESTRICT,
    storage_track_id text NOT NULL,
    audio_sha256 text NOT NULL CHECK (audio_sha256 ~ '^[0-9a-f]{64}$'),
    size_bytes bigint NOT NULL CHECK (size_bytes > 0),
    available boolean NOT NULL DEFAULT true,
    verified_at timestamptz NOT NULL,
    metadata jsonb NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(metadata)='object'),
    CHECK (storage_key = encode(sha256(convert_to(storage_track_id, 'UTF8')), 'hex'))
);
CREATE INDEX audio_catalogue_assets_available_track ON public.audio_catalogue_assets(track_id) WHERE available;
ALTER TABLE public.audio_catalogue_assets ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.audio_catalogue_assets FROM PUBLIC, anon, authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.audio_catalogue_assets TO service_role;
GRANT SELECT, INSERT, UPDATE ON public.artists, public.albums, public.tracks, public.track_source_links TO service_role;

CREATE FUNCTION public.aura_sync_audio_catalogue(
    p_rows jsonb,
    p_missing text[] DEFAULT ARRAY[]::text[],
    p_scan_started_at timestamptz DEFAULT NULL
) RETURNS jsonb
LANGUAGE plpgsql SECURITY INVOKER SET search_path = ''
AS $function$
DECLARE
    r jsonb; a jsonb; b jsonb; t jsonb; asset jsonb;
    checked_at timestamptz; applied integer := 0; disabled integer := 0;
BEGIN
    IF jsonb_typeof(p_rows) IS DISTINCT FROM 'array' OR jsonb_array_length(p_rows) > 100
       OR cardinality(p_missing) > 1000 THEN
        RAISE EXCEPTION 'Invalid catalogue batch';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtext('aura_sync_audio_catalogue'));
    FOR r IN SELECT value FROM jsonb_array_elements(p_rows) LOOP
        t := r->'track'; asset := r->'asset'; b := r->'album';
        checked_at := (asset->>'verified_at')::timestamptz;
        IF checked_at IS NULL OR asset->>'storage_key' IS NULL OR asset->>'audio_sha256' IS NULL
           OR asset->>'storage_track_id' IS NULL OR (asset->>'size_bytes')::bigint IS NULL
           OR jsonb_typeof(r->'artists') IS DISTINCT FROM 'array' THEN
            RAISE EXCEPTION 'Invalid verified audio row';
        END IF;
        IF EXISTS(SELECT 1 FROM public.audio_catalogue_assets old
                  WHERE old.storage_key = asset->>'storage_key' AND old.verified_at > checked_at) THEN
            CONTINUE;
        END IF;
        IF t IS NOT NULL AND t <> 'null'::jsonb THEN
        IF t->>'id' IS NULL OR t->>'id' !~ '^trk_[A-Za-z0-9_-]+$'
           OR nullif(t->>'display_title','') IS NULL THEN
            RAISE EXCEPTION 'Invalid canonical track';
        END IF;
        FOR a IN SELECT value FROM jsonb_array_elements(r->'artists') LOOP
            INSERT INTO public.artists(id, display_artist_name, normalized_name, provider_references)
            VALUES(a->>'id', a->>'display_artist_name', a->>'normalized_name', a->'provider_references')
            ON CONFLICT(id) DO UPDATE SET display_artist_name=excluded.display_artist_name,
                normalized_name=excluded.normalized_name, provider_references=excluded.provider_references,
                updated_at=now();
        END LOOP;
        IF b IS NOT NULL AND b <> 'null'::jsonb THEN
            INSERT INTO public.albums(id, display_album_title, normalized_title, artist_id, provider_references)
            VALUES(b->>'id', b->>'display_album_title', b->>'normalized_title', b->>'artist_id', b->'provider_references')
            ON CONFLICT(id) DO UPDATE SET display_album_title=excluded.display_album_title,
                normalized_title=excluded.normalized_title, artist_id=excluded.artist_id,
                provider_references=excluded.provider_references, updated_at=now();
        END IF;
        INSERT INTO public.tracks(id, display_title, normalized_title, artist_id, album_id, duration_ms,
                                  provider_references, artists, isrc, catalogue_metadata)
        VALUES(t->>'id', t->>'display_title', t->>'normalized_title', t->>'artist_id', t->>'album_id',
               (t->>'duration_ms')::integer, t->'provider_references', t->'artists', t->>'isrc', t->'catalogue_metadata')
        ON CONFLICT(id) DO UPDATE SET display_title=excluded.display_title, normalized_title=excluded.normalized_title,
            artist_id=excluded.artist_id, album_id=excluded.album_id, duration_ms=excluded.duration_ms,
            provider_references=excluded.provider_references, artists=excluded.artists,
            isrc=COALESCE(public.tracks.isrc,excluded.isrc), catalogue_metadata=excluded.catalogue_metadata,
            updated_at=now();
        INSERT INTO public.track_source_links(id,track_id,provider_name,provider_track_id,usage_type,metadata_json)
        VALUES('src_audio_' || encode(sha256(convert_to(t->>'id','UTF8')),'hex'),t->>'id',
               r->>'provider',r->>'provider_id','metadata','{"origin":"verified_native_audio"}'::jsonb)
        ON CONFLICT(id) DO UPDATE SET metadata_json=excluded.metadata_json,updated_at=now();
        END IF;
        INSERT INTO public.audio_catalogue_assets(storage_key,track_id,storage_track_id,audio_sha256,
                                                  size_bytes,available,verified_at,metadata)
        VALUES(asset->>'storage_key',t->>'id',asset->>'storage_track_id',asset->>'audio_sha256',
               (asset->>'size_bytes')::bigint,true,checked_at,COALESCE(asset->'metadata','{}'::jsonb))
        ON CONFLICT(storage_key) DO UPDATE SET track_id=excluded.track_id,storage_track_id=excluded.storage_track_id,
            audio_sha256=excluded.audio_sha256,size_bytes=excluded.size_bytes,available=true,verified_at=excluded.verified_at,
            metadata=excluded.metadata;
        applied := applied + 1;
    END LOOP;
    IF p_scan_started_at IS NOT NULL THEN
        UPDATE public.audio_catalogue_assets SET available=false
        WHERE storage_key=ANY(p_missing) AND available AND verified_at <= p_scan_started_at;
        GET DIAGNOSTICS disabled = ROW_COUNT;
    ELSIF cardinality(p_missing) > 0 THEN
        RAISE EXCEPTION 'A completed scan is required';
    END IF;
    RETURN jsonb_build_object('applied',applied,'disabled',disabled);
END;
$function$;
REVOKE ALL ON FUNCTION public.aura_sync_audio_catalogue(jsonb,text[],timestamptz) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.aura_sync_audio_catalogue(jsonb,text[],timestamptz) TO service_role;

COMMIT;
