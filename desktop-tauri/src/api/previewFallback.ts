import type {
  AlbumDetailsResponse,
  AppConfigInput,
  AppVersionInfo,
  ArtistDetailsResponse,
  CacheStats,
  CloudTrack,
  DesktopPreferences,
  DownloadCreateResponse,
  DownloadTrackRequest,
  HealthStatus,
  HistoryItem,
  LibraryBootstrap,
  MixData,
  MixFeedbackData,
  MixKind,
  MixProcedureData,
  MixProfileRequest,
  MixTrack,
  PlaybackSnapshot,
  Playlist,
  PlaylistItem,
  PreparedStream,
  ProcessMemoryStats,
  PublicAppConfig,
  ReassignAudioInput,
  SearchResponseData,
  SessionStatus,
  UpdateCheckResult,
  UpdateTrackMetadataInput,
  YtmCandidate,
} from "../types";

const PREVIEW_TRACKS: CloudTrack[] = [
  {
    id: "trk_preview_1",
    title: "Midnight Telemetry",
    artist_name: "Kaelen Vance",
    album_title: "Neon Horizon",
    duration_ms: 212_000,
    size_bytes: 8_420_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:101",
    album_id: "aura:album:deezer:201",
    uploaded_at: "2026-11-15T18:20:00Z",
    updated_at: "2026-11-15T18:20:00Z",
    is_liked: true,
    isrc: "FR9W12600001",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:101", name: "Kaelen Vance", provider: "deezer", provider_id: "101", role: "primary" },
    ],
  },
  {
    id: "trk_preview_2",
    title: "Tout s'éteint",
    artist_name: "Bekar",
    album_title: "Plus fort que l'orage",
    duration_ms: 197_000,
    size_bytes: 7_880_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:102",
    album_id: "aura:album:deezer:202",
    uploaded_at: "2026-11-14T14:10:00Z",
    updated_at: "2026-11-14T14:10:00Z",
    is_liked: true,
    isrc: "FR9W12600002",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:102", name: "Bekar", provider: "deezer", provider_id: "102", role: "primary" },
    ],
  },
  {
    id: "trk_preview_3",
    title: "Pétunias",
    artist_name: "Werenoi",
    album_title: "Pyramide",
    duration_ms: 210_000,
    size_bytes: 8_310_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:103",
    album_id: "aura:album:deezer:203",
    uploaded_at: "2026-11-13T11:00:00Z",
    updated_at: "2026-11-13T11:00:00Z",
    is_liked: false,
    isrc: "FR9W12600003",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:103", name: "Werenoi", provider: "deezer", provider_id: "103", role: "primary" },
    ],
  },
  {
    id: "trk_preview_4",
    title: "Tu connais",
    artist_name: "Werenoi",
    album_title: "Pyramide",
    duration_ms: 169_000,
    size_bytes: 6_740_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:103",
    album_id: "aura:album:deezer:203",
    uploaded_at: "2026-11-12T10:30:00Z",
    updated_at: "2026-11-12T10:30:00Z",
    is_liked: false,
    isrc: "FR9W12600004",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:103", name: "Werenoi", provider: "deezer", provider_id: "103", role: "primary" },
    ],
  },
  {
    id: "trk_preview_5",
    title: "Chemin d'or",
    artist_name: "Werenoi",
    album_title: "Carré",
    duration_ms: 212_000,
    size_bytes: 8_490_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:103",
    album_id: "aura:album:deezer:204",
    uploaded_at: "2026-11-10T09:15:00Z",
    updated_at: "2026-12-10T09:15:00Z",
    is_liked: true,
    isrc: "FR9W12600005",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:103", name: "Werenoi", provider: "deezer", provider_id: "103", role: "primary" },
    ],
  },
  {
    id: "trk_preview_6",
    title: "L'Occasion",
    artist_name: "Josman",
    album_title: "11:11",
    duration_ms: 184_000,
    size_bytes: 7_360_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:104",
    album_id: "aura:album:deezer:205",
    uploaded_at: "2026-11-08T21:40:00Z",
    updated_at: "2026-11-08T21:40:00Z",
    is_liked: false,
    isrc: "FR9W12600006",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:104", name: "Josman", provider: "deezer", provider_id: "104", role: "primary" },
    ],
  },
  {
    id: "trk_preview_7",
    title: "444 nuits",
    artist_name: "Népal",
    album_title: "Adios Bahamas",
    duration_ms: 227_000,
    size_bytes: 9_040_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:105",
    album_id: "aura:album:deezer:206",
    uploaded_at: "2026-11-04T19:00:00Z",
    updated_at: "2026-11-04T19:00:00Z",
    is_liked: true,
    isrc: "FR9W12600007",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:105", name: "Népal", provider: "deezer", provider_id: "105", role: "primary" },
    ],
  },
  {
    id: "trk_preview_8",
    title: "400 pas",
    artist_name: "Bekar, ZKR",
    album_title: "Mirasierra",
    duration_ms: 192_000,
    size_bytes: 7_620_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:102",
    album_id: "aura:album:deezer:207",
    uploaded_at: "2026-11-01T16:45:00Z",
    updated_at: "2026-12-12T16:45:00Z",
    is_liked: true,
    isrc: "FR9W12600008",
    library_visible: true,
    artists: [
      { id: "aura:artist:deezer:102", name: "Bekar", provider: "deezer", provider_id: "102", role: "primary" },
      { id: "aura:artist:deezer:106", name: "ZKR", provider: "deezer", provider_id: "106", role: "featured" },
    ],
  },
  {
    id: "trk_weekly_01",
    title: "Horizons lointains",
    artist_name: "Selena Shade",
    album_title: "Sillages",
    duration_ms: 204_000,
    size_bytes: 8_100_000,
    mime_type: "audio/mpeg",
    cover_uri: null,
    artist_id: "aura:artist:deezer:199",
    album_id: "aura:album:deezer:299",
    uploaded_at: "2026-12-08T06:00:00Z",
    updated_at: "2026-12-08T06:00:00Z",
    is_liked: false,
    isrc: "FR9W12600101",
    library_visible: false,
  },
];

