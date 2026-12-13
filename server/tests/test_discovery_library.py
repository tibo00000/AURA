import asyncio
from copy import deepcopy
import hashlib
import json
from types import SimpleNamespace

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.api.routes import sync_files, weekly_mix
from app.core.auth import AuthenticatedUser, get_current_user
from app.services.discovery_library import promote, migrate_visibility
from app.services.weekly_mix import WeeklyMix
from app.services import download_service as downloads
from tests.test_catalogue_metadata_conservation import isolated_storage, catalogue_track, PRIMARY, GUEST, TRACK
from tests.native_cache_fixture import register_native
from tests.test_download_job_security import service, row, A


def seed(tmp_path):
    audio=tmp_path/'fixture.mp3';audio.write_bytes(b'ID3-SYNTHETIC-DISCOVERY')
    assert register_native('owner',TRACK,audio, title='Song',artist_name='Artist',
        artists=[PRIMARY,GUEST],recording_metadata={'isrc':'FRABC2400001'},discovery_only=True)
    return sync_files._paths('owner',TRACK)


def test_discovery_copy_is_playable_but_not_library_and_never_marks_shared_cache(tmp_path):
    audio,metadata=seed(tmp_path)
    assert WeeklyMix.playable('owner',TRACK)
    assert json.loads(metadata.read_text())['library_visible'] is False
    cached=downloads._find_globally_cached_track(TRACK)
    assert cached and 'library_visible' not in cached[1] and 'library_added_explicitly' not in cached[1]


def test_promotion_preserves_isrc_guests_audio_and_is_idempotent(tmp_path):
    audio,path=seed(tmp_path)
    before=json.loads(path.read_text());witness=(audio.stat().st_ino,audio.read_bytes())
    cached=downloads._find_globally_cached_track(TRACK)[0]
    receipt=cached.with_suffix('.json').read_bytes()
    result=promote('owner',TRACK)
    assert result=={**before,'library_visible':True,'library_added_explicitly':True}
    assert result['recording_metadata']['isrc']=='FRABC2400001' and result['artists']==[PRIMARY,GUEST]
    promoted=path.read_bytes();promote('owner',TRACK)
    assert path.read_bytes()==promoted and witness==(audio.stat().st_ino,audio.read_bytes())
    assert cached.with_suffix('.json').read_bytes()==receipt


def test_explicit_download_reuses_hidden_cache_and_promotes_only_requesting_account(tmp_path):
    audio,path=seed(tmp_path)
    cached=downloads._find_globally_cached_track(TRACK)
    assert downloads._link_cached_track_to_user('owner',TRACK,*cached)
    assert json.loads(path.read_text())['library_visible'] is True
    assert downloads._link_cached_track_to_user('other',TRACK,*cached,{'_discovery_only':True})
    assert json.loads(sync_files._paths('other',TRACK)[1].read_text())['library_visible'] is False


def test_promotion_notifies_actual_personal_key_when_requested_through_alias(tmp_path,monkeypatch):
    from app.services import personal_audio_catalogue
    _,path=seed(tmp_path)
    events=[]
    monkeypatch.setattr(personal_audio_catalogue,'notify_personal',lambda base,owner,identifier:events.append((base,owner,identifier)))
    promote('owner','trk_deezer_10')
    assert events==[(path.parent.parent,'owner',TRACK)]


def test_changing_audio_version_is_not_an_implicit_library_addition(tmp_path):
    _,path=seed(tmp_path)
    replacement=tmp_path/'replacement.mp3';replacement.write_bytes(b'ID3-SYNTHETIC-OTHER-VERSION')
    assert register_native('owner',TRACK,replacement,operation_type='manual_reassign',title='Song')
    assert json.loads(path.read_text())['library_visible'] is False


def test_real_create_job_reuses_completed_job_and_adopts_its_hidden_copy(service,tmp_path,monkeypatch):
    instance,db=service
    audio=tmp_path/'source.mp3';audio.write_bytes(b'ID3-SYNTHETIC-CACHED')
    assert register_native(A,TRACK,audio,discovery_only=True)
    job=row(status='succeeded');job['track_id']=TRACK;db.rows=[job]
    (downloads.DOWNLOADS_DIR/'job_1.mp3').write_bytes(audio.read_bytes())
    def no_new_download(*args):pytest.fail('Cached adoption must not start audio acquisition')
    monkeypatch.setattr(instance,'_start_download_task',no_new_download)
    result=asyncio.run(instance.create_job(A,TRACK))
    assert result.id=='job_1' and result.status=='succeeded'
    assert json.loads(sync_files._paths(A,TRACK)[1].read_text())['library_visible'] is True


