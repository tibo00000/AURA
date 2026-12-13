use std::fs;
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::models::{AuraUiError, DesktopPreferences, ErrorKind, PublicAppConfig, SessionStatus};

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct StoredSession {
    pub access_token: String,
    pub refresh_token: String,
    pub user_id: String,
    pub email: Option<String>,
    pub expires_at_epoch_s: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct VaultData {
    pub api_base_url: Option<String>,
    pub supabase_url: Option<String>,
    pub supabase_anon_key: Option<String>,
    pub session: Option<StoredSession>,
    pub preferences: Option<DesktopPreferences>,
}

#[derive(Debug, Clone)]
pub struct ResolvedRuntimeConfig {
    pub api_base_url: String,
    pub supabase_url: String,
    pub supabase_anon_key: String,
    pub config_source: String,
}

pub fn normalize_base_url(raw: &str) -> Result<String, AuraUiError> {
    let trimmed = raw.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        return Err(AuraUiError::new(
            ErrorKind::Validation,
            "empty_url",
            "L'URL du serveur ne peut pas etre vide.",
            false,
        ));
    }
    let parsed = url::Url::parse(trimmed).map_err(|_| {
        AuraUiError::new(
            ErrorKind::Validation,
            "invalid_url",
            format!("URL invalide : {trimmed}"),
            false,
        )
    })?;
    let scheme = parsed.scheme();
    if scheme != "https" && scheme != "http" {
        return Err(AuraUiError::new(
            ErrorKind::Validation,
            "unsupported_scheme",
            "Seuls HTTP et HTTPS sont pris en charge pour la configuration backend.",
            false,
        ));
    }
    if scheme == "http" {
        let host = parsed.host_str().unwrap_or_default();
        if host != "127.0.0.1" && host != "localhost" && host != "[::1]" {
            return Err(AuraUiError::new(
                ErrorKind::Validation,
                "insecure_http",
                "HTTPS est obligatoire pour tout serveur distant hors boucle locale.",
                false,
            ));
        }
    }
    Ok(trimmed.to_string())
}

pub fn account_scope_hash(api_base_url: &str, user_id: &str) -> String {
    let normalized = api_base_url.trim().trim_end_matches('/').to_lowercase();
    let mut hasher = Sha256::new();
    hasher.update(format!("{normalized}|{}", user_id.trim()).as_bytes());
    hex::encode(hasher.finalize())
}

pub fn epoch_now_s() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

pub fn redact_secrets(input: &str, secrets: &[&str]) -> String {
    let mut output = input.to_string();
    for secret in secrets {
        if !secret.is_empty() && secret.len() >= 8 {
            output = output.replace(secret, "[REDACTED]");
        }
    }
    output
}

pub fn default_vault_path() -> PathBuf {
    if let Ok(local_app_data) = std::env::var("LOCALAPPDATA") {
        return PathBuf::from(local_app_data)
            .join("com.aura.music.desktop.tauri")
            .join("secure")
            .join("vault.dpapi");
    }
    std::env::temp_dir()
        .join("aura-desktop-tauri-preview")
        .join("secure")
        .join("vault.dpapi")
}

pub fn default_cache_root() -> PathBuf {
    if let Ok(local_app_data) = std::env::var("LOCALAPPDATA") {
        return PathBuf::from(local_app_data)
            .join("com.aura.music.desktop.tauri")
            .join("cache")
            .join("streams");
    }
    std::env::temp_dir()
        .join("aura-desktop-tauri-preview")
        .join("cache")
        .join("streams")
}

pub fn default_updates_dir() -> PathBuf {
    if let Ok(local_app_data) = std::env::var("LOCALAPPDATA") {
        return PathBuf::from(local_app_data)
            .join("com.aura.music.desktop.tauri")
            .join("updates");
    }
    std::env::temp_dir()
        .join("aura-desktop-tauri-preview")
        .join("updates")
}

#[derive(Debug, Clone)]
pub struct SecureVaultStore {
    path: PathBuf,
}

