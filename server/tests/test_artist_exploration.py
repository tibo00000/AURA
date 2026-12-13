"""Second mix: real selector/lifecycle with a deterministic catalogue and private files."""
import asyncio
from collections import Counter
import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from app.core.aura_id_codec import build_aura_id
from app.core.auth import AuthenticatedUser, get_current_user
from app.domain.musical_identity import MusicalPresenceIndex
from app.services.artist_exploration import ArtistExplorationMix, quota_targets, contextual_weight, track_context
from app.services.catalogue_cache import CatalogueCache, CatalogueBudget, RequestBudget
from app.services.production_credits import ProductionCredits
from app.services.weekly_mix import WeeklyMix, week_key
from app.services import weekly_mix
from app.api.routes import sync_files


def recording(artist, album, number):
    identifier = artist*10000 + album*100 + number
    return dict(id=identifier, title=f'Recording {identifier}', duration=180,
        isrc=f'FRABC{identifier:07d}', rank=number*1000, release_date='2020-03-01',
        artist=dict(id=artist, name=f'Artist {artist}'),
        album=dict(id=artist*100+album, title=f'Album {artist}-{album}', record_type='album', release_date='2020-03-01'),
        contributors=[dict(id=artist, name=f'Artist {artist}', role='Main')] +
            ([dict(id=artist+20, name=f'Guest {artist}', role='Featured')] if artist<10 else []))


