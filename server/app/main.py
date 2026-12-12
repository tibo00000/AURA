from contextlib import asynccontextmanager
import asyncio
import logging
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app.api.router import api_router
from app.config import get_settings

logger = logging.getLogger(__name__)
settings = get_settings()


@asynccontextmanager
async def lifespan(app: FastAPI):
    from app.api.routes.downloads import download_service
    from app.services.playlist_acquisition import PlaylistAcquisitionWorker

    worker = None
    worker_task = None
    metadata_task = None
    mix_task = None
    exploration_task = None
    catalogue_task = None
    personal_catalogue_task = None
    from app.api.routes.weekly_mix import service as weekly_mix
    from app.api.routes.artist_exploration import service as artist_exploration
    from app.api.routes.audio_catalogue import service as audio_catalogue
    from app.api.routes.audio_catalogue import personal_service as personal_audio_catalogue
    if settings.app_env != "test":
        from app.services.metadata_transition import resume_transitions
        metadata_task = asyncio.create_task(resume_transitions(download_service.deezer_client))
    if settings.enable_playlist_acquisition_worker and settings.app_env != "test":
        worker = PlaylistAcquisitionWorker(download_service, settings.playlist_authorized_audio_manifest,
            automatic_sources=settings.playlist_audio_source_mode == "automatic")
        worker_task = asyncio.create_task(worker.run())
    if settings.enable_startup_recovery and worker is None and settings.app_env != "test":
        try:
            from app.api.routes.downloads import download_service
            download_service._recover_stale_jobs_on_startup()
        except Exception as e:
            logger.warning("Startup stale jobs recovery failed: %s", e)
    if settings.enable_cache_backfill and settings.app_env != "test":
        try:
            from app.api.routes.downloads import download_service
            download_service._backfill_global_cache()
        except Exception as e:
            logger.warning("Startup global cache backfill failed: %s", e)
    if settings.app_env != 'test':
        weekly_mix.stopping.clear()
        mix_task = asyncio.create_task(weekly_mix.run())
        artist_exploration.stopping.clear()
        exploration_task = asyncio.create_task(artist_exploration.run())
        audio_catalogue.stopping.clear()
        catalogue_task = asyncio.create_task(audio_catalogue.run())
        personal_audio_catalogue.stopping.clear()
        personal_catalogue_task=asyncio.create_task(personal_audio_catalogue.run())
    try:
        yield
    finally:
        try:
            if personal_catalogue_task is not None:
                personal_audio_catalogue.stopping.set()
                personal_catalogue_task.cancel()
                await asyncio.gather(personal_catalogue_task,return_exceptions=True)
            if catalogue_task is not None:
                audio_catalogue.stopping.set()
                catalogue_task.cancel()
                await asyncio.gather(catalogue_task, return_exceptions=True)
            if exploration_task is not None:
                artist_exploration.stopping.set()
                exploration_task.cancel()
                await asyncio.gather(exploration_task, return_exceptions=True)
            if mix_task is not None:
                weekly_mix.stopping.set()
                mix_task.cancel()
                await asyncio.gather(mix_task, return_exceptions=True)
            if metadata_task is not None:
                metadata_task.cancel()
                await asyncio.gather(metadata_task, return_exceptions=True)
            if worker is not None:
                worker.stopping.set()
                await worker_task
        finally:
            await download_service.shutdown()


app = FastAPI(
    title=settings.app_name,
    debug=settings.app_debug,
    lifespan=lifespan,
)

# Configuration CORS pour le client Web (Kotlin/Wasm) et streaming partiel (HTTP 206)
allowed_origins = [
    origin.strip()
    for origin in settings.cors_allowed_origins.split(",")
    if origin.strip()
]

app.add_middleware(
    CORSMiddleware,
    allow_origins=allowed_origins,
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
    expose_headers=[
        "Content-Range",
        "Accept-Ranges",
        "Content-Length",
        "ETag",
        "Content-Type",
        "X-Aura-Upload-Warnings",
    ],
)

app.include_router(api_router)

