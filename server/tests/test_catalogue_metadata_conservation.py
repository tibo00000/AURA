"""Synthetic catalogue data and local fake bytes only; no provider or audio I/O."""
import asyncio
from copy import deepcopy
import hashlib
from io import BytesIO
import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from starlette.datastructures import Headers, UploadFile
from starlette.requests import Request

from app.core.aura_id_codec import build_aura_id
from app.core.auth import AuthenticatedUser
from app.domain.models import DownloadJob
from app.services.catalogue_metadata import download_metadata, merge_metadata, deezer_recording_fields
from app.services.download_lifecycle import DownloadAttempt
from app.services import download_service as downloads
from app.api.routes import sync_files
from tests.native_cache_fixture import register_native


def credit(identifier, name='Artist', provider='deezer', role='primary'):
    return dict(id=build_aura_id('artist', provider, identifier), name=name,
                provider=provider, provider_id=identifier, role=role)


PRIMARY = credit('1')
GUEST = credit('2', 'Guest', role='featured')
TRACK = build_aura_id('track', 'deezer', '10')


def catalogue_track():
    return dict(id=10, title='Song', duration=180, artist={'id': 1, 'name': 'Artist'},
                contributors=[{'id': 1, 'name': 'Artist', 'role': 'Main'},
                              {'id': 2, 'name': 'Guest', 'role': 'Featured'}],
                album={'id': 20, 'title': 'Album', 'cover_big': 'https://example.invalid/cover'},
                isrc='FRABC2400001', release_date='2024-02-29', disk_number=1,
                track_position=2, explicit_lyrics=False)


@pytest.fixture(autouse=True)
def isolated_storage(tmp_path, monkeypatch):
    import socket
    from app.config import get_settings
    monkeypatch.setenv('SYNC_FILES_DIR', str(tmp_path / 'sync'))
    monkeypatch.setattr(downloads, 'DOWNLOADS_DIR', tmp_path / 'attempts')
    downloads.DOWNLOADS_DIR.mkdir()
    original_connect = socket.socket.connect
    def no_network(sock, address):
        if isinstance(address, tuple) and address[0] in ('127.0.0.1', '::1'):
            return original_connect(sock, address)  # Windows asyncio self-pipe.
        raise AssertionError('Network forbidden in metadata regression tests')
    monkeypatch.setattr(socket.socket, 'connect', no_network)
    get_settings.cache_clear()
    yield
    get_settings.cache_clear()


@pytest.mark.parametrize('partial', [[], [PRIMARY], [dict(PRIMARY, role='performer')], [dict(GUEST, role='primary')]])
def test_partial_lists_preserve_all_known_identities_order_and_roles(partial):
    old = dict(track_id=TRACK, artists=[PRIMARY, GUEST], artist_id=PRIMARY['id'])
    before = deepcopy(old)
    merged = merge_metadata(old, {'artists': partial, 'track_id': 'another-recording'}, source='partial_import')
    assert merged['artists'] == [PRIMARY, GUEST]
    assert merged['artist_id'] == PRIMARY['id'] and merged['track_id'] == TRACK
    assert old == before


def test_anchored_partial_list_can_add_a_guest_without_replacing_other_guests():
    extra = credit('3', 'Another guest', role='featured')
    old = {'artists': [PRIMARY, GUEST]}
    merged = merge_metadata(old, {'artists': [PRIMARY, extra]}, source='playlist_import')
    assert merged['artists'] == [PRIMARY, GUEST, extra]
    assert merge_metadata(merged, {'artists': [PRIMARY, extra]}, source='playlist_import') == merged


@pytest.mark.parametrize('flag', [{'artists_origin': 'manual'}, {'artist_correction': {'version': 1}}])
def test_manual_credits_and_artist_identity_are_protected(flag):
    old = dict(artists=[PRIMARY], artist_id=PRIMARY['id'], artist_name='Chosen artist', **flag)
    merged = merge_metadata(old, dict(artists=[PRIMARY, GUEST], artist_id=GUEST['id'], artist_name='Catalog'), source='cache')
    for key in old:
        assert merged[key] == old[key]


@pytest.mark.parametrize('provider,identifier', [('deezer', '99'), ('spotify', 'different-id')])
def test_homonyms_are_not_an_identity_mapping(provider, identifier):
    homonym = credit(identifier, PRIMARY['name'], provider)
    result = merge_metadata({'artists': [PRIMARY, GUEST]}, {'artists': [homonym]}, source='another_provider')
    assert result['artists'] == [PRIMARY, GUEST]
    assert 'artists:' + homonym['id'] not in result['metadata_provenance']


