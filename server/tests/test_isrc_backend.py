"""L2 boundaries: existing provider data, private files and immutable audio targets."""
import asyncio
import json
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock

import pytest
from app.core.aura_id_codec import build_aura_id
from app.core.auth import AuthenticatedUser
from app.providers.deezer.adapter import DeezerAdapter
from app.services.catalogue_metadata import merge_metadata, target_isrc, project_isrc, download_metadata
from app.services.metadata_transition import resolve_metadata
from app.services.playlist_acquisition import PlaylistAcquisitionWorker
from app.services import download_service as downloads
from app.api.routes import sync_files, search, artists, albums
from tests.native_cache_fixture import register_native

CODE = 'GBDUW0000059'
OTHER = 'FR9W12600001'
TRACK = build_aura_id('track', 'deezer', '10')
FIXTURES = json.loads((Path(__file__).parents[2] / 'contracts/fixtures/isrc.json').read_text(encoding='utf-8'))


def catalogue_track(**extra):
    return dict(id=10, title='Song', duration=180, artist=dict(id=1, name='Artist'),
                album=dict(id=20, title='Album'), **extra)


@pytest.mark.parametrize('case', FIXTURES['conservation'])
def test_common_conservation_fixture_survives_persistent_merge(case, caplog):
    original = dict(track_id=TRACK, recording_metadata=dict(isrc=case['existing']))
    incoming = dict(isrc=case['incoming'])
    merged = merge_metadata(original, incoming, source='fixture')
    assert target_isrc(merged) == case['expected']
    assert 'isrc' not in merged
    assert original['recording_metadata']['isrc'] == case['existing']
    assert ('ISRC conflict' in caplog.text) == case['conflict']


@pytest.mark.parametrize('mapper', [search._to_track_summary, artists._to_track_summary, albums._to_track_summary])
def test_catalogue_projection_uses_existing_response_without_provider_lookup(monkeypatch, mapper):
    client = SimpleNamespace(get_track=AsyncMock(), search=AsyncMock())
    adapter = DeezerAdapter(client)
    monkeypatch.setattr(downloads, 'is_track_in_global_cache', lambda *args, **kwargs: False)
    provider = adapter._parse_track(catalogue_track(isrc=' gb-duw-00-00059 '))
    summary = mapper(provider)
    assert summary.isrc == CODE and summary.id == TRACK
    client.get_track.assert_not_called()
    client.search.assert_not_called()


def test_acquisition_hint_and_catalogue_keep_target_code_and_provenance():
    imported = download_metadata(build_aura_id('track', 'spotify', '0123456789ABCDEFGHIJKL'), None,
                                 dict(title='Song', artist_name='Artist', isrc='gb-duw-00-00059'), playlist=True)
    assert target_isrc(imported) == CODE
    metadata = download_metadata(TRACK, catalogue_track(isrc=CODE), dict(isrc=OTHER))
    assert target_isrc(metadata) == CODE
    worker = PlaylistAcquisitionWorker(SimpleNamespace(_resolve_official_video_id=MagicMock(return_value='fixture0001')),
                                       automatic_sources=True)
    hint = worker._authorized_hint(dict(user_id='owner', track_id=TRACK,
        metadata=dict(title='Song', artist='Artist', isrc=CODE, identity_decision='distinct')))
    assert hint['isrc'] == CODE
    assert worker.downloads._resolve_official_video_id.call_count == 1


def test_transition_reports_isrc_conflict_and_does_not_repeat_requests():
    client = SimpleNamespace(get_track=AsyncMock(return_value=catalogue_track(isrc=OTHER)), search=AsyncMock())
    result = asyncio.run(resolve_metadata(client, TRACK, dict(title='Song', isrc=CODE)))
    assert result == dict(status='needs_review', version=1, reason='isrc_conflict', isrc=CODE)
    assert client.get_track.await_count == 1
    client.search.assert_not_called()


def test_transition_projects_code_from_existing_detail_response():
    client = SimpleNamespace(get_track=AsyncMock(return_value=catalogue_track(isrc='gb-duw-00-00059')), search=AsyncMock())
    result = asyncio.run(resolve_metadata(client, TRACK, dict(title='Song')))
    assert result['isrc'] == result['recording_metadata']['isrc'] == CODE
    assert client.get_track.await_count == 1
    client.search.assert_not_called()


def test_conflicting_legacy_projection_is_explicit_and_never_mutated():
    row = dict(track_id=TRACK, isrc=OTHER, recording_metadata=dict(isrc=CODE))
    projected = project_isrc(row)
    assert projected['isrc'] == CODE and projected['isrc_conflict'] is True
    assert row['isrc'] == OTHER


@pytest.fixture
def storage(monkeypatch, tmp_path):
    from app.config import get_settings
    monkeypatch.setenv('SYNC_FILES_DIR', str(tmp_path / 'sync'))
    get_settings.cache_clear()
    monkeypatch.setattr(downloads, 'DOWNLOADS_DIR', tmp_path / 'downloads')
    monkeypatch.setattr(downloads, '_is_valid_audio_file', lambda _: (True, 'audio/mpeg'))
    yield tmp_path
    get_settings.cache_clear()


