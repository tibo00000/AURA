import asyncio
from types import SimpleNamespace
from unittest.mock import AsyncMock

from fastapi import FastAPI
from fastapi.testclient import TestClient
from app.core.auth import AuthenticatedUser, get_current_user
from app.core.aura_id_codec import build_aura_id
from app.domain.musical_identity import MusicalPresenceIndex
from app.services.weekly_mix import WeeklyMix, procedure_view, trace, week_key
from tests.test_weekly_mix import mix, state


def test_actual_radio_trace_contains_inputs_results_and_decisions_without_audio_sources(mix, monkeypatch):
    async def catalogue(path):
        if '/related' in path:return {'data':[{'id':2,'name':'Neighbor'}]}
        return {'data':[{'id':10,'title':'Song','artist':{'id':1,'name':'Artist'},'preview':'secret-url'},
                        {'id':11,'title':'Known','artist':{'id':2,'name':'Neighbor'}}]}
    monkeypatch.setattr(mix,'catalogue',catalogue)
    mix.downloads=SimpleNamespace(deezer_client=SimpleNamespace(search=AsyncMock()))
    data=state(mix)
    result=asyncio.run(mix.candidates(data,{build_aura_id('track','deezer','11')},MusicalPresenceIndex()))
    assert result==[{'id':build_aura_id('track','deezer','10'),'deezer_id':'10'}]
    view=procedure_view(mix.read('owner'))
    # Final selection decisions are saved by the worker after candidates() returns.
    view=procedure_view(data)
    assert view['available']
    assert [event['phase'] for event in view['events']]==['profile','seeds','related','radio','radio','preselection']
    assert view['events'][3]['items'][0]['title']=='Song'
    assert any('doublon' in item['reason'] for item in view['events'][-1]['items'])
    assert 'secret-url' not in str(view) and 'source_hint' not in str(view)
    assert mix.downloads.deezer_client.search.await_count==0


def test_read_only_procedure_is_owner_scoped_supports_legacy_and_never_calls_providers(mix,monkeypatch):
    from app.api.routes import weekly_mix as routes
    monkeypatch.setattr(routes,'service',mix)
    data=state(mix,owner='a',count=1)
    data['tracks'][0]['source_hint']={'token':'private'}
    trace(data,'seeds','Seeds',[{'id':'1','title':'Artist','token':'private'}]);mix.save(data)
    before=mix.path('a').read_bytes()
    app=FastAPI();app.include_router(routes.router)
    with TestClient(app) as client:
        assert client.get('/me/weekly-mix/procedure').status_code==401
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id='a',token='synthetic')
        response=client.get('/me/weekly-mix/procedure')
        assert response.status_code==200
        assert response.json()['data']['selected'][0]['id']=='track:deezer:0'
        assert 'private' not in response.text and mix.path('a').read_bytes()==before
        app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id='b',token='synthetic')
        assert client.get('/me/weekly-mix/procedure').json()['data']['selected']==[]
    assert not procedure_view({'week':week_key(),'status':'ready','tracks':[]})['available']
    assert not procedure_view({'week':week_key(),'status':'preparing','tracks':[],
        'procedure':{'events':[{'phase':'admission','title':'Legacy in-flight'}]}})['available']
    for _ in range(200):trace(data,'test','bounded'*100,[{'title':'x'*400}]*300)
    assert len(data['procedure']['events'])==160
    assert len(data['procedure']['events'][-1]['items'])==250
    assert len(data['procedure']['events'][-1]['items'][0]['title'])==250
    assert len(data['procedure']['events'][-1]['title'])==250
