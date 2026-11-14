use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::SystemTime;

use sha2::{Digest, Sha256};
use tauri::http::{header, Request, Response, StatusCode};
use tokio::sync::{Mutex, RwLock};
use uuid::Uuid;

use crate::api::SharedApiClient;
use crate::models::{AuraUiError, CacheStats, ErrorKind, PreparedStream};

pub const MAX_CACHE_BYTES: u64 = 250 * 1024 * 1024;

#[derive(Debug, Clone)]
pub struct StreamTicket {
    pub track_id: String,
    pub mime_hint: Option<String>,
    pub account_scope_id: String,
}

pub struct StreamProxyService {
    cache_root: PathBuf,
    max_cache_bytes: u64,
    tickets: RwLock<HashMap<String, StreamTicket>>,
    inflight_downloads: Mutex<HashMap<String, Arc<Mutex<()>>>>,
}

impl StreamProxyService {
    pub fn new(cache_root: PathBuf, max_cache_bytes: u64) -> Self {
        Self {
            cache_root,
            max_cache_bytes,
            tickets: RwLock::new(HashMap::new()),
            inflight_downloads: Mutex::new(HashMap::new()),
        }
    }

    pub async fn issue_ticket(
        &self,
        track_id: String,
        mime_hint: Option<String>,
        account_scope_id: String,
    ) -> Result<PreparedStream, AuraUiError> {
        validate_track_id(&track_id)?;
        let ticket = Uuid::new_v4().to_string();
        let stream_url = canonical_stream_url(&ticket);
        self.tickets.write().await.insert(
            ticket.clone(),
            StreamTicket {
                track_id: track_id.clone(),
                mime_hint,
                account_scope_id,
            },
        );
        Ok(PreparedStream {
            track_id,
            stream_url,
            ticket,
        })
    }

    pub async fn revoke_all_tickets(&self) {
        self.tickets.write().await.clear();
    }

    pub async fn active_ticket_count(&self) -> usize {
        self.tickets.read().await.len()
    }

    pub fn cache_stats(&self, account_scope_id: &str) -> CacheStats {
        let dir = self.account_cache_dir(account_scope_id);
        let Ok(entries) = fs::read_dir(&dir) else {
            return CacheStats {
                file_count: 0,
                total_bytes: 0,
                max_bytes: self.max_cache_bytes,
            };
        };
        let mut count = 0usize;
        let mut total = 0u64;
        for entry in entries.flatten() {
            if let Ok(meta) = entry.metadata() {
                if meta.is_file() {
                    count += 1;
                    total = total.saturating_add(meta.len());
                }
            }
        }
        CacheStats {
            file_count: count,
            total_bytes: total,
            max_bytes: self.max_cache_bytes,
        }
    }

    pub fn clear_account_cache(&self, account_scope_id: &str) -> Result<(), AuraUiError> {
        let dir = self.account_cache_dir(account_scope_id);
        if dir.exists() {
            fs::remove_dir_all(&dir).map_err(|e| {
                AuraUiError::new(
                    ErrorKind::Storage,
                    "cache_clear_failed",
                    format!("Impossible de vider le cache audio : {e}"),
                    false,
                )
            })?;
        }
        Ok(())
    }

    pub async fn handle_protocol_request(
        &self,
        api: &SharedApiClient,
        request: Request<Vec<u8>>,
    ) -> Response<Vec<u8>> {
        let origin = request
            .headers()
            .get(header::ORIGIN)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());
        let allowed_origin = allowed_cors_origin(origin.as_deref());

        if request.method() == "OPTIONS" {
            return build_response(
                StatusCode::NO_CONTENT,
                allowed_origin.as_deref(),
                &[],
                Vec::new(),
            );
        }

        if request.method() != "GET" && request.method() != "HEAD" {
            return build_response(
                StatusCode::METHOD_NOT_ALLOWED,
                allowed_origin.as_deref(),
                &[(header::ALLOW.as_str(), "GET, HEAD, OPTIONS")],
                Vec::new(),
            );
        }

        let path = request.uri().path();
        let Some(ticket_id) = extract_ticket_from_path(path) else {
            return build_response(
                StatusCode::NOT_FOUND,
                allowed_origin.as_deref(),
                &[],
                b"Ticket introuvable".to_vec(),
            );
        };

