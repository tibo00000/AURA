"""SQL catalogue derived exclusively from verified shared native audio."""
import asyncio
from datetime import datetime, timezone
import json
import logging
from pathlib import Path
import re
import time
import unicodedata
from urllib.parse import urlsplit
import uuid

from app.core.aura_id_codec import build_aura_id, parse_aura_id, get_streaming_track_id_aliases
from app.services import download_cache
from app.services.catalogue_cache import CatalogueCache
from app.services.catalogue_metadata import target_isrc
from app.services.download_lifecycle import blocking
from app.services.storage_safety import STORAGE_LOCK, stage_json

log = logging.getLogger(__name__)


def reference(value, kind):
    values = get_streaming_track_id_aliases(value) if kind == 'track' and isinstance(value, str) else [value]
    for candidate in values:
        try:
            ref = parse_aura_id(candidate or '', kind)
            valid = ((ref.provider_name == 'deezer' and re.fullmatch(r'[1-9][0-9]{0,19}', ref.provider_id))
                     or (ref.provider_name == 'spotify' and re.fullmatch(r'[A-Za-z0-9]{22}', ref.provider_id))
                     or (ref.provider_name in ('youtube', 'ytm') and re.fullmatch(r'[A-Za-z0-9_-]{11}', ref.provider_id)))
            if valid:
                return build_aura_id(kind, ref.provider_name, ref.provider_id), ref
        except (ValueError, TypeError, AttributeError):
            continue
    return None, None


def text(value, default=''):
    return value[:1000] if isinstance(value, str) and value else default


def normalized(value):
    return ' '.join(unicodedata.normalize('NFKC', value).casefold().split())


def dirty_directory(base):
    path = Path(base) / '_audio_catalogue_dirty'
    if path.is_symlink() or path.is_junction():
        raise ValueError('Unsafe catalogue notification directory')
    return path


def notify_publication(base, identifier):
    """No SQL/network dependency in the audio publication path."""
    import os
    try:
        with STORAGE_LOCK:
            root = dirty_directory(base)
            root.mkdir(parents=True, exist_ok=True, mode=0o700)
            path = root / (download_cache.key(identifier) + '.json')
            os.replace(stage_json(path, dict(track_id=identifier, revision=uuid.uuid4().hex)), path)
    except (OSError, ValueError):
        # A periodic complete reconciliation also finds publications interrupted here.
        log.warning('Audio catalogue notification deferred')


