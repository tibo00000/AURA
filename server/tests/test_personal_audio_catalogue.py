"""Private imports remain owner-scoped and require both audio and a stored ISRC."""
import json
from copy import deepcopy
from types import SimpleNamespace

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.core.auth import AuthenticatedUser, get_current_user
from app.services.download_cache import key
from app.services.personal_audio_catalogue import (
    PersonalAudioCatalogue, notifications, notify_personal, owner_directory,
)

A='00000000-0000-4000-8000-000000000001'
B='00000000-0000-4000-8000-000000000002'


class Database:
    def __init__(self):
        self.rows={}
        self.fail=False
        self.on_write=None
        self.calls=[]
        self.filters=[]

    def rpc(self,name,params):
        assert name=='aura_sync_personal_audio_catalogue'
        self.calls.append(deepcopy(params))
        def execute():
            if self.fail:raise RuntimeError('SQL unavailable')
            owner=params['p_user_id']
            for row in params['p_rows']:
                self.rows[owner,row['track_id']]=dict(row,user_id=owner,available=True)
            for identifier in params['p_missing']:
                self.rows[owner,identifier]['available']=False
            if self.on_write:
                action,self.on_write=self.on_write,None
                action()
            return SimpleNamespace(data=dict(applied=len(params['p_rows'])))
        return SimpleNamespace(execute=execute)

    def table(self,name):
        assert name=='user_audio_catalogue_assets'
        db=self
        class Query:
            def __init__(self):self.filters={};self.start=0;self.maximum=1000;self.after=None;self.nonnull=[];self.orders=[]
            def select(self,fields):return self
            def order(self,field,desc=False):self.orders.append((field,desc));return self
            @property
            def not_(self):return self
            def is_(self,field,value):assert value=='null';self.nonnull.append(field);return self
            def eq(self,field,value):self.filters[field]=value;db.filters.append((field,value));return self
            def range(self,start,end):self.start=start;self.maximum=end-start+1;return self
            def limit(self,maximum):self.maximum=maximum;return self
            def gt(self,field,value):assert field=='track_id';self.after=value;return self
            def execute(self):
                def value(row,k):
                    if k=='metadata->>library_visible':return str(row['metadata']['library_visible']).lower()
                    return row.get(k)
                rows=[r for _,r in sorted(db.rows.items())
                    if all(value(r,k)==v for k,v in self.filters.items()) and all(r.get(k) is not None for k in self.nonnull)
                    and (self.after is None or r['track_id']>self.after)]
                for field,desc in reversed(self.orders):rows.sort(key=lambda r:r.get(field) or '',reverse=desc)
                return SimpleNamespace(data=rows[self.start:self.start+self.maximum])
        return Query()


def imported(base,owner,identifier='track:local:42',**overrides):
    root=owner_directory(base,owner);root.mkdir(parents=True,exist_ok=True)
    data=dict(track_id=identifier,title='Imported',artist_name='Artist',album_title='Album',
        isrc='FRABC2600001',library_visible=True,source_hint={'token':'private-secret'})
    data.update(overrides)
    path=root/(key(identifier)+'.json')
    path.write_text(json.dumps(data))
    path.with_suffix('.audio').write_bytes(b'actual private audio '+owner.encode())
    return path


def test_snapshot_requires_owner_audio_and_stored_isrc_without_global_identity(tmp_path):
    imported(tmp_path,A)
    imported(tmp_path,B,title='Other owner')
    imported(tmp_path,A,'track:local:no-isrc',isrc=None)
    absent=imported(tmp_path,A,'track:local:absent');absent.with_suffix('.audio').unlink()
    corrupt=imported(tmp_path,A,'track:local:corrupt');corrupt.write_text('[]')
    (tmp_path/'_catalogue_v1').mkdir()
    (tmp_path/'_catalogue_v1'/'metadata-only.json').write_text('{"isrc":"FRABC2600001"}')
    service=PersonalAudioCatalogue(tmp_path,Database())
    rows=service.snapshot(A)
    assert len(rows)==2 and rows[0]['track_id']=='track:local:42'
    assert rows[0]['metadata']['title']=='Imported'
    assert 'private-secret' not in str(rows) and 'user_id' not in rows[0]
    assert not list(tmp_path.glob('_audio_cache*'))
    service.sync(A,force=True)
    assert len(service.available(A,service.db)['items'])==1  # /imports still requires ISRC.


def native(base,owner,identifier,date,**overrides):
    import hashlib
    path=imported(base,owner,identifier,cloud_acquired_at=date,cache_origin='native_v1',**overrides)
    data=json.loads(path.read_text());data['cache_sha256']=hashlib.sha256(path.with_suffix('.audio').read_bytes()).hexdigest()
    path.write_text(json.dumps(data));return path


def test_recents_use_own_acquisition_date_not_metadata_updates_and_skip_hidden_or_missing(tmp_path):
    old=native(tmp_path,A,'old','2026-01-01T10:00:00+00:00')
    native(tmp_path,A,'new','2026-01-02T10:00:00+00:00',isrc=None)
    native(tmp_path,A,'hidden','2026-01-03T10:00:00+00:00',library_visible=False)
    missing=native(tmp_path,A,'missing','2026-01-04T10:00:00+00:00')
    imported(tmp_path,A,'private-upload',cloud_acquired_at='2026-01-05T10:00:00+00:00')
    native(tmp_path,B,'other-owner','2026-01-06T10:00:00+00:00')
    imported(tmp_path,A,'undated')
    db=Database();service=PersonalAudioCatalogue(tmp_path,db);service.sync(A,force=True);service.sync(B,force=True)
    missing.with_suffix('.audio').unlink()
    data=json.loads(old.read_text());data.update(isrc='FRABC2600002',updated_at='2026-02-01T00:00:00Z');old.write_text(json.dumps(data))
    service.sync(A,force=True)
    result=service.recent(A,db)
    assert [r['id'] for r in result['items']]==['new','old']
    assert result['items'][1]['cloud_acquired_at']=='2026-01-01T10:00:00+00:00'
    assert all(term not in str(result) for term in ('sha256','source_hint',A,B,'private-secret'))
    old.with_suffix('.audio').write_bytes(b'changed')
    assert [r['id'] for r in service.recent(A,db)['items']]==['new']