def test_deezer_acquisition_does_not_lose_credits_to_an_incomplete_hint():
    metadata = download_metadata(TRACK, catalogue_track(), {'artists': [PRIMARY], 'title': 'Partial title'})
    assert metadata['artists'] == [PRIMARY, GUEST]
    assert metadata['title'] == 'Song'
    assert metadata['recording_metadata'] == dict(isrc='FRABC2400001', release_date='2024-02-29',
        disk_number=1, track_position=2, is_explicit=False)
    assert metadata['metadata_provenance']['title'] == ['deezer:track:10']
    assert metadata['metadata_provenance']['artists:' + GUEST['id']] == ['deezer:track:10']


def test_spotify_playlist_metadata_keeps_its_provider_references():
    identifier = build_aura_id('track', 'spotify', 'source-track')
    artists = [credit('spotify-main', provider='spotify'), credit('spotify-guest', 'Guest', 'spotify', 'featured')]
    hint = dict(title='Spotify title', artist_name='Artist, Guest', album_title='Spotify album', artists=artists)
    result = download_metadata(identifier, None, hint, playlist=True)
    assert result['artists'] == artists and result['title'] == hint['title']
    assert result['metadata_provenance']['title'] == ['playlist_import:' + identifier]


def test_unstructured_hint_keeps_its_label_without_inventing_an_artist_identity():
    result = download_metadata('track:local:fixture', None, {'title': 'Song', 'artist_name': 'A homonym'})
    assert result['artist_name'] == 'A homonym' and not result.get('artist_id')


def test_recording_fields_are_additive_false_is_known_and_invalid_values_are_unknown():
    old = dict(recording_metadata={'is_explicit': False, 'isrc': 'FRABC2400001'})
    merged = merge_metadata(old, {'recording_metadata': {'is_explicit': True, 'isrc': 'USABC2500002', 'disk_number': 2}}, source='catalogue')
    assert merged['recording_metadata'] == dict(is_explicit=False, isrc='FRABC2400001', disk_number=2)
    assert deezer_recording_fields(dict(isrc='invalid', release_date='2025-02-29', disk_number=True,
                                       track_position=0, explicit_lyrics=None)) == {}


def test_different_recording_detail_is_rejected_without_name_based_fallback():
    with pytest.raises(ValueError, match='identity mismatch'):
        download_metadata(TRACK, dict(catalogue_track(), id=11), {})


def test_disjoint_hint_cannot_supply_a_different_scalar_artist_identity():
    other = credit('99', 'Other')
    result = merge_metadata({'artists': [PRIMARY, GUEST]},
                            dict(artists=[other], artist_id=other['id'], artist_name='Other'), source='hint')
    assert result['artist_id'] == PRIMARY['id'] and result['artist_name'] == 'Artist, Guest'


def test_explicitly_cleared_scalar_artist_fields_remain_empty():
    old = dict(artists=[PRIMARY], artist_id=None, artist_name=None,
               metadata_provenance={'artist_id': ['manual'], 'artist_name': ['manual']})
    result = merge_metadata(old, dict(artists=[PRIMARY, GUEST], artist_id=PRIMARY['id'], artist_name='Artist'), source='hint')
    assert result['artist_id'] is None and result['artist_name'] is None


def seed_native(tmp_path, owner='owner-a', **metadata):
    source = tmp_path / 'fake.mp3'
    source.write_bytes(b'ID3-SYNTHETIC-BYTES-NOT-A-REAL-RECORDING')
    assert register_native(owner, TRACK, source, title='Song', artist_name='Artist',
                           artists=[PRIMARY, GUEST], **metadata)
    return downloads._find_globally_cached_track(TRACK)


def test_cache_import_preserves_guests_receipt_and_existing_audio_inode(tmp_path):
    cached, metadata = seed_native(tmp_path)
    receipt = cached.with_suffix('.json').read_bytes()
    assert downloads._link_cached_track_to_user('owner-b', TRACK, cached, metadata, {'artists': [PRIMARY]})
    audio, path = sync_files._paths('owner-b', TRACK)
    before = (audio.stat().st_ino, audio.stat().st_mtime_ns, audio.read_bytes())
    assert downloads._link_cached_track_to_user('owner-b', TRACK, cached, metadata, {'artists': [PRIMARY]})
    assert json.loads(path.read_text())['artists'] == [PRIMARY, GUEST]
    metadata_before_repeat = path.read_bytes()
    assert downloads._link_cached_track_to_user('owner-b', TRACK, cached, metadata, {'artists': [PRIMARY]})
    assert path.read_bytes() == metadata_before_repeat
    assert before == (audio.stat().st_ino, audio.stat().st_mtime_ns, audio.read_bytes())
    assert cached.with_suffix('.json').read_bytes() == receipt


