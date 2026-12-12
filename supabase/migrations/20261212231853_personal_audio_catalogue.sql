BEGIN;
CREATE TABLE public.user_audio_catalogue_assets (
    user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    track_id text NOT NULL CHECK (length(track_id) BETWEEN 1 AND 1000),
    isrc text NOT NULL CHECK (isrc ~ '^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$'),
    audio_sha256 text NOT NULL CHECK (audio_sha256 ~ '^[0-9a-f]{64}$'),
    size_bytes bigint NOT NULL CHECK (size_bytes > 0),
    available boolean NOT NULL DEFAULT true,
    verified_at timestamptz NOT NULL,
    metadata jsonb NOT NULL CHECK (jsonb_typeof(metadata)='object'),
    PRIMARY KEY (user_id,track_id)
);
CREATE INDEX user_audio_catalogue_available ON public.user_audio_catalogue_assets(user_id,track_id) WHERE available;
ALTER TABLE public.user_audio_catalogue_assets ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.user_audio_catalogue_assets FROM PUBLIC,anon,authenticated;
GRANT SELECT ON public.user_audio_catalogue_assets TO authenticated;
GRANT ALL ON public.user_audio_catalogue_assets TO service_role;
CREATE POLICY own_audio_catalogue_read ON public.user_audio_catalogue_assets FOR SELECT TO authenticated
USING ((SELECT auth.uid())=user_id);

CREATE FUNCTION public.aura_sync_personal_audio_catalogue(
    p_user_id uuid,p_rows jsonb,p_missing text[] DEFAULT ARRAY[]::text[],p_scan_started_at timestamptz DEFAULT NULL
) RETURNS jsonb LANGUAGE plpgsql SECURITY INVOKER SET search_path=''
AS $fn$
DECLARE r jsonb; applied integer:=0; disabled integer:=0;
BEGIN
    IF p_user_id IS NULL OR jsonb_typeof(p_rows) IS DISTINCT FROM 'array' OR jsonb_array_length(p_rows)>100
       OR cardinality(p_missing)>1000 THEN RAISE EXCEPTION 'Invalid personal audio batch'; END IF;
    FOR r IN SELECT value FROM jsonb_array_elements(p_rows) LOOP
        INSERT INTO public.user_audio_catalogue_assets(user_id,track_id,isrc,audio_sha256,size_bytes,available,verified_at,metadata)
        VALUES(p_user_id,r->>'track_id',r->>'isrc',r->>'audio_sha256',(r->>'size_bytes')::bigint,
               true,(r->>'verified_at')::timestamptz,r->'metadata')
        ON CONFLICT(user_id,track_id) DO UPDATE SET isrc=excluded.isrc,audio_sha256=excluded.audio_sha256,
            size_bytes=excluded.size_bytes,available=true,verified_at=excluded.verified_at,metadata=excluded.metadata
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
REVOKE ALL ON FUNCTION public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz) FROM PUBLIC,anon,authenticated;
GRANT EXECUTE ON FUNCTION public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz) TO service_role;
COMMIT;
