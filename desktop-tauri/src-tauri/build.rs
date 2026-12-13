use std::collections::HashMap;
use std::path::PathBuf;

fn read_local_properties(path: &PathBuf) -> HashMap<String, String> {
    let mut map = HashMap::new();
    let Ok(content) = std::fs::read_to_string(path) else {
        return map;
    };
    for line in content.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        if let Some((key, value)) = trimmed.split_once('=') {
            let k = key.trim();
            let v = value.trim().trim_matches('"').trim();
            if !v.is_empty() {
                map.insert(k.to_string(), v.to_string());
            }
        }
    }
    map
}

fn non_empty_env(keys: &[&str]) -> Option<String> {
    for key in keys {
        if let Ok(val) = std::env::var(key) {
            let trimmed = val.trim();
            if !trimmed.is_empty() {
                return Some(trimmed.to_string());
            }
        }
    }
    None
}

fn main() {
    println!("cargo:rerun-if-env-changed=AURA_API_BASE_URL");
    println!("cargo:rerun-if-env-changed=API_BASE_URL");
    println!("cargo:rerun-if-env-changed=SUPABASE_URL");
    println!("cargo:rerun-if-env-changed=SUPABASE_ANON_KEY");

    let manifest_dir = PathBuf::from(std::env::var("CARGO_MANIFEST_DIR").unwrap_or_default());
    let local_props_path = manifest_dir.join("..").join("..").join("local.properties");
    if local_props_path.exists() {
        println!("cargo:rerun-if-changed={}", local_props_path.display());
    }
    let props = read_local_properties(&local_props_path);

    let api_base_url = non_empty_env(&["AURA_API_BASE_URL", "API_BASE_URL"])
        .or_else(|| props.get("API_BASE_URL").cloned())
        .unwrap_or_default()
        .trim_end_matches('/')
        .to_string();

    let supabase_url = non_empty_env(&["SUPABASE_URL"])
        .or_else(|| props.get("SUPABASE_URL").cloned())
        .unwrap_or_default()
        .trim_end_matches('/')
        .to_string();

    let supabase_anon_key = non_empty_env(&["SUPABASE_ANON_KEY"])
        .or_else(|| props.get("SUPABASE_ANON_KEY").cloned())
        .unwrap_or_default();

    println!("cargo:rustc-env=AURA_BUILD_API_BASE_URL={api_base_url}");
    println!("cargo:rustc-env=AURA_BUILD_SUPABASE_URL={supabase_url}");
    println!("cargo:rustc-env=AURA_BUILD_SUPABASE_ANON_KEY={supabase_anon_key}");

    tauri_build::build()
}
