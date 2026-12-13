use serde::{Deserialize, Deserializer};

/// Normalizes an optional ISRC string to canonical 12-character uppercase format (`CCXXXYYNNNNN`).
///
/// Only ASCII outer whitespace (`' '`, `'\t'`, `'\r'`, `'\n'`) is trimmed; non-ASCII spaces
/// or inner spaces are rejected as invalid (`None`). Accepts compact 12-char or hyphenated
/// `CC-XXX-YY-NNNNN` format.
pub fn normalize_isrc(raw: Option<&str>) -> Option<String> {
    let input = raw?;
    let trimmed = input.trim_matches(|c| matches!(c, ' ' | '\t' | '\r' | '\n'));
    if trimmed.is_empty() || !trimmed.is_ascii() {
        return None;
    }

    let bytes = trimmed.as_bytes();
    let compact: [u8; 12] = match bytes.len() {
        12 => bytes.try_into().ok()?,
        15 => {
            if bytes[2] != b'-' || bytes[6] != b'-' || bytes[9] != b'-' {
                return None;
            }
            [
                bytes[0], bytes[1], bytes[3], bytes[4], bytes[5], bytes[7], bytes[8], bytes[10],
                bytes[11], bytes[12], bytes[13], bytes[14],
            ]
        }
        _ => return None,
    };

    let mut normalized = [0u8; 12];
    for (idx, &b) in compact.iter().enumerate() {
        let up = b.to_ascii_uppercase();
        let valid = match idx {
            0..=1 => up.is_ascii_uppercase(),
            2..=4 => up.is_ascii_uppercase() || up.is_ascii_digit(),
            5..=11 => up.is_ascii_digit(),
            _ => false,
        };
        if !valid {
            return None;
        }
        normalized[idx] = up;
    }

    String::from_utf8(normalized.to_vec()).ok()
}

/// Conservatively merges an incoming ISRC with an existing one without overwriting a valid
/// different code. Returns `(resolved_isrc, conflict)`.
pub fn merge_isrc(existing: Option<&str>, incoming: Option<&str>) -> (Option<String>, bool) {
    let existing_norm = normalize_isrc(existing);
    let incoming_norm = normalize_isrc(incoming);

    match (existing_norm, incoming_norm) {
        (Some(ex), Some(inc)) => {
            if ex != inc {
                (Some(ex), true)
            } else {
                (Some(ex), false)
            }
        }
        (Some(ex), None) => (Some(ex), false),
        (None, Some(inc)) => (Some(inc), false),
        (None, None) => (None, false),
    }
}

/// Deserializes an optional ISRC field safely: non-string JSON values, `null`, or malformed
/// ISRC strings become `Ok(None)` without failing deserialization.
pub fn deserialize_optional_isrc<'de, D>(deserializer: D) -> Result<Option<String>, D::Error>
where
    D: Deserializer<'de>,
{
    let val = Option::<serde_json::Value>::deserialize(deserializer)?;
    Ok(match val {
        Some(serde_json::Value::String(s)) => normalize_isrc(Some(&s)),
        _ => None,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalization_matches_canonical_fixtures() {
        let cases: &[(&str, Option<&str>)] = &[
            ("", None),
            (" ", None),
            ("GBDUW0000059", Some("GBDUW0000059")),
            ("gbduw0000059", Some("GBDUW0000059")),
            (" \tgb-duw-00-00059\r\n", Some("GBDUW0000059")),
            ("US1A29912345", Some("US1A29912345")),
            ("FR-9W1-26-00001", Some("FR9W12600001")),
            ("ISRC GBDUW0000059", None),
            ("GB DUW0000059", None),
            ("GB-DUW0000059", None),
            ("GBDUW000005", None),
            ("GBDUW00000590", None),
            ("GBDUWOO00059", None),
            ("1BDUW0000059", None),
            ("GBDÜW0000059", None),
            ("GBDUW000005９", None),
            ("GBDUW0000059\nX", None),
            ("\u{00A0}GBDUW0000059", None),
        ];

        for (raw, expected) in cases {
            assert_eq!(
                normalize_isrc(Some(raw)).as_deref(),
                *expected,
                "failed for input {raw:?}"
            );
        }
        assert_eq!(normalize_isrc(None), None);
    }

    #[test]
    fn conservation_preserves_existing_and_flags_conflicts() {
        assert_eq!(merge_isrc(None, None), (None, false));
        assert_eq!(
            merge_isrc(None, Some("gb-duw-00-00059")),
            (Some("GBDUW0000059".to_string()), false)
        );
        assert_eq!(
            merge_isrc(Some("GBDUW0000059"), None),
            (Some("GBDUW0000059".to_string()), false)
        );
        assert_eq!(
            merge_isrc(Some("GBDUW0000059"), Some("")),
            (Some("GBDUW0000059".to_string()), false)
        );
        assert_eq!(
            merge_isrc(Some("GBDUW0000059"), Some("invalid")),
            (Some("GBDUW0000059".to_string()), false)
        );
        assert_eq!(
            merge_isrc(Some("gbduw0000059"), Some("GB-DUW-00-00059")),
            (Some("GBDUW0000059".to_string()), false)
        );
        assert_eq!(
            merge_isrc(Some("GBDUW0000059"), Some("FR9W12600001")),
            (Some("GBDUW0000059".to_string()), true)
        );
        assert_eq!(
            merge_isrc(Some("invalid"), Some("FR9W12600001")),
            (Some("FR9W12600001".to_string()), false)
        );
    }

    #[test]
    fn deserializer_handles_non_strings_safely() {
        #[derive(Deserialize)]
        struct Wrapper {
            #[serde(default, deserialize_with = "deserialize_optional_isrc")]
            isrc: Option<String>,
        }
        for json_val in [
            r#"{"isrc": null}"#,
            r#"{"isrc": 123}"#,
            r#"{"isrc": false}"#,
            r#"{"isrc": {}}"#,
            r#"{"isrc": []}"#,
            r#"{}"#,
        ] {
            let parsed: Wrapper = serde_json::from_str(json_val).unwrap();
            assert_eq!(parsed.isrc, None);
        }
        let valid: Wrapper = serde_json::from_str(r#"{"isrc": "fr-9w1-26-00001"}"#).unwrap();
        assert_eq!(valid.isrc.as_deref(), Some("FR9W12600001"));
    }
}
