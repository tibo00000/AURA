use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum ErrorKind {
    Offline,
    ServerUnavailable,
    Unauthorized,
    Validation,
    Stream,
    Storage,
    Unknown,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AuraUiError {
    pub kind: ErrorKind,
    pub code: String,
    pub message: String,
    pub retryable: bool,
}

impl AuraUiError {
    pub fn new(
        kind: ErrorKind,
        code: impl Into<String>,
        message: impl Into<String>,
        retryable: bool,
    ) -> Self {
        Self {
            kind,
            code: code.into(),
            message: message.into(),
            retryable,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct AppConfigInput {
    pub api_base_url: String,
    pub supabase_url: String,
    pub supabase_anon_key: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PublicAppConfig {
    pub api_base_url: String,
    pub supabase_url: String,
    pub has_supabase_anon_key: bool,
    pub config_source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionStatus {
    pub is_authenticated: bool,
    pub user_id: Option<String>,
    pub email: Option<String>,
    pub expires_at_epoch_s: Option<u64>,
    pub auth_reason: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HealthStatus {
    pub ok: bool,
    pub service: String,
    pub server_time: Option<String>,
    pub latency_ms: u64,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EnvelopeError {
    pub code: String,
    pub message: String,
    #[serde(default)]
    pub retryable: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ResponseEnvelope<T> {
    pub data: Option<T>,
    pub error: Option<EnvelopeError>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncFileItem {
    pub track_id: String,
    #[serde(default)]
    pub synced: bool,
    pub size_bytes: Option<u64>,
    pub mime_type: Option<String>,
    pub title: Option<String>,
    pub artist_name: Option<String>,
    pub album_title: Option<String>,
    pub duration_ms: Option<u64>,
    pub artist_id: Option<String>,
    pub album_id: Option<String>,
    pub cover_uri: Option<String>,
    pub uploaded_at: Option<String>,
    pub updated_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct SyncFilesResponse {
    #[serde(default)]
    pub items: Vec<SyncFileItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LikeRecord {
    pub track_id: String,
    pub liked_at: String,
    pub source_context_type: Option<String>,
    pub source_context_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaylistItem {
    pub id: String,
    pub playlist_id: String,
    pub track_id: String,
    pub position: i64,
    pub added_at: String,
    pub added_from_context_type: Option<String>,
    pub added_from_context_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Playlist {
    pub id: String,
    pub user_id: String,
    pub name: String,
    pub cover_uri: Option<String>,
    #[serde(default)]
    pub is_pinned: bool,
    pub created_at: String,
    pub updated_at: String,
    #[serde(default)]
    pub items: Vec<PlaylistItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaybackSnapshot {
    pub current_track_id: Option<String>,
    pub playback_context_type: Option<String>,
    pub playback_context_id: Option<String>,
    pub playback_context_index: Option<i64>,
    #[serde(default)]
    pub position_ms: u64,
    #[serde(default)]
    pub shuffle_enabled: bool,
    #[serde(default = "default_repeat_mode")]
    pub repeat_mode: String,
    pub updated_at: Option<String>,
}

fn default_repeat_mode() -> String {
    "NONE".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DesktopPreferences {
    #[serde(default = "default_volume")]
    pub volume: f32,
    #[serde(default)]
    pub muted: bool,
}

fn default_volume() -> f32 {
    0.85
}

impl Default for DesktopPreferences {
    fn default() -> Self {
        Self {
            volume: default_volume(),
            muted: false,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CloudTrack {
    pub id: String,
    pub title: String,
    pub artist_name: String,
    pub album_title: String,
    pub duration_ms: u64,
    pub size_bytes: Option<u64>,
    pub mime_type: Option<String>,
    pub cover_uri: Option<String>,
    pub artist_id: Option<String>,
    pub album_id: Option<String>,
    pub updated_at: Option<String>,
    pub is_liked: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryBootstrap {
    pub tracks: Vec<CloudTrack>,
    pub playlists: Vec<Playlist>,
    pub liked_track_ids: Vec<String>,
    pub snapshot: Option<PlaybackSnapshot>,
    pub preferences: DesktopPreferences,
    pub fetched_at_epoch_s: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PreparedStream {
    pub track_id: String,
    pub stream_url: String,
    pub ticket: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TrackSummary {
    pub id: String,
    pub title: String,
    pub display_artist_name: Option<String>,
    pub display_album_title: Option<String>,
    pub duration_ms: Option<u64>,
    pub cover_uri: Option<String>,
    pub artist_id: Option<String>,
    pub album_id: Option<String>,
    #[serde(default)]
    pub is_explicit: bool,
    #[serde(default)]
    pub is_liked: bool,
    #[serde(default)]
    pub is_available_in_cloud: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistSummary {
    pub id: String,
    pub name: String,
    pub image_uri: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AlbumSummary {
    pub id: String,
    pub title: String,
    pub display_artist_name: Option<String>,
    pub cover_uri: Option<String>,
    pub artist_id: Option<String>,
    pub release_year: Option<i32>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BestMatchResult {
    pub kind: String,
    pub item: serde_json::Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchResponseData {
    pub query: String,
    pub best_match: Option<BestMatchResult>,
    #[serde(default)]
    pub tracks: Vec<TrackSummary>,
    #[serde(default)]
    pub artists: Vec<ArtistSummary>,
    #[serde(default)]
    pub albums: Vec<AlbumSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CacheStats {
    pub file_count: usize,
    pub total_bytes: u64,
    pub max_bytes: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProcessMemoryStats {
    pub stream_cache_bytes: u64,
    pub stream_cache_files: usize,
    pub active_tickets: usize,
}
