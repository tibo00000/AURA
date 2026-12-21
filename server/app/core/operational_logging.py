"""Opt-in operational logging: emit structure, never request/exception free text."""

import contextvars
import json
import logging
import math
import re
import traceback
from datetime import datetime, timezone
from pathlib import Path
from uuid import UUID, uuid4


request_id = contextvars.ContextVar("operational_request_id", default=None)
_symbol = re.compile(r"^[A-Za-z_][A-Za-z0-9_<>.]*$")
_diag_job_id = re.compile(r"^job_[A-Za-z0-9_-]{1,128}$")
_diag_error_code = re.compile(r"^[a-z0-9_]{1,64}$")
_diag_events = frozenset({"download_attempt_failed", "download_attempt_succeeded"})
_diag_providers = frozenset({"youtube", "soundcloud", "deezer"})
_diag_stages = frozenset({"metadata", "resolve", "extract", "download_init", "download_stream", "postprocess", "publish"})


def _filter_aura_diag(raw):
    if not isinstance(raw, dict):
        return {}
    out = {}
    ev = raw.get("event")
    if isinstance(ev, str) and ev in _diag_events:
        out["event"] = ev
    jid = raw.get("job_id")
    if isinstance(jid, str) and _diag_job_id.fullmatch(jid):
        out["job_id"] = jid
    prov = raw.get("provider")
    if isinstance(prov, str) and prov in _diag_providers:
        out["provider"] = prov
    stage = raw.get("stage")
    if isinstance(stage, str) and stage in _diag_stages:
        out["stage"] = stage
    code = raw.get("error_code")
    if isinstance(code, str) and _diag_error_code.fullmatch(code):
        out["error_code"] = code
    err_type = raw.get("error_type")
    if isinstance(err_type, str):
        sym = _code_symbol(err_type)
        if sym != "unknown":
            out["error_type"] = sym
    status = raw.get("http_status")
    if isinstance(status, int) and not isinstance(status, bool) and 100 <= status <= 599:
        out["http_status"] = status
    duration_ms = raw.get("duration_ms")
    if isinstance(duration_ms, int) and not isinstance(duration_ms, bool) and 0 <= duration_ms <= 86_400_000:
        out["duration_ms"] = duration_ms
    progress = raw.get("progress_percent")
    if isinstance(progress, (int, float)) and not isinstance(progress, bool) and math.isfinite(progress) and 0.0 <= progress <= 100.0:
        out["progress_percent"] = round(float(progress), 1)
    return out


def _code_symbol(value):
    return value if isinstance(value, str) and _symbol.fullmatch(value) else "unknown"


class SafeFormatter(logging.Formatter):
    """Allowlist fields; don't evaluate getMessage(), repr(exc), extra or source lines."""

    def __init__(self):
        super().__init__()
        logging.captureWarnings(True)

    def format(self, record):
        try:
            return self._structured(record)
        except Exception:
            # logging.handleError would otherwise print the raw message/arguments.
            return '{"event":"logging_format_failed","level":"ERROR"}'

    def _structured(self, record):
        event = {
            "timestamp": datetime.fromtimestamp(record.created, timezone.utc).isoformat(),
            "level": logging.getLevelName(record.levelno),
            "event": "exception" if record.exc_info else "log",
            "source": {"module": _code_symbol(record.module), "function": _code_symbol(record.funcName), "line": record.lineno},
            "request_id": request_id.get(),
        }
        if record.name == "uvicorn.access":
            event["event"] = "http_access"
            args = record.args
            if isinstance(args, tuple) and len(args) == 5:
                _, method, target, _, status = args
                if method in ("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"):
                    event["method"] = method
                if isinstance(target, str):
                    event["path"] = target.partition("?")[0]
                if isinstance(status, int) and 100 <= status <= 599:
                    event["status"] = status
        if record.exc_info:
            kind, _, tb = record.exc_info
            event["error_type"] = _code_symbol(getattr(kind, "__name__", None))
            # extract_tb() can read source; walking the traceback accesses frames only.
            event["frames"] = [
                {"module": _code_symbol(Path(frame.f_code.co_filename).stem),
                 "function": _code_symbol(frame.f_code.co_name), "line": line}
                for frame, line in traceback.walk_tb(tb)
            ][-20:]
        diag = _filter_aura_diag(getattr(record, "aura_diag", None))
        if diag:
            event.update(diag)
        return json.dumps(event, ensure_ascii=True, separators=(",", ":"))


class RequestContext:
    """ASGI pass-through: correlate logs without buffering or reading request bodies."""

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            return await self.app(scope, receive, send)
        identifier = None
        for name, value in scope.get("headers", ()):
            if name.lower() == b"x-request-id":
                try:
                    candidate = str(UUID(value.decode("ascii")))
                    if candidate == value.decode("ascii").lower():
                        identifier = candidate
                except (ValueError, UnicodeError):
                    pass
                break
        identifier = identifier or str(uuid4())
        context = request_id.set(identifier)

        async def response(message):
            if message["type"] == "http.response.start":
                headers = [(k, v) for k, v in message.get("headers", ()) if k.lower() != b"x-request-id"]
                message = {**message, "headers": [*headers, (b"x-request-id", identifier.encode("ascii"))]}
            await send(message)

        try:
            await self.app(scope, receive, response)
        except Exception:
            # Uvicorn logs again outside our context; retain one correlated error here.
            logging.getLogger(__name__).exception("request_failed")
            raise
        finally:
            request_id.reset(context)


def create_app():
    # Deferred until after Uvicorn dictConfig, including warnings during app imports.
    from app.main import app
    return RequestContext(app)