const PREVIEW_PLAYLISTS: Playlist[] = [
  {
    id: "pl_2026",
    user_id: "usr_preview",
    name: "2026",
    cover_uri: null,
    is_pinned: true,
    created_at: "2026-01-12T10:00:00Z",
    updated_at: "2026-11-15T18:20:00Z",
    items: [
      { id: "pi_1", playlist_id: "pl_2026", track_id: "trk_preview_1", position: 0, added_at: "2026-11-15T18:20:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_2", playlist_id: "pl_2026", track_id: "trk_preview_2", position: 1, added_at: "2026-11-14T14:10:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_3", playlist_id: "pl_2026", track_id: "trk_preview_5", position: 2, added_at: "2026-11-10T09:15:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_4", playlist_id: "pl_2026", track_id: "trk_preview_7", position: 3, added_at: "2026-11-04T19:00:00Z", added_from_context_type: null, added_from_context_id: null },
    ],
  },
  {
    id: "pl_night",
    user_id: "usr_preview",
    name: "Night Drive",
    cover_uri: null,
    is_pinned: true,
    created_at: "2026-03-04T20:00:00Z",
    updated_at: "2026-11-12T22:00:00Z",
    items: [
      { id: "pi_5", playlist_id: "pl_night", track_id: "trk_preview_8", position: 0, added_at: "2026-11-12T22:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_6", playlist_id: "pl_night", track_id: "trk_preview_2", position: 1, added_at: "2026-11-11T21:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_7", playlist_id: "pl_night", track_id: "trk_preview_6", position: 2, added_at: "2026-11-08T21:40:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_8", playlist_id: "pl_night", track_id: "trk_preview_7", position: 3, added_at: "2026-11-04T19:00:00Z", added_from_context_type: null, added_from_context_id: null },
    ],
  },
  {
    id: "pl_synchro",
    user_id: "usr_preview",
    name: "test synchro",
    cover_uri: null,
    is_pinned: false,
    created_at: "2026-06-18T11:00:00Z",
    updated_at: "2026-11-15T18:20:00Z",
    items: [
      { id: "pi_9", playlist_id: "pl_synchro", track_id: "trk_preview_5", position: 0, added_at: "2026-11-15T18:20:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_10", playlist_id: "pl_synchro", track_id: "trk_preview_3", position: 1, added_at: "2026-11-13T11:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_11", playlist_id: "pl_synchro", track_id: "trk_preview_4", position: 2, added_at: "2026-11-12T10:30:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_12", playlist_id: "pl_synchro", track_id: "trk_preview_2", position: 3, added_at: "2026-11-11T10:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_13", playlist_id: "pl_synchro", track_id: "trk_preview_8", position: 4, added_at: "2026-11-01T16:45:00Z", added_from_context_type: null, added_from_context_id: null },
    ],
  },
  {
    id: "pl_focus",
    user_id: "usr_preview",
    name: "Focus Deep",
    cover_uri: null,
    is_pinned: false,
    created_at: "2026-09-01T09:00:00Z",
    updated_at: "2026-11-14T15:00:00Z",
    items: [
      { id: "pi_14", playlist_id: "pl_focus", track_id: "trk_preview_4", position: 0, added_at: "2026-11-14T15:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_15", playlist_id: "pl_focus", track_id: "trk_preview_7", position: 1, added_at: "2026-11-04T19:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_16", playlist_id: "pl_focus", track_id: "trk_preview_1", position: 2, added_at: "2026-11-02T11:00:00Z", added_from_context_type: null, added_from_context_id: null },
      { id: "pi_17", playlist_id: "pl_focus", track_id: "trk_preview_6", position: 3, added_at: "2026-10-30T14:00:00Z", added_from_context_type: null, added_from_context_id: null },
    ],
  },
];

