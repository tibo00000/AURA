import json
from copy import deepcopy
from types import SimpleNamespace

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.core.aura_id_codec import build_aura_id
from app.core.auth import AuthenticatedUser, get_current_user
from app.services import download_cache
from app.services.audio_catalogue import AudioCatalogue, dirty_directory, verified_row
from app.services.catalogue_cache import CatalogueCache


class Database:
    def __init__(self):
        self.tracks, self.assets, self.calls = {}, {}, []
        self.fail = False
        self.on_write = None

    def rpc(self, name, params):
        assert name == 'aura_sync_audio_catalogue'
        self.calls.append(deepcopy(params))
        def execute():
            if self.fail:
                raise RuntimeError('SQL unavailable')
            for row in params['p_rows']:
                if row['track']:
                    self.tracks[row['track']['id']] = row['track']
                self.assets[row['asset']['storage_key']] = dict(row['asset'],track_id=row['track']['id'] if row['track'] else None,available=True)
            for key in params['p_missing']:
                self.assets[key]['available'] = False
            if self.on_write:
                self.on_write()
                self.on_write = None
            return SimpleNamespace(data=dict(applied=len(params['p_rows']),disabled=len(params['p_missing'])))
        return SimpleNamespace(execute=execute)

    def table(self, name):
        db = self
        class Query:
            maximum = 1000
            after = None
            start = 0
            def select(self, fields):return self
            def order(self, field):return self
            def eq(self, field, value):
                assert field == 'audio_catalogue_assets.available' and value is True
                return self
            def gt(self, field, value):self.after=value;return self
            def range(self, first, last):self.start=first;self.maximum=last-first+1;return self
            def limit(self, number):self.maximum=number;return self
            def execute(self):
                if name == 'audio_catalogue_assets':
                    rows = [dict(storage_key=k) for k in sorted(db.assets)]
                else:
                    rows=[]
                    for key,row in sorted(db.tracks.items()):
                        if self.after and key <= self.after:continue
                        assets=[a for a in db.assets.values() if a['track_id']==key and a['available']]
                        if assets:rows.append(dict(row,audio_catalogue_assets=assets))
                return SimpleNamespace(data=rows[self.start:self.start+self.maximum])
        return Query()


@pytest.fixture
def native(tmp_path):
    source = tmp_path/'native-output.mp3'
    source.write_bytes(b'verified native fixture')
    identifier = 'trk_deezer_123'
    metadata = dict(title='Native song',artist_name='Artist',artist_id=build_aura_id('artist','deezer','9'),
        album_id='album:legacy:slug',album_title='Album',isrc='FRABC2600001',
        source_hint={'token':'never-export','url':'https://audio-secret.invalid'})
    download_cache.publish(tmp_path,identifier,source,metadata)
    return tmp_path,identifier,source,metadata


def test_snapshot_contains_only_verified_audio_not_provider_metadata_or_private_files(native):
    base,identifier,_,_=native
    cache=CatalogueCache(base/'_catalogue_v1')
    cache.remember('track',dict(id=123,title='Native song',album=dict(id=456,title='Album')),detail=True)
    cache.remember('track',dict(id=999,title='Metadata only'),detail=True)
    private=base/'private-user';private.mkdir()
    (private/'private.audio').write_bytes(b'private upload')
    (private/'private.json').write_text(json.dumps(dict(track_id='trk_deezer_999',title='Private')))
    rows=AudioCatalogue(base,Database()).snapshot()
    assert len(rows)==1 and rows[0]['track']['id']==build_aura_id('track','deezer','123')
    assert rows[0]['album']['id']==build_aura_id('album','deezer','456')
    assert 'never-export' not in json.dumps(rows) and 'audio-secret' not in json.dumps(rows)
    assert rows[0]['asset']['storage_track_id']==identifier  # Legacy IDs remain intact on disk.