@pytest.mark.parametrize('known', [None, CODE])
def test_manual_audio_replacement_freezes_cache_and_personal_target(storage, known):
    source = storage / 'old.mp3'
    source.write_bytes(b'ID3-SYNTHETIC-OLD-AUDIO')
    stored = dict(isrc=known) if known else {}
    assert register_native('owner', TRACK, source, recording_metadata=stored)
    cached = downloads._find_globally_cached_track(TRACK)
    assert downloads._link_cached_track_to_user('second', TRACK, *cached)
    source.write_bytes(b'ID3-SYNTHETIC-NEW-AUDIO')
    assert register_native('owner', TRACK, source, operation_type='manual_reassign', recording_metadata=dict(isrc=OTHER))
    new_cache = downloads._find_globally_cached_track(TRACK)
    assert target_isrc(new_cache[1]) == known
    downloads._propagate_reassigned_track_to_all_users(TRACK, new_cache[0])
    for owner in ('owner', 'second'):
        audio, metadata = sync_files._paths(owner, TRACK)
        assert audio.read_bytes() == source.read_bytes()
        assert target_isrc(json.loads(metadata.read_text())) == known


def test_cloud_projection_is_read_only_and_legacy_updates_cannot_erase(storage):
    audio, path = sync_files._paths('owner', TRACK)
    audio.write_bytes(b'synthetic personal bytes')
    original = dict(track_id=TRACK, recording_metadata=dict(isrc='gbduw0000059'))
    path.write_text(json.dumps(original))
    before = path.read_bytes()
    response = asyncio.run(sync_files.list_sync_files(AuthenticatedUser(id='owner', token='synthetic')))
    assert response.data['items'][0]['isrc'] == CODE
    assert path.read_bytes() == before
    for payload in ({'title': 'Updated'}, {'isrc': None}, {'isrc': 'invalid'}):
        sync_files.apply_metadata_update('owner', TRACK, payload)
        assert target_isrc(json.loads(path.read_text())) == CODE
    result = asyncio.run(sync_files.update_sync_file_metadata(TRACK, dict(isrc=OTHER), AuthenticatedUser(id='owner', token='synthetic')))
    assert result.data['isrc'] == CODE and result.data['isrc_conflict'] is True
    assert 'isrc_conflict' not in json.loads(path.read_text())
    assert audio.read_bytes() == b'synthetic personal bytes'


def test_transition_can_fill_only_isrc_after_artist_transition_is_complete(storage):
    audio, path = sync_files._paths('owner', TRACK)
    audio.write_bytes(b'unchanged')
    path.write_text(json.dumps(dict(track_id=TRACK, updated_at='stamp', metadata_transition_version=1)))
    sync_files.apply_metadata_update('owner', TRACK, dict(fill_missing_only=True, expected_updated_at='stamp', isrc=CODE))
    assert target_isrc(json.loads(path.read_text())) == CODE
    assert audio.read_bytes() == b'unchanged'


def test_first_manual_replacement_does_not_promote_private_target_into_global_cache(storage):
    audio, path = sync_files._paths('owner', TRACK)
    audio.write_bytes(b'private audio')
    path.write_text(json.dumps(dict(track_id=TRACK, title='Private title', recording_metadata=dict(isrc=CODE))))
    source = storage / 'replacement.mp3'
    source.write_bytes(b'ID3-SYNTHETIC-NEW-AUDIO')
    assert register_native('owner', TRACK, source, operation_type='manual_reassign', recording_metadata=dict(isrc=OTHER))
    assert target_isrc(json.loads(path.read_text())) == CODE
    global_metadata = downloads._find_globally_cached_track(TRACK)[1]
    assert target_isrc(global_metadata) is None
    assert global_metadata.get('title') != 'Private title'


def test_weekly_mix_only_projects_existing_code_without_changing_readiness(monkeypatch):
    from app.services.weekly_mix import WeeklyMix, week_key
    mix = WeeklyMix(SimpleNamespace())
    playable = MagicMock(return_value=True)
    monkeypatch.setattr(mix, 'playable', playable)
    data = dict(status='ready', owner='owner', week=week_key(),
                tracks=[dict(id=f'track-{i}', isrc='gb-duw-00-00059') for i in range(30)])
    response = asyncio.run(mix.public(data))
    assert response['status'] == 'ready' and len(response['tracks']) == 30
    assert all(row['isrc'] == CODE for row in response['tracks'])
    assert playable.call_count == 30


@pytest.mark.parametrize('request_code,provider_calls', [(None, 1), (OTHER, 0)])
def test_legacy_transition_uses_owner_stored_target_and_reports_contradiction(storage, monkeypatch, request_code, provider_calls):
    from app.api.routes import me
    from app.schemas.me import MetadataResolveRequest
    client = SimpleNamespace(get_track=AsyncMock(return_value=catalogue_track(isrc=OTHER)), search=AsyncMock())
    monkeypatch.setattr(downloads.DownloadService, '_recover_stale_jobs_on_startup', lambda self: None)
    from app.api.routes import downloads as routes
    monkeypatch.setattr(routes.download_service, 'deezer_client', client)
    _, path = sync_files._paths('owner', TRACK)
    path.write_text(json.dumps(dict(track_id=TRACK, recording_metadata=dict(isrc=CODE))))
    before = path.read_bytes()
    result = asyncio.run(me.resolve_missing_metadata(MetadataResolveRequest(track_id=TRACK, title='Song', artist_name='Artist', isrc=request_code),
                                                    AuthenticatedUser(id='owner', token='synthetic')))
    assert result.data == dict(status='needs_review', version=1, reason='isrc_conflict', isrc=CODE)
    assert client.get_track.await_count == provider_calls
    assert path.read_bytes() == before
    assert sync_files.read_stored_target_isrc('other-owner', TRACK) is None
    assert not sync_files._user_dir('other-owner', create=False).exists()