impl SecureVaultStore {
    pub fn new(path: PathBuf) -> Self {
        Self { path }
    }

    pub fn path(&self) -> &Path {
        &self.path
    }

    pub fn load(&self) -> Result<VaultData, AuraUiError> {
        if !self.path.exists() {
            return Ok(VaultData::default());
        }
        let encrypted = fs::read(&self.path).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "vault_read_failed",
                format!("Impossible de lire le coffre securise : {e}"),
                false,
            )
        })?;
        if encrypted.is_empty() {
            return Ok(VaultData::default());
        }
        let plaintext = unprotect_bytes(&encrypted)?;
        serde_json::from_slice::<VaultData>(&plaintext).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "vault_corrupt",
                format!("Donnees de session chiffrees illisibles : {e}"),
                false,
            )
        })
    }

    pub fn save(&self, vault: &VaultData) -> Result<(), AuraUiError> {
        if let Some(parent) = self.path.parent() {
            fs::create_dir_all(parent).map_err(|e| {
                AuraUiError::new(
                    ErrorKind::Storage,
                    "vault_dir_failed",
                    format!("Impossible de creer le dossier securise : {e}"),
                    false,
                )
            })?;
        }
        let serialized = serde_json::to_vec(vault).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "vault_serialize_failed",
                format!("Erreur de serialisation securisee : {e}"),
                false,
            )
        })?;
        let protected = protect_bytes(&serialized)?;
        let tmp_path = self.path.with_extension("dpapi.tmp");
        fs::write(&tmp_path, &protected).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "vault_write_failed",
                format!("Impossible d'ecrire le coffre securise : {e}"),
                false,
            )
        })?;
        if self.path.exists() {
            let _ = fs::remove_file(&self.path);
        }
        fs::rename(&tmp_path, &self.path).map_err(|e| {
            AuraUiError::new(
                ErrorKind::Storage,
                "vault_rename_failed",
                format!("Impossible de finaliser le coffre securise : {e}"),
                false,
            )
        })
    }
}

#[derive(Default)]
pub struct BuildEmbeddedConfig<'a> {
    pub api_base_url: Option<&'a str>,
    pub supabase_url: Option<&'a str>,
    pub supabase_anon_key: Option<&'a str>,
}

pub fn resolve_runtime_config(vault: &VaultData) -> ResolvedRuntimeConfig {
    let env_api = std::env::var("AURA_API_BASE_URL").ok();
    let env_supa = std::env::var("SUPABASE_URL").ok();
    let env_anon = std::env::var("SUPABASE_ANON_KEY").ok();
    let embedded = BuildEmbeddedConfig {
        api_base_url: option_env!("AURA_BUILD_API_BASE_URL"),
        supabase_url: option_env!("AURA_BUILD_SUPABASE_URL"),
        supabase_anon_key: option_env!("AURA_BUILD_SUPABASE_ANON_KEY"),
    };
    let dev_props = load_dev_local_properties();
    resolve_config_with_fallbacks(
        vault,
        env_api.as_deref(),
        env_supa.as_deref(),
        env_anon.as_deref(),
        &embedded,
        dev_props.as_ref(),
    )
}

fn pick_non_empty(val: Option<&str>, strip_slash: bool) -> Option<String> {
    val.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(|s| {
            if strip_slash {
                s.trim_end_matches('/').to_string()
            } else {
                s.to_string()
            }
        })
}

