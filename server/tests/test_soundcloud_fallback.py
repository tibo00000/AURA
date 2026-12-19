"""Offline tests for explicit SoundCloud fallback search, resolve and reassign flows."""

from __future__ import annotations

import asyncio
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import httpx
import pytest
from fastapi.testclient import TestClient

from app.core.auth import AuthenticatedUser, get_current_user
from app.main import app
from app.services import download_service as ds_module
from app.services.download_service import _build_yt_dlp_opts, _validate_source_selection
from app.services.exceptions import BadRequest, ProviderUnavailable
from app.services.soundcloud_search import (
    SoundCloudClient,
    _format_duration_ms,
    _is_preview_or_blocked,
    _upgrade_artwork_url,
)


def _mock_transport(handlers):
    def dispatch(request: httpx.Request) -> httpx.Response:
        key = (request.url.host, request.url.path)
        for matcher, resp in handlers:
            if matcher(request, key):
                return resp(request) if callable(resp) else resp
        return httpx.Response(404, json={"error": "not mocked", "url": str(request.url)})

    return httpx.MockTransport(dispatch)


def _sc_item(
    track_id: int,
    title: str,
    username: str,
    *,
    duration: int = 281_000,
    full_duration: int | None = None,
    policy: str = "MONETIZE",
    likes: int = 100,
    snipped: bool = False,
    artwork_url: str | None = "https://i1.sndcdn.com/artworks-abc-large.jpg",
    pub_artist: str | None = None,
    permalink_url: str | None = None,
):
    return {
        "id": track_id,
        "title": title,
        "user": {"username": username, "avatar_url": "https://i1.sndcdn.com/avatars-abc-large.jpg"},
        "publisher_metadata": {"artist": pub_artist} if pub_artist else {},
        "duration": duration,
        "full_duration": full_duration if full_duration is not None else duration,
        "policy": policy,
        "likes_count": likes,
        "artwork_url": artwork_url,
        "permalink_url": permalink_url or f"https://soundcloud.com/{username.lower().replace(' ', '')}/{track_id}",
        "media": {
            "transcodings": [
                {"url": f"https://api-v2.soundcloud.com/media/{track_id}/hls", "snipped": snipped}
            ]
        },
    }


def test_helpers_format_artwork_and_preview_filtering():
    assert _format_duration_ms(281_710) == "4:42"
    assert _format_duration_ms(3_665_000) == "1:01:05"
    assert _format_duration_ms(0) is None
    assert _upgrade_artwork_url("https://i1.sndcdn.com/artworks-1-large.jpg") == "https://i1.sndcdn.com/artworks-1-t500x500.jpg"
    assert _upgrade_artwork_url("http://insecure.example/a-large.jpg") is None

    assert _is_preview_or_blocked(_sc_item(1, "A", "U", policy="SNIP")) is True
    assert _is_preview_or_blocked(_sc_item(2, "A", "U", policy="BLOCK")) is True
    assert _is_preview_or_blocked(_sc_item(3, "A", "U", snipped=True)) is True
    assert _is_preview_or_blocked(_sc_item(4, "A", "U", duration=30_000, full_duration=210_000)) is True
    assert _is_preview_or_blocked(_sc_item(5, "A", "U", duration=281_000, policy="ALLOW")) is False


