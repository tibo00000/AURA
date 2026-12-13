"""Weekly discovery with synthetic data; no catalogue, cloud or audio network."""
import asyncio
from datetime import datetime
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock
from zoneinfo import ZoneInfo

import pytest
from fastapi import FastAPI, HTTPException
from fastapi.testclient import TestClient

from app.services import weekly_mix as module
from app.services.weekly_mix import WeeklyMix, week_key, title_key
from app.domain.musical_identity import MusicalPresenceIndex
from app.core.auth import AuthenticatedUser, get_current_user
from tests.test_download_job_security import service, row, A, B
from app.services.exceptions import NotFound, Conflict


PROFILE = dict(artists=[{'name':'Synthetic artist','deezer_id':'1'}], known_ids=[], known_titles=[])


@pytest.fixture
def mix(tmp_path, monkeypatch):
    monkeypatch.setattr(module, '_base_dir', lambda: tmp_path)
    result = WeeklyMix(SimpleNamespace())
    return result


def state(mix, owner='owner', count=0, status='preparing'):
    data = dict(owner=owner, profile=PROFILE, next_profile=PROFILE, seen=[], week=week_key(),
        status=status, tracks=[dict(id=f'track:deezer:{i}', title=f'Song {i}', job_id=f'job_{i}',
            source_hint={'resolved_video_id':'synthetic'}, available=True) for i in range(count)],
        candidates=[], attempts=0, requested_at=0)
    mix.save(data)
    return data


@pytest.mark.parametrize('day,hour,expected',[(1,5,'2026-05-25'),(1,6,'2026-06-01'),(7,23,'2026-06-01')])
def test_monday_six_am_boundary(day,hour,expected):
    assert week_key(datetime(2026,6,day,hour,tzinfo=ZoneInfo('Europe/Paris')))==expected


def test_title_exclusions_are_conservative_not_recording_merges():
    assert title_key('Song (feat. Guest)')==title_key('Song')
    assert title_key('Song feat. Guest')==title_key('Song')


def test_public_counts_actual_files_and_invalidates_previous_period(mix,monkeypatch):
    data=state(mix,count=30,status='ready')
    monkeypatch.setattr(mix,'playable',lambda owner,identifier:identifier!='track:deezer:2')
    current=asyncio.run(mix.public(data))
    assert current['status']=='incomplete' and current['ready_count']==29 and current['tracks']==[]
    assert current['generation_id'] and current['verified_at'] and current['valid_until']
    data['week']='2026-01-05'
    previous=asyncio.run(mix.public(data))
    assert previous['status']=='pending' and previous['ready_count']==0
    assert previous['generation_id']!=current['generation_id']


def test_week_validity_keeps_six_am_across_dst():
    from app.services.weekly_mix import validity_end
    assert validity_end('2026-03-23')=='2026-03-30T06:00:00+02:00'
    assert validity_end('2026-10-19')=='2026-10-26T06:00:00+01:00'


@pytest.mark.parametrize('count,status,exists,ready',[(29,'ready',True,False),(30,'preparing',True,False),
    (30,'ready',False,False),(30,'ready',True,True)])
def test_only_thirty_physically_playable_tracks_are_exposed(mix,monkeypatch,count,status,exists,ready):
    monkeypatch.setattr(mix,'playable',lambda *args:exists)
    result=asyncio.run(mix.public(state(mix,count=count,status=status)))
    assert (result['status']=='ready') is ready
    assert len(result['tracks'])==(30 if ready else 0)
    assert all('job_id' not in track and 'source_hint' not in track for track in result['tracks'])


def test_owner_storage_is_isolated_and_wrong_owner_record_refused(mix):
    state(mix,owner=A)
    assert mix.read(B) is None and mix.path(A)!=mix.path(B)
    assert mix.read(A)['owner']==A
    mix.path(A).write_text('{"owner":"other"}')
    with pytest.raises(ValueError):mix.read(A)