function getQueryParam(name: string): string | null {
  if (typeof window === "undefined") return null;
  return new URLSearchParams(window.location.search).get(name);
}

function buildPreviewMixTracks(kind: MixKind): MixTrack[] {
  const artists = ["Bekar", "Werenoi", "Josman", "Népal", "Luidji", "Dinos"];
  const layers = ["A", "B", "C"];
  return Array.from({ length: 30 }, (_, idx) => {
    const num = idx + 1;
    const artist = artists[idx % artists.length];
    const layer = layers[idx % layers.length];
    const id = idx === 0 && kind === "weekly" ? "trk_weekly_01" : `trk_${kind}_${String(num).padStart(2, "0")}`;
    return {
      id,
      title:
        kind === "weekly"
          ? `Découverte ${num}`
          : `Exploration ${artist} #${num}`,
      artist_name: artist,
      album_title: kind === "weekly" ? `Session ${Math.ceil(num / 5)}` : `Catalogue ${artist}`,
      duration_ms: 175_000 + idx * 3_500,
      cover_uri: null,
      isrc: `FR9W126${String(100 + num).padStart(5, "0")}`,
      library_visible: false,
      feedback: 0,
      ...(kind === "artist_exploration"
        ? {
            layer,
            reason:
              layer === "A"
                ? `Nouveau titre de ${artist}`
                : layer === "B"
                  ? `Artiste proche de ${artist}`
                  : "Ouverture catalogue",
          }
        : {}),
    };
  });
}

function createInitialMixState(kind: MixKind): MixData {
  const preparing = getQueryParam("preview") === "mix-preparing";
  if (preparing) {
    return {
      kind: kind === "artist_exploration" ? "artist_exploration" : undefined,
      status: "preparing",
      ready_count: 14,
      total: 30,
      week: "2026-W50",
      message: "Préparation des 30 découvertes en cours...",
      tracks: [],
      coverage:
        kind === "artist_exploration"
          ? [
              { id: "aura:artist:deezer:102", name: "Bekar", known: 12, total: 38, complete: true, fresh: true },
              { id: "aura:artist:deezer:103", name: "Werenoi", known: 9, total: 45, complete: false, fresh: true },
            ]
          : [],
      quotas: kind === "artist_exploration" ? { A: 7, B: 5, C: 2 } : {},
      target_quotas: kind === "artist_exploration" ? { A: 12, B: 12, C: 6 } : {},
    };
  }

  return {
    kind: kind === "artist_exploration" ? "artist_exploration" : undefined,
    status: "ready",
    ready_count: 30,
    total: 30,
    week: "2026-W50",
    message: null,
    tracks: buildPreviewMixTracks(kind),
    coverage:
      kind === "artist_exploration"
        ? [
            { id: "aura:artist:deezer:102", name: "Bekar", known: 12, total: 38, complete: true, fresh: true },
            { id: "aura:artist:deezer:103", name: "Werenoi", known: 15, total: 45, complete: true, fresh: true },
            { id: "aura:artist:deezer:104", name: "Josman", known: 8, total: 52, complete: true, fresh: true },
          ]
        : [],
    quotas: kind === "artist_exploration" ? { A: 12, B: 12, C: 6 } : {},
    target_quotas: kind === "artist_exploration" ? { A: 12, B: 12, C: 6 } : {},
  };
}