def test_owner_scope_retries_and_revokes_deleted_or_changed_audio(tmp_path):
    path=imported(tmp_path,A)
    imported(tmp_path,B)
    db=Database();service=PersonalAudioCatalogue(tmp_path,db)
    notify_personal(tmp_path,A,'track:local:42')
    db.fail=True
    with pytest.raises(RuntimeError):service.sync(A,force=True)
    assert list(notifications(tmp_path).glob('*.json')) and service.last_full is None
    db.fail=False
    assert service.sync(A,force=True)['verified']==1
    assert len(db.rows)==1 and (B,'track:local:42') not in db.rows
    assert service.available(A,db)['items'][0]['source']=='personal_cloud'
    assert service.available(B,db)['items']==[]
    # A changed file is excluded immediately, even before SQL reconciliation.
    path.with_suffix('.audio').write_bytes(b'replacement')
    assert service.available(A,db)['items']==[]
    service.sync(A,force=True)
    assert len(service.available(A,db)['items'])==1
    path.with_suffix('.audio').unlink()
    service.sync(A,force=True)
    assert not db.rows[A,'track:local:42']['available']
    assert path.exists()  # Indexing never removes personal files or metadata.


def test_notification_race_and_new_isrc_are_preserved(tmp_path):
    imported(tmp_path,A)
    db=Database();service=PersonalAudioCatalogue(tmp_path,db)
    notify_personal(tmp_path,A,'track:local:42')
    def update():
        imported(tmp_path,A,isrc='FRABC2600002',library_visible=False)
        notify_personal(tmp_path,A,'track:local:42')
    db.on_write=update
    service.sync(A)
    assert list(notifications(tmp_path).glob('*.json'))
    assert service.available(A,db)['items']==[]
    service.sync(A)
    assert not list(notifications(tmp_path).glob('*.json'))
    item=service.available(A,db)['items'][0]
    assert item['isrc']=='FRABC2600002' and item['library_visible'] is False


def test_full_reconciliation_only_scans_known_or_notified_owners(tmp_path):
    imported(tmp_path,A)
    imported(tmp_path,B)
    db=Database();service=PersonalAudioCatalogue(tmp_path,db)
    assert service.sync()['owners']==0
    notify_personal(tmp_path,A,'track:local:42')
    assert service.sync(force=True)['owners']==1
    assert set(owner for owner,_ in db.rows)=={A}
    calls=len(db.calls)
    with pytest.raises(ValueError):PersonalAudioCatalogue(tmp_path/'unmounted',db).sync(force=True)
    assert len(db.calls)==calls and db.rows[A,'track:local:42']['available']


def test_imports_api_requires_jwt_owner_filter_and_safe_projection(tmp_path,monkeypatch):
    from app.api.routes import audio_catalogue as routes
    imported(tmp_path,A)
    imported(tmp_path,B,title='Never disclose')
    db=Database();service=PersonalAudioCatalogue(tmp_path,db)
    service.sync(A,force=True);service.sync(B,force=True)
    monkeypatch.setattr(routes,'personal_service',service)
    def client(token):
        assert token=='synthetic-verified-token'
        return db
    monkeypatch.setattr(routes,'get_user_supabase_client',client)
    app=FastAPI();app.include_router(routes.router)
    with TestClient(app) as http:
        assert http.get('/me/catalogue/audio/imports').status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id=A,token='synthetic-verified-token')
        data=http.get('/me/catalogue/audio/imports').json()['data']
        assert len(data['items'])==1 and ('user_id',A) in db.filters
        assert data['items'][0]['title']=='Imported'
        assert all(term not in str(data) for term in ('Never disclose','sha256','source_hint',A,B))


def test_recents_api_uses_jwt_scoped_client_and_handles_failure(tmp_path,monkeypatch):
    from app.api.routes import audio_catalogue as routes
    native(tmp_path,A,'mine','2026-01-02T00:00:00Z')
    native(tmp_path,B,'other','2026-01-03T00:00:00Z')
    db=Database();service=PersonalAudioCatalogue(tmp_path,db)
    service.sync(A,force=True);service.sync(B,force=True)
    monkeypatch.setattr(routes,'personal_service',service)
    def client(token):
        assert token=='synthetic-verified-token'
        return db
    monkeypatch.setattr(routes,'get_user_supabase_client',client)
    app=FastAPI();app.include_router(routes.router)
    with TestClient(app) as http:
        assert http.get('/me/catalogue/audio/recent').status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id=A,token='synthetic-verified-token')
        result=http.get('/me/catalogue/audio/recent?limit=1')
        assert result.status_code==200
        assert [r['id'] for r in result.json()['data']['items']]==['mine']
        assert ('user_id',A) in db.filters
        assert http.get('/me/catalogue/audio/recent?limit=1000').status_code==422
        monkeypatch.setattr(service,'recent',lambda *args:(_ for _ in ()).throw(RuntimeError('private-secret')))
        error=http.get('/me/catalogue/audio/recent')
        assert error.status_code==503 and 'private-secret' not in error.text
