BEGIN;
INSERT INTO auth.users(id) VALUES ('00000000-0000-4000-8000-000000000001'),('00000000-0000-4000-8000-000000000002');
SET LOCAL ROLE service_role;
DO $test$
DECLARE
 a uuid:='00000000-0000-4000-8000-000000000001';
 b uuid:='00000000-0000-4000-8000-000000000002';
 r jsonb:=jsonb_build_object('track_id','native-without-isrc','audio_sha256',repeat('a',64),
 'size_bytes',42,'verified_at','2026-12-01T10:00:00Z','metadata','{"library_visible":true}'::jsonb,
 'cloud_acquired_at','2026-11-30T12:00:00Z');
BEGIN
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(r));
 PERFORM public.aura_sync_personal_audio_catalogue(b,jsonb_build_array(r-'cloud_acquired_at'));
 ASSERT (SELECT isrc IS NULL FROM public.user_audio_catalogue_assets WHERE user_id=a),'ISRC optional';
 ASSERT (SELECT cloud_acquired_at IS NULL FROM public.user_audio_catalogue_assets WHERE user_id=b),'legacy not dated now';
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(jsonb_set(r,'{verified_at}','"2026-12-02T10:00:00Z"')));
 ASSERT (SELECT cloud_acquired_at='2026-11-30T12:00:00Z' FROM public.user_audio_catalogue_assets WHERE user_id=a),'verification keeps acquisition';
 PERFORM public.aura_sync_personal_audio_catalogue(a,jsonb_build_array(jsonb_set(r,'{cloud_acquired_at}','"2026-12-01T00:00:00Z"')));
 ASSERT (SELECT cloud_acquired_at='2026-11-30T12:00:00Z' FROM public.user_audio_catalogue_assets WHERE user_id=a),'stale event cannot reorder';
END;
$test$;
RESET ROLE;
SET LOCAL ROLE authenticated;
SET LOCAL request.jwt.claim.sub='00000000-0000-4000-8000-000000000001';
DO $test$
BEGIN
 ASSERT (SELECT count(*) FROM public.user_audio_catalogue_assets)=1,'RLS still owner only';
 ASSERT NOT has_function_privilege('authenticated','public.aura_sync_personal_audio_catalogue(uuid,jsonb,text[],timestamptz)','EXECUTE'),'RPC server only after replacement';
 ASSERT NOT has_table_privilege('authenticated','public.user_audio_catalogue_assets','INSERT,UPDATE,DELETE'),'no client writes';
 ASSERT NOT has_table_privilege('anon','public.user_audio_catalogue_assets','SELECT'),'anon denied';
END;
$test$;
RESET ROLE;
ROLLBACK;
