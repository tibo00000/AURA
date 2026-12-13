import asyncio

import httpx
import pytest

from app.providers.deezer.client import DeezerClient
from app.providers.deezer.exceptions import DeezerProviderUnavailable, DeezerTimeout
from app.services.album_service import AlbumService
from app.services.exceptions import ProviderUnavailable
from types import SimpleNamespace


def run_pages(monkeypatch, handler):
    original = httpx.AsyncClient
    monkeypatch.setattr(httpx, 'AsyncClient', lambda: original(transport=httpx.MockTransport(handler)))
    return asyncio.run(DeezerClient('https://api.deezer.com').get_album_tracks('42'))


def test_full_album_over_hundred_tracks_and_untrusted_next_url(monkeypatch):
    calls = []
    def handle(request):
        assert request.url.host == 'api.deezer.com'
        assert request.url.path == '/album/42/tracks'
        start = int(request.url.params['index'])
        calls.append(start)
        end = min(start + 100, 203)
        return httpx.Response(200, json=dict(data=[dict(id=i) for i in range(start, end)], total=203,
            next='http://untrusted.invalid/private' if end < 203 else None))
    tracks = run_pages(monkeypatch, handle)
    assert [t['id'] for t in tracks] == list(range(203))
    assert calls == [0, 100, 200]


@pytest.mark.parametrize('payload', [
    dict(data=[], next='more', total=3),
    dict(data=[dict(id=1)], total=2),
    dict(data=None),
])
def test_never_returns_silently_truncated_or_malformed_album(monkeypatch, payload):
    with pytest.raises(DeezerProviderUnavailable):
        run_pages(monkeypatch, lambda _: httpx.Response(200, json=payload))


def test_repeated_page_cannot_loop_or_report_completion(monkeypatch):
    with pytest.raises(DeezerProviderUnavailable):
        run_pages(monkeypatch, lambda _: httpx.Response(200, json=dict(data=[dict(id=1)], next='more')))


def test_late_timeout_does_not_return_first_page(monkeypatch):
    def handle(request):
        if int(request.url.params['index']):
            raise httpx.ReadTimeout('synthetic', request=request)
        return httpx.Response(200, json=dict(data=[dict(id=1)], next='more'))
    with pytest.raises(DeezerTimeout):
        run_pages(monkeypatch, handle)


@pytest.mark.parametrize('received', [100, 203])
def test_album_service_checks_header_count_even_when_page_total_is_missing(received):
    class Adapter:
        async def get_album(self, album_id):
            return SimpleNamespace(metadata={'nb_tracks': 203}), [dict(id=i) for i in range(received)]
    result = AlbumService(Adapter()).get_album_details('42')
    if received == 100:
        with pytest.raises(ProviderUnavailable):
            asyncio.run(result)
    else:
        assert len(asyncio.run(result)[1]) == 203