def verified_row(base, identifier, *, cache=None):
    root = download_cache.directory(Path(base))
    with STORAGE_LOCK:
        receipt_path = root / (download_cache.key(identifier) + '.json')
        if not download_cache.regular(receipt_path):
            return None
        before = receipt_path.read_bytes()
        found = download_cache.read_entry(root, download_cache.key(identifier))
        if not found:
            return None
        audio, metadata = found
        if receipt_path.read_bytes() != before:
            return None
        receipt = json.loads(before)
        canonical, ref = reference(identifier, 'track')
        if receipt['track_id'] != identifier:
            return None
        stored, _ = reference(metadata.get('track_id'), 'track')
        if metadata.get('track_id') and (stored != canonical or not canonical and metadata['track_id'] != identifier):
            return None
        size = audio.stat().st_size
        digest = receipt['sha256']
        verified_at = datetime.now(timezone.utc).isoformat()
    asset = dict(storage_key=download_cache.key(identifier), storage_track_id=identifier, audio_sha256=digest,
        size_bytes=size, verified_at=verified_at, metadata={})
    if not canonical:
        asset['metadata'] = dict(title=text(metadata.get('title'),'Sans titre'),
            artist_name=text(metadata.get('artist_name')),album_title=text(metadata.get('album_title')))
        return dict(provider=None,provider_id=None,artists=[],album=None,track=None,asset=asset)
    cache = cache or CatalogueCache(Path(base) / '_catalogue_v1')
    full = {}
    if ref.provider_name == 'deezer':
        try:
            entry = cache.read('track', ref.provider_id)
        except (OSError,ValueError,TypeError):
            entry = None  # Optional metadata must never block indexing a verified audio.
        full = (entry or {}).get('data') or {}
        if not isinstance(full,dict):
            full = {}
        if str(full.get('id', '')) != ref.provider_id:
            full = {}
    credits = []
    artists = []
    for credit in metadata.get('artists') or []:
        if not isinstance(credit, dict):
            continue
        artist_id, artist_ref = reference(credit.get('id'), 'artist')
        if not artist_id or artist_id in {a['id'] for a in artists}:
            continue
        name = text(credit.get('name'), 'Artiste inconnu')
        artists.append(dict(id=artist_id, display_artist_name=name, normalized_name=normalized(name),
            provider_references={artist_ref.provider_name: artist_ref.provider_id}))
        credits.append(dict(id=artist_id, name=name, role=credit.get('role') if credit.get('role') in
            ('primary','performer','featured') else 'performer', provider=artist_ref.provider_name,
            provider_id=artist_ref.provider_id))
    primary, primary_ref = reference(metadata.get('artist_id'), 'artist')
    if primary and primary not in {a['id'] for a in artists}:
        name = text(metadata.get('artist_name'), 'Artiste inconnu')
        artists.append(dict(id=primary, display_artist_name=name, normalized_name=normalized(name),
            provider_references={primary_ref.provider_name: primary_ref.provider_id}))
    primary = primary or next((c['id'] for c in credits if c['role'] == 'primary'), None)
    album_id, album_ref = reference(metadata.get('album_id'), 'album')
    manual = metadata.get('metadata_provenance') or {}
    manual = manual if isinstance(manual,dict) else {}
    provider_album = full.get('album') or {}
    provider_album = provider_album if isinstance(provider_album,dict) else {}
    if not album_id and 'manual' not in manual.get('album_id', []) and str(provider_album.get('id', '')).isdigit():
        album_id = build_aura_id('album', 'deezer', str(provider_album['id']))
        album_ref = parse_aura_id(album_id, 'album')
    album_name = text(metadata.get('album_title')) or text(provider_album.get('title'))
    album = dict(id=album_id, display_album_title=album_name or 'Album inconnu',
        normalized_title=normalized(album_name), artist_id=primary,
        provider_references={album_ref.provider_name: album_ref.provider_id}) if album_id else None
    title = text(metadata.get('title'), 'Sans titre')
    duration = metadata.get('duration_ms')
    duration = duration if isinstance(duration, int) and not isinstance(duration, bool) and 0 <= duration <= 2147483647 else None
    cover = text(metadata.get('cover_uri'))
    try:
        parts = urlsplit(cover)
        cover = cover if parts.scheme == 'https' and parts.hostname and not parts.username and not parts.password else None
    except ValueError:
        cover = None
    details = dict(artist_name=text(metadata.get('artist_name'), 'Artiste inconnu'),
        album_title=album_name or None, cover_uri=cover)
    return dict(provider=ref.provider_name, provider_id=ref.provider_id, artists=artists, album=album,
        track=dict(id=canonical, display_title=title, normalized_title=normalized(title), artist_id=primary,
            album_id=album_id, duration_ms=duration, provider_references={ref.provider_name: ref.provider_id},
            artists=credits, isrc=target_isrc(metadata), catalogue_metadata=details),
        asset=asset)


