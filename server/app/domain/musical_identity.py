"""Pure musical evidence. Resource keys, permissions and audio selection are separate."""
from enum import Enum

from app.domain.isrc import normalize_isrc


class MusicalComparison(str, Enum):
    STRONG = "strong"
    APPROXIMATE = "approximate"
    DISTINCT = "distinct"
    CONFLICT = "conflict"
    UNKNOWN = "unknown"

    @property
    def matches(self):
        return self in (self.STRONG, self.APPROXIMATE)


def compare_musical_identity(left_isrc, right_isrc, *, same_reference=False,
                             legacy_match=False, user_decision=None):
    if user_decision == "link":
        return MusicalComparison.STRONG
    if user_decision == "distinct":
        return MusicalComparison.DISTINCT
    left, right = normalize_isrc(left_isrc), normalize_isrc(right_isrc)
    if left and right:
        if left == right:
            return MusicalComparison.STRONG
        return MusicalComparison.CONFLICT if same_reference else MusicalComparison.DISTINCT
    if same_reference:
        return MusicalComparison.STRONG
    return MusicalComparison.APPROXIMATE if legacy_match else MusicalComparison.UNKNOWN


class MusicalPresenceIndex:
    """Linear build, constant-time novelty checks; weak labels never join distinct codes."""
    def __init__(self):
        self.codes = set()
        self.keys = set()
        self.codes_by_key = {}

    def add(self, isrc, key):
        code = normalize_isrc(isrc)
        if code:
            self.codes.add(code)
        if key:
            self.keys.add(key)
            if code:
                self.codes_by_key.setdefault(key, set()).add(code)

    def relation(self, isrc, key):
        code = normalize_isrc(isrc)
        if code and code in self.codes:
            return MusicalComparison.STRONG
        if key in self.keys:
            known_codes = self.codes_by_key.get(key)
            if code and known_codes and code not in known_codes:
                return MusicalComparison.DISTINCT
            return MusicalComparison.APPROXIMATE
        return MusicalComparison.UNKNOWN

    def fence_approximate(self, isrc, key):
        # A skipped approximate candidate is not a globally known ISRC. Its code
        # only fences this weak label so a second different code is not collapsed.
        code = normalize_isrc(isrc)
        if code and key:
            self.codes_by_key.setdefault(key, set()).add(code)