class Catalogue:
    def __init__(self):
        self.calls = []

    async def get_track(self, identifier):
        self.calls.append(('track', identifier))
        identifier = int(identifier)
        return recording(identifier//10000, identifier%10000//100, identifier%100)

    async def catalogue_page(self, path, *, index=0, limit=100):
        self.calls.append((path, index))
        _, kind, identifier, collection = path.split('/')
        identifier = int(identifier)
        if collection == 'albums':
            rows = [dict(id=identifier*100+a, title=f'Album {identifier}-{a}',
                artist=dict(id=identifier, name=f'Artist {identifier}'), record_type='album', release_date='2020-03-01') for a in (1, 2)]
        elif collection == 'tracks':
            rows = [recording(identifier//100, identifier%100, n) for n in range(1, 7)]
        elif collection == 'related':
            rows = [dict(id=identifier+100, name=f'Neighbor {identifier}')]
        else:
            rows = [recording(identifier, a, n) for a in (1, 2) for n in range(1, 7)]
            # Artist radio contains unrelated artists; these must never become A.
            rows.append(recording(identifier+200, 1, 1))
        return dict(data=rows[index:index+limit], total=len(rows))


class LargeCatalogue(Catalogue):
    """160 releases per seed: one artist alone exceeds the old shared budget."""
    def __init__(self):
        super().__init__()
        self.recordings = {}

    def track(self, artist, album, number):
        identifier = artist*1000000 + album*100 + number
        if identifier not in self.recordings:
            row = recording(artist, 1, number)
            row.update(id=identifier, title=f'Recording {identifier}',
                isrc=f'FRXYZ{len(self.recordings)+1:07d}',
                album=dict(id=artist*1000+album, title=f'Album {artist}-{album}', record_type='album'))
            self.recordings[identifier] = row
        return self.recordings[identifier]

    async def get_track(self, identifier):
        self.calls.append(('track', identifier))
        return self.recordings[int(identifier)]

    async def catalogue_page(self, path, *, index=0, limit=100):
        self.calls.append((path, index))
        _, kind, identifier, collection = path.split('/')
        identifier = int(identifier)
        if collection == 'albums':
            rows = [dict(id=identifier*1000+a, title=f'Album {identifier}-{a}',
                artist=dict(id=identifier, name=f'Artist {identifier}')) for a in range(1,161)]
        elif collection == 'tracks':
            rows = [self.track(identifier//1000, identifier%1000, n) for n in range(1,7)]
        elif collection == 'related':
            rows = [dict(id=identifier+100, name=f'Neighbor {identifier}')]
        else:
            rows = [self.track(identifier,a,n) for a in (1,2) for n in range(1,7)]
            rows.append(self.track(identifier+200,1,1))
        page = dict(data=rows[index:index+limit], total=len(rows))
        if index+limit<len(rows):
            page['next']='https://api.deezer.com/ignored'
        return page


def profile(count=8):
    return dict(artists=[dict(name=f'Artist {i}', deezer_id=str(i), weight=100) for i in range(1, count+1)],
        known_ids=[], known_titles=[], known_tracks=[])


@pytest.fixture
def environment(tmp_path, monkeypatch):
    monkeypatch.setattr(weekly_mix, '_base_dir', lambda: tmp_path)
    monkeypatch.setattr(sync_files, '_base_dir', lambda: tmp_path)
    monkeypatch.setattr(ProductionCredits, 'enrich', AsyncMock(return_value=[]))
    client = Catalogue()
    downloads = SimpleNamespace(deezer_client=client)
    historical = WeeklyMix(downloads)
    service = ArtistExplorationMix(downloads, CatalogueCache(tmp_path/'catalogue'), historical)
    return service, historical, client, tmp_path


def test_second_mix_has_independent_state_refresh_and_read_only_owner_routes(environment, monkeypatch):
    from app.api.routes import artist_exploration as routes
    service, historical, _, _ = environment
    asyncio.run(historical.register('a', profile()))
    original = historical.path('a').read_bytes()
    monkeypatch.setattr(routes, 'service', service)
    app = FastAPI(); app.include_router(routes.router)
    with TestClient(app) as http:
        assert http.get('/me/artist-exploration').status_code == 401
        app.dependency_overrides[get_current_user] = lambda: AuthenticatedUser(id='a', token='synthetic')
        result = http.post('/me/artist-exploration', json={**profile(), 'owner':'b'})
        assert result.status_code == 200 and result.json()['data']['kind'] == 'artist_exploration'
        state = service.path('a').read_bytes()
        assert service.read('b') is None
        assert http.get('/me/artist-exploration/procedure').status_code == 200
        assert service.path('a').read_bytes() == state
        assert http.post('/me/artist-exploration/refresh', json=profile()).status_code == 200
    assert historical.path('a').read_bytes() == original


def test_selector_populates_layers_filters_radio_a_and_limits_warmup(environment):
    service, _, client, _ = environment
    asyncio.run(service.register('a', profile()))
    data = service.read('a')
    candidates = asyncio.run(service.candidates(data, set(), MusicalPresenceIndex()))
    assert {c['layer'] for c in candidates} == set('ABC')
    assert len({path for path, _ in client.calls if path.endswith('/albums')}) == 3
    assert len(data['coverage']) == 5
    assert sum(c['complete'] for c in data['coverage']) == 3
    assert all(int(c['primary_artist_id']) in map(int, data['seed_ids']) for c in candidates if c['layer']=='A')
    assert all(int(c['primary_artist_id']) < 200 for c in candidates if c['layer']=='A')
    previous_calls = len(client.calls)
    service.save(data)
    # Manual refresh uses the same durable catalogue budget and shared snapshots.
    data['status']='ready';data['requested_at']=0;service.save(data)
    asyncio.run(service.register('a', profile(), force=True))
    second=service.read('a')
    asyncio.run(service.candidates(second, set(), MusicalPresenceIndex()))
    assert len(client.calls) == previous_calls


@pytest.mark.parametrize(('large_catalogue', 'unavailable'), [(False, 0), (True, 0), (True, 46)])
def test_complete_generation_with_one_failed_acquisition_restart_and_real_private_pairs(environment, monkeypatch, large_catalogue, unavailable):
    from app.services.playlist_acquisition import PlaylistAcquisitionWorker
    service, historical, client, root = environment
    if large_catalogue:
        client = LargeCatalogue()
        service.downloads.deezer_client = client
    jobs, waiting, admissions = {}, [], []
    class Query:
        def select(self,*args): return self
        def eq(self,*args): return self
        def range(self,*args): return self
        def execute(self): return SimpleNamespace(data=[])
    service.downloads.supabase=SimpleNamespace(table=lambda _:Query())
    service.downloads.settings=SimpleNamespace(playlist_authorized_audio_manifest='',playlist_audio_source_mode='automatic')
    source_checks = []
    def authorize(self, intent):
        source_checks.append(intent['track_id'])
        if len(source_checks) <= unavailable:
            return None
        return dict(title=intent['metadata']['title'], resolved_video_id='synthetic')
    monkeypatch.setattr(PlaylistAcquisitionWorker, '_authorized_hint', authorize)
    async def create(owner, identifier, source_hint):
        assert service.read(owner)['admission']['id'] == identifier
        job=SimpleNamespace(id=f'job_{len(admissions)}', status='running')
        jobs[job.id]=job;waiting.append((owner,identifier,job));admissions.append(identifier)
        return job
    service.downloads.create_job=create
    service.downloads.get_job=lambda owner,jid:jobs[jid]
    service.downloads.resume_background_job=AsyncMock()
    asyncio.run(historical.register('a', profile()))
    old=historical.path('a').read_bytes()
    asyncio.run(service.register('a', profile()))
    failed=False
    for iteration in range(24):
        before = len(client.calls)
        asyncio.run(service.step('a'))
        data=service.read('a')
        pending=[t for t in data['tracks'] if not t['available']]
        assert len(pending)<=2 and data['attempts']<=225
        assert len(client.calls)-before <= 195  # 150 collection +45 admission details.
        assert data['status'] != 'failed'
        if large_catalogue and iteration == 0:
            assert data['collection_pending']
            assert all(row['total'] > 0 for row in data['coverage'][:3])
            assert {c['layer'] for c in data['candidates']} == set('ABC')
        public=asyncio.run(service.public(data))
        if public['status']=='ready':break
        assert public['tracks']==[]
        for owner,identifier,job in waiting:
            if not failed:
                job.status='failed';failed=True;continue
            audio, path=sync_files._paths(owner,identifier)
            audio.write_bytes(b'synthetic-audio')
            track=next(t for t in data['tracks'] if t['id']==identifier)
            path.write_text(json.dumps(dict(track_id=identifier,title=track['title'],library_visible=False,
                cache_origin='native_v1',recording_metadata=dict(isrc=track['isrc']))))
            job.status='succeeded'
        waiting.clear()
        if iteration==3:
            service=ArtistExplorationMix(service.downloads,CatalogueCache(root/'catalogue'),historical)
    assert public['status']=='ready', service.read('a')
    assert len(public['tracks'])==len({t['id'] for t in public['tracks']})==30
    assert public['quotas']==quota_targets(data['week'])
    assert max(Counter(t['primary_artist_id'] for t in data['tracks']).values())<=4
    assert max(Counter(t['provider_album_id'] for t in data['tracks']).values())<=2
    assert all(a['primary_artist_id']!=b['primary_artist_id'] for a,b in zip(data['tracks'],data['tracks'][1:]))
    assert all(t['library_visible'] is False for t in public['tracks'])
    assert historical.path('a').read_bytes()==old
    assert len(admissions)==31
    assert len(admissions) == len(set(admissions))
    if unavailable:
        assert data['attempts'] > 45
    identifier=public['tracks'][0]['id']
    context=service.read('a')['contexts'][identifier]
    asyncio.run(service.feedback('a',identifier,-1))
    assert contextual_weight(context,service.read('a')['feedback'])<1
    asyncio.run(service.feedback('a',identifier,0))
    assert contextual_weight(context,service.read('a')['feedback'])==1
    asyncio.run(service.feedback('a',identifier,1))
    assert contextual_weight(context,service.read('a')['feedback'])>1
    assert json.loads(sync_files._paths('a',identifier)[1].read_text())['library_visible'] is True
    asyncio.run(service.feedback('a',identifier,0))
    assert contextual_weight(context,service.read('a')['feedback'])==1
    assert json.loads(sync_files._paths('a',identifier)[1].read_text())['library_visible'] is True


def test_only_legacy_budget_failures_resume_and_ready_mix_is_preserved(environment):
    service, _, _, _ = environment
    asyncio.run(service.register('a', profile()))
    data = service.read('a')
    data.update(status='failed', attempts=45,
        message='Pas assez de nouveaux titres disponibles. Réessaie plus tard.',
        procedure=dict(events=[dict(phase='catalogue', items=[dict(reason='Budget de métadonnées atteint')])]))
    tracks = data['tracks'] = [dict(id='retained-copy', available=True)]
    assert service.recover_selection(data)
    assert data['status'] == 'pending' and data['tracks'] is tracks
    data['status'] = 'failed'
    assert not service.recover_selection(data)  # At most once after upgrade.
    data.update(status='ready', selection_policy=1)
    assert not service.recover_selection(data)


def test_partial_collection_reserves_places_until_it_can_finish(environment):
    service, _, _, _ = environment
    data = dict(tracks=[dict(layer='B', primary_artist_id=f'old-{i}', provider_album_id=f'old-{i}')
                       for i in range(8)], targets=dict(A=18,B=8,C=4), collection_pending=True,
        candidates=[dict(id='future', layer='B', primary_artist_id='new', provider_album_id='new')])
    assert service.next_candidate(data) is None
    assert len(data['candidates']) == 1
    data['collection_pending'] = False
    assert service.next_candidate(data)['id'] == 'future'


def test_quota_alternation_and_context_never_penalizes_artist():
    assert quota_targets('2026-12-07')==dict(A=18,B=8,C=4)
    assert quota_targets('2026-12-14')==dict(A=18,B=7,C=5)
    votes={'x':dict(value=-1,provider_album_id='1',period='2020')}
    assert contextual_weight(dict(provider_album_id='1',period='2020'),votes)==.75
    assert contextual_weight(dict(provider_album_id='2',period='2020'),votes)==.95
    assert contextual_weight(dict(provider_album_id='3',period='1990'),votes)==1
    assert track_context({})==dict(provider_album_id=None,period=None)


def test_rotation_changes_selected_artists_next_week_but_resume_freezes_seeds(environment):
    service, _, _, _=environment
    asyncio.run(service.register('a',profile()))
    data=service.read('a');data['week']='2026-12-07'
    asyncio.run(service.candidates(data,set(),MusicalPresenceIndex()))
    first=set(data['seed_ids'])
    data['seed_weeks']={identifier:'2026-12-07' for identifier in first}
    data['week']='2026-12-14';data['requested_at']+=100
    asyncio.run(service.candidates(data,set(),MusicalPresenceIndex()))
    assert set(data['seed_ids'])!=first
    assert {'6','7','8'}.issubset(data['seed_ids'])
