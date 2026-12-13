pub mod api;
pub mod isrc;
pub mod models;
pub mod security;
pub mod stream_proxy;

use std::sync::Arc;

use tauri::menu::{Menu, MenuItem};
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::{Emitter, Manager, State, WindowEvent};

use crate::api::{AuraApiClient, SharedApiClient};
use crate::models::{
    AlbumDetailsResponse, AppConfigInput, AppVersionInfo, ArtistDetailsResponse, AuraUiError,
    CacheStats, DesktopPreferences, DownloadCreateResponse, DownloadTrackRequest, ErrorKind,
    HealthStatus, HistoryItem, LibraryBootstrap, LikeRecord, MixData, MixFeedbackData,
    MixProcedureData, MixProfileRequest, PlaybackSnapshot, PlaylistItem, PreparedStream,
    ProcessMemoryStats, PublicAppConfig, ReassignAudioInput, SearchResponseData, SessionStatus,
    UpdateCheckResult, UpdateTrackMetadataInput, YtmCandidate,
};
use crate::security::{
    default_cache_root, default_updates_dir, default_vault_path, normalize_base_url,
    to_public_config, SecureVaultStore,
};
use crate::stream_proxy::{StreamProxyService, MAX_CACHE_BYTES};

pub struct AppState {
    pub api: SharedApiClient,
    pub stream_proxy: Arc<StreamProxyService>,
}

#[tauri::command]
async fn get_app_config(state: State<'_, AppState>) -> Result<PublicAppConfig, AuraUiError> {
    let resolved = state.api.resolved_config().await?;
    Ok(to_public_config(&resolved))
}

#[tauri::command]
async fn save_app_config(
    input: AppConfigInput,
    state: State<'_, AppState>,
) -> Result<PublicAppConfig, AuraUiError> {
    let api_url = normalize_base_url(&input.api_base_url)?;
    let supa_url = normalize_base_url(&input.supabase_url)?;
    let resolved = state
        .api
        .save_config(api_url, supa_url, input.supabase_anon_key)
        .await?;
    Ok(to_public_config(&resolved))
}

#[tauri::command]
async fn get_session_status(state: State<'_, AppState>) -> Result<SessionStatus, AuraUiError> {
    state.api.session_status().await
}

#[tauri::command]
async fn check_server_health(state: State<'_, AppState>) -> Result<HealthStatus, AuraUiError> {
    state.api.check_health().await
}

#[tauri::command]
async fn login_with_password(
    email: String,
    password: String,
    state: State<'_, AppState>,
) -> Result<SessionStatus, AuraUiError> {
    state.stream_proxy.revoke_all_tickets().await;
    state.api.login_with_password(email, password).await
}

#[tauri::command]
async fn logout(state: State<'_, AppState>) -> Result<(), AuraUiError> {
    let scope = state.api.current_account_scope().await.unwrap_or(None);
    state.stream_proxy.revoke_all_tickets().await;
    if let Some((scope_id, _)) = scope {
        let _ = state.stream_proxy.clear_account_cache(&scope_id);
    }
    state.api.logout().await
}

#[tauri::command]
async fn bootstrap_library(state: State<'_, AppState>) -> Result<LibraryBootstrap, AuraUiError> {
    state.api.bootstrap_library().await
}

#[tauri::command]
async fn search_online(
    query: String,
    state: State<'_, AppState>,
) -> Result<SearchResponseData, AuraUiError> {
    state.api.search_online(query).await
}

#[tauri::command]
async fn set_track_like(
    track_id: String,
    liked: bool,
    state: State<'_, AppState>,
) -> Result<LikeRecord, AuraUiError> {
    state.api.set_track_like(&track_id, liked).await
}

#[tauri::command]
async fn save_playback_snapshot(
    snapshot: PlaybackSnapshot,
    state: State<'_, AppState>,
) -> Result<PlaybackSnapshot, AuraUiError> {
    state.api.save_playback_snapshot(&snapshot).await
}

