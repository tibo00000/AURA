"""Public catalogue metadata only. Never stores audio, tokens or user profiles."""
import asyncio
import hashlib
import json
import os
from pathlib import Path
import re
import time

from app.config import get_settings
from app.services.storage_safety import STORAGE_LOCK, stage_json

WEEK = 7 * 86400
_KINDS = {'artist', 'album', 'track', 'pages', 'discography', 'scan', 'musicbrainz'}
_FIELDS = {
    'id', 'name', 'title', 'title_short', 'title_version', 'type', 'isrc', 'upc',
    'duration', 'track_position', 'disk_number', 'rank', 'release_date', 'record_type',
    'readable', 'available', 'explicit_lyrics', 'explicit_content_lyrics',
    'explicit_content_cover', 'bpm', 'gain', 'nb_tracks', 'nb_album', 'nb_fan',
    'label', 'genre_id', 'genres', 'contributors', 'artist', 'album', 'role',
    'picture', 'picture_small', 'picture_medium', 'picture_big', 'picture_xl',
    'cover', 'cover_small', 'cover_medium', 'cover_big', 'cover_xl', 'data',
    'available_countries', 'alternative',
}


class CatalogueBudget(Exception):
    """The scan is durable and can continue on a later pass."""


class RequestBudget:
    def __init__(self, maximum=150, *, parent=None):
        self.remaining = maximum
        self.parent = parent

    def child(self, maximum):
        return RequestBudget(maximum, parent=self)

    def take(self):
        if self.remaining <= 0:
            raise CatalogueBudget()
        if self.parent is not None:
            self.parent.take()
        self.remaining -= 1


def public_metadata(value):
    if isinstance(value, dict):
        return {key: public_metadata(item) for key, item in value.items() if key in _FIELDS}
    if isinstance(value, list):
        return [public_metadata(item) for item in value[:10000]]
    if isinstance(value, str):
        return value[:4000]
    if value is None or isinstance(value, (bool, int, float)):
        return value
    return None


