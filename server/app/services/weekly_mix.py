"""Private durable weekly discovery; audio uses the existing download lifecycle."""
from app.services.catalogue_metadata import project_isrc, target_isrc
from app.domain.isrc import normalize_isrc
from app.domain.musical_identity import MusicalPresenceIndex, MusicalComparison

import asyncio
from datetime import datetime, timedelta, timezone
import hashlib
import json
import logging
import re
import stat
import unicodedata
from zoneinfo import ZoneInfo

from app.api.routes.sync_files import _base_dir, _list_playable_sync_files, _paths
from app.core.aura_id_codec import build_aura_id, get_track_id_aliases, get_streaming_track_id_aliases
from app.schemas.artist_credits import deezer_artist_credits
from app.services.download_lifecycle import blocking
from app.services.storage_safety import STORAGE_LOCK, stage_json
from app.services.discovery_library import library_visible, promote, migrate_visibility, personal_metadata

log = logging.getLogger(__name__)


def week_key(now=None):
    local = now or datetime.now(ZoneInfo('Europe/Paris'))
    # Monday morning leaves time for Friday's catalogue/source availability.
    local -= timedelta(hours=6)
    return (local.date() - timedelta(days=local.weekday())).isoformat()


def validity_end(week):
    start = datetime.fromisoformat(week).replace(tzinfo=ZoneInfo('Europe/Paris'), hour=6)
    return (start + timedelta(days=7)).isoformat()


def label(value):
    value = unicodedata.normalize('NFKC', str(value or '')).casefold()
    return ' '.join(value.split())


def title_key(value):
    # Conservative novelty filter, never a recording/artist identity mapping.
    value = re.sub(r'\([^)]*\)|\[[^]]*\]', '', label(value))
    return re.split(r'\s+(?:feat\.?|ft\.?)\s+', value)[0].strip()


def _exclude_music(index, code, key):
    relation = index.relation(code, key)
    if relation == MusicalComparison.APPROXIMATE:
        index.fence_approximate(code, key)
    return relation.matches


def trace(data, phase, title, items=()):
    procedure = data.setdefault('procedure', {'events': []})
    events = procedure['events']
    if len(events) < 160:
        # Explicit projection: no provider auth, audio URLs, jobs or source hints.
        events.append(dict(phase=str(phase)[:40], title=str(title)[:250], items=[
            {key: str(item[key])[:250] for key in ('id', 'title', 'artist', 'reason') if item.get(key) is not None}
            for item in list(items)[:250]]))


def procedure_view(data):
    if not data:
        return dict(available=False, week='', status='uninitialized', events=[], selected=[])
    return dict(available=any(e.get('phase') == 'profile' for e in data.get('procedure', {}).get('events', [])), week=data['week'], status=data['status'],
        events=data.get('procedure', {}).get('events', []),
        selected=[dict(id=t['id'], title=t.get('title'), artist=t.get('artist_name'),
            available=bool(t.get('available'))) for t in data.get('tracks', [])])


