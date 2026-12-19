"""
SoundCloud api-v2 search client for explicit fallback audio resolution.

Never used automatically by default search flows: only invoked when the user
explicitly asks for SoundCloud fallback candidates.
"""

from __future__ import annotations

import logging
import math
import re
import threading
from typing import Any, List, Optional

import httpx
from rapidfuzz import fuzz

from app.services.audio_matching import artist_match_score, title_match_score
from app.services.exceptions import ProviderUnavailable

logger = logging.getLogger(__name__)

_CLIENT_ID_RE = re.compile(r'client_id\s*:\s*"([0-9a-zA-Z]{32})"')
_SCRIPT_SRC_RE = re.compile(r'<script[^>]+src="([^"]+)"')
_NUMERIC_ID_RE = re.compile(r"^\d{1,20}$")
_NOISE_RE = re.compile(
    r"\b(remix|slowed|reverb|sped\s*up|speed\s*up|nightcore|type\s*beat|instrumental|cover|mashup|blend|edit|8d|bass\s*boost)\b",
    re.I,
)
_USER_AGENT = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
)


def _format_duration_ms(duration_ms: Optional[int]) -> Optional[str]:
    if not isinstance(duration_ms, (int, float)) or duration_ms <= 0:
        return None
    total_seconds = int(round(duration_ms / 1000.0))
    hours, rem = divmod(total_seconds, 3600)
    minutes, seconds = divmod(rem, 60)
    if hours > 0:
        return f"{hours}:{minutes:02d}:{seconds:02d}"
    return f"{minutes}:{seconds:02d}"


def _upgrade_artwork_url(url: Any) -> Optional[str]:
    if not isinstance(url, str):
        return None
    cleaned = url.strip()
    if not cleaned.startswith("https://"):
        return None
    return re.sub(r"-large\.(jpg|png|jpeg)(?=$|\?)", r"-t500x500.\1", cleaned, flags=re.I)


def _safe_soundcloud_url(url: Any) -> Optional[str]:
    if not isinstance(url, str):
        return None
    cleaned = url.strip()
    if cleaned.startswith("https://soundcloud.com/"):
        return cleaned
    return None


def _is_preview_or_blocked(item: dict[str, Any]) -> bool:
    item_id = str(item.get("id") or "")
    if not _NUMERIC_ID_RE.fullmatch(item_id):
        return True
    policy = str(item.get("policy") or "").upper()
    if policy in ("SNIP", "BLOCK"):
        return True
    media = item.get("media")
    transcodings = media.get("transcodings") if isinstance(media, dict) else None
    if not isinstance(transcodings, list) or not transcodings:
        return True
    if all(bool(t.get("snipped")) for t in transcodings if isinstance(t, dict)):
        return True
    duration_ms = item.get("duration") or 0
    full_duration_ms = item.get("full_duration") or 0
    if (
        isinstance(full_duration_ms, (int, float))
        and isinstance(duration_ms, (int, float))
        and full_duration_ms > 60_000
        and duration_ms <= 35_000
    ):
        return True
    return False


def _score_candidate(
    item: dict[str, Any],
    *,
    artist: str,
    title: str,
    query: str,
    duration_ms: Optional[int],
) -> tuple[float, int]:
    raw_title = str(item.get("title") or "").strip()
    user = item.get("user") if isinstance(item.get("user"), dict) else {}
    uploader = str(user.get("username") or "").strip()
    pub_meta = item.get("publisher_metadata") if isinstance(item.get("publisher_metadata"), dict) else {}
    pub_artist = str(pub_meta.get("artist") or "").strip()
    likes = int(item.get("likes_count") or 0)
    if likes < 0:
        likes = 0
    item_duration_ms = item.get("duration") or 0

    cand_title = raw_title
    cand_artists: List[str] = [a for a in (pub_artist, uploader) if a]
    for sep in (" - ", " – "):
        if sep in raw_title:
            left, right = raw_title.split(sep, 1)
            if left.strip():
                cand_artists.append(left.strip())
            if right.strip():
                cand_title = right.strip()
            break

    clean_artist = artist.strip()
    clean_title = title.strip()
    clean_query = query.strip()

    if clean_artist or clean_title:
        t_score = 0.0
        if clean_title:
            t_score = max(
                title_match_score(clean_title, raw_title),
                title_match_score(clean_title, cand_title),
            )
        a_score = artist_match_score(clean_artist, cand_artists) if clean_artist else 0.0
        if a_score == 0.0 and clean_artist and clean_artist.casefold() in raw_title.casefold():
            a_score = 70.0
        if clean_artist and clean_title:
            meta_score = 0.65 * t_score + 0.35 * a_score
        elif clean_title:
            meta_score = float(t_score)
        else:
            meta_score = float(a_score)
        reference_text = clean_title or clean_query
    else:
        combined = f"{uploader} {raw_title}".strip().casefold()
        q_lower = clean_query.casefold()
        meta_score = 0.6 * fuzz.token_set_ratio(q_lower, combined) + 0.4 * fuzz.ratio(q_lower, combined)
        reference_text = clean_query

    req_noise = {m.casefold() for m in _NOISE_RE.findall(reference_text)}
    found_noise = {m.casefold() for m in _NOISE_RE.findall(raw_title)}
    noise_pen = 35.0 if (found_noise - req_noise) else 0.0
    if " x " in raw_title.casefold() and " x " not in reference_text.casefold():
        noise_pen += 25.0

    dur_pen = 0.0
    if duration_ms and duration_ms > 0 and isinstance(item_duration_ms, (int, float)) and item_duration_ms > 0:
        diff_s = abs(item_duration_ms - duration_ms) / 1000.0
        if diff_s <= 15.0:
            dur_pen = 0.0
        elif diff_s <= 40.0:
            dur_pen = 15.0
        else:
            dur_pen = 35.0

    like_bonus = min(25.0, math.log10(likes + 1) * 5.5)
    total = meta_score - noise_pen - dur_pen + like_bonus
    return total, likes