def test_manual_first_request_is_persisted_and_parallel_refresh_coalesces(mix):
    asyncio.run(mix.register(A,PROFILE,force=True))
    before=mix.path(A).read_bytes()
    asyncio.run(mix.register(A,PROFILE,force=True))
    assert mix.path(A).read_bytes()==before


def test_manual_refresh_preserves_seen_tracks_and_freezes_current_profile(mix,monkeypatch):
    monkeypatch.setattr(mix,'playable',lambda *args:True)
    data=state(mix,count=30,status='ready')
    data['seen']=[t['id'] for t in data['tracks']]
    mix.save(data)
    new=dict(PROFILE,known_ids=['known'])
    result=asyncio.run(mix.register('owner',new,force=True))
    assert not result['tracks'] and result['status']=='pending'
    assert len(mix.read('owner')['seen'])==30
    later=dict(PROFILE,known_ids=['became-known-after-selection'])
    asyncio.run(mix.register('owner',later))
    assert mix.read('owner')['profile']==new
    assert mix.read('owner')['next_profile']==later


def test_current_acquisitions_are_not_mistaken_for_preexisting_library(mix,monkeypatch):
    data=state(mix,count=1)
    monkeypatch.setattr(module,'_list_playable_sync_files',lambda owner:[
        {'track_id':data['tracks'][0]['id'],'title':'Song 0'}, {'track_id':'old','title':'Old'}])
    query=MagicMock()
    query.select.return_value=query;query.eq.return_value=query;query.range.return_value=query
    query.execute.return_value=SimpleNamespace(data=[])
    mix.downloads=SimpleNamespace(supabase=SimpleNamespace(table=lambda _:query))
    ids,titles=mix.exclusions(data)
    assert data['tracks'][0]['id'] not in ids and 'song 0' not in titles.keys
    assert 'old' in ids and 'old' in titles.keys


def test_pending_admission_can_resume_after_uncertain_sql_response(mix,monkeypatch):
    data=state(mix)
    data['admission']=dict(id='new',title='New',source_hint={'title':'New'},available=False)
    mix.save(data)
    monkeypatch.setattr(mix,'playable',lambda *args:False)
    create=AsyncMock(side_effect=TimeoutError())
    mix.downloads=SimpleNamespace(create_job=create)
    with pytest.raises(TimeoutError):asyncio.run(mix.finish_admission(data))
    assert mix.read('owner')['admission']['id']=='new'
    create.side_effect=None;create.return_value=SimpleNamespace(id='job_reserved')
    asyncio.run(mix.finish_admission(mix.read('owner')))
    assert mix.read('owner')['admission'] is None
    assert mix.read('owner')['tracks'][0]['job_id']=='job_reserved'


def test_ready_mix_with_removed_file_is_locked_again(mix,monkeypatch):
    state(mix,count=30,status='ready')
    monkeypatch.setattr(mix,'playable',lambda *args:False)
    asyncio.run(mix.step('owner'))
    assert mix.read('owner')['status']=='failed'
    assert not asyncio.run(mix.public(mix.read('owner')))['tracks']


def test_background_resume_uses_lifecycle_owner_and_active_attempt_guards(service,monkeypatch):
    downloads,db=service
    db.rows=[row(status='running')]
    start=MagicMock();monkeypatch.setattr(downloads,'_start_download_task',start)
    result=asyncio.run(downloads.resume_background_job(A,'job_1',{'title':'Song'}))
    assert result.status=='queued' and start.call_count==1
    mutations=len(db.mutations)
    with pytest.raises(NotFound):asyncio.run(downloads.resume_background_job(B,'job_1',{}))
    assert len(db.mutations)==mutations
    downloads._attempts['job_1']=SimpleNamespace()
    asyncio.run(downloads.resume_background_job(A,'job_1',{}))
    assert start.call_count==1
    downloads._attempts.clear()


