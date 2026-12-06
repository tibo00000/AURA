"""Owner-scoped weekly mix status, profile and explicit manual renewal."""
from typing import Annotated
from fastapi import APIRouter, Depends, Query
from pydantic import BaseModel, Field, StringConstraints

from app.core.auth import AuthenticatedUser, get_current_user
from app.schemas.responses import ResponseEnvelope
from app.schemas.isrc import Isrc
from app.services.download_lifecycle import blocking
from app.services.weekly_mix import WeeklyMix, procedure_view
from app.api.routes.downloads import download_service

router = APIRouter(prefix='/me/weekly-mix', tags=['weekly-mix'])
service = WeeklyMix(download_service)
Text = Annotated[str, StringConstraints(min_length=1, max_length=250)]


class Seed(BaseModel):
    name: Text
    deezer_id: Annotated[str, StringConstraints(pattern=r'^[1-9][0-9]{0,20}$')] | None = None


class KnownTrack(BaseModel):
    id: Text
    title: Annotated[str, StringConstraints(max_length=250)] | None = None
    isrc: Isrc = None


class Profile(BaseModel):
    artists: list[Seed] = Field(max_length=20)
    known_ids: list[Text] = Field(max_length=50000)
    known_titles: list[Text] = Field(max_length=50000)
    known_tracks: list[KnownTrack] = Field(default_factory=list, max_length=50000)


class LibraryAddition(BaseModel):
    track_id: Text


class Feedback(BaseModel):
    track_id: Text
    value: int = Field(ge=-1, le=1)


@router.get('/feedback')
async def feedback(track_id: Text = Query(), user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.feedback(user.id, track_id))


@router.get('/procedure')
async def procedure(user: AuthenticatedUser = Depends(get_current_user)):
    state = await blocking(service.read, user.id)
    return ResponseEnvelope(data=procedure_view(state))


@router.post('/feedback')
async def set_feedback(request: Feedback, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.feedback(user.id, request.track_id, request.value))


@router.post('/library')
async def add_to_library(request: LibraryAddition, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.add_to_library(user.id, request.track_id))


@router.get('')
async def status(user: AuthenticatedUser = Depends(get_current_user)):
    state = await blocking(service.read, user.id)
    return ResponseEnvelope(data=await service.public(state) if state else
        dict(status='uninitialized', ready_count=0, total=30, week='', tracks=[]))


@router.post('')
async def register(profile: Profile, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.register(user.id, profile.model_dump()))


@router.post('/refresh')
async def refresh(profile: Profile, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.register(user.id, profile.model_dump(), force=True))