#[tauri::command]
async fn get_preferences(state: State<'_, AppState>) -> Result<DesktopPreferences, AuraUiError> {
    state.api.get_preferences().await
}

#[tauri::command]
async fn save_preferences(
    preferences: DesktopPreferences,
    state: State<'_, AppState>,
) -> Result<DesktopPreferences, AuraUiError> {
    state.api.save_preferences(preferences).await
}

#[tauri::command]
async fn prepare_track_stream(
    track_id: String,
    mime_hint: Option<String>,
    state: State<'_, AppState>,
) -> Result<PreparedStream, AuraUiError> {
    let scope = state.api.current_account_scope().await?;
    let Some((scope_id, _)) = scope else {
        return Err(AuraUiError::new(
            ErrorKind::Unauthorized,
            "not_authenticated",
            "Session requise pour lire un morceau Cloud.",
            false,
        ));
    };
    state
        .stream_proxy
        .issue_ticket(track_id, mime_hint, scope_id)
        .await
}

#[tauri::command]
async fn get_cache_stats(state: State<'_, AppState>) -> Result<CacheStats, AuraUiError> {
    let scope = state.api.current_account_scope().await?;
    let Some((scope_id, _)) = scope else {
        return Ok(CacheStats {
            file_count: 0,
            total_bytes: 0,
            max_bytes: MAX_CACHE_BYTES,
        });
    };
    Ok(state.stream_proxy.cache_stats(&scope_id))
}

#[tauri::command]
async fn clear_stream_cache(state: State<'_, AppState>) -> Result<(), AuraUiError> {
    state.stream_proxy.revoke_all_tickets().await;
    if let Some((scope_id, _)) = state.api.current_account_scope().await? {
        state.stream_proxy.clear_account_cache(&scope_id)?;
    }
    Ok(())
}

#[tauri::command]
async fn get_runtime_stats(state: State<'_, AppState>) -> Result<ProcessMemoryStats, AuraUiError> {
    let cache = if let Some((scope_id, _)) = state.api.current_account_scope().await.unwrap_or(None) {
        state.stream_proxy.cache_stats(&scope_id)
    } else {
        CacheStats {
            file_count: 0,
            total_bytes: 0,
            max_bytes: MAX_CACHE_BYTES,
        }
    };
    Ok(ProcessMemoryStats {
        stream_cache_bytes: cache.total_bytes,
        stream_cache_files: cache.file_count,
        active_tickets: state.stream_proxy.active_ticket_count().await,
    })
}

#[tauri::command]
async fn get_discovery_mix(
    kind: String,
    state: State<'_, AppState>,
) -> Result<MixData, AuraUiError> {
    state.api.get_discovery_mix(&kind).await
}

#[tauri::command]
async fn register_discovery_mix(
    kind: String,
    profile: MixProfileRequest,
    force: bool,
    state: State<'_, AppState>,
) -> Result<MixData, AuraUiError> {
    state
        .api
        .register_discovery_mix(&kind, &profile, force)
        .await
}

#[tauri::command]
async fn get_discovery_procedure(
    kind: String,
    state: State<'_, AppState>,
) -> Result<MixProcedureData, AuraUiError> {
    state.api.get_discovery_procedure(&kind).await
}

#[tauri::command]
async fn set_discovery_feedback(
    kind: String,
    track_id: String,
    value: i32,
    state: State<'_, AppState>,
) -> Result<MixFeedbackData, AuraUiError> {
    state
        .api
        .set_discovery_feedback(&kind, &track_id, value)
        .await
}

#[tauri::command]
async fn add_discovery_to_library(
    kind: String,
    track_id: String,
    state: State<'_, AppState>,
) -> Result<serde_json::Value, AuraUiError> {
    state.api.add_discovery_to_library(&kind, &track_id).await
}

