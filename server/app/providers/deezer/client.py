"""
Deezer HTTP client for direct API communication.

Handles HTTP requests, error handling, and response parsing.
"""

from typing import Dict, Any, List, Optional
import httpx
import logging
import asyncio
import os
import re
from urllib.parse import urlsplit

from .exceptions import (
    DeezerNotFound,
    DeezerRateLimited,
    DeezerTimeout,
    DeezerNetworkError,
    DeezerProviderUnavailable,
    DeezerParseError,
)

logger = logging.getLogger(__name__)


class DeezerClient:
    """
    Async HTTP client for Deezer API.
    
    Handles:
    - HTTP requests with proper error handling
    - Rate limit detection and retryable errors
    - Response parsing and validation
    """

    def __init__(self, base_url: str, timeout: int = 10, catalogue_cache=None):
        """
        Initialize Deezer client.
        
        Args:
            base_url: Deezer API base URL (e.g., https://api.deezer.com)
            timeout: Request timeout in seconds
        """
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        if catalogue_cache is None and os.getenv('TESTING') != '1':
            from app.services.catalogue_cache import CatalogueCache
            catalogue_cache = CatalogueCache()
        self.catalogue_cache = catalogue_cache

    async def _remember(self, path, data):
        if self.catalogue_cache is None:
            return
        parts = urlsplit(path).path.strip('/').split('/')
        try:
            if len(parts) == 2 and parts[0] in ('track', 'album', 'artist'):
                await asyncio.to_thread(self.catalogue_cache.remember, parts[0], data, detail=True)
            elif isinstance(data.get('data'), list):
                kind = ('album' if parts[-1] in ('albums', 'album') else
                        'artist' if parts[-1] in ('related', 'artist') else 'track')
                album = {'id': parts[1]} if parts[0] == 'album' and len(parts) > 2 else None
                for item in data['data']:
                    await asyncio.to_thread(self.catalogue_cache.remember, kind, item, album=album)
        except (OSError, ValueError):
            logger.warning('Public catalogue metadata persistence deferred')

    async def catalogue_page(self, path, *, index=0, limit=100):
        if not re.fullmatch(r'/(?:artist/[1-9][0-9]{0,20}/(?:albums|related|radio)|album/[1-9][0-9]{0,20}/tracks)', path):
            raise ValueError('Unsupported catalogue collection')
        return await self._get(f'{self.base_url}{path}?index={max(0, index)}&limit={min(100, max(1, limit))}', path)

    async def search(
        self,
        query: str,
        resource_type: str = "track",
        limit: int = 100,
    ) -> Dict[str, Any]:
        """
        Search Deezer for tracks, artists, albums.
        
        Args:
            query: Search query string
            resource_type: Resource type to search (`track`, `artist`, or `album`)
            limit: Maximum results per type
            
        Returns:
            Parsed Deezer search response
            
        Raises:
            DeezerError subclasses
        """
        normalized_resource_type = resource_type.strip().lower()
        if normalized_resource_type not in {"track", "artist", "album"}:
            raise ValueError(f"Unsupported Deezer search resource type: {resource_type}")

        url = (
            f"{self.base_url}/search"
            if normalized_resource_type == "track"
            else f"{self.base_url}/search/{normalized_resource_type}"
        )
        params = {
            "q": query,
            "limit": limit,
            "strict": "off",
        }

        try:
            async with httpx.AsyncClient() as client:
                resp = await client.get(url, params=params, timeout=self.timeout)
                data = self._handle_response(resp)
                await self._remember(url, data)
                return data
        except httpx.TimeoutException as e:
            logger.warning(f"Deezer timeout for query '{query}'")
            raise DeezerTimeout(f"Deezer search timeout: {e}") from e
        except httpx.NetworkError as e:
            logger.warning(f"Deezer network error for query '{query}'")
            raise DeezerNetworkError(f"Deezer network error: {e}") from e

    async def get_artist(self, artist_id: str) -> Dict[str, Any]:
        """
        Get artist details from Deezer.
        
        Args:
            artist_id: Deezer artist ID
            
        Returns:
            Artist object
            
        Raises:
            DeezerError subclasses
        """
        url = f"{self.base_url}/artist/{artist_id}"
        return await self._get(url, f"artist {artist_id}")

    async def get_artist_top_tracks(
        self,
        artist_id: str,
        limit: int = 50,
    ) -> List[Dict[str, Any]]:
        """
        Get top tracks for artist from Deezer.
        
        Args:
            artist_id: Deezer artist ID
            limit: Maximum results
            
        Returns:
            List of track objects
            
        Raises:
            DeezerError subclasses
        """
        url = f"{self.base_url}/artist/{artist_id}/top"
        params = {"limit": limit}
        try:
            async with httpx.AsyncClient() as client:
                resp = await client.get(url, params=params, timeout=self.timeout)
                data = self._handle_response(resp)
                await self._remember(url, data)
                return data.get("data", [])
        except httpx.TimeoutException as e:
            raise DeezerTimeout(f"Deezer get top tracks timeout: {e}") from e
        except httpx.NetworkError as e:
            raise DeezerNetworkError(f"Deezer network error: {e}") from e

    async def get_artist_albums(
        self,
        artist_id: str,
        limit: int = 50,
    ) -> List[Dict[str, Any]]:
        """
        Get albums for artist from Deezer.

        Args:
            artist_id: Deezer artist ID
            limit: Maximum results

        Returns:
            List of album objects

        Raises:
            DeezerError subclasses
        """
        url = f"{self.base_url}/artist/{artist_id}/albums"
        params = {"limit": limit}
        try:
            async with httpx.AsyncClient() as client:
                resp = await client.get(url, params=params, timeout=self.timeout)
                data = self._handle_response(resp)
                await self._remember(url, data)
                return data.get("data", [])
        except httpx.TimeoutException as e:
            raise DeezerTimeout(f"Deezer get artist albums timeout: {e}") from e
        except httpx.NetworkError as e:
            raise DeezerNetworkError(f"Deezer network error: {e}") from e

    async def get_album(self, album_id: str) -> Dict[str, Any]:
        """
        Get album details from Deezer.
        
        Args:
            album_id: Deezer album ID
            
        Returns:
            Album object
            
        Raises:
            DeezerError subclasses
        """
        url = f"{self.base_url}/album/{album_id}"
        return await self._get(url, f"album {album_id}")

    async def get_album_tracks(
        self,
        album_id: str,
        limit: int = 100,
    ) -> List[Dict[str, Any]]:
        """Return the complete ordered tracklist; limit is the page size.

        Pagination stays on the configured provider origin. Never follow an
        arbitrary URL from a response, and never publish a silently partial album.
        """
        url = f"{self.base_url}/album/{album_id}/tracks"
        page_size = min(max(limit, 1), 100)
        tracks = []
        previous_page = None
        try:
            async with httpx.AsyncClient() as client:
                for _ in range(100):
                    resp = await client.get(url, params={"limit": page_size, "index": len(tracks)}, timeout=self.timeout)
                    data = self._handle_response(resp)
                    await self._remember(url, data)
                    page = data.get("data")
                    if not isinstance(page, list) or any(not isinstance(item, dict) for item in page):
                        raise DeezerProviderUnavailable("Invalid album tracklist")
                    if previous_page is not None and page == previous_page:
                        raise DeezerProviderUnavailable("Album pagination did not advance")
                    tracks.extend(page)
                    total = data.get("total")
                    if not data.get("next"):
                        if isinstance(total, int) and total > len(tracks):
                            raise DeezerProviderUnavailable("Incomplete album tracklist")
                        return tracks
                    if not page:
                        raise DeezerProviderUnavailable("Empty album page before completion")
                    previous_page = page
                raise DeezerProviderUnavailable("Album pagination limit exceeded")
        except httpx.TimeoutException as e:
            raise DeezerTimeout(f"Deezer get album tracks timeout: {e}") from e
        except httpx.NetworkError as e:
            raise DeezerNetworkError(f"Deezer network error: {e}") from e

    async def get_track(self, track_id: str) -> Dict[str, Any]:
        """
        Get track details from Deezer.
        
        Args:
            track_id: Deezer track ID
            
        Returns:
            Track object
            
        Raises:
            DeezerError subclasses
        """
        url = f"{self.base_url}/track/{track_id}"
        return await self._get(url, f"track {track_id}")

    async def _get(self, url: str, resource_label: str) -> Dict[str, Any]:
        """
        Helper method for GET requests.
        
        Args:
            url: Full URL to request
            resource_label: Label for logging/errors
            
        Returns:
            Parsed response
            
        Raises:
            DeezerError subclasses
        """
        try:
            async with httpx.AsyncClient() as client:
                resp = await client.get(url, timeout=self.timeout)
                data = self._handle_response(resp)
                await self._remember(url, data)
                return data
        except httpx.TimeoutException as e:
            logger.warning(f"Deezer timeout for {resource_label}")
            raise DeezerTimeout(f"Deezer {resource_label} timeout: {e}") from e
        except httpx.NetworkError as e:
            logger.warning(f"Deezer network error for {resource_label}")
            raise DeezerNetworkError(f"Deezer network error: {e}") from e

    def _handle_response(self, response: httpx.Response) -> Dict[str, Any]:
        """
        Handle HTTP response from Deezer API.
        
        Args:
            response: httpx.Response object
            
        Returns:
            Parsed JSON response
            
        Raises:
            DeezerError subclasses
        """
        if response.status_code == 404:
            raise DeezerNotFound("Resource not found on Deezer")
        elif response.status_code == 429:
            logger.warning("Deezer rate limit exceeded")
            raise DeezerRateLimited("Deezer rate limit exceeded")
        elif response.status_code >= 500:
            logger.error(f"Deezer server error: {response.status_code}")
            raise DeezerProviderUnavailable(f"Deezer server error: {response.status_code}")
        elif response.status_code >= 400:
            logger.error(f"Deezer client error: {response.status_code}")
            raise DeezerProviderUnavailable(f"Deezer client error: {response.status_code}")

        try:
            return response.json()
        except Exception as e:
            logger.error(f"Deezer response parse error: {e}")
            raise DeezerParseError(f"Failed to parse Deezer response: {e}") from e
