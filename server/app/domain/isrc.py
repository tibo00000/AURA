"""Pure ISRC format and automatic conservation contract (no provider access)."""
import re
from dataclasses import dataclass

_COMPACT = re.compile(r"[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
_FORMATTED = re.compile(r"[A-Z]{2}-[A-Z0-9]{3}-[0-9]{2}-[0-9]{5}")
_UPPER = str.maketrans("abcdefghijklmnopqrstuvwxyz", "ABCDEFGHIJKLMNOPQRSTUVWXYZ")


def normalize_isrc(value: object) -> str | None:
    if not isinstance(value, str):
        return None
    trimmed = value.strip(" \t\r\n")
    if len(trimmed) not in (12, 15):
        return None
    if _COMPACT.fullmatch(trimmed):
        return trimmed
    text = trimmed.translate(_UPPER)
    if _COMPACT.fullmatch(text):
        return text
    if _FORMATTED.fullmatch(text):
        return text.replace("-", "")
    return None


@dataclass(frozen=True)
class IsrcMerge:
    value: str | None
    conflict: bool


def merge_isrc(existing: object, incoming: object) -> IsrcMerge:
    current, next_value = normalize_isrc(existing), normalize_isrc(incoming)
    return IsrcMerge(current or next_value, bool(current and next_value and current != next_value))
