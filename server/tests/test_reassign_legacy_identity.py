"""Manual choices preserve historical audio identities and shared safety guards."""
import asyncio
import hashlib
from unittest.mock import Mock

import pytest

from app.services import download_service as downloads
from app.services.replacement_history import ReplacementHistory
from tests.native_cache_fixture import register_native
from tests.test_download_job_security import A, B, service  # noqa: F401
from tests.test_download_delete_contract import api, bearer  # noqa: F401
from tests.test_sec005_reassign_resume import NEW, OLD, VIDEO, finish, provider


@pytest.mark.parametrize('track_id', ['trk_shared', 'track_legacy_123', 'track:deezer:123'])
def test_http_reassign_preserves_persistent_track_identity(api, monkeypatch, track_id):
    client, instance, db = api
    start = Mock()
    monkeypatch.setattr(instance, '_start_download_task', start)
    response = client.post('/downloads/reassign', headers=bearer(), json={
        'track_id': track_id, 'video_id': VIDEO,
        'source_hint': {'title': 'My song', 'artist_name': 'My artist'},
    })
    assert response.status_code == 201, response.text
    assert response.json()['data']['track_id'] == track_id
    assert db.rows[0]['track_id'] == track_id
    assert db.rows[0]['user_id'] == A
    assert db.rows[0]['operation_type'] == 'manual_reassign'
    assert start.call_args.args[1]['resolved_video_id'] == VIDEO


@pytest.mark.parametrize('track_id', ['', 'unrelated', 'trk_../private', 'track_../private',
                                     'trk_bad\\path', 'track_x\n', 'trk_' + 'a' * 247])
def test_invalid_identity_is_rejected_before_any_admission(api, monkeypatch, track_id):
    client, instance, db = api
    start = Mock()
    monkeypatch.setattr(instance, '_start_download_task', start)
    response = client.post('/downloads/reassign', headers=bearer(), json={
        'track_id': track_id, 'video_id': VIDEO,
    })
    assert response.status_code == 400
    assert not db.rows and not db.mutations
    start.assert_not_called()


def test_legacy_reassignment_still_requires_verified_jwt(api, monkeypatch):
    client, instance, db = api
    start = Mock()
    monkeypatch.setattr(instance, '_start_download_task', start)
    for headers in ({}, {'Authorization': 'Bearer invalid'}):
        assert client.post('/downloads/reassign', headers=headers, json={
            'track_id': 'track_legacy_123', 'video_id': VIDEO,
        }).status_code == 401
    assert not db.rows and not db.mutations
    start.assert_not_called()


def test_legacy_choice_replaces_shared_audio_and_audits_without_touching_private_upload(service, tmp_path, monkeypatch):
    instance, db = service
    track_id = 'track_legacy_123'
    original = tmp_path / 'old.mp3'
    original.write_bytes(OLD)
    assert register_native(A, track_id, original)
    assert downloads._link_cached_track_to_user(B, track_id, *downloads._find_globally_cached_track(track_id))
    key = downloads._get_track_key(track_id)
    private = downloads._get_sync_base() / hashlib.sha256(b'private-owner').hexdigest()
    private.mkdir()
    (private / (key + '.audio')).write_bytes(b'PRIVATE-UPLOAD')
    (private / (key + '.json')).write_text('{}')
    calls = provider(monkeypatch)

    async def scenario():
        job = await instance.reassign_track_audio(A, track_id, VIDEO)
        await finish(instance)
        assert instance.get_job(A, job.id).status == 'succeeded'
    asyncio.run(scenario())

    assert calls == ['https://www.youtube.com/watch?v=' + VIDEO]
    for actor in (A, B):
        audio = downloads._get_sync_base() / hashlib.sha256(actor.encode()).hexdigest() / (key + '.audio')
        assert audio.read_bytes() == NEW
    assert (private / (key + '.audio')).read_bytes() == b'PRIVATE-UPLOAD'
    event, = ReplacementHistory(downloads._get_sync_base()).list()
    assert event['track_id'] == track_id and event['actor_id'] == A
    assert event['status'] == 'succeeded'
    assert event['new_sha256'] == hashlib.sha256(NEW).hexdigest()
