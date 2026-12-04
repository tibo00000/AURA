import asyncio
import pytest
from app.core.aura_id_codec import build_aura_id
from app.services.metadata_transition import resolve_target_isrc
from app.schemas.me import MetadataResolveRequest
from app.providers.deezer.exceptions import DeezerNotFound


class Catalogue:
    def __init__(self, value=None, failure=None):
        self.value = value
        self.failure = failure
        self.requests = []

    async def get_track(self, identity):
        self.requests.append(identity)
        if self.failure:
            raise self.failure
        return self.value

    async def search(self, *args, **kwargs):
        raise AssertionError('ISRC backfill must never search by text')


def test_known_isrc_needs_no_catalogue_request():
    client = Catalogue()
    result = asyncio.run(resolve_target_isrc(client, 'local', {'isrc': 'GBDUW0000059'}))
    assert result['isrc'] == 'GBDUW0000059'
    assert client.requests == []


@pytest.mark.parametrize('identity', ['local-file', build_aura_id('track', 'spotify', 'A' * 22)])
def test_unknown_reference_does_not_guess_from_matching_labels(identity):
    client = Catalogue()
    result = asyncio.run(resolve_target_isrc(client, identity, {'title': 'Same', 'artist_name': 'Same'}))
    assert result['status'] == 'unidentified'
    assert not client.requests


@pytest.mark.parametrize('incoming,expected', [('gb-duw-00-00059','GBDUW0000059'), (None,None), ('broken',None)])
def test_exact_reference_uses_existing_detail_client_once(incoming, expected):
    client = Catalogue({'id': 42, 'isrc': incoming})
    result = asyncio.run(resolve_target_isrc(client, build_aura_id('track','deezer','42'), {}))
    assert result['isrc'] == expected
    assert result['status'] == ('resolved' if expected else 'unidentified')
    assert client.requests == ['42']


def test_wrong_catalogue_reference_requires_review():
    result = asyncio.run(resolve_target_isrc(Catalogue({'id': 43, 'isrc': 'GBDUW0000059'}), build_aura_id('track','deezer','42'), {}))
    assert result['status'] == 'needs_review'
    assert 'isrc' not in result


def test_exact_detail_includes_comparison_fields_without_another_request():
    client = Catalogue({'id': 42, 'isrc': 'GBDUW0000059', 'title': 'Song (Live)',
        'artist': {'id': 7, 'name': 'Artist'}, 'duration': 182,
        'album': {'title': 'Album', 'cover_big': 'https://example.invalid/cover'}})
    result = asyncio.run(resolve_target_isrc(client, build_aura_id('track', 'deezer', '42'), {}))
    assert result['title'] == 'Song (Live)'
    assert result['artists'][0]['name'] == 'Artist'
    assert result['album_title'] == 'Album'
    assert result['duration_ms'] == 182000
    assert result['cover_uri'] == 'https://example.invalid/cover'
    assert client.requests == ['42']


def test_request_remains_compatible_with_old_client():
    old = MetadataResolveRequest(track_id='42',title='Song',artist_name='Artist')
    assert old.isrc_only is False
    assert old.model_copy(update={'isrc_only': True}).isrc_only is True
