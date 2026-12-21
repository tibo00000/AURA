"""Tests for secret-free download error classification, stage tracking, and aura_diag logging."""

from __future__ import annotations

import asyncio
import json
import logging
from datetime import datetime, timezone
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock, patch

import pytest

from app.core.aura_id_codec import build_aura_id
from app.core.operational_logging import SafeFormatter
from app.services import download_service as ds_module
from app.services.download_errors import classify_download_exception, extract_http_status

SECRET_MARKER = "SYNTHETIC_SECRET_TOKEN_XYZ"


@pytest.mark.parametrize(
    "provider,stage,message,expected_code",
    [
        ("soundcloud", "extract", "ERROR: [soundcloud] 123: Requested format is not available", "soundcloud_preview_only"),
        ("youtube", "extract", "Sign in to confirm you're not a bot", "youtube_bot_or_cookies"),
        ("youtube", "extract", "YouTube PO token unavailable", "po_token_failed"),
        ("youtube", "download_init", "HTTP Error 429: Too Many Requests", "provider_rate_limited"),
        ("youtube", "download_stream", "ERROR: unable to download video data: HTTP Error 403: Forbidden", "provider_forbidden"),
        ("youtube", "download_init", "HTTPSConnectionPool: Read timed out. (read timeout=30)", "provider_timeout"),
        ("youtube", "download_init", "Socket read timed out", "provider_timeout"),
        ("youtube", "download_stream", "Connection reset by peer", "provider_network_error"),
        ("youtube", "extract", "HTTP Error 502: Bad Gateway", "provider_upstream_5xx"),
        ("youtube", "extract", "The uploader has not made this video available in your country", "video_geo_restricted"),
        ("youtube", "extract", "Private video", "video_age_or_private"),
        ("youtube", "extract", "Video unavailable", "video_unavailable"),
        ("youtube", "extract", "a.addOnDisposeCallback is not a function", "js_solver_failed"),
        ("youtube", "postprocess", "Conversion failed", "ffmpeg_postprocess_failed"),
        ("youtube", "extract", "Requested format is not available", "format_unavailable"),
        ("youtube", "extract", "No match found", "no_match"),
        ("youtube", "extract", "Completely unknown failure", "job_failed"),
    ],
)
def test_classify_download_exception_categories(provider, stage, message, expected_code):
    exc = RuntimeError(f"{message} https://example.test/?token={SECRET_MARKER}")
    diag = classify_download_exception(exc, provider=provider, stage=stage, elapsed_s=126.4)
    assert diag["error_code"] == expected_code
    assert diag["provider"] == provider
    assert diag["stage"] == stage
    assert diag["duration_ms"] == 126400
    assert f"provider={provider}" in diag["error_message"]
    assert f"stage={stage}" in diag["error_message"]
    assert "exc=RuntimeError" in diag["error_message"]
    assert "dur=126s" in diag["error_message"]
    assert SECRET_MARKER not in diag["error_message"]
    assert "https://" not in diag["error_message"]


def test_classify_timeout_error_instance_and_http_status_chain():
    class FakeHttpError(Exception):
        def __init__(self, code):
            super().__init__("failure")
            self.code = code

    wrapped = RuntimeError("wrapper")
    wrapped.__cause__ = FakeHttpError(403)
    assert extract_http_status(wrapped) == 403
    diag = classify_download_exception(wrapped, provider="youtube", stage="download_stream", elapsed_s=12.0)
    assert diag["error_code"] == "provider_forbidden"
    assert diag["http_status"] == 403
    assert "http=403" in diag["error_message"]

    timeout_diag = classify_download_exception(TimeoutError(SECRET_MARKER), stage="download_init", elapsed_s=30.0)
    assert timeout_diag["error_code"] == "provider_timeout"
    assert SECRET_MARKER not in timeout_diag["error_message"]


