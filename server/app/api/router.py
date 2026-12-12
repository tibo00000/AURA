from fastapi import APIRouter

from app.api.routes.health import router as health_router
from app.api.routes.search import router as search_router
from app.api.routes.artists import router as artists_router
from app.api.routes.albums import router as albums_router
from app.api.routes.resolve import router as resolve_router
from app.api.routes.downloads import router as downloads_router
from app.api.routes.jobs import router as jobs_router
from app.api.routes.me import router as me_router
from app.api.routes.sync import router as sync_router
from app.api.routes.sync_files import router as sync_files_router
from app.api.routes.app_updates import router as app_updates_router
from app.api.routes.weekly_mix import router as weekly_mix_router
from app.api.routes.artist_exploration import router as artist_exploration_router
from app.api.routes.audio_catalogue import router as audio_catalogue_router

api_router = APIRouter()
api_router.include_router(health_router)
api_router.include_router(search_router)
api_router.include_router(artists_router)
api_router.include_router(albums_router)
api_router.include_router(resolve_router)
api_router.include_router(downloads_router)
api_router.include_router(jobs_router)
api_router.include_router(me_router)
api_router.include_router(sync_router)
api_router.include_router(sync_files_router)
api_router.include_router(app_updates_router)
api_router.include_router(weekly_mix_router)
api_router.include_router(artist_exploration_router)
api_router.include_router(audio_catalogue_router)


