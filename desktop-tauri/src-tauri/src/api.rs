use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Instant;

use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use reqwest::header::{AUTHORIZATION, CONTENT_TYPE};
use reqwest::{redirect::Policy, Client, Method, StatusCode};
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio::io::AsyncWriteExt;
use tokio::sync::{Mutex, RwLock};
use uuid::Uuid;

use crate::models::{
    AlbumDetailsResponse, AppVersionInfo, ArtistDetailsResponse, AuraUiError,
    CandidatesQueryResponse, CloudTrack, DesktopPreferences, DownloadCreateResponse,
    DownloadTrackRequest, ErrorKind, HealthStatus, HistoryItem, HistoryResponseData,
    LibraryBootstrap, LikeRecord, MixData, MixFeedbackData, MixProcedureData, MixProfileRequest,
    PlaybackSnapshot, Playlist, PlaylistItem, PlaylistSnapshotResponse, ReassignAudioInput,
    ResponseEnvelope, SearchResponseData, SessionStatus, SyncFilesResponse, UpdateCheckResult,
    UpdateProgressEvent, UpdateTrackMetadataInput, YtmCandidate,
};
use crate::security::{
    account_scope_hash, epoch_now_s, normalize_base_url, redact_secrets, resolve_runtime_config,
    to_session_status, ResolvedRuntimeConfig, SecureVaultStore, StoredSession, VaultData,
};

pub const DESKTOP_VERSION_CODE: u32 = 1;
pub const DESKTOP_VERSION_NAME: &str = env!("CARGO_PKG_VERSION");

#[derive(Debug, Deserialize)]
struct SupabaseUserPayload {
    id: Option<String>,
    email: Option<String>,
}

#[derive(Debug, Deserialize)]
struct SupabaseTokenResponse {
    access_token: Option<String>,
    refresh_token: Option<String>,
    expires_in: Option<u64>,
    user: Option<SupabaseUserPayload>,
}

#[derive(Debug, Deserialize)]
struct HealthDataPayload {
    status: Option<String>,
    service: Option<String>,
    time: Option<String>,
}

#[derive(Debug, Serialize)]
struct EmptyLikeBody {}

pub struct AuraApiClient {
    http: Client,
    stream_http: Client,
    vault_store: SecureVaultStore,
    vault_lock: Mutex<()>,
    refresh_lock: Mutex<()>,
    last_auth_reason: RwLock<Option<String>>,
}

impl AuraApiClient {
    pub fn new(vault_store: SecureVaultStore) -> Result<Self, AuraUiError> {
        let http = Client::builder()
            .redirect(Policy::none())
            .connect_timeout(std::time::Duration::from_secs(10))
            .timeout(std::time::Duration::from_secs(25))
            .build()
            .map_err(|e| {
                AuraUiError::new(
                    ErrorKind::Unknown,
                    "http_init_failed",
                    format!("Impossible d'initialiser le client HTTP : {e}"),
                    false,
                )
            })?;

        let stream_http = Client::builder()
            .redirect(Policy::none())
            .connect_timeout(std::time::Duration::from_secs(10))
            .timeout(std::time::Duration::from_secs(180))
            .build()
            .map_err(|e| {
                AuraUiError::new(
                    ErrorKind::Unknown,
                    "stream_http_init_failed",
                    format!("Impossible d'initialiser le client de streaming : {e}"),
                    false,
                )
            })?;

        Ok(Self {
            http,
            stream_http,
            vault_store,
            vault_lock: Mutex::new(()),
            refresh_lock: Mutex::new(()),
            last_auth_reason: RwLock::new(None),
        })
    }

    pub async fn read_vault(&self) -> Result<VaultData, AuraUiError> {
        let _guard = self.vault_lock.lock().await;
        self.vault_store.load()
    }

    pub async fn resolved_config(&self) -> Result<ResolvedRuntimeConfig, AuraUiError> {
        let vault = self.read_vault().await?;
        Ok(resolve_runtime_config(&vault))
    }

    pub async fn save_config(
        &self,
        api_base_url: String,
        supabase_url: String,
        supabase_anon_key: Option<String>,
    ) -> Result<ResolvedRuntimeConfig, AuraUiError> {
        let _guard = self.vault_lock.lock().await;
        let mut vault = self.vault_store.load()?;
        vault.api_base_url = Some(api_base_url);
        vault.supabase_url = Some(supabase_url);
        if let Some(key) = supabase_anon_key {
            let trimmed = key.trim().to_string();
            if !trimmed.is_empty() {
                vault.supabase_anon_key = Some(trimmed);
            }
        }
        self.vault_store.save(&vault)?;
        Ok(resolve_runtime_config(&vault))
    }

    pub async fn get_preferences(&self) -> Result<DesktopPreferences, AuraUiError> {
        let vault = self.read_vault().await?;
        Ok(vault.preferences.unwrap_or_default())
    }

    pub async fn save_preferences(&self, prefs: DesktopPreferences) -> Result<DesktopPreferences, AuraUiError> {
        let clamped = DesktopPreferences {
            volume: prefs.volume.clamp(0.0, 1.0),
            muted: prefs.muted,
        };
        let _guard = self.vault_lock.lock().await;
        let mut vault = self.vault_store.load()?;
        vault.preferences = Some(clamped.clone());
        self.vault_store.save(&vault)?;
        Ok(clamped)
    }

    pub async fn current_account_scope(&self) -> Result<Option<(String, String)>, AuraUiError> {
        let vault = self.read_vault().await?;
        let cfg = resolve_runtime_config(&vault);
        match vault.session {
            Some(ref s) if !s.user_id.is_empty() && !cfg.api_base_url.is_empty() => {
                Ok(Some((
                    account_scope_hash(&cfg.api_base_url, &s.user_id),
                    cfg.api_base_url,
                )))
            }
            _ => Ok(None),
        }
    }

    pub async fn session_status(&self) -> Result<SessionStatus, AuraUiError> {
        let vault = self.read_vault().await?;
        let reason = self.last_auth_reason.read().await.clone();
        Ok(to_session_status(vault.session.as_ref(), reason))
    }

    pub async fn check_health(&self) -> Result<HealthStatus, AuraUiError> {
        let cfg = self.resolved_config().await?;
        if cfg.api_base_url.is_empty() {
            return Ok(HealthStatus {
                ok: false,
                service: "aura-api".to_string(),
                server_time: None,
                latency_ms: 0,
                message: "URL backend non configuree. Renseignez l'adresse du serveur dans Parametres.".to_string(),
            });
        }
        let url = format!("{}/health", cfg.api_base_url);
        let started = Instant::now();
        let resp = self.http.get(&url).send().await;
        let latency_ms = started.elapsed().as_millis() as u64;

        match resp {
            Ok(r) => {
                let status = r.status();
                let body = r.text().await.unwrap_or_default();
                if !status.is_success() {
                    return Ok(HealthStatus {
                        ok: false,
                        service: "aura-api".to_string(),
                        server_time: None,
                        latency_ms,
                        message: format!("Serveur joignable mais statut HTTP {status}"),
                    });
                }
                if let Ok(env) = serde_json::from_str::<ResponseEnvelope<HealthDataPayload>>(&body) {
                    if let Some(data) = env.data {
                        return Ok(HealthStatus {
                            ok: data.status.as_deref() == Some("ok"),
                            service: data.service.unwrap_or_else(|| "aura-api".to_string()),
                            server_time: data.time,
                            latency_ms,
                            message: "Backend AURA operationnel".to_string(),
                        });
                    }
                }
                Ok(HealthStatus {
                    ok: true,
                    service: "aura-api".to_string(),
                    server_time: None,
                    latency_ms,
                    message: "Serveur joignable".to_string(),
                })
            }
            Err(e) => Ok(HealthStatus {
                ok: false,
                service: "aura-api".to_string(),
                server_time: None,
                latency_ms,
                message: classify_reqwest_message(&e),
            }),
        }
    }