class SoundCloudClient:
    """Thread-safe SoundCloud api-v2 client using auto-extracted public client_id."""

    def __init__(self, timeout: float = 15.0, http_client: Optional[httpx.Client] = None) -> None:
        self._timeout = timeout
        self._http_client = http_client
        self._client_id: Optional[str] = None
        self._lock = threading.Lock()

    def _create_client(self) -> httpx.Client:
        return httpx.Client(
            timeout=self._timeout,
            headers={"User-Agent": _USER_AGENT},
            follow_redirects=True,
        )

    def _extract_client_id(self, client: httpx.Client) -> str:
        resp = client.get("https://soundcloud.com/")
        resp.raise_for_status()
        for src in reversed(_SCRIPT_SRC_RE.findall(resp.text)):
            if "sndcdn.com" not in src:
                continue
            try:
                js_resp = client.get(src)
                if js_resp.status_code != 200:
                    continue
                match = _CLIENT_ID_RE.search(js_resp.text)
                if match:
                    return match.group(1)
            except Exception:
                continue
        raise ProviderUnavailable("SoundCloud temporairement indisponible")

    def _get_client_id(self, client: httpx.Client, *, force_refresh: bool = False) -> str:
        with self._lock:
            if force_refresh or not self._client_id:
                self._client_id = self._extract_client_id(client)
            return self._client_id

    def _invalidate_client_id(self) -> None:
        with self._lock:
            self._client_id = None

    def _run_search(self, target_query: str, limit: int, *, artist: str, title: str, duration_ms: Optional[int]) -> List[dict]:
        owned = self._http_client is None
        client = self._http_client if self._http_client is not None else self._create_client()
        try:
            api_limit = min(max(limit * 2, 15), 25)
            response = None
            for attempt in range(2):
                client_id = self._get_client_id(client, force_refresh=(attempt == 1))
                response = client.get(
                    "https://api-v2.soundcloud.com/search/tracks",
                    params={"q": target_query, "limit": api_limit, "client_id": client_id},
                )
                if response.status_code in (401, 403) and attempt == 0:
                    self._invalidate_client_id()
                    continue
                break

            if response is None or response.status_code != 200:
                status = response.status_code if response is not None else "none"
                logger.warning("SoundCloud search failed with HTTP %s", status)
                raise ProviderUnavailable("SoundCloud temporairement indisponible")

            payload = response.json()
            items = payload.get("collection") if isinstance(payload, dict) else None
            if not isinstance(items, list):
                return []

            ranked: List[tuple[float, int, dict]] = []
            seen_ids: set[str] = set()
            for item in items:
                if not isinstance(item, dict):
                    continue
                if _is_preview_or_blocked(item):
                    continue
                item_id = str(item.get("id"))
                if item_id in seen_ids:
                    continue
                seen_ids.add(item_id)

                score, likes = _score_candidate(
                    item,
                    artist=artist,
                    title=title,
                    query=target_query,
                    duration_ms=duration_ms,
                )
                user = item.get("user") if isinstance(item.get("user"), dict) else {}
                pub_meta = item.get("publisher_metadata") if isinstance(item.get("publisher_metadata"), dict) else {}
                display_artist = (
                    str(pub_meta.get("artist") or "").strip()
                    or str(user.get("username") or "").strip()
                    or artist.strip()
                )
                cover_uri = _upgrade_artwork_url(item.get("artwork_url")) or _upgrade_artwork_url(user.get("avatar_url"))
                source_url = _safe_soundcloud_url(item.get("permalink_url"))
                ranked.append(
                    (
                        score,
                        likes,
                        {
                            "video_id": item_id,
                            "title": str(item.get("title") or "").strip(),
                            "artist": display_artist,
                            "album": None,
                            "duration": _format_duration_ms(item.get("duration")),
                            "cover_uri": cover_uri,
                            "provider": "soundcloud",
                            "likes_count": likes,
                            "source_url": source_url,
                        },
                    )
                )

            ranked.sort(key=lambda row: (-row[0], -row[1]))
            return [row[2] for row in ranked[:limit]]
        except ProviderUnavailable:
            raise
        except Exception as exc:
            logger.warning("SoundCloud search error (%s)", type(exc).__name__)
            raise ProviderUnavailable("SoundCloud temporairement indisponible") from None
        finally:
            if owned:
                client.close()

    def search_tracks(
        self,
        query: str,
        limit: int = 10,
        artist: str = "",
        title: str = "",
        duration_ms: Optional[int] = None,
    ) -> List[dict]:
        clean_query = (query or "").strip()
        if not clean_query:
            clean_query = f"{(artist or '').strip()} {(title or '').strip()}".strip()
        if not clean_query:
            return []
        bounded_limit = min(max(1, int(limit)), 20)
        return self._run_search(
            clean_query,
            bounded_limit,
            artist=artist or "",
            title=title or "",
            duration_ms=duration_ms,
        )