@pytest.mark.parametrize('extra',[{'playlist_acquisition':True},{'operation_type':'manual_reassign'}])
def test_background_resume_never_takes_over_playlist_or_manual_replacement(service,extra):
    downloads,db=service
    db.rows=[row(status='running',**extra)]
    with pytest.raises(Conflict):asyncio.run(downloads.resume_background_job(A,'job_1',{}))
    assert not db.mutations


def test_routes_require_session_and_use_only_authenticated_owner(mix,monkeypatch):
    from app.api.routes import weekly_mix as routes
    monkeypatch.setattr(routes,'service',mix)
    app=FastAPI();app.include_router(routes.router)
    with TestClient(app) as client:
        assert client.get('/me/weekly-mix').status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id=A,token='synthetic')
        response=client.post('/me/weekly-mix',json={**PROFILE,'owner':B})
        assert response.status_code==200
        assert mix.read(A) and mix.read(B) is None
        assert response.json()['data']['tracks']==[]


def test_full_generation_resumes_after_restart_and_publishes_only_complete_mix(mix,monkeypatch):
    from app.core.aura_id_codec import build_aura_id
    from app.services.playlist_acquisition import PlaylistAcquisitionWorker
    identifiers = [build_aura_id('track', 'deezer', str(i)) for i in range(1, 36)]
    available, jobs, admitted = set(), {}, []
    monkeypatch.setattr(WeeklyMix, 'playable', staticmethod(lambda owner, tid: tid in available))
    monkeypatch.setattr(WeeklyMix, 'exclusions', lambda self, data: (set(), MusicalPresenceIndex()))
    async def candidates(self, data, excluded, titles):
        return [dict(id=tid, deezer_id=str(i+1)) for i, tid in enumerate(identifiers)]
    monkeypatch.setattr(WeeklyMix, 'candidates', candidates)
    metadata = []
    def authorize(self, intent):
        metadata.append(intent['metadata'])
        return {'resolved_video_id':'synthetic01', 'artists':intent['metadata']['artists']}
    monkeypatch.setattr(PlaylistAcquisitionWorker, '_authorized_hint', authorize)
    async def get_track(tid):
        return dict(id=int(tid), title=f'Song {tid}', duration=180, isrc=f'ISRC{tid}',
            artist={'id':1,'name':'Main'}, album={'title':'Album'},
            contributors=[{'id':1,'name':'Main','role':'Main'}, {'id':2,'name':'Guest','role':'Featured'}])
    async def create(owner, tid, source_hint):
        persisted = mix.read(owner)
        assert persisted['admission']['id'] == tid  # durable BEFORE admission
        assert not asyncio.current_task().cancelled()
        job = SimpleNamespace(id=f'job_{len(admitted)}', status='running')
        jobs[job.id] = job; admitted.append(tid)
        return job
    downloads = SimpleNamespace(deezer_client=SimpleNamespace(get_track=get_track), create_job=create,
        get_job=lambda owner,jid: jobs[jid], resume_background_job=AsyncMock(),
        settings=SimpleNamespace(playlist_authorized_audio_manifest='',playlist_audio_source_mode='automatic'))
    mix.downloads=downloads
    asyncio.run(mix.register(A,PROFILE))
    worker=mix
    for iteration in range(16):
        asyncio.run(worker.step(A))
        data=worker.read(A)
        pending=[t for t in data['tracks'] if not t['available']]
        assert len(pending)<=2 and data['attempts']<=45
        public=asyncio.run(worker.public(data))
        if iteration<15:
            assert public['status']!='ready' and public['tracks']==[]
        for track in pending:available.add(track['id'])
        if iteration==3:
            worker=WeeklyMix(downloads)  # process-local state is lost, durable state remains
    result=asyncio.run(worker.public(worker.read(A)))
    assert result['status']=='ready' and len(result['tracks'])==30
    assert len(set(admitted))==len(admitted)==30
    assert set(worker.read(A)['seen'])==set(admitted)
    assert metadata and len(metadata[0]['artists'])==2
    assert metadata[0]['artists'][1]['role']=='featured'
    data=worker.read(A);data['requested_at']=0;worker.save(data)
    asyncio.run(worker.register(A,PROFILE,force=True))
    assert worker.read(A)['seen']==admitted and worker.read(A)['status']=='pending'


