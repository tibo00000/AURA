"""Opt-in public metadata smoke check. No account, audio or acquisition is used."""
import argparse
import asyncio
import json
from pathlib import Path

from app.providers.deezer.client import DeezerClient
from app.services.catalogue_cache import CatalogueCache, RequestBudget
from app.services.production_credits import ProductionCredits


async def verify(directory):
    cache = CatalogueCache(directory)
    client = DeezerClient('https://api.deezer.com', catalogue_cache=cache)
    releases = await client.catalogue_page('/artist/27/albums', index=0, limit=2)
    tracks = await cache.pages(client, '/album/302127/tracks', RequestBudget(2))
    full = await cache.detail(client, '67238732')
    assert len(tracks) == 14 and str(full['id']) == '67238732'
    stored = cache.read('track', '67238732')['data']
    assert stored['isrc'] and len(stored['contributors']) >= 2
    assert 'track_token' not in stored and 'preview' not in stored
    credits = await ProductionCredits(cache).enrich(full['isrc'], RequestBudget(3))
    print(json.dumps(dict(metadata_only=True, artist_releases=releases.get('total'),
        album_tracks=len(tracks), persisted_contributors=len(stored['contributors']),
        complementary_credits=len(credits), isrc=stored['isrc']), ensure_ascii=False))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--allow-public-catalogue', action='store_true', required=True)
    parser.add_argument('--cache-dir', type=Path, required=True)
    args = parser.parse_args()
    asyncio.run(verify(args.cache_dir))