    pub async fn login_with_password(
        &self,
        email: String,
        password: String,
    ) -> Result<SessionStatus, AuraUiError> {
        let email_trimmed = email.trim().to_string();
        if email_trimmed.is_empty() || password.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "missing_credentials",
                "Email et mot de passe requis.",
                false,
            ));
        }
        let cfg = self.resolved_config().await?;
        if cfg.supabase_url.is_empty() || cfg.supabase_anon_key.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "missing_supabase_config",
                "Configuration Supabase incomplete (URL ou cle anon manquante).",
                false,
            ));
        }

        let token_url = format!("{}/auth/v1/token?grant_type=password", cfg.supabase_url);
        let resp = self
            .http
            .post(&token_url)
            .header("apikey", &cfg.supabase_anon_key)
            .header(CONTENT_TYPE, "application/json")
            .json(&serde_json::json!({
                "email": email_trimmed,
                "password": password,
            }))
            .send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[&cfg.supabase_anon_key, &password]))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            let safe_body = redact_secrets(&body, &[&cfg.supabase_anon_key, &password]);
            let message = extract_supabase_error_message(&safe_body)
                .unwrap_or_else(|| format!("Echec d'authentification Supabase ({status})."));
            return Err(AuraUiError::new(
                ErrorKind::Unauthorized,
                "supabase_login_failed",
                message,
                status.is_server_error(),
            ));
        }

        let parsed: SupabaseTokenResponse = serde_json::from_str(&body).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Unknown,
                "supabase_parse_failed",
                format!("Reponse Supabase invalide : {e}"),
                false,
            )
        })?;

        let session = build_stored_session(parsed, Some(email_trimmed))?;
        {
            let _guard = self.vault_lock.lock().await;
            let mut vault = self.vault_store.load()?;
            vault.session = Some(session.clone());
            self.vault_store.save(&vault)?;
        }
        *self.last_auth_reason.write().await = None;
        Ok(to_session_status(Some(&session), None))
    }

    pub async fn logout(&self) -> Result<(), AuraUiError> {
        let _guard = self.vault_lock.lock().await;
        let mut vault = self.vault_store.load()?;
        vault.session = None;
        self.vault_store.save(&vault)?;
        *self.last_auth_reason.write().await = None;
        Ok(())
    }

    pub async fn bootstrap_library(&self) -> Result<LibraryBootstrap, AuraUiError> {
        let (files_res, likes_res, snapshot_pl_res, snapshot_res, prefs) = tokio::join!(
            self.api_json::<SyncFilesResponse>(Method::GET, "/me/sync/files", None::<&()>),
            self.api_json::<Vec<LikeRecord>>(Method::GET, "/me/likes", None::<&()>),
            self.api_json::<PlaylistSnapshotResponse>(
                Method::GET,
                "/me/playlists/snapshot",
                None::<&()>
            ),
            self.api_json::<Option<PlaybackSnapshot>>(
                Method::GET,
                "/me/playback-snapshot",
                None::<&()>
            ),
            self.get_preferences()
        );

        let sync_files = files_res?;
        let likes = likes_res?;
        let playlists = match snapshot_pl_res {
            Ok(snap) => snap.playlists,
            Err(_) => {
                self.api_json::<Vec<Playlist>>(Method::GET, "/me/playlists", None::<&()>)
                    .await?
            }
        };
        let snapshot = snapshot_res.unwrap_or(None);

        let liked_set: HashSet<String> = likes.iter().map(|l| l.track_id.clone()).collect();
        let mut liked_at_by_track_id: HashMap<String, String> = HashMap::new();
        let mut liked_track_ids: Vec<String> = Vec::with_capacity(likes.len());
        for like in likes {
            liked_at_by_track_id.insert(like.track_id.clone(), like.liked_at);
            liked_track_ids.push(like.track_id);
        }

        let mut tracks: Vec<CloudTrack> = sync_files
            .items
            .into_iter()
            .filter(|item| item.synced)
            .map(|item| {
                let is_liked = liked_set.contains(&item.track_id);
                let artist_fallback = if !item.artists.is_empty() {
                    item.artists
                        .iter()
                        .map(|a| a.name.trim())
                        .filter(|n| !n.is_empty())
                        .collect::<Vec<_>>()
                        .join(", ")
                } else {
                    "Artiste inconnu".to_string()
                };
                let artist_name = match item.artist_name {
                    Some(ref s) if !s.trim().is_empty() => s.trim().to_string(),
                    _ => artist_fallback,
                };
                CloudTrack {
                    id: item.track_id,
                    title: non_empty_or(item.title, "Piste sans titre"),
                    artist_name,
                    album_title: non_empty_or(item.album_title, "Album inconnu"),
                    duration_ms: item.duration_ms.unwrap_or(0),
                    size_bytes: item.size_bytes,
                    mime_type: item.mime_type,
                    cover_uri: item.cover_uri.filter(|s| !s.trim().is_empty()),
                    artist_id: item.artist_id,
                    album_id: item.album_id,
                    uploaded_at: item.uploaded_at,
                    updated_at: item.updated_at,
                    is_liked,
                    artists: item.artists,
                    isrc: item.isrc,
                    library_visible: item.library_visible,
                }
            })
            .collect();

        // Strict addition recency descending (missing uploaded_at last).
        tracks.sort_by(|a, b| {
            let ta = a.uploaded_at.as_deref().unwrap_or("");
            let tb = b.uploaded_at.as_deref().unwrap_or("");
            tb.cmp(ta)
                .then_with(|| a.artist_name.to_lowercase().cmp(&b.artist_name.to_lowercase()))
                .then_with(|| a.title.to_lowercase().cmp(&b.title.to_lowercase()))
        });

        Ok(LibraryBootstrap {
            tracks,
            playlists,
            liked_track_ids,
            liked_at_by_track_id,
            snapshot,
            preferences: prefs.unwrap_or_default(),
            fetched_at_epoch_s: epoch_now_s(),
        })
    }

    pub async fn get_discovery_mix(&self, kind: &str) -> Result<MixData, AuraUiError> {
        let prefix = mix_prefix(kind)?;
        self.api_json(Method::GET, prefix, None::<&()>).await
    }

    pub async fn register_discovery_mix(
        &self,
        kind: &str,
        profile: &MixProfileRequest,
        force: bool,
    ) -> Result<MixData, AuraUiError> {
        let prefix = mix_prefix(kind)?;
        let path = if force {
            format!("{prefix}/refresh")
        } else {
            prefix.to_string()
        };
        self.api_json(Method::POST, &path, Some(profile)).await
    }

    pub async fn get_discovery_procedure(
        &self,
        kind: &str,
    ) -> Result<MixProcedureData, AuraUiError> {
        let prefix = mix_prefix(kind)?;
        let path = format!("{prefix}/procedure");
        self.api_json(Method::GET, &path, None::<&()>).await
    }

    pub async fn set_discovery_feedback(
        &self,
        kind: &str,
        track_id: &str,
        value: i32,
    ) -> Result<MixFeedbackData, AuraUiError> {
        if !(-1..=1).contains(&value) {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "invalid_feedback_value",
                "La valeur d'avis doit etre comprise entre -1 et 1.",
                false,
            ));
        }
        let prefix = mix_prefix(kind)?;
        let path = format!("{prefix}/feedback");
        let body = serde_json::json!({
            "track_id": track_id,
            "value": value,
        });
        self.api_json(Method::POST, &path, Some(&body)).await
    }

    pub async fn add_discovery_to_library(
        &self,
        kind: &str,
        track_id: &str,
    ) -> Result<serde_json::Value, AuraUiError> {
        let prefix = mix_prefix(kind)?;
        let path = format!("{prefix}/library");
        let body = serde_json::json!({
            "track_id": track_id,
        });
        self.api_json(Method::POST, &path, Some(&body)).await
    }

    pub async fn get_artist_details(
        &self,
        artist_id: &str,
    ) -> Result<ArtistDetailsResponse, AuraUiError> {
        let path = format!("/artists/{}", url_encode_segment(artist_id));
        self.api_json(Method::GET, &path, None::<&()>).await
    }

    pub async fn get_album_details(
        &self,
        album_id: &str,
    ) -> Result<AlbumDetailsResponse, AuraUiError> {
        let path = format!("/albums/{}", url_encode_segment(album_id));
        self.api_json(Method::GET, &path, None::<&()>).await
    }

    pub async fn request_track_download(
        &self,
        request: &DownloadTrackRequest,
    ) -> Result<DownloadCreateResponse, AuraUiError> {
        self.api_json(Method::POST, "/downloads", Some(request))
            .await
    }

    pub async fn get_listening_history(
        &self,
        limit: usize,
    ) -> Result<Vec<HistoryItem>, AuraUiError> {
        let clamped = limit.clamp(1, 100);
        let data: HistoryResponseData = self
            .api_json(Method::GET, "/me/history", None::<&()>)
            .await?;
        Ok(data.items.into_iter().take(clamped).collect())
    }

    pub async fn check_app_update(&self) -> Result<UpdateCheckResult, AuraUiError> {
        let cfg = self.resolved_config().await?;
        if cfg.api_base_url.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "missing_api_url",
                "URL du backend non configuree.",
                false,
            ));
        }
        let url = format!("{}/app/version?platform=desktop", cfg.api_base_url);
        let resp = self
            .http
            .get(&url)
            .send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[]))?;
        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            return Err(parse_http_error(status, &body));
        }
        let env: ResponseEnvelope<AppVersionInfo> = serde_json::from_str(&body).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Unknown,
                "update_decode_failed",
                format!("Reponse /app/version invalide : {e}"),
                false,
            )
        })?;
        if let Some(err) = env.error {
            return Err(AuraUiError::new(
                ErrorKind::Unknown,
                err.code,
                err.message,
                err.retryable,
            ));
        }
        let latest = env.data;
        let (update_available, is_mandatory) = match &latest {
            Some(info) => (
                info.version_code > DESKTOP_VERSION_CODE,
                DESKTOP_VERSION_CODE < info.min_supported_version,
            ),
            None => (false, false),
        };
        Ok(UpdateCheckResult {
            current_version_code: DESKTOP_VERSION_CODE,
            current_version_name: DESKTOP_VERSION_NAME.to_string(),
            update_available,
            is_mandatory,
            latest,
        })
    }

    pub async fn download_update_binary<F>(
        &self,
        update: &AppVersionInfo,
        target_dir: &Path,
        mut on_progress: F,
    ) -> Result<PathBuf, AuraUiError>
    where
        F: FnMut(UpdateProgressEvent),
    {
        let expected_sha = update.sha256.trim().to_ascii_lowercase();
        if expected_sha.is_empty() || expected_sha == "auto" {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "missing_update_sha256",
                "Empreinte SHA-256 absente pour le package de mise a jour.",
                false,
            ));
        }

        let cfg = self.resolved_config().await?;
        let raw_url = update.download_url.trim();
        let resolved_url = if raw_url.starts_with("http://") || raw_url.starts_with("https://") {
            normalize_base_url(raw_url)?
        } else {
            if cfg.api_base_url.is_empty() {
                return Err(AuraUiError::new(
                    ErrorKind::Validation,
                    "missing_api_url",
                    "URL du backend non configuree.",
                    false,
                ));
            }
            let rel = raw_url.trim_start_matches('/');
            format!("{}/{rel}", cfg.api_base_url)
        };

        let ext = if resolved_url.to_ascii_lowercase().contains(".msi") {
            "msi"
        } else {
            "exe"
        };
        std::fs::create_dir_all(target_dir).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "update_dir_failed",
                format!("Impossible de creer le dossier de mise a jour : {e}"),
                false,
            )
        })?;
        let target_path = target_dir.join(format!("aura-update.{ext}"));
        if target_path.exists() {
            let _ = std::fs::remove_file(&target_path);
        }

        let mut resp = self
            .stream_http
            .get(&resolved_url)
            .send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[]))?;
        let status = resp.status();
        if !status.is_success() {
            return Err(AuraUiError::new(
                ErrorKind::ServerUnavailable,
                format!("http_{}", status.as_u16()),
                format!("Echec du telechargement de la mise a jour (HTTP {status})."),
                status.is_server_error(),
            ));
        }

        let total_bytes = resp.content_length();
        let mut file = tokio::fs::File::create(&target_path).await.map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "update_file_create_failed",
                format!("Impossible d'ecrire l'installeur : {e}"),
                false,
            )
        })?;

        let mut hasher = Sha256::new();
        let mut downloaded_bytes: u64 = 0;
        let mut last_emit = Instant::now();

        on_progress(UpdateProgressEvent {
            downloaded_bytes: 0,
            total_bytes,
            progress: 0.0,
        });

        while let Some(chunk) = resp.chunk().await.map_err(|e| {
            let _ = std::fs::remove_file(&target_path);
            AuraUiError::new(
                ErrorKind::ServerUnavailable,
                "update_stream_failed",
                format!("Telechargement interrompu : {e}"),
                true,
            )
        })? {
            if let Err(e) = file.write_all(&chunk).await {
                let _ = std::fs::remove_file(&target_path);
                return Err(AuraUiError::new(
                    ErrorKind::Storage,
                    "update_write_failed",
                    format!("Erreur d'ecriture disque : {e}"),
                    false,
                ));
            }
            hasher.update(&chunk);
            downloaded_bytes = downloaded_bytes.saturating_add(chunk.len() as u64);

            if last_emit.elapsed().as_millis() >= 100
                || total_bytes.is_some_and(|total| downloaded_bytes >= total)
            {
                last_emit = Instant::now();
                let progress = match total_bytes {
                    Some(total) if total > 0 => {
                        (downloaded_bytes as f32 / total as f32).clamp(0.0, 1.0)
                    }
                    _ => 0.0,
                };
                on_progress(UpdateProgressEvent {
                    downloaded_bytes,
                    total_bytes,
                    progress,
                });
            }
        }

        file.flush().await.map_err(|e| {
            let _ = std::fs::remove_file(&target_path);
            AuraUiError::new(
                ErrorKind::Storage,
                "update_flush_failed",
                format!("Impossible de finaliser le fichier : {e}"),
                false,
            )
        })?;
        drop(file);

        let actual_sha = hex::encode(hasher.finalize());
        if actual_sha != expected_sha {
            let _ = std::fs::remove_file(&target_path);
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "sha256_mismatch",
                "Verification SHA-256 echouee : fichier supprime par securite.",
                true,
            ));
        }

        on_progress(UpdateProgressEvent {
            downloaded_bytes,
            total_bytes: total_bytes.or(Some(downloaded_bytes)),
            progress: 1.0,
        });

        Ok(target_path)
    }

    pub async fn upload_youtube_cookies(&self, cookies_text: &str) -> Result<(), AuraUiError> {
        let trimmed = cookies_text.trim();
        if trimmed.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "empty_cookies",
                "Collez une session YouTube au format Netscape avant l'envoi.",
                false,
            ));
        }
        let body = serde_json::json!({ "cookies_text": trimmed });
        let _: serde_json::Value = self
            .api_json(Method::POST, "/me/settings/cookies", Some(&body))
            .await?;
        Ok(())
    }

    pub async fn add_track_to_playlist(
        &self,
        playlist_id: &str,
        track_id: &str,
        position: i64,
        context_type: Option<&str>,
        context_id: Option<&str>,
    ) -> Result<PlaylistItem, AuraUiError> {
        let path = format!("/me/playlists/{}/tracks", url_encode_segment(playlist_id));
        let body = serde_json::json!({
            "id": Uuid::new_v4().to_string(),
            "track_id": track_id,
            "position": position,
            "added_from_context_type": context_type,
            "added_from_context_id": context_id,
        });
        self.api_json(Method::POST, &path, Some(&body)).await
    }

    pub async fn remove_track_from_playlist(
        &self,
        playlist_id: &str,
        track_id: &str,
    ) -> Result<(), AuraUiError> {
        let path = format!(
            "/me/playlists/{}/tracks/{}",
            url_encode_segment(playlist_id),
            url_encode_segment(track_id)
        );
        let _: serde_json::Value = self.api_json(Method::DELETE, &path, None::<&()>).await?;
        Ok(())
    }

    pub async fn update_track_metadata(
        &self,
        track_id: &str,
        input: &UpdateTrackMetadataInput,
    ) -> Result<serde_json::Value, AuraUiError> {
        if input.title.trim().is_empty() || input.artist_name.trim().is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "invalid_metadata",
                "Le titre et l'artiste sont requis.",
                false,
            ));
        }
        let path = format!("/me/sync/files/{}/metadata", url_encode_segment(track_id));
        self.api_json(Method::PUT, &path, Some(input)).await
    }

    pub async fn delete_cloud_track(&self, track_id: &str) -> Result<(), AuraUiError> {
        let path = format!("/me/sync/files/{}", url_encode_segment(track_id));
        let _: serde_json::Value = self.api_json(Method::DELETE, &path, None::<&()>).await?;
        Ok(())
    }

    pub async fn get_audio_candidates(
        &self,
        artist: Option<&str>,
        title: Option<&str>,
        query: Option<&str>,
        limit: usize,
    ) -> Result<Vec<YtmCandidate>, AuraUiError> {
        let mut params: Vec<(&str, String)> = vec![("limit", limit.clamp(1, 20).to_string())];
        if let Some(a) = artist.map(str::trim).filter(|s| !s.is_empty()) {
            params.push(("artist", a.to_string()));
        }
        if let Some(t) = title.map(str::trim).filter(|s| !s.is_empty()) {
            params.push(("title", t.to_string()));
        }
        if let Some(q) = query.map(str::trim).filter(|s| !s.is_empty()) {
            params.push(("query", q.to_string()));
        }
        let encoded_url = url::Url::parse_with_params("https://placeholder.local/downloads/candidates", &params)
            .map_err(|e| {
                AuraUiError::new(
                    ErrorKind::Validation,
                    "invalid_candidates_query",
                    format!("Parametres de recherche invalides : {e}"),
                    false,
                )
            })?;
        let path_with_query = format!(
            "/downloads/candidates?{}",
            encoded_url.query().unwrap_or_default()
        );
        let resp: CandidatesQueryResponse = self
            .api_json(Method::GET, &path_with_query, None::<&()>)
            .await?;
        Ok(resp.items)
    }

    pub async fn reassign_track_audio(
        &self,
        input: &ReassignAudioInput,
    ) -> Result<DownloadCreateResponse, AuraUiError> {
        self.api_json(Method::POST, "/downloads/reassign", Some(input))
            .await
    }

    pub async fn search_online(&self, query: String) -> Result<SearchResponseData, AuraUiError> {
        let trimmed = query.trim().to_string();
        if trimmed.chars().count() < 3 {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "query_too_short",
                "Saisissez au moins 3 caracteres pour la recherche en ligne.",
                false,
            ));
        }
        let encoded_url = url::Url::parse_with_params(
            "https://placeholder.local/search",
            &[
                ("q", trimmed.as_str()),
                ("limit_tracks", "20"),
                ("limit_artists", "8"),
                ("limit_albums", "8"),
            ],
        )
        .map_err(|e| {
            AuraUiError::new(
                ErrorKind::Validation,
                "invalid_query",
                format!("Requete invalide : {e}"),
                false,
            )
        })?;
        let path_with_query = format!(
            "/search?{}",
            encoded_url.query().unwrap_or_default()
        );
        self.api_json(Method::GET, &path_with_query, None::<&()>).await
    }

    pub async fn set_track_like(
        &self,
        track_id: &str,
        liked: bool,
    ) -> Result<LikeRecord, AuraUiError> {
        let path = format!("/me/tracks/{}/like", url_encode_segment(track_id));
        if liked {
            let body = EmptyLikeBody {};
            self.api_json(Method::PUT, &path, Some(&body)).await
        } else {
            self.api_json(Method::DELETE, &path, None::<&()>).await
        }
    }

    pub async fn save_playback_snapshot(
        &self,
        snapshot: &PlaybackSnapshot,
    ) -> Result<PlaybackSnapshot, AuraUiError> {
        self.api_json(Method::PUT, "/me/playback-snapshot", Some(snapshot))
            .await
    }

    pub async fn download_authenticated_track(
        &self,
        track_id: &str,
    ) -> Result<(Vec<u8>, Option<String>), AuraUiError> {
        let (cfg, initial_token) = self.require_auth_context().await?;
        let url = format!(
            "{}/me/sync/files/{}",
            cfg.api_base_url,
            url_encode_segment(track_id)
        );

        let resp = self
            .stream_http
            .get(&url)
            .header(AUTHORIZATION, format!("Bearer {initial_token}"))
            .send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[&initial_token]))?;

        let final_resp = if resp.status() == StatusCode::UNAUTHORIZED {
            let refreshed = self.refresh_session_single_flight(&initial_token).await?;
            self.stream_http
                .get(&url)
                .header(AUTHORIZATION, format!("Bearer {refreshed}"))
                .send()
                .await
                .map_err(|e| map_reqwest_error(&e, &[&refreshed]))?
        } else {
            resp
        };

        let status = final_resp.status();
        let content_type = final_resp
            .headers()
            .get(reqwest::header::CONTENT_TYPE)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());

        if status == StatusCode::UNAUTHORIZED || status == StatusCode::FORBIDDEN {
            return Err(AuraUiError::new(
                ErrorKind::Unauthorized,
                "stream_unauthorized",
                "Session expiree pour l'acces au flux audio.",
                false,
            ));
        }
        if status == StatusCode::NOT_FOUND {
            return Err(AuraUiError::new(
                ErrorKind::Stream,
                "track_not_in_cloud",
                "Ce morceau n'est plus present dans votre bibliotheque Cloud.",
                false,
            ));
        }
        if !status.is_success() {
            return Err(AuraUiError::new(
                ErrorKind::ServerUnavailable,
                format!("http_{}", status.as_u16()),
                format!("Le serveur audio a repondu HTTP {status}."),
                status.is_server_error(),
            ));
        }

        let bytes = final_resp.bytes().await.map_err(|e| {
            AuraUiError::new(
                ErrorKind::Stream,
                "stream_read_failed",
                format!("Interruption pendant le telechargement du flux : {e}"),
                true,
            )
        })?;

        Ok((bytes.to_vec(), content_type))
    }

    async fn api_json<T: DeserializeOwned>(
        &self,
        method: Method,
        path: &str,
        json_body: Option<&impl Serialize>,
    ) -> Result<T, AuraUiError> {
        let (cfg, initial_token) = self.require_auth_context().await?;
        let url = format!("{}{}", cfg.api_base_url, path);

        let resp = self
            .send_authorized_json(&method, &url, &initial_token, json_body)
            .await?;

        let final_resp = if resp.status() == StatusCode::UNAUTHORIZED {
            let refreshed_token = self.refresh_session_single_flight(&initial_token).await?;
            self.send_authorized_json(&method, &url, &refreshed_token, json_body)
                .await?
        } else {
            resp
        };

        let status = final_resp.status();
        let body = final_resp.text().await.unwrap_or_default();

        if status == StatusCode::UNAUTHORIZED {
            self.handle_hard_session_expiry("Session expiree : reconnectez-vous.").await;
            return Err(AuraUiError::new(
                ErrorKind::Unauthorized,
                "session_expired",
                "Votre session a expire. Reconnectez-vous dans Parametres.",
                false,
            ));
        }

        let safe_body = redact_secrets(&body, &[&initial_token]);
        if !status.is_success() {
            return Err(parse_http_error(status, &safe_body));
        }

        let envelope: ResponseEnvelope<T> = serde_json::from_str(&body).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Unknown,
                "json_decode_failed",
                format!("Reponse serveur inattendue ({path}) : {e}"),
                false,
            )
        })?;

        if let Some(err) = envelope.error {
            return Err(AuraUiError::new(
                if status.is_server_error() {
                    ErrorKind::ServerUnavailable
                } else {
                    ErrorKind::Unknown
                },
                err.code,
                err.message,
                err.retryable,
            ));
        }

        envelope.data.ok_or_else(|| {
            AuraUiError::new(
                ErrorKind::Unknown,
                "empty_envelope_data",
                format!("Aucune donnee retournee pour {path}."),
                false,
            )
        })
    }

    async fn send_authorized_json(
        &self,
        method: &Method,
        url: &str,
        bearer_token: &str,
        json_body: Option<&impl Serialize>,
    ) -> Result<reqwest::Response, AuraUiError> {
        let mut req = self
            .http
            .request(method.clone(), url)
            .header(AUTHORIZATION, format!("Bearer {bearer_token}"));
        if let Some(payload) = json_body {
            req = req.json(payload);
        }
        req.send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[bearer_token]))
    }

    async fn require_auth_context(&self) -> Result<(ResolvedRuntimeConfig, String), AuraUiError> {
        let vault = self.read_vault().await?;
        let cfg = resolve_runtime_config(&vault);
        if cfg.api_base_url.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "missing_api_url",
                "URL du backend non configuree. Ouvrez Parametres pour la saisir.",
                false,
            ));
        }
        let session = vault.session.ok_or_else(|| {
            AuraUiError::new(
                ErrorKind::Unauthorized,
                "not_authenticated",
                "Connectez-vous a votre compte AURA pour acceder a votre bibliotheque Cloud.",
                false,
            )
        })?;
        if session.access_token.is_empty() {
            return Err(AuraUiError::new(
                ErrorKind::Unauthorized,
                "empty_token",
                "Session locale vide. Connectez-vous a nouveau.",
                false,
            ));
        }
        Ok((cfg, session.access_token))
    }

    async fn refresh_session_single_flight(&self, failed_token: &str) -> Result<String, AuraUiError> {
        let _refresh_guard = self.refresh_lock.lock().await;
        let vault = self.read_vault().await?;
        let cfg = resolve_runtime_config(&vault);
        let current_session = vault.session.ok_or_else(|| {
            AuraUiError::new(
                ErrorKind::Unauthorized,
                "session_missing",
                "Session introuvable. Reconnectez-vous.",
                false,
            )
        })?;

        if !current_session.access_token.is_empty() && current_session.access_token != failed_token {
            return Ok(current_session.access_token);
        }
        if current_session.refresh_token.is_empty()
            || cfg.supabase_url.is_empty()
            || cfg.supabase_anon_key.is_empty()
        {
            self.handle_hard_session_expiry("Session expiree : rafraichissement impossible.").await;
            return Err(AuraUiError::new(
                ErrorKind::Unauthorized,
                "refresh_unavailable",
                "Session expiree. Reconnectez-vous dans Parametres.",
                false,
            ));
        }

        let refresh_url = format!("{}/auth/v1/token?grant_type=refresh_token", cfg.supabase_url);
        let resp = self
            .http
            .post(&refresh_url)
            .header("apikey", &cfg.supabase_anon_key)
            .header(CONTENT_TYPE, "application/json")
            .json(&serde_json::json!({
                "refresh_token": current_session.refresh_token,
            }))
            .send()
            .await
            .map_err(|e| map_reqwest_error(&e, &[&current_session.refresh_token, &cfg.supabase_anon_key]))?;

        let status = resp.status();
        let body = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            if status == StatusCode::BAD_REQUEST
                || status == StatusCode::UNAUTHORIZED
                || status == StatusCode::FORBIDDEN
            {
                self.handle_hard_session_expiry("Session expiree : veuillez vous reconnecter.").await;
                return Err(AuraUiError::new(
                    ErrorKind::Unauthorized,
                    "refresh_rejected",
                    "Votre session a expire ou ete revoquee. Reconnectez-vous.",
                    false,
                ));
            }
            return Err(AuraUiError::new(
                ErrorKind::ServerUnavailable,
                "refresh_temporary_error",
                format!("Service d'authentification indisponible ({status})."),
                true,
            ));
        }

        let parsed: SupabaseTokenResponse = serde_json::from_str(&body).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Unknown,
                "refresh_parse_error",
                format!("Reponse de renouvellement invalide : {e}"),
                false,
            )
        })?;
        let new_session = build_stored_session(parsed, current_session.email.clone())?;
        let new_token = new_session.access_token.clone();
        {
            let _vault_guard = self.vault_lock.lock().await;
            let mut latest_vault = self.vault_store.load()?;
            latest_vault.session = Some(new_session);
            self.vault_store.save(&latest_vault)?;
        }
        *self.last_auth_reason.write().await = None;
        Ok(new_token)
    }

    async fn handle_hard_session_expiry(&self, reason: &str) {
        {
            let _guard = self.vault_lock.lock().await;
            if let Ok(mut vault) = self.vault_store.load() {
                vault.session = None;
                let _ = self.vault_store.save(&vault);
            }
        }
        *self.last_auth_reason.write().await = Some(reason.to_string());
    }
}