def test_week_change_uses_latest_profile_without_client_request(mix,monkeypatch):
    data=state(mix,status='ready')
    data.update(week='2026-01-05',next_profile=dict(PROFILE,known_ids=['newly-known']),seen=['old-mix'])
    mix.save(data)
    received=[]
    def exclusions(data):
        received.append(data['profile'])
        return set(),MusicalPresenceIndex()
    monkeypatch.setattr(mix,'exclusions',exclusions)
    monkeypatch.setattr(mix,'candidates',AsyncMock(return_value=[]))
    asyncio.run(mix.step('owner'))
    assert received[0]['known_ids']==['newly-known']
    assert mix.read('owner')['week']==week_key() and mix.read('owner')['seen']==['old-mix']


def test_duplicate_ids_never_unlock_a_corrupt_mix(mix,monkeypatch):
    data=state(mix,count=30,status='ready')
    data['tracks'][-1]=data['tracks'][0]
    monkeypatch.setattr(mix,'playable',lambda *args:True)
    assert not asyncio.run(mix.public(data))['tracks']


def test_global_streamable_cache_does_not_skip_personal_link_admission(mix,monkeypatch,tmp_path):
    from app.api.routes import sync_files
    from app.core.aura_id_codec import build_aura_id
    monkeypatch.setattr(sync_files,'_base_dir',lambda:tmp_path)
    tid=build_aura_id('track','deezer','123')
    # No personal pair: a streamable cache elsewhere must still pass create_job,
    # which publishes a personal link through the regular lifecycle.
    assert not mix.playable(A,tid)

    data=state(mix,owner=A)
    data['admission']=dict(id=tid,source_hint={'artists':[]},available=False)
    mix.save(data)
    mix.downloads=SimpleNamespace(create_job=AsyncMock(return_value=SimpleNamespace(id='job_cached')))
    asyncio.run(mix.finish_admission(data))
    mix.downloads.create_job.assert_awaited_once()
    audio,metadata=sync_files._paths(A,tid)
    audio.write_bytes(b'synthetic-not-real-audio')
    metadata.write_text('{"track_id":'+__import__('json').dumps(tid)+'}')
    assert mix.playable(A,tid) and not mix.playable(B,tid)
    metadata.unlink()
    assert not mix.playable(A,tid)


def test_runtime_starts_and_stops_weekly_scheduler(monkeypatch):
    from app import main
    from app.api.routes import downloads, weekly_mix
    started=asyncio.Event()
    async def run():
        started.set()
        await asyncio.Event().wait()
    scheduler=SimpleNamespace(stopping=asyncio.Event(),run=run)
    downloader=SimpleNamespace(shutdown=AsyncMock())
    monkeypatch.setattr(weekly_mix,'service',scheduler)
    monkeypatch.setattr(downloads,'download_service',downloader)
    monkeypatch.setattr(main,'settings',SimpleNamespace(app_env='production',
        enable_playlist_acquisition_worker=False,enable_startup_recovery=False,enable_cache_backfill=False))
    monkeypatch.setattr(__import__('app.services.metadata_transition',fromlist=['resume_transitions']),
        'resume_transitions',AsyncMock())
    downloader.deezer_client=SimpleNamespace()
    async def scenario():
        async with main.lifespan(main.app):
            await asyncio.wait_for(started.wait(),1)
        assert scheduler.stopping.is_set()
        downloader.shutdown.assert_awaited_once()
    asyncio.run(scenario())
