BEGIN;
INSERT INTO public.profiles(id) VALUES ('c0000000-0000-0000-0000-000000000091'),('c0000000-0000-0000-0000-000000000092');
INSERT INTO public.playlists(id,user_id,name,source_provider,source_external_id)
VALUES ('date-fixture','c0000000-0000-0000-0000-000000000091','Dates','deezer','123');
INSERT INTO public.playlist_items(id,playlist_id,track_id,position,added_at,source_metadata)
VALUES ('date-existing','date-fixture','track_legacy_dates',7,'2026-11-01T10:00:00Z',
    '{"provider":"deezer","provider_id":"456","title":"Old song","artist":"Artist"}');
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub','c0000000-0000-0000-0000-000000000091',true);
DO $test$
DECLARE
    tracks jsonb := jsonb_build_array(jsonb_build_object('provider','deezer','provider_id','456',
        'track_id','trk_' || rtrim(encode(convert_to('v1:track:deezer:456','UTF8'),'base64'),'='),
        'title','Old song','artist','Artist','source_added_at','2020-03-01T10:00:00Z'));
    result jsonb;
BEGIN
    result := public.aura_commit_playlist_refresh('date-fixture','00000000-0000-0000-0000-000000000091',1,tracks);
    IF result->>'added_count' <> '0' OR result #>> '{source_added_at_by_item,date-existing}' <> '2020-03-01T10:00:00Z'
       OR (SELECT count(*) FROM public.playlist_items WHERE playlist_id='date-fixture') <> 1
       OR (SELECT position FROM public.playlist_items WHERE id='date-existing') <> 7
       OR (SELECT added_at FROM public.playlist_items WHERE id='date-existing') <> '2026-11-01T10:00:00Z'::timestamptz
       OR (SELECT track_id FROM public.playlist_items WHERE id='date-existing') <> 'track_legacy_dates' THEN
        RAISE EXCEPTION 'Source date backfill changed identity, order, local addition date or acquisitions';
    END IF;
    IF public.aura_commit_playlist_refresh('date-fixture','00000000-0000-0000-0000-000000000091',1,tracks) IS DISTINCT FROM result THEN
        RAISE EXCEPTION 'Source date replay is not idempotent';
    END IF;
    IF public.aura_playlist_snapshot() #>> '{playlists,0,last_refresh,source_added_at_by_item,date-existing}' IS DISTINCT FROM '2020-03-01T10:00:00Z' THEN
        RAISE EXCEPTION 'Source dates are missing from the cross-device snapshot';
    END IF;
    BEGIN
        PERFORM public.aura_commit_playlist_refresh('date-fixture','00000000-0000-0000-0000-000000000093',1,
            jsonb_set(tracks,'{0,source_added_at}','"2020-99-99T10:00:00Z"'));
        RAISE EXCEPTION 'Invalid date accepted';
    EXCEPTION WHEN SQLSTATE '22023' THEN NULL;
    END;
END
$test$;
SELECT set_config('request.jwt.claim.sub','c0000000-0000-0000-0000-000000000092',true);
DO $test$
BEGIN
    IF public.aura_commit_playlist_refresh('date-fixture','00000000-0000-0000-0000-000000000092',1,'[]')->>'status' IS DISTINCT FROM 'not_found' THEN
        RAISE EXCEPTION 'Another account can change source dates';
    END IF;
END
$test$;
RESET ROLE;
DO $test$
BEGIN
    IF EXISTS (SELECT 1 FROM public.playlist_acquisition_intents WHERE user_id='c0000000-0000-0000-0000-000000000091') THEN
        RAISE EXCEPTION 'Source date backfill created an audio acquisition';
    END IF;
END
$test$;
ROLLBACK;
