"""Personal library membership; never changes shared cache, identity or audio."""
import json
import os

from fastapi import HTTPException
from app.api.routes.sync_files import _paths
from app.core.aura_id_codec import get_track_id_aliases, get_streaming_track_id_aliases
from app.services.storage_safety import STORAGE_LOCK, stage_json


def personal_metadata(owner, identifier):
    for alias in get_streaming_track_id_aliases(identifier):
        audio, path = _paths(owner, alias)
        if path.is_file() and not path.is_symlink() and not path.is_junction():
            data = json.loads(path.read_text(encoding='utf-8'))
            if data.get('track_id') == alias:
                return audio, path, data
    return None


def library_visible(owner, identifier):
    found = personal_metadata(owner, identifier)
    return not found or found[2].get('library_visible', True) is not False


def promote(owner, identifier):
    with STORAGE_LOCK:
        found = personal_metadata(owner, identifier)
        if not found or found[0].is_symlink() or not found[0].is_file() or found[0].stat().st_size == 0:
            raise HTTPException(409, 'Ce titre est temporairement indisponible.')
        _, path, data = found
        if data.get('library_added_explicitly') is not True or data.get('library_visible') is False:
            data.update(library_visible=True, library_added_explicitly=True)
            os.replace(stage_json(path, data), path)
            from app.services.personal_audio_catalogue import notify_personal
            notify_personal(path.parent.parent,owner,data['track_id'])
        return data


def migrate_visibility(data, downloads, save):
    """One conservative conversion of copies proposed by the old weekly worker."""
    if data.get('visibility_version') == 1:
        return
    owner = data['owner']
    candidates = set(data.get('seen', [])) | {t['id'] for t in data.get('tracks', [])}
    found = {tid: personal_metadata(owner, tid) for tid in candidates}
    found = {tid: value for tid, value in found.items() if value is not None}
    if found:
        def rows(table, columns, key, value):
            result, offset = [], 0
            while True:
                batch = downloads.supabase.table(table).select(columns).eq(key, value).range(offset, offset+999).execute().data
                if not isinstance(batch, list): raise ValueError('Unconfirmed library inventory')
                result.extend(batch)
                if len(batch)<1000:return result
                offset += 1000
                if offset>=50000:raise ValueError('Library inventory exceeds conversion budget')
        protected = {r['track_id'] for r in rows('likes', 'track_id', 'user_id', owner)}
        for playlist in rows('playlists', 'id', 'user_id', owner):
            protected.update(r['track_id'] for r in rows('playlist_items', 'track_id', 'playlist_id', playlist['id']))
        protected = {alias for tid in protected for alias in get_track_id_aliases(tid)}
        with STORAGE_LOCK:
            for tid in found:
                current = personal_metadata(owner, tid)
                if not current:continue
                _, path, metadata = current
                manual = metadata.get('artists_origin') == 'manual' or metadata.get('artist_correction') or any(
                    'manual' in sources for sources in (metadata.get('metadata_provenance') or {}).values())
                if (tid in protected or manual or metadata.get('library_added_explicitly') is True
                        or metadata.get('cache_origin') != 'native_v1'):
                    continue
                if metadata.get('library_visible') is not False:
                    metadata['library_visible'] = False
                    os.replace(stage_json(path, metadata), path)
    data['visibility_version'] = 1
    save(data)