#[tauri::command]
async fn get_artist_details(
    artist_id: String,
    state: State<'_, AppState>,
) -> Result<ArtistDetailsResponse, AuraUiError> {
    state.api.get_artist_details(&artist_id).await
}

#[tauri::command]
async fn get_album_details(
    album_id: String,
    state: State<'_, AppState>,
) -> Result<AlbumDetailsResponse, AuraUiError> {
    state.api.get_album_details(&album_id).await
}

#[tauri::command]
async fn request_track_download(
    request: DownloadTrackRequest,
    state: State<'_, AppState>,
) -> Result<DownloadCreateResponse, AuraUiError> {
    state.api.request_track_download(&request).await
}

#[tauri::command]
async fn get_listening_history(
    limit: Option<usize>,
    state: State<'_, AppState>,
) -> Result<Vec<HistoryItem>, AuraUiError> {
    state.api.get_listening_history(limit.unwrap_or(50)).await
}

#[tauri::command]
async fn check_app_update(state: State<'_, AppState>) -> Result<UpdateCheckResult, AuraUiError> {
    state.api.check_app_update().await
}

#[tauri::command]
async fn download_and_install_update(
    update: AppVersionInfo,
    app: tauri::AppHandle,
    state: State<'_, AppState>,
) -> Result<(), AuraUiError> {
    let target_dir = default_updates_dir();
    let app_for_emit = app.clone();
    let installer_path = state
        .api
        .download_update_binary(&update, &target_dir, |progress| {
            let _ = app_for_emit.emit("aura://update-progress", &progress);
        })
        .await?;

    let is_msi = installer_path
        .extension()
        .and_then(|e| e.to_str())
        .is_some_and(|e| e.eq_ignore_ascii_case("msi"));

    let spawn_result = if is_msi {
        std::process::Command::new("msiexec")
            .arg("/i")
            .arg(&installer_path)
            .spawn()
    } else {
        std::process::Command::new(&installer_path).spawn()
    };

    if let Err(e) = spawn_result {
        return Err(AuraUiError::new(
            ErrorKind::Storage,
            "installer_launch_failed",
            format!("Impossible de lancer l'installeur de mise a jour : {e}"),
            true,
        ));
    }

    let _ = app.emit("aura://app-quitting", ());
    app.exit(0);
    Ok(())
}

#[tauri::command]
async fn upload_youtube_cookies(
    cookies_text: String,
    state: State<'_, AppState>,
) -> Result<(), AuraUiError> {
    state.api.upload_youtube_cookies(&cookies_text).await
}

#[tauri::command]
async fn add_track_to_playlist(
    playlist_id: String,
    track_id: String,
    position: i64,
    context_type: Option<String>,
    context_id: Option<String>,
    state: State<'_, AppState>,
) -> Result<PlaylistItem, AuraUiError> {
    state
        .api
        .add_track_to_playlist(
            &playlist_id,
            &track_id,
            position,
            context_type.as_deref(),
            context_id.as_deref(),
        )
        .await
}

#[tauri::command]
async fn remove_track_from_playlist(
    playlist_id: String,
    track_id: String,
    state: State<'_, AppState>,
) -> Result<(), AuraUiError> {
    state
        .api
        .remove_track_from_playlist(&playlist_id, &track_id)
        .await
}

#[tauri::command]
async fn update_track_metadata(
    track_id: String,
    input: UpdateTrackMetadataInput,
    state: State<'_, AppState>,
) -> Result<serde_json::Value, AuraUiError> {
    state.api.update_track_metadata(&track_id, &input).await
}

#[tauri::command]
async fn delete_cloud_track(
    track_id: String,
    state: State<'_, AppState>,
) -> Result<(), AuraUiError> {
    state.api.delete_cloud_track(&track_id).await
}