fn build_stored_session(
    resp: SupabaseTokenResponse,
    fallback_email: Option<String>,
) -> Result<StoredSession, AuraUiError> {
    let access_token = resp.access_token.unwrap_or_default();
    let refresh_token = resp.refresh_token.unwrap_or_default();
    if access_token.is_empty() || refresh_token.is_empty() {
        return Err(AuraUiError::new(
            ErrorKind::Unauthorized,
            "incomplete_tokens",
            "Jetons de session absents dans la reponse d'authentification.",
            false,
        ));
    }

    let jwt_claims = decode_jwt_claims(&access_token);
    let user_id = resp
        .user
        .as_ref()
        .and_then(|u| u.id.clone())
        .or_else(|| jwt_claims.as_ref().and_then(|c| c.sub.clone()))
        .unwrap_or_default();

    if user_id.is_empty() {
        return Err(AuraUiError::new(
            ErrorKind::Unauthorized,
            "missing_user_id",
            "Identifiant utilisateur introuvable dans le jeton.",
            false,
        ));
    }

    let email = resp
        .user
        .and_then(|u| u.email)
        .or_else(|| jwt_claims.as_ref().and_then(|c| c.email.clone()))
        .or(fallback_email);

    let expires_at_epoch_s = jwt_claims
        .and_then(|c| c.exp)
        .or_else(|| resp.expires_in.map(|sec| epoch_now_s().saturating_add(sec)));

    Ok(StoredSession {
        access_token,
        refresh_token,
        user_id,
        email,
        expires_at_epoch_s,
    })
}