pub fn resolve_config_with_fallbacks(
    vault: &VaultData,
    env_api_base_url: Option<&str>,
    env_supabase_url: Option<&str>,
    env_supabase_anon_key: Option<&str>,
    embedded: &BuildEmbeddedConfig<'_>,
    dev_props: Option<&DevLocalProps>,
) -> ResolvedRuntimeConfig {
    let mut api_base_url = pick_non_empty(vault.api_base_url.as_deref(), true).unwrap_or_default();
    let mut supabase_url = pick_non_empty(vault.supabase_url.as_deref(), true).unwrap_or_default();
    let mut supabase_anon_key =
        pick_non_empty(vault.supabase_anon_key.as_deref(), false).unwrap_or_default();
    let mut source = if !api_base_url.is_empty()
        && !supabase_url.is_empty()
        && !supabase_anon_key.is_empty()
    {
        "vault".to_string()
    } else {
        String::new()
    };

    if api_base_url.is_empty() {
        if let Some(v) = pick_non_empty(env_api_base_url, true) {
            api_base_url = v;
            if source.is_empty() {
                source = "env".to_string();
            }
        }
    }
    if supabase_url.is_empty() {
        if let Some(v) = pick_non_empty(env_supabase_url, true) {
            supabase_url = v;
            if source.is_empty() {
                source = "env".to_string();
            }
        }
    }
    if supabase_anon_key.is_empty() {
        if let Some(v) = pick_non_empty(env_supabase_anon_key, false) {
            supabase_anon_key = v;
            if source.is_empty() {
                source = "env".to_string();
            }
        }
    }

    if api_base_url.is_empty() {
        if let Some(v) = pick_non_empty(embedded.api_base_url, true) {
            api_base_url = v;
            if source.is_empty() {
                source = "embedded".to_string();
            }
        }
    }
    if supabase_url.is_empty() {
        if let Some(v) = pick_non_empty(embedded.supabase_url, true) {
            supabase_url = v;
            if source.is_empty() {
                source = "embedded".to_string();
            }
        }
    }
    if supabase_anon_key.is_empty() {
        if let Some(v) = pick_non_empty(embedded.supabase_anon_key, false) {
            supabase_anon_key = v;
            if source.is_empty() {
                source = "embedded".to_string();
            }
        }
    }

    if api_base_url.is_empty() || supabase_url.is_empty() || supabase_anon_key.is_empty() {
        if let Some(props) = dev_props {
            if api_base_url.is_empty() {
                if let Some(v) = pick_non_empty(props.api_base_url.as_deref(), true) {
                    api_base_url = v;
                    if source.is_empty() {
                        source = "local.properties".to_string();
                    }
                }
            }
            if supabase_url.is_empty() {
                if let Some(v) = pick_non_empty(props.supabase_url.as_deref(), true) {
                    supabase_url = v;
                    if source.is_empty() {
                        source = "local.properties".to_string();
                    }
                }
            }
            if supabase_anon_key.is_empty() {
                if let Some(v) = pick_non_empty(props.supabase_anon_key.as_deref(), false) {
                    supabase_anon_key = v;
                    if source.is_empty() {
                        source = "local.properties".to_string();
                    }
                }
            }
        }
    }

    if source.is_empty() {
        source = "unconfigured".to_string();
    }

    ResolvedRuntimeConfig {
        api_base_url,
        supabase_url,
        supabase_anon_key,
        config_source: source,
    }
}

pub fn to_public_config(resolved: &ResolvedRuntimeConfig) -> PublicAppConfig {
    PublicAppConfig {
        api_base_url: resolved.api_base_url.clone(),
        supabase_url: resolved.supabase_url.clone(),
        has_supabase_anon_key: !resolved.supabase_anon_key.is_empty(),
        config_source: resolved.config_source.clone(),
    }
}

pub fn to_session_status(session: Option<&StoredSession>, auth_reason: Option<String>) -> SessionStatus {
    match session {
        Some(s) if !s.access_token.is_empty() && !s.user_id.is_empty() => SessionStatus {
            is_authenticated: true,
            user_id: Some(s.user_id.clone()),
            email: s.email.clone(),
            expires_at_epoch_s: s.expires_at_epoch_s,
            auth_reason,
        },
        _ => SessionStatus {
            is_authenticated: false,
            user_id: None,
            email: None,
            expires_at_epoch_s: None,
            auth_reason,
        },
    }
}

#[derive(Default)]
pub struct DevLocalProps {
    pub api_base_url: Option<String>,
    pub supabase_url: Option<String>,
    pub supabase_anon_key: Option<String>,
}