class CatalogueCache:
    def __init__(self, root=None, clock=time.time):
        self.root = Path(root) if root is not None else Path(get_settings().sync_files_dir) / '_catalogue_v1'
        self.clock = clock
        self.locks = {}

    def path(self, kind, key):
        if kind not in _KINDS:
            raise ValueError('Unknown catalogue collection')
        # Check each existing component, including the configured storage parent.
        for part in (self.root, *self.root.parents):
            if part.is_symlink() or part.is_junction():
                raise ValueError('Unsafe catalogue storage')
        directory = self.root / kind
        if directory.is_symlink() or directory.is_junction():
            raise ValueError('Unsafe catalogue collection')
        return directory / (hashlib.sha256(str(key).encode()).hexdigest() + '.json')

    def read(self, kind, key):
        path = self.path(kind, key)
        if path.is_symlink() or path.is_junction():
            raise ValueError('Unsafe catalogue entry')
        if not path.exists():
            return None
        result = json.loads(path.read_text(encoding='utf-8'))
        if result.get('key') != str(key) or result.get('version') != 1:
            raise ValueError('Catalogue identity mismatch')
        return result

    def write(self, kind, key, data, *, complete=True):
        with STORAGE_LOCK:
            path = self.path(kind, key)
            path.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
            entry = dict(version=1, key=str(key), source='musicbrainz' if kind == 'musicbrainz' else 'deezer',
                         fetched_at=self.clock(), complete=complete, data=data)
            os.replace(stage_json(path, entry), path)
            return entry

    def fresh(self, entry):
        return bool(entry and entry.get('complete') and self.clock() - entry['fetched_at'] < WEEK)

    def remember(self, kind, data, *, detail=False, album=None):
        if not isinstance(data, dict) or not re.fullmatch(r'[1-9][0-9]{0,20}', str(data.get('id', ''))):
            return
        with STORAGE_LOCK:
            identifier = str(data['id'])
            old = self.read(kind, identifier)
            incoming = public_metadata(data)
            if album:
                incoming['album'] = {**public_metadata(album), **(incoming.get('album') or {})}
            merged = dict((old or {}).get('data') or {})
            for key, value in incoming.items():
                if value is not None and (detail or not old or not old.get('complete') or key not in merged or merged[key] is None):
                    existing = merged.get(key)
                    if (isinstance(existing, dict) and isinstance(value, dict)
                            and str(existing.get('id')) == str(value.get('id'))):
                        merged[key] = {**existing, **{k: v for k, v in value.items() if v is not None}}
                    else:
                        merged[key] = value
            result = self.write(kind, identifier, merged, complete=detail or bool(old and old.get('complete')))
            # A radio/album summary must not make an old full detail look fresh.
            if old and old.get('complete') and not detail:
                result['fetched_at'] = old['fetched_at']
                path = self.path(kind, identifier)
                os.replace(stage_json(path, result), path)

    async def pages(self, client, path, budget):
        entry = await asyncio.to_thread(self.read, 'pages', path)
        if self.fresh(entry):
            return entry['data']['items']
        progress = (entry or {}).get('data') or {}
        if (entry or {}).get('complete') or self.clock() - progress.get('started_at', 0) > WEEK:
            progress = {}
        items = list(progress.get('items') or [])
        known = {str(item['id']) for item in items}
        for _ in range(100):
            budget.take()
            response = await client.catalogue_page(path, index=len(items), limit=100)
            if not isinstance(response, dict):
                raise ValueError('Invalid catalogue response')
            page = response.get('data')
            if not isinstance(page, list) or any(not isinstance(item, dict) or not str(item.get('id', '')).isdigit() for item in page):
                raise ValueError('Invalid catalogue page')
            new_ids = [str(item['id']) for item in page]
            if len(set(new_ids)) != len(new_ids) or known.intersection(new_ids):
                raise ValueError('Catalogue pagination did not advance')
            if response.get('next') and not page:
                raise ValueError('Empty catalogue page before completion')
            items.extend(public_metadata(page))
            known.update(new_ids)
            total = response.get('total')
            complete = not response.get('next')
            if isinstance(total, int) and (len(items) > total or complete and len(items) != total):
                raise ValueError('Unconfirmed catalogue total')
            progress = dict(items=items, started_at=progress.get('started_at', self.clock()))
            await asyncio.to_thread(self.write, 'pages', path, progress, complete=complete)
            if complete:
                return items
        raise ValueError('Catalogue pagination limit exceeded')

    async def discography(self, client, artist_id, budget):
        async with self.locks.setdefault(artist_id, asyncio.Lock()):
            previous = await asyncio.to_thread(self.read, 'discography', artist_id)
            if self.fresh(previous):
                return previous
            scan = await asyncio.to_thread(self.read, 'scan', artist_id)
            if (scan and scan['data'].get('limited') and
                    self.clock() - scan['fetched_at'] < WEEK):
                return scan
            albums = await self.pages(client, f'/artist/{artist_id}/albums', budget)
            limited = len(albums) > 500
            albums = albums[:500]
            progress = (scan or {}).get('data') or {}
            same_albums = [a['id'] for a in progress.get('albums', [])] == [a['id'] for a in albums]
            resume = same_albums and self.clock() - progress.get('started_at', 0) < WEEK
            rows = progress.get('tracks', []) if resume else []
            tracks = {f"{t['album']['id']}:{t['id']}": t for t in rows}
            cursor = progress.get('next_album', 0) if resume else 0
            started_at = progress.get('started_at', self.clock()) if resume else self.clock()
            def checkpoint(index, *, bounded=False):
                return self.write('scan', artist_id, dict(albums=albums, tracks=list(tracks.values()),
                    next_album=index, started_at=started_at, limited=bounded), complete=False)
            for index in range(cursor, len(albums)):
                album = albums[index]
                await asyncio.to_thread(self.remember, 'album', album)
                try:
                    rows = await self.pages(client, f"/album/{album['id']}/tracks", budget)
                except CatalogueBudget:
                    await asyncio.to_thread(checkpoint, index)
                    raise
                for track in rows:
                    if len(tracks) >= 25000:
                        return await asyncio.to_thread(checkpoint, index, bounded=True)
                    await asyncio.to_thread(self.remember, 'track', track, album=album)
                    # Preserve every edition; recording deduplication belongs to selection.
                    key = f"{album['id']}:{track['id']}"
                    tracks[key] = {**track, 'album': {**album, **(track.get('album') or {})}}
                await asyncio.to_thread(checkpoint, index + 1)
                if len(tracks) >= 25000:
                    return await asyncio.to_thread(checkpoint, index + 1, bounded=True)
            if limited:
                return await asyncio.to_thread(checkpoint, len(albums), bounded=True)
            return await asyncio.to_thread(self.write, 'discography', artist_id,
                dict(albums=albums, tracks=list(tracks.values())))

    async def detail(self, client, identifier, budget=None):
        entry = await asyncio.to_thread(self.read, 'track', identifier)
        if self.fresh(entry):
            return entry['data']
        if budget is not None:
            budget.take()
        result = await client.get_track(identifier)
        if str(result.get('id')) != str(identifier):
            raise ValueError('Catalogue recording mismatch')
        await asyncio.to_thread(self.remember, 'track', result, detail=True)
        return result