#[derive(Deserialize)]
struct JwtClaims {
    sub: Option<String>,
    email: Option<String>,
    exp: Option<u64>,
}

fn decode_jwt_claims(token: &str) -> Option<JwtClaims> {
    let payload_b64 = token.split('.').nth(1)?;
    let decoded = URL_SAFE_NO_PAD.decode(payload_b64).ok()?;
    serde_json::from_slice::<JwtClaims>(&decoded).ok()
}

fn mix_prefix(kind: &str) -> Result<&'static str, AuraUiError> {
    match kind {
        "weekly" => Ok("/me/weekly-mix"),
        "artist_exploration" => Ok("/me/artist-exploration"),
        _ => Err(AuraUiError::new(
            ErrorKind::Validation,
            "invalid_mix_kind",
            format!("Type de mix inconnu : {kind}"),
            false,
        )),
    }
}

fn non_empty_or(val: Option<String>, fallback: &str) -> String {
    match val {
        Some(s) if !s.trim().is_empty() => s.trim().to_string(),
        _ => fallback.to_string(),
    }
}

fn url_encode_segment(raw: &str) -> String {
    url::form_urlencoded::byte_serialize(raw.as_bytes())
        .collect::<String>()
        .replace('+', "%20")
}

fn extract_supabase_error_message(body: &str) -> Option<String> {
    let val: serde_json::Value = serde_json::from_str(body).ok()?;
    for key in ["error_description", "msg", "message", "error"] {
        if let Some(s) = val.get(key).and_then(|v| v.as_str()) {
            if !s.trim().is_empty() {
                return Some(s.trim().to_string());
            }
        }
    }
    None
}

