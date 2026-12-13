"""Independent artist exploration mix; all private operations derive the owner from JWT."""
from fastapi import APIRouter, Depends, Query
from pydantic import Field

from app.api.routes.weekly_mix import Seed, Profile, Feedback, LibraryAddition, Text, service as historical
from app.api.routes.downloads import download_service
from app.core.auth import AuthenticatedUser, get_current_user
from app.schemas.responses import ResponseEnvelope
from app.services.artist_exploration import ArtistExplorationMix
from app.services.download_lifecycle import blocking
from app.services.weekly_mix import procedure_view

router = APIRouter(prefix='/me/artist-exploration', tags=['artist-exploration'])
service = ArtistExplorationMix(download_service, historical=historical)


class ExplorationSeed(Seed):
    weight: float | None = Field(default=None, ge=0, le=1000000, allow_inf_nan=False)


class ExplorationProfile(Profile):
    artists: list[ExplorationSeed] = Field(max_length=20)


@router.get('')
async def status(user: AuthenticatedUser = Depends(get_current_user)):
    state = await blocking(service.read, user.id)
    return ResponseEnvelope(data=await service.public(state) if state else
        dict(kind='artist_exploration', status='uninitialized', ready_count=0, total=30, week='', tracks=[]))


@router.post('')
async def register(profile: ExplorationProfile, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.register(user.id, profile.model_dump()))


@router.post('/refresh')
async def refresh(profile: ExplorationProfile, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.register(user.id, profile.model_dump(), force=True))


@router.get('/procedure')
async def procedure(user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=procedure_view(await blocking(service.read, user.id)))


@router.get('/feedback')
async def feedback(track_id: Text = Query(), user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.feedback(user.id, track_id))


@router.post('/feedback')
async def set_feedback(request: Feedback, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.feedback(user.id, request.track_id, request.value))


@router.post('/library')
async def add_to_library(request: LibraryAddition, user: AuthenticatedUser = Depends(get_current_user)):
    return ResponseEnvelope(data=await service.add_to_library(user.id, request.track_id))