fn load_dev_local_properties() -> Option<DevLocalProps> {
    let mut candidates = Vec::new();
    if let Ok(cwd) = std::env::current_dir() {
        candidates.push(cwd.join("local.properties"));
        if let Some(parent) = cwd.parent() {
            candidates.push(parent.join("local.properties"));
            if let Some(grandparent) = parent.parent() {
                candidates.push(grandparent.join("local.properties"));
            }
        }
    }
    for path in candidates {
        if let Ok(content) = fs::read_to_string(&path) {
            let mut props = DevLocalProps::default();
            for line in content.lines() {
                let trimmed = line.trim();
                if trimmed.is_empty() || trimmed.starts_with('#') {
                    continue;
                }
                if let Some((key, value)) = trimmed.split_once('=') {
                    let k = key.trim();
                    let v = value.trim().trim_matches('"').to_string();
                    if v.is_empty() {
                        continue;
                    }
                    match k {
                        "API_BASE_URL" => {
                            props.api_base_url = Some(v.trim_end_matches('/').to_string())
                        }
                        "SUPABASE_URL" => {
                            props.supabase_url = Some(v.trim_end_matches('/').to_string())
                        }
                        "SUPABASE_ANON_KEY" => props.supabase_anon_key = Some(v),
                        _ => {}
                    }
                }
            }
            if props.api_base_url.is_some()
                || props.supabase_url.is_some()
                || props.supabase_anon_key.is_some()
            {
                return Some(props);
            }
        }
    }
    None
}

