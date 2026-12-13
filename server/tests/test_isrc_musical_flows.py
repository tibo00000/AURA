import asyncio
import hashlib
from types import SimpleNamespace
from unittest.mock import AsyncMock, MagicMock

from app.core.aura_id_codec import build_aura_id
from app.services.recording_candidates import existing_copy_candidates
from app.services.metadata_transition import resolve_metadata, fill_missing
from app.services.weekly_mix import WeeklyMix, week_key

CODE = 'GBDUW0000059'
OTHER = 'FR9W12600001'


def test_private_copy_uses_codes_and_reference_conflicts_without_sharing_audio(monkeypatch, tmp_path):
    from app.api.routes import sync_files
    owner = 'owner'
    (tmp_path/hashlib.sha256(owner.encode()).hexdigest()).mkdir()
    monkeypatch.setattr(sync_files, '_base_dir', lambda: tmp_path)
    candidate = dict(track_id='spotify:0123456789ABCDEFGHIJKL', title='Another label', isrc=CODE)
    monkeypatch.setattr(sync_files, '_list_playable_sync_files', lambda _: [candidate])
    intent = dict(user_id=owner, track_id=build_aura_id('track', 'deezer', '10'), metadata=dict(title='Song', artist='Artist', isrc=CODE))
    assert existing_copy_candidates(intent)[0]['musical_comparison'] == 'strong'
    candidate.update(title='Song', artist_name='Artist', isrc=OTHER)
    assert not existing_copy_candidates(intent)
    candidate['track_id'] = 'track:deezer:10'
    assert existing_copy_candidates(intent)[0]['musical_comparison'] == 'conflict'
    intent['metadata']['identity_decision'] = 'distinct'
    assert not existing_copy_candidates(intent)
    assert candidate['isrc'] == OTHER and intent['metadata']['isrc'] == CODE


def test_metadata_search_accepts_same_code_keeps_edition_and_manual_title():
    def row(identifier, album):
        return dict(id=identifier, title='Catalogue label', isrc=CODE, duration=180,
            artist=dict(id=1, name='Artist'), album=dict(id=identifier, title=album))
    client = SimpleNamespace(search=AsyncMock(return_value=dict(data=[row(10, 'First'), row(11, 'Chosen')])),
        get_track=AsyncMock(return_value=row(11, 'Chosen')))
    before = dict(title='My title', artist_name='Artist', album_title='Chosen', isrc=CODE)
    result = asyncio.run(resolve_metadata(client, 'track:local:1', before))
    assert result['status'] == 'resolved'
    client.get_track.assert_awaited_once_with('11')
    assert fill_missing(before, result)['title'] == 'My title'
    assert fill_missing(before, result)['album_title'] == 'Chosen'


def test_metadata_search_does_not_fetch_detail_of_different_code_with_equal_labels():
    row = dict(id=10, title='Song', isrc=OTHER, duration=180, artist=dict(id=1, name='Artist'), album=dict(title='Album'))
    client = SimpleNamespace(search=AsyncMock(return_value=dict(data=[row])), get_track=AsyncMock())
    result = asyncio.run(resolve_metadata(client, 'track:local:1', dict(title='Song', artist_name='Artist', duration_ms=180000, isrc=CODE)))
    assert result['status'] == 'unidentified'
    client.get_track.assert_not_awaited()


def test_weekly_mix_known_code_is_not_new_but_other_code_with_same_labels_is(monkeypatch, tmp_path):
    from app.services import weekly_mix
    from app.services.playlist_acquisition import PlaylistAcquisitionWorker
    monkeypatch.setattr(weekly_mix, '_base_dir', lambda: tmp_path)
    monkeypatch.setattr(weekly_mix, '_list_playable_sync_files', lambda _: [])
    query = MagicMock()
    query.select.return_value=query; query.eq.return_value=query; query.range.return_value=query
    query.execute.return_value=SimpleNamespace(data=[])
    rows = {str(i):dict(id=i, title='Song', isrc=code, duration=180,
        artist=dict(id=1, name='Artist'), album=dict(title='Album')) for i,code in [(1,CODE),(2,OTHER)]}
    downloads = SimpleNamespace(supabase=SimpleNamespace(table=lambda _:query),
        deezer_client=SimpleNamespace(get_track=AsyncMock(side_effect=lambda i:rows[i])),
        create_job=AsyncMock(return_value=SimpleNamespace(id='job')),
        settings=SimpleNamespace(playlist_authorized_audio_manifest='',playlist_audio_source_mode='automatic'))
    mix = WeeklyMix(downloads)
    monkeypatch.setattr(mix, 'playable', lambda *args:False)
    monkeypatch.setattr(PlaylistAcquisitionWorker, '_authorized_hint', lambda _,intent:dict(resolved_video_id='synthetic01',isrc=intent['metadata']['isrc']))
    profile = dict(artists=[], known_ids=['old'], known_titles=['Song'], known_tracks=[dict(id='old',title='Song',isrc=CODE)])
    data = dict(owner='owner',profile=profile,week=week_key(),status='preparing',seen=[],tracks=[],attempts=0,
        candidates=[dict(id=build_aura_id('track','deezer',str(i)),deezer_id=str(i)) for i in [1,2]])
    mix.save(data)
    asyncio.run(mix.step('owner'))
    state=mix.read('owner')
    assert state['status']=='preparing'
    assert [t['isrc'] for t in state['tracks']]==[OTHER]
    assert downloads.deezer_client.get_track.await_count==2
    downloads.create_job.assert_awaited_once()
    assert downloads.create_job.call_args.kwargs['source_hint']['isrc']==OTHER


def test_radio_missing_code_is_checked_by_the_existing_detail_stage(monkeypatch, tmp_path):
    from app.services import weekly_mix
    from app.domain.musical_identity import MusicalPresenceIndex
    monkeypatch.setattr(weekly_mix, '_base_dir', lambda: tmp_path)
    monkeypatch.setattr(weekly_mix.asyncio, 'sleep', AsyncMock())
    mix = WeeklyMix(SimpleNamespace(deezer_client=SimpleNamespace(search=AsyncMock())))
    mix.catalogue=AsyncMock(side_effect=[dict(data=[]),dict(data=[dict(id=2,title='Song',artist=dict(id=1))])])
    music=MusicalPresenceIndex();music.add(CODE,'song')
    candidates=asyncio.run(mix.candidates(dict(profile=dict(artists=[dict(name='Artist',deezer_id='1')])),set(),music))
    assert candidates==[dict(id=build_aura_id('track','deezer','2'),deezer_id='2')]
    assert mix.catalogue.await_count==2


def test_discovery_profile_is_additive_and_codes_normalized():
    from app.api.routes.weekly_mix import Profile
    legacy = dict(artists=[], known_ids=['old'], known_titles=['Song'])
    assert Profile.model_validate(legacy).known_tracks == []
    modern = Profile.model_validate(dict(legacy, known_tracks=[dict(id='old',title='Song',isrc='gb-duw-00-00059')]))
    assert modern.known_tracks[0].isrc == CODE
    assert Profile.model_validate(dict(legacy, known_tracks=[dict(id='old',isrc='invalid')])).known_tracks[0].isrc is None