fn parse_http_error(status: StatusCode, safe_body: &str) -> AuraUiError {
    if let Ok(env) = serde_json::from_str::<ResponseEnvelope<serde_json::Value>>(safe_body) {
        if let Some(err) = env.error {
            let kind = if status == StatusCode::UNAUTHORIZED {
                ErrorKind::Unauthorized
            } else if status.is_server_error() {
                ErrorKind::ServerUnavailable
            } else {
                ErrorKind::Unknown
            };
            return AuraUiError::new(kind, err.code, err.message, err.retryable);
        }
    }
    if let Ok(val) = serde_json::from_str::<serde_json::Value>(safe_body) {
        if let Some(detail) = val.get("detail").and_then(|v| v.as_str()) {
            return AuraUiError::new(
                if status.is_server_error() {
                    ErrorKind::ServerUnavailable
                } else {
                    ErrorKind::Unknown
                },
                format!("http_{}", status.as_u16()),
                detail.to_string(),
                status.is_server_error(),
            );
        }
    }
    AuraUiError::new(
        if status.is_server_error() {
            ErrorKind::ServerUnavailable
        } else {
            ErrorKind::Unknown
        },
        format!("http_{}", status.as_u16()),
        format!("Erreur serveur HTTP {status}"),
        status.is_server_error(),
    )
}