const previewState: {
  tracks: CloudTrack[];
  playlists: Playlist[];
  config: PublicAppConfig;
  preferences: DesktopPreferences;
  snapshot: PlaybackSnapshot;
  isAuthenticated: boolean;
  cache: CacheStats;
  mixes: Record<MixKind, MixData>;
} = {
  tracks: PREVIEW_TRACKS.map((t) => ({ ...t })),
  playlists: PREVIEW_PLAYLISTS,
  config: {
    api_base_url: "https://aura-prod.duckdns.org",
    supabase_url: "https://aura-project.supabase.co",
    has_supabase_anon_key: true,
    config_source: "vault.dpapi",
  },
  preferences: {
    volume: 0.74,
    muted: false,
  },
  snapshot: {
    current_track_id: "trk_preview_8",
    playback_context_type: "PLAYLIST",
    playback_context_id: "pl_night",
    playback_context_index: 0,
    position_ms: 30_000,
    shuffle_enabled: false,
    repeat_mode: "NONE",
    updated_at: "2026-11-17T20:00:00Z",
  },
  isAuthenticated: getQueryParam("preview") !== "loggedout",
  cache: {
    file_count: 12,
    total_bytes: 88_394_956,
    max_bytes: 262_144_000,
  },
  mixes: {
    weekly: createInitialMixState("weekly"),
    artist_exploration: createInitialMixState("artist_exploration"),
  },
};

const SILENT_WAV_DATA_URI =
  "data:audio/wav;base64,UklGRigAAABXQVZFZm10IBIAAAABAAEARKwAAIhYAQACABAAAABkYXRhAgAAAAEA";