        let ticket = { self.tickets.read().await.get(ticket_id).cloned() };
        let Some(ticket) = ticket else {
            return build_response(
                StatusCode::UNAUTHORIZED,
                allowed_origin.as_deref(),
                &[],
                b"Ticket audio revoque ou expire".to_vec(),
            );
        };

        let cached_bytes = match self.ensure_cached_track(api, &ticket).await {
            Ok(data) => data,
            Err(err) => {
                let code = match err.kind {
                    ErrorKind::Unauthorized => StatusCode::UNAUTHORIZED,
                    ErrorKind::Offline | ErrorKind::ServerUnavailable => StatusCode::BAD_GATEWAY,
                    _ => StatusCode::INTERNAL_SERVER_ERROR,
                };
                return build_response(
                    code,
                    allowed_origin.as_deref(),
                    &[],
                    err.message.into_bytes(),
                );
            }
        };

        let mime = match detect_audio_mime(&cached_bytes, ticket.mime_hint.as_deref()) {
            Some(m) => m,
            None => {
                return build_response(
                    StatusCode::BAD_GATEWAY,
                    allowed_origin.as_deref(),
                    &[],
                    b"Flux audio invalide ou non reconnu".to_vec(),
                );
            }
        };

        let range_hdr = request
            .headers()
            .get(header::RANGE)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.to_string());

        serve_bytes_with_range(
            &cached_bytes,
            &mime,
            range_hdr.as_deref(),
            request.method() == "HEAD",
            allowed_origin.as_deref(),
        )
    }

    async fn ensure_cached_track(
        &self,
        api: &SharedApiClient,
        ticket: &StreamTicket,
    ) -> Result<Vec<u8>, AuraUiError> {
        let track_key = format!("{}|{}", ticket.account_scope_id, ticket.track_id);
        let lock = {
            let mut map = self.inflight_downloads.lock().await;
            map.entry(track_key)
                .or_insert_with(|| Arc::new(Mutex::new(())))
                .clone()
        };
        let _track_guard = lock.lock().await;

        let path = self.cached_track_path(&ticket.account_scope_id, &ticket.track_id);
        if path.exists() {
            if let Ok(existing) = fs::read(&path) {
                if detect_audio_mime(&existing, ticket.mime_hint.as_deref()).is_some() {
                    touch_file_mtime(&path);
                    return Ok(existing);
                }
            }
            let _ = fs::remove_file(&path);
        }

        let (bytes, response_mime) = api.download_authenticated_track(&ticket.track_id).await?;
        let hint = response_mime.as_deref().or(ticket.mime_hint.as_deref());
        if detect_audio_mime(&bytes, hint).is_none() {
            return Err(AuraUiError::new(
                ErrorKind::Stream,
                "invalid_audio_magic",
                "Le serveur n'a pas renvoye un flux audio valide (HTML/JSON ou format rejete).",
                false,
            ));
        }

        if let Some(parent) = path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let tmp_path = path.with_extension("part");
        if fs::write(&tmp_path, &bytes).is_ok() {
            let _ = fs::rename(&tmp_path, &path);
            let _ = prune_cache_lru(
                &self.account_cache_dir(&ticket.account_scope_id),
                self.max_cache_bytes,
                Some(&path),
            );
        }

        Ok(bytes)
    }

    fn account_cache_dir(&self, account_scope_id: &str) -> PathBuf {
        self.cache_root.join(account_scope_id)
    }

    fn cached_track_path(&self, account_scope_id: &str, track_id: &str) -> PathBuf {
        let mut hasher = Sha256::new();
        hasher.update(track_id.as_bytes());
        let name = format!("{}.audio", hex::encode(hasher.finalize()));
        self.account_cache_dir(account_scope_id).join(name)
    }
}

pub fn canonical_stream_url(ticket: &str) -> String {
    #[cfg(windows)]
    {
        format!("http://aurastream.localhost/stream/{ticket}")
    }
    #[cfg(not(windows))]
    {
        format!("aurastream://localhost/stream/{ticket}")
    }
}

pub fn validate_track_id(track_id: &str) -> Result<(), AuraUiError> {
    let trimmed = track_id.trim();
    if trimmed.is_empty()
        || trimmed.contains("..")
        || trimmed.contains('/')
        || trimmed.contains('\\')
    {
        return Err(AuraUiError::new(
            ErrorKind::Validation,
            "invalid_track_id",
            "Identifiant de piste invalide.",
            false,
        ));
    }
    Ok(())
}

