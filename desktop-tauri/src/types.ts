export type ErrorKind =
  | "offline"
  | "server_unavailable"
  | "unauthorized"
  | "validation"
  | "stream"
  | "storage"
  | "unknown";

export interface AuraUiError {
  kind: ErrorKind;
  code: string;
  message: string;
  retryable: boolean;
}

export interface PublicAppConfig {
  api_base_url: string;
  supabase_url: string;
  has_supabase_anon_key: boolean;
  config_source: string;
}

export interface AppConfigInput {
  api_base_url: string;
  supabase_url: string;
  supabase_anon_key?: string | null;
}

export interface SessionStatus {
  is_authenticated: boolean;
  user_id: string | null;
  email: string | null;
  expires_at_epoch_s: number | null;
  auth_reason: string | null;
}

export interface HealthStatus {
  ok: boolean;
  service: string;
  server_time: string | null;
  latency_ms: number;
  message: string;
}

export interface ArtistCredit {
  id: string;
  name: string;
  provider?: string | null;
  provider_id?: string | null;
  role?: string;
  picture_uri?: string | null;
}

export interface CloudTrack {
  id: string;
  title: string;
  artist_name: string;
  album_title: string;
  duration_ms: number;
  size_bytes: number | null;
  mime_type: string | null;
  cover_uri: string | null;
  artist_id: string | null;
  album_id: string | null;
  uploaded_at?: string | null;
  updated_at: string | null;
  is_liked: boolean;
  artists?: ArtistCredit[];
  isrc?: string | null;
  library_visible?: boolean;
}

export interface PlaylistTrackMetadata {
  isrc?: string | null;
  provider: string;
  provider_id: string;
  title: string;
  artist: string;
  artists?: ArtistCredit[];
  album?: string | null;
  duration_ms?: number | null;
  cover_uri?: string | null;
  source_added_at?: string | null;
}

export interface PlaylistRefreshResult {
  request_id: string;
  source_revision: number;
  completed_at: string;
  added_count: number;
  excluded_count: number;
  present_count: number;
  source_added_at_by_item?: Record<string, string>;
  isrc_conflicts?: string[];
}

export interface PlaylistItem {
  id: string;
  playlist_id: string;
  track_id: string;
  position: number;
  added_at: string;
  added_from_context_type: string | null;
  added_from_context_id: string | null;
  source_metadata?: PlaylistTrackMetadata | null;
}

export interface Playlist {
  id: string;
  user_id: string;
  name: string;
  cover_uri: string | null;
  is_pinned: boolean;
  created_at: string;
  updated_at: string;
  items: PlaylistItem[];
  source_provider?: string | null;
  source_external_id?: string | null;
  source_revision?: number;
  last_refresh?: PlaylistRefreshResult | null;
}

export type RepeatMode = "NONE" | "ALL" | "ONE";

export interface PlaybackSnapshot {
  current_track_id: string | null;
  playback_context_type: string | null;
  playback_context_id: string | null;
  playback_context_index: number | null;
  position_ms: number;
  shuffle_enabled: boolean;
  repeat_mode: RepeatMode | string;
  updated_at?: string | null;
  playlist_occurrence_id?: string | null;
}

export interface DesktopPreferences {
  volume: number;
  muted: boolean;
}

export interface LibraryBootstrap {
  tracks: CloudTrack[];
  playlists: Playlist[];
  liked_track_ids: string[];
  liked_at_by_track_id?: Record<string, string>;
  snapshot: PlaybackSnapshot | null;
  preferences: DesktopPreferences;
  fetched_at_epoch_s: number;
}

export interface PreparedStream {
  track_id: string;
  stream_url: string;
  ticket: string;
}

export interface TrackSummary {
  id: string;
  title: string;
  display_artist_name: string | null;
  display_album_title: string | null;
  duration_ms: number | null;
  cover_uri: string | null;
  artist_id: string | null;
  album_id: string | null;
  is_explicit: boolean;
  is_liked: boolean;
  is_available_in_cloud: boolean;
  isrc?: string | null;
  artists?: ArtistCredit[];
}

export interface ArtistSummary {
  id: string;
  name: string;
  picture_uri?: string | null;
  image_uri?: string | null;
}

export interface AlbumSummary {
  id: string;
  title: string;
  primary_artist_name?: string | null;
  display_artist_name?: string | null;
  cover_uri: string | null;
  artist_id?: string | null;
  release_date?: string | null;
  track_count?: number | null;
  release_type?: string | null;
  release_year?: number | null;
}

export interface SearchResponseData {
  query: string;
  best_match: {
    kind: string;
    item: Record<string, unknown>;
  } | null;
  tracks: TrackSummary[];
  artists: ArtistSummary[];
  albums: AlbumSummary[];
}

export interface ArtistDetailsResponse {
  id: string;
  name: string;
  picture_uri?: string | null;
  summary?: string | null;
  top_tracks: TrackSummary[];
  albums: AlbumSummary[];
}

