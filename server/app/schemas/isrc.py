"""Optional additive field: legacy omissions and invalid values mean unknown."""
from typing import Annotated
from pydantic import BeforeValidator
from app.domain.isrc import normalize_isrc

Isrc = Annotated[str | None, BeforeValidator(normalize_isrc)]
