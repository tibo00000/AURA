"""Bounded complementary production credits, anchored by ISRC and explicit URLs."""
import asyncio
import re
import time
from urllib.parse import urlsplit

import httpx

from app.domain.isrc import normalize_isrc
from app.services.catalogue_cache import CatalogueBudget

_LOCK = asyncio.Lock()
_LAST_REQUEST = 0.0
_MBID = re.compile(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}')


class ProductionCredits:
    def __init__(self, cache):
        self.cache = cache

    async def get(self, path, budget, inc):
        global _LAST_REQUEST
        budget.take()
        async with _LOCK:
            await asyncio.sleep(max(0, 1.1 - (time.monotonic() - _LAST_REQUEST)))
            _LAST_REQUEST = time.monotonic()
            async with httpx.AsyncClient(follow_redirects=False) as http:
                response = await http.get('https://musicbrainz.org/ws/2/' + path,
                    params={'fmt': 'json', 'inc': inc}, timeout=15,
                    headers={'User-Agent': 'AURA/0.13.0 (https://github.com/tibo00000/AURA)'})
            if response.status_code == 404:
                return {}
            response.raise_for_status()
            data = response.json()
            if not isinstance(data, dict):
                raise ValueError('Invalid MusicBrainz response')
            return data

    async def enrich(self, code, budget):
        code = normalize_isrc(code)
        if not code:
            return []
        entry = await asyncio.to_thread(self.cache.read, 'musicbrainz', code)
        if self.cache.fresh(entry):
            return entry['data']['credits']
        credits = list((entry or {}).get('data', {}).get('credits') or [])
        loaded = bool((entry or {}).get('data', {}).get('recordings_loaded', bool(credits)))
        try:
            if not entry or entry.get('complete') or not loaded:
                response = await self.get('isrc/' + code, budget, 'artist-rels')
                credits = []
                for recording in response.get('recordings', [])[:20]:
                    for relation in recording.get('relations', [])[:100]:
                        artist = relation.get('artist') or {}
                        identifier = artist.get('id', '')
                        role = str(relation.get('type') or '')
                        if role and _MBID.fullmatch(identifier) and artist.get('name'):
                            value = dict(id=identifier, name=artist['name'][:512], role=role[:100], source='musicbrainz',
                                recording_id=recording.get('id'))
                            if value not in credits:
                                credits.append(value)
                loaded = True
            producers = [credit for credit in credits if 'produc' in credit['role'].casefold()]
            for credit in producers:
                if 'deezer_checked' in credit:
                    continue
                response = await self.get('artist/' + credit['id'], budget, 'url-rels')
                refs = set()
                for relation in response.get('relations', [])[:200]:
                    url = urlsplit((relation.get('url') or {}).get('resource', ''))
                    match = re.fullmatch(r'/(?:[a-z]{2}/)?artist/([1-9][0-9]{0,20})/?', url.path)
                    if url.scheme == 'https' and url.hostname in ('deezer.com', 'www.deezer.com') and match:
                        refs.add(match[1])
                if len(refs) == 1:
                    credit['deezer_id'] = next(iter(refs))
                credit['deezer_checked'] = True
            complete = loaded and all('deezer_checked' in credit for credit in producers)
        except (CatalogueBudget, httpx.HTTPError, ValueError, TypeError):
            complete = False
        await asyncio.to_thread(self.cache.write, 'musicbrainz', code,
            dict(credits=credits, recordings_loaded=loaded), complete=complete)
        return credits