def test_client_extracts_refreshes_client_id_and_ranks_results():
    state = {"search_calls": 0, "js_calls": 0, "client_ids": ["A" * 32, "B" * 32]}

    def html_handler(_req):
        return httpx.Response(200, text='<script src="https://a-v2.sndcdn.com/assets/app.js"></script>')

    def js_handler(_req):
        idx = min(state["js_calls"], len(state["client_ids"]) - 1)
        cid = state["client_ids"][idx]
        state["js_calls"] += 1
        return httpx.Response(200, text=f'const x={{client_id:"{cid}"}};')

    def search_handler(req: httpx.Request):
        state["search_calls"] += 1
        if req.url.params.get("client_id") == "A" * 32:
            return httpx.Response(401, json={"error": "stale"})
        items = [
            _sc_item(999, "Autre monde (Slowed X Reverb)", "HEXAGONE", duration=282_000, likes=50_000),
            _sc_item(339400425, "Autre monde", "PNL", duration=30_000, full_duration=281_000, policy="SNIP", likes=999_999),
            _sc_item(608570111, "PNL - Autre Monde", "Mohy Boulaares", duration=281_100, policy="ALLOW", likes=1_589),
            _sc_item(726423508, "Autre monde", "PNL", duration=281_700, policy="MONETIZE", likes=31_622, pub_artist="PNL"),
        ]
        return httpx.Response(200, json={"collection": items})

    transport = _mock_transport([
        (lambda _r, k: k == ("soundcloud.com", "/"), html_handler),
        (lambda _r, k: k == ("a-v2.sndcdn.com", "/assets/app.js"), js_handler),
        (lambda _r, k: k == ("api-v2.soundcloud.com", "/search/tracks"), search_handler),
    ])
    http_client = httpx.Client(transport=transport)
    try:
        sc = SoundCloudClient(http_client=http_client)
        results = sc.search_tracks(
            query="PNL Autre monde",
            artist="PNL",
            title="Autre monde",
            duration_ms=281_000,
            limit=10,
        )
    finally:
        http_client.close()

    assert state["js_calls"] == 2
    assert state["search_calls"] == 2
    assert [r["video_id"] for r in results] == ["726423508", "608570111", "999"]
    assert results[0]["provider"] == "soundcloud"
    assert results[0]["likes_count"] == 31_622
    assert results[0]["cover_uri"] == "https://i1.sndcdn.com/artworks-abc-t500x500.jpg"
    assert results[0]["source_url"].startswith("https://soundcloud.com/")


def test_validation_and_yt_dlp_opts_separation():
    assert _validate_source_selection("726423508", "soundcloud") == ("726423508", "soundcloud")
    assert _validate_source_selection("abcDEF_12", "youtube") == ("abcDEF_12", "youtube")
    with pytest.raises(BadRequest):
        _validate_source_selection("not-numeric", "soundcloud")
    with pytest.raises(BadRequest):
        _validate_source_selection("https://evil.invalid/track", "soundcloud")
    with pytest.raises(BadRequest):
        _validate_source_selection("123", "dailymotion")

    sc_opts = _build_yt_dlp_opts(Path("/tmp/work"), "audio", provider="soundcloud")
    assert sc_opts["format"] == "bestaudio[format_id!*=preview]/best[format_id!*=preview]"
    assert "extractor_args" not in sc_opts
    assert "remote_components" not in sc_opts
    assert "default_search" not in sc_opts

    yt_opts = _build_yt_dlp_opts(Path("/tmp/work"), "audio", provider="youtube")
    assert yt_opts["default_search"] == "ytsearch1"
    assert "extractor_args" in yt_opts