pub fn extract_ticket_from_path(path: &str) -> Option<&str> {
    let trimmed = path.trim_start_matches('/');
    let rest = trimmed.strip_prefix("stream/")?;
    if rest.is_empty() || rest.contains('/') || rest.contains("..") {
        return None;
    }
    Some(rest)
}

pub fn allowed_cors_origin(origin: Option<&str>) -> Option<String> {
    let origin = origin?.trim();
    let allowed = [
        "http://tauri.localhost",
        "https://tauri.localhost",
        "tauri://localhost",
        "http://localhost:1420",
        "http://127.0.0.1:1420",
    ];
    if allowed.contains(&origin) {
        Some(origin.to_string())
    } else {
        None
    }
}

pub fn detect_audio_mime(bytes: &[u8], hint: Option<&str>) -> Option<String> {
    if bytes.len() < 12 {
        return None;
    }
    let head_lower = String::from_utf8_lossy(&bytes[..bytes.len().min(64)])
        .trim_start()
        .to_lowercase();
    if head_lower.starts_with("<!doctype")
        || head_lower.starts_with("<html")
        || head_lower.starts_with("<xml")
        || head_lower.starts_with('{')
        || head_lower.starts_with('[')
    {
        return None;
    }

    if bytes.starts_with(b"ID3") {
        return Some("audio/mpeg".to_string());
    }
    if bytes.starts_with(b"fLaC") {
        return Some("audio/flac".to_string());
    }
    if bytes.starts_with(b"OggS") {
        return Some("audio/ogg".to_string());
    }
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE" {
        return Some("audio/wav".to_string());
    }
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        return Some("audio/mp4".to_string());
    }
    if bytes.starts_with(&[0x1A, 0x45, 0xDF, 0xA3]) {
        return Some("audio/webm".to_string());
    }
    if bytes[0] == 0xFF && (bytes[1] & 0xF6) == 0xF0 {
        return Some("audio/aac".to_string());
    }
    if bytes[0] == 0xFF && (bytes[1] & 0xE0) == 0xE0 {
        return Some("audio/mpeg".to_string());
    }

    if let Some(h) = hint {
        let clean = h.split(';').next().unwrap_or("").trim().to_lowercase();
        if clean.starts_with("audio/") {
            return Some(clean);
        }
    }
    None
}

pub fn parse_byte_range(header_val: &str, total_len: usize) -> Result<Option<(usize, usize)>, ()> {
    if total_len == 0 {
        return Err(());
    }
    let raw = header_val.trim();
    let Some(spec) = raw.strip_prefix("bytes=") else {
        return Ok(None);
    };
    let first_part = spec.split(',').next().unwrap_or("").trim();
    let Some((start_s, end_s)) = first_part.split_once('-') else {
        return Err(());
    };

    if start_s.is_empty() {
        let suffix: usize = end_s.parse().map_err(|_| ())?;
        if suffix == 0 {
            return Err(());
        }
        let start = total_len.saturating_sub(suffix);
        return Ok(Some((start, total_len - 1)));
    }

    let start: usize = start_s.parse().map_err(|_| ())?;
    if start >= total_len {
        return Err(());
    }
    let end = if end_s.is_empty() {
        total_len - 1
    } else {
        let parsed_end: usize = end_s.parse().map_err(|_| ())?;
        if parsed_end < start {
            return Err(());
        }
        parsed_end.min(total_len - 1)
    };
    Ok(Some((start, end)))
}

fn serve_bytes_with_range(
    data: &[u8],
    mime: &str,
    range_header: Option<&str>,
    head_only: bool,
    allowed_origin: Option<&str>,
) -> Response<Vec<u8>> {
    let total = data.len();
    if let Some(rh) = range_header {
        match parse_byte_range(rh, total) {
            Ok(Some((start, end))) => {
                let slice = if head_only {
                    Vec::new()
                } else {
                    data[start..=end].to_vec()
                };
                let len_str = (end - start + 1).to_string();
                let range_str = format!("bytes {start}-{end}/{total}");
                return build_response(
                    StatusCode::PARTIAL_CONTENT,
                    allowed_origin,
                    &[
                        (header::CONTENT_TYPE.as_str(), mime),
                        (header::ACCEPT_RANGES.as_str(), "bytes"),
                        (header::CONTENT_LENGTH.as_str(), &len_str),
                        (header::CONTENT_RANGE.as_str(), &range_str),
                    ],
                    slice,
                );
            }
            Ok(None) => {}
            Err(()) => {
                let unsatisfied = format!("bytes */{total}");
                return build_response(
                    StatusCode::RANGE_NOT_SATISFIABLE,
                    allowed_origin,
                    &[
                        (header::ACCEPT_RANGES.as_str(), "bytes"),
                        (header::CONTENT_RANGE.as_str(), &unsatisfied),
                    ],
                    Vec::new(),
                );
            }
        }
    }

    let len_str = total.to_string();
    let body = if head_only { Vec::new() } else { data.to_vec() };
    build_response(
        StatusCode::OK,
        allowed_origin,
        &[
            (header::CONTENT_TYPE.as_str(), mime),
            (header::ACCEPT_RANGES.as_str(), "bytes"),
            (header::CONTENT_LENGTH.as_str(), &len_str),
        ],
        body,
    )
}

