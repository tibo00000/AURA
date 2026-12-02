-- Synthetic local PostgreSQL only. Every write is rolled back.
BEGIN;
INSERT INTO public.artists(id,display_artist_name,normalized_name) VALUES('isrc-artist','Artist','artist');
INSERT INTO public.albums(id,display_album_title,normalized_title,artist_id) VALUES('isrc-album','Album','album','isrc-artist');
INSERT INTO public.tracks(id,display_title,normalized_title,album_id,artist_id,isrc) VALUES
 ('isrc-edition-a','Song','song','isrc-album','isrc-artist','GBDUW0000059'),
 ('isrc-edition-b','Song','song','isrc-album','isrc-artist','GBDUW0000059');
DO $test$
BEGIN
 IF has_function_privilege('anon','public.aura_normalize_isrc(text)','EXECUTE') OR
    has_function_privilege('anon','public.aura_merge_target_isrc(jsonb,jsonb)','EXECUTE') OR
    has_function_privilege('anon','public.aura_playlist_music_relation(jsonb,jsonb)','EXECUTE') OR
    EXISTS (SELECT 1 FROM pg_proc WHERE oid IN ('public.aura_normalize_isrc(text)'::regprocedure,
      'public.aura_merge_target_isrc(jsonb,jsonb)'::regprocedure,'public.aura_playlist_music_relation(jsonb,jsonb)'::regprocedure)
      AND (prosecdef OR provolatile<>'i')) THEN RAISE EXCEPTION 'Unsafe helper privileges or volatility'; END IF;
 IF (SELECT count(*) FROM public.tracks WHERE isrc='GBDUW0000059') IS DISTINCT FROM 2 THEN RAISE EXCEPTION 'ISRC became unique'; END IF;
 IF (SELECT indisunique FROM pg_index WHERE indexrelid='public.idx_tracks_isrc'::regclass) THEN
  RAISE EXCEPTION 'ISRC index is unique'; END IF;
 IF public.aura_playlist_music_relation('{"isrc":"GBDUW0000059","title":"A"}','{"isrc":"GBDUW0000059","title":"B"}') IS DISTINCT FROM 'same'
 OR public.aura_playlist_music_relation('{"isrc":"GBDUW0000059","title":"Song","artist":"Artist"}',
                                      '{"isrc":"FR9W12600001","title":"Song","artist":"Artist"}') IS DISTINCT FROM 'distinct'
 OR public.aura_playlist_music_relation('{"isrc":"GBDUW0000059","provider":"deezer","provider_id":"1"}',
                                      '{"isrc":"FR9W12600001","provider":"deezer","provider_id":"1"}') IS DISTINCT FROM 'conflict'
 OR public.aura_playlist_music_relation('{"title":"Song","artist":"Artist"}','{"title":" song ","artist":"artist"}') IS DISTINCT FROM 'same'
 OR public.aura_playlist_music_relation('{}','{}') IS DISTINCT FROM 'unknown' THEN RAISE EXCEPTION 'Music relation contract mismatch'; END IF;
END
$test$;

INSERT INTO public.profiles(id) VALUES ('c0000000-0000-0000-0000-000000000101'),('c0000000-0000-0000-0000-000000000102');
INSERT INTO public.playlists(id,user_id,name,source_provider,source_external_id) VALUES
 ('isrc-fixture','c0000000-0000-0000-0000-000000000101','ISRC','deezer','123');
INSERT INTO public.playlist_acquisition_intents(user_id,track_id,metadata) VALUES
 ('c0000000-0000-0000-0000-000000000101','trk_audio_other','{"title":"Audio","artist":"Artist","isrc":"FR9W12600001"}');
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub','c0000000-0000-0000-0000-000000000101',true);
DO $test$
DECLARE
 target text := 'trk_' || rtrim(encode(convert_to('v1:track:deezer:456','UTF8'),'base64'),'=');
 item jsonb;
 result jsonb;
 repeated jsonb;
 occurrence text;
