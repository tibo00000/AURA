import type {
  CloudTrack,
  HistoryItem,
  MixData,
  MixKind,
  MixKnownTrack,
  MixProfileRequest,
  MixSeed,
  MixTrack,
} from "../types";
import { normalizeIsrc } from "./isrc";

const DEEZER_ARTIST_PREFIX = "aura:artist:deezer:";

export function extractDeezerArtistId(artistId: string | null | undefined): string | null {
  if (!artistId) return null;
  const trimmed = artistId.trim();
  if (!trimmed.startsWith(DEEZER_ARTIST_PREFIX)) return null;
  const raw = trimmed.slice(DEEZER_ARTIST_PREFIX.length);
  return /^[1-9][0-9]{0,20}$/.test(raw) ? raw : null;
}

export function isMixReady(mix: MixData | null | undefined): boolean {
  if (!mix || mix.status !== "ready" || mix.tracks.length !== 30) {
    return false;
  }
  const uniqueIds = new Set(mix.tracks.map((t) => t.id));
  return uniqueIds.size === 30;
}

export function mixTrackToCloudTrack(
  track: MixTrack,
  existing?: CloudTrack | null,
): CloudTrack {
  return {
    id: track.id,
    title: track.title?.trim() || existing?.title || "Piste sans titre",
    artist_name: track.artist_name?.trim() || existing?.artist_name || "Artiste inconnu",
    album_title: track.album_title?.trim() || existing?.album_title || "Album inconnu",
    duration_ms: track.duration_ms ?? existing?.duration_ms ?? 0,
    size_bytes: existing?.size_bytes ?? null,
    mime_type: existing?.mime_type ?? null,
    cover_uri: track.cover_uri || existing?.cover_uri || null,
    artist_id: existing?.artist_id ?? null,
    album_id: existing?.album_id ?? null,
    updated_at: existing?.updated_at ?? null,
    is_liked: existing?.is_liked ?? false,
    artists: existing?.artists ?? [],
    isrc: normalizeIsrc(track.isrc) ?? existing?.isrc ?? null,
    library_visible: track.library_visible ?? existing?.library_visible ?? false,
  };
}

export function buildMixProfile(
  tracks: readonly CloudTrack[],
  history: readonly HistoryItem[],
  kind: MixKind,
): MixProfileRequest {
  const trackById = new Map<string, CloudTrack>();
  const visibleTracks: CloudTrack[] = [];

  for (const track of tracks) {
    trackById.set(track.id, track);
    if (track.library_visible !== false || track.is_liked) {
      visibleTracks.push(track);
    }
  }

  const seedMap = new Map<
    string,
    { name: string; deezerId: string | null; score: number }
  >();

  const bumpArtist = (
    nameRaw: string,
    artistId: string | null | undefined,
    weightDelta: number,
  ) => {
    const cleanName = nameRaw.trim().slice(0, 250);
    if (!cleanName || cleanName.toLowerCase() === "artiste inconnu") return;
    const deezerId = extractDeezerArtistId(artistId);
    const key = deezerId ? `deezer:${deezerId}` : `name:${cleanName.toLowerCase()}`;
    const existing = seedMap.get(key);
    if (existing) {
      existing.score += weightDelta;
      if (!existing.deezerId && deezerId) existing.deezerId = deezerId;
    } else {
      seedMap.set(key, { name: cleanName, deezerId, score: weightDelta });
    }
  };

  const creditTrackArtists = (track: CloudTrack, weightDelta: number) => {
    if (track.artists && track.artists.length > 0) {
      for (const credit of track.artists) {
        bumpArtist(credit.name, credit.id, weightDelta);
      }
      return;
    }
    bumpArtist(track.artist_name, track.artist_id, weightDelta);
  };

  for (const track of visibleTracks) {
    if (track.is_liked) {
      creditTrackArtists(track, 3);
    }
  }

  for (const item of history.slice(0, 50)) {
    if (item.was_skipped) continue;
    const matched = trackById.get(item.track_id);
    if (matched) {
      creditTrackArtists(matched, 2);
    }
  }

  if (seedMap.size === 0) {
    for (const track of visibleTracks) {
      creditTrackArtists(track, 1);
    }
  }

  const rankedSeeds: MixSeed[] = Array.from(seedMap.values())
    .sort((a, b) => b.score - a.score || a.name.localeCompare(b.name))
    .slice(0, 20)
    .map((entry) => {
      const seed: MixSeed = { name: entry.name };
      if (entry.deezerId) seed.deezer_id = entry.deezerId;
      if (kind === "artist_exploration") seed.weight = entry.score;
      return seed;
    });

  const knownIds: string[] = [];
  const knownIdSet = new Set<string>();
  const knownTitles: string[] = [];
  const knownTitleSet = new Set<string>();
  const knownTracks: MixKnownTrack[] = [];

  for (const track of visibleTracks) {
    if (!knownIdSet.has(track.id)) {
      knownIdSet.add(track.id);
      knownIds.push(track.id);
      const isrc = normalizeIsrc(track.isrc);
      knownTracks.push({
        id: track.id,
        title: track.title.slice(0, 250),
        ...(isrc ? { isrc } : {}),
      });
    }
    const normTitle = track.title.trim().slice(0, 250);
    if (normTitle && !knownTitleSet.has(normTitle.toLowerCase())) {
      knownTitleSet.add(normTitle.toLowerCase());
      knownTitles.push(normTitle);
    }
  }

  return {
    artists: rankedSeeds,
    known_ids: knownIds,
    known_titles: knownTitles,
    known_tracks: knownTracks,
  };
}
