import asyncio
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
import httpx

from app.providers.deezer.client import DeezerClient
from app.services.catalogue_cache import CatalogueCache, RequestBudget, CatalogueBudget
from app.services.production_credits import ProductionCredits


def test_phase_budgets_leave_reserved_requests_for_other_layers():
    total = RequestBudget(150)
    scans, radio = total.child(75), total.child(10)
    first, second = scans.child(25), scans.child(25)
    for _ in range(25):
        first.take()
    with pytest.raises(CatalogueBudget):
        first.take()
    assert total.remaining == 125
    second.take()
    radio.take()
    assert total.remaining == 123 and radio.remaining == 9


def test_large_discography_resumes_after_restart_without_replaying_completed_albums(tmp_path):
    store = CatalogueCache(tmp_path)
    calls = []
    async def page(path, index, limit):
        calls.append((path, index))
        if path.endswith('/albums'):
            return dict(data=[dict(id=i) for i in range(1,7)],total=6)
        identifier = int(path.split('/')[2])
        return dict(data=[dict(id=100+identifier,artist=dict(id=1))],total=1)
    client = SimpleNamespace(catalogue_page=page)
    with pytest.raises(CatalogueBudget):
        asyncio.run(store.discography(client,'1',RequestBudget(3)))
    assert store.read('scan','1')['data']['next_album'] == 2
    assert len(store.read('scan','1')['data']['tracks']) == 2
    result = asyncio.run(CatalogueCache(tmp_path).discography(client,'1',RequestBudget(4)))
    assert result['complete'] and len(result['data']['tracks']) == 6
    assert len(calls) == 7
    assert len({path for path,index in calls}) == 7


def test_pagination_resume_keeps_partial_explicit_and_never_follows_next_origin(tmp_path):
    store=CatalogueCache(tmp_path)
    calls=[]
    async def page(path, index, limit):
        calls.append((path,index))
        return dict(data=[{'id':index+1,'title':f'Album {index}'}],total=2,
            next='https://untrusted.invalid/private' if index==0 else None)
    client=SimpleNamespace(catalogue_page=page)
    with pytest.raises(CatalogueBudget):
        asyncio.run(store.pages(client,'/artist/1/albums',RequestBudget(1)))
    assert store.read('pages','/artist/1/albums')['complete'] is False
    rows=asyncio.run(CatalogueCache(tmp_path).pages(client,'/artist/1/albums',RequestBudget(1)))
    assert [r['id'] for r in rows]==[1,2]
    assert calls==[('/artist/1/albums',0),('/artist/1/albums',1)]


@pytest.mark.parametrize('result',[dict(data=[{'id':1}],total=2),dict(data=[],next='x'),dict(data=[{'id':1},{'id':1}])])
def test_partial_or_repeated_pages_cannot_become_complete(tmp_path,result):
    store=CatalogueCache(tmp_path)
    with pytest.raises(ValueError):
        asyncio.run(store.pages(SimpleNamespace(catalogue_page=AsyncMock(return_value=result)),
            '/artist/1/albums',RequestBudget(3)))
    assert not store.fresh(store.read('pages','/artist/1/albums'))


def test_received_metadata_and_producer_roles_persist_without_tokens_or_audio_urls(tmp_path):
    store=CatalogueCache(tmp_path)
    client=DeezerClient('https://api.deezer.com',catalogue_cache=store)
    full=dict(id=1,title='Original',isrc='FRABC2600001',rank=123,bpm=90,gain=-4,
        track_token='secret',preview='https://audio.invalid',contributors=[dict(id=2,name='Producer',role='Producer')],
        album=dict(id=3,title='Album',upc='123',record_type='album'))
    asyncio.run(client._remember('/track/1',full))
    asyncio.run(client._remember('/artist/2/radio',dict(data=[dict(id=1,title='Summary')])) )
    entry=CatalogueCache(tmp_path).read('track','1')
    assert entry['complete'] and entry['data']['title']=='Original'
    assert entry['data']['contributors'][0]['role']=='Producer'
    assert entry['data']['bpm']==90 and entry['data']['rank']==123
    assert 'secret' not in str(entry) and 'audio.invalid' not in str(entry)


def test_stale_full_details_are_not_refreshed_by_summaries(tmp_path):
    now=[0]
    store=CatalogueCache(tmp_path,clock=lambda:now[0])
    store.remember('track',dict(id=1,title='Song'),detail=True)
    now[0]=8*86400
    store.remember('track',dict(id=1,rank=42))
    assert not store.fresh(store.read('track',1))


def test_track_detail_keeps_previously_received_album_fields_and_summary_refreshes(tmp_path):
    store=CatalogueCache(tmp_path)
    store.remember('track',dict(id=1,title='Summary',rank=10,album=dict(id=3,title='Album',upc='123',record_type='album')))
    store.remember('track',dict(id=1,rank=20))
    assert store.read('track',1)['data']['rank']==20
    store.remember('track',dict(id=1,title='Full',album=dict(id=3,title='Album',cover_big='https://cover.invalid')),
        detail=True)
    album=store.read('track',1)['data']['album']
    assert album['upc']=='123' and album['record_type']=='album'
    assert album['cover_big']=='https://cover.invalid'


def test_musicbrainz_producers_require_explicit_deezer_link_and_reuse_cache(tmp_path):
    store=CatalogueCache(tmp_path)
    credits=ProductionCredits(store)
    identifier='12345678-1234-1234-1234-123456789abc'
    get=AsyncMock(side_effect=[dict(recordings=[dict(relations=[dict(type='producer',artist=dict(id=identifier,name='Producer'))])]),
        dict(relations=[dict(url=dict(resource='https://www.deezer.com/artist/27'))])])
    credits.get=get
    result=asyncio.run(credits.enrich('GBDUW0000059',RequestBudget(3)))
    assert result[0]['deezer_id']=='27' and result[0]['role']=='producer'
    assert asyncio.run(ProductionCredits(store).enrich('GBDUW0000059',RequestBudget(0)))==result
    assert get.await_count==2


def test_failed_musicbrainz_lookup_is_retried_instead_of_becoming_a_false_negative(tmp_path):
    store=CatalogueCache(tmp_path)
    credits=ProductionCredits(store)
    credits.get=AsyncMock(side_effect=[httpx.ReadTimeout('temporary'),dict(recordings=[])])
    assert asyncio.run(credits.enrich('GBDUW0000059',RequestBudget(3)))==[]
    assert store.read('musicbrainz','GBDUW0000059')['complete'] is False
    assert asyncio.run(credits.enrich('GBDUW0000059',RequestBudget(3)))==[]
    assert credits.get.await_count==2
    assert store.read('musicbrainz','GBDUW0000059')['complete'] is True


def test_production_credit_resume_advances_past_already_checked_entries(tmp_path):
    store=CatalogueCache(tmp_path)
    rows=[dict(id=f'00000000-0000-0000-0000-{i:012d}',name=f'Producer {i}',role='producer',deezer_checked=True) for i in range(10)]
    rows.append(dict(id='00000000-0000-0000-0000-000000000010',name='Remaining producer',role='producer'))
    store.write('musicbrainz','GBDUW0000059',dict(credits=rows,recordings_loaded=True),complete=False)
    credits=ProductionCredits(store)
    credits.get=AsyncMock(return_value=dict(relations=[dict(url=dict(resource='https://www.deezer.com/artist/27'))]))
    result=asyncio.run(credits.enrich('GBDUW0000059',RequestBudget(1)))
    assert result[-1]['deezer_id']=='27' and credits.get.await_count==1
    assert store.read('musicbrainz','GBDUW0000059')['complete'] is True