fn classify_reqwest_message(err: &reqwest::Error) -> String {
    if err.is_timeout() {
        "Le serveur AURA met trop de temps a repondre (delai depasse).".to_string()
    } else if err.is_connect() {
        "Impossible de joindre le serveur AURA. Verifiez votre connexion reseau ou l'URL backend."
            .to_string()
    } else {
        "Erreur reseau lors de la communication avec le serveur AURA.".to_string()
    }
}

fn map_reqwest_error(err: &reqwest::Error, secrets: &[&str]) -> AuraUiError {
    let raw = err.to_string();
    let _safe = redact_secrets(&raw, secrets);
    let kind = if err.is_connect() {
        ErrorKind::Offline
    } else if err.is_timeout() {
        ErrorKind::ServerUnavailable
    } else {
        ErrorKind::ServerUnavailable
    };
    AuraUiError::new(kind, "network_unavailable", classify_reqwest_message(err), true)
}

pub type SharedApiClient = Arc<AuraApiClient>;

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    async fn spawn_mock_server(handler: fn(String) -> String) -> (String, tokio::task::JoinHandle<()>) {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let handle = tokio::spawn(async move {
            for _ in 0..8 {
                if let Ok((mut socket, _)) = listener.accept().await {
                    let mut buf = vec![0u8; 8192];
                    let n = socket.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]).to_string();
                    let resp = handler(req);
                    let _ = socket.write_all(resp.as_bytes()).await;
                }
            }
        });
        (format!("http://127.0.0.1:{}", addr.port()), handle)
    }

    #[tokio::test]
    async fn refresh_token_retries_401_and_loads_cloud_library() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));

        let (base_url, _server) = spawn_mock_server(|req| {
            let first_line = req.lines().next().unwrap_or("");
            if first_line.starts_with("POST /auth/v1/token?grant_type=refresh_token") {
                let body = serde_json::json!({
                    "access_token": "fresh.jwt.token",
                    "refresh_token": "fresh-refresh-token",
                    "expires_in": 3600,
                    "user": { "id": "user-1", "email": "user@aura.test" }
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/sync/files") {
                if req.contains("Bearer expired.jwt.token") {
                    let body = r#"{"detail":"Token expired"}"#;
                    format!(
                        "HTTP/1.1 401 Unauthorized\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        body.len(),
                        body
                    )
                } else {
                    let body = serde_json::json!({
                        "data": {
                            "items": [{
                                "track_id": "t-1",
                                "synced": true,
                                "size_bytes": 1024,
                                "mime_type": "audio/mpeg",
                                "title": "Midnight Pulse",
                                "artist_name": "AURA Artist",
                                "album_title": "Test Album",
                                "duration_ms": 180000
                            }]
                        },
                        "error": null
                    })
                    .to_string();
                    format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        body.len(),
                        body
                    )
                }
            } else if first_line.starts_with("GET /me/likes") || first_line.starts_with("GET /me/playlists") {
                let body = r#"{"data":[],"error":null}"#;
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/playback-snapshot") {
                let body = r#"{"data":null,"error":null}"#;
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else {
                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_string()
            }
        })
        .await;

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url.clone()),
                supabase_anon_key: Some("anon-key-test".to_string()),
                session: Some(StoredSession {
                    access_token: "expired.jwt.token".to_string(),
                    refresh_token: "old-refresh-token".to_string(),
                    user_id: "user-1".to_string(),
                    email: Some("user@aura.test".to_string()),
                    expires_at_epoch_s: Some(100),
                }),
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store.clone()).unwrap();
        let library = client.bootstrap_library().await.unwrap();
        assert_eq!(library.tracks.len(), 1);
        assert_eq!(library.tracks[0].title, "Midnight Pulse");

        let persisted = store.load().unwrap().session.unwrap();
        assert_eq!(persisted.access_token, "fresh.jwt.token");
    }

    #[tokio::test]
    async fn health_check_reports_unavailable_explicitly_when_connection_refused() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let dead_port = listener.local_addr().unwrap().port();
        drop(listener);

        store
            .save(&VaultData {
                api_base_url: Some(format!("http://127.0.0.1:{dead_port}")),
                ..Default::default()
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        let health = client.check_health().await.unwrap();
        assert!(!health.ok);
        assert!(!health.message.is_empty());
    }

    #[tokio::test]
    async fn search_online_handles_main_nullable_fields_and_aliases() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));

        let (base_url, _server) = spawn_mock_server(|req| {
            let first_line = req.lines().next().unwrap_or("");
            if first_line.starts_with("GET /search") {
                let body = serde_json::json!({
                    "data": {
                        "query": "bekar",
                        "best_match": {
                            "kind": "artist",
                            "item": {
                                "id": "aura:artist:deezer:123",
                                "name": "Bekar",
                                "picture_uri": "https://cdn.example/art.jpg"
                            }
                        },
                        "tracks": [{
                            "id": "aura:track:deezer:456",
                            "title": "400 pas",
                            "display_artist_name": "Bekar, Guest",
                            "display_album_title": "Mirasierra",
                            "duration_ms": null,
                            "cover_uri": "https://cdn.example/cov.jpg",
                            "artist_id": "aura:artist:deezer:123",
                            "album_id": "aura:album:deezer:789",
                            "is_explicit": null,
                            "is_liked": false,
                            "is_available_in_cloud": true,
                            "isrc": "fr-9w1-26-00001",
                            "artists": [{
                                "id": "aura:artist:deezer:123",
                                "name": "Bekar",
                                "provider": "deezer",
                                "provider_id": "123",
                                "role": "primary"
                            }]
                        }],
                        "artists": [{
                            "id": "aura:artist:deezer:123",
                            "name": "Bekar",
                            "picture_uri": "https://cdn.example/art.jpg"
                        }],
                        "albums": [{
                            "id": "aura:album:deezer:789",
                            "title": "Mirasierra",
                            "primary_artist_name": "Bekar",
                            "cover_uri": "https://cdn.example/cov.jpg",
                            "release_date": "2023-06-09",
                            "track_count": 14,
                            "release_type": "album"
                        }]
                    },
                    "error": null
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else {
                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_string()
            }
        })
        .await;

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url),
                supabase_anon_key: Some("anon".to_string()),
                session: Some(StoredSession {
                    access_token: "jwt-ok".to_string(),
                    refresh_token: "ref".to_string(),
                    user_id: "user-1".to_string(),
                    email: None,
                    expires_at_epoch_s: None,
                }),
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        let res = client.search_online("bekar".to_string()).await.unwrap();
        assert_eq!(res.tracks.len(), 1);
        assert!(!res.tracks[0].is_explicit);
        assert_eq!(res.tracks[0].duration_ms, None);
        assert_eq!(res.tracks[0].isrc.as_deref(), Some("FR9W12600001"));
        assert_eq!(res.tracks[0].artists.len(), 1);
        assert_eq!(
            res.artists[0].picture_uri.as_deref(),
            Some("https://cdn.example/art.jpg")
        );
        assert_eq!(res.albums[0].primary_artist_name.as_deref(), Some("Bekar"));
    }

    #[tokio::test]
    async fn bootstrap_uses_playlist_snapshot_and_preserves_discovery_visibility() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));

        let (base_url, _server) = spawn_mock_server(|req| {
            let first_line = req.lines().next().unwrap_or("");
            if first_line.starts_with("GET /me/sync/files") {
                let body = serde_json::json!({
                    "data": {
                        "items": [
                            {
                                "track_id": "t-vis",
                                "synced": true,
                                "title": "Visible",
                                "artist_name": "Tyler, The Creator",
                                "artists": [{"id": "a-1", "name": "Tyler, The Creator", "role": "primary"}],
                                "isrc": "US1A29912345",
                                "uploaded_at": "2026-10-01T10:00:00Z",
                                "updated_at": "2026-12-10T10:00:00Z",
                                "library_visible": true
                            },
                            {
                                "track_id": "t-hidden",
                                "synced": true,
                                "title": "Discovery Only",
                                "artist_name": "Guest",
                                "library_visible": false
                            }
                        ]
                    },
                    "error": null
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/playlists/snapshot") {
                let body = serde_json::json!({
                    "data": {
                        "user_id": "user-1",
                        "contract_version": 1,
                        "revision": 2,
                        "playlist_count": 1,
                        "item_count": 1,
                        "playlists": [{
                            "id": "pl-1",
                            "user_id": "user-1",
                            "name": "Mix Synced",
                            "cover_uri": null,
                            "is_pinned": false,
                            "created_at": "2026-11-01T00:00:00Z",
                            "updated_at": "2026-12-01T00:00:00Z",
                            "source_provider": "spotify",
                            "source_external_id": "abc123",
                            "source_revision": 4,
                            "last_refresh": {
                                "request_id": "req-1",
                                "source_revision": 4,
                                "completed_at": "2026-12-01T00:00:00Z",
                                "added_count": 1,
                                "excluded_count": 0,
                                "present_count": 1,
                                "source_added_at_by_item": {"pi-1": "2025-05-01T10:00:00Z"},
                                "isrc_conflicts": []
                            },
                            "items": [{
                                "id": "pi-1",
                                "playlist_id": "pl-1",
                                "track_id": "t-vis",
                                "position": 0,
                                "added_at": "2026-11-01T00:00:00Z",
                                "source_metadata": {
                                    "isrc": "US1A29912345",
                                    "provider": "spotify",
                                    "provider_id": "sp1",
                                    "title": "Visible",
                                    "artist": "Tyler, The Creator",
                                    "source_added_at": "2025-05-01T10:00:00Z"
                                }
                            }]
                        }]
                    },
                    "error": null
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/likes") {
                let body = r#"{"data":[{"track_id":"t-vis","liked_at":"2026-11-20T09:30:00Z"}],"error":null}"#;
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/playback-snapshot") {
                let body = r#"{"data":null,"error":null}"#;
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else {
                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_string()
            }
        })
        .await;

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url),
                supabase_anon_key: Some("anon".to_string()),
                session: Some(StoredSession {
                    access_token: "jwt-ok".to_string(),
                    refresh_token: "ref".to_string(),
                    user_id: "user-1".to_string(),
                    email: None,
                    expires_at_epoch_s: None,
                }),
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        let boot = client.bootstrap_library().await.unwrap();
        assert_eq!(boot.tracks.len(), 2);
        let vis = boot.tracks.iter().find(|t| t.id == "t-vis").unwrap();
        let hid = boot.tracks.iter().find(|t| t.id == "t-hidden").unwrap();
        assert!(vis.library_visible);
        assert!(!hid.library_visible);
        assert_eq!(vis.isrc.as_deref(), Some("US1A29912345"));
        assert_eq!(vis.uploaded_at.as_deref(), Some("2026-10-01T10:00:00Z"));
        assert_eq!(vis.updated_at.as_deref(), Some("2026-12-10T10:00:00Z"));
        assert_eq!(
            boot.liked_at_by_track_id.get("t-vis").map(String::as_str),
            Some("2026-11-20T09:30:00Z")
        );
        assert_eq!(boot.playlists.len(), 1);
        assert_eq!(
            boot.playlists[0].items[0]
                .source_metadata
                .as_ref()
                .and_then(|m| m.source_added_at.as_deref()),
            Some("2025-05-01T10:00:00Z")
        );
    }

    #[tokio::test]
    async fn discovery_mix_and_artist_exploration_endpoints_deserialize() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));

        let (base_url, _server) = spawn_mock_server(|req| {
            let first_line = req.lines().next().unwrap_or("");
            if first_line.starts_with("GET /me/artist-exploration/procedure") {
                let body = serde_json::json!({
                    "data": {
                        "available": true,
                        "week": "2026-W50",
                        "status": "ready",
                        "events": [{"phase": "profile", "title": "Graines", "items": [{"title": "Bekar", "reason": "Favoris"}]}],
                        "selected": [{"id": "t-1", "title": "Track 1", "artist": "Bekar", "available": true}]
                    },
                    "error": null
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("GET /me/artist-exploration") {
                let body = serde_json::json!({
                    "data": {
                        "kind": "artist_exploration",
                        "status": "ready",
                        "ready_count": 30,
                        "total": 30,
                        "week": "2026-W50",
                        "coverage": [{"id": "a1", "name": "Bekar", "known": 10, "total": 40, "complete": true, "fresh": true}],
                        "quotas": {"A": 12, "B": 12, "C": 6},
                        "target_quotas": {"A": 12, "B": 12, "C": 6},
                        "tracks": [{
                            "id": "t-1",
                            "title": "New Discovery",
                            "artist_name": "Bekar",
                            "library_visible": false,
                            "feedback": 0,
                            "layer": "A",
                            "reason": "Couche A"
                        }]
                    },
                    "error": null
                })
                .to_string();
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else if first_line.starts_with("POST /me/artist-exploration/feedback") {
                let body = r#"{"data":{"eligible":true,"value":1},"error":null}"#;
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            } else {
                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_string()
            }
        })
        .await;

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url),
                supabase_anon_key: Some("anon".to_string()),
                session: Some(StoredSession {
                    access_token: "jwt-ok".to_string(),
                    refresh_token: "ref".to_string(),
                    user_id: "user-1".to_string(),
                    email: None,
                    expires_at_epoch_s: None,
                }),
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        let mix = client
            .get_discovery_mix("artist_exploration")
            .await
            .unwrap();
        assert_eq!(mix.kind.as_deref(), Some("artist_exploration"));
        assert_eq!(mix.coverage.len(), 1);
        assert_eq!(mix.quotas.get("A"), Some(&12));
        assert_eq!(mix.tracks[0].layer.as_deref(), Some("A"));

        let proc_view = client
            .get_discovery_procedure("artist_exploration")
            .await
            .unwrap();
        assert!(proc_view.available);
        assert_eq!(proc_view.events.len(), 1);

        let fb = client
            .set_discovery_feedback("artist_exploration", "t-1", 1)
            .await
            .unwrap();
        assert!(fb.eligible);
        assert_eq!(fb.value, 1);
    }

    #[tokio::test]
    async fn ota_update_check_and_binary_sha256_verification() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));
        let payload_bytes: &'static [u8] = b"AURA-MOCK-NSIS-SETUP-PAYLOAD";
        let valid_sha = hex::encode(Sha256::digest(payload_bytes));

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let base_url = format!("http://127.0.0.1:{}", addr.port());
        let valid_sha_srv = valid_sha.clone();
        tokio::spawn(async move {
            for _ in 0..8 {
                if let Ok((mut socket, _)) = listener.accept().await {
                    let mut buf = vec![0u8; 8192];
                    let n = socket.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]).to_string();
                    let first_line = req.lines().next().unwrap_or("");
                    if first_line.starts_with("GET /app/version?platform=desktop") {
                        let body = serde_json::json!({
                            "data": {
                                "version_code": 5,
                                "version_name": "0.5.0",
                                "download_url": "/app/updates/desktop/AURA_0.5.0_x64-setup.exe",
                                "sha256": valid_sha_srv,
                                "release_notes": "Nouvelles fonctionnalites Desktop.",
                                "min_supported_version": 3
                            },
                            "error": null
                        })
                        .to_string();
                        let resp = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                            body.len(),
                            body
                        );
                        let _ = socket.write_all(resp.as_bytes()).await;
                    } else if first_line.starts_with("GET /app/updates/desktop/AURA_0.5.0_x64-setup.exe") {
                        let header = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                            payload_bytes.len()
                        );
                        let _ = socket.write_all(header.as_bytes()).await;
                        let _ = socket.write_all(payload_bytes).await;
                    } else {
                        let _ = socket
                            .write_all(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .await;
                    }
                }
            }
        });

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url),
                supabase_anon_key: Some("anon".to_string()),
                session: None,
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        let check = client.check_app_update().await.unwrap();
        assert!(check.update_available);
        assert!(check.is_mandatory);
        let latest = check.latest.clone().unwrap();
        assert_eq!(latest.version_name, "0.5.0");

        let mut progress_events = Vec::new();
        let downloaded = client
            .download_update_binary(&latest, dir.path(), |ev| progress_events.push(ev))
            .await
            .unwrap();
        assert!(downloaded.exists());
        assert_eq!(std::fs::read(&downloaded).unwrap(), payload_bytes);
        assert!(!progress_events.is_empty());
        assert_eq!(progress_events.last().unwrap().progress, 1.0);

        let mut tampered = latest.clone();
        tampered.sha256 = "0".repeat(64);
        let err = client
            .download_update_binary(&tampered, dir.path(), |_| {})
            .await
            .unwrap_err();
        assert_eq!(err.code, "sha256_mismatch");
        assert!(!dir.path().join("aura-update.exe").exists());
    }

    #[tokio::test]
    async fn track_menu_playlist_metadata_candidates_and_cookies_endpoints() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));

        let (base_url, _server) = spawn_mock_server(|req| {
            let first_line = req.lines().next().unwrap_or("");
            let json_resp = |body: String| {
                format!(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                    body.len(),
                    body
                )
            };
            if first_line.starts_with("POST /me/settings/cookies") {
                json_resp(r#"{"data":{"success":true},"error":null}"#.to_string())
            } else if first_line.starts_with("POST /me/playlists/pl-1/tracks") {
                json_resp(
                    serde_json::json!({
                        "data": {
                            "id": "pi-new",
                            "playlist_id": "pl-1",
                            "track_id": "trk-1",
                            "position": 0,
                            "added_at": "2026-12-13T10:00:00Z"
                        },
                        "error": null
                    })
                    .to_string(),
                )
            } else if first_line.starts_with("DELETE /me/playlists/pl-1/tracks/trk-1") {
                json_resp(r#"{"data":[],"error":null}"#.to_string())
            } else if first_line.starts_with("PUT /me/sync/files/trk-1/metadata") {
                json_resp(r#"{"data":{"track_id":"trk-1"},"error":null}"#.to_string())
            } else if first_line.starts_with("DELETE /me/sync/files/trk-1") {
                json_resp(r#"{"data":{"deleted":true},"error":null}"#.to_string())
            } else if first_line.starts_with("GET /downloads/candidates") {
                json_resp(
                    serde_json::json!({
                        "data": {
                            "items": [{
                                "video_id": "yt123",
                                "title": "Midnight Pulse",
                                "artist": "Lumen",
                                "album": "Horizon",
                                "duration": "3:15",
                                "cover_uri": null
                            }]
                        },
                        "error": null
                    })
                    .to_string(),
                )
            } else if first_line.starts_with("POST /downloads/reassign") {
                json_resp(
                    r#"{"data":{"job_id":"job-99","track_id":"trk-1","status":"queued"},"error":null}"#
                        .to_string(),
                )
            } else {
                "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    .to_string()
            }
        })
        .await;

        store
            .save(&VaultData {
                api_base_url: Some(base_url.clone()),
                supabase_url: Some(base_url),
                supabase_anon_key: Some("anon".to_string()),
                session: Some(StoredSession {
                    access_token: "jwt-ok".to_string(),
                    refresh_token: "ref".to_string(),
                    user_id: "user-1".to_string(),
                    email: None,
                    expires_at_epoch_s: None,
                }),
                preferences: None,
            })
            .unwrap();

        let client = AuraApiClient::new(store).unwrap();
        client
            .upload_youtube_cookies("# Netscape HTTP Cookie File\n.youtube.com\tTRUE\t/\tTRUE\t0\tSID\tval")
            .await
            .unwrap();
        let item = client
            .add_track_to_playlist("pl-1", "trk-1", 0, Some("LIBRARY"), None)
            .await
            .unwrap();
        assert_eq!(item.id, "pi-new");
        client.remove_track_from_playlist("pl-1", "trk-1").await.unwrap();
        client
            .update_track_metadata(
                "trk-1",
                &UpdateTrackMetadataInput {
                    title: "Midnight Pulse".to_string(),
                    artist_name: "Lumen".to_string(),
                    album_title: "Horizon".to_string(),
                },
            )
            .await
            .unwrap();
        let candidates = client
            .get_audio_candidates(Some("Lumen"), Some("Midnight Pulse"), None, 5)
            .await
            .unwrap();
        assert_eq!(candidates.len(), 1);
        assert_eq!(candidates[0].video_id, "yt123");
        let job = client
            .reassign_track_audio(&ReassignAudioInput {
                track_id: "trk-1".to_string(),
                video_id: "yt123".to_string(),
                source_hint: None,
                reason: Some("wrong_version".to_string()),
            })
            .await
            .unwrap();
        assert_eq!(job.job_id, "job-99");
        client.delete_cloud_track("trk-1").await.unwrap();
    }
}