def test_cache_enrichment_preserves_manual_edits_and_explicit_empty_album(tmp_path):
    cached, metadata = seed_native(tmp_path)
    sync_files.apply_metadata_update('owner-a', TRACK, {'title': 'My title', 'album_title': None, 'artists': [PRIMARY]})
    audio, path = sync_files._paths('owner-a', TRACK)
    assert downloads._link_cached_track_to_user('owner-a', TRACK, cached, metadata,
        {'title': 'Import title', 'album_title': 'Import album', 'artists': [PRIMARY, GUEST]})
    result = json.loads(path.read_text())
    assert result['title'] == 'My title' and result['album_title'] is None and result['artists'] == [PRIMARY]
    assert result['metadata_provenance']['title'][-1] == 'manual'


def test_automatic_cache_link_does_not_replace_an_existing_private_audio_association(tmp_path):
    cached, metadata = seed_native(tmp_path)
    audio, path = sync_files._paths('private-owner', TRACK)
    audio.write_bytes(b'PRIVATE-OTHER-VERSION')
    path.write_text(json.dumps(dict(track_id=TRACK, title='Private', audio_track_id='keep-existing-link')))
    before = (audio.read_bytes(), path.read_bytes())
    assert not downloads._link_cached_track_to_user('private-owner', TRACK, cached, metadata, {'artists': [PRIMARY]})
    assert before == (audio.read_bytes(), path.read_bytes())


def test_reupload_from_an_old_client_preserves_cloud_credits_and_manual_fields(tmp_path):
    seed_native(tmp_path)
    sync_files.apply_metadata_update('owner-a', TRACK, {'title': 'My title'})
    request = Request({'type': 'http', 'method': 'POST', 'headers': []})
    upload = UploadFile(BytesIO(b'SYNTHETIC-PRIVATE-UPLOAD'), filename='fixture.mp3',
                        headers=Headers({'content-type': 'audio/mpeg'}))
    result = asyncio.run(sync_files.upload_sync_file(TRACK, request, upload,
        title='Old client title', artist_name='Artist', album_title=None, duration_ms=None,
        artist_id=None, album_id=None, cover_uri=None,
        current_user=AuthenticatedUser(id='owner-a', token='synthetic'))).data
    assert result['artists'] == [PRIMARY, GUEST] and result['title'] == 'My title'
    assert 'cache_origin' not in result and 'cache_sha256' not in result


@pytest.mark.parametrize('provider,playlist', [('deezer', False), ('deezer', True), ('spotify', True)])
def test_workflow_publishes_conserved_metadata_without_real_audio_or_provider_calls(tmp_path, monkeypatch, provider, playlist):
    identifier = build_aura_id('track', provider, '10')
    artists = [credit('1', provider=provider), credit('2', 'Guest', provider, 'featured')]
    hint = dict(title='Song', artist_name='Artist', artists=artists if playlist else artists[:1], resolved_video_id='synthetic', **(dict(isrc='FRABC2400001') if playlist else {}))
    job = DownloadJob(id='job_synthetic', user_id='owner', track_id=identifier, provider_name='youtube', status='running', playlist_acquisition=playlist)
    attempt = DownloadAttempt(job)
    service = object.__new__(downloads.DownloadService)
    service.deezer_client = SimpleNamespace(get_track=AsyncMock(return_value=catalogue_track()))
    async def with_attempt(current, action):
        return action(job)
    service._with_attempt = with_attempt
    service._update_job_status = AsyncMock(return_value=True)
    service._publish_audio = AsyncMock(return_value=True)
    monkeypatch.setattr(downloads, '_build_yt_dlp_opts', lambda workspace, kind: {'destination': workspace})
    class FakeExtractor:
        def __init__(self, opts): self.path = opts['destination']
        def __enter__(self): return self
        def __exit__(self, *args): pass
        def extract_info(self, *args, **kwargs):
            (self.path / 'audio.mp3').write_bytes(b'SYNTHETIC-EXTRACTOR-OUTPUT')
            return {'title': 'Extractor title must not replace catalogue title'}
    monkeypatch.setattr(downloads.yt_dlp, 'YoutubeDL', FakeExtractor)
    asyncio.run(service._execute_download_workflow(attempt, hint))
    published = service._publish_audio.await_args.args[2]
    assert published['artists'] == artists and published['title'] == 'Song'
    assert bool(service.deezer_client.get_track.await_count) == (provider == 'deezer' and not playlist)
    attempt.cleanup(downloads.DOWNLOADS_DIR)