class AudioCatalogue:
    def __init__(self, base, db):
        self.base, self.db = Path(base), db
        self.stopping = asyncio.Event()
        self.last_full = None

    def snapshot(self):
        root = download_cache.directory(self.base)
        if not root.is_dir():
            raise ValueError('Native audio storage unavailable; inventory not complete')
        rows = []
        for path in sorted(root.glob('*.json')):
            if not download_cache.regular(path):
                continue
            try:
                data = json.loads(path.read_text(encoding='utf-8'))
            except json.JSONDecodeError:
                continue  # Receipt invalid: it cannot prove an available asset.
            identifier = data.get('track_id')
            if not isinstance(identifier, str) or download_cache.key(identifier) != path.stem:
                continue
            row = verified_row(self.base, identifier)
            if row:
                rows.append(row)
        return rows

    def assets(self):
        result = []
        for offset in range(0, 1000000, 1000):
            rows = self.db.table('audio_catalogue_assets').select('storage_key').order('storage_key').range(offset,offset+999).execute().data
            if not isinstance(rows, list):
                raise ValueError('Incomplete SQL audio inventory')
            result.extend(r['storage_key'] for r in rows)
            if len(rows) < 1000:
                return result
        raise ValueError('SQL inventory exceeds reconciliation bound')

    def sync(self, *, force=False):
        started = datetime.now(timezone.utc).isoformat()
        root = dirty_directory(self.base)
        events = []
        if root.is_dir():
            for path in sorted(root.glob('*.json'))[:1000]:
                if download_cache.regular(path):
                    raw = path.read_bytes()
                    try:
                        data = json.loads(raw)
                    except json.JSONDecodeError:
                        continue
                    if not isinstance(data.get('track_id'),str) or download_cache.key(data['track_id']) != path.stem:
                        continue
                    events.append((path, raw, data['track_id']))
        full = force or self.last_full is None or time.monotonic() - self.last_full >= 3600
        if full:
            rows = self.snapshot()
            present = {row['asset']['storage_key'] for row in rows}
            missing = sorted(set(self.assets()) - present)
        else:
            rows, missing = [], []
            for path, raw, identifier in events:
                row = verified_row(self.base, identifier)
                if row:
                    rows.append(row)
                else:
                    missing.append(path.stem)
        applied = 0
        for index in range(0, max(len(rows), len(missing)), 100):
            response = self.db.rpc('aura_sync_audio_catalogue', dict(p_rows=rows[index:index+100],
                p_missing=missing[index:index+100], p_scan_started_at=started)).execute().data
            if not isinstance(response, dict) or not isinstance(response.get('applied'), int):
                raise ValueError('Unconfirmed catalogue write')
            applied += response['applied']
        with STORAGE_LOCK:
            for path, raw, _ in events:
                if path.exists() and path.read_bytes() == raw:
                    path.unlink()
        if full:
            self.last_full = time.monotonic()
        return dict(verified=len(rows), applied=applied, unavailable=len(missing), full=full)

    def available(self, cursor=None, limit=50):
        query = self.db.table('tracks').select('id,display_title,artist_id,album_id,duration_ms,artists,isrc,catalogue_metadata,'
            'audio_catalogue_assets!inner(storage_track_id,audio_sha256,available)').eq('audio_catalogue_assets.available',True).order('id')
        if cursor:
            query = query.gt('id',cursor)
        rows = query.limit(limit).execute().data
        if not isinstance(rows,list):
            raise ValueError('Audio catalogue unavailable')
        output = []
        for row in rows:
            for asset in row.get('audio_catalogue_assets') or []:
                if asset.get('available') is not True:
                    continue
                actual = verified_row(self.base, asset['storage_track_id'])
                if actual and actual['track'] and actual['track']['id'] == row['id'] and actual['asset']['audio_sha256'] == asset['audio_sha256']:
                    meta = row.get('catalogue_metadata') or {}
                    output.append(dict(id=row['id'],title=row['display_title'],artist_id=row.get('artist_id'),
                        album_id=row.get('album_id'),duration_ms=row.get('duration_ms'),artists=row.get('artists')or[],
                        isrc=row.get('isrc'),**{k:meta.get(k)for k in ('artist_name','album_title','cover_uri')}))
                    break
        return dict(items=output,next_cursor=rows[-1]['id'] if rows and len(rows)==limit else None)

    async def run(self):
        while not self.stopping.is_set():
            try:
                await blocking(self.sync)
            except asyncio.CancelledError:
                raise
            except Exception:
                log.warning('Audio SQL catalogue reconciliation deferred')
            try:
                await asyncio.wait_for(self.stopping.wait(),timeout=20)
            except TimeoutError:
                pass