class WeeklyMix:
    directory_name = '_weekly_mixes'

    def __init__(self, downloads):
        self.downloads = downloads
        self.locks = {}
        self.stopping = asyncio.Event()

    def path(self, owner):
        root = _base_dir() / self.directory_name
        if root.is_symlink() or root.is_junction():
            raise ValueError('Unsafe mix directory')
        root.mkdir(parents=True, exist_ok=True, mode=0o700)
        return root / (hashlib.sha256(owner.encode()).hexdigest() + '.json')

    def read(self, owner):
        path = self.path(owner)
        if path.is_symlink():
            raise ValueError('Unsafe mix state')
        data = json.loads(path.read_text(encoding='utf-8')) if path.exists() else None
        if data and data.get('owner') != owner:
            raise ValueError('Mix owner mismatch')
        return data

    def save(self, data):
        import os
        with STORAGE_LOCK:
            path = self.path(data['owner'])
            staged = stage_json(path, data)
            os.replace(staged, path)

    async def register(self, owner, profile, force=False):
        lock = self.locks.setdefault(owner, asyncio.Lock())
        if lock.locked():
            existing = await blocking(self.read, owner)
            if existing and existing['status'] in ('pending', 'preparing'):
                return await self.public(existing)
        async with lock:
            data = await blocking(self.read, owner)
            existed = data is not None
            if data is None:
                data = dict(owner=owner, seen=[], profile=profile, week='', status='pending', tracks=[], attempts=0)
            data['next_profile'] = profile
            if force and existed and data['status'] in ('pending', 'preparing') and data['week'] == week_key():
                await blocking(self.save, data)
                return await self.public(data)
            if force or data['week'] != week_key():
                if force and datetime.now().timestamp() - data.get('requested_at', 0) < 60:
                    from fastapi import HTTPException
                    raise HTTPException(429, 'Renouvellement déjà demandé récemment.')
                data.update(week=week_key(), status='pending', tracks=[], candidates=[], attempts=0,
                            requested_at=datetime.now().timestamp(), message=None, profile=profile, next_attempt_at=0,
                            admission=None)
                data.pop('procedure', None)
            await blocking(self.save, data)
            return await self.public(data)

    async def public(self, data):
        tracks = data.get('tracks', [])
        current_week = data['week'] == week_key()
        # Flags persisted during acquisition are not proof that the files still
        # exist. One bounded disk pass also makes the progress count truthful.
        available = await blocking(lambda: {
            t['id'] for t in tracks if self.playable(data['owner'], t['id'])
        }) if current_week else set()
        ready = data['status'] == 'ready' and len(tracks) == 30 and len({t['id'] for t in tracks}) == 30
        ready = ready and current_week and len(available) == 30
        exposed = [project_isrc({key: t.get(key) for key in ('id','title','artist_name','album_title','duration_ms','cover_uri','isrc')})
                   for t in tracks] if ready else []
        for track in exposed:
            track['library_visible'] = await blocking(library_visible, data['owner'], track['id'])
            track['feedback'] = data.get('feedback', {}).get(track['id'], {}).get('value', 0)
        status = 'ready' if ready else ('pending' if not current_week else
            ('incomplete' if data['status'] == 'ready' else data['status']))
        generation = hashlib.sha256(json.dumps([data['week'], data.get('requested_at', 0)], separators=(',', ':')).encode()).hexdigest()
        return dict(status=status, ready_count=len(available), total=30,
                    week=data['week'], message=data.get('message'), tracks=exposed,
                    generation_id=generation, verified_at=datetime.now(timezone.utc).isoformat(),
                    valid_until=validity_end(data['week']) if data['week'] else None)

    async def add_to_library(self, owner, identifier):
        from fastapi import HTTPException
        async with self.locks.setdefault(owner, asyncio.Lock()):
            data = await blocking(self.read, owner)
            proposed = set((data or {}).get('seen', [])) | {t['id'] for t in (data or {}).get('tracks', [])}
            if identifier not in proposed:
                raise HTTPException(404, 'Titre absent de tes découvertes.')
            return await blocking(promote, owner, identifier)

    async def feedback(self, owner, identifier, value=None):
        from fastapi import HTTPException
        async with self.locks.setdefault(owner, asyncio.Lock()):
            data = await blocking(self.read, owner)
            proposed = set((data or {}).get('seen', [])) | {t['id'] for t in (data or {}).get('tracks', [])}
            if identifier not in proposed:
                if value is None: return dict(eligible=False, value=0)
                raise HTTPException(404, 'Titre absent de tes découvertes.')
            votes = data.setdefault('feedback', {})
            if value is not None:
                # The personal target can have been corrected since mix selection.
                # Never recover a frozen unknown code from the old mix or its audio source.
                metadata = await blocking(personal_metadata, owner, identifier)
                code = target_isrc(metadata[2]) if metadata else None
                if value == 1:
                    await blocking(promote, owner, identifier)
                if value == 0: votes.pop(identifier, None)
                else: votes[identifier] = dict(value=value, isrc=normalize_isrc(code),
                    **self.feedback_metadata(data, identifier, metadata))
                await blocking(self.save, data)
            return dict(eligible=True, value=votes.get(identifier, {}).get('value', 0))

    def feedback_metadata(self, data, identifier, metadata):
        return {}

    async def detailed_candidate(self, candidate):
        return await self.downloads.deezer_client.get_track(candidate['deezer_id'])

    def next_candidate(self, data):
        return data['candidates'].pop(0)

    def recover_selection(self, data):
        return False

    def needs_candidates(self, data):
        return data['status'] == 'pending'

    def attempt_limit(self, data):
        return 45

    def selection_exhausted(self, data):
        return not data['candidates'] or data['attempts'] >= 45

    def accept_candidate(self, data, candidate, full):
        return True

    def candidate_metadata(self, candidate, full):
        return {}

    def on_ready(self, data):
        pass

    @staticmethod
    def playable(owner, identifier):
        # A global cache hit alone is streamable, but absent from /me/sync/files.
        # Require the personal audio + metadata pair so Android can reconcile it.
        for alias in get_streaming_track_id_aliases(identifier):
            audio, metadata = _paths(owner, alias)
            try:
                info, meta_info = audio.lstat(), metadata.lstat()
                if stat.S_ISREG(info.st_mode) and info.st_size > 0 and stat.S_ISREG(meta_info.st_mode):
                    if json.loads(metadata.read_text(encoding='utf-8')).get('track_id') == alias:
                        return True
            except (FileNotFoundError, json.JSONDecodeError):
                continue
        return False

    def exclusions(self, data):
        owner = data['owner']
        ids = set(data['profile']['known_ids'])
        titles = MusicalPresenceIndex()
        for title in data['profile']['known_titles']:
            titles.add(None, title_key(title))
        for track in data['profile'].get('known_tracks', []):
            ids.add(track['id'])
            titles.add(track.get('isrc'), title_key(track.get('title')))
        for identifier, vote in data.get('feedback', {}).items():
            if vote.get('value') == -1:
                ids.add(identifier)
                titles.add(vote.get('isrc'), None)
        current = {t['id'] for t in data.get('tracks', [])}
        if data.get('admission'):
            current.add(data['admission']['id'])
        for item in _list_playable_sync_files(owner):
            if item['track_id'] in current or item.get('library_visible') is False:
                continue
            ids.add(item['track_id'])
            titles.add(target_isrc(item), title_key(item.get('title')))
        for table in ('likes',):
            offset = 0
            while True:
                rows = self.downloads.supabase.table(table).select('track_id').eq('user_id', owner).range(offset, offset+999).execute().data
                if not isinstance(rows, list):
                    raise ValueError('Unconfirmed user inventory')
                ids.update(row['track_id'] for row in rows)
                if len(rows) < 1000:
                    break
                offset += 1000
                if offset >= 50000:
                    raise ValueError('User inventory exceeds mix budget')
        return {alias for tid in ids for alias in get_track_id_aliases(tid)}, titles

    async def catalogue(self, path):
        client = self.downloads.deezer_client
        import httpx
        async with httpx.AsyncClient(follow_redirects=False) as http:
            response = await http.get(client.base_url + path, timeout=15)
        return client._handle_response(response)

    async def candidates(self, data, excluded, titles):
        data['procedure'] = {'events': []}
        artist_names = {str(s['deezer_id']): s['name'] for s in data['profile']['artists'] if s.get('deezer_id')}
        trace(data, 'profile', 'Artistes proposés par le profil AURA',
            [dict(id=s.get('deezer_id'), title=s['name']) for s in data['profile']['artists'][:20]])
        artists = []
        for seed in data['profile']['artists'][:20]:
            if seed.get('deezer_id'):
                if seed['deezer_id'] not in artists:
                    artists.append(seed['deezer_id'])
                if len(artists) == 5:
                    break
                continue
            found = await self.downloads.deezer_client.search(seed['name'], resource_type='artist', limit=5)
            artist_names.update({str(a['id']): a.get('name') or str(a['id']) for a in found.get('data', [])[:5]})
            trace(data, 'artist_search', 'Recherche artiste : '+seed['name'],
                [dict(id=a.get('id'), title=a.get('name')) for a in found.get('data', [])[:5]])
            exact = {str(a['id']) for a in found.get('data', []) if label(a.get('name')) == label(seed['name'])}
            if len(exact) == 1:
                identifier = next(iter(exact))
                if identifier not in artists:
                    artists.append(identifier)
            if len(artists) == 5:
                break
        artists = list(dict.fromkeys(artists))
        trace(data, 'seeds', 'Graines Deezer retenues', [dict(id=a, title=artist_names.get(a, a)) for a in artists])
        if not artists:
            raise ValueError('Aucune graine artiste fiable dans le profil.')
        radios = []
        for artist in artists:
            related = await self.catalogue(f'/artist/{artist}/related?limit=3')
            artist_names.update({str(a['id']): a.get('name') or str(a['id']) for a in related.get('data', [])[:3]})
            trace(data, 'related', 'Artistes similaires à '+artist_names.get(artist, artist),
                [dict(id=a.get('id'), title=a.get('name')) for a in related.get('data', [])[:3]])
            neighbors = [artist] + [str(a['id']) for a in related.get('data', [])[:3]]
            for neighbor in neighbors:
                result = await self.catalogue(f'/artist/{neighbor}/radio?limit=10')
                trace(data, 'radio', 'Radio artiste '+artist_names.get(neighbor, neighbor),
                    [dict(id=t.get('id'), title=t.get('title'), artist=(t.get('artist') or {}).get('name'))
                     for t in (result.get('data') or [])[:10]])
                radios.append(result.get('data') or [])
                await asyncio.sleep(.35)
        result, seen, per_artist, decisions = [], set(), {}, []
        for position in range(10):
            for radio in radios:
                if position >= len(radio):
                    continue
                track = radio[position]
                identifier = build_aura_id('track', 'deezer', str(track['id']))
                artist = str((track.get('artist') or {}).get('id'))
                decision = dict(id=identifier, title=track.get('title'), artist=(track.get('artist') or {}).get('name'))
                decisions.append(decision)
                if identifier in excluded or identifier in seen:
                    decision['reason'] = 'Déjà connu ou doublon de radio'
                    continue
                key = title_key(track.get('title'))
                # Radio summaries can omit ISRC. Defer this case to the existing
                # detail lookup rather than rejecting a different version by title.
                defer_identity = normalize_isrc(track.get('isrc')) is None and bool(titles.codes_by_key.get(key))
                if not defer_identity and _exclude_music(titles, track.get('isrc'), key):
                    decision['reason'] = 'Enregistrement déjà connu'
                    continue
                if per_artist.get(artist, 0) >= 3:
                    decision['reason'] = 'Limite de trois titres par artiste'
                    continue
                decision['reason'] = 'Présélectionné ; contrôle détaillé ensuite'
                seen.add(identifier)
                per_artist[artist] = per_artist.get(artist, 0)+1
                result.append(dict(id=identifier, deezer_id=str(track['id'])))
        # A previous proposal is a soft preference, never a permanent exclusion.
        previously_proposed = set(data.get('seen', []))
        result.sort(key=lambda t: t['id'] in previously_proposed)
        shortlisted = {candidate['id'] for candidate in result[:75]}
        for item in decisions:
            if item.get('reason', '').startswith('Présélectionné') and item['id'] not in shortlisted:
                item['reason'] = 'Budget de 75 candidats atteint'
        trace(data, 'preselection', 'Décisions de présélection des radios', decisions)
        return result[:75]

    async def step(self, owner):
        async with self.locks.setdefault(owner, asyncio.Lock()):
            data = await blocking(self.read, owner)
            if not data:
                return
            await blocking(migrate_visibility, data, self.downloads, self.save)
            if data['week'] != week_key():
                data.update(week=week_key(), status='pending', tracks=[], candidates=[], attempts=0,
                            requested_at=datetime.now().timestamp(), message=None, next_attempt_at=0, admission=None,
                            profile=data.get('next_profile', data['profile']))
                data.pop('procedure', None)
            if data['status'] == 'ready':
                if (await self.public(data))['status'] != 'ready':
                    data.update(status='failed', message='Certains titres ne sont plus disponibles. Renouvelle le mix.')
                    await blocking(self.save, data)
                return
            if self.recover_selection(data):
                await blocking(self.save, data)
            if data['status'] == 'failed' or data.get('next_attempt_at', 0) > datetime.now().timestamp():
                return
            try:
                excluded, titles = await blocking(self.exclusions, data)
                if self.needs_candidates(data):
                    data['candidates'] = await self.candidates(data, excluded, titles)
                    data['status'] = 'preparing'
                    await blocking(self.save, data)
                kept = []
                selected = MusicalPresenceIndex()
                for track in data['tracks']:
                    if (track['id'] in excluded or _exclude_music(titles, track.get('isrc'), title_key(track.get('title')))
                            or _exclude_music(selected, track.get('isrc'), title_key(track.get('title')))):
                        continue
                    track['available'] = await blocking(self.playable, owner, track['id'])
                    if not track['available']:
                        if not track.get('job_id'):
                            continue
                        from app.services.exceptions import NotFound
                        try:
                            job = await blocking(self.downloads.get_job, owner, track['job_id'])
                        except NotFound:
                            continue
                        if job.status in ('queued','running'):
                            track['source_hint'] = {**track['source_hint'], '_discovery_only': True}
                            await self.downloads.resume_background_job(owner, job.id, track['source_hint'])
                        elif job.status in ('failed','cancelled','requires_resolution','superseded','succeeded'):
                            continue
                    kept.append(track)
                    selected.add(track.get('isrc'), title_key(track.get('title')))
                data['tracks'] = kept
                pending = sum(not t.get('available') for t in kept)
                if data.get('admission'):
                    await self.finish_admission(data)
                    kept = data['tracks']
                    pending = sum(not t.get('available') for t in kept)
                    selected.add(kept[-1].get('isrc'), title_key(kept[-1].get('title')))
                limit = self.attempt_limit(data)
                while len(kept) < 30 and pending < 2 and data['candidates'] and data['attempts'] < limit:
                    candidate = self.next_candidate(data)
                    if candidate is None:
                        break
                    data['attempts'] += 1
                    full = await self.detailed_candidate(candidate)
                    if str(full.get('id')) != candidate['deezer_id']:
                        raise ValueError('Catalogue recording mismatch')
                    code = normalize_isrc(full.get('isrc'))
                    key = title_key(full.get('title'))
                    if candidate['id'] in excluded or _exclude_music(titles, code, key):
                        trace(data, 'admission', 'Titre écarté après détail Deezer', [dict(id=candidate['id'], title=full.get('title'), reason='Déjà connu ou refusé')])
                        continue
                    if _exclude_music(selected, code, key):
                        trace(data, 'admission', 'Titre écarté après détail Deezer', [dict(id=candidate['id'], title=full.get('title'), reason='Doublon musical du mix')])
                        continue
                    if not self.accept_candidate(data, candidate, full):
                        trace(data, 'admission', 'Titre non retenu', [dict(id=candidate['id'], title=full.get('title'), reason='Plafond ou couche non confirmé')])
                        continue
                    from app.services.playlist_acquisition import PlaylistAcquisitionWorker
                    hint = dict(title=full.get('title'), isrc=code, artist=(full.get('artist') or {}).get('name'),
                                album=(full.get('album') or {}).get('title'), artists=deezer_artist_credits(full))
                    authorizer = PlaylistAcquisitionWorker(self.downloads,
                        self.downloads.settings.playlist_authorized_audio_manifest,
                        automatic_sources=self.downloads.settings.playlist_audio_source_mode=='automatic')
                    from app.services.recording_candidates import ExistingCopyNeedsConfirmation
                    from app.services.exceptions import RequiresResolutionException
                    try:
                        if await blocking(self.playable, owner, candidate['id']):
                            source = {'_discovery_only': True}  # Reuse an existing personal cache pair, no new audio resolution.
                        else:
                            source = await blocking(authorizer.authorize, dict(user_id=owner, track_id=candidate['id'], metadata=hint))
                    except (ExistingCopyNeedsConfirmation, RequiresResolutionException):
                        trace(data, 'admission', 'Titre non retenu', [dict(id=candidate['id'], title=full.get('title'), reason='Choix de version nécessaire')])
                        continue
                    if not source:
                        trace(data, 'admission', 'Titre non retenu', [dict(id=candidate['id'], title=full.get('title'), reason='Aucune source autorisée disponible')])
                        continue
                    trace(data, 'admission', 'Titre retenu', [dict(id=candidate['id'], title=full.get('title'), artist=hint['artist'], reason='Métadonnées vérifiées et source disponible')])
                    data['admission'] = dict(id=candidate['id'], title=hint['title'], artist_name=hint['artist'],
                        album_title=hint['album'], duration_ms=(full.get('duration') or 0)*1000,
                        cover_uri=(full.get('album') or {}).get('cover_big'), isrc=code,
                        source_hint=source, available=False, **self.candidate_metadata(candidate, full))
                    await blocking(self.save, data)  # Durable before SQL admission; safe after uncertain response.
                    await self.finish_admission(data)
                    selected.add(code, key)
                    pending += int(not kept[-1].get('available'))
                    await blocking(self.save, data)
                if len(kept)==30 and all(t.get('available') for t in kept):
                    self.on_ready(data)
                    data['status']='ready'
                    data['seen'] = list(dict.fromkeys(data['seen'] + [t['id'] for t in kept]))
                    data['seen_isrc'] = sorted({normalize_isrc(c) for c in data.get('seen_isrc', []) + [t.get('isrc') for t in kept]} - {None})
                elif not pending and self.selection_exhausted(data):
                    data.update(status='failed', message='Pas assez de nouveaux titres disponibles. Réessaie plus tard.')
                await blocking(self.save, data)
            except asyncio.CancelledError:
                raise
            except ValueError as exc:
                data.update(status='failed', message='Pas assez de références fiables pour préparer ce mix.')
                await blocking(self.save, data)
            except Exception:
                data.update(next_attempt_at=datetime.now().timestamp()+900,
                            message='Préparation suspendue temporairement. Reprise automatique prévue.')
                await blocking(self.save, data)
                log.warning('Weekly mix preparation deferred for account hash %s', hashlib.sha256(owner.encode()).hexdigest()[:8])

    async def finish_admission(self, data):
        track = data['admission']
        if await blocking(self.playable, data['owner'], track['id']):
            track['available'] = True
            track['job_id'] = None
        else:
            track['source_hint'] = {**track['source_hint'], '_discovery_only': True}
            job = await self.downloads.create_job(data['owner'], track['id'], source_hint=track['source_hint'])
            track['job_id'] = job.id
        data['tracks'].append(track)
        data['admission'] = None
        await blocking(self.save, data)

    async def run(self):
        while not self.stopping.is_set():
            root = _base_dir() / self.directory_name
            if root.is_dir() and not root.is_symlink():
                for file in root.glob('*.json'):
                    try:
                        data = await blocking(lambda: json.loads(file.read_text(encoding='utf-8')))
                        owner = data['owner']
                        if file.stem == hashlib.sha256(owner.encode()).hexdigest():
                            await self.step(owner)
                    except asyncio.CancelledError:
                        raise
                    except Exception:
                        log.warning('Weekly mix state unavailable')
            try:
                await asyncio.wait_for(self.stopping.wait(), timeout=20)
            except TimeoutError:
                pass
