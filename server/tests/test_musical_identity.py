import json
from pathlib import Path

import pytest
from app.domain.musical_identity import compare_musical_identity, MusicalPresenceIndex

FIXTURES = json.loads((Path(__file__).parents[2] / 'contracts/fixtures/isrc.json').read_text(encoding='utf-8'))


@pytest.mark.parametrize('case', FIXTURES['comparison_policy'], ids=lambda c: c['name'])
def test_shared_comparison_policy(case):
    before = dict(case)
    result = compare_musical_identity(case['left_isrc'], case['right_isrc'],
        same_reference=case.get('same_reference', False), legacy_match=case.get('legacy_match', False),
        user_decision=case.get('user_decision'))
    assert result.value == case['expected']
    assert case == before  # A musical comparison never edits either target's code.


@pytest.mark.parametrize('case', FIXTURES['novelty_policy'], ids=lambda c: c['name'])
def test_novelty_uses_known_codes_without_weak_bridges(case):
    index = MusicalPresenceIndex()
    for row in case['known']:
        index.add(row['isrc'], row['key'])
    assert index.relation(case['candidate']['isrc'], case['candidate']['key']).value == case['expected']


def test_skipped_approximate_candidate_fences_only_its_weak_label():
    index = MusicalPresenceIndex()
    index.add(None, 'song')
    assert index.relation('GBDUW0000059', 'song').value == 'approximate'
    index.fence_approximate('GBDUW0000059', 'song')
    assert index.relation('FR9W12600001', 'song').value == 'distinct'
    assert index.relation('GBDUW0000059', 'other').value == 'unknown'
