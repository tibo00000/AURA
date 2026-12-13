import { invoke } from "@tauri-apps/api/core";
import type {
  AlbumDetailsResponse,
  AppConfigInput,
  AppVersionInfo,
  ArtistDetailsResponse,
  AuraUiError,
  CacheStats,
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
  PlaybackSnapshot,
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
import { previewBridge } from "./previewFallback";

export function isTauriRuntime(): boolean {
  return (
    typeof window !== "undefined" &&
    "__TAURI_INTERNALS__" in (window as unknown as Record<string, unknown>)
  );
}

export function normalizeInvokeError(err: unknown): AuraUiError {
  if (typeof err === "object" && err !== null) {
    const candidate = err as Partial<AuraUiError>;
    if (candidate.kind && candidate.message && candidate.code) {
      return {
        kind: candidate.kind,
        code: candidate.code,
        message: candidate.message,
        retryable: Boolean(candidate.retryable),
      };
    }
    if ("message" in err && typeof (err as { message?: unknown }).message === "string") {
      return {
        kind: "unknown",
        code: "ipc_error",
        message: (err as { message: string }).message,
        retryable: false,
      };
    }
  }
  return {
    kind: "unknown",
    code: "unexpected_error",
    message: typeof err === "string" ? err : "Erreur applicative inattendue.",
    retryable: false,
  };
}

export async function getAppConfig(): Promise<PublicAppConfig> {
  if (!isTauriRuntime()) return previewBridge.getAppConfig();
  return invoke<PublicAppConfig>("get_app_config");
}

export async function saveAppConfig(input: AppConfigInput): Promise<PublicAppConfig> {
  if (!isTauriRuntime()) return previewBridge.saveAppConfig(input);
  return invoke<PublicAppConfig>("save_app_config", { input });
}

export async function getSessionStatus(): Promise<SessionStatus> {
  if (!isTauriRuntime()) return previewBridge.getSessionStatus();
  return invoke<SessionStatus>("get_session_status");
}

export async function checkServerHealth(): Promise<HealthStatus> {
  if (!isTauriRuntime()) return previewBridge.checkServerHealth();
  return invoke<HealthStatus>("check_server_health");
}

export async function loginWithPassword(
  email: string,
  password: string,
): Promise<SessionStatus> {
  if (!isTauriRuntime()) return previewBridge.loginWithPassword(email);
  return invoke<SessionStatus>("login_with_password", { email, password });
}

export async function logout(): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.logout();
  return invoke<void>("logout");
}

export async function bootstrapLibrary(): Promise<LibraryBootstrap> {
  if (!isTauriRuntime()) return previewBridge.bootstrapLibrary();
  return invoke<LibraryBootstrap>("bootstrap_library");
}

export async function searchOnline(query: string): Promise<SearchResponseData> {
  if (!isTauriRuntime()) return previewBridge.searchOnline(query);
  return invoke<SearchResponseData>("search_online", { query });
}

export async function setTrackLike(trackId: string, liked: boolean): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.setTrackLike(trackId, liked);
  await invoke("set_track_like", { trackId, liked });
}

export async function savePlaybackSnapshot(
  snapshot: PlaybackSnapshot,
): Promise<PlaybackSnapshot> {
  if (!isTauriRuntime()) return previewBridge.savePlaybackSnapshot(snapshot);
  return invoke<PlaybackSnapshot>("save_playback_snapshot", { snapshot });
}

export async function getPreferences(): Promise<DesktopPreferences> {
  if (!isTauriRuntime()) return previewBridge.getPreferences();
  return invoke<DesktopPreferences>("get_preferences");
}

export async function savePreferences(
  preferences: DesktopPreferences,
): Promise<DesktopPreferences> {
  if (!isTauriRuntime()) return previewBridge.savePreferences(preferences);
  return invoke<DesktopPreferences>("save_preferences", { preferences });
}

export async function prepareTrackStream(
  trackId: string,
  mimeHint: string | null,
): Promise<PreparedStream> {
  if (!isTauriRuntime()) return previewBridge.prepareTrackStream(trackId);
  return invoke<PreparedStream>("prepare_track_stream", { trackId, mimeHint });
}

export async function getCacheStats(): Promise<CacheStats> {
  if (!isTauriRuntime()) return previewBridge.getCacheStats();
  return invoke<CacheStats>("get_cache_stats");
}

export async function clearStreamCache(): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.clearStreamCache();
  return invoke<void>("clear_stream_cache");
}

export async function getRuntimeStats(): Promise<ProcessMemoryStats> {
  if (!isTauriRuntime()) return previewBridge.getRuntimeStats();
  return invoke<ProcessMemoryStats>("get_runtime_stats");
}

export async function getDiscoveryMix(kind: MixKind): Promise<MixData> {
  if (!isTauriRuntime()) return previewBridge.getDiscoveryMix(kind);
  return invoke<MixData>("get_discovery_mix", { kind });
}

