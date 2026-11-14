import { invoke } from "@tauri-apps/api/core";
import type {
  AppConfigInput,
  AuraUiError,
  CacheStats,
  DesktopPreferences,
  HealthStatus,
  LibraryBootstrap,
  PlaybackSnapshot,
  PreparedStream,
  ProcessMemoryStats,
  PublicAppConfig,
  SearchResponseData,
  SessionStatus,
} from "../types";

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
  return invoke<PublicAppConfig>("get_app_config");
}

export async function saveAppConfig(input: AppConfigInput): Promise<PublicAppConfig> {
  return invoke<PublicAppConfig>("save_app_config", { input });
}

export async function getSessionStatus(): Promise<SessionStatus> {
  return invoke<SessionStatus>("get_session_status");
}

export async function checkServerHealth(): Promise<HealthStatus> {
  return invoke<HealthStatus>("check_server_health");
}

export async function loginWithPassword(
  email: string,
  password: string,
): Promise<SessionStatus> {
  return invoke<SessionStatus>("login_with_password", { email, password });
}

export async function logout(): Promise<void> {
  return invoke<void>("logout");
}

export async function bootstrapLibrary(): Promise<LibraryBootstrap> {
  return invoke<LibraryBootstrap>("bootstrap_library");
}

export async function searchOnline(query: string): Promise<SearchResponseData> {
  return invoke<SearchResponseData>("search_online", { query });
}

export async function setTrackLike(trackId: string, liked: boolean): Promise<void> {
  await invoke("set_track_like", { trackId, liked });
}

export async function savePlaybackSnapshot(
  snapshot: PlaybackSnapshot,
): Promise<PlaybackSnapshot> {
  return invoke<PlaybackSnapshot>("save_playback_snapshot", { snapshot });
}

export async function getPreferences(): Promise<DesktopPreferences> {
  return invoke<DesktopPreferences>("get_preferences");
}

export async function savePreferences(
  preferences: DesktopPreferences,
): Promise<DesktopPreferences> {
  return invoke<DesktopPreferences>("save_preferences", { preferences });
}

export async function prepareTrackStream(
  trackId: string,
  mimeHint: string | null,
): Promise<PreparedStream> {
  return invoke<PreparedStream>("prepare_track_stream", { trackId, mimeHint });
}

export async function getCacheStats(): Promise<CacheStats> {
  return invoke<CacheStats>("get_cache_stats");
}

export async function clearStreamCache(): Promise<void> {
  return invoke<void>("clear_stream_cache");
}

export async function getRuntimeStats(): Promise<ProcessMemoryStats> {
  return invoke<ProcessMemoryStats>("get_runtime_stats");
}
