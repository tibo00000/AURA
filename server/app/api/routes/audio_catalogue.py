"""Shared catalogue access; personal uploads never enter this namespace."""
from fastapi import APIRouter, Depends, Query, HTTPException
from app.core.auth import AuthenticatedUser, get_current_user
from app.config import get_settings
from app.api.routes.downloads import download_service
from app.schemas.responses import ResponseEnvelope
from app.services.audio_catalogue import AudioCatalogue
from app.services.download_lifecycle import blocking
from app.services.personal_audio_catalogue import PersonalAudioCatalogue
from app.db.supabase import get_user_supabase_client

router = APIRouter(prefix='/me/catalogue/audio', tags=['audio-catalogue'])
service = AudioCatalogue(get_settings().sync_files_dir, download_service.supabase)
personal_service = PersonalAudioCatalogue(get_settings().sync_files_dir, download_service.supabase)


@router.get('/recent')
async def recent_audio(user: AuthenticatedUser = Depends(get_current_user),
    limit: int = Query(4,ge=1,le=20)):
    try:
        db=get_user_supabase_client(user.token)
        return ResponseEnvelope(data=await blocking(personal_service.recent,user.id,db,limit))
    except Exception:
        raise HTTPException(503,'Acquisitions cloud temporairement indisponibles.') from None


@router.get('/imports')
async def available_imports(user: AuthenticatedUser = Depends(get_current_user),
    cursor: str | None = Query(None,max_length=1000),limit: int = Query(50,ge=1,le=100)):
    try:
        db=get_user_supabase_client(user.token)
        return ResponseEnvelope(data=await blocking(personal_service.available,user.id,db,cursor,limit))
    except Exception:
        raise HTTPException(503,'Catalogue personnel temporairement indisponible.') from None


@router.get('')
async def available_audio(user: AuthenticatedUser = Depends(get_current_user),
    cursor: str | None = Query(None,max_length=512), limit: int = Query(50,ge=1,le=100)):
    try:
        return ResponseEnvelope(data=await blocking(service.available,cursor,limit))
    except Exception:
        raise HTTPException(503,'Catalogue audio temporairement indisponible.') from None