def test_authenticated_add_cannot_claim_another_accounts_mix(tmp_path,monkeypatch):
    seed(tmp_path)
    service=WeeklyMix(SimpleNamespace())
    service.save(dict(owner='owner',seen=[TRACK],tracks=[]))
    monkeypatch.setattr(weekly_mix,'service',service)
    app=FastAPI();app.include_router(weekly_mix.router)
    with TestClient(app) as client:
        assert client.post('/me/weekly-mix/library',json={'track_id':TRACK}).status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id='other',token='synthetic')
        assert client.post('/me/weekly-mix/library',json={'track_id':TRACK,'owner':'owner'}).status_code==404
        assert not json.loads(sync_files._paths('owner',TRACK)[1].read_text())['library_visible']
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id='owner',token='synthetic')
        response=client.post('/me/weekly-mix/library',json={'track_id':TRACK})
        assert response.status_code==200 and response.json()['data']['library_visible'] is True


def test_legacy_conversion_protects_likes_playlists_manual_edits_and_explicit_additions(tmp_path):
    identifiers=['liked','playlist','explicit','manual','discovery','private']
    originals={}
    for tid in identifiers:
        audio,path=sync_files._paths('owner',tid);audio.write_bytes(b'SYNTHETIC-'+tid.encode())
        data=dict(track_id=tid,cache_origin='native_v1',isrc='FRABC2400001',artists=[PRIMARY,GUEST])
        if tid=='explicit':data['library_added_explicitly']=True
        if tid=='manual':data['metadata_provenance']={'title':['manual']}
        if tid=='private':data.pop('cache_origin')
        path.write_text(json.dumps(data));originals[tid]=(deepcopy(data),audio.read_bytes(),audio.stat().st_ino)
    calls=[]
    class Query:
        def __init__(self,table):self.table=table
        def select(self,*args):return self
        def eq(self,key,value):calls.append((self.table,key,value));return self
        def range(self,*args):return self
        def execute(self):return SimpleNamespace(data={'likes':[{'track_id':'liked'}],
            'playlists':[{'id':'p'}],'playlist_items':[{'track_id':'playlist'}]}[self.table])
    state=dict(owner='owner',seen=identifiers,tracks=[])
    saved=[]
    migrate_visibility(state,SimpleNamespace(supabase=SimpleNamespace(table=Query)),lambda data:saved.append(deepcopy(data)))
    assert saved[0]['visibility_version']==1
    assert ('likes','user_id','owner') in calls and ('playlists','user_id','owner') in calls
    assert ('playlist_items','playlist_id','p') in calls
    for tid,(data,content,inode) in originals.items():
        audio,path=sync_files._paths('owner',tid)
        expected={**data,'library_visible':False} if tid=='discovery' else data
        assert json.loads(path.read_text())==expected
        assert (audio.read_bytes(),audio.stat().st_ino)==(content,inode)
    calls.clear();migrate_visibility(state,None,lambda _:pytest.fail('Already converted'))
    assert not calls


def test_previously_proposed_hidden_tracks_can_return_but_negative_feedback_excludes_them(tmp_path,monkeypatch):
    seed(tmp_path)
    service=WeeklyMix(SimpleNamespace())
    state=dict(owner='owner',profile=dict(known_ids=[],known_titles=[]),seen=[TRACK],
        seen_isrc=['FRABC2400001'],tracks=[],feedback={})
    class Query:
        def select(self,*args):return self
        def eq(self,*args):return self
        def range(self,*args):return self
        def execute(self):return SimpleNamespace(data=[])
    service.downloads=SimpleNamespace(supabase=SimpleNamespace(table=lambda _:Query()))
    ids,index=service.exclusions(state)
    from app.services.weekly_mix import _exclude_music
    assert TRACK not in ids and not _exclude_music(index,'FRABC2400001','song')
    state['feedback']={TRACK:dict(value=-1,isrc='FRABC2400001')}
    ids,index=service.exclusions(state)
    assert TRACK in ids and _exclude_music(index,'FRABC2400001','another title')
    # This is a recommendation preference, never an audio access/download ban.
    assert service.playable('owner',TRACK)
    cached=downloads._find_globally_cached_track(TRACK)
    assert downloads._link_cached_track_to_user('owner',TRACK,*cached)


def test_positive_feedback_adds_to_library_without_liking_and_negative_can_be_undone(tmp_path):
    _,path=seed(tmp_path)
    service=WeeklyMix(SimpleNamespace())
    service.save(dict(owner='owner',seen=[TRACK],tracks=[dict(id=TRACK,isrc='GBDUW0000059')]))
    assert asyncio.run(service.feedback('other',TRACK))==dict(eligible=False,value=0)
    asyncio.run(service.feedback('owner',TRACK,-1))
    assert service.read('owner')['feedback'][TRACK]['value']==-1
    assert service.read('owner')['feedback'][TRACK]['isrc']=='FRABC2400001'
    assert json.loads(path.read_text())['library_visible'] is False
    asyncio.run(service.feedback('owner',TRACK,0))
    assert TRACK not in service.read('owner')['feedback']
    asyncio.run(service.feedback('owner',TRACK,1))
    assert json.loads(path.read_text())['library_visible'] is True
    assert 'is_liked' not in json.loads(path.read_text())
