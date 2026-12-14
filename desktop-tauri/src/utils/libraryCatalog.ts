import type {
  CloudTrack,
  DerivedAlbum,
  DerivedArtist,
  DesktopRoute,
  HistoryItem,
  Playlist,
} from "../types";

const ARTWORK_PALETTES = [
  "linear-gradient(135deg, #3a1d0d 0%, #0c0907 100%)",
  "linear-gradient(135deg, #2b1910 0%, #0a0908 100%)",
  "linear-gradient(135deg, #26201c 0%, #0a0a0a 100%)",
  "linear-gradient(135deg, #42210e 0%, #0c0806 100%)",
  "linear-gradient(135deg, #2e1f16 0%, #0b0908 100%)",
  "linear-gradient(135deg, #211b18 0%, #090808 100%)",
  "linear-gradient(135deg, #382012 0%, #0b0806 100%)",
  "linear-gradient(135deg, #29211d 0%, #0a0909 100%)",
];

const HERO_TINTS = [
  "rgba(184, 76, 12, 0.42)",
  "rgba(156, 62, 10, 0.40)",
  "rgba(208, 86, 14, 0.36)",
  "rgba(136, 54, 12, 0.42)",
  "rgba(168, 70, 16, 0.38)",
];

function hashString(input: string): number {
  let h = 2166136261;
  for (let i = 0; i < input.length; i += 1) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

export function getDeterministicPalette(seed: string): string {
  return ARTWORK_PALETTES[hashString(seed || "aura") % ARTWORK_PALETTES.length];
}

export function getHeroTint(seed: string): string {
  return HERO_TINTS[hashString(seed || "aura") % HERO_TINTS.length];
}

export function getMonogram(label: string): string {
  const words = label
    .trim()
    .split(/[\s'’\-_.,:;!?()[\]]+/)
    .map((w) => w.replace(/[^\p{L}\p{N}]/gu, ""))
    .filter(Boolean);
  if (words.length === 0) return "AU";
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase();
  return `${words[0][0] ?? ""}${words[1][0] ?? ""}`.toUpperCase();
}

export function formatTrackCount(count: number): string {
  return `${count} ${count <= 1 ? "titre" : "titres"}`;
}

export function buildDerivedCatalog(tracks: CloudTrack[]): {
  albums: DerivedAlbum[];
  artists: DerivedArtist[];
  trackById: Map<string, CloudTrack>;
} {
  const trackById = new Map<string, CloudTrack>();
  const albumMap = new Map<string, DerivedAlbum>();
  const artistMap = new Map<string, DerivedArtist>();
  const artistTrackIds = new Map<string, Set<string>>();

  const registerArtistTrack = (
    artistKey: string,
    artistId: string | null,
    artistName: string,
    pictureUri: string | null,
    track: CloudTrack,
  ) => {
    const existingArtist = artistMap.get(artistKey);
    const seen = artistTrackIds.get(artistKey) ?? new Set<string>();
    if (existingArtist) {
      if (!seen.has(track.id)) {
        seen.add(track.id);
        existingArtist.tracks.push(track);
      }
      if (!existingArtist.coverUri && pictureUri) {
        existingArtist.coverUri = pictureUri;
      }
    } else {
      seen.add(track.id);
      artistTrackIds.set(artistKey, seen);
      artistMap.set(artistKey, {
        key: artistKey,
        id: artistId,
        name: artistName,
        coverUri: pictureUri,
        tracks: [track],
      });
    }
  };

  for (const track of tracks) {
    // All synced tracks (including library_visible: false) remain playable by ID in playlists/mixes.
    trackById.set(track.id, track);

    if (track.library_visible === false) {
      continue;
    }

    if (track.artists && track.artists.length > 0) {
      for (const credit of track.artists) {
        const creditName = credit.name.trim() || "Artiste inconnu";
        const creditKey = credit.id || `artist::${creditName.toLowerCase()}`;
        registerArtistTrack(
          creditKey,
          credit.id || null,
          creditName,
          credit.picture_uri || track.cover_uri,
          track,
        );
      }
    } else {
      const artistTitle = track.artist_name.trim() || "Artiste inconnu";
      const artistKey = track.artist_id || `artist::${artistTitle.toLowerCase()}`;
      registerArtistTrack(
        artistKey,
        track.artist_id,
        artistTitle,
        track.cover_uri,
        track,
      );
    }

    const albumArtist = track.artists?.[0]?.name?.trim() || track.artist_name.trim() || "Artiste inconnu";
    const albumTitle = track.album_title.trim() || "Album inconnu";
    const albumKey =
      track.album_id || `album::${albumTitle.toLowerCase()}::${albumArtist.toLowerCase()}`;
    const existingAlbum = albumMap.get(albumKey);
    if (existingAlbum) {
      existingAlbum.tracks.push(track);
      if (!existingAlbum.coverUri && track.cover_uri) {
        existingAlbum.coverUri = track.cover_uri;
      }
    } else {
      albumMap.set(albumKey, {
        key: albumKey,
        id: track.album_id,
        title: albumTitle,
        artistName: albumArtist,
        artistId: track.artists?.[0]?.id ?? track.artist_id,
        coverUri: track.cover_uri,
        tracks: [track],
      });
    }
  }

  return {
    albums: Array.from(albumMap.values()),
    artists: Array.from(artistMap.values()),
    trackById,
  };
}

export interface ResolvedPlaylistEntry {
  itemId: string;
  track: CloudTrack;
  addedAt: string;
}

export function resolvePlaylistEntries(
  playlist: Playlist,
  trackById: Map<string, CloudTrack>,
): ResolvedPlaylistEntry[] {
  const byItemMap = playlist.last_refresh?.source_added_at_by_item;
  const entries: ResolvedPlaylistEntry[] = [];
  for (const item of [...playlist.items].sort((a, b) => a.position - b.position)) {
    const track = trackById.get(item.track_id);
    if (!track) continue;
    const addedAt =
      item.source_metadata?.source_added_at ||
      (byItemMap ? byItemMap[item.id] : undefined) ||
      item.added_at;
    entries.push({
      itemId: item.id,
      track,
      addedAt,
    });
  }
  return entries;
}

export function resolvePlaylistTracks(
  playlist: Playlist,
  trackById: Map<string, CloudTrack>,
): CloudTrack[] {
  return resolvePlaylistEntries(playlist, trackById).map((e) => e.track);
}

export function resolveSnapshotContextTracks(
  tracks: CloudTrack[],
  playlists: Playlist[],
  contextType: string | null,
  contextId: string | null,
): CloudTrack[] {
  if (contextType === "PLAYLIST" && contextId) {
    const playlist = playlists.find((p) => p.id === contextId);
    if (playlist) {
      const { trackById } = buildDerivedCatalog(tracks);
      const plTracks = resolvePlaylistTracks(playlist, trackById);
      if (plTracks.length > 0) return plTracks;
    }
  }
  if (contextType === "FAVORITES") {
    const favs = tracks.filter((t) => t.is_liked);
    if (favs.length > 0) return favs;
  }
  if (contextType === "ALBUM" && contextId) {
    const { albums } = buildDerivedCatalog(tracks);
    const alb = albums.find((a) => a.key === contextId || a.id === contextId);
    if (alb && alb.tracks.length > 0) return alb.tracks;
  }
  if (contextType === "ARTIST" && contextId) {
    const { artists } = buildDerivedCatalog(tracks);
    const art = artists.find((a) => a.key === contextId || a.id === contextId);
    if (art && art.tracks.length > 0) return art.tracks;
  }
  return tracks.filter((t) => t.library_visible !== false);
}

export function sortByStrictAddedDesc(tracks: readonly CloudTrack[]): CloudTrack[] {
  return [...tracks].sort((a, b) => {
    const ta = Date.parse(a.uploaded_at ?? "");
    const tb = Date.parse(b.uploaded_at ?? "");
    const va = Number.isNaN(ta) ? -1 : ta;
    const vb = Number.isNaN(tb) ? -1 : tb;
    if (vb !== va) return vb - va;
    return a.title.localeCompare(b.title);
  });
}

export function formatCollectionDuration(tracks: readonly CloudTrack[]): string {
  const totalSec = Math.floor(
    tracks.reduce((sum, t) => sum + Math.max(0, t.duration_ms || 0), 0) / 1000,
  );
  const hours = Math.floor(totalSec / 3600);
  const minutes = Math.floor((totalSec % 3600) / 60);
  if (hours > 0) {
    return `${hours} h ${minutes} min`;
  }
  return `${Math.max(1, minutes)} min`;
}

export function formatAddedDate(isoDate: string | null | undefined): string {
  if (!isoDate) return "—";
  const parsed = Date.parse(isoDate);
  if (Number.isNaN(parsed)) return "—";
  const diffDays = Math.floor((Date.now() - parsed) / 86_400_000);
  if (diffDays === 0) return "Aujourd'hui";
  if (diffDays === 1) return "Hier";
  if (diffDays > 1 && diffDays < 7) return `Il y a ${diffDays} j`;
  return new Intl.DateTimeFormat("fr-FR", {
    day: "2-digit",
    month: "short",
  }).format(new Date(parsed));
}

import type { StoredListeningContext } from "./recentContexts";

export interface RecentListeningContext {
  key: string;
  kind: "favorites" | "playlist" | "album" | "artist";
  title: string;
  subtitle: string;
  route: DesktopRoute;
  playTracks: CloudTrack[];
  contextType: string;
  contextId: string | null;
  coverUri?: string | null;
}

export function buildRecentListeningContexts(params: {
  history: readonly HistoryItem[];
  localContexts?: readonly StoredListeningContext[];
  tracks: readonly CloudTrack[];
  playlists: readonly Playlist[];
  albums: readonly DerivedAlbum[];
  artists: readonly DerivedArtist[];
  trackById: Map<string, CloudTrack>;
  activeContextType?: string | null;
  activeContextId?: string | null;
  limit?: number;
}): RecentListeningContext[] {
  const {
    history,
    localContexts = [],
    tracks,
    playlists,
    albums,
    artists,
    trackById,
    activeContextType,
    activeContextId,
    limit = 12,
  } = params;

  const likedTracks = tracks.filter((t) => t.is_liked);
  const result: RecentListeningContext[] = [];
  const seenKeys = new Set<string>();

  const pushUnique = (ctx: RecentListeningContext | null) => {
    if (!ctx || seenKeys.has(ctx.key) || result.length >= limit) return;
    seenKeys.add(ctx.key);
    result.push(ctx);
  };

  const makeFavorites = (): RecentListeningContext => ({
    key: "favorites",
    kind: "favorites",
    title: "Titres likés",
    subtitle: `Favoris • ${formatTrackCount(likedTracks.length)}`,
    route: { kind: "favorites" },
    playTracks: likedTracks,
    contextType: "FAVORITES",
    contextId: null,
  });

  const makePlaylist = (pl: Playlist): RecentListeningContext => {
    const plTracks = resolvePlaylistTracks(pl, trackById);
    return {
      key: `pl-${pl.id}`,
      kind: "playlist",
      title: pl.name,
      subtitle: `Playlist • ${formatTrackCount(plTracks.length)}`,
      route: { kind: "playlist", playlistId: pl.id },
      playTracks: plTracks,
      contextType: "PLAYLIST",
      contextId: pl.id,
      coverUri: pl.cover_uri,
    };
  };

  const makeAlbum = (alb: DerivedAlbum): RecentListeningContext => ({
    key: `alb-${alb.key}`,
    kind: "album",
    title: alb.title,
    subtitle: `Album • ${alb.artistName}`,
    route: {
      kind: "album",
      albumKey: alb.key,
      albumTitle: alb.title,
      artistName: alb.artistName,
      coverUri: alb.coverUri,
    },
    playTracks: alb.tracks,
    contextType: "ALBUM",
    contextId: alb.key,
    coverUri: alb.coverUri,
  });

  const makeArtist = (art: DerivedArtist): RecentListeningContext => ({
    key: `art-${art.key}`,
    kind: "artist",
    title: art.name,
    subtitle: `Artiste • ${formatTrackCount(art.tracks.length)}`,
    route: {
      kind: "artist",
      artistKey: art.key,
      artistName: art.name,
      coverUri: art.coverUri,
    },
    playTracks: art.tracks,
    contextType: "ARTIST",
    contextId: art.key,
    coverUri: art.coverUri,
  });

  const resolveFromContextRef = (
    rawType?: string | null,
    rawId?: string | null,
  ): RecentListeningContext | null => {
    const normType = (rawType ?? "").trim().toUpperCase();
    const trimmedId = rawId?.trim() || null;

    if (normType === "FAVORITES" || normType === "LIKED" || normType === "LIKED_TRACKS") {
      return makeFavorites();
    }
    if (normType === "PLAYLIST" && trimmedId) {
      const pl = playlists.find((p) => p.id === trimmedId);
      if (pl) return makePlaylist(pl);
    }
    if (normType === "ALBUM" && trimmedId) {
      const alb = albums.find(
        (a) =>
          a.key === trimmedId ||
          a.id === trimmedId ||
          a.key.toLowerCase() === trimmedId.toLowerCase(),
      );
      if (alb) return makeAlbum(alb);
    }
    if (normType === "ARTIST" && trimmedId) {
      const art = artists.find(
        (a) =>
          a.key === trimmedId ||
          a.id === trimmedId ||
          a.key.toLowerCase() === trimmedId.toLowerCase(),
      );
      if (art) return makeArtist(art);
    }

    return null;
  };

  if (activeContextType) {
    pushUnique(resolveFromContextRef(activeContextType, activeContextId));
  }

  const timelineEvents = [
    ...localContexts.map((c) => ({
      contextType: c.contextType,
      contextId: c.contextId,
      playedAtMs: Date.parse(c.playedAt),
    })),
    ...history.map((h) => ({
      contextType: h.source_context_type ?? null,
      contextId: h.source_context_id ?? null,
      playedAtMs: Date.parse(h.played_at),
    })),
  ].sort((a, b) => {
    const va = Number.isNaN(a.playedAtMs) ? 0 : a.playedAtMs;
    const vb = Number.isNaN(b.playedAtMs) ? 0 : b.playedAtMs;
    return vb - va;
  });

  for (const event of timelineEvents) {
    if (result.length >= limit) break;
    pushUnique(resolveFromContextRef(event.contextType, event.contextId));
  }

  // Only when there is zero explicit context history yet, seed with Favorites & user Playlists (never unplayed albums/artists).
  if (result.length === 0) {
    if (likedTracks.length > 0) {
      pushUnique(makeFavorites());
    }
    for (const pl of playlists) {
      if (result.length >= limit) break;
      pushUnique(makePlaylist(pl));
    }
  }

  return result;
}