fn build_response(
    status: StatusCode,
    allowed_origin: Option<&str>,
    extra_headers: &[(&str, &str)],
    body: Vec<u8>,
) -> Response<Vec<u8>> {
    let mut builder = Response::builder().status(status);
    if let Some(origin) = allowed_origin {
        builder = builder
            .header(header::ACCESS_CONTROL_ALLOW_ORIGIN, origin)
            .header(header::ACCESS_CONTROL_ALLOW_METHODS, "GET, HEAD, OPTIONS")
            .header(
                header::ACCESS_CONTROL_ALLOW_HEADERS,
                "Range, Content-Type",
            )
            .header(
                header::ACCESS_CONTROL_EXPOSE_HEADERS,
                "Accept-Ranges, Content-Length, Content-Range, Content-Type",
            )
            .header(header::VARY, "Origin");
    }
    for (k, v) in extra_headers {
        builder = builder.header(*k, *v);
    }
    builder.body(body).unwrap_or_else(|_| Response::new(Vec::new()))
}

fn touch_file_mtime(path: &Path) {
    if let Ok(file) = fs::OpenOptions::new().write(true).open(path) {
        let _ = file.set_modified(SystemTime::now());
    }
}

pub fn prune_cache_lru(
    cache_dir: &Path,
    max_bytes: u64,
    keep_path: Option<&Path>,
) -> Result<(), std::io::Error> {
    if !cache_dir.exists() {
        return Ok(());
    }
    let mut files: Vec<(PathBuf, u64, SystemTime)> = Vec::new();
    let mut total = 0u64;

    for entry in fs::read_dir(cache_dir)? {
        let entry = entry?;
        let path = entry.path();
        if path.extension().and_then(|e| e.to_str()) != Some("audio") {
            continue;
        }
        let meta = entry.metadata()?;
        if !meta.is_file() {
            continue;
        }
        let len = meta.len();
        let modified = meta.modified().unwrap_or(SystemTime::UNIX_EPOCH);
        total = total.saturating_add(len);
        files.push((path, len, modified));
    }

    if total <= max_bytes {
        return Ok(());
    }

    files.sort_by_key(|item| item.2);
    for (path, len, _) in files {
        if total <= max_bytes {
            break;
        }
        if let Some(keep) = keep_path {
            if path == keep {
                continue;
            }
        }
        if fs::remove_file(&path).is_ok() {
            total = total.saturating_sub(len);
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::api::AuraApiClient;
    use crate::security::{SecureVaultStore, StoredSession, VaultData};
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    #[test]
    fn magic_byte_detection_rejects_html_and_json_and_accepts_audio() {
        assert_eq!(detect_audio_mime(b"<!DOCTYPE html><html>", Some("audio/mpeg")), None);
        assert_eq!(detect_audio_mime(b"{\"error\":\"nope\"}", Some("audio/mpeg")), None);
        assert_eq!(
            detect_audio_mime(b"ID3\x03\x00\x00\x00\x00\x00\x00abcdef", None),
            Some("audio/mpeg".to_string())
        );
        assert_eq!(
            detect_audio_mime(b"fLaC\x00\x00\x00\x22abcdefgh", None),
            Some("audio/flac".to_string())
        );
        assert_eq!(
            detect_audio_mime(b"\x00\x00\x00\x18ftypM4A \x00\x00\x00\x00", None),
            Some("audio/mp4".to_string())
        );
    }

    #[test]
    fn range_parsing_handles_partial_and_unsatisfiable_ranges() {
        assert_eq!(parse_byte_range("bytes=0-3", 100), Ok(Some((0, 3))));
        assert_eq!(parse_byte_range("bytes=50-", 100), Ok(Some((50, 99))));
        assert_eq!(parse_byte_range("bytes=-10", 100), Ok(Some((90, 99))));
        assert_eq!(parse_byte_range("bytes=200-300", 100), Err(()));
    }

    #[test]
    fn lru_eviction_keeps_latest_and_stays_under_budget() {
        let dir = tempfile::tempdir().unwrap();
        let f1 = dir.path().join("a.audio");
        let f2 = dir.path().join("b.audio");
        let f3 = dir.path().join("c.audio");

        fs::write(&f1, vec![1u8; 60]).unwrap();
        std::thread::sleep(std::time::Duration::from_millis(20));
        fs::write(&f2, vec![2u8; 60]).unwrap();
        std::thread::sleep(std::time::Duration::from_millis(20));
        fs::write(&f3, vec![3u8; 60]).unwrap();

        prune_cache_lru(dir.path(), 120, Some(&f3)).unwrap();
        assert!(!f1.exists());
        assert!(f2.exists());
        assert!(f3.exists());
    }

    #[tokio::test]
    async fn proxy_serves_206_range_using_server_bearer_and_revokes_tickets() {
        let dir = tempfile::tempdir().unwrap();
        let store = SecureVaultStore::new(dir.path().join("vault.dpapi"));
        let payload = b"ID3\x04\x00\x00\x00\x00\x00\x000123456789ABCDEFGHIJ".to_vec();
        let payload_clone = payload.clone();

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        tokio::spawn(async move {
            for _ in 0..3 {
                if let Ok((mut socket, _)) = listener.accept().await {
                    let mut buf = vec![0u8; 4096];
                    let n = socket.read(&mut buf).await.unwrap_or(0);
                    let req = String::from_utf8_lossy(&buf[..n]).to_string();
                    if req.lines().any(|line| {
                        line.to_ascii_lowercase().starts_with("authorization:")
                            && line.contains("Bearer secret-jwt-xyz")
                    }) {
                        let header = format!(
                            "HTTP/1.1 200 OK\r\nContent-Type: audio/mpeg\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                            payload_clone.len()
                        );
                        let _ = socket.write_all(header.as_bytes()).await;
                        let _ = socket.write_all(&payload_clone).await;
                    } else {
                        let _ = socket
                            .write_all(b"HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                            .await;
                    }
                }
            }
        });

        store
            .save(&VaultData {
                api_base_url: Some(format!("http://127.0.0.1:{port}")),
                supabase_url: Some(format!("http://127.0.0.1:{port}")),
                supabase_anon_key: Some("anon-key".to_string()),
                session: Some(StoredSession {
                    access_token: "secret-jwt-xyz".to_string(),
                    refresh_token: "ref".to_string(),
                    user_id: "user-1".to_string(),
                    email: Some("a@b.c".to_string()),
                    expires_at_epoch_s: None,
                }),
                preferences: None,
            })
            .unwrap();

        let api = Arc::new(AuraApiClient::new(store).unwrap());
        let proxy = StreamProxyService::new(dir.path().join("cache"), MAX_CACHE_BYTES);
        let prepared = proxy
            .issue_ticket("track-99".to_string(), Some("audio/mpeg".to_string()), "scope-a".to_string())
            .await
            .unwrap();

        assert!(!prepared.stream_url.contains("secret-jwt-xyz"));

        let req = Request::builder()
            .method("GET")
            .uri(&prepared.stream_url)
            .header(header::ORIGIN, "http://tauri.localhost")
            .header(header::RANGE, "bytes=10-19")
            .body(Vec::new())
            .unwrap();

        let resp = proxy.handle_protocol_request(&api, req).await;
        assert_eq!(resp.status(), StatusCode::PARTIAL_CONTENT);
        assert_eq!(resp.body().as_slice(), &payload[10..=19]);
        assert_eq!(
            resp.headers()
                .get(header::CONTENT_RANGE)
                .unwrap()
                .to_str()
                .unwrap(),
            format!("bytes 10-19/{}", payload.len())
        );

        proxy.revoke_all_tickets().await;
        let revoked_req = Request::builder()
            .method("GET")
            .uri(&prepared.stream_url)
            .body(Vec::new())
            .unwrap();
        let revoked_resp = proxy.handle_protocol_request(&api, revoked_req).await;
        assert_eq!(revoked_resp.status(), StatusCode::UNAUTHORIZED);
    }
}