def test_partial_metadata_does_not_invent_album_or_artist_identity(tmp_path):
    source=tmp_path/'out.mp3';source.write_bytes(b'audio')
    download_cache.publish(tmp_path,'trk_deezer_1',source,dict(title='Song',artist_name='Name only',album_title='Album only'))
    row=verified_row(tmp_path,'trk_deezer_1')
    assert row['track']['artist_id'] is None and row['album'] is None
    assert row['track']['artists']==[]


def test_legacy_local_audio_is_inventoried_without_promoting_its_identity(tmp_path):
    source=tmp_path/'out.mp3';source.write_bytes(b'local audio')
    download_cache.publish(tmp_path,'track:local:42',source,dict(title='Legacy song'))
    db=Database();service=AudioCatalogue(tmp_path,db)
    assert service.sync()['applied']==1
    assert len(db.assets)==1 and len(db.tracks)==0
    assert next(iter(db.assets.values()))['metadata']['title']=='Legacy song'
    assert service.available()['items']==[]


def test_corrupt_provider_metadata_cannot_block_verified_audio(native):
    base,identifier,_,_=native
    path=CatalogueCache(base/'_catalogue_v1').path('track','123')
    path.parent.mkdir(parents=True)
    path.write_text('broken metadata')
    assert AudioCatalogue(base,Database()).snapshot()[0]['track']['id']==build_aura_id('track','deezer','123')


def test_reconciliation_retries_sql_failure_and_removes_missing_audio(native):
    base,identifier,_,_=native
    db=Database();db.fail=True
    service=AudioCatalogue(base,db)
    with pytest.raises(RuntimeError):service.sync()
    assert list(dirty_directory(base).glob('*.json')) and service.last_full is None
    db.fail=False
    assert service.sync()['applied']==1
    assert not list(dirty_directory(base).glob('*.json'))
    assert service.available()['items'][0]['title']=='Native song'
    audio=download_cache.directory(base)/(download_cache.key(identifier)+'.audio')
    audio.unlink()
    assert service.available()['items']==[]  # Stale SQL cannot make it a candidate.
    assert service.sync(force=True)['unavailable']==1
    assert len(db.tracks)==1 and not next(iter(db.assets.values()))['available']


def test_notification_written_during_sql_commit_is_not_lost(native):
    base,identifier,source,metadata=native
    db=Database();service=AudioCatalogue(base,db)
    def replacement():
        source.write_bytes(b'replacement audio')
        download_cache.publish(base,identifier,source,dict(metadata,title='Replaced'))
    db.on_write=replacement
    service.sync()
    assert list(dirty_directory(base).glob('*.json'))
    assert service.available()['items']==[]  # Receipt SHA differs until the next successful sync.
    assert service.sync()['applied']==1
    assert service.available()['items'][0]['title']=='Native song'  # Existing native metadata rules preserve explicit content.
    assert not list(dirty_directory(base).glob('*.json'))


def test_incomplete_storage_inventory_never_disables_sql_rows(native,tmp_path):
    base,_,_,_=native
    db=Database();AudioCatalogue(base,db).sync()
    calls=len(db.calls)
    with pytest.raises(ValueError):AudioCatalogue(tmp_path/'unmounted',db).sync()
    assert len(db.calls)==calls and next(iter(db.assets.values()))['available']


def test_authenticated_read_hides_storage_and_rejects_tampered_audio(native,monkeypatch):
    from app.api.routes import audio_catalogue as routes
    base,identifier,_,_=native
    db=Database();service=AudioCatalogue(base,db);service.sync()
    monkeypatch.setattr(routes,'service',service)
    app=FastAPI();app.include_router(routes.router)
    with TestClient(app) as http:
        assert http.get('/me/catalogue/audio').status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id='own-user',token='synthetic')
        before=len(db.calls)
        data=http.get('/me/catalogue/audio').json()['data']
        assert len(data['items'])==1
        assert 'storage_key' not in str(data) and 'sha256' not in str(data) and 'source_hint' not in str(data)
        (download_cache.directory(base)/(download_cache.key(identifier)+'.audio')).write_bytes(b'tampered')
        assert http.get('/me/catalogue/audio').json()['data']['items']==[]
        assert len(db.calls)==before
