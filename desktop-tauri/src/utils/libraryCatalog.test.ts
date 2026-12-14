import { describe, expect, it } from "vitest";
import type { CloudTrack, Playlist } from "../types";
import {
  buildDerivedCatalog,
  buildRecentListeningContexts,
  formatCollectionDuration,
  formatTrackCount,
  getMonogram,
  resolvePlaylistEntries,
  resolvePlaylistTracks,
  resolveSnapshotContextTracks,
  sortByStrictAddedDesc,
} from "./libraryCatalog";

function sampleTrack(overrides: Partial<CloudTrack>): CloudTrack {
  return {
    id: "t1",
    title: "Track One",
    artist_name: "Artist A",
    album_title: "Album A",
    duration_ms: 180_000,
    size_bytes: null,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: null,
    album_id: null,
    updated_at: null,
    is_liked: false,
    ...overrides,
  };
}

describe("libraryCatalog", () => {
  it("groups tracks into derived albums and artists accurately", () => {
    const tracks = [
      sampleTrack({ id: "t1", artist_id: "ar1", album_id: "al1", artist_name: "Bekar", album_title: "Mirasierra" }),
      sampleTrack({ id: "t2", artist_id: "ar1", album_id: "al1", artist_name: "Bekar", album_title: "Mirasierra" }),
      sampleTrack({ id: "t3", artist_id: "ar2", album_id: "al2", artist_name: "Werenoi", album_title: "Pyramide" }),
    ];

    const { albums, artists, trackById } = buildDerivedCatalog(tracks);
    expect(albums).toHaveLength(2);
    expect(albums[0].tracks).toHaveLength(2);
    expect(artists).toHaveLength(2);
    expect(trackById.get("t3")?.artist_name).toBe("Werenoi");
  });

  it("excludes library_visible=false tracks from albums/artists while keeping trackById playable", () => {
    const visible = sampleTrack({ id: "t-vis", artist_id: "ar1", album_id: "al1", library_visible: true });
    const hidden = sampleTrack({
      id: "t-hid",
      artist_id: "ar-hid",
      album_id: "al-hid",
      artist_name: "Hidden Artist",
      album_title: "Hidden Album",
      library_visible: false,
    });

    const { albums, artists, trackById } = buildDerivedCatalog([visible, hidden]);
    expect(trackById.has("t-hid")).toBe(true);
    expect(artists.map((a) => a.id)).toEqual(["ar1"]);
    expect(albums.map((a) => a.id)).toEqual(["al1"]);
  });

  it("indexes multi-artist credits without splitting comma-containing artist names", () => {
    const collab = sampleTrack({
      id: "t-collab",
      artist_name: "Tyler, The Creator, Kali Uchis",
      artists: [
        { id: "ar-tyler", name: "Tyler, The Creator", role: "primary" },
        { id: "ar-kali", name: "Kali Uchis", role: "featured" },
      ],
    });

    const { artists } = buildDerivedCatalog([collab]);
    expect(artists.map((a) => a.name)).toEqual(["Tyler, The Creator", "Kali Uchis"]);
    expect(artists[0].tracks).toHaveLength(1);
    expect(artists[1].tracks).toHaveLength(1);
  });

  it("resolves playlist items ordered by position with source_added_at precedence", () => {
    const t1 = sampleTrack({ id: "t1", duration_ms: 120_000 });
    const t2 = sampleTrack({ id: "t2", duration_ms: 240_000 });
    const { trackById } = buildDerivedCatalog([t1, t2]);
    const playlist: Playlist = {
      id: "pl1",
      user_id: "u1",
      name: "Mix",
      cover_uri: null,
      is_pinned: true,
      created_at: "",
      updated_at: "",
      last_refresh: {
        request_id: "req-1",
        source_revision: 2,
        completed_at: "2026-12-01T00:00:00Z",
        added_count: 1,
        excluded_count: 0,
        present_count: 2,
        source_added_at_by_item: {
          i2: "2024-06-15T12:00:00Z",
        },
      },
      items: [
        {
          id: "i2",
          playlist_id: "pl1",
          track_id: "t2",
          position: 1,
          added_at: "2026-11-01T00:00:00Z",
          added_from_context_type: null,
          added_from_context_id: null,
        },
        {
          id: "i0",
          playlist_id: "pl1",
          track_id: "missing",
          position: 2,
          added_at: "",
          added_from_context_type: null,
          added_from_context_id: null,
        },
        {
          id: "i1",
          playlist_id: "pl1",
          track_id: "t1",
          position: 0,
          added_at: "2026-11-01T00:00:00Z",
          added_from_context_type: null,
          added_from_context_id: null,
          source_metadata: {
            provider: "spotify",
            provider_id: "sp1",
            title: "Track One",
            artist: "Artist A",
            source_added_at: "2023-02-10T09:00:00Z",
          },
        },
      ],
    };

    const entries = resolvePlaylistEntries(playlist, trackById);
    expect(entries.map((e) => e.track.id)).toEqual(["t1", "t2"]);
    expect(entries.map((e) => e.addedAt)).toEqual([
      "2023-02-10T09:00:00Z",
      "2024-06-15T12:00:00Z",
    ]);

    const resolved = resolvePlaylistTracks(playlist, trackById);
    expect(resolved.map((t) => t.id)).toEqual(["t1", "t2"]);
    expect(formatCollectionDuration(resolved)).toBe("6 min");
    expect(getMonogram("Midnight Telemetry")).toBe("MT");
    expect(getMonogram("L'Occasion")).toBe("LO");
    expect(formatTrackCount(1)).toBe("1 titre");
    expect(formatTrackCount(5)).toBe("5 titres");

    const snapshotTracks = resolveSnapshotContextTracks(
      [t1, t2],
      [playlist],
      "PLAYLIST",
      "pl1",
    );
    expect(snapshotTracks.map((t) => t.id)).toEqual(["t1", "t2"]);
  });

  it("sorts strictly by uploaded_at descending and ignores newer updated_at edits", () => {
    const olderAddedButRecentlyEdited = sampleTrack({
      id: "t-old-added",
      title: "Older Added",
      uploaded_at: "2026-10-01T10:00:00Z",
      updated_at: "2026-12-13T10:00:00Z",
    });
    const newerAdded = sampleTrack({
      id: "t-new-added",
      title: "Newer Added",
      uploaded_at: "2026-12-01T10:00:00Z",
      updated_at: "2026-12-01T10:00:00Z",
    });
    const noUploadedAt = sampleTrack({
      id: "t-no-date",
      title: "No Added Date",
      uploaded_at: null,
      updated_at: "2026-12-13T12:00:00Z",
    });

    const sorted = sortByStrictAddedDesc([
      noUploadedAt,
      olderAddedButRecentlyEdited,
      newerAdded,
    ]);
    expect(sorted.map((t) => t.id)).toEqual([
      "t-new-added",
      "t-old-added",
      "t-no-date",
    ]);
  });

  it("builds recent listening contexts strictly from explicit listening contexts without album inference", () => {
    const t1 = sampleTrack({
      id: "t1",
      title: "Alpha",
      artist_name: "Artist One",
      artist_id: "art-1",
      album_title: "Album Alpha",
      album_id: "alb-1",
      is_liked: true,
    });
    const t2 = sampleTrack({
      id: "t2",
      title: "Beta",
      artist_name: "Artist Two",
      artist_id: "art-2",
      album_title: "Album Beta",
      album_id: "alb-2",
      is_liked: false,
    });
    const t3 = sampleTrack({
      id: "t3",
      title: "Gamma",
      artist_name: "Artist Three",
      artist_id: "art-3",
      album_title: "Album Gamma",
      album_id: "alb-3",
      is_liked: false,
    });
    const pl: Playlist = {
      id: "pl-1",
      user_id: "u1",
      name: "Night Mix",
      cover_uri: null,
      is_pinned: false,
      created_at: "2026-01-01T00:00:00Z",
      updated_at: "2026-01-01T00:00:00Z",
      items: [
        {
          id: "pi-1",
          playlist_id: "pl-1",
          track_id: "t1",
          position: 0,
          added_at: "2026-01-01T00:00:00Z",
          added_from_context_type: null,
          added_from_context_id: null,
        },
      ],
    };

    const { albums, artists, trackById } = buildDerivedCatalog([t1, t2, t3]);

    // Playing t2 from LIBRARY/SEARCH/HOME_RECENT or t1 from FAVORITES must NOT infer Album Alpha or Album Beta.
    const fromFavoritesAndGeneric = buildRecentListeningContexts({
      history: [
        {
          id: "h1",
          track_id: "t1",
          played_at: "2026-12-13T10:00:00Z",
          was_skipped: false,
          source_context_type: "FAVORITES",
          source_context_id: null,
        },
        {
          id: "h2",
          track_id: "t2",
          played_at: "2026-12-13T09:00:00Z",
          was_skipped: false,
          source_context_type: "LIBRARY",
          source_context_id: null,
        },
        {
          id: "h3",
          track_id: "t3",
          played_at: "2026-12-13T08:00:00Z",
          was_skipped: false,
          source_context_type: "SEARCH",
          source_context_id: null,
        },
      ],
      localContexts: [
        {
          contextType: "PLAYLIST",
          contextId: "pl-1",
          playedAt: "2026-12-13T11:00:00Z",
        },
      ],
      tracks: [t1, t2, t3],
      playlists: [pl],
      albums,
      artists,
      trackById,
      activeContextType: "FAVORITES",
      activeContextId: null,
    });

    expect(fromFavoritesAndGeneric.map((c) => c.key)).toEqual([
      "favorites",
      "pl-pl-1",
    ]);

    // Playing explicitly from an Album page DOES add that specific album.
    const withExplicitAlbum = buildRecentListeningContexts({
      history: [],
      localContexts: [
        {
          contextType: "ALBUM",
          contextId: "alb-2",
          playedAt: "2026-12-14T12:00:00Z",
        },
        {
          contextType: "FAVORITES",
          contextId: null,
          playedAt: "2026-12-14T11:00:00Z",
        },
      ],
      tracks: [t1, t2, t3],
      playlists: [pl],
      albums,
      artists,
      trackById,
      activeContextType: "ALBUM",
      activeContextId: "alb-2",
    });

    expect(withExplicitAlbum.map((c) => c.key)).toEqual([
      "alb-alb-2",
      "favorites",
    ]);
    expect(new Set(withExplicitAlbum.map((c) => c.key)).size).toBe(
      withExplicitAlbum.length,
    );

    // Empty history seeds only Favorites + Playlists (never unplayed albums or artists).
    const emptySeed = buildRecentListeningContexts({
      history: [],
      localContexts: [],
      tracks: [t1, t2, t3],
      playlists: [pl],
      albums,
      artists,
      trackById,
    });
    expect(emptySeed.map((c) => c.key)).toEqual(["favorites", "pl-pl-1"]);
  });
});
