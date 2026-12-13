import json
from pathlib import Path
import pytest
from fastapi import HTTPException
from app.api.routes import search, sync_files
from app.domain.models import ProviderTrack
from app.services.catalogue_metadata import target_isrc
from tests.test_isrc_backend import storage, TRACK, CODE, OTHER


def test_common_bang_fixture_contains_a_null_duration_at_the_reported_index(monkeypatch):
    fixture=Path(__file__).parents[2]/'contracts/fixtures/search-missing-duration.json'
    rows=json.loads(fixture.read_text(encoding='utf-8'))['data']['tracks']
    assert len(rows)==25 and rows[10]['duration_ms'] is None
    monkeypatch.setattr('app.services.download_service.is_track_in_global_cache',lambda *args,**kwargs:False)
    unknown=ProviderTrack('deezer','42','Song',duration_ms=None)
    assert search._to_track_summary(unknown).duration_ms==0
    assert unknown.duration_ms is None
    assert search._to_track_summary(ProviderTrack('deezer','43','Song',duration_ms=180000)).duration_ms==180000


def stored(owner='owner'):
    audio,path=sync_files._paths(owner,TRACK)
    audio.write_bytes(b'unchanged private audio')
    original=dict(track_id=TRACK,title='Bang',artist_name='PNL',album_title='Le monde Chico',
        cover_uri='private-cover',library_visible=False,updated_at='r1',isrc=CODE,
        recording_metadata=dict(isrc=CODE,release_date='2015-10-30'))
    path.write_text(json.dumps(original))
    return audio,path,original


def payload(**changes):
    return dict(track_id=TRACK,replace_isrc=True,expected_isrc=CODE,expected_updated_at='r1',isrc=OTHER,**changes)


def test_manual_correction_only_changes_personal_code_and_is_idempotent(storage):
    audio,path,original=stored()
    other_audio,other_path,_=stored('other-owner')
    other_before=other_path.read_bytes()
    result=sync_files.apply_metadata_update('owner',TRACK,payload())
    assert target_isrc(result)==OTHER and result['isrc']==OTHER
    assert result['recording_metadata']['release_date']=='2015-10-30'
    assert result['metadata_provenance']['recording_metadata.isrc']==['manual']
    for key in ['title','artist_name','album_title','cover_uri','library_visible','track_id']:
        assert result[key]==original[key]
    assert audio.read_bytes()==other_audio.read_bytes()==b'unchanged private audio'
    assert other_path.read_bytes()==other_before
    before=path.read_bytes()
    assert sync_files.apply_metadata_update('owner',TRACK,payload())==result
    assert path.read_bytes()==before
    sync_files.apply_metadata_update('owner',TRACK,dict(isrc=CODE))
    assert target_isrc(json.loads(path.read_text()))==OTHER


@pytest.mark.parametrize('change,status',[
    ({'expected_isrc':OTHER},409),({'expected_updated_at':'stale'},409),
    ({'expected_isrc':None},422),({'isrc':None},422),({'isrc':'invalid'},422),
    ({'replace_isrc':'true'},422),({'title':'Overwrite'},422),({'fill_missing_only':True},422),
    ({'track_id':'different'},422),
])
def test_conflict_or_invalid_correction_never_writes(storage,change,status):
    audio,path,_=stored();before=path.read_bytes()
    request=payload();request.update(change)
    with pytest.raises(HTTPException) as error:sync_files.apply_metadata_update('owner',TRACK,request)
    assert error.value.status_code==status
    assert path.read_bytes()==before and audio.read_bytes()==b'unchanged private audio'


def test_correction_cannot_create_a_file_or_cross_owner_boundaries(storage):
    audio,path,_=stored();before=path.read_bytes()
    with pytest.raises(HTTPException) as error:sync_files.apply_metadata_update('missing-owner',TRACK,payload())
    assert error.value.status_code==404
    assert path.read_bytes()==before
    audio.unlink()
    with pytest.raises(HTTPException) as error:sync_files.apply_metadata_update('owner',TRACK,payload())
    assert error.value.status_code==404 and path.read_bytes()==before


def test_legacy_server_ignoring_the_correction_flag_keeps_code_and_personal_metadata(storage):
    audio,path,original=stored()
    request=payload()
    request.pop('replace_isrc')  # The old server does not know this field or its explicit correction branch.
    result=sync_files.apply_metadata_update('owner',TRACK,request)
    assert target_isrc(result)==CODE
    for key in ['title','artist_name','album_title','cover_uri','library_visible']:
        assert result[key]==original[key]
    assert audio.read_bytes()==b'unchanged private audio'
