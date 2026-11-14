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
  updated_at: string | null;
  is_liked: boolean;
}

export interface PlaylistItem {
  id: string;
  playlist_id: string;
  track_id: string;
  position: number;
  added_at: string;
  added_from_context_type: string | null;
  added_from_context_id: string | null;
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
}

export interface DesktopPreferences {
  volume: number;
  muted: boolean;
}

export interface LibraryBootstrap {
  tracks: CloudTrack[];
  playlists: Playlist[];
  liked_track_ids: string[];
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
}

export interface ArtistSummary {
  id: string;
  name: string;
  image_uri: string | null;
}

export interface AlbumSummary {
  id: string;
  title: string;
  display_artist_name: string | null;
  cover_uri: string | null;
  artist_id: string | null;
  release_year: number | null;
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

export type DesktopNavTab =
  | "home"
  | "library"
  | "search"
  | "favorites"
  | "settings";