#[cfg(windows)]
fn protect_bytes(plain: &[u8]) -> Result<Vec<u8>, AuraUiError> {
    use std::ptr::{null, null_mut};
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptProtectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let mut input = CRYPT_INTEGER_BLOB {
        cbData: plain.len() as u32,
        pbData: plain.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: null_mut(),
    };

    let ok = unsafe {
        CryptProtectData(
            &mut input,
            null(),
            null(),
            null_mut(),
            null_mut(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
    };
    if ok == 0 || output.pbData.is_null() {
        return Err(AuraUiError::new(
            ErrorKind::Storage,
            "dpapi_protect_failed",
            "Echec du chiffrement DPAPI Windows pour la session.",
            false,
        ));
    }
    let slice = unsafe { std::slice::from_raw_parts(output.pbData, output.cbData as usize) };
    let encrypted = slice.to_vec();
    unsafe {
        LocalFree(output.pbData as _);
    }
    Ok(encrypted)
}

#[cfg(windows)]
fn unprotect_bytes(cipher: &[u8]) -> Result<Vec<u8>, AuraUiError> {
    use std::ptr::{null, null_mut};
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptUnprotectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    let mut input = CRYPT_INTEGER_BLOB {
        cbData: cipher.len() as u32,
        pbData: cipher.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: null_mut(),
    };

    let ok = unsafe {
        CryptUnprotectData(
            &mut input,
            null_mut(),
            null(),
            null_mut(),
            null_mut(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut output,
        )
    };
    if ok == 0 || output.pbData.is_null() {
        return Err(AuraUiError::new(
            ErrorKind::Storage,
            "dpapi_unprotect_failed",
            "Impossible de dechiffrer la session locale sous ce compte Windows.",
            false,
        ));
    }
    let slice = unsafe { std::slice::from_raw_parts(output.pbData, output.cbData as usize) };
    let plain = slice.to_vec();
    unsafe {
        LocalFree(output.pbData as _);
    }
    Ok(plain)
}

#[cfg(not(windows))]
fn protect_bytes(plain: &[u8]) -> Result<Vec<u8>, AuraUiError> {
    Ok(plain.to_vec())
}

#[cfg(not(windows))]
fn unprotect_bytes(cipher: &[u8]) -> Result<Vec<u8>, AuraUiError> {
    Ok(cipher.to_vec())
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    #[test]
    fn dpapi_vault_roundtrip_persists_without_plaintext() {
        let dir = tempdir().unwrap();
        let path = dir.path().join("vault.dpapi");
        let store = SecureVaultStore::new(path.clone());

        let input = VaultData {
            api_base_url: Some("https://api.aura.example".to_string()),
            supabase_url: Some("https://auth.aura.example".to_string()),
            supabase_anon_key: Some("anon-secret-key-123456".to_string()),
            session: Some(StoredSession {
                access_token: "eyJ_super_secret_jwt_token_value".to_string(),
                refresh_token: "refresh_secret_token_987654".to_string(),
                user_id: "user-42".to_string(),
                email: Some("thibaut@aura.test".to_string()),
                expires_at_epoch_s: Some(1_900_000_000),
            }),
            preferences: Some(DesktopPreferences {
                volume: 0.65,
                muted: false,
            }),
        };

        store.save(&input).unwrap();
        let raw_disk = fs::read(&path).unwrap();
        #[cfg(windows)]
        {
            let raw_lossy = String::from_utf8_lossy(&raw_disk);
            assert!(!raw_lossy.contains("eyJ_super_secret_jwt_token_value"));
            assert!(!raw_lossy.contains("refresh_secret_token_987654"));
        }

        let loaded = store.load().unwrap();
        let sess = loaded.session.unwrap();
        assert_eq!(sess.access_token, "eyJ_super_secret_jwt_token_value");
        assert_eq!(sess.user_id, "user-42");
        assert_eq!(loaded.preferences.unwrap().volume, 0.65);
    }

    #[test]
    fn redact_secrets_scrubs_tokens_from_errors() {
        let msg = "Failed request with jwt_1234567890abcdef and ref_abcdef123456";
        let scrubbed = redact_secrets(msg, &["jwt_1234567890abcdef", "ref_abcdef123456"]);
        assert!(!scrubbed.contains("jwt_1234567890abcdef"));
        assert!(!scrubbed.contains("ref_abcdef123456"));
        assert!(scrubbed.contains("[REDACTED]"));
    }

    #[test]
    fn normalize_url_enforces_https_for_remote_hosts() {
        assert!(normalize_base_url("https://aura.example.com/").is_ok());
        assert!(normalize_base_url("http://127.0.0.1:8000").is_ok());
        assert!(normalize_base_url("http://remote-server.com").is_err());
    }

    #[test]
    fn resolve_config_respects_vault_over_env_over_embedded() {
        let embedded = BuildEmbeddedConfig {
            api_base_url: Some("https://embedded-api.example/"),
            supabase_url: Some("https://embedded-supa.example/"),
            supabase_anon_key: Some("embedded-anon-key"),
        };

        let from_embedded =
            resolve_config_with_fallbacks(&VaultData::default(), None, None, None, &embedded, None);
        assert_eq!(from_embedded.config_source, "embedded");
        assert_eq!(from_embedded.api_base_url, "https://embedded-api.example");
        assert_eq!(from_embedded.supabase_url, "https://embedded-supa.example");
        assert_eq!(from_embedded.supabase_anon_key, "embedded-anon-key");

        let from_env = resolve_config_with_fallbacks(
            &VaultData::default(),
            Some("https://env-api.example/"),
            Some("https://env-supa.example"),
            Some("env-anon-key"),
            &embedded,
            None,
        );
        assert_eq!(from_env.config_source, "env");
        assert_eq!(from_env.api_base_url, "https://env-api.example");

        let from_vault = resolve_config_with_fallbacks(
            &VaultData {
                api_base_url: Some("https://vault-api.example/".to_string()),
                supabase_url: Some("https://vault-supa.example".to_string()),
                supabase_anon_key: Some("vault-anon-key".to_string()),
                ..Default::default()
            },
            Some("https://env-api.example"),
            Some("https://env-supa.example"),
            Some("env-anon-key"),
            &embedded,
            None,
        );
        assert_eq!(from_vault.config_source, "vault");
        assert_eq!(from_vault.api_base_url, "https://vault-api.example");
    }
}