BEGIN
 item := jsonb_build_object('provider','deezer','provider_id','456','track_id',target,
         'title','Song','artist','Artist','isrc',' gb-duw-00-00059 ');
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000101',1,jsonb_build_array(item));
 SELECT id INTO occurrence FROM public.playlist_items WHERE playlist_id='isrc-fixture';
 IF result->>'added_count' IS DISTINCT FROM '1' OR
    (SELECT source_metadata->>'isrc' FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 'GBDUW0000059' THEN
  RAISE EXCEPTION 'Initial target ISRC lost'; END IF;
 repeated := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000101',1,jsonb_build_array(item));
 IF repeated IS DISTINCT FROM result THEN RAISE EXCEPTION 'Replay changed refresh result'; END IF;
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000102',1,
   jsonb_build_array(item-'isrc'));
 IF (SELECT source_metadata->>'isrc' FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 'GBDUW0000059' THEN
  RAISE EXCEPTION 'Legacy inventory erased target ISRC'; END IF;
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000103',1,
   jsonb_build_array(item || '{"isrc":"FR9W12600001"}'));
 IF NOT (result->'isrc_conflicts') ? target OR
    (SELECT source_metadata->>'isrc' FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 'GBDUW0000059' THEN
  RAISE EXCEPTION 'Contradiction not preserved/reported'; END IF;
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000104',1,jsonb_build_array(item),'[]',
   jsonb_build_object(target,'aura-track-link:trk_audio_other'));
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000105',1,jsonb_build_array(item));
 IF (SELECT track_id FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 'trk_audio_other' OR
    (SELECT source_metadata->>'isrc' FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 'GBDUW0000059' THEN
  RAISE EXCEPTION 'Occurrence ISRC contaminated linked audio target'; END IF;
 IF (SELECT count(*) FROM public.playlist_items WHERE playlist_id='isrc-fixture') IS DISTINCT FROM 1 OR
    (SELECT position FROM public.playlist_items WHERE id=occurrence) IS DISTINCT FROM 0 THEN
  RAISE EXCEPTION 'Metadata changed occurrence identity/order'; END IF;
 IF public.aura_playlist_snapshot() #>> '{playlists,0,items,0,source_metadata,isrc}' IS DISTINCT FROM 'GBDUW0000059' THEN
  RAISE EXCEPTION 'ISRC missing from cross-device snapshot'; END IF;
END
$test$;

-- Musical exclusions use ISRC; exact user exclusions keep their existing priority.
RESET ROLE;
DO $test$
DECLARE target text := 'trk_' || rtrim(encode(convert_to('v1:track:deezer:456','UTF8'),'base64'),'=');
BEGIN
 IF (SELECT metadata->>'isrc' FROM public.playlist_acquisition_intents WHERE track_id=target) IS DISTINCT FROM 'GBDUW0000059' OR
    (SELECT metadata->>'isrc' FROM public.playlist_acquisition_intents WHERE track_id='trk_audio_other') IS DISTINCT FROM 'FR9W12600001' THEN
  RAISE EXCEPTION 'Acquisition target code lost or linked audio target contaminated'; END IF;
END $test$;
INSERT INTO public.playlist_source_exclusions(playlist_id,track_id,metadata) VALUES
 ('isrc-fixture','old-edition','{"provider":"spotify","provider_id":"0123456789ABCDEFGHIJKL","title":"Song","artist":"Artist","isrc":"GBDUW0000059"}');
SET LOCAL ROLE authenticated;
DO $test$
DECLARE
 target text := 'trk_' || rtrim(encode(convert_to('v1:track:deezer:789','UTF8'),'base64'),'=');
 item jsonb;
 result jsonb;
BEGIN
 item := jsonb_build_object('provider','deezer','provider_id','789','track_id',target,'title','Different title','artist','Artist','isrc','GBDUW0000059');
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000106',1,jsonb_build_array(item));
 IF jsonb_array_length(result->'uncertain') IS DISTINCT FROM 1 THEN RAISE EXCEPTION 'Equal ISRC missed exclusion suggestion'; END IF;
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000107',1,
   jsonb_build_array(item || '{"title":"Song","isrc":"FR9W12600001"}'));
 IF result->>'added_count' IS DISTINCT FROM '1' OR jsonb_array_length(result->'uncertain') IS DISTINCT FROM 0 THEN
  RAISE EXCEPTION 'Different valid ISRC fell back to title exclusion'; END IF;

 -- Explicit distinction remains authoritative even for equal musical codes.
 target := 'trk_' || rtrim(encode(convert_to('v1:track:deezer:790','UTF8'),'base64'),'=');
 item := item || jsonb_build_object('provider_id','790','track_id',target,'isrc','GBDUW0000059');
 result := public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000109',1,
   jsonb_build_array(item),jsonb_build_array(target));
 IF result->>'added_count' IS DISTINCT FROM '1' OR
    (SELECT source_metadata->>'identity_decision' FROM public.playlist_items WHERE playlist_id='isrc-fixture' AND track_id=target) IS DISTINCT FROM 'distinct' THEN
  RAISE EXCEPTION 'ISRC overrode explicit user distinction'; END IF;
END
$test$;
SELECT set_config('request.jwt.claim.sub','c0000000-0000-0000-0000-000000000102',true);
DO $test$
BEGIN
 IF public.aura_commit_playlist_refresh('isrc-fixture','00000000-0000-0000-0000-000000000108',1,'[]')->>'status' IS DISTINCT FROM 'not_found' THEN
  RAISE EXCEPTION 'ISRC refresh crossed ownership boundary'; END IF;
END
$test$;
ROLLBACK;
