"""L1 contract fixtures shared with Kotlin; no network or application startup."""
import json
from pathlib import Path
import pytest
from app.domain.isrc import merge_isrc, normalize_isrc
from app.schemas.downloads import DownloadTrackMetadata, SourceHint
from app.schemas.me import MetadataResolveRequest, PlaylistTrackMetadata
from app.schemas.responses import TrackSummaryResponse
from app.domain.models import Track, ProviderTrack
from pydantic import BaseModel

FIXTURES = json.loads((Path(__file__).parents[2] / 'contracts/fixtures/isrc.json').read_text(encoding='utf-8'))


@pytest.mark.parametrize('case', FIXTURES['normalization'])
def test_normalization(case):
    assert normalize_isrc(case['input']) == case['expected']


@pytest.mark.parametrize('case', FIXTURES['conservation'])
def test_conservation(case):
    result = merge_isrc(case['existing'], case['incoming'])
    assert (result.value, result.conflict) == (case['expected'], case['conflict'])


@pytest.mark.parametrize('extra', [{}, {'isrc': None}, {'isrc': 'invalid'}, {'isrc': 17}])
def test_legacy_and_invalid_contracts(extra):
    assert TrackSummaryResponse(**FIXTURES['legacy_track_summary'], **extra).isrc is None
    assert PlaylistTrackMetadata(**FIXTURES['playlist_metadata'], **extra).isrc is None
    assert SourceHint(**extra).isrc is None
    assert DownloadTrackMetadata(**extra).isrc is None


def test_new_contracts_keep_all_ids_and_ignore_future_fields():
    payload = dict(FIXTURES['legacy_track_summary'], isrc=' gb-duw-00-00059 ', future_field=True)
    summary = TrackSummaryResponse(**payload)
    assert summary.model_dump()['isrc'] == 'GBDUW0000059'
    assert summary.id == payload['id']
    assert PlaylistTrackMetadata(**FIXTURES['playlist_metadata'], isrc=payload['isrc']).isrc == summary.isrc
    assert SourceHint(isrc=payload['isrc']).isrc == summary.isrc
    assert DownloadTrackMetadata(isrc=payload['isrc']).isrc == summary.isrc
    request = MetadataResolveRequest(track_id='trk_fixture', title='Title', artist_name='Artist', isrc=payload['isrc'])
    assert request.isrc == summary.isrc


def test_openapi_field_is_optional_nullable_without_uniqueness():
    schema = TrackSummaryResponse.model_json_schema()
    assert 'isrc' not in schema['required']
    assert schema['properties']['isrc']['default'] is None
    assert {'type': 'null'} in schema['properties']['isrc']['anyOf']


def test_domain_constructors_keep_normalized_field_in_projection():
    track = Track('trk_fixture', 'Title', 'title', 'album', 'artist', isrc=' gb-duw-00-00059 ')
    provider = ProviderTrack('deezer', '123', 'Title', isrc='gbduw0000059')
    assert track.to_dict()['isrc'] == provider.to_dict()['isrc'] == 'GBDUW0000059'
    assert track.id == 'trk_fixture'
    assert provider.provider_id == '123'


def test_old_consumer_ignores_additive_field():
    class LegacySummary(BaseModel):
        id: str
        title: str
    payload = TrackSummaryResponse(**FIXTURES['legacy_track_summary'], isrc='GBDUW0000059').model_dump()
    assert LegacySummary(**payload).model_dump() == {'id': 'trk_fixture', 'title': 'Title'}
