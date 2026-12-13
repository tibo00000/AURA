BEGIN;
ALTER TABLE public.user_audio_catalogue_assets ALTER COLUMN isrc DROP NOT NULL;
ALTER TABLE public.user_audio_catalogue_assets ADD COLUMN cloud_acquired_at timestamptz;
CREATE INDEX user_audio_catalogue_recent ON public.user_audio_catalogue_assets(user_id,cloud_acquired_at DESC,track_id) WHERE available AND cloud_acquired_at IS NOT NULL;
CREATE OR REPLACE FUNCTION public.aura_sync_personal_audio_catalogue(
    p_user_id uuid,p_rows jsonb,p_missing text[] DEFAULT ARRAY[]::text[],p_scan_started_at timestamptz DEFAULT NULL
) RETURNS jsonb LANGUAGE plpgsql SECURITY INVOKER SET search_path=''
AS $fn$
DECLARE r jsonb; applied integer:=0; disabled integer:=0;
BEGIN
    IF p_user_id IS NULL OR jsonb_typeof(p_rows) IS DISTINCT FROM 'array' OR jsonb_array_length(p_rows)>100
       OR cardinality(p_missing)>1000 THEN RAISE EXCEPTION 'Invalid personal audio batch'; END IF;
    FOR r IN SELECT value FROM jsonb_array_elements(p_rows) LOOP
        INSERT INTO public.user_audio_catalogue_assets(user_id,track_id,isrc,audio_sha256,size_bytes,available,verified_at,metadata,cloud_acquired_at)
        VALUES(p_user_id,r->>'track_id',r->>'isrc',r->>'audio_sha256',(r->>'size_bytes')::bigint,
               true,(r->>'verified_at')::timestamptz,r->'metadata',(r->>'cloud_acquired_at')::timestamptz)
        ON CONFLICT(user_id,track_id) DO UPDATE SET isrc=excluded.isrc,audio_sha256=excluded.audio_sha256,
            size_bytes=excluded.size_bytes,available=true,verified_at=excluded.verified_at,metadata=excluded.metadata,cloud_acquired_at=excluded.cloud_acquired_at
        WHERE public.user_audio_catalogue_assets.verified_at <= excluded.verified_at;
        applied:=applied+1;
    END LOOP;
    IF p_scan_started_at IS NOT NULL THEN
        UPDATE public.user_audio_catalogue_assets SET available=false
        WHERE user_id=p_user_id AND track_id=ANY(p_missing) AND available AND verified_at<=p_scan_started_at;
        GET DIAGNOSTICS disabled=ROW_COUNT;
    ELSIF cardinality(p_missing)>0 THEN RAISE EXCEPTION 'Completed personal scan required'; END IF;
    RETURN jsonb_build_object('applied',applied,'disabled',disabled);
END;
$fn$;
COMMIT;