export async function registerDiscoveryMix(
  kind: MixKind,
  profile: MixProfileRequest,
  force: boolean,
): Promise<MixData> {
  if (!isTauriRuntime()) return previewBridge.registerDiscoveryMix(kind, profile, force);
  return invoke<MixData>("register_discovery_mix", { kind, profile, force });
}

export async function getDiscoveryProcedure(kind: MixKind): Promise<MixProcedureData> {
  if (!isTauriRuntime()) return previewBridge.getDiscoveryProcedure(kind);
  return invoke<MixProcedureData>("get_discovery_procedure", { kind });
}

export async function setDiscoveryFeedback(
  kind: MixKind,
  trackId: string,
  value: number,
): Promise<MixFeedbackData> {
  if (!isTauriRuntime()) return previewBridge.setDiscoveryFeedback(kind, trackId, value);
  return invoke<MixFeedbackData>("set_discovery_feedback", { kind, trackId, value });
}

export async function addDiscoveryToLibrary(
  kind: MixKind,
  trackId: string,
): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.addDiscoveryToLibrary(kind, trackId);
  await invoke("add_discovery_to_library", { kind, trackId });
}

export async function getArtistDetails(
  artistId: string,
): Promise<ArtistDetailsResponse> {
  if (!isTauriRuntime()) return previewBridge.getArtistDetails(artistId);
  return invoke<ArtistDetailsResponse>("get_artist_details", { artistId });
}

export async function getAlbumDetails(
  albumId: string,
): Promise<AlbumDetailsResponse> {
  if (!isTauriRuntime()) return previewBridge.getAlbumDetails(albumId);
  return invoke<AlbumDetailsResponse>("get_album_details", { albumId });
}

export async function requestTrackDownload(
  request: DownloadTrackRequest,
): Promise<DownloadCreateResponse> {
  if (!isTauriRuntime()) return previewBridge.requestTrackDownload(request);
  return invoke<DownloadCreateResponse>("request_track_download", { request });
}

export async function getListeningHistory(limit = 50): Promise<HistoryItem[]> {
  if (!isTauriRuntime()) return previewBridge.getListeningHistory(limit);
  return invoke<HistoryItem[]>("get_listening_history", { limit });
}

export async function checkAppUpdate(): Promise<UpdateCheckResult> {
  if (!isTauriRuntime()) return previewBridge.checkAppUpdate();
  return invoke<UpdateCheckResult>("check_app_update");
}

export async function downloadAndInstallUpdate(update: AppVersionInfo): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.downloadAndInstallUpdate(update);
  await invoke("download_and_install_update", { update });
}

export async function uploadYoutubeCookies(cookiesText: string): Promise<void> {
  if (!isTauriRuntime()) return previewBridge.uploadYoutubeCookies(cookiesText);
  await invoke("upload_youtube_cookies", { cookiesText });
}

export async function addTrackToPlaylist(
  playlistId: string,
  trackId: string,
  position: number,
  contextType?: string | null,
  contextId?: string | null,
): Promise<PlaylistItem> {
  if (!isTauriRuntime()) {
    return previewBridge.addTrackToPlaylist(
      playlistId,
      trackId,
      position,
      contextType ?? null,
      contextId ?? null,
    );
  }
  return invoke<PlaylistItem>("add_track_to_playlist", {
    playlistId,
    trackId,
    position,
    contextType: contextType ?? null,
    contextId: contextId ?? null,
  });
}

export async function removeTrackFromPlaylist(
  playlistId: string,
  trackId: string,
): Promise<void> {
  if (!isTauriRuntime()) {
    return previewBridge.removeTrackFromPlaylist(playlistId, trackId);
  }
  await invoke("remove_track_from_playlist", { playlistId, trackId });
}

export async function updateTrackMetadata(
  trackId: string,
  input: UpdateTrackMetadataInput,
): Promise<void> {
  if (!isTauriRuntime()) {
    return previewBridge.updateTrackMetadata(trackId, input);
  }
  await invoke("update_track_metadata", { trackId, input });
}

export async function deleteCloudTrack(trackId: string): Promise<void> {
  if (!isTauriRuntime()) {
    return previewBridge.deleteCloudTrack(trackId);
  }
  await invoke("delete_cloud_track", { trackId });
}

export async function getAudioCandidates(
  artist?: string | null,
  title?: string | null,
  query?: string | null,
  limit = 10,
): Promise<YtmCandidate[]> {
  if (!isTauriRuntime()) {
    return previewBridge.getAudioCandidates(artist, title, query, limit);
  }
  return invoke<YtmCandidate[]>("get_audio_candidates", {
    artist: artist ?? null,
    title: title ?? null,
    query: query ?? null,
    limit,
  });
}

export async function reassignTrackAudio(
  input: ReassignAudioInput,
): Promise<DownloadCreateResponse> {
  if (!isTauriRuntime()) {
    return previewBridge.reassignTrackAudio(input);
  }
  return invoke<DownloadCreateResponse>("reassign_track_audio", { input });
}