export const previewBridge = {
  getAppConfig: async (): Promise<PublicAppConfig> => ({ ...previewState.config }),
  saveAppConfig: async (input: AppConfigInput): Promise<PublicAppConfig> => {
    previewState.config = {
      ...previewState.config,
      api_base_url: input.api_base_url,
      supabase_url: input.supabase_url,
      has_supabase_anon_key:
        Boolean(input.supabase_anon_key) || previewState.config.has_supabase_anon_key,
    };
    return { ...previewState.config };
  },
  getSessionStatus: async (): Promise<SessionStatus> => ({
    is_authenticated: previewState.isAuthenticated,
    user_id: previewState.isAuthenticated ? "usr_preview" : null,
    email: previewState.isAuthenticated ? "thiba@aura-cloud.app" : null,
    expires_at_epoch_s: previewState.isAuthenticated ? 1_900_000_000 : null,
    auth_reason: previewState.isAuthenticated ? null : "Session non ouverte",
  }),
  checkServerHealth: async (): Promise<HealthStatus> => {
    const offline = getQueryParam("preview") === "offline";
    if (offline) {
      return {
        ok: false,
        service: "aura-backend",
        server_time: null,
        latency_ms: 0,
        message: "Pas de connexion au Cloud — impossible de joindre /health.",
      };
    }
    return {
      ok: true,
      service: "aura-backend",
      server_time: new Date().toISOString(),
      latency_ms: 18,
      message: "OK",
    };
  },
  loginWithPassword: async (email: string): Promise<SessionStatus> => {
    previewState.isAuthenticated = true;
    return {
      is_authenticated: true,
      user_id: "usr_preview",
      email,
      expires_at_epoch_s: 1_900_000_000,
      auth_reason: null,
    };
  },
  logout: async (): Promise<void> => {
    previewState.isAuthenticated = false;
  },
  bootstrapLibrary: async (): Promise<LibraryBootstrap> => {
    if (getQueryParam("previewLoading") === "1") {
      return new Promise<LibraryBootstrap>(() => {});
    }
    return {
      tracks: previewState.tracks.map((t) => ({ ...t })),
      playlists: previewState.playlists,
      liked_track_ids: previewState.tracks.filter((t) => t.is_liked).map((t) => t.id),
      liked_at_by_track_id: {
        trk_preview_1: "2026-11-16T18:20:00Z",
        trk_preview_2: "2026-11-15T14:10:00Z",
        trk_preview_5: "2026-11-12T09:15:00Z",
        trk_preview_7: "2026-11-06T19:00:00Z",
        trk_preview_8: "2026-11-02T16:45:00Z",
      },
      snapshot: previewState.snapshot,
      preferences: previewState.preferences,
      fetched_at_epoch_s: Math.floor(Date.now() / 1000),
    };
  },
  searchOnline: async (query: string): Promise<SearchResponseData> => {
    const q = query.trim().toLowerCase();
    const matches = previewState.tracks
      .filter((t) => t.library_visible !== false)
      .filter((t) =>
        `${t.title} ${t.artist_name} ${t.album_title}`.toLowerCase().includes(q),
      );
    const artistMap = new Map<string, { id: string; name: string; picture_uri: string | null }>();
    const albumMap = new Map<
      string,
      {
        id: string;
        title: string;
        primary_artist_name: string | null;
        cover_uri: string | null;
        artist_id: string | null;
        release_date: string | null;
        track_count: number | null;
        release_type: string | null;
      }
    >();

    for (const t of matches) {
      if (t.artist_id && !artistMap.has(t.artist_id)) {
        artistMap.set(t.artist_id, {
          id: t.artist_id,
          name: t.artist_name,
          picture_uri: t.cover_uri,
        });
      }
      if (t.album_id && !albumMap.has(t.album_id)) {
        albumMap.set(t.album_id, {
          id: t.album_id,
          title: t.album_title,
          primary_artist_name: t.artist_name,
          cover_uri: t.cover_uri,
          artist_id: t.artist_id,
          release_date: "2024-05-10",
          track_count: 12,
          release_type: "album",
        });
      }
    }

    return {
      query,
      best_match:
        artistMap.size > 0
          ? { kind: "artist", item: Array.from(artistMap.values())[0] }
          : matches.length > 0
            ? { kind: "track", item: { id: matches[0].id, title: matches[0].title } }
            : null,
      tracks: [
        ...matches.map((t) => ({
          id: t.id,
          title: t.title,
          display_artist_name: t.artist_name,
          display_album_title: t.album_title,
          duration_ms: t.duration_ms,
          cover_uri: t.cover_uri,
          artist_id: t.artist_id,
          album_id: t.album_id,
          is_explicit: false,
          is_liked: t.is_liked,
          is_available_in_cloud: true,
          isrc: t.isrc ?? null,
          artists: t.artists ?? [],
        })),
        {
          id: "aura:track:deezer:999001",
          title: "Orbital Resonance (Live)",
          display_artist_name: "Dusk Theory",
          display_album_title: "Echoes from Orbit",
          duration_ms: 302_000,
          cover_uri: null,
          artist_id: "aura:artist:deezer:9990",
          album_id: "aura:album:deezer:9991",
          is_explicit: false,
          is_liked: false,
          is_available_in_cloud: false,
          isrc: "US1A29912345",
          artists: [{ id: "aura:artist:deezer:9990", name: "Dusk Theory", role: "primary" }],
        },
      ],
      artists: [
        ...Array.from(artistMap.values()),
        { id: "aura:artist:deezer:9990", name: "Dusk Theory", picture_uri: null },
      ],
      albums: [
        ...Array.from(albumMap.values()),
        {
          id: "aura:album:deezer:9991",
          title: "Echoes from Orbit",
          primary_artist_name: "Dusk Theory",
          cover_uri: null,
          artist_id: "aura:artist:deezer:9990",
          release_date: "2025-02-01",
          track_count: 10,
          release_type: "album",
        },
      ],
    };
  },
  setTrackLike: async (trackId: string, liked: boolean): Promise<void> => {
    const found = previewState.tracks.find((t) => t.id === trackId);
    if (found) found.is_liked = liked;
  },
  savePlaybackSnapshot: async (snapshot: PlaybackSnapshot): Promise<PlaybackSnapshot> => {
    previewState.snapshot = snapshot;
    return snapshot;
  },
  getPreferences: async (): Promise<DesktopPreferences> => ({ ...previewState.preferences }),
  savePreferences: async (
    preferences: DesktopPreferences,
  ): Promise<DesktopPreferences> => {
    previewState.preferences = { ...preferences };
    return { ...previewState.preferences };
  },
  prepareTrackStream: async (trackId: string): Promise<PreparedStream> => ({
    track_id: trackId,
    stream_url: SILENT_WAV_DATA_URI,
    ticket: "preview_ticket",
  }),
  getCacheStats: async (): Promise<CacheStats> => ({ ...previewState.cache }),
  clearStreamCache: async (): Promise<void> => {
    previewState.cache = { ...previewState.cache, file_count: 0, total_bytes: 0 };
  },
  getRuntimeStats: async (): Promise<ProcessMemoryStats> => ({
    stream_cache_bytes: previewState.cache.total_bytes,
    stream_cache_files: previewState.cache.file_count,
    active_tickets: 1,
  }),
  getDiscoveryMix: async (kind: MixKind): Promise<MixData> => {
    if (getQueryParam("previewLoading") === "1") {
      return new Promise<MixData>(() => {});
    }
    return {
      ...previewState.mixes[kind],
      tracks: previewState.mixes[kind].tracks.map((t) => ({ ...t })),
    };
  },
  registerDiscoveryMix: async (
    kind: MixKind,
    _profile: MixProfileRequest,
    force: boolean,
  ): Promise<MixData> => {
    if (force) {
      previewState.mixes[kind] = {
        ...previewState.mixes[kind],
        status: "ready",
        ready_count: 30,
        total: 30,
        tracks: buildPreviewMixTracks(kind),
      };
    }
    return {
      ...previewState.mixes[kind],
      tracks: previewState.mixes[kind].tracks.map((t) => ({ ...t })),
    };
  },
  getDiscoveryProcedure: async (kind: MixKind): Promise<MixProcedureData> => {
    const mix = previewState.mixes[kind];
    return {
      available: true,
      week: mix.week,
      status: mix.status,
      events: [
        {
          phase: "profile",
          title: "Graines retenues depuis vos favoris et écoutes",
          items: [
            { id: "aura:artist:deezer:102", title: "Bekar", reason: "Favoris récents" },
            { id: "aura:artist:deezer:103", title: "Werenoi", reason: "Écoutes fréquentes" },
          ],
        },
        {
          phase: "selection",
          title:
            kind === "artist_exploration"
              ? "Répartition couches A / B / C"
              : "Sélection des 30 découvertes hors bibliothèque",
          items: mix.tracks.slice(0, 6).map((t) => ({
            id: t.id,
            title: t.title,
            artist: t.artist_name,
            reason: t.reason ?? "Radios similaires",
          })),
        },
      ],
      selected: mix.tracks.map((t) => ({
        id: t.id,
        title: t.title,
        artist: t.artist_name,
        available: true,
      })),
    };
  },
  setDiscoveryFeedback: async (
    kind: MixKind,
    trackId: string,
    value: number,
  ): Promise<MixFeedbackData> => {
    const mix = previewState.mixes[kind];
    const target = mix.tracks.find((t) => t.id === trackId);
    if (target) {
      target.feedback = value;
      if (value === 1) {
        target.library_visible = true;
      }
    }
    return { eligible: Boolean(target), value };
  },
  addDiscoveryToLibrary: async (kind: MixKind, trackId: string): Promise<void> => {
    const mix = previewState.mixes[kind];
    const target = mix.tracks.find((t) => t.id === trackId);
    if (target) {
      target.library_visible = true;
    }
  },
  getArtistDetails: async (artistId: string): Promise<ArtistDetailsResponse> => ({
    id: artistId,
    name: artistId === "aura:artist:deezer:9990" ? "Dusk Theory" : "Bekar",
    picture_uri: null,
    summary: null,
    top_tracks: [
      {
        id: "aura:track:deezer:999001",
        title: "Orbital Resonance (Live)",
        display_artist_name: "Dusk Theory",
        display_album_title: "Echoes from Orbit",
        duration_ms: 302_000,
        cover_uri: null,
        artist_id: artistId,
        album_id: "aura:album:deezer:9991",
        is_explicit: false,
        is_liked: false,
        is_available_in_cloud: false,
        isrc: "US1A29912345",
      },
    ],
    albums: [
      {
        id: "aura:album:deezer:9991",
        title: "Echoes from Orbit",
        primary_artist_name: "Dusk Theory",
        cover_uri: null,
        artist_id: artistId,
        release_date: "2025-02-01",
        track_count: 10,
        release_type: "album",
      },
    ],
  }),
  getAlbumDetails: async (albumId: string): Promise<AlbumDetailsResponse> => ({
    id: albumId,
    title: albumId === "aura:album:deezer:9991" ? "Echoes from Orbit" : "Mirasierra",
    primary_artist_name: albumId === "aura:album:deezer:9991" ? "Dusk Theory" : "Bekar",
    cover_uri: null,
    release_date: "2025-02-01",
    track_count: 2,
    release_type: "album",
    tracks: [
      {
        id: "aura:track:deezer:999001",
        title: "Orbital Resonance (Live)",
        display_artist_name: "Dusk Theory",
        display_album_title: "Echoes from Orbit",
        duration_ms: 302_000,
        cover_uri: null,
        artist_id: "aura:artist:deezer:9990",
        album_id: albumId,
        is_explicit: false,
        is_liked: false,
        is_available_in_cloud: false,
        isrc: "US1A29912345",
      },
    ],
  }),
  requestTrackDownload: async (
    request: DownloadTrackRequest,
  ): Promise<DownloadCreateResponse> => ({
    job_id: `job_preview_${Date.now()}`,
    track_id: request.track_id,
    status: "queued",
  }),
  getListeningHistory: async (_limit: number): Promise<HistoryItem[]> => [
    {
      id: "hist_1",
      track_id: "trk_preview_8",
      played_at: "2026-12-12T20:00:00Z",
      completion_percent: 100,
      was_skipped: false,
      source_context_type: "PLAYLIST",
      source_context_id: "pl_night",
    },
    {
      id: "hist_2",
      track_id: "trk_preview_1",
      played_at: "2026-12-12T19:30:00Z",
      completion_percent: 96,
      was_skipped: false,
      source_context_type: "ALBUM",
      source_context_id: "aura:album:deezer:201",
    },
    {
      id: "hist_3",
      track_id: "trk_preview_2",
      played_at: "2026-12-12T18:55:00Z",
      completion_percent: 100,
      was_skipped: false,
      source_context_type: "FAVORITES",
      source_context_id: null,
    },
    {
      id: "hist_4",
      track_id: "trk_preview_3",
      played_at: "2026-12-12T18:10:00Z",
      completion_percent: 94,
      was_skipped: false,
      source_context_type: "PLAYLIST",
      source_context_id: "pl_2026",
    },
  ],
  checkAppUpdate: async (): Promise<UpdateCheckResult> => ({
    current_version_code: 1,
    current_version_name: "0.1.0",
    update_available: false,
    is_mandatory: false,
    latest: {
      version_code: 1,
      version_name: "0.1.0",
      download_url: "/app/updates/desktop/latest-setup.exe",
      sha256: "",
      release_notes: "Aucune mise à jour disponible en mode aperçu.",
      min_supported_version: 1,
    },
  }),
  downloadAndInstallUpdate: async (_update: AppVersionInfo): Promise<void> => {},
  uploadYoutubeCookies: async (_cookiesText: string): Promise<void> => {},
  addTrackToPlaylist: async (
    playlistId: string,
    trackId: string,
    position: number,
    contextType: string | null,
    contextId: string | null,
  ): Promise<PlaylistItem> => ({
    id: `pi_preview_${Date.now()}`,
    playlist_id: playlistId,
    track_id: trackId,
    position,
    added_at: new Date().toISOString(),
    added_from_context_type: contextType,
    added_from_context_id: contextId,
  }),
  removeTrackFromPlaylist: async (_playlistId: string, _trackId: string): Promise<void> => {},
  updateTrackMetadata: async (
    _trackId: string,
    _input: UpdateTrackMetadataInput,
  ): Promise<void> => {},
  deleteCloudTrack: async (_trackId: string): Promise<void> => {},
  getAudioCandidates: async (
    artist?: string | null,
    title?: string | null,
    query?: string | null,
    _limit?: number,
  ): Promise<YtmCandidate[]> => [
    {
      video_id: "ytm_preview_1",
      title: query || title || "Version originale (Audio)",
      artist: artist || "Kaelen Vance",
      album: "Neon Horizon",
      duration: "3:32",
      cover_uri: null,
    },
    {
      video_id: "ytm_preview_2",
      title: `${query || title || "Track"} (Acoustic Session)`,
      artist: artist || "Kaelen Vance",
      album: "Live Sessions",
      duration: "3:45",
      cover_uri: null,
    },
  ],
  reassignTrackAudio: async (input: ReassignAudioInput): Promise<DownloadCreateResponse> => ({
    job_id: `job_reassign_${Date.now()}`,
    track_id: input.track_id,
    status: "queued",
  }),
};
