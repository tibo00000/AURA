"""The same fixture is asserted against the real Room journal's produced outbox."""
import copy
import json
from pathlib import Path

from app.services.sync_service import SyncService
from tests.test_user_data_isolation import StrictDatabase, A, B


def test_v1_listening_fixture_passes_the_authenticated_http_contract():
    from fastapi.testclient import TestClient
    from app.main import app
    from app.core.auth import get_current_user, AuthenticatedUser
    from app.db.user_client import get_current_user_client
    fixture=json.loads((Path(__file__).parents[2]/'contracts/fixtures/listening-v1.json').read_text(encoding='utf-8'))
    operations=[dict(operation_id=item['entity_id']+':op',operation_type='create',device_id='synthetic',
        occurred_at='2026-12-06T12:00:00Z',**item) for item in fixture]
    db=StrictDatabase()
    original=dict(app.dependency_overrides)
    app.dependency_overrides[get_current_user]=lambda:AuthenticatedUser(id=A,token='synthetic')
    app.dependency_overrides[get_current_user_client]=lambda:db
    try:
        with TestClient(app) as client:
            response=client.post('/me/sync/push-batch',json=dict(device_id='synthetic',batch_id='measurement-http',
                sent_at='2026-12-06T12:00:00Z',operations=operations))
            assert response.status_code==200
            assert all(item['status']=='applied' for item in response.json()['data']['results'])
            assert db.tables['history_items'][0]['completion_percent']==100.0
    finally:
        app.dependency_overrides.clear();app.dependency_overrides.update(original)


def test_v1_listening_contract_uses_existing_transport_and_idempotent_owned_parents():
    fixture=json.loads((Path(__file__).parents[2]/'contracts/fixtures/listening-v1.json').read_text(encoding='utf-8'))
    operations=[dict(operation_id=item['entity_id']+':op',operation_type='create',**item) for item in fixture]
    db=StrictDatabase()
    service=SyncService(db)
    result=service.push_batch(A,'device','first',operations)
    assert all(item['status']=='applied' for item in result['results'])
    assert db.tables['listening_sessions'][0]['total_listening_ms']==100000
    assert len(db.tables['playback_events'])==3 and len(db.tables['history_items'])==1
    assert db.tables['history_items'][0]['completion_percent']==100.0
    again=service.push_batch(A,'device','retry',operations)
    assert all(item['status']=='ignored_duplicate' for item in again['results'])
    assert len(db.tables['playback_events'])==3
    foreign=StrictDatabase(copy.deepcopy(db.tables),actor=B)
    child={**operations[1],'operation_id':'foreign-attempt','entity_id':'listen-v1:foreign:end'}
    denied=SyncService(foreign).push_batch(B,'other-device','foreign',[child])
    assert denied['results'][0]['status'] not in ('applied','merged')
    assert not any(row['user_id']==B for row in foreign.tables['playback_events'])
