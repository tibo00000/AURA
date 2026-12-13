"""Conservative metadata enrichment for an already selected recording.

No name matching, recording linkage, media access or provider I/O here.
"""
from copy import deepcopy
from datetime import date
import logging

from app.core.aura_id_codec import parse_aura_id
from app.schemas.artist_credits import ArtistCredit, deezer_artist_credits
from app.domain.isrc import normalize_isrc, merge_isrc

logger = logging.getLogger(__name__)


def target_isrc(metadata):
    """The nested stored value is canonical; root is an additive/legacy projection."""
    if not isinstance(metadata, dict):
        return None
    recording = metadata.get('recording_metadata')
    stored = normalize_isrc(recording.get('isrc')) if isinstance(recording, dict) else None
    return stored or normalize_isrc(metadata.get('isrc'))


def project_isrc(metadata):
    """Read-only API projection, never a sidecar rewrite or provider lookup."""
    result = dict(metadata)
    result['isrc'] = target_isrc(metadata)
    stored = metadata.get('recording_metadata')
    if isinstance(stored, dict) and merge_isrc(stored.get('isrc'), metadata.get('isrc')).conflict:
        result['isrc_conflict'] = True
    return result

SCALARS = ('title', 'artist_name', 'album_title', 'duration_ms', 'cover_uri', 'artist_id', 'album_id')
RECORDING_FIELDS = ('isrc', 'release_date', 'disk_number', 'track_position', 'is_explicit')


def missing(value):
    return value is None or value == ''


def mark_source(metadata, field, source):
    provenance = metadata.setdefault('metadata_provenance', {})
    if not isinstance(provenance, dict):
        return
    known = provenance.setdefault(field, [])
    if isinstance(known, list) and source not in known:
        if len(known) < 8:
            known.append(source)
        elif source == 'manual':
            known[-1] = source  # An explicit clear remains protected at the bound.


def merge_metadata(existing, incoming, *, source, preserve_isrc=False):
    """Fill absent fields, union anchored credits, preserve explicit user edits."""
    result = deepcopy(existing)
    provenance = result.get('metadata_provenance') or {}
    manual_artists = result.get('artists_origin') == 'manual' or bool(result.get('artist_correction'))
    old = result.get('artists') or []
    for key in SCALARS:
        if (manual_artists and key in ('artist_id', 'artist_name')) or 'manual' in provenance.get(key, []):
            continue
        if old and key in ('artist_id', 'artist_name'):
            continue  # Derive missing scalar artist fields from retained credits below.
        absent = missing(result.get(key)) or (key == 'duration_ms' and result.get(key) == 0)
        if absent and not missing(incoming.get(key)):
            result[key] = deepcopy(incoming[key])
            mark_source(result, key, source)
        elif not missing(result.get(key)) and key not in provenance:
            mark_source(result, key, 'legacy_unknown')

    fresh = []
    for value in (incoming.get('artists') or [])[:32]:
        try:
            credit = ArtistCredit.model_validate(value).model_dump(exclude_none=True)
        except (ValueError, TypeError):
            continue
        if not any(row['id'] == credit['id'] for row in fresh):
            fresh.append(credit)
    old_ids = {row.get('id') for row in old if isinstance(row, dict)}
    for identifier in old_ids:
        if f'artists:{identifier}' not in provenance:
            mark_source(result, f'artists:{identifier}', 'manual' if manual_artists else 'legacy_unknown')
    if not manual_artists and (not old or any(row['id'] in old_ids for row in fresh)):
        merged = deepcopy(old)
        for credit in fresh:
            known = next((row for row in merged if isinstance(row, dict) and row.get('id') == credit['id']), None)
            if known is None:
                if len(merged) >= 32:
                    continue
                new = dict(credit)
                if merged and new['role'] == 'primary':
                    new['role'] = 'performer'
                merged.append(new)
            else:
                # Partial lists cannot demote a known principal or guest role.
                if known.get('role', 'performer') == 'performer' and credit['role'] == 'featured':
                    known['role'] = 'featured'
                for key in ('provider', 'provider_id', 'picture_uri'):
                    if missing(known.get(key)) and not missing(credit.get(key)):
                        known[key] = credit[key]
            mark_source(result, f"artists:{credit['id']}", source)
        if merged:
            result['artists'] = merged
            if not result.get('artist_id') and 'manual' not in provenance.get('artist_id', []):
                result['artist_id'] = merged[0]['id']
                mark_source(result, 'artist_id', source)

    retained = result.get('artists') or []
    if retained and not manual_artists:
        if not result.get('artist_id') and 'manual' not in provenance.get('artist_id', []):
            result['artist_id'] = retained[0]['id']
            mark_source(result, 'artist_id', 'legacy_unknown')
        if not result.get('artist_name') and 'manual' not in provenance.get('artist_name', []):
            result['artist_name'] = ', '.join(row['name'] for row in retained)
            mark_source(result, 'artist_name', 'legacy_unknown' if old else source)

    recording = result.get('recording_metadata') or {}
    if not isinstance(recording, dict):
        recording = {}
    for key in RECORDING_FIELDS:
        if key == 'isrc':
            continue
        field = 'recording_metadata.' + key
        value = (incoming.get('recording_metadata') or {}).get(key)
        if 'manual' in provenance.get(field, []):
            continue
        if missing(recording.get(key)) and not missing(value):
            recording[key] = value
            mark_source(result, field, source)
        elif not missing(recording.get(key)) and field not in provenance:
            mark_source(result, field, 'legacy_unknown')
    current, fresh_isrc = target_isrc(existing), target_isrc(incoming)
    decision = merge_isrc(current, None if preserve_isrc else fresh_isrc)
    if decision.conflict:
        logger.warning('ISRC conflict: kept existing target (%s)', source)
    if 'manual' in provenance.get('recording_metadata.isrc', []):
        code = current
    else:
        code = decision.value
        if code and not current:
            mark_source(result, 'recording_metadata.isrc', source)
        elif code and 'recording_metadata.isrc' not in provenance:
            mark_source(result, 'recording_metadata.isrc', 'legacy_unknown')
        elif code == fresh_isrc and code and not preserve_isrc:
            mark_source(result, 'recording_metadata.isrc', source)
    # Never persist an independently writable duplicate at root level.
    result.pop('isrc', None)
    recording.pop('isrc', None)
    if code:
        recording['isrc'] = code
    if recording:
        result['recording_metadata'] = recording
    else:
        result.pop('recording_metadata', None)
    return result