export interface AlbumDetailsResponse {
  id: string;
  title: string;
  primary_artist_name?: string | null;
  cover_uri?: string | null;
  release_date?: string | null;
  track_count?: number | null;
  release_type?: string | null;
  tracks: TrackSummary[];
}

export interface DownloadSourceHint {
  provider_name?: string | null;
  provider_track_id?: string | null;
  title?: string | null;
  artist_name?: string | null;
  album_title?: string | null;
  cover_uri?: string | null;
  isrc?: string | null;
  artists?: ArtistCredit[];
}

export interface DownloadTrackRequest {
  track_id: string;
  source_hint?: DownloadSourceHint | null;
}

export interface DownloadCreateResponse {
  job_id: string;
  track_id: string;
  status: string;
}

export interface HistoryItem {
  id: string;
  track_id: string;
  played_at: string;
  completion_percent?: number | null;
  was_skipped: boolean;
  source_context_type?: string | null;
  source_context_id?: string | null;
}

export type MixKind = "weekly" | "artist_exploration";

export interface MixSeed {
  name: string;
  deezer_id?: string | null;
  weight?: number | null;
}

export interface MixKnownTrack {
  id: string;
  title?: string | null;
  isrc?: string | null;
}

export interface MixProfileRequest {
  artists: MixSeed[];
  known_ids: string[];
  known_titles: string[];
  known_tracks: MixKnownTrack[];
}

export interface MixTrack {
  id: string;
  title: string | null;
  artist_name: string | null;
  album_title: string | null;
  duration_ms: number | null;
  cover_uri: string | null;
  isrc?: string | null;
  library_visible?: boolean | null;
  feedback: number;
  layer?: string | null;
  reason?: string | null;
}

export interface ArtistCoverage {
  id: string;
  name: string;
  known: number;
  total: number;
  complete: boolean;
  fresh: boolean;
  updated_at?: number | null;
}

export interface MixData {
  kind?: string | null;
  status: string;
  ready_count: number;
  total: number;
  week: string;
  message?: string | null;
  tracks: MixTrack[];
  coverage?: ArtistCoverage[];
  quotas?: Record<string, number>;
  target_quotas?: Record<string, number>;
}

export interface MixProcedureItem {
  id?: string | null;
  title?: string | null;
  artist?: string | null;
  reason?: string | null;
  available?: boolean | null;
}

export interface MixProcedureEvent {
  phase: string;
  title: string;
  items: MixProcedureItem[];
}

export interface MixProcedureData {
  available: boolean;
  week: string;
  status: string;
  events: MixProcedureEvent[];
  selected: MixProcedureItem[];
}

export interface MixFeedbackData {
  eligible: boolean;
  value: number;
}

export interface CacheStats {
  file_count: number;
  total_bytes: number;
  max_bytes: number;
}

export interface ProcessMemoryStats {
  stream_cache_bytes: number;
  stream_cache_files: number;
  active_tickets: number;
}

export interface AppVersionInfo {
  version_code: number;
  version_name: string;
  download_url: string;
  sha256: string;
  release_notes?: string | null;
  min_supported_version: number;
}

export interface UpdateCheckResult {
  current_version_code: number;
  current_version_name: string;
  update_available: boolean;
  is_mandatory: boolean;
  latest: AppVersionInfo | null;
}

export interface UpdateProgressEvent {
  downloaded_bytes: number;
  total_bytes: number | null;
  progress: number;
}

export interface YtmCandidate {
  video_id: string;
  title: string;
  artist: string;
  album?: string | null;
  duration?: string | null;
  cover_uri?: string | null;
}

export interface UpdateTrackMetadataInput {
  title: string;
  artist_name: string;
  album_title: string;
}

export interface ReassignAudioInput {
  track_id: string;
  video_id: string;
  source_hint?: DownloadSourceHint | null;
  reason?: string | null;
}

export type DesktopNavTab =
  | "home"
  | "library"
  | "search"
  | "favorites"
  | "settings";

export type DesktopRoute =
  | { kind: "home" }
  | { kind: "favorites" }
  | { kind: "library" }
  | { kind: "playlist"; playlistId: string }
  | {
      kind: "album";
      albumKey: string;
      albumTitle: string;
      artistName: string;
      coverUri?: string | null;
    }
  | {
      kind: "artist";
      artistKey: string;
      artistName: string;
      coverUri?: string | null;
    }
  | { kind: "mix"; mixKind: MixKind }
  | { kind: "mix-procedure"; mixKind: MixKind }
  | { kind: "search" }
  | { kind: "settings" };

export interface DerivedAlbum {
  key: string;
  id: string | null;
  title: string;
  artistName: string;
  artistId: string | null;
  coverUri: string | null;
  tracks: CloudTrack[];
}

export interface DerivedArtist {
  key: string;
  id: string | null;
  name: string;
  coverUri: string | null;
  tracks: CloudTrack[];
}

export type TrackSortField = "default" | "title" | "album" | "added" | "duration";