def test_routes_soundcloud_candidates_resolve_and_reassign():
    user = AuthenticatedUser(id="00000000-0000-0000-0000-000000000001", email="test@aura.local", token="fixture-token")
    now = datetime.now(timezone.utc)
    fake_job = SimpleNamespace(id="job_01TESTSOUNDCLOUD", track_id="trk_deezer_123", status="queued")

    from app.api.routes import downloads as downloads_route
    downloads_route._sc_candidates_rate_limits.clear()

    def override_user():
        return user

    app.dependency_overrides[get_current_user] = override_user
    try:
        client = TestClient(app)
        expected_items = [
            {
                "video_id": "726423508",
                "title": "Autre monde",
                "artist": "PNL",
                "album": None,
                "duration": "4:42",
                "cover_uri": "https://i1.sndcdn.com/artworks-abc-t500x500.jpg",
                "provider": "soundcloud",
                "likes_count": 31622,
                "source_url": "https://soundcloud.com/pnl/autre-monde",
            }
        ]
        with patch.object(downloads_route.download_service, "search_soundcloud_candidates", return_value=expected_items) as mock_sc:
            resp = client.get(
                "/downloads/soundcloud/candidates",
                params={"artist": "PNL", "title": "Autre monde", "duration_ms": 281000, "limit": 5},
            )
        assert resp.status_code == 200
        body = resp.json()["data"]["items"]
        assert body[0]["provider"] == "soundcloud"
        assert body[0]["likes_count"] == 31622
        mock_sc.assert_called_once_with(artist="PNL", title="Autre monde", query=None, duration_ms=281000, limit=5)

        with patch.object(
            downloads_route.download_service,
            "search_soundcloud_candidates",
            side_effect=ProviderUnavailable("SoundCloud temporairement indisponible"),
        ):
            resp_503 = client.get("/downloads/soundcloud/candidates", params={"query": "PNL"})
        assert resp_503.status_code == 503

        async def fake_resolve(**kwargs):
            assert kwargs["provider"] == "soundcloud"
            assert kwargs["video_id"] == "726423508"
            return fake_job

        with patch.object(downloads_route.download_service, "resolve_job", side_effect=fake_resolve):
            r_res = client.post(
                "/downloads/job_01TESTSOUNDCLOUD/resolve",
                json={"video_id": "726423508", "provider": "soundcloud"},
            )
        assert r_res.status_code == 200

        async def fake_reassign(**kwargs):
            assert kwargs["provider"] == "soundcloud"
            assert kwargs["video_id"] == "726423508"
            return fake_job

        with patch.object(downloads_route.download_service, "reassign_track_audio", side_effect=fake_reassign):
            r_rea = client.post(
                "/downloads/reassign",
                json={"track_id": "trk_deezer_123", "video_id": "726423508", "provider": "soundcloud"},
            )
        assert r_rea.status_code == 201
    finally:
        app.dependency_overrides.clear()
        downloads_route._sc_candidates_rate_limits.clear()


def test_soundcloud_route_requires_auth():
    client = TestClient(app)
    resp = client.get("/downloads/soundcloud/candidates", params={"query": "PNL"})
    assert resp.status_code == 401


def test_execute_workflow_maps_soundcloud_preview_only_error(tmp_path: Path):
    svc = ds_module.DownloadService.__new__(ds_module.DownloadService)
    svc._attempts = {}
    svc._closing = False
    statuses = []

    async def fake_update(_attempt, **changes):
        statuses.append(changes)
        return True

    async def fake_with_attempt(_attempt, fn):
        return fn(attempt.job)

    svc._update_job_status = fake_update
    svc._with_attempt = fake_with_attempt
    svc.deezer_client = SimpleNamespace()

    job = ds_module.DownloadJob(
        id="job_01SCPREVIEWTEST",
        user_id="00000000-0000-0000-0000-000000000001",
        track_id="trk_test_1",
        provider_name="soundcloud",
        status="running",
        created_at=datetime.now(timezone.utc),
        updated_at=datetime.now(timezone.utc),
    )
    attempt = ds_module.DownloadAttempt(job)
    captured = {}

    class FakeYdl:
        def __init__(self, opts):
            captured["opts"] = opts

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def extract_info(self, target, download=True):
            captured["target"] = target
            raise RuntimeError("ERROR: [soundcloud] 339400425: Requested format is not available.")

    with patch.object(ds_module, "DOWNLOADS_DIR", tmp_path), patch.object(ds_module.yt_dlp, "YoutubeDL", FakeYdl):
        asyncio.run(
            svc._execute_download_workflow(
                attempt,
                {"resolved_video_id": "339400425", "resolved_provider": "soundcloud", "title": "Song", "artist_name": "Artist"},
            )
        )

    assert captured["target"] == "https://api.soundcloud.com/tracks/339400425"
    assert captured["opts"]["format"] == "bestaudio[format_id!*=preview]/best[format_id!*=preview]"
    assert statuses[-1]["status"] == "failed"
    assert statuses[-1]["error_code"] == "soundcloud_preview_only"
