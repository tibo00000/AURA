-- Run against an isolated database with the project roles and auth.uid() stub.
BEGIN;
INSERT INTO auth.users(id) VALUES
 ('00000000-0000-4000-8000-000000000001'),('00000000-0000-4000-8000-000000000002');
SET LOCAL ROLE service_role;
DO $test$
DECLARE
 a uuid:='00000000-0000-4000-8000-000000000001';
 b uuid:='00000000-0000-4000-8000-000000000002';
 row jsonb:=jsonb_build_object('track_id','track:local:42','isrc','FRABC2600001',
   'audio_sha256',repeat('a',64),'size_bytes',100,'verified_at','2026-12-01T10:00:00Z',
   'metadata','{"title":"Private import"}'::jsonb);
 newer jsonb;
BEGIN
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(row));
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(row));
 PERFORM public.aura_sync_personal_audio_catalogue(b,jsonb_build_array(row));
 ASSERT (SELECT count(*) FROM public.user_audio_catalogue_assets)=2,'owner scoped idempotence';
 newer:=jsonb_set(jsonb_set(row,'{isrc}','"FRABC2600002"'),'{verified_at}','"2026-12-02T10:00:00Z"');
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(newer));
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(row));
 ASSERT (SELECT isrc FROM public.user_audio_catalogue_assets WHERE user_id=a)='FRABC2600002','stale verification ignored';
 PERFORM public.aura_sync_personal_audio_catalogue(a,'[]',ARRAY['track:local:42'],'2026-12-01T10:00:00Z');
 ASSERT (SELECT available FROM public.user_audio_catalogue_assets WHERE user_id=a),'stale missing snapshot ignored';
 PERFORM public.aura_sync_personal_audio_catalogue(a,'[]',ARRAY['track:local:42'],'2026-12-03T10:00:00Z');
 ASSERT NOT (SELECT available FROM public.user_audio_catalogue_assets WHERE user_id=a),'confirmed missing disabled';
 ASSERT (SELECT available FROM public.user_audio_catalogue_assets WHERE user_id=b),'other owner untouched';
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(newer));
 BEGIN
  PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(
    jsonb_set(newer,'{metadata}','{"title":"Must roll back"}'),jsonb_set(newer,'{size_bytes}','0')));
  RAISE EXCEPTION 'Invalid audio accepted';
 EXCEPTION WHEN check_violation THEN NULL;
 END;
 ASSERT (SELECT metadata->>'title' FROM public.user_audio_catalogue_assets WHERE user_id=a)='Private import','entire batch atomic';
END;
$test$;
RESET ROLE;
DO $test$
BEGIN
 ASSERT (SELECT relrowsecurity FROM pg_class WHERE oid='public.user_audio_catalogue_assets'::regclass),'RLS enabled';
 ASSERT NOT has_table_privilege('anon','public.user_audio_catalogue_assets','SELECT'),'anon denied';
 ASSERT NOT has_table_privilege('authenticated','public.user_audio_catalogue_assets','INSERT,UPDATE,DELETE'),'client writes denied';
 ASSERT NOT has_function_privilege('authenticated','public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz)','EXECUTE'),'client RPC denied';
 ASSERT NOT has_function_privilege('anon','public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz)','EXECUTE'),'anon RPC denied';
 ASSERT NOT (SELECT prosecdef FROM pg_proc WHERE oid='public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz)'::regprocedure),'security invoker';
END;
$test$;
SET LOCAL ROLE authenticated;
SELECT set_config('request.jwt.claim.sub','00000000-0000-4000-8000-000000000001',true);
DO $test$
BEGIN
 ASSERT (SELECT count(*) FROM public.user_audio_catalogue_assets)=1,'A reads only own import';
 ASSERT (SELECT bool_and(user_id=auth.uid()) FROM public.user_audio_catalogue_assets),'A ownership enforced';
 BEGIN
  PERFORM public.aura_sync_personal_audio_catalogue(auth.uid(),'[]');
  RAISE EXCEPTION 'Client RPC accepted';
 EXCEPTION WHEN insufficient_privilege THEN NULL;
 END;
END;
$test$;
SELECT set_config('request.jwt.claim.sub','00000000-0000-4000-8000-000000000002',true);
DO $test$
BEGIN
 ASSERT (SELECT count(*) FROM public.user_audio_catalogue_assets)=1,'B reads only own import';
 ASSERT (SELECT isrc FROM public.user_audio_catalogue_assets)='FRABC2600001','B state unchanged';
END;
$test$;
SELECT set_config('request.jwt.claim.sub','',true);
DO $test$
BEGIN
 ASSERT (SELECT count(*) FROM public.user_audio_catalogue_assets)=0,'missing subject has no access';
 RAISE NOTICE 'Personal audio catalogue SQL assertions passed';
END;
$test$;
ROLLBACK;
