"""
Pydantic schemas for download jobs and cookies.

Matches the canonical contracts defined in docs/server/api-contract.md.
"""

from app.schemas.isrc import Isrc

from typing import Optional, List, Literal
from pydantic import BaseModel, Field
from datetime import datetime
from app.schemas.artist_credits import ArtistCredit


class SourceHint(BaseModel):
    isrc: Isrc = None
    """Optional helper for locating the track source."""
    provider_name: str = "youtube"
    provider_track_id: str = ""
    title: Optional[str] = None
    artist_name: Optional[str] = None
    album_title: Optional[str] = None
    cover_uri: Optional[str] = None
    resolved_video_id: Optional[str] = None
    resolved_provider: Optional[Literal["youtube", "soundcloud"]] = None
    artists: list[ArtistCredit] = Field(default_factory=list, max_length=32)


class DownloadRequest(BaseModel):
    """Request schema for POST /downloads (triggering a download)."""
    track_id: str = Field(..., description="Target AURA track ID (trk_{ulid})")
    source_hint: Optional[SourceHint] = Field(None, description="Optional advice for track resolution")


class DownloadCreateResponse(BaseModel):
    """Immediate response after submitting a download job."""
    job_id: str
    track_id: str
    status: Literal["queued", "running", "succeeded", "failed", "cancelled", "requires_resolution", "superseded"]


class YtmCandidate(BaseModel):
    """YouTube Music or SoundCloud candidate suggestion for user choice."""
    video_id: str
    title: str
    artist: str
    album: Optional[str] = None
    duration: Optional[str] = None
    cover_uri: Optional[str] = None
    provider: Literal["youtube", "soundcloud"] = "youtube"
    likes_count: Optional[int] = None
    source_url: Optional[str] = None


class CandidatesQueryResponse(BaseModel):
    """List of YTM candidates for manual audio version selection."""
    items: List[YtmCandidate]


class DownloadTrackMetadata(BaseModel):
    isrc: Isrc = None
    artists: list[ArtistCredit] = Field(default_factory=list, max_length=32)
    title: Optional[str] = None
    artist: Optional[str] = None
    album: Optional[str] = None
    duration_ms: Optional[int] = None
    cover_uri: Optional[str] = None


class DownloadJobResponse(BaseModel):
    """Standard download job representation in list responses."""
    id: str
    track_id: str
    provider_name: str
    operation_type: Literal["download", "manual_reassign"] = "download"
    status: Literal["queued", "running", "succeeded", "failed", "cancelled", "requires_resolution", "superseded"]
    progress_percent: float = 0.0
    error_code: Optional[str] = None
    error_message: Optional[str] = None
    attempt_count: int = 1
    created_at: datetime
    updated_at: datetime
    metadata: Optional[DownloadTrackMetadata] = None
    audio_available: Optional[bool] = None


class PaginationMeta(BaseModel):
    """Pagination metadata for listed items."""
    next_cursor: Optional[str] = None
    total_count: Optional[int] = None


class DownloadJobListResponse(BaseModel):
    """Paginated list response for GET /downloads."""
    items: List[DownloadJobResponse]
    meta: PaginationMeta = Field(default_factory=PaginationMeta)


class JobStatusResponse(BaseModel):
    """Generic async job status representation for GET /jobs/{id}."""
    id: str
    kind: Literal["download", "enrichment", "maintenance"]
    status: Literal["queued", "running", "succeeded", "failed", "cancelled", "requires_resolution", "superseded"]
    progress_percent: float = 0.0
    result: Optional[dict] = None
    error: Optional[dict] = None  # Contains code and message keys
    candidates: Optional[List[YtmCandidate]] = None
    created_at: datetime
    updated_at: datetime


class ResolveDownloadRequest(BaseModel):
    """Request schema to resolve a pending download with a specific video/track ID."""
    video_id: str = Field(..., description="The YouTube video ID or SoundCloud track ID selected by the user")
    provider: Literal["youtube", "soundcloud"] = "youtube"


class ReassignAudioRequest(BaseModel):
    """Request schema to reassign the audio version of a track."""
    track_id: str = Field(..., description="Target AURA track ID (trk_{ulid})")
    video_id: str = Field(..., description="The YouTube video ID or SoundCloud track ID selected by the user")
    provider: Literal["youtube", "soundcloud"] = "youtube"
    source_hint: Optional[SourceHint] = Field(None, description="Optional metadata advice for track re-download")
    reason: Optional[Literal['incorrect_audio', 'quality', 'wrong_version', 'other']] = None


class CookieUploadRequest(BaseModel):
    """Request schema for uploading Netscape cookies."""
    cookies_text: str = Field(..., description="Netscape cookie file text content")
