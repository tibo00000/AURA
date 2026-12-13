use std::collections::HashMap;

use serde::{Deserialize, Deserializer, Serialize};

fn default_true() -> bool {
    true
}

fn default_performer_role() -> String {
    "performer".to_string()
}

fn deserialize_bool_default_true<'de, D>(deserializer: D) -> Result<bool, D::Error>
where
    D: Deserializer<'de>,
{
    Ok(Option::<bool>::deserialize(deserializer)?.unwrap_or(true))
}

fn deserialize_bool_default_false<'de, D>(deserializer: D) -> Result<bool, D::Error>
where
    D: Deserializer<'de>,
{
    Ok(Option::<bool>::deserialize(deserializer)?.unwrap_or(false))
}

fn deserialize_null_default<'de, D, T>(deserializer: D) -> Result<T, D::Error>
where
    D: Deserializer<'de>,
    T: Default + Deserialize<'de>,
{
    Ok(Option::<T>::deserialize(deserializer)?.unwrap_or_default())
}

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

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ArtistCredit {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub provider: Option<String>,
    #[serde(default)]
    pub provider_id: Option<String>,
    #[serde(default = "default_performer_role")]
    pub role: String,
    #[serde(default)]
    pub picture_uri: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncFileItem {
    pub track_id: String,
    #[serde(default, deserialize_with = "deserialize_bool_default_false")]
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
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    #[serde(default)]
    pub isrc_conflict: Option<bool>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistCredit>,
    #[serde(default = "default_true", deserialize_with = "deserialize_bool_default_true")]
    pub library_visible: bool,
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
pub struct PlaylistTrackMetadata {
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    pub provider: String,
    pub provider_id: String,
    pub title: String,
    pub artist: String,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistCredit>,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub duration_ms: Option<u64>,
    #[serde(default)]
    pub cover_uri: Option<String>,
    #[serde(default)]
    pub source_added_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaylistRefreshResult {
    pub request_id: String,
    pub source_revision: i64,
    pub completed_at: String,
    pub added_count: i64,
    pub excluded_count: i64,
    pub present_count: i64,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub source_added_at_by_item: HashMap<String, String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub isrc_conflicts: Vec<String>,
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
    #[serde(default)]
    pub source_metadata: Option<PlaylistTrackMetadata>,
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
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub items: Vec<PlaylistItem>,
    #[serde(default)]
    pub source_provider: Option<String>,
    #[serde(default)]
    pub source_external_id: Option<String>,
    #[serde(default)]
    pub source_revision: i64,
    #[serde(default)]
    pub last_refresh: Option<PlaylistRefreshResult>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlaylistSnapshotResponse {
    pub user_id: String,
    pub contract_version: i64,
    pub revision: i64,
    pub playlist_count: i64,
    pub item_count: i64,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub playlists: Vec<Playlist>,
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
    #[serde(default)]
    pub playlist_occurrence_id: Option<String>,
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
    pub uploaded_at: Option<String>,
    pub updated_at: Option<String>,
    pub is_liked: bool,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistCredit>,
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    #[serde(default = "default_true", deserialize_with = "deserialize_bool_default_true")]
    pub library_visible: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LibraryBootstrap {
    pub tracks: Vec<CloudTrack>,
    pub playlists: Vec<Playlist>,
    pub liked_track_ids: Vec<String>,
    #[serde(default)]
    pub liked_at_by_track_id: HashMap<String, String>,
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
    #[serde(default, deserialize_with = "deserialize_bool_default_false")]
    pub is_explicit: bool,
    #[serde(default, deserialize_with = "deserialize_bool_default_false")]
    pub is_liked: bool,
    #[serde(default, deserialize_with = "deserialize_bool_default_false")]
    pub is_available_in_cloud: bool,
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistCredit>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistSummary {
    pub id: String,
    pub name: String,
    #[serde(default, alias = "image_uri")]
    pub picture_uri: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AlbumSummary {
    pub id: String,
    pub title: String,
    #[serde(default, alias = "display_artist_name")]
    pub primary_artist_name: Option<String>,
    #[serde(default)]
    pub cover_uri: Option<String>,
    #[serde(default)]
    pub artist_id: Option<String>,
    #[serde(default)]
    pub release_date: Option<String>,
    #[serde(default)]
    pub track_count: Option<u32>,
    #[serde(default)]
    pub release_type: Option<String>,
    #[serde(default)]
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
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub tracks: Vec<TrackSummary>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistSummary>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub albums: Vec<AlbumSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistDetailsResponse {
    pub id: String,
    pub name: String,
    #[serde(default, alias = "image_uri")]
    pub picture_uri: Option<String>,
    #[serde(default)]
    pub summary: Option<String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub top_tracks: Vec<TrackSummary>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub albums: Vec<AlbumSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AlbumDetailsResponse {
    pub id: String,
    pub title: String,
    #[serde(default, alias = "display_artist_name")]
    pub primary_artist_name: Option<String>,
    #[serde(default)]
    pub cover_uri: Option<String>,
    #[serde(default)]
    pub release_date: Option<String>,
    #[serde(default)]
    pub track_count: Option<u32>,
    #[serde(default)]
    pub release_type: Option<String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub tracks: Vec<TrackSummary>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadSourceHint {
    #[serde(default)]
    pub provider_name: Option<String>,
    #[serde(default)]
    pub provider_track_id: Option<String>,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub artist_name: Option<String>,
    #[serde(default)]
    pub album_title: Option<String>,
    #[serde(default)]
    pub cover_uri: Option<String>,
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub artists: Vec<ArtistCredit>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadTrackRequest {
    pub track_id: String,
    #[serde(default)]
    pub source_hint: Option<DownloadSourceHint>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DownloadCreateResponse {
    pub job_id: String,
    pub track_id: String,
    pub status: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HistoryItem {
    pub id: String,
    pub track_id: String,
    pub played_at: String,
    #[serde(default)]
    pub completion_percent: Option<f64>,
    #[serde(default, deserialize_with = "deserialize_bool_default_false")]
    pub was_skipped: bool,
    #[serde(default)]
    pub source_context_type: Option<String>,
    #[serde(default)]
    pub source_context_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct HistoryResponseData {
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub items: Vec<HistoryItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixSeed {
    pub name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub deezer_id: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub weight: Option<f64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixKnownTrack {
    pub id: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub title: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub isrc: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixProfileRequest {
    #[serde(default)]
    pub artists: Vec<MixSeed>,
    #[serde(default)]
    pub known_ids: Vec<String>,
    #[serde(default)]
    pub known_titles: Vec<String>,
    #[serde(default)]
    pub known_tracks: Vec<MixKnownTrack>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixTrack {
    pub id: String,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub artist_name: Option<String>,
    #[serde(default)]
    pub album_title: Option<String>,
    #[serde(default)]
    pub duration_ms: Option<u64>,
    #[serde(default)]
    pub cover_uri: Option<String>,
    #[serde(default, deserialize_with = "crate::isrc::deserialize_optional_isrc")]
    pub isrc: Option<String>,
    #[serde(default)]
    pub library_visible: Option<bool>,
    #[serde(default)]
    pub feedback: i32,
    #[serde(default)]
    pub layer: Option<String>,
    #[serde(default)]
    pub reason: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtistCoverage {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub known: i64,
    #[serde(default)]
    pub total: i64,
    #[serde(default)]
    pub complete: bool,
    #[serde(default)]
    pub fresh: bool,
    #[serde(default)]
    pub updated_at: Option<f64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixData {
    #[serde(default)]
    pub kind: Option<String>,
    pub status: String,
    #[serde(default)]
    pub ready_count: usize,
    #[serde(default)]
    pub total: usize,
    #[serde(default)]
    pub week: String,
    #[serde(default)]
    pub message: Option<String>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub tracks: Vec<MixTrack>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub coverage: Vec<ArtistCoverage>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub quotas: HashMap<String, i64>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub target_quotas: HashMap<String, i64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixProcedureItem {
    #[serde(default)]
    pub id: Option<String>,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub artist: Option<String>,
    #[serde(default)]
    pub reason: Option<String>,
    #[serde(default)]
    pub available: Option<bool>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixProcedureEvent {
    #[serde(default)]
    pub phase: String,
    #[serde(default)]
    pub title: String,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub items: Vec<MixProcedureItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixProcedureData {
    #[serde(default)]
    pub available: bool,
    #[serde(default)]
    pub week: String,
    #[serde(default)]
    pub status: String,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub events: Vec<MixProcedureEvent>,
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub selected: Vec<MixProcedureItem>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MixFeedbackData {
    #[serde(default)]
    pub eligible: bool,
    #[serde(default)]
    pub value: i32,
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

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AppVersionInfo {
    pub version_code: u32,
    pub version_name: String,
    pub download_url: String,
    #[serde(default)]
    pub sha256: String,
    #[serde(default)]
    pub release_notes: Option<String>,
    #[serde(default = "default_min_supported_version")]
    pub min_supported_version: u32,
}

fn default_min_supported_version() -> u32 {
    1
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UpdateCheckResult {
    pub current_version_code: u32,
    pub current_version_name: String,
    pub update_available: bool,
    pub is_mandatory: bool,
    pub latest: Option<AppVersionInfo>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UpdateProgressEvent {
    pub downloaded_bytes: u64,
    pub total_bytes: Option<u64>,
    pub progress: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct YtmCandidate {
    pub video_id: String,
    pub title: String,
    pub artist: String,
    #[serde(default)]
    pub album: Option<String>,
    #[serde(default)]
    pub duration: Option<String>,
    #[serde(default)]
    pub cover_uri: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct CandidatesQueryResponse {
    #[serde(default, deserialize_with = "deserialize_null_default")]
    pub items: Vec<YtmCandidate>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UpdateTrackMetadataInput {
    pub title: String,
    pub artist_name: String,
    pub album_title: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReassignAudioInput {
    pub track_id: String,
    pub video_id: String,
    #[serde(default)]
    pub source_hint: Option<DownloadSourceHint>,
    #[serde(default)]
    pub reason: Option<String>,
}
