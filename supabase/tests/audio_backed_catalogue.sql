SET plpgsql.check_asserts = on;
DO $test$
DECLARE
    payload jsonb; newer jsonb; invalid jsonb; result jsonb; key text;
BEGIN
    key := encode(sha256(convert_to('trk_deezer_1','UTF8')),'hex');
    payload := jsonb_build_object('provider','deezer','provider_id','1','artists','[]'::jsonb,'album',null,
      'track',jsonb_build_object('id','trk_djE6dHJhY2s6ZGVlemVyOjE','display_title','First','normalized_title','first',
        'artist_id',null,'album_id',null,'duration_ms',180000,'provider_references','{"deezer":"1"}'::jsonb,
        'artists','[]'::jsonb,'isrc','FRABC2600001','catalogue_metadata','{"artist_name":"Known name"}'::jsonb),
      'asset',jsonb_build_object('storage_key',key,'storage_track_id','trk_deezer_1','audio_sha256',repeat('a',64),
        'size_bytes',100,'verified_at','2026-12-01T10:00:00Z'));
    result := public.aura_sync_audio_catalogue(jsonb_build_array(payload));
    ASSERT result->>'applied' = '1', 'row applied';
    PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(payload));
    ASSERT (SELECT count(*) FROM public.tracks)=1, 'idempotent track';
    ASSERT (SELECT count(*) FROM public.audio_catalogue_assets)=1, 'idempotent asset';
    ASSERT (SELECT count(*) FROM public.track_source_links)=1, 'idempotent source';
    ASSERT (SELECT artist_id IS NULL AND album_id IS NULL FROM public.tracks LIMIT 1), 'no invented identity';
    ASSERT (SELECT relrowsecurity FROM pg_class WHERE oid='public.audio_catalogue_assets'::regclass), 'RLS enabled';
    ASSERT NOT has_table_privilege('anon','public.audio_catalogue_assets','SELECT'), 'anon denied';
    ASSERT NOT has_table_privilege('authenticated','public.audio_catalogue_assets','SELECT'), 'direct client denied';
    ASSERT NOT has_function_privilege('authenticated','public.aura_sync_audio_catalogue(jsonb,text[],timestamptz)','EXECUTE'), 'client RPC denied';
    ASSERT NOT has_function_privilege('anon','public.aura_sync_audio_catalogue(jsonb,text[],timestamptz)','EXECUTE'), 'anon RPC denied';
    ASSERT has_function_privilege('service_role','public.aura_sync_audio_catalogue(jsonb,text[],timestamptz)','EXECUTE'), 'server RPC permitted';
    ASSERT NOT (SELECT prosecdef FROM pg_proc WHERE oid='public.aura_sync_audio_catalogue(jsonb,text[],timestamptz)'::regprocedure), 'security invoker';

    newer := jsonb_set(jsonb_set(payload,'{track,display_title}','"Newer"'),'{asset,verified_at}','"2026-12-02T10:00:00Z"');
    PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(newer));
    PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(payload));
    ASSERT (SELECT display_title FROM public.tracks LIMIT 1)='Newer', 'stale verification ignored';
    PERFORM public.aura_sync_audio_catalogue('[]'::jsonb,ARRAY[key],'2026-12-01T10:00:00Z');
    ASSERT (SELECT available FROM public.audio_catalogue_assets LIMIT 1), 'old inventory cannot invalidate newer audio';
    PERFORM public.aura_sync_audio_catalogue('[]'::jsonb,ARRAY[key],'2026-12-03T10:00:00Z');
    ASSERT NOT (SELECT available FROM public.audio_catalogue_assets LIMIT 1), 'confirmed missing audio invalidated';
    ASSERT (SELECT count(*) FROM public.tracks)=1, 'track retained';
    PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(newer));
    ASSERT (SELECT available FROM public.audio_catalogue_assets LIMIT 1), 'audio restored idempotently';

    invalid := jsonb_set(jsonb_set(payload,'{asset,verified_at}','"2026-12-04T10:00:00Z"'),'{asset,audio_sha256}','"invalid"');
    BEGIN
        PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(
          jsonb_set(newer,'{track,display_title}','"Rollback expected"'),invalid));
        RAISE EXCEPTION 'Invalid audio accepted';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
    ASSERT (SELECT display_title FROM public.tracks LIMIT 1)='Newer', 'entire invalid batch rolled back';
    ASSERT (SELECT audio_sha256 FROM public.audio_catalogue_assets LIMIT 1)=repeat('a',64), 'old valid asset retained';
    RAISE NOTICE 'Audio catalogue SQL assertions passed';
END;
$test$;
SET ROLE service_role;
SELECT public.aura_sync_audio_catalogue('[]'::jsonb);
RESET ROLE;
DO $test$
DECLARE r jsonb;
BEGIN
    r := jsonb_build_object('provider',null,'provider_id',null,'artists','[]'::jsonb,'album',null,'track',null,
      'asset',jsonb_build_object('storage_key',encode(sha256(convert_to('track:local:42','UTF8')),'hex'),
        'storage_track_id','track:local:42','audio_sha256',repeat('b',64),'size_bytes',100,
        'verified_at','2026-12-01T10:00:00Z','metadata','{"title":"Legacy audio"}'::jsonb));
    PERFORM public.aura_sync_audio_catalogue(jsonb_build_array(r));
    ASSERT (SELECT count(*) FROM public.audio_catalogue_assets)=2, 'unresolved audio inventoried';
    ASSERT (SELECT count(*) FROM public.tracks)=1, 'local ID not promoted';
    ASSERT (SELECT count(*) FROM public.audio_catalogue_assets WHERE track_id IS NULL)=1, 'explicit unresolved state';
END;
$test$;