def test_safe_formatter_emits_only_allowlisted_aura_diag():
    record = logging.LogRecord(
        "app.services.download_service",
        logging.WARNING,
        __file__,
        10,
        f"download_attempt_failed {SECRET_MARKER}",
        (),
        None,
    )
    record.aura_diag = {
        "event": "download_attempt_failed",
        "job_id": "job_01MABJ3GTH123P0BC6NXW3YFMZ",
        "provider": "youtube",
        "stage": "download_init",
        "error_code": "provider_timeout",
        "error_type": "DownloadError",
        "http_status": 504,
        "duration_ms": 126400,
        "progress_percent": 5.0,
        "raw_message": SECRET_MARKER,
        "url": f"https://example.test/?token={SECRET_MARKER}",
    }
    output = SafeFormatter().format(record)
    assert SECRET_MARKER not in output
    data = json.loads(output)
    assert data["event"] == "download_attempt_failed"
    assert data["job_id"] == "job_01MABJ3GTH123P0BC6NXW3YFMZ"
    assert data["provider"] == "youtube"
    assert data["stage"] == "download_init"
    assert data["error_code"] == "provider_timeout"
    assert data["error_type"] == "DownloadError"
    assert data["http_status"] == 504
    assert data["duration_ms"] == 126400
    assert data["progress_percent"] == 5.0
    assert "raw_message" not in data
    assert "url" not in data

    # Invalid values are silently dropped
    bad = logging.LogRecord("app", logging.WARNING, __file__, 10, "msg", (), None)
    bad.aura_diag = {
        "event": "arbitrary_event",
        "job_id": "../evil",
        "provider": "unknown",
        "stage": "evil",
        "error_code": f"BAD {SECRET_MARKER}",
        "error_type": f"bad {SECRET_MARKER}",
        "http_status": True,
        "duration_ms": -5,
        "progress_percent": float("nan"),
    }
    bad_out = SafeFormatter().format(bad)
    assert SECRET_MARKER not in bad_out
    bad_data = json.loads(bad_out)
    assert bad_data["event"] == "log"
    assert "job_id" not in bad_data
    assert "provider" not in bad_data
    assert "stage" not in bad_data
    assert "error_code" not in bad_data
    assert "http_status" not in bad_data


def test_workflow_tracks_stages_and_emits_structured_failure(tmp_path: Path, caplog):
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
        id="job_01DIAGSTAGETEST",
        user_id="00000000-0000-0000-0000-000000000001",
        track_id="trk_test_stage",
        provider_name="youtube",
        status="running",
        created_at=datetime.now(timezone.utc),
        updated_at=datetime.now(timezone.utc),
    )
    attempt = ds_module.DownloadAttempt(job)

    class FakeYdl:
        def __init__(self, opts):
            self.opts = opts

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def extract_info(self, target, download=True):
            for hook in self.opts["progress_hooks"]:
                hook({"status": "downloading", "downloaded_bytes": 0, "total_bytes": 1000})
            raise RuntimeError(f"Read timed out https://example.test/?token={SECRET_MARKER}")

    with caplog.at_level(logging.WARNING, logger="app.services.download_service"), patch.object(
        ds_module, "DOWNLOADS_DIR", tmp_path
    ), patch.object(ds_module.yt_dlp, "YoutubeDL", FakeYdl):
        asyncio.run(
            svc._execute_download_workflow(
                attempt,
                {"resolved_video_id": "z1tyRICas2Y", "title": "Maudit", "artist_name": "Vald"},
            )
        )

    assert statuses[-1]["status"] == "failed"
    assert statuses[-1]["error_code"] == "provider_timeout"
    assert "provider=youtube stage=download_init exc=RuntimeError" in statuses[-1]["error_message"]
    assert SECRET_MARKER not in statuses[-1]["error_message"]
    diag_records = [r for r in caplog.records if getattr(r, "aura_diag", None)]
    assert diag_records
    assert diag_records[-1].aura_diag["stage"] == "download_init"
    assert diag_records[-1].aura_diag["error_code"] == "provider_timeout"


def test_workflow_classifies_deezer_metadata_failure():
    svc = ds_module.DownloadService.__new__(ds_module.DownloadService)
    svc._attempts = {}
    svc._closing = False
    statuses = []

    async def fake_update(_attempt, **changes):
        statuses.append(changes)
        return True

    svc._update_job_status = fake_update
    svc.deezer_client = SimpleNamespace(get_track=AsyncMock(side_effect=RuntimeError("Deezer 503")))

    track_id = build_aura_id("track", "deezer", "123456")
    job = ds_module.DownloadJob(
        id="job_01DIAGDEEZERFAIL",
        user_id="00000000-0000-0000-0000-000000000001",
        track_id=track_id,
        provider_name="youtube",
        status="running",
        playlist_acquisition=False,
        created_at=datetime.now(timezone.utc),
        updated_at=datetime.now(timezone.utc),
    )
    attempt = ds_module.DownloadAttempt(job)
    asyncio.run(svc._execute_download_workflow(attempt, None))

    assert statuses[-1]["status"] == "failed"
    assert statuses[-1]["error_code"] == "deezer_metadata_failed"
    assert "provider=deezer stage=metadata exc=RuntimeError" in statuses[-1]["error_message"]
