"""Pure, secret-free classification for audio download failures."""

from __future__ import annotations

import re
from typing import Any, Optional

ALLOWED_PROVIDERS = frozenset({"youtube", "soundcloud", "deezer"})
ALLOWED_STAGES = frozenset({
    "metadata",
    "resolve",
    "extract",
    "download_init",
    "download_stream",
    "postprocess",
    "publish",
})

_SYMBOL_RE = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")
_HTTP_ERROR_RE = re.compile(r"\bhttp(?:\s+error)?\s+([1-5]\d{2})\b", re.I)


def safe_exception_class(exc: BaseException) -> str:
    name = type(exc).__name__
    return name if isinstance(name, str) and _SYMBOL_RE.fullmatch(name) else "Exception"


def _iter_exception_chain(exc: BaseException):
    seen: set[int] = set()
    stack: list[Any] = [exc]
    while stack:
        current = stack.pop(0)
        if current is None or id(current) in seen:
            continue
        seen.add(id(current))
        yield current
        if isinstance(current, BaseException):
            stack.append(current.__cause__)
            stack.append(current.__context__)
            exc_info = getattr(current, "exc_info", None)
            if isinstance(exc_info, tuple) and len(exc_info) >= 2:
                stack.append(exc_info[1])


def _valid_http_status(value: Any) -> Optional[int]:
    if isinstance(value, bool):
        return None
    if isinstance(value, int) and 100 <= value <= 599:
        return value
    return None


def extract_http_status(exc: BaseException) -> Optional[int]:
    for item in _iter_exception_chain(exc):
        for attr in ("code", "status"):
            status = _valid_http_status(getattr(item, attr, None))
            if status is not None:
                return status
        response = getattr(item, "response", None)
        if response is not None:
            status = _valid_http_status(getattr(response, "status_code", None))
            if status is not None:
                return status
        try:
            text = str(item)
        except Exception:
            text = ""
        if text:
            match = _HTTP_ERROR_RE.search(text)
            if match:
                return int(match.group(1))
    return None


def classify_download_exception(
    exc: BaseException,
    *,
    provider: str = "youtube",
    stage: str = "extract",
    elapsed_s: Optional[float] = None,
) -> dict[str, Any]:
    """Return a structured, secret-free diagnostic for a download failure."""
    clean_provider = provider if provider in ALLOWED_PROVIDERS else "youtube"
    clean_stage = stage if stage in ALLOWED_STAGES else "extract"
    exc_type = safe_exception_class(exc)
    http_status = extract_http_status(exc)

    parts: list[str] = []
    has_timeout_type = False
    for item in _iter_exception_chain(exc):
        if isinstance(item, TimeoutError):
            has_timeout_type = True
        try:
            parts.append(str(item).lower())
        except Exception:
            continue
    diagnostic = " ".join(parts)

    if clean_provider == "soundcloud" and "requested format is not available" in diagnostic:
        code, summary = "soundcloud_preview_only", "Extrait 30 s uniquement sur SoundCloud"
    elif any(w in diagnostic for w in ("not a bot", "bot", "sign in", "cookie", "login required")):
        code, summary = "youtube_bot_or_cookies", "YouTube sign in or cookies required"
    elif "po_token" in diagnostic or "po-token" in diagnostic or "po token" in diagnostic:
        code, summary = "po_token_failed", "YouTube PO-token unavailable"
    elif http_status == 429 or "too many requests" in diagnostic or "rate limit" in diagnostic:
        code, summary = "provider_rate_limited", "Audio provider rate limited (HTTP 429)"
    elif http_status == 403 or "http error 403" in diagnostic or "forbidden" in diagnostic:
        code, summary = "provider_forbidden", "Audio stream forbidden (HTTP 403)"
    elif (
        has_timeout_type
        or http_status in (408, 504)
        or any(w in diagnostic for w in ("timed out", "timeout", "504"))
    ):
        code, summary = "provider_timeout", "Audio provider timeout"
    elif any(
        w in diagnostic
        for w in (
            "connection reset",
            "connection aborted",
            "connection refused",
            "temporary failure in name resolution",
            "name or service not known",
            "incomplete read",
            "remote disconnected",
            "broken pipe",
            "network is unreachable",
            "eof occurred",
            "ssl:",
            "certificate verify failed",
        )
    ):
        code, summary = "provider_network_error", "Audio provider network error"
    elif http_status in (500, 502, 503) or any(
        w in diagnostic for w in ("http error 500", "http error 502", "http error 503", "bad gateway", "service unavailable")
    ):
        code, summary = "provider_upstream_5xx", "Audio provider upstream error"
    elif any(
        w in diagnostic
        for w in (
            "not made this video available in your country",
            "geo-restricted",
            "geo restricted",
            "blocked it in your country",
        )
    ):
        code, summary = "video_geo_restricted", "Audio source geo-restricted"
    elif any(
        w in diagnostic
        for w in ("private video", "members-only", "confirm your age", "age-restricted", "premium members")
    ):
        code, summary = "video_age_or_private", "Audio source private or restricted"
    elif http_status in (404, 410) or any(
        w in diagnostic
        for w in (
            "video unavailable",
            "no longer available",
            "has been removed",
            "account associated with this video",
            "copyright claim",
            "copyright strike",
        )
    ):
        code, summary = "video_unavailable", "Audio source unavailable or removed"
    elif any(
        w in diagnostic
        for w in ("addondisposecallback", "nsig", "ejs", "deno", "signature extraction failed", "js challenge")
    ):
        code, summary = "js_solver_failed", "YouTube player JS solver failed"
    elif clean_stage == "postprocess" or any(
        w in diagnostic for w in ("ffmpeg", "ffprobe", "postprocessing", "postprocessor")
    ):
        code, summary = "ffmpeg_postprocess_failed", "Audio transcoding (FFmpeg) failed"
    elif any(
        w in diagnostic
        for w in ("requested format is not available", "no video formats found", "only images are available")
    ):
        code, summary = "format_unavailable", "Requested audio format unavailable"
    elif any(w in diagnostic for w in ("not found", "no match", "no results")):
        code, summary = "no_match", "Audio source not found"
    else:
        code, summary = "job_failed", "Audio provider failed"

    tags = [f"provider={clean_provider}", f"stage={clean_stage}", f"exc={exc_type}"]
    if http_status is not None:
        tags.append(f"http={http_status}")
    duration_ms: Optional[int] = None
    if elapsed_s is not None and elapsed_s >= 0:
        duration_ms = int(round(elapsed_s * 1000))
        tags.append(f"dur={int(round(elapsed_s))}s")

    return {
        "error_code": code,
        "error_message": f"{summary} [{' '.join(tags)}]",
        "provider": clean_provider,
        "stage": clean_stage,
        "error_type": exc_type,
        "http_status": http_status,
        "duration_ms": duration_ms,
    }
