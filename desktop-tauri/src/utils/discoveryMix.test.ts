import { describe, expect, it } from "vitest";
import type { CloudTrack, MixData } from "../types";
import {
  buildMixProfile,
  extractDeezerArtistId,
  isMixReady,
  mixTrackToCloudTrack,
} from "./discoveryMix";

function makeTrack(overrides: Partial<CloudTrack> = {}): CloudTrack {
  return {
    id: "trk-1",
    title: "400 pas",
    artist_name: "Bekar",
    album_title: "Mirasierra",
    duration_ms: 192000,
    size_bytes: 1024,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:12345",
    album_id: null,
    updated_at: null,
    is_liked: true,
    artists: [
      {
        id: "aura:artist:deezer:12345",
        name: "Bekar",
        provider: "deezer",
        provider_id: "12345",
        role: "primary",
      },
    ],
    isrc: "FR-9W1-26-00001",
    library_visible: true,
    ...overrides,
  };
}

describe("extractDeezerArtistId", () => {
  it("extracts valid numeric Deezer IDs only", () => {
    expect(extractDeezerArtistId("aura:artist:deezer:98765")).toBe("98765");
    expect(extractDeezerArtistId("aura:artist:spotify:abc")).toBeNull();
    expect(extractDeezerArtistId("aura:artist:deezer:0123")).toBeNull();
    expect(extractDeezerArtistId(null)).toBeNull();
  });
});

describe("buildMixProfile", () => {
  it("builds weighted seeds, preserves ISRCs in known_tracks, and excludes hidden unliked tracks", () => {
    const visible = makeTrack();
    const hidden = makeTrack({
      id: "trk-hidden",
      title: "Unaccepted Mix Track",
      artist_name: "Hidden Artist",
      artist_id: "aura:artist:deezer:999",
      artists: [],
      is_liked: false,
      library_visible: false,
      isrc: null,
    });

    const profile = buildMixProfile(
      [visible, hidden],
      [
        {
          id: "h-1",
          track_id: "trk-1",
          played_at: "2026-12-10T10:00:00Z",
          was_skipped: false,
        },
      ],
      "artist_exploration",
    );

    expect(profile.artists).toEqual([
      { name: "Bekar", deezer_id: "12345", weight: 5 },
    ]);
    expect(profile.known_ids).toEqual(["trk-1"]);
    expect(profile.known_tracks).toEqual([
      { id: "trk-1", title: "400 pas", isrc: "FR9W12600001" },
    ]);
  });
});

describe("isMixReady", () => {
  it("requires ready status and 30 unique tracks", () => {
    const tracks = Array.from({ length: 30 }, (_, idx) => ({
      id: `mix-${idx}`,
      title: `Track ${idx}`,
      artist_name: "Artist",
      album_title: "Album",
      duration_ms: 180000,
      cover_uri: null,
      feedback: 0,
    }));

    const ready: MixData = {
      status: "ready",
      ready_count: 30,
      total: 30,
      week: "2026-W50",
      tracks,
    };
    expect(isMixReady(ready)).toBe(true);
    expect(isMixReady({ ...ready, status: "preparing" })).toBe(false);
    expect(
      isMixReady({
        ...ready,
        tracks: [...tracks.slice(0, 29), { ...tracks[0] }],
      }),
    ).toBe(false);
  });

  it("maps MixTrack cleanly to CloudTrack", () => {
    const mapped = mixTrackToCloudTrack({
      id: "m-1",
      title: "Track",
      artist_name: "Artist",
      album_title: "Album",
      duration_ms: 200000,
      cover_uri: null,
      isrc: "fr-9w1-26-00001",
      library_visible: false,
      feedback: 0,
    });
    expect(mapped.isrc).toBe("FR9W12600001");
    expect(mapped.library_visible).toBe(false);
  });
});
