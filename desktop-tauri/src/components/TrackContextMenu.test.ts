import { describe, expect, it } from "vitest";
import type { CloudTrack, TrackSummary } from "../types";
import { buildTrackMenuModel, computeTrackMenuContext } from "./TrackContextMenu";

const sampleTrack: CloudTrack = {
  id: "trk_1",
  title: "Midnight Telemetry",
  artist_name: "Kaelen Vance",
  album_title: "Neon Horizon",
  duration_ms: 212_000,
  size_bytes: 5_000_000,
  mime_type: "audio/mpeg",
  cover_uri: null,
  artist_id: "aura:artist:deezer:101",
  album_id: "aura:album:deezer:201",
  uploaded_at: null,
  updated_at: null,
  is_liked: false,
  artists: [{ id: "aura:artist:deezer:101", name: "Kaelen Vance" }],
  isrc: "FR9W12600001",
  library_visible: true,
};

const sampleSummary: TrackSummary = {
  id: "aura:track:deezer:999",
  title: "Catalog Track",
  display_artist_name: "Bekar",
  display_album_title: "Mirasierra",
  duration_ms: 195_000,
  cover_uri: null,
  artist_id: "aura:artist:deezer:123",
  album_id: "aura:album:deezer:789",
  is_explicit: false,
  is_liked: false,
  is_available_in_cloud: false,
};

describe("TrackContextMenu adaptive model", () => {
  it("shows full Level 1 + Level 2 actions in a generic library context", () => {
    const ctx = computeTrackMenuContext(sampleTrack, { inCloud: true });
    const model = buildTrackMenuModel(ctx);
    expect(model.level1).toEqual([
      "enqueue_next",
      "add_to_playlist",
      "view_artist",
      "view_album",
    ]);
    expect(model.level2).toEqual([
      "edit_metadata",
      "reassign_audio",
      "delete_from_cloud",
    ]);
    expect(model.hasAdvanced).toBe(true);
  });

  it("includes remove_from_playlist when inside a playlist context", () => {
    const ctx = computeTrackMenuContext(sampleTrack, {
      inCloud: true,
      playlistId: "pl_123",
    });
    const model = buildTrackMenuModel(ctx);
    expect(model.level2).toContain("remove_from_playlist");
  });

  it("hides view_artist on that artist page and hides view_album on that album page", () => {
    const artistCtx = computeTrackMenuContext(sampleTrack, {
      inCloud: true,
      currentArtistKey: "aura:artist:deezer:101",
    });
    expect(buildTrackMenuModel(artistCtx).level1).not.toContain("view_artist");
    expect(buildTrackMenuModel(artistCtx).level1).toContain("view_album");

    const albumCtx = computeTrackMenuContext(sampleTrack, {
      inCloud: true,
      currentAlbumKey: "aura:album:deezer:201",
    });
    expect(buildTrackMenuModel(albumCtx).level1).not.toContain("view_album");
    expect(buildTrackMenuModel(albumCtx).level1).toContain("view_artist");
  });

  it("restricts mix context to music navigation and queue/playlist actions", () => {
    const ctx = computeTrackMenuContext(sampleTrack, {
      inCloud: true,
      isMixContext: true,
    });
    const model = buildTrackMenuModel(ctx);
    expect(model.level1).toEqual([
      "enqueue_next",
      "add_to_playlist",
      "view_artist",
      "view_album",
    ]);
    expect(model.level2).toEqual([]);
    expect(model.hasAdvanced).toBe(false);
  });

  it("exposes add_to_cloud and navigation for non-cloud online search tracks", () => {
    const nonCloudTrack: CloudTrack = {
      ...sampleTrack,
      id: sampleSummary.id,
      artist_name: "Bekar",
      album_title: "Mirasierra",
      artist_id: sampleSummary.artist_id,
      album_id: sampleSummary.album_id,
      artists: [],
    };
    const ctx = computeTrackMenuContext(nonCloudTrack, {
      inCloud: false,
      summary: sampleSummary,
      isDownloadRequested: false,
    });
    const model = buildTrackMenuModel(ctx);
    expect(model.level1).toEqual(["view_artist", "view_album"]);
    expect(model.level2).toEqual(["add_to_cloud"]);

    const requestedModel = buildTrackMenuModel(
      computeTrackMenuContext(nonCloudTrack, {
        inCloud: false,
        summary: sampleSummary,
        isDownloadRequested: true,
      }),
    );
    expect(requestedModel.level2).toEqual([]);
  });
});