def deezer_recording_fields(data):
    result = {}
    isrc = normalize_isrc(data.get('isrc'))
    if isrc:
        result['isrc'] = isrc
    try:
        result['release_date'] = date.fromisoformat(data.get('release_date')).isoformat()
    except (TypeError, ValueError):
        pass
    for key in ('disk_number', 'track_position'):
        value = data.get(key)
        if type(value) is int and value > 0:
            result[key] = value
    if type(data.get('explicit_lyrics')) is bool:
        result['is_explicit'] = data['explicit_lyrics']
    return result


def download_metadata(track_id, track_data, source_hint, *, playlist=False):
    """Normalize actual acquisition inputs, retaining their distinct provenance."""
    metadata = {}
    if track_data is not None:
        ref = parse_aura_id(track_id, expected_kind='track')
        if ref.provider_name != 'deezer' or str(track_data.get('id')) != ref.provider_id:
            raise ValueError('Catalogue recording identity mismatch')
        artist, album = track_data.get('artist') or {}, track_data.get('album') or {}
        name, title = artist.get('name'), album.get('title')
        credits = deezer_artist_credits(track_data)
        metadata = merge_metadata({}, dict(
            title=track_data.get('title'), artist_name=name, album_title=title,
            duration_ms=track_data['duration'] * 1000 if type(track_data.get('duration')) is int else None,
            cover_uri=album.get('cover_xl') or album.get('cover_big') or album.get('cover_medium') or album.get('cover'),
            artist_id=credits[0]['id'] if credits else None,
            album_id=f'album:{name.lower().strip()}:{title.lower().strip()}' if name and title else None,
            artists=credits, recording_metadata=deezer_recording_fields(track_data)), source=f'deezer:track:{ref.provider_id}')
    metadata = merge_metadata(metadata, source_hint or {},
                              source=('playlist_import:' if playlist else 'download_hint:') + track_id)
    artist, album = metadata.get('artist_name'), metadata.get('album_title')
    # An unstructured display label cannot establish an artist identity.
    # Preserve any explicit ID; otherwise leave it unknown until confirmed.
    if artist and album and not metadata.get('album_id'):
        metadata['album_id'] = f'album:{artist.lower().strip()}:{album.lower().strip()}'
    # Publication also accepts explicit manual audio choices with no catalogue
    # fields. Keep its scalar contract stable while values remain unknown.
    return {**dict.fromkeys(SCALARS), 'artists': [], **metadata}
