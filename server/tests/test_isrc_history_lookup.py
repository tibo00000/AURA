import asyncio
import pytest
from app.core.aura_id_codec import build_aura_id
from app.providers.deezer.exceptions import DeezerNotFound
from app.services.metadata_transition import resolve_isrc_reference, resolve_target_isrc
from app.schemas.me import MetadataResolveRequest
from tests.test_isrc_enrichment import Catalogue
from tests.test_isrc_backend import storage

CODE = 'GBDUW0000059'


def detail(**changes):
    return dict(id=42, isrc=CODE, title='Different title', duration=180,
        artist=dict(id=7, name='Artist'), album=dict(title='Album'), **changes)


def test_lookup_uses_exact_code_and_returns_catalogue_reference_without_text_search():
    client = Catalogue(detail())
    result = asyncio.run(resolve_isrc_reference(client, 'local-A', dict(isrc=CODE, title='My title')))
    assert client.requests == ['isrc:' + CODE]
    assert result['status'] == 'resolved' and result['isrc'] == CODE
    assert result['title'] == 'Different title' and result['artists'][0]['name'] == 'Artist'
    assert result['catalogue_track_id'] == build_aura_id('track', 'deezer', '42')
    assert result['duration_ms'] == 180000


@pytest.mark.parametrize('changes,status,reason', [
    ({'isrc':'FR9W12600001'},'needs_review','isrc_conflict'),
    ({'isrc':None},'needs_review','isrc_conflict'),
    ({'title':None},'unidentified','incomplete_catalogue'),
    ({'artist':None},'unidentified','incomplete_catalogue'),
    ({'id':None},'unidentified','incomplete_catalogue'),
])
def test_lookup_rejects_incomplete_or_contradictory_catalogue(changes,status,reason):
    value=detail(); value.update(changes)
    result=asyncio.run(resolve_isrc_reference(Catalogue(value),'local',dict(isrc=CODE)))
    assert result['status']==status and result['reason']==reason
    assert 'catalogue_track_id' not in result


def test_no_code_does_not_query_and_not_found_is_terminal():
    client=Catalogue(failure=DeezerNotFound('missing'))
    assert asyncio.run(resolve_isrc_reference(client,'local',{}))['status']=='unidentified'
    assert client.requests==[]
    assert asyncio.run(resolve_isrc_reference(client,'local',dict(isrc=CODE)))['reason']=='isrc_not_found'


def test_transient_error_remains_retryable_and_old_mode_remains_network_free():
    client=Catalogue(failure=RuntimeError('offline'))
    with pytest.raises(RuntimeError):asyncio.run(resolve_isrc_reference(client,'local',dict(isrc=CODE)))
    client.requests.clear()
    assert asyncio.run(resolve_target_isrc(client,'local',dict(isrc=CODE)))['isrc']==CODE
    assert client.requests==[]
    assert not MetadataResolveRequest(track_id='local',title='Title',artist_name='Artist').lookup_isrc


def test_authenticated_route_keeps_stored_target_conflict_guard(storage,monkeypatch):
    from app.api.routes import me, sync_files, downloads
    from app.core.auth import AuthenticatedUser
    from tests.test_isrc_backend import TRACK
    _,path=sync_files._paths('owner',TRACK)
    path.write_text(__import__('json').dumps(dict(track_id=TRACK,isrc=CODE)))
    client=Catalogue(detail())
    monkeypatch.setattr(downloads.download_service,'deezer_client',client)
    owner=AuthenticatedUser(id='owner',token='synthetic')
    result=asyncio.run(me.resolve_missing_metadata(MetadataResolveRequest(track_id=TRACK,title='Title',artist_name='Artist',
        isrc='FR9W12600001',lookup_isrc=True),owner))
    assert result.data['reason']=='isrc_conflict' and client.requests==[]
    before=path.read_bytes()
    result=asyncio.run(me.resolve_missing_metadata(MetadataResolveRequest(track_id=TRACK,title='Title',artist_name='Artist',
        lookup_isrc=True),owner))
    assert result.data['title']=='Different title' and client.requests==['isrc:'+CODE]
    assert path.read_bytes()==before
