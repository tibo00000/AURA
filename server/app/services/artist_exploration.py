"""A second, artist-depth mix. The historical radio mix keeps its own policy/state."""
import asyncio
from collections import Counter
from datetime import date
import hashlib
import math
import random

from app.core.aura_id_codec import build_aura_id, get_track_id_aliases
from app.domain.isrc import normalize_isrc
from app.domain.musical_identity import MusicalPresenceIndex
from app.services.catalogue_cache import CatalogueCache, CatalogueBudget, RequestBudget
from app.services.production_credits import ProductionCredits
from app.services.weekly_mix import WeeklyMix, week_key, label, title_key, trace, _exclude_music
from app.services.download_lifecycle import blocking


def credit_ids(track):
    entries = [track.get('artist')] + [a for a in track.get('contributors') or []
        if isinstance(a, dict) and str(a.get('role') or 'Main').casefold() in ('main', 'featured', 'primary', 'performer')]
    return {str(a['id']) for a in entries if isinstance(a, dict) and str(a.get('id', '')).isdigit()}


def track_context(track):
    album = track.get('album') or {}
    album_id = str(album.get('id') or '')
    released = track.get('release_date') or album.get('release_date')
    try:
        year = date.fromisoformat(released).year
    except (ValueError, TypeError):
        year = None
    return dict(provider_album_id=album_id if album_id.isdigit() else None,
                period=str(year // 5 * 5) if year else None)


def contextual_weight(context, votes):
    bonus = 0.0
    for vote in votes.values():
        value = vote.get('value', 0)
        if context.get('provider_album_id') and context['provider_album_id'] == vote.get('provider_album_id'):
            bonus += .25 * value
        elif context.get('period') and context['period'] == vote.get('period'):
            bonus += .05 * value
    return min(2.0, max(.25, 1 + bonus))


def quota_targets(week):
    even = (date.fromisoformat(week) - date(2026, 1, 5)).days // 7 % 2 == 0
    return {'A': 18, 'B': 8 if even else 7, 'C': 4 if even else 5}


class ArtistExplorationMix(WeeklyMix):
    directory_name = '_artist_exploration'

    def __init__(self, downloads, cache=None, historical=None):
        super().__init__(downloads)
        self.cache = cache or CatalogueCache()
        self.historical = historical

    def exclusions(self, data):
        ids, titles = super().exclusions(data)
        if self.historical is not None:
            previous = self.historical.read(data['owner']) or {}
            for identifier, vote in previous.get('feedback', {}).items():
                if vote.get('value') == -1:
                    ids.update(get_track_id_aliases(identifier))
                    titles.add(vote.get('isrc'), None)
        return ids, titles

    def feedback_metadata(self, data, identifier, metadata):
        return dict(data.get('contexts', {}).get(identifier) or {})

    async def detailed_candidate(self, candidate):
        return await self.cache.detail(self.downloads.deezer_client, candidate['deezer_id'])

    async def resolved_seeds(self, data, budget):
        result = []
        for index, seed in enumerate(data['profile']['artists'][:20]):
            identifier = seed.get('deezer_id')
            if not identifier:
                budget.take()
                found = await self.downloads.deezer_client.search(seed['name'], resource_type='artist', limit=5)
                exact = {str(a['id']) for a in found.get('data', []) if label(a.get('name')) == label(seed['name'])}
                if len(exact) != 1:
                    continue
                identifier = next(iter(exact))
            if identifier not in {s['id'] for s in result}:
                result.append(dict(id=identifier, name=seed['name'], weight=seed.get('weight') or 20-index))
        return result

    async def coverage(self, seed, excluded, titles):
        snapshot = await blocking(self.cache.read, 'discography', seed['id'])
        if snapshot is None:
            snapshot = await blocking(self.cache.read, 'scan', seed['id'])
        rows = (snapshot or {}).get('data', {}).get('tracks', [])
        known, total, seen = 0, 0, set()
        for track in rows:
            if seed['id'] not in credit_ids(track):
                continue
            code = normalize_isrc(track.get('isrc'))
            key = ('isrc', code) if code else ('deezer', str(track['id']))
            if key in seen:
                continue
            seen.add(key)
            total += 1
            identifier = build_aura_id('track', 'deezer', str(track['id']))
            # Only exact references and strong codes justify a numerical known count.
            if identifier in excluded or code and code in titles.codes:
                known += 1
        return dict(id=build_aura_id('artist', 'deezer', seed['id']), name=seed['name'],
            known=known, total=total, complete=bool(snapshot and snapshot.get('complete')),
            fresh=self.cache.fresh(snapshot), updated_at=(snapshot or {}).get('fetched_at')), rows

    async def candidates(self, data, excluded, titles):
        data['procedure'] = {'events': []}
        budget = RequestBudget(150)
        seeds = await self.resolved_seeds(data, budget)
        if not seeds:
            raise ValueError('Aucune graine artiste fiable')
        trace(data, 'profile', 'Profil du mix Exploration artistes',
            [dict(id=build_aura_id('artist', 'deezer', s['id']), title=s['name'], reason=f"Affinité {s['weight']:g}") for s in seeds])
        previous = data.get('seed_weeks', {})
        maximum = max(s['weight'] for s in seeds)
        coverage = {}
        def rank(seed):
            row = coverage[seed['id']][0]
            fraction = row['known']/row['total'] if row['total'] else .5
            last = previous.get(seed['id'])
            age = min(4, max(0, (date.fromisoformat(data['week'])-date.fromisoformat(last)).days//7)) if last else 4
            return seed['weight']/maximum - .35*fraction + .12*age
        for seed in seeds:
            coverage[seed['id']] = await self.coverage(seed, excluded, titles)
        seeds.sort(key=lambda s: (-rank(s), s['id']))
        selected = seeds[:5]
        # A resumed generation keeps its selected seeds even after cache progress
        # changes coverage. A manual renewal gets a fresh selection.
        if data.get('seed_generation') == data.get('requested_at') and data.get('generation_seeds'):
            selected = data['generation_seeds']
        else:
            data.update(seed_generation=data.get('requested_at'), generation_seeds=selected)
        if data.get('catalogue_week') != data['week']:
            data.update(catalogue_week=data['week'], warming_ids=[s['id'] for s in selected[:3]])
            await blocking(self.save, data)
        for seed in selected:
            if seed['id'] not in data.get('warming_ids', []):
                continue
            try:
                await self.cache.discography(self.downloads.deezer_client, seed['id'], budget)
            except CatalogueBudget:
                trace(data, 'catalogue', 'Collecte du catalogue à poursuivre', [dict(title=seed['name'], reason='Budget de métadonnées atteint')])
                break
            coverage[seed['id']] = await self.coverage(seed, excluded, titles)
        data['coverage'] = [coverage[s['id']][0] for s in selected]
        data['seed_ids'] = [s['id'] for s in selected]
        data['targets'] = quota_targets(data['week'])
        trace(data, 'coverage', 'Couverture du catalogue recensé', [dict(id=r['id'], title=r['name'],
            reason=f"{r['known']} connus sur {r['total']} recensés · " + ('catalogue parcouru' if r['complete'] else 'collecte partielle')) for r in data['coverage']])
        pool, collaborators = {}, {}

        def add(track, layer, anchor, reason):
            identifier = str(track.get('id') or '')
            if not identifier.isdigit():
                return
            aura_id = build_aura_id('track', 'deezer', identifier)
            if aura_id in excluded:
                return
            old = pool.get(identifier)
            if old and old['layer'] <= layer:
                return
            pool[identifier] = dict(id=aura_id, deezer_id=identifier, layer=layer,
                anchor=anchor, reason=reason, summary=track,
                primary_artist_id=str((track.get('artist') or {}).get('id') or ''),
                provider_album_id=str((track.get('album') or {}).get('id') or ''))

        productions = ProductionCredits(self.cache)
        production_budget = RequestBudget(3)
        for seed in selected:
            rows = coverage[seed['id']][1]
            for index, track in enumerate(rows):
                if seed['id'] not in credit_ids(track):
                    continue
                identifier = str(track['id'])
                entry = await blocking(self.cache.read, 'track', identifier)
                full = (entry or {}).get('data') or track
                if index < 6 and not self.cache.fresh(entry):
                    try:
                        full = await self.cache.detail(self.downloads.deezer_client, identifier, budget)
                    except CatalogueBudget:
                        pass
                add(full, 'A', seed['id'], 'Dans la discographie de ' + seed['name'])
                if seed['id'] in credit_ids(full):
                    for artist in full.get('contributors') or []:
                        if str(artist.get('id', '')).isdigit() and str(artist['id']) not in data['seed_ids']:
                            collaborators[str(artist['id'])] = dict(name=artist.get('name') or 'Collaborateur', anchor=seed['id'])
                    if index == 0:
                        for credit in await productions.enrich(full.get('isrc'), production_budget):
                            if credit.get('deezer_id') and credit['deezer_id'] not in data['seed_ids']:
                                collaborators[credit['deezer_id']] = dict(name=credit['name'], anchor=seed['id'])
        # A radio can supply A only through its actual primary artist identity.
        for seed in selected:
            try:
                radio = await self.cache.pages(self.downloads.deezer_client, f"/artist/{seed['id']}/radio", budget)
                related = await self.cache.pages(self.downloads.deezer_client, f"/artist/{seed['id']}/related", budget)
            except CatalogueBudget:
                break
            for track in radio[:30]:
                own = seed['id'] in credit_ids(track)
                add(track, 'A' if own else 'C', seed['id'], ('Dans l’univers de ' if own else 'Radio liée à ') + seed['name'])
            for neighbor in related[:3]:
                try:
                    radio = await self.cache.pages(self.downloads.deezer_client, f"/artist/{neighbor['id']}/radio", budget)
                except CatalogueBudget:
                    break
                for track in radio[:20]:
                    add(track, 'C', str(neighbor['id']), 'Au-delà : similaire à ' + seed['name'])
        for identifier, collaborator in list(collaborators.items())[:10]:
            try:
                radio = await self.cache.pages(self.downloads.deezer_client, f'/artist/{identifier}/radio', budget)
            except CatalogueBudget:
                break
            for track in radio[:30]:
                if identifier in credit_ids(track):
                    add(track, 'B', identifier, 'Collaborateur : ' + collaborator['name'])
        data['collaborator_ids'] = list(collaborators)
        rng = random.Random(hashlib.sha256(f"{data['owner']}:{data['week']}:{data.get('requested_at')}".encode()).digest())
        seen = set(data.get('seen', []))
        seen_codes = set(data.get('seen_isrc', []))
        def priority(candidate):
            track = candidate['summary']
            novelty = .2 if candidate['id'] in seen or normalize_isrc(track.get('isrc')) in seen_codes else 1
            rank_value = max(0, min(1000000, track.get('rank') or 0))
            depth = 1.25 - .5*rank_value/1000000
            album = track.get('album') or {}
            album_bonus = 1.2 if album.get('record_type') == 'album' else 1
            weight = novelty * depth * album_bonus * contextual_weight(track_context(track), data.get('feedback', {}))
            return -math.log(max(rng.random(), 1e-10))/weight
        result = sorted(pool.values(), key=priority)
        # Keep a reserve in every layer rather than cutting all layers together.
        counts = Counter()
        candidates, recording_seen = [], set()
        for candidate in result:
            code = normalize_isrc(candidate['summary'].get('isrc'))
            if code and (code in recording_seen or code in titles.codes):
                continue
            if counts[candidate['layer']] >= 75:
                continue
            if code:
                recording_seen.add(code)
            counts[candidate['layer']] += 1
            candidate.pop('summary')
            candidates.append(candidate)
        trace(data, 'layers', 'Réserves par couche', [dict(title=layer, reason=str(counts[layer])) for layer in 'ABC'])
        return candidates

    def next_candidate(self, data):
        counts = Counter(t.get('layer') for t in data['tracks'])
        targets = data.get('targets') or quota_targets(data['week'])
        artists = Counter(t.get('primary_artist_id') for t in data['tracks'])
        albums = Counter(t.get('provider_album_id') for t in data['tracks'])
        layers = sorted('ABC', key=lambda layer: (counts[layer] >= targets[layer], counts[layer]/targets[layer], layer))
        for layer in layers:
            for index, candidate in enumerate(data['candidates']):
                if (candidate['layer'] == layer and artists[candidate.get('primary_artist_id')] < 4
                        and albums[candidate.get('provider_album_id')] < 2):
                    return data['candidates'].pop(index)
        return super().next_candidate(data)

    def accept_candidate(self, data, candidate, full):
        ids = credit_ids(full)
        if candidate['layer'] == 'A' and not ids.intersection(data.get('seed_ids', [])):
            return False
        if candidate['layer'] == 'B' and candidate['anchor'] not in ids:
            return False
        primary = str((full.get('artist') or {}).get('id') or '')
        if not primary.isdigit():
            return False
        if sum(t.get('primary_artist_id') == primary for t in data['tracks']) >= 4:
            return False
        context = track_context(full)
        album = context['provider_album_id']
        if not album:  # Enforcing an album cap requires a real provider reference.
            return False
        if sum(t.get('provider_album_id') == album for t in data['tracks']) >= 2:
            return False
        if ids.intersection(data.get('seed_ids', [])):
            candidate['layer'] = 'A'
        return True

    def candidate_metadata(self, candidate, full):
        return dict(layer=candidate['layer'], reason=candidate['reason'],
            primary_artist_id=str(full['artist']['id']), **track_context(full))

    def on_ready(self, data):
        tracks = data['tracks']
        remaining, ordered = list(tracks), []
        while remaining:
            counts = Counter(t['primary_artist_id'] for t in remaining)
            eligible = [t for t in remaining if not ordered or t['primary_artist_id'] != ordered[-1]['primary_artist_id']] or remaining
            chosen = max(eligible, key=lambda t: counts[t['primary_artist_id']])
            ordered.append(chosen)
            remaining.remove(chosen)
        tracks[:] = ordered
        data['quotas'] = dict(Counter(t['layer'] for t in tracks))
        data.setdefault('seed_weeks', {}).update({identifier: data['week'] for identifier in data['seed_ids']})
        contexts = data.setdefault('contexts', {})
        for track in tracks:
            contexts[track['id']] = {key: track.get(key) for key in ('provider_album_id', 'period')}
        trace(data, 'selection', 'Répartition du mix Exploration artistes', [dict(title=layer,
            reason=f"{data['quotas'].get(layer, 0)} titres, cible {data['targets'][layer]}") for layer in 'ABC'])

    async def public(self, data):
        result = await super().public(data)
        result.update(kind='artist_exploration', coverage=data.get('coverage', []),
            quotas=data.get('quotas', {}), target_quotas=data.get('targets', {}))
        for output, track in zip(result['tracks'], data.get('tracks', [])):
            output.update(layer=track.get('layer'), reason=track.get('reason'))
        return result