#[tauri::command]
async fn get_audio_candidates(
    artist: Option<String>,
    title: Option<String>,
    query: Option<String>,
    limit: Option<usize>,
    state: State<'_, AppState>,
) -> Result<Vec<YtmCandidate>, AuraUiError> {
    state
        .api
        .get_audio_candidates(
            artist.as_deref(),
            title.as_deref(),
            query.as_deref(),
            limit.unwrap_or(10),
        )
        .await
}

#[tauri::command]
async fn reassign_track_audio(
    input: ReassignAudioInput,
    state: State<'_, AppState>,
) -> Result<DownloadCreateResponse, AuraUiError> {
    state.api.reassign_track_audio(&input).await
}

fn show_main_window(app: &tauri::AppHandle) {
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
        let _ = app.emit("aura://visibility-changed", true);
    }
}

pub fn run() {
    let vault_store = SecureVaultStore::new(default_vault_path());
    let api_client =
        Arc::new(AuraApiClient::new(vault_store).expect("Impossible d'initialiser AuraApiClient"));
    let stream_proxy = Arc::new(StreamProxyService::new(default_cache_root(), MAX_CACHE_BYTES));
    let app_state = AppState {
        api: api_client,
        stream_proxy,
    };

    tauri::Builder::default()
        .manage(app_state)
        .register_asynchronous_uri_scheme_protocol("aurastream", |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            tauri::async_runtime::spawn(async move {
                let state = app.state::<AppState>();
                let response = state
                    .stream_proxy
                    .handle_protocol_request(&state.api, request)
                    .await;
                responder.respond(response);
            });
        })
        .setup(|app| {
            let show_item =
                MenuItem::with_id(app, "show", "Ouvrir AURA", true, None::<&str>)?;
            let toggle_item =
                MenuItem::with_id(app, "toggle", "Lecture / Pause", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(
                app,
                "quit",
                "Quitter AURA",
                true,
                None::<&str>,
            )?;
            let menu = Menu::with_items(app, &[&show_item, &toggle_item, &quit_item])?;

            let mut tray_builder = TrayIconBuilder::with_id("aura-tauri-tray")
                .menu(&menu)
                .tooltip("AURA — Lecteur Cloud")
                .show_menu_on_left_click(false)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "show" => show_main_window(app),
                    "toggle" => {
                        let _ = app.emit("aura://tray-toggle-playback", ());
                    }
                    "quit" => {
                        let _ = app.emit("aura://app-quitting", ());
                        app.exit(0);
                    }
                    _ => {}
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        show_main_window(tray.app_handle());
                    }
                });

            if let Some(icon) = app.default_window_icon() {
                tray_builder = tray_builder.icon(icon.clone());
            }
            tray_builder.build(app)?;
            Ok(())
        })
        .on_window_event(|window, event| {
            if window.label() == "main" {
                if let WindowEvent::CloseRequested { api, .. } = event {
                    api.prevent_close();
                    let _ = window.hide();
                    let _ = window.app_handle().emit("aura://visibility-changed", false);
                }
            }
        })
        .invoke_handler(tauri::generate_handler![
            get_app_config,
            save_app_config,
            get_session_status,
            check_server_health,
            login_with_password,
            logout,
            bootstrap_library,
            search_online,
            set_track_like,
            save_playback_snapshot,
            get_preferences,
            save_preferences,
            prepare_track_stream,
            get_cache_stats,
            clear_stream_cache,
            get_runtime_stats,
            get_discovery_mix,
            register_discovery_mix,
            get_discovery_procedure,
            set_discovery_feedback,
            add_discovery_to_library,
            get_artist_details,
            get_album_details,
            request_track_download,
            get_listening_history,
            check_app_update,
            download_and_install_update,
            upload_youtube_cookies,
            add_track_to_playlist,
            remove_track_from_playlist,
            update_track_metadata,
            delete_cloud_track,
            get_audio_candidates,
            reassign_track_audio,
        ])
        .run(tauri::generate_context!())
        .expect("Erreur critique lors de l'execution d'AURA Desktop");
}
