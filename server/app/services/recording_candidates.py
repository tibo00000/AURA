"""Private suggestions only: metadata can block a duplicate, never merge audio."""
from app.services.audio_matching import artist_match_score, title_match_score
from app.services.catalogue_metadata import target_isrc
from app.domain.musical_identity import compare_musical_identity, MusicalComparison
from app.core.aura_id_codec import get_track_id_aliases
import logging

logger = logging.getLogger(__name__)


class ExistingCopyNeedsConfirmation(Exception):
    pass


def existing_copy_candidates(intent):
    from app.api.routes.sync_files import _list_playable_sync_files
    from app.api.routes.sync_files import _base_dir
    import hashlib
    personal = _base_dir()/hashlib.sha256(intent['user_id'].encode()).hexdigest()
    if not personal.exists():return []
    metadata = intent.get('metadata') or {}
    if metadata.get('identity_decision') == 'distinct':return []
    title, artist = metadata.get('title'), metadata.get('artist')
    credits = metadata.get('artists') or []
    expected = credits[0].get('name') if credits else artist
    code = target_isrc(metadata)
    aliases = set(get_track_id_aliases(intent['track_id']))
    result=[]
    for candidate in _list_playable_sync_files(intent['user_id']):
        if candidate.get('track_id')==intent['track_id']:continue
        names=[c.get('name') for c in candidate.get('artists') or [] if isinstance(c,dict)]
        names=names or [candidate.get('artist_name')]
        candidate_code = target_isrc(candidate)
        comparison = compare_musical_identity(code, candidate_code,
            same_reference=candidate.get('track_id') in aliases)
        if comparison == MusicalComparison.UNKNOWN and title and expected:
            comparison = compare_musical_identity(code, candidate_code,
                legacy_match=title_match_score(title,candidate.get('title') or '')==100 and artist_match_score(expected,names)>=98)
        if comparison == MusicalComparison.CONFLICT:
            logger.warning('Conflicting musical identity for private reference %s', intent['track_id'])
        if comparison.matches or comparison == MusicalComparison.CONFLICT:
            result.append(dict(candidate, musical_comparison=comparison.value))
    return result
