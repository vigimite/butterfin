use std::collections::{HashMap, HashSet};
use std::io::ErrorKind;
use std::net::{Ipv4Addr, Ipv6Addr};
use std::path::Path;
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use tokio::sync::watch;

use crate::domain::ButterfinError;
use crate::domain::presentation::{
    DEFAULT_IDLE_TIMEOUT_MINUTES, DEFAULT_SEEK_BACK_SECONDS, DEFAULT_SEEK_FORWARD_SECONDS,
};

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ServerUrl(String);

impl ServerUrl {
    pub(crate) fn parse(raw: &str) -> Result<Self, ButterfinError> {
        let trimmed = raw.trim().trim_end_matches('/');
        if trimmed.is_empty() {
            return Err(ButterfinError::InvalidUrl {
                reason: "server URL cannot be empty".into(),
            });
        }

        let (scheme, rest) =
            trimmed
                .split_once("://")
                .ok_or_else(|| ButterfinError::InvalidUrl {
                    reason: "expected http:// or https:// scheme".into(),
                })?;

        let scheme = scheme.to_ascii_lowercase();
        if !matches!(scheme.as_str(), "http" | "https")
            || rest.is_empty()
            || rest.starts_with('/')
            || rest.chars().any(char::is_whitespace)
        {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid http:// or https:// host".into(),
            });
        }

        let split_idx = rest.find(['/', '?', '#']).unwrap_or(rest.len());
        let (authority, suffix) = rest.split_at(split_idx);
        if authority.is_empty() || authority.starts_with(':') {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid http:// or https:// host".into(),
            });
        }
        let normalized_authority = if let Some((userinfo, host_port)) = authority.rsplit_once('@') {
            if host_port.is_empty() || host_port.starts_with(':') {
                return Err(ButterfinError::InvalidUrl {
                    reason: "expected a valid http:// or https:// host".into(),
                });
            }
            format!("{userinfo}@{}", host_port.to_ascii_lowercase())
        } else {
            authority.to_ascii_lowercase()
        };

        Ok(Self(format!("{scheme}://{normalized_authority}{suffix}")))
    }

    pub(crate) fn connect_candidates(raw: &str) -> Result<Vec<Self>, ButterfinError> {
        let trimmed = raw.trim().trim_end_matches('/');
        if trimmed.is_empty() {
            return Err(ButterfinError::InvalidUrl {
                reason: "server URL cannot be empty".into(),
            });
        }
        if trimmed.contains("://") {
            return Ok(vec![Self::parse(trimmed)?]);
        }
        if trimmed.starts_with('/') || trimmed.chars().any(char::is_whitespace) {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid server address".into(),
            });
        }

        let split_idx = trimmed.find(['/', '?', '#']).unwrap_or(trimmed.len());
        let (authority, suffix) = trimmed.split_at(split_idx);
        let (userinfo_prefix, host_port) = match authority.rsplit_once('@') {
            Some((userinfo, host_port)) => (Some(userinfo), host_port),
            None => (None, authority),
        };
        let (raw_host, formatted_host, explicit_port) = parse_bare_host_and_port(host_port)?;
        let is_local = is_local_host(raw_host);

        let specs: Vec<(&str, Option<u16>)> = match explicit_port {
            Some(port) => {
                let prefer_http =
                    matches!(port, 80 | 8096) || (!matches!(port, 443 | 8920) && is_local);
                if prefer_http {
                    vec![("http", Some(port)), ("https", Some(port))]
                } else {
                    vec![("https", Some(port)), ("http", Some(port))]
                }
            }
            None if is_local => vec![
                ("http", Some(8096)),
                ("https", None),
                ("https", Some(8920)),
                ("http", None),
            ],
            None => vec![
                ("https", None),
                ("https", Some(8920)),
                ("http", Some(8096)),
                ("http", None),
            ],
        };

        let mut candidates = Vec::with_capacity(specs.len());
        for (scheme, port) in specs {
            let mut candidate = String::with_capacity(trimmed.len() + 16);
            candidate.push_str(scheme);
            candidate.push_str("://");
            if let Some(userinfo) = userinfo_prefix {
                candidate.push_str(userinfo);
                candidate.push('@');
            }
            candidate.push_str(&formatted_host);
            if let Some(port) = port {
                candidate.push(':');
                candidate.push_str(&port.to_string());
            }
            candidate.push_str(suffix);
            candidates.push(Self::parse(&candidate)?);
        }
        Ok(candidates)
    }

    pub(crate) fn as_str(&self) -> &str {
        &self.0
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum ServerEndpointKind {
    Local,
    Remote,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ServerEndpoints {
    pub(crate) local_url: Option<ServerUrl>,
    pub(crate) remote_url: Option<ServerUrl>,
    pub(crate) active_url: ServerUrl,
    pub(crate) active_kind: ServerEndpointKind,
}

impl ServerEndpoints {
    pub(crate) fn from_single(active_url: ServerUrl) -> Self {
        let active_kind = classify_endpoint_kind(&active_url);
        let (local_url, remote_url) = match active_kind {
            ServerEndpointKind::Local => (Some(active_url.clone()), None),
            ServerEndpointKind::Remote => (None, Some(active_url.clone())),
        };
        Self {
            local_url,
            remote_url,
            active_url,
            active_kind,
        }
    }

    pub(crate) fn from_parts(
        active_url: ServerUrl,
        local_url: Option<ServerUrl>,
        remote_url: Option<ServerUrl>,
    ) -> Self {
        let active_kind =
            resolve_endpoint_kind(&active_url, local_url.as_ref(), remote_url.as_ref());
        Self {
            local_url,
            remote_url,
            active_url,
            active_kind,
        }
    }

    pub(crate) fn merge_sign_in(
        active_url: ServerUrl,
        existing_local: Option<&ServerUrl>,
        existing_remote: Option<&ServerUrl>,
    ) -> Self {
        if existing_local == Some(&active_url) || existing_remote == Some(&active_url) {
            return Self::from_parts(
                active_url,
                existing_local.cloned(),
                existing_remote.cloned(),
            );
        }
        let mut local_url = existing_local.cloned();
        let mut remote_url = existing_remote.cloned();
        match classify_endpoint_kind(&active_url) {
            ServerEndpointKind::Local => local_url = Some(active_url.clone()),
            ServerEndpointKind::Remote => remote_url = Some(active_url.clone()),
        }
        Self::from_parts(active_url, local_url, remote_url)
    }
}

pub(crate) fn classify_endpoint_kind(url: &ServerUrl) -> ServerEndpointKind {
    let Some(host) = extract_url_host(url.as_str()) else {
        return ServerEndpointKind::Remote;
    };
    if is_local_host(host) {
        ServerEndpointKind::Local
    } else {
        ServerEndpointKind::Remote
    }
}

fn parse_bare_host_and_port(
    host_port: &str,
) -> Result<(&str, String, Option<u16>), ButterfinError> {
    if host_port.is_empty() {
        return Err(ButterfinError::InvalidUrl {
            reason: "expected a valid server host".into(),
        });
    }
    if host_port.parse::<Ipv6Addr>().is_ok() {
        return Ok((host_port, format!("[{host_port}]"), None));
    }
    if host_port.starts_with(':') {
        return Err(ButterfinError::InvalidUrl {
            reason: "expected a valid server host".into(),
        });
    }
    if let Some(bracketed) = host_port.strip_prefix('[') {
        let Some((inner, rest)) = bracketed.split_once(']') else {
            return Err(ButterfinError::InvalidUrl {
                reason: "unclosed IPv6 address".into(),
            });
        };
        let host = inner.split('%').next().unwrap_or("");
        if host.is_empty() || host.parse::<Ipv6Addr>().is_err() {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid IPv6 host".into(),
            });
        }
        let port = if rest.is_empty() {
            None
        } else if let Some(port_str) = rest.strip_prefix(':') {
            Some(parse_port_number(port_str)?)
        } else {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid server port".into(),
            });
        };
        return Ok((host, format!("[{inner}]"), port));
    }
    if let Some((host, port_str)) = host_port.rsplit_once(':') {
        if host.is_empty() || host.contains(':') {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid server host".into(),
            });
        }
        let port = parse_port_number(port_str)?;
        return Ok((host, host.to_string(), Some(port)));
    }
    Ok((host_port, host_port.to_string(), None))
}

fn parse_port_number(port_str: &str) -> Result<u16, ButterfinError> {
    if port_str.is_empty() || !port_str.bytes().all(|b| b.is_ascii_digit()) {
        return Err(ButterfinError::InvalidUrl {
            reason: "expected a valid port number".into(),
        });
    }
    let port = port_str
        .parse::<u16>()
        .map_err(|_| ButterfinError::InvalidUrl {
            reason: "port number out of range".into(),
        })?;
    if port == 0 {
        return Err(ButterfinError::InvalidUrl {
            reason: "port number must be between 1 and 65535".into(),
        });
    }
    Ok(port)
}

fn is_local_host(host: &str) -> bool {
    if let Ok(ip) = host.parse::<Ipv4Addr>() {
        return is_local_ipv4(ip);
    }
    if let Ok(ip) = host.parse::<Ipv6Addr>() {
        return is_local_ipv6(ip);
    }
    let normalized = host.trim_end_matches('.').to_ascii_lowercase();
    if normalized.is_empty() {
        return false;
    }
    normalized == "localhost"
        || normalized.ends_with(".localhost")
        || !normalized.contains('.')
        || normalized.ends_with(".local")
        || normalized.ends_with(".lan")
        || normalized.ends_with(".home")
        || normalized.ends_with(".internal")
}

pub(crate) fn resolve_endpoint_kind(
    active_url: &ServerUrl,
    local_url: Option<&ServerUrl>,
    remote_url: Option<&ServerUrl>,
) -> ServerEndpointKind {
    if local_url.is_some_and(|local| local == active_url) {
        ServerEndpointKind::Local
    } else if remote_url.is_some_and(|remote| remote == active_url) {
        ServerEndpointKind::Remote
    } else {
        classify_endpoint_kind(active_url)
    }
}

pub(crate) fn rewrite_url_base(url: &str, old_bases: &[&str], new_base: &str) -> Option<String> {
    let new_base = new_base.trim_end_matches('/');
    for &old_base in old_bases {
        let old_base = old_base.trim_end_matches('/');
        if old_base.is_empty() || old_base == new_base {
            continue;
        }
        if let Some(rest) = url.strip_prefix(old_base)
            && (rest.is_empty() || rest.starts_with('/') || rest.starts_with('?'))
        {
            return Some(format!("{new_base}{rest}"));
        }
    }
    None
}

fn extract_url_host(raw: &str) -> Option<&str> {
    let (_, after_scheme) = raw.split_once("://")?;
    let authority = after_scheme.split(['/', '?', '#']).next()?;
    let host_port = authority
        .rsplit_once('@')
        .map_or(authority, |(_, host)| host);
    if host_port.is_empty() {
        return None;
    }
    if let Some(bracketed) = host_port.strip_prefix('[') {
        let inner = bracketed.split(']').next()?;
        let host = inner.split('%').next()?;
        return (!host.is_empty()).then_some(host);
    }
    let host = host_port
        .split_once(':')
        .map_or(host_port, |(host, _)| host);
    (!host.is_empty()).then_some(host)
}

fn is_local_ipv4(ip: Ipv4Addr) -> bool {
    ip.is_private() || ip.is_loopback() || ip.is_link_local()
}

fn is_local_ipv6(ip: Ipv6Addr) -> bool {
    if ip.is_loopback() {
        return true;
    }
    if let Some(mapped) = ip.to_ipv4_mapped() {
        return is_local_ipv4(mapped);
    }
    let first = ip.segments()[0];
    (first & 0xfe00) == 0xfc00 || (first & 0xffc0) == 0xfe80
}

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub(crate) struct ItemId(String);

impl ItemId {
    pub(crate) fn parse(raw: impl Into<String>) -> Result<Self, ButterfinError> {
        let raw = raw.into();
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "item ID cannot be empty".into(),
            });
        }
        Ok(Self(trimmed.to_string()))
    }

    pub(crate) fn as_str(&self) -> &str {
        &self.0
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DeviceIdentity {
    pub(crate) device_id: String,
    pub(crate) device_name: String,
}

impl DeviceIdentity {
    pub(crate) fn new(device_id: String, device_name: String) -> Self {
        let device_name = if device_name.trim().is_empty() {
            "Butterfin Device".into()
        } else {
            device_name.trim().to_string()
        };
        Self {
            device_id,
            device_name,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AccentPalette {
    #[default]
    Lavender,
    Sky,
    Sage,
    Butter,
    Amber,
    Coral,
}

impl AccentPalette {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Lavender => "lavender",
            Self::Sky => "sky",
            Self::Sage => "sage",
            Self::Butter => "butter",
            Self::Amber => "amber",
            Self::Coral => "coral",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "lavender" => Some(Self::Lavender),
            "sky" => Some(Self::Sky),
            "sage" => Some(Self::Sage),
            "butter" => Some(Self::Butter),
            "amber" => Some(Self::Amber),
            "coral" => Some(Self::Coral),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubtitleSize {
    Small,
    #[default]
    Medium,
    Large,
    ExtraLarge,
}

impl SubtitleSize {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Small => "small",
            Self::Medium => "medium",
            Self::Large => "large",
            Self::ExtraLarge => "extra_large",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "small" => Some(Self::Small),
            "medium" => Some(Self::Medium),
            "large" => Some(Self::Large),
            "extra_large" => Some(Self::ExtraLarge),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubtitleColor {
    #[default]
    White,
    Yellow,
    Cyan,
    LightGray,
}

impl SubtitleColor {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::White => "white",
            Self::Yellow => "yellow",
            Self::Cyan => "cyan",
            Self::LightGray => "light_gray",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "white" => Some(Self::White),
            "yellow" => Some(Self::Yellow),
            "cyan" => Some(Self::Cyan),
            "light_gray" => Some(Self::LightGray),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubtitleBackground {
    None,
    #[default]
    SemiTransparent,
    Opaque,
}

impl SubtitleBackground {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::SemiTransparent => "semi_transparent",
            Self::Opaque => "opaque",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "none" => Some(Self::None),
            "semi_transparent" => Some(Self::SemiTransparent),
            "opaque" => Some(Self::Opaque),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubtitleEdge {
    None,
    #[default]
    DropShadow,
    Outline,
}

impl SubtitleEdge {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::DropShadow => "drop_shadow",
            Self::Outline => "outline",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "none" => Some(Self::None),
            "drop_shadow" => Some(Self::DropShadow),
            "outline" => Some(Self::Outline),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SubtitlePosition {
    Low,
    #[default]
    Default,
    Raised,
}

impl SubtitlePosition {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Low => "low",
            Self::Default => "default",
            Self::Raised => "raised",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "low" => Some(Self::Low),
            "default" => Some(Self::Default),
            "raised" => Some(Self::Raised),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct SubtitleStyle {
    pub size: SubtitleSize,
    pub color: SubtitleColor,
    pub background: SubtitleBackground,
    pub edge: SubtitleEdge,
    pub position: SubtitlePosition,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaSegmentKind {
    Intro,
    Outro,
    Recap,
    Preview,
    Commercial,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SegmentSkipMode {
    #[default]
    Ask,
    AutoSkip,
    Off,
}

impl SegmentSkipMode {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Ask => "ask",
            Self::AutoSkip => "auto_skip",
            Self::Off => "off",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "ask" => Some(Self::Ask),
            "auto_skip" => Some(Self::AutoSkip),
            "off" => Some(Self::Off),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct SegmentSkipPreferences {
    pub intro: SegmentSkipMode,
    pub recap: SegmentSkipMode,
    pub outro: SegmentSkipMode,
    pub preview: SegmentSkipMode,
    pub commercial: SegmentSkipMode,
}
#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SubtitleMode {
    #[default]
    Default,
    Smart,
    OnlyForced,
    Always,
    None,
}

impl SubtitleMode {
    pub(crate) const fn as_jellyfin_str(self) -> &'static str {
        match self {
            Self::Default => "Default",
            Self::Smart => "Smart",
            Self::OnlyForced => "OnlyForced",
            Self::Always => "Always",
            Self::None => "None",
        }
    }

    pub(crate) fn from_jellyfin_str(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "default" => Self::Default,
            "smart" => Self::Smart,
            "onlyforced" => Self::OnlyForced,
            "always" => Self::Always,
            "none" => Self::None,
            _ => Self::Default,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LanguageOption {
    pub code: String,
    pub display_name: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LanguagePreferences {
    pub audio_language: Option<String>,
    pub subtitle_language: Option<String>,
    pub subtitle_mode: SubtitleMode,
    pub remember_audio_selections: bool,
    pub remember_subtitle_selections: bool,
}

impl Default for LanguagePreferences {
    fn default() -> Self {
        Self {
            audio_language: None,
            subtitle_language: None,
            subtitle_mode: SubtitleMode::Default,
            remember_audio_selections: true,
            remember_subtitle_selections: true,
        }
    }
}

impl LanguagePreferences {
    pub(crate) fn normalized(&self) -> Self {
        Self {
            audio_language: normalize_language_pref(self.audio_language.as_deref()),
            subtitle_language: normalize_language_pref(self.subtitle_language.as_deref()),
            subtitle_mode: self.subtitle_mode,
            remember_audio_selections: self.remember_audio_selections,
            remember_subtitle_selections: self.remember_subtitle_selections,
        }
    }
}

fn normalize_language_pref(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_ascii_lowercase)
}

const ISO_639_2_TO_1: &[(&str, &str)] = &[
    ("aar", "aa"),
    ("abk", "ab"),
    ("afr", "af"),
    ("aka", "ak"),
    ("alb", "sq"),
    ("amh", "am"),
    ("ara", "ar"),
    ("arg", "an"),
    ("arm", "hy"),
    ("asm", "as"),
    ("ava", "av"),
    ("ave", "ae"),
    ("aym", "ay"),
    ("aze", "az"),
    ("bak", "ba"),
    ("bam", "bm"),
    ("baq", "eu"),
    ("bel", "be"),
    ("ben", "bn"),
    ("bis", "bi"),
    ("bod", "bo"),
    ("bos", "bs"),
    ("bre", "br"),
    ("bul", "bg"),
    ("bur", "my"),
    ("cat", "ca"),
    ("ces", "cs"),
    ("cha", "ch"),
    ("che", "ce"),
    ("chi", "zh"),
    ("chu", "cu"),
    ("chv", "cv"),
    ("cor", "kw"),
    ("cos", "co"),
    ("cre", "cr"),
    ("cym", "cy"),
    ("cze", "cs"),
    ("dan", "da"),
    ("deu", "de"),
    ("div", "dv"),
    ("dut", "nl"),
    ("dzo", "dz"),
    ("ell", "el"),
    ("eng", "en"),
    ("epo", "eo"),
    ("est", "et"),
    ("eus", "eu"),
    ("ewe", "ee"),
    ("fao", "fo"),
    ("fas", "fa"),
    ("fij", "fj"),
    ("fin", "fi"),
    ("fra", "fr"),
    ("fre", "fr"),
    ("fry", "fy"),
    ("ful", "ff"),
    ("geo", "ka"),
    ("ger", "de"),
    ("gla", "gd"),
    ("gle", "ga"),
    ("glg", "gl"),
    ("glv", "gv"),
    ("gre", "el"),
    ("grn", "gn"),
    ("guj", "gu"),
    ("hat", "ht"),
    ("hau", "ha"),
    ("heb", "he"),
    ("her", "hz"),
    ("hin", "hi"),
    ("hmo", "ho"),
    ("hrv", "hr"),
    ("hun", "hu"),
    ("hye", "hy"),
    ("ibo", "ig"),
    ("ice", "is"),
    ("ido", "io"),
    ("iii", "ii"),
    ("iku", "iu"),
    ("ile", "ie"),
    ("ina", "ia"),
    ("ind", "id"),
    ("ipk", "ik"),
    ("isl", "is"),
    ("ita", "it"),
    ("jav", "jv"),
    ("jpn", "ja"),
    ("kal", "kl"),
    ("kan", "kn"),
    ("kas", "ks"),
    ("kat", "ka"),
    ("kau", "kr"),
    ("kaz", "kk"),
    ("khm", "km"),
    ("kik", "ki"),
    ("kin", "rw"),
    ("kir", "ky"),
    ("kom", "kv"),
    ("kon", "kg"),
    ("kor", "ko"),
    ("kua", "kj"),
    ("kur", "ku"),
    ("lao", "lo"),
    ("lat", "la"),
    ("lav", "lv"),
    ("lim", "li"),
    ("lin", "ln"),
    ("lit", "lt"),
    ("ltz", "lb"),
    ("lub", "lu"),
    ("lug", "lg"),
    ("mac", "mk"),
    ("mah", "mh"),
    ("mal", "ml"),
    ("mao", "mi"),
    ("mar", "mr"),
    ("may", "ms"),
    ("mkd", "mk"),
    ("mlg", "mg"),
    ("mlt", "mt"),
    ("mol", "ro"),
    ("mon", "mn"),
    ("mri", "mi"),
    ("msa", "ms"),
    ("mya", "my"),
    ("nau", "na"),
    ("nav", "nv"),
    ("nbl", "nr"),
    ("nde", "nd"),
    ("ndo", "ng"),
    ("nep", "ne"),
    ("nld", "nl"),
    ("nno", "nn"),
    ("nob", "nb"),
    ("nor", "no"),
    ("nya", "ny"),
    ("oci", "oc"),
    ("oji", "oj"),
    ("ori", "or"),
    ("orm", "om"),
    ("oss", "os"),
    ("pan", "pa"),
    ("per", "fa"),
    ("pli", "pi"),
    ("pol", "pl"),
    ("por", "pt"),
    ("pus", "ps"),
    ("que", "qu"),
    ("roh", "rm"),
    ("ron", "ro"),
    ("rum", "ro"),
    ("run", "rn"),
    ("rus", "ru"),
    ("sag", "sg"),
    ("san", "sa"),
    ("scc", "sr"),
    ("scr", "hr"),
    ("sin", "si"),
    ("slk", "sk"),
    ("slo", "sk"),
    ("slv", "sl"),
    ("sme", "se"),
    ("smo", "sm"),
    ("sna", "sn"),
    ("snd", "sd"),
    ("som", "so"),
    ("sot", "st"),
    ("spa", "es"),
    ("sqi", "sq"),
    ("srd", "sc"),
    ("srp", "sr"),
    ("ssw", "ss"),
    ("sun", "su"),
    ("swa", "sw"),
    ("swe", "sv"),
    ("tah", "ty"),
    ("tam", "ta"),
    ("tat", "tt"),
    ("tel", "te"),
    ("tgk", "tg"),
    ("tgl", "tl"),
    ("tha", "th"),
    ("tib", "bo"),
    ("tir", "ti"),
    ("ton", "to"),
    ("tsn", "tn"),
    ("tso", "ts"),
    ("tuk", "tk"),
    ("tur", "tr"),
    ("twi", "tw"),
    ("uig", "ug"),
    ("ukr", "uk"),
    ("urd", "ur"),
    ("uzb", "uz"),
    ("ven", "ve"),
    ("vie", "vi"),
    ("vol", "vo"),
    ("wel", "cy"),
    ("wln", "wa"),
    ("wol", "wo"),
    ("xho", "xh"),
    ("yid", "yi"),
    ("yor", "yo"),
    ("zha", "za"),
    ("zho", "zh"),
    ("zul", "zu"),
];

const QUICK_CONNECT_CODE_LENGTH: usize = 6;

pub(crate) fn normalize_quick_connect_code(raw: &str) -> Option<String> {
    let compact: String = raw
        .chars()
        .filter(|ch| !ch.is_whitespace() && *ch != '-')
        .collect();
    if compact.len() != QUICK_CONNECT_CODE_LENGTH
        || !compact.bytes().all(|byte| byte.is_ascii_digit())
    {
        return None;
    }
    Some(compact)
}

pub(crate) fn normalize_language_code(raw: Option<&str>) -> Option<String> {
    let trimmed = raw?.trim().to_ascii_lowercase();
    let primary = trimmed.split(['-', '_']).next().unwrap_or("");
    if primary.is_empty() || primary == "und" || primary == "unknown" {
        return None;
    }
    let normalized = match primary {
        "iw" => "he",
        "in" => "id",
        "ji" => "yi",
        "mo" => "ro",
        _ if primary.len() == 3 => ISO_639_2_TO_1
            .binary_search_by_key(&primary, |&(code, _)| code)
            .map(|idx| ISO_639_2_TO_1[idx].1)
            .unwrap_or(primary),
        _ => primary,
    };
    Some(normalized.to_string())
}

#[derive(Debug, Clone, PartialEq, Eq, Default, uniffi::Enum)]
pub enum SeriesSubtitlePreference {
    #[default]
    Unset,
    Off,
    Track {
        language: String,
        forced: bool,
    },
}

impl SeriesSubtitlePreference {
    pub(crate) fn normalized(&self) -> Self {
        match self {
            Self::Unset => Self::Unset,
            Self::Off => Self::Off,
            Self::Track { language, forced } => match normalize_language_code(Some(language)) {
                Some(normalized) => Self::Track {
                    language: normalized,
                    forced: *forced,
                },
                None => Self::Unset,
            },
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Default, uniffi::Record)]
pub struct SeriesTrackPreference {
    pub audio_language: Option<String>,
    pub subtitle: SeriesSubtitlePreference,
}

impl SeriesTrackPreference {
    pub(crate) fn is_empty(&self) -> bool {
        self.audio_language.is_none() && self.subtitle == SeriesSubtitlePreference::Unset
    }

    pub(crate) fn normalized(&self) -> Self {
        Self {
            audio_language: normalize_language_code(self.audio_language.as_deref()),
            subtitle: self.subtitle.normalized(),
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum StartupBehavior {
    #[default]
    AutoSignInLastUser,
    ShowProfilePicker,
}

impl StartupBehavior {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::AutoSignInLastUser => "auto_sign_in_last_user",
            Self::ShowProfilePicker => "show_profile_picker",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "auto_sign_in_last_user" => Some(Self::AutoSignInLastUser),
            "show_profile_picker" => Some(Self::ShowProfilePicker),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum MatchFrameRateMode {
    #[default]
    Off,
    SeamlessOnly,
    Always,
}

impl MatchFrameRateMode {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Off => "off",
            Self::SeamlessOnly => "seamless_only",
            Self::Always => "always",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "off" => Some(Self::Off),
            "seamless_only" => Some(Self::SeamlessOnly),
            "always" => Some(Self::Always),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum AudioNormalizationMode {
    #[default]
    Off,
    DialogueBoost,
    NightMode,
}

impl AudioNormalizationMode {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Off => "off",
            Self::DialogueBoost => "dialogue_boost",
            Self::NightMode => "night_mode",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "off" => Some(Self::Off),
            "dialogue_boost" => Some(Self::DialogueBoost),
            "night_mode" => Some(Self::NightMode),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum TimeFormatPreference {
    #[default]
    System,
    Hour24,
    Hour12,
}

impl TimeFormatPreference {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::System => "system",
            Self::Hour24 => "hour_24",
            Self::Hour12 => "hour_12",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "system" => Some(Self::System),
            "hour_24" => Some(Self::Hour24),
            "hour_12" => Some(Self::Hour12),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DateFormatPreference {
    #[default]
    System,
    DayMonthYear,
    MonthDayYear,
    Iso8601,
}

impl DateFormatPreference {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::System => "system",
            Self::DayMonthYear => "day_month_year",
            Self::MonthDayYear => "month_day_year",
            Self::Iso8601 => "iso_8601",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "system" => Some(Self::System),
            "day_month_year" => Some(Self::DayMonthYear),
            "month_day_year" => Some(Self::MonthDayYear),
            "iso_8601" => Some(Self::Iso8601),
            _ => None,
        }
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum DownloadQuality {
    Original,
    High1080p,
    #[default]
    Balanced720p,
    Compact720p,
    DataSaver480p,
}

impl DownloadQuality {
    pub(crate) const ALL: [Self; 5] = [
        Self::Original,
        Self::High1080p,
        Self::Balanced720p,
        Self::Compact720p,
        Self::DataSaver480p,
    ];

    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Original => "original",
            Self::High1080p => "high_1080p",
            Self::Balanced720p => "balanced_720p",
            Self::Compact720p => "compact_720p",
            Self::DataSaver480p => "data_saver_480p",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "original" => Some(Self::Original),
            "high_1080p" => Some(Self::High1080p),
            "balanced_720p" => Some(Self::Balanced720p),
            "compact_720p" => Some(Self::Compact720p),
            "data_saver_480p" => Some(Self::DataSaver480p),
            _ => None,
        }
    }

    pub(crate) const fn target_video_bitrate_bps(self) -> Option<u32> {
        match self {
            Self::Original => None,
            Self::High1080p => Some(8_000_000),
            Self::Balanced720p => Some(4_000_000),
            Self::Compact720p => Some(2_000_000),
            Self::DataSaver480p => Some(1_000_000),
        }
    }

    pub(crate) const fn target_audio_bitrate_bps(self) -> Option<u32> {
        match self {
            Self::Original => None,
            Self::High1080p => Some(384_000),
            Self::Balanced720p => Some(192_000),
            Self::Compact720p => Some(192_000),
            Self::DataSaver480p => Some(128_000),
        }
    }

    pub(crate) const fn target_total_bitrate_bps(self) -> Option<u32> {
        match (
            self.target_video_bitrate_bps(),
            self.target_audio_bitrate_bps(),
        ) {
            (Some(video), Some(audio)) => Some(video + audio),
            _ => None,
        }
    }

    pub(crate) const fn max_height(self) -> Option<u32> {
        match self {
            Self::Original => None,
            Self::High1080p => Some(1080),
            Self::Balanced720p => Some(720),
            Self::Compact720p => Some(720),
            Self::DataSaver480p => Some(480),
        }
    }

    pub(crate) const fn max_audio_channels(self) -> Option<u32> {
        match self {
            Self::Original | Self::High1080p | Self::Balanced720p => None,
            Self::Compact720p | Self::DataSaver480p => Some(2),
        }
    }

    pub(crate) const fn is_transcoded(self) -> bool {
        !matches!(self, Self::Original)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadStatus {
    Queued,
    Downloading,
    Paused,
    Completed,
    Failed,
}

impl DownloadStatus {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Queued => "queued",
            Self::Downloading => "downloading",
            Self::Paused => "paused",
            Self::Completed => "completed",
            Self::Failed => "failed",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "queued" => Some(Self::Queued),
            "downloading" => Some(Self::Downloading),
            "paused" => Some(Self::Paused),
            "completed" => Some(Self::Completed),
            "failed" => Some(Self::Failed),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadFailureReason {
    Network,
    InsufficientStorage,
    Auth,
    MissingFiles,
    ServerError,
}

impl DownloadFailureReason {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Network => "network",
            Self::InsufficientStorage => "insufficient_storage",
            Self::Auth => "auth",
            Self::MissingFiles => "missing_files",
            Self::ServerError => "server_error",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "network" => Some(Self::Network),
            "insufficient_storage" => Some(Self::InsufficientStorage),
            "auth" => Some(Self::Auth),
            "missing_files" => Some(Self::MissingFiles),
            "server_error" => Some(Self::ServerError),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadCompatibilityWarning {
    UnsupportedAudio,
    UnsupportedVideo,
    UnsupportedHdr,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackMode {
    OnlineDirectPlay,
    OnlineTranscode {
        is_hls: bool,
    },
    OfflineOriginal {
        download_id: String,
    },
    OfflineTranscoded {
        download_id: String,
        quality: DownloadQuality,
    },
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackPreference {
    #[default]
    PreferOffline,
    ForceOnline,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct AppSettings {
    pub accent: AccentPalette,
    pub max_bitrate_bps: Option<u32>,
    pub seek_back_seconds: u32,
    pub seek_forward_seconds: u32,
    pub subtitle_style: SubtitleStyle,
    pub segment_skip_preferences: SegmentSkipPreferences,
    pub auto_play_next_episode: bool,
    pub idle_timeout_minutes: Option<u32>,
    pub startup_behavior: StartupBehavior,
    pub match_frame_rate_mode: MatchFrameRateMode,
    pub audio_offset_ms: i32,
    pub audio_normalization_mode: AudioNormalizationMode,
    pub time_format: TimeFormatPreference,
    pub date_format: DateFormatPreference,
    pub download_quality: DownloadQuality,
    pub download_wifi_only: bool,
    pub delete_download_after_watching: bool,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            accent: AccentPalette::default(),
            max_bitrate_bps: None,
            seek_back_seconds: DEFAULT_SEEK_BACK_SECONDS,
            seek_forward_seconds: DEFAULT_SEEK_FORWARD_SECONDS,
            subtitle_style: SubtitleStyle::default(),
            segment_skip_preferences: SegmentSkipPreferences::default(),
            auto_play_next_episode: true,
            idle_timeout_minutes: Some(DEFAULT_IDLE_TIMEOUT_MINUTES),
            startup_behavior: StartupBehavior::default(),
            match_frame_rate_mode: MatchFrameRateMode::default(),
            audio_offset_ms: 0,
            audio_normalization_mode: AudioNormalizationMode::default(),
            time_format: TimeFormatPreference::default(),
            date_format: DateFormatPreference::default(),
            download_quality: DownloadQuality::default(),
            download_wifi_only: true,
            delete_download_after_watching: false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct BitrateOption {
    pub max_bitrate_bps: Option<u32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct IdleTimeoutOption {
    pub minutes: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct IdleBackdropItem {
    pub id: String,
    pub title: String,
    pub year: Option<u32>,
    pub backdrop_url: String,
    pub logo_url: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct HdrCapabilities {
    pub hdr10: bool,
    pub hdr10_plus: bool,
    pub hlg: bool,
    pub dolby_vision: bool,
}

impl HdrCapabilities {
    pub(crate) const SDR_ONLY: Self = Self {
        hdr10: false,
        hdr10_plus: false,
        hlg: false,
        dolby_vision: false,
    };
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DisplayProfile {
    Tv,
    Mobile,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct ImageWidths {
    pub(crate) poster_px: u32,
    pub(crate) card_px: u32,
    pub(crate) backdrop_px: u32,
}

impl DisplayProfile {
    pub(crate) const fn image_widths(self) -> ImageWidths {
        match self {
            Self::Tv => ImageWidths {
                poster_px: 260,
                card_px: 560,
                backdrop_px: 1280,
            },
            Self::Mobile => ImageWidths {
                poster_px: 300,
                card_px: 360,
                backdrop_px: 960,
            },
        }
    }

    pub(crate) const fn cache_tag(self) -> &'static str {
        match self {
            Self::Tv => "tv",
            Self::Mobile => "mobile",
        }
    }

    pub(crate) const fn supports_downloads(self) -> bool {
        match self {
            Self::Tv => false,
            Self::Mobile => true,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ActiveSession {
    pub(crate) account_id: String,
    pub(crate) server_url: ServerUrl,
    pub(crate) local_url: Option<ServerUrl>,
    pub(crate) remote_url: Option<ServerUrl>,
    pub(crate) active_endpoint_kind: ServerEndpointKind,
    pub(crate) server_name: String,
    pub(crate) server_id: String,
    pub(crate) user_id: String,
    pub(crate) username: String,
    pub(crate) avatar_url: Option<String>,
    pub(crate) access_token: String,
    pub(crate) has_pin: bool,
}

impl ActiveSession {
    pub(crate) fn account_id_for(server_id: &str, user_id: &str) -> String {
        format!("{server_id}:{user_id}")
    }

    pub(crate) fn has_dual_endpoints(&self) -> bool {
        matches!(
            (&self.local_url, &self.remote_url),
            (Some(local), Some(remote)) if local != remote
        )
    }

    pub(crate) fn alternate_endpoint(&self) -> Option<(ServerUrl, ServerEndpointKind)> {
        if self.local_url.as_ref() == Some(&self.server_url) {
            return self
                .remote_url
                .as_ref()
                .filter(|remote| *remote != &self.server_url)
                .cloned()
                .map(|url| (url, ServerEndpointKind::Remote));
        }
        if self.remote_url.as_ref() == Some(&self.server_url) {
            return self
                .local_url
                .as_ref()
                .filter(|local| *local != &self.server_url)
                .cloned()
                .map(|url| (url, ServerEndpointKind::Local));
        }
        self.local_url
            .as_ref()
            .filter(|local| *local != &self.server_url)
            .cloned()
            .map(|url| (url, ServerEndpointKind::Local))
            .or_else(|| {
                self.remote_url
                    .as_ref()
                    .filter(|remote| *remote != &self.server_url)
                    .cloned()
                    .map(|url| (url, ServerEndpointKind::Remote))
            })
    }

    pub(crate) fn with_active_url(&self, active_url: ServerUrl) -> Self {
        let mut updated = self.clone();
        let old_base = updated.server_url.as_str().to_string();
        if let Some(ref avatar_url) = updated.avatar_url
            && let Some(rewritten) =
                rewrite_url_base(avatar_url, &[old_base.as_str()], active_url.as_str())
        {
            updated.avatar_url = Some(rewritten);
        }
        updated.active_endpoint_kind = resolve_endpoint_kind(
            &active_url,
            updated.local_url.as_ref(),
            updated.remote_url.as_ref(),
        );
        updated.server_url = active_url;
        updated
    }

    pub(crate) fn summary(&self) -> SessionSummary {
        SessionSummary {
            account_id: self.account_id.clone(),
            server_id: self.server_id.clone(),
            server_url: self.server_url.as_str().to_string(),
            local_url: self.local_url.as_ref().map(|url| url.as_str().to_string()),
            remote_url: self.remote_url.as_ref().map(|url| url.as_str().to_string()),
            active_endpoint_kind: self.active_endpoint_kind,
            server_name: self.server_name.clone(),
            user_id: self.user_id.clone(),
            username: self.username.clone(),
            avatar_url: self.avatar_url.clone(),
            has_pin: self.has_pin,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SessionSummary {
    pub account_id: String,
    pub server_id: String,
    pub server_url: String,
    pub local_url: Option<String>,
    pub remote_url: Option<String>,
    pub active_endpoint_kind: ServerEndpointKind,
    pub server_name: String,
    pub user_id: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub has_pin: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SavedServer {
    pub server_id: String,
    pub server_name: String,
    pub server_url: String,
    pub local_url: Option<String>,
    pub remote_url: Option<String>,
    pub active_endpoint_kind: ServerEndpointKind,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SavedAccount {
    pub account_id: String,
    pub server_id: String,
    pub server_name: String,
    pub server_url: String,
    pub user_id: String,
    pub username: String,
    pub avatar_url: Option<String>,
    pub is_active: bool,
    pub has_pin: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServerInfo {
    pub id: String,
    pub server_name: String,
    pub version: String,
    pub product_name: String,
    pub startup_wizard_completed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DiscoveredServer {
    pub id: String,
    pub name: String,
    pub url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PublicUser {
    pub id: String,
    pub name: String,
    pub avatar_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServerConnectionInfo {
    pub info: ServerInfo,
    pub server_url: String,
    pub quick_connect_enabled: bool,
    pub public_users: Vec<PublicUser>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct QuickConnectSession {
    pub secret: String,
    pub code: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum QuickConnectStatus {
    Pending,
    Authorized,
    Expired,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum QuickConnectAuthorizeOutcome {
    Authorized,
    InvalidOrExpiredCode,
    DisabledOnServer,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum LibraryKind {
    Movies,
    TvShows,
    Collections,
    Other,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct LibrarySummary {
    pub id: String,
    pub name: String,
    pub kind: LibraryKind,
}

#[derive(Debug, Default, Clone, PartialEq, uniffi::Record)]
pub struct LibraryScanStatus {
    pub is_running: bool,
    pub progress_percent: Option<f32>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum RailKind {
    ContinueWatching,
    Downloads,
    Favorites,
    Collections,
    Latest {
        #[serde(default)]
        library_id: String,
        library_name: String,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum HomeSectionId {
    ContinueWatching,
    Downloads,
    Favorites,
    Collections,
    LatestLibrary { library_id: String },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct HomeSectionConfig {
    pub id: HomeSectionId,
    pub visible: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct HomeLayoutPreferences {
    pub sections: Vec<HomeSectionConfig>,
}

fn supports_latest_home_rail(kind: LibraryKind) -> bool {
    match kind {
        LibraryKind::Movies | LibraryKind::TvShows | LibraryKind::Other => true,
        LibraryKind::Collections => false,
    }
}

fn default_home_section_visibility(id: &HomeSectionId) -> bool {
    match id {
        HomeSectionId::ContinueWatching
        | HomeSectionId::Downloads
        | HomeSectionId::LatestLibrary { .. } => true,
        HomeSectionId::Favorites | HomeSectionId::Collections => false,
    }
}

impl HomeLayoutPreferences {
    pub(crate) fn default_for_libraries(
        libraries: &[LibrarySummary],
        profile: DisplayProfile,
    ) -> Self {
        let include_downloads = profile.supports_downloads();
        let mut sections = Vec::with_capacity(libraries.len() + 4);
        sections.push(HomeSectionConfig {
            id: HomeSectionId::ContinueWatching,
            visible: true,
        });
        if include_downloads {
            sections.push(HomeSectionConfig {
                id: HomeSectionId::Downloads,
                visible: true,
            });
        }
        let mut seen_libraries = HashSet::new();
        for library in libraries {
            if !supports_latest_home_rail(library.kind) {
                continue;
            }
            let library_id = library.id.trim();
            if library_id.is_empty() || !seen_libraries.insert(library_id) {
                continue;
            }
            sections.push(HomeSectionConfig {
                id: HomeSectionId::LatestLibrary {
                    library_id: library_id.to_string(),
                },
                visible: true,
            });
        }
        sections.push(HomeSectionConfig {
            id: HomeSectionId::Favorites,
            visible: false,
        });
        sections.push(HomeSectionConfig {
            id: HomeSectionId::Collections,
            visible: false,
        });
        Self { sections }
    }

    pub(crate) fn reconcile(&self, libraries: &[LibrarySummary], profile: DisplayProfile) -> Self {
        if self.sections.is_empty() {
            return Self::default_for_libraries(libraries, profile);
        }

        let include_downloads = profile.supports_downloads();
        let eligible_libraries: Vec<&str> = libraries
            .iter()
            .filter(|library| supports_latest_home_rail(library.kind))
            .map(|library| library.id.trim())
            .filter(|id| !id.is_empty())
            .collect();
        let valid_library_ids: HashSet<&str> = eligible_libraries.iter().copied().collect();

        let mut seen = HashSet::with_capacity(self.sections.len() + eligible_libraries.len() + 4);
        let mut sections = Vec::with_capacity(self.sections.len() + eligible_libraries.len() + 4);

        for section in &self.sections {
            let normalized_id = match &section.id {
                HomeSectionId::ContinueWatching => HomeSectionId::ContinueWatching,
                HomeSectionId::Downloads => {
                    if !include_downloads {
                        continue;
                    }
                    HomeSectionId::Downloads
                }
                HomeSectionId::Favorites => HomeSectionId::Favorites,
                HomeSectionId::Collections => HomeSectionId::Collections,
                HomeSectionId::LatestLibrary { library_id } => {
                    let trimmed = library_id.trim();
                    if trimmed.is_empty() || !valid_library_ids.contains(trimmed) {
                        continue;
                    }
                    HomeSectionId::LatestLibrary {
                        library_id: trimmed.to_string(),
                    }
                }
            };
            if seen.insert(normalized_id.clone()) {
                sections.push(HomeSectionConfig {
                    id: normalized_id,
                    visible: section.visible,
                });
            }
        }

        for library_id in eligible_libraries {
            let id = HomeSectionId::LatestLibrary {
                library_id: library_id.to_string(),
            };
            if seen.insert(id.clone()) {
                sections.push(HomeSectionConfig { id, visible: true });
            }
        }

        append_missing_builtin_sections(&mut sections, &mut seen, include_downloads);
        Self { sections }
    }

    pub(crate) fn normalized_without_pruning(&self, profile: DisplayProfile) -> Self {
        if self.sections.is_empty() {
            return Self::default_for_libraries(&[], profile);
        }

        let include_downloads = profile.supports_downloads();
        let mut seen = HashSet::with_capacity(self.sections.len() + 4);
        let mut sections = Vec::with_capacity(self.sections.len() + 4);

        for section in &self.sections {
            let normalized_id = match &section.id {
                HomeSectionId::ContinueWatching => HomeSectionId::ContinueWatching,
                HomeSectionId::Downloads => {
                    if !include_downloads {
                        continue;
                    }
                    HomeSectionId::Downloads
                }
                HomeSectionId::Favorites => HomeSectionId::Favorites,
                HomeSectionId::Collections => HomeSectionId::Collections,
                HomeSectionId::LatestLibrary { library_id } => {
                    let trimmed = library_id.trim();
                    if trimmed.is_empty() {
                        continue;
                    }
                    HomeSectionId::LatestLibrary {
                        library_id: trimmed.to_string(),
                    }
                }
            };
            if seen.insert(normalized_id.clone()) {
                sections.push(HomeSectionConfig {
                    id: normalized_id,
                    visible: section.visible,
                });
            }
        }

        append_missing_builtin_sections(&mut sections, &mut seen, include_downloads);
        Self { sections }
    }

    pub(crate) fn is_section_visible(&self, target: &HomeSectionId) -> bool {
        if self.sections.is_empty() {
            return default_home_section_visibility(target);
        }
        self.sections
            .iter()
            .find(|section| &section.id == target)
            .map_or_else(
                || default_home_section_visibility(target),
                |section| section.visible,
            )
    }
}

fn append_missing_builtin_sections(
    sections: &mut Vec<HomeSectionConfig>,
    seen: &mut HashSet<HomeSectionId>,
    include_downloads: bool,
) {
    let mut builtins = vec![HomeSectionConfig {
        id: HomeSectionId::ContinueWatching,
        visible: true,
    }];
    if include_downloads {
        builtins.push(HomeSectionConfig {
            id: HomeSectionId::Downloads,
            visible: true,
        });
    }
    builtins.push(HomeSectionConfig {
        id: HomeSectionId::Favorites,
        visible: false,
    });
    builtins.push(HomeSectionConfig {
        id: HomeSectionId::Collections,
        visible: false,
    });
    for builtin in builtins {
        if seen.insert(builtin.id.clone()) {
            sections.push(builtin);
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaKind {
    Movie,
    Series,
    Season,
    Episode,
    Collection,
    Other,
}

impl MediaKind {
    pub(crate) const fn as_key(self) -> &'static str {
        match self {
            Self::Movie => "movie",
            Self::Series => "series",
            Self::Season => "season",
            Self::Episode => "episode",
            Self::Collection => "collection",
            Self::Other => "other",
        }
    }

    pub(crate) fn from_key(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "movie" => Some(Self::Movie),
            "series" => Some(Self::Series),
            "season" => Some(Self::Season),
            "episode" => Some(Self::Episode),
            "collection" => Some(Self::Collection),
            "other" => Some(Self::Other),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum CardAspect {
    Poster,
    Backdrop,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum CardClickAction {
    Play,
    OpenSeries,
    OpenCollection,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum CardBadge {
    RemainingMinutes { minutes: u32 },
    NextUp,
    UnwatchedCount { count: u32 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct CriticRating {
    pub score: u32,
    pub is_fresh: bool,
}

#[derive(Debug, Default, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct ItemMetadata {
    pub year: Option<u32>,
    pub runtime_minutes: Option<u32>,
    pub community_rating: Option<f32>,
    #[serde(default)]
    #[uniffi(default = None)]
    pub critic_rating: Option<CriticRating>,
    pub official_rating: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum ItemSubtitle {
    Year {
        year: u32,
    },
    Season {
        season_number: Option<u32>,
        season_title: Option<String>,
    },
    Episode {
        season_number: Option<u32>,
        episode_number: Option<u32>,
        episode_title: Option<String>,
    },
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaCard {
    pub id: String,
    pub title: String,
    pub subtitle: Option<ItemSubtitle>,
    pub metadata: ItemMetadata,
    pub overview: Option<String>,
    pub badge: Option<CardBadge>,
    pub kind: MediaKind,
    pub aspect: CardAspect,
    pub click_action: CardClickAction,
    pub series_id: Option<String>,
    pub series_name: Option<String>,
    pub image_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub progress_fraction: Option<f32>,
    pub can_resume: bool,
    pub is_played: bool,
    pub is_favorite: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaRail {
    pub id: String,
    pub kind: RailKind,
    pub items: Vec<MediaCard>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct HomeFeed {
    pub libraries: Vec<LibrarySummary>,
    pub rails: Vec<MediaRail>,
    #[serde(skip)]
    #[uniffi(default = false)]
    pub is_offline: bool,
}

#[derive(Debug, Default, Clone, PartialEq, uniffi::Record)]
pub struct FavoritesFeed {
    pub movies: Vec<MediaCard>,
    pub series: Vec<MediaCard>,
    pub episodes: Vec<MediaCard>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum LibrarySortBy {
    #[default]
    Title,
    DateAdded,
    ReleaseDate,
    CommunityRating,
    CriticRating,
    Runtime,
    Random,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SortOrder {
    #[default]
    Ascending,
    Descending,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum WatchStatusFilter {
    #[default]
    All,
    Unwatched,
    Watched,
    Resumable,
}

#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct LibraryFilters {
    pub watch_status: WatchStatusFilter,
    pub favorites_only: bool,
    pub genres: Vec<String>,
    pub years: Vec<u32>,
    pub official_ratings: Vec<String>,
    pub tags: Vec<String>,
    pub starts_with: Option<String>,
}

impl LibraryFilters {
    pub(crate) fn normalized(self) -> Result<Self, ButterfinError> {
        Ok(Self {
            watch_status: self.watch_status,
            favorites_only: self.favorites_only,
            genres: normalize_string_list(self.genres),
            years: normalize_years(self.years),
            official_ratings: normalize_string_list(self.official_ratings),
            tags: normalize_string_list(self.tags),
            starts_with: normalize_starts_with(self.starts_with)?,
        })
    }
}

#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
#[serde(default)]
pub struct LibraryViewPreferences {
    pub sort_by: LibrarySortBy,
    pub sort_order: SortOrder,
    pub filters: LibraryFilters,
}

impl LibraryViewPreferences {
    pub(crate) fn normalized(self) -> Result<Self, ButterfinError> {
        Ok(Self {
            sort_by: self.sort_by,
            sort_order: self.sort_order,
            filters: self.filters.normalized()?,
        })
    }
}

#[derive(Debug, Default, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LibraryFilterOptions {
    pub genres: Vec<String>,
    pub years: Vec<u32>,
    pub official_ratings: Vec<String>,
    pub tags: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct LibraryPageRequest {
    pub library_id: String,
    pub library_kind: LibraryKind,
    pub sort_by: LibrarySortBy,
    pub sort_order: SortOrder,
    pub filters: LibraryFilters,
    pub start_index: u32,
    pub limit: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct LibraryQuery {
    pub(crate) library_id: ItemId,
    pub(crate) library_kind: LibraryKind,
    pub(crate) sort_by: LibrarySortBy,
    pub(crate) sort_order: SortOrder,
    pub(crate) filters: LibraryFilters,
    pub(crate) start_index: u32,
    pub(crate) limit: u32,
}

impl LibraryQuery {
    pub(crate) fn new(request: LibraryPageRequest) -> Result<Self, ButterfinError> {
        let library_id = ItemId::parse(request.library_id)?;
        let filters = request.filters.normalized()?;

        Ok(Self {
            library_id,
            library_kind: request.library_kind,
            sort_by: request.sort_by,
            sort_order: request.sort_order,
            filters,
            start_index: request.start_index,
            limit: request.limit.clamp(1, 200),
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct GenreQuery {
    pub(crate) genre: String,
    pub(crate) limit: u32,
}

impl GenreQuery {
    pub(crate) fn new(genre: impl Into<String>, limit: u32) -> Result<Self, ButterfinError> {
        let raw = genre.into();
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "genre cannot be empty".into(),
            });
        }
        Ok(Self {
            genre: trimmed.to_string(),
            limit: limit.clamp(1, 200),
        })
    }
}

fn normalize_starts_with(raw: Option<String>) -> Result<Option<String>, ButterfinError> {
    let Some(raw) = raw else {
        return Ok(None);
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(None);
    }
    if trimmed == "#" {
        return Ok(Some("#".into()));
    }
    let mut chars = trimmed.chars();
    match (chars.next(), chars.next()) {
        (Some(ch), None) if ch.is_ascii_alphabetic() => {
            Ok(Some(ch.to_ascii_uppercase().to_string()))
        }
        _ => Err(ButterfinError::InvalidInput {
            reason: format!(
                "starts_with filter must be '#' or a single ASCII letter, got '{trimmed}'"
            ),
        }),
    }
}

fn normalize_string_list(values: Vec<String>) -> Vec<String> {
    let mut seen = HashSet::new();
    values
        .into_iter()
        .filter_map(|value| {
            let trimmed = value.trim();
            if trimmed.is_empty() {
                return None;
            }
            let normalized = trimmed.to_string();
            seen.insert(normalized.clone()).then_some(normalized)
        })
        .collect()
}

fn normalize_years(values: Vec<u32>) -> Vec<u32> {
    let mut seen = HashSet::new();
    values
        .into_iter()
        .filter(|&year| year > 0 && seen.insert(year))
        .collect()
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum SearchScope {
    All,
    Movies,
    Shows,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum SearchTarget {
    Text(String),
    Person(ItemId),
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct SearchQuery {
    pub(crate) target: SearchTarget,
    pub(crate) scope: SearchScope,
    pub(crate) limit: u32,
}

impl SearchQuery {
    pub(crate) fn new(
        term: impl Into<String>,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Self, ButterfinError> {
        let raw = term.into();
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "search query cannot be empty".into(),
            });
        }
        Ok(Self {
            target: SearchTarget::Text(trimmed.to_string()),
            scope,
            limit: limit.clamp(1, 100),
        })
    }

    pub(crate) fn by_person(
        person_id: impl Into<String>,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Self, ButterfinError> {
        let person_id = ItemId::parse(person_id)?;
        Ok(Self {
            target: SearchTarget::Person(person_id),
            scope,
            limit: limit.clamp(1, 100),
        })
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct LibraryPage {
    pub items: Vec<MediaCard>,
    pub total_count: u32,
    pub next_start_index: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SeasonSummary {
    pub id: String,
    pub name: String,
    pub index_number: Option<u32>,
    pub episode_count: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct EpisodeItem {
    pub id: String,
    pub title: String,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
    pub metadata: ItemMetadata,
    pub overview: Option<String>,
    pub image_url: Option<String>,
    pub progress_fraction: Option<f32>,
    pub resume_position_ms: u64,
    pub remaining_minutes: Option<u32>,
    pub can_resume: bool,
    pub is_played: bool,
    pub is_favorite: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SeriesOverview {
    pub id: String,
    pub title: String,
    pub metadata: ItemMetadata,
    pub overview: Option<String>,
    pub backdrop_url: Option<String>,
    pub seasons: Vec<SeasonSummary>,
    pub selected_season_id: Option<String>,
    pub focus_episode_id: Option<String>,
    pub episodes: Vec<EpisodeItem>,
    #[uniffi(default = None)]
    pub saved_track_preference: Option<SeriesTrackPreference>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PersonCredit {
    pub id: String,
    pub name: String,
    pub role: Option<String>,
    pub image_url: Option<String>,
    pub initials: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum VideoResolutionTier {
    Uhd4k,
    Hd1080p,
    Hd720p,
    Other { height: u32 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum AudioChannelLayout {
    Surround71,
    Surround51,
    Stereo,
    Other { channels: u32 },
}

#[derive(Debug, Default, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaBadges {
    pub resolution: Option<VideoResolutionTier>,
    pub video_range: Option<String>,
    pub audio_codec: Option<String>,
    pub audio_channels: Option<AudioChannelLayout>,
    pub has_subtitles: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct MediaVersionOption {
    pub id: String,
    pub name: String,
    pub resolution: Option<VideoResolutionTier>,
    pub video_range: Option<String>,
    pub video_codec: Option<String>,
    pub container: Option<String>,
    pub bitrate_bps: Option<u32>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct ItemDetail {
    pub id: String,
    pub title: String,
    pub subtitle: Option<ItemSubtitle>,
    pub metadata: ItemMetadata,
    pub overview: Option<String>,
    pub tagline: Option<String>,
    pub genres: Vec<String>,
    pub directors: Vec<String>,
    pub writers: Vec<String>,
    pub cast: Vec<PersonCredit>,
    pub media_badges: MediaBadges,
    pub media_versions: Vec<MediaVersionOption>,
    pub kind: MediaKind,
    pub backdrop_url: Option<String>,
    pub poster_url: Option<String>,
    pub series_id: Option<String>,
    pub series_name: Option<String>,
    pub progress_fraction: Option<f32>,
    pub can_start_over: bool,
    pub is_played: bool,
    pub is_favorite: bool,
    pub resume_position_ms: u64,
    pub similar: Vec<MediaCard>,
    pub extras: Vec<MediaCard>,
    pub local_trailer_id: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum PlayMethod {
    DirectPlay,
    Transcode,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PlaybackEvent {
    Started,
    Progress,
    Paused,
    Unpaused,
    Stopped,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum AudioCodec {
    Aac,
    Mp3,
    Ac3,
    Eac3,
    Opus,
    Flac,
    Vorbis,
    Dts,
    TrueHd,
}

impl AudioCodec {
    pub(crate) fn supported_in_mp4(self) -> bool {
        match self {
            Self::Aac | Self::Mp3 | Self::Ac3 | Self::Eac3 | Self::Opus | Self::Flac => true,
            Self::Vorbis | Self::Dts | Self::TrueHd => false,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, uniffi::Enum)]
pub enum SubtitleCodec {
    Srt,
    Vtt,
    Ass,
    Ttml,
    Tx3g,
    Pgs,
    VobSub,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SubtitleSelection {
    #[default]
    Off,
    Track {
        index: u32,
    },
}

#[derive(Debug, Default, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum AudioCodecPreference {
    #[default]
    SafeFallback,
    DeviceSupported {
        codecs: Vec<AudioCodec>,
    },
}

impl AudioCodecPreference {
    pub(crate) fn supports_direct_play(
        &self,
        codec_kind: Option<AudioCodec>,
        container: Option<&str>,
    ) -> bool {
        let Some(codec) = codec_kind else {
            return false;
        };
        let include_mkv_only = !container.is_some_and(|raw| {
            raw.split(',').any(|token| {
                matches!(
                    token.trim().to_ascii_lowercase().as_str(),
                    "mp4" | "m4v" | "mov"
                )
            })
        });
        match self {
            Self::SafeFallback => matches!(codec, AudioCodec::Aac | AudioCodec::Mp3),
            Self::DeviceSupported { codecs } => {
                let has_matching = codecs
                    .iter()
                    .any(|candidate| include_mkv_only || candidate.supported_in_mp4());
                if !has_matching {
                    matches!(codec, AudioCodec::Aac | AudioCodec::Mp3)
                } else {
                    codecs.contains(&codec) && (include_mkv_only || codec.supported_in_mp4())
                }
            }
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, uniffi::Enum)]
pub enum VideoCodec {
    H264,
    Hevc,
    Vp9,
    Av1,
}

#[derive(Debug, Default, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum VideoCodecPreference {
    #[default]
    SafeFallback,
    DeviceSupported {
        codecs: Vec<VideoCodec>,
    },
}

#[derive(Debug, Default, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlaybackOptions {
    pub resume: bool,
    pub start_position_ms: Option<u64>,
    pub max_bitrate_bps: Option<u32>,
    pub media_source_id: Option<String>,
    pub audio_stream_index: Option<u32>,
    pub subtitle_selection: Option<SubtitleSelection>,
    pub audio_codecs: AudioCodecPreference,
    pub video_codecs: VideoCodecPreference,
    pub force_burn_in_subtitles: bool,
    pub force_transcode: bool,
    pub preference: PlaybackPreference,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct PlaybackRequest {
    pub(crate) item_id: ItemId,
    pub(crate) hdr: HdrCapabilities,
    pub(crate) audio_codecs: AudioCodecPreference,
    pub(crate) video_codecs: VideoCodecPreference,
    pub(crate) max_bitrate_bps: Option<u32>,
    pub(crate) media_source_id: Option<String>,
    pub(crate) audio_stream_index: Option<u32>,
    pub(crate) subtitle_selection: Option<SubtitleSelection>,
    pub(crate) force_burn_in_subtitles: bool,
    pub(crate) force_transcode: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AdjacentEpisode {
    pub id: String,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
    pub title: String,
    pub image_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct AudioTrack {
    pub index: u32,
    pub title: Option<String>,
    pub language: Option<String>,
    pub normalized_language: Option<String>,
    pub codec: Option<String>,
    pub codec_kind: Option<AudioCodec>,
    pub channels: Option<u32>,
    pub channel_layout: Option<String>,
    pub is_default: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum SubtitleDelivery {
    Embedded,
    External,
    Hls,
    BurnedIn,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct SubtitleTrack {
    pub index: u32,
    pub title: Option<String>,
    pub language: Option<String>,
    pub normalized_language: Option<String>,
    pub codec: Option<String>,
    pub codec_kind: Option<SubtitleCodec>,
    pub mime_type: Option<String>,
    pub url: Option<String>,
    pub is_default: bool,
    pub is_forced: bool,
    pub is_text: bool,
    pub direct_play_supported: bool,
    pub delivery: SubtitleDelivery,
}

#[derive(Debug, Default, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaStreamInfo {
    pub container: Option<String>,
    pub source_bitrate_bps: Option<u32>,
    pub video_codec: Option<String>,
    pub video_width: Option<u32>,
    pub video_height: Option<u32>,
    pub video_fps: Option<f32>,
    pub video_range: Option<String>,
    pub audio_codec: Option<String>,
    pub audio_channels: Option<u32>,
    pub audio_language: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct TrickplayTrack {
    pub width: u32,
    pub height: u32,
    pub tile_width: u32,
    pub tile_height: u32,
    pub thumbnail_count: u32,
    pub interval_ms: u32,
    pub tile_count: u32,
    pub tile_url_prefix: String,
    pub tile_url_suffix: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct PlaybackChapter {
    pub index: u32,
    pub name: Option<String>,
    pub start_position_ms: u64,
    pub image_url: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaSegment {
    pub id: String,
    pub kind: MediaSegmentKind,
    pub start_position_ms: u64,
    pub end_position_ms: u64,
}
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct PlaybackPlan {
    pub item_id: String,
    pub media_source_id: String,
    pub play_session_id: String,
    pub title: String,
    pub subtitle: Option<ItemSubtitle>,
    pub stream_url: String,
    pub auth_header: String,
    pub mode: PlaybackMode,
    pub resume_position_ms: u64,
    pub duration_ms: Option<u64>,
    pub audio_tracks: Vec<AudioTrack>,
    pub subtitle_tracks: Vec<SubtitleTrack>,
    pub previous_episode: Option<AdjacentEpisode>,
    pub next_episode: Option<AdjacentEpisode>,
    pub selected_audio_index: Option<u32>,
    pub selected_subtitle: SubtitleSelection,
    pub max_bitrate_bps: Option<u32>,
    pub bitrate_options: Vec<BitrateOption>,
    pub media_versions: Vec<MediaVersionOption>,
    pub media_info: MediaStreamInfo,
    pub trickplay: Option<TrickplayTrack>,
    pub chapters: Vec<PlaybackChapter>,
    pub segments: Vec<MediaSegment>,
    #[uniffi(default = None)]
    pub artwork_url: Option<String>,
    #[uniffi(default = None)]
    pub media_kind: Option<MediaKind>,
    #[uniffi(default = None)]
    pub series_id: Option<String>,
}

pub(crate) const POSTER_FILENAME: &str = "poster.webp";
pub(crate) const BACKDROP_FILENAME: &str = "backdrop.webp";

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DownloadQualityOption {
    pub quality: DownloadQuality,
    pub estimated_bytes: Option<u64>,
    pub is_exact_size: bool,
    pub compatibility_warning: Option<DownloadCompatibilityWarning>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadTarget {
    SingleItem {
        item_id: String,
        media_source_id: Option<String>,
    },
    SeriesBatch {
        series_id: String,
        season_id: Option<String>,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct DownloadBatchEpisode {
    pub item_id: String,
    pub is_played: bool,
    pub quality_options: Vec<DownloadQualityOption>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Enum)]
pub enum DownloadPrepareResult {
    Single {
        item_id: String,
        title: String,
        selected_media_source_id: String,
        audio_tracks: Vec<AudioTrack>,
        default_audio_stream_index: Option<u32>,
        text_subtitle_count: u32,
        image_subtitle_tracks: Vec<SubtitleTrack>,
        quality_options: Vec<DownloadQualityOption>,
        recommended_quality: DownloadQuality,
    },
    SeriesBatch {
        series_id: String,
        season_id: Option<String>,
        title: String,
        episodes: Vec<DownloadBatchEpisode>,
        max_batch_episodes: u32,
        recommended_quality: DownloadQuality,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum EnqueueDownloadRequest {
    Single {
        item_id: String,
        media_source_id: Option<String>,
        quality: DownloadQuality,
        audio_stream_index: Option<u32>,
        burn_in_subtitle_index: Option<u32>,
    },
    SeriesBatch {
        series_id: String,
        season_id: Option<String>,
        item_ids: Vec<String>,
        quality: DownloadQuality,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadDeleteScope {
    Item {
        download_id: String,
    },
    Series {
        series_id: String,
        completed_only: bool,
    },
    All,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct PlaybackReportOutcome {
    pub auto_deleted_download: bool,
    pub needs_offline_sync: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct OfflineSyncOutcome {
    pub synced_count: u32,
    pub has_retryable_failures: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct DownloadItem {
    pub download_id: String,
    pub item_id: String,
    pub media_kind: MediaKind,
    pub title: String,
    pub subtitle: Option<ItemSubtitle>,
    pub series_id: Option<String>,
    pub series_name: Option<String>,
    pub season_number: Option<u32>,
    pub episode_number: Option<u32>,
    pub quality: DownloadQuality,
    pub status: DownloadStatus,
    pub failure_reason: Option<DownloadFailureReason>,
    pub progress_fraction: f32,
    pub bytes_downloaded: u64,
    pub estimated_total_bytes: Option<u64>,
    pub poster_path: Option<String>,
    pub resume_position_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum DownloadStepOutcome {
    Completed,
    Paused,
    Cancelled,
    RetryableFailure,
    FatalFailure { reason: DownloadFailureReason },
}

#[derive(Debug, Clone, PartialEq)]
pub(crate) struct DownloadSummaryRow {
    pub(crate) download_id: String,
    pub(crate) item_id: String,
    pub(crate) media_kind: MediaKind,
    pub(crate) title: String,
    pub(crate) subtitle: Option<ItemSubtitle>,
    pub(crate) series_id: Option<String>,
    pub(crate) series_name: Option<String>,
    pub(crate) season_number: Option<u32>,
    pub(crate) episode_number: Option<u32>,
    pub(crate) quality: DownloadQuality,
    pub(crate) status: DownloadStatus,
    pub(crate) failure_reason: Option<DownloadFailureReason>,
    pub(crate) bytes_downloaded: u64,
    pub(crate) estimated_total_bytes: Option<u64>,
    pub(crate) has_poster: bool,
    pub(crate) resume_position_ms: u64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ReconcileDownloadRow {
    pub(crate) download_id: String,
    pub(crate) media_rel_path: Option<String>,
    pub(crate) has_poster: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum DownloadDeleteQuery<'a> {
    Item(&'a str),
    Series {
        account_id: &'a str,
        series_id: &'a str,
        completed_only: bool,
    },
    Account(&'a str),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct ActiveDownloadProgress {
    pub(crate) bytes_downloaded: u64,
    pub(crate) estimated_total_bytes: Option<u64>,
    pub(crate) completed_segments: u32,
    pub(crate) total_segments: Option<u32>,
}

#[derive(Debug, Default, Clone, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub(crate) struct OfflineItemSnapshot {
    pub(crate) subtitle: Option<ItemSubtitle>,
    pub(crate) metadata: ItemMetadata,
    pub(crate) overview: Option<String>,
    pub(crate) tagline: Option<String>,
    pub(crate) genres: Vec<String>,
    pub(crate) media_badges: MediaBadges,
    pub(crate) duration_ms: Option<u64>,
    pub(crate) media_info: MediaStreamInfo,
    pub(crate) audio_tracks: Vec<AudioTrack>,
    pub(crate) subtitle_tracks: Vec<SubtitleTrack>,
    pub(crate) subtitle_rel_paths: HashMap<u32, String>,
    pub(crate) chapters: Vec<PlaybackChapter>,
    pub(crate) segments: Vec<MediaSegment>,
    pub(crate) selected_audio_index: Option<u32>,
    pub(crate) selected_subtitle: SubtitleSelection,
    pub(crate) season_name: Option<String>,
}

#[derive(Debug, Clone, PartialEq)]
pub(crate) struct StoredDownload {
    pub(crate) download_id: String,
    pub(crate) account_id: String,
    pub(crate) item_id: String,
    pub(crate) media_source_id: String,
    pub(crate) media_kind: MediaKind,
    pub(crate) series_id: Option<String>,
    pub(crate) series_name: Option<String>,
    pub(crate) season_id: Option<String>,
    pub(crate) season_number: Option<u32>,
    pub(crate) episode_number: Option<u32>,
    pub(crate) title: String,
    pub(crate) quality: DownloadQuality,
    pub(crate) audio_stream_index: Option<u32>,
    pub(crate) burn_in_subtitle_index: Option<u32>,
    pub(crate) status: DownloadStatus,
    pub(crate) failure_reason: Option<DownloadFailureReason>,
    pub(crate) bytes_downloaded: u64,
    pub(crate) estimated_total_bytes: Option<u64>,
    pub(crate) etag: Option<String>,
    pub(crate) media_rel_path: Option<String>,
    pub(crate) has_poster: bool,
    pub(crate) snapshot: OfflineItemSnapshot,
    pub(crate) resume_position_ms: u64,
    pub(crate) is_played: bool,
    pub(crate) created_at_ms: i64,
    pub(crate) updated_at_ms: i64,
}

impl StoredDownload {
    pub(crate) fn episode_sort_key(&self) -> (u32, u32, &str) {
        (
            self.season_number.unwrap_or(u32::MAX),
            self.episode_number.unwrap_or(u32::MAX),
            self.item_id.as_str(),
        )
    }

    pub(crate) fn episode_title(&self) -> &str {
        match self.snapshot.subtitle.as_ref() {
            Some(ItemSubtitle::Episode {
                episode_title: Some(title),
                ..
            }) if !title.trim().is_empty() => title.as_str(),
            Some(
                ItemSubtitle::Episode { .. }
                | ItemSubtitle::Season { .. }
                | ItemSubtitle::Year { .. },
            )
            | None => self.title.as_str(),
        }
    }

    pub(crate) fn to_summary(&self) -> DownloadSummaryRow {
        DownloadSummaryRow {
            download_id: self.download_id.clone(),
            item_id: self.item_id.clone(),
            media_kind: self.media_kind,
            title: self.title.clone(),
            subtitle: self.snapshot.subtitle.clone(),
            series_id: self.series_id.clone(),
            series_name: self.series_name.clone(),
            season_number: self.season_number,
            episode_number: self.episode_number,
            quality: self.quality,
            status: self.status,
            failure_reason: self.failure_reason,
            bytes_downloaded: self.bytes_downloaded,
            estimated_total_bytes: self.estimated_total_bytes,
            has_poster: self.has_poster,
            resume_position_ms: self.resume_position_ms,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DownloadTransferProgress {
    pub(crate) bytes_downloaded: u64,
    pub(crate) estimated_total_bytes: Option<u64>,
    pub(crate) etag: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct PendingPlaybackReport {
    pub(crate) account_id: String,
    pub(crate) item_id: String,
    pub(crate) position_ms: u64,
    pub(crate) is_played: bool,
    pub(crate) recorded_at_ms: i64,
    pub(crate) revision: i64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct DownloadPlanRequest {
    pub(crate) item_id: ItemId,
    pub(crate) media_source_id: Option<String>,
    pub(crate) quality: DownloadQuality,
    pub(crate) hdr: HdrCapabilities,
    pub(crate) audio_codecs: AudioCodecPreference,
    pub(crate) video_codecs: VideoCodecPreference,
    pub(crate) audio_stream_index: Option<u32>,
    pub(crate) burn_in_subtitle_index: Option<u32>,
}

#[derive(Debug, Clone, PartialEq)]
pub(crate) struct ServerDownloadPlan {
    pub(crate) item_id: String,
    pub(crate) media_source_id: String,
    pub(crate) media_kind: MediaKind,
    pub(crate) series_id: Option<String>,
    pub(crate) series_name: Option<String>,
    pub(crate) season_id: Option<String>,
    pub(crate) season_number: Option<u32>,
    pub(crate) episode_number: Option<u32>,
    pub(crate) title: String,
    pub(crate) source_size_bytes: Option<u64>,
    pub(crate) source_bitrate_bps: Option<u32>,
    pub(crate) duration_ms: Option<u64>,
    pub(crate) container: Option<String>,
    pub(crate) media_url: String,
    pub(crate) auth_header: String,
    pub(crate) play_session_id: Option<String>,
    pub(crate) poster_url: Option<String>,
    pub(crate) backdrop_url: Option<String>,
    pub(crate) original_compatibility_warning: Option<DownloadCompatibilityWarning>,
    pub(crate) snapshot: OfflineItemSnapshot,
    pub(crate) resume_position_ms: u64,
    pub(crate) is_played: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub(crate) struct SeriesDownloadCandidate {
    pub(crate) item_id: String,
    pub(crate) media_source_id: String,
    pub(crate) series_id: String,
    pub(crate) series_name: Option<String>,
    pub(crate) season_id: Option<String>,
    pub(crate) season_number: Option<u32>,
    pub(crate) episode_number: Option<u32>,
    pub(crate) title: String,
    pub(crate) subtitle: Option<ItemSubtitle>,
    pub(crate) is_played: bool,
    pub(crate) resume_position_ms: u64,
    pub(crate) source_size_bytes: Option<u64>,
    pub(crate) source_bitrate_bps: Option<u32>,
    pub(crate) duration_ms: Option<u64>,
    pub(crate) original_compatibility_warning: Option<DownloadCompatibilityWarning>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct ServerItemUserData {
    pub(crate) played: bool,
    pub(crate) playback_position_ms: u64,
    pub(crate) last_played_epoch_ms: Option<i64>,
}

const POSIX_ENOSPC: i32 = 28;

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum TransferError {
    Cancelled,
    InsufficientStorage,
    Auth { reason: String },
    NotFound { reason: String },
    Retryable { reason: String },
    ServerError { reason: String },
    Storage { reason: String },
}

impl TransferError {
    pub(crate) fn from_io(err: std::io::Error) -> Self {
        if err.kind() == ErrorKind::StorageFull || err.raw_os_error() == Some(POSIX_ENOSPC) {
            Self::InsufficientStorage
        } else {
            Self::Storage {
                reason: err.to_string(),
            }
        }
    }
}

pub(crate) async fn wait_cancelled(cancel: &mut watch::Receiver<bool>) {
    loop {
        if *cancel.borrow() {
            return;
        }
        if cancel.changed().await.is_err() {
            if *cancel.borrow() {
                return;
            }
            std::future::pending::<()>().await;
        }
    }
}

pub(crate) fn subtitle_file_extension(
    codec_kind: Option<SubtitleCodec>,
    raw_codec: Option<&str>,
    mime_type: Option<&str>,
) -> &'static str {
    if let Some(mime) = mime_type.map(|m| m.trim().to_ascii_lowercase()) {
        match mime.as_str() {
            "text/vtt" => return "vtt",
            "text/x-ssa" => return "ass",
            "application/ttml+xml" => return "ttml",
            "application/x-subrip" => return "srt",
            _ => {}
        }
    }
    match codec_kind {
        Some(SubtitleCodec::Srt) => "srt",
        Some(SubtitleCodec::Vtt) => "vtt",
        Some(SubtitleCodec::Ass) => "ass",
        Some(SubtitleCodec::Ttml) => "ttml",
        Some(SubtitleCodec::Tx3g)
        | Some(SubtitleCodec::Pgs)
        | Some(SubtitleCodec::VobSub)
        | None => match raw_codec.map(|c| c.trim().to_ascii_lowercase()).as_deref() {
            Some("vtt" | "webvtt") => "vtt",
            Some("ass" | "ssa") => "ass",
            Some("ttml") => "ttml",
            _ => "srt",
        },
    }
}

pub(crate) fn unix_timestamp_millis() -> i64 {
    let millis = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis();
    i64::try_from(millis).unwrap_or(i64::MAX)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct StorageBudget {
    pub(crate) max_write_bytes: Option<u64>,
}

impl StorageBudget {
    pub(crate) fn from_available(available_bytes: Option<u64>, min_free_bytes: u64) -> Self {
        Self {
            max_write_bytes: available_bytes.map(|avail| avail.saturating_sub(min_free_bytes)),
        }
    }

    pub(crate) fn can_write(self, bytes: u64) -> bool {
        self.max_write_bytes.is_none_or(|limit| bytes <= limit)
    }

    pub(crate) fn consume(&mut self, bytes: u64) -> Result<(), TransferError> {
        if !self.can_write(bytes) {
            return Err(TransferError::InsufficientStorage);
        }
        if let Some(limit) = &mut self.max_write_bytes {
            *limit = limit.saturating_sub(bytes);
        }
        Ok(())
    }

    pub(crate) fn credit(&mut self, bytes: u64) {
        if let Some(limit) = &mut self.max_write_bytes {
            *limit = limit.saturating_add(bytes);
        }
    }
}

pub(crate) struct StreamFileRequest<'a> {
    pub(crate) url: &'a str,
    pub(crate) auth_header: &'a str,
    pub(crate) part_path: &'a Path,
    pub(crate) resumable: bool,
    pub(crate) sync_file: bool,
    pub(crate) expected_etag: Option<&'a str>,
    pub(crate) max_write_bytes: Option<u64>,
}

pub(crate) type TransferProgressCallback<'a> =
    &'a mut (dyn FnMut(u64, Option<u64>, Option<&str>) + Send);

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct StreamFileOutcome {
    pub(crate) bytes_written: u64,
    pub(crate) total_bytes: Option<u64>,
    pub(crate) etag: Option<String>,
}

pub(crate) fn path_to_file_uri(path: &Path) -> String {
    let raw = path.to_string_lossy();
    let mut uri = String::with_capacity(raw.len() + 16);
    uri.push_str("file://");
    for byte in raw.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'/' | b'-' | b'_' | b'.' | b'~' => {
                uri.push(byte as char);
            }
            other => {
                const HEX: &[u8; 16] = b"0123456789ABCDEF";
                uri.push('%');
                uri.push(HEX[(other >> 4) as usize] as char);
                uri.push(HEX[(other & 0x0F) as usize] as char);
            }
        }
    }
    uri
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub(crate) struct UtcTimestamp {
    unix_secs: i64,
    nanos: u32,
}

impl UtcTimestamp {
    pub(crate) fn parse(raw: &str) -> Option<Self> {
        let trimmed = raw.trim();
        let bytes = trimmed.as_bytes();
        if bytes.len() < 20 || !trimmed.is_ascii() {
            return None;
        }
        if bytes[4] != b'-'
            || bytes[7] != b'-'
            || !matches!(bytes[10], b'T' | b't' | b' ')
            || bytes[13] != b':'
            || bytes[16] != b':'
        {
            return None;
        }

        let year = parse_ascii_u32(&bytes[0..4])?;
        let month = parse_ascii_u32(&bytes[5..7])?;
        let day = parse_ascii_u32(&bytes[8..10])?;
        let hour = parse_ascii_u32(&bytes[11..13])?;
        let minute = parse_ascii_u32(&bytes[14..16])?;
        let second = parse_ascii_u32(&bytes[17..19])?;

        if !(1..=12).contains(&month)
            || day == 0
            || day > days_in_month(i64::from(year), month)
            || hour > 23
            || minute > 59
            || second > 60
        {
            return None;
        }

        let mut rest = &bytes[19..];
        let mut nanos = 0_u32;
        if let Some(after_dot) = rest.strip_prefix(b".") {
            let frac_len = after_dot.iter().take_while(|b| b.is_ascii_digit()).count();
            if frac_len == 0 {
                return None;
            }
            let used = frac_len.min(9);
            for &b in &after_dot[..used] {
                nanos = nanos * 10 + u32::from(b - b'0');
            }
            for _ in used..9 {
                nanos *= 10;
            }
            rest = &after_dot[frac_len..];
        }

        let offset_secs = parse_utc_offset_secs(rest)?;
        let days = days_from_civil(i64::from(year), month, day);
        let time_of_day =
            i64::from(hour) * 3_600 + i64::from(minute) * 60 + i64::from(second.min(59));
        let local_secs = days.checked_mul(86_400)?.checked_add(time_of_day)?;
        let unix_secs = local_secs.checked_sub(offset_secs)?;
        Some(Self { unix_secs, nanos })
    }

    pub(crate) fn to_epoch_ms(self) -> Option<i64> {
        self.unix_secs
            .checked_mul(1_000)?
            .checked_add(i64::from(self.nanos / 1_000_000))
    }
}

pub(crate) fn parse_rfc3339_utc_ms(raw: &str) -> Option<i64> {
    UtcTimestamp::parse(raw)?.to_epoch_ms()
}

fn parse_ascii_u32(bytes: &[u8]) -> Option<u32> {
    if bytes.is_empty() {
        return None;
    }
    let mut value = 0_u32;
    for &b in bytes {
        if !b.is_ascii_digit() {
            return None;
        }
        value = value.checked_mul(10)?.checked_add(u32::from(b - b'0'))?;
    }
    Some(value)
}

fn days_in_month(year: i64, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if (year % 4 == 0 && year % 100 != 0) || year % 400 == 0 {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let y = year - i64::from(month <= 2);
    let era = y.div_euclid(400);
    let yoe = y.rem_euclid(400) as u64;
    let m = u64::from(month);
    let d = u64::from(day);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe as i64 - 719_468
}

fn parse_utc_offset_secs(bytes: &[u8]) -> Option<i64> {
    match bytes {
        [b'Z'] | [b'z'] => Some(0),
        [sign @ (b'+' | b'-'), h1, h2, b':', m1, m2] | [sign @ (b'+' | b'-'), h1, h2, m1, m2] => {
            let hours = parse_ascii_u32(&[*h1, *h2])?;
            let minutes = parse_ascii_u32(&[*m1, *m2])?;
            if hours > 23 || minutes > 59 {
                return None;
            }
            let magnitude = i64::from(hours) * 3_600 + i64::from(minutes) * 60;
            Some(if *sign == b'+' { magnitude } else { -magnitude })
        }
        _ => None,
    }
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct RemoteSubtitleResult {
    pub id: String,
    pub name: String,
    pub provider_name: Option<String>,
    pub format: Option<String>,
    pub language: Option<String>,
    #[uniffi(default = None)]
    pub normalized_language: Option<String>,
    pub download_count: Option<u32>,
    pub community_rating: Option<f32>,
    pub is_hash_match: bool,
    pub is_forced: bool,
    pub is_hearing_impaired: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct RemoteSubtitleQuery {
    pub(crate) item_id: ItemId,
    pub(crate) language_code: String,
}

impl RemoteSubtitleQuery {
    pub(crate) fn new(
        item_id: impl Into<String>,
        language_code: impl Into<String>,
    ) -> Result<Self, ButterfinError> {
        let item_id = ItemId::parse(item_id)?;
        let raw_language = language_code.into();
        let trimmed = raw_language.trim();
        if trimmed.is_empty()
            || !trimmed
                .bytes()
                .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
        {
            return Err(ButterfinError::InvalidInput {
                reason: "language code must contain only ASCII letters, digits, '-' or '_'".into(),
            });
        }
        Ok(Self {
            item_id,
            language_code: trimmed.to_ascii_lowercase(),
        })
    }
}

pub(crate) fn parse_remote_subtitle_id(raw: impl Into<String>) -> Result<String, ButterfinError> {
    let raw = raw.into();
    let trimmed = raw.trim();
    if trimmed.is_empty() || matches!(trimmed, "." | "..") || trimmed.chars().any(char::is_control)
    {
        return Err(ButterfinError::InvalidInput {
            reason: "subtitle ID cannot be empty, dot-segment, or contain control characters"
                .into(),
        });
    }
    Ok(trimmed.to_string())
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct PlaybackReport {
    pub(crate) item_id: ItemId,
    pub(crate) media_source_id: String,
    pub(crate) play_session_id: String,
    pub(crate) play_method: PlayMethod,
    pub(crate) position_ms: u64,
    pub(crate) audio_stream_index: Option<u32>,
    pub(crate) subtitle_selection: SubtitleSelection,
    pub(crate) event: PlaybackEvent,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RemoteNowPlaying {
    pub item_id: String,
    pub title: String,
    pub subtitle: Option<ItemSubtitle>,
    pub is_episode: bool,
    pub position_ms: u64,
    pub duration_ms: Option<u64>,
    pub is_paused: bool,
    pub image_url: Option<String>,
    pub audio_tracks: Vec<AudioTrack>,
    pub subtitle_tracks: Vec<SubtitleTrack>,
    pub selected_audio_index: Option<u32>,
    pub selected_subtitle: SubtitleSelection,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct RemoteSession {
    pub session_id: String,
    pub device_id: String,
    pub device_name: String,
    pub client_name: String,
    pub user_name: Option<String>,
    pub supports_audio_stream_selection: bool,
    pub supports_subtitle_stream_selection: bool,
    pub now_playing: Option<RemoteNowPlaying>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum RemoteGeneralCommand {
    SetAudioStreamIndex { index: u32 },
    SetSubtitleStreamIndex { selection: SubtitleSelection },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum RemotePlaystateCommand {
    PlayPause,
    Pause,
    Unpause,
    Stop,
    Seek,
    NextTrack,
    PreviousTrack,
}

impl RemotePlaystateCommand {
    pub(crate) const fn as_jellyfin_str(self) -> &'static str {
        match self {
            Self::PlayPause => "PlayPause",
            Self::Pause => "Pause",
            Self::Unpause => "Unpause",
            Self::Stop => "Stop",
            Self::Seek => "Seek",
            Self::NextTrack => "NextTrack",
            Self::PreviousTrack => "PreviousTrack",
        }
    }

    pub(crate) fn from_jellyfin_str(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "playpause" => Some(Self::PlayPause),
            "pause" => Some(Self::Pause),
            "unpause" => Some(Self::Unpause),
            "stop" => Some(Self::Stop),
            "seek" => Some(Self::Seek),
            "nexttrack" => Some(Self::NextTrack),
            "previoustrack" => Some(Self::PreviousTrack),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum ServerPushEvent {
    RemotePlay {
        item_id: String,
        start_position_ms: Option<u64>,
        audio_stream_index: Option<i32>,
        subtitle_stream_index: Option<i32>,
        media_source_id: Option<String>,
    },
    RemotePlaystate {
        command: RemotePlaystateCommand,
        seek_position_ms: Option<u64>,
    },
    RemoteCommand {
        command: RemoteGeneralCommand,
    },
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn server_url_normalizes_and_validates() {
        let parsed = ServerUrl::parse("  https://media.example.com/jellyfin/  ").unwrap();
        assert_eq!(parsed.as_str(), "https://media.example.com/jellyfin");

        let http_local = ServerUrl::parse("http://192.168.1.50:8096/").unwrap();
        assert_eq!(http_local.as_str(), "http://192.168.1.50:8096");

        let ipv6 = ServerUrl::parse("http://[::1]:8096").unwrap();
        assert_eq!(ipv6.as_str(), "http://[::1]:8096");

        let mixed_https = ServerUrl::parse("Https://media.example.com/jellyfin/").unwrap();
        assert_eq!(mixed_https.as_str(), "https://media.example.com/jellyfin");

        let upper_http = ServerUrl::parse("HTTP://192.168.1.50:8096/").unwrap();
        assert_eq!(upper_http.as_str(), "http://192.168.1.50:8096");

        let mixed_host_and_path =
            ServerUrl::parse("HTTPS://Media.Example.COM:8920/Jellyfin/").unwrap();
        assert_eq!(
            mixed_host_and_path.as_str(),
            "https://media.example.com:8920/Jellyfin"
        );

        let mixed_ipv6 = ServerUrl::parse("HTTP://[FD12:AB::1]:8096/").unwrap();
        assert_eq!(mixed_ipv6.as_str(), "http://[fd12:ab::1]:8096");

        assert!(ServerUrl::parse("").is_err());
        assert!(ServerUrl::parse("   ").is_err());
        assert!(ServerUrl::parse("ftp://media.local").is_err());
        assert!(ServerUrl::parse("media.local:8096").is_err());
        assert!(ServerUrl::parse("https://").is_err());
        assert!(ServerUrl::parse("https:///path").is_err());
        assert!(ServerUrl::parse("http://:8096").is_err());
        assert!(ServerUrl::parse("https://bad host.local").is_err());
    }

    #[test]
    fn server_url_connect_candidates_resolve_bare_hosts_and_preserve_explicit_schemes() {
        let as_strings = |raw: &str| {
            ServerUrl::connect_candidates(raw)
                .unwrap()
                .into_iter()
                .map(|url| url.as_str().to_string())
                .collect::<Vec<_>>()
        };

        assert_eq!(
            as_strings("https://192.168.1.66:8096/"),
            vec!["https://192.168.1.66:8096"]
        );
        assert_eq!(
            as_strings("192.168.1.66:8096"),
            vec!["http://192.168.1.66:8096", "https://192.168.1.66:8096"]
        );
        assert_eq!(
            as_strings("192.168.1.66"),
            vec![
                "http://192.168.1.66:8096",
                "https://192.168.1.66",
                "https://192.168.1.66:8920",
                "http://192.168.1.66",
            ]
        );
        assert_eq!(
            as_strings("media.example.com/jellyfin/"),
            vec![
                "https://media.example.com/jellyfin",
                "https://media.example.com:8920/jellyfin",
                "http://media.example.com:8096/jellyfin",
                "http://media.example.com/jellyfin",
            ]
        );
        assert_eq!(
            as_strings("media.example.com:8920"),
            vec![
                "https://media.example.com:8920",
                "http://media.example.com:8920"
            ]
        );
        assert_eq!(
            as_strings("[::1]:8096"),
            vec!["http://[::1]:8096", "https://[::1]:8096"]
        );
        assert_eq!(
            as_strings("::1"),
            vec![
                "http://[::1]:8096",
                "https://[::1]",
                "https://[::1]:8920",
                "http://[::1]",
            ]
        );

        assert!(ServerUrl::connect_candidates("").is_err());
        assert!(ServerUrl::connect_candidates("not a url").is_err());
        assert!(ServerUrl::connect_candidates("ftp://media.local").is_err());
        assert!(ServerUrl::connect_candidates(":8096").is_err());
        assert!(ServerUrl::connect_candidates("192.168.1.66:0").is_err());
        assert!(ServerUrl::connect_candidates("192.168.1.66:abc").is_err());
    }

    #[test]
    fn item_id_trims_and_rejects_empty() {
        let id = ItemId::parse("  item-42  ").unwrap();
        assert_eq!(id.as_str(), "item-42");

        assert!(ItemId::parse("").is_err());
        assert!(ItemId::parse("   \t\n  ").is_err());
    }

    #[test]
    fn display_profile_widths_match_spec() {
        assert_eq!(
            DisplayProfile::Tv.image_widths(),
            ImageWidths {
                poster_px: 260,
                card_px: 560,
                backdrop_px: 1280,
            }
        );
        assert_eq!(
            DisplayProfile::Mobile.image_widths(),
            ImageWidths {
                poster_px: 300,
                card_px: 360,
                backdrop_px: 960,
            }
        );
    }

    #[test]
    fn library_query_normalizes_filters_and_clamps_limit() {
        let q = LibraryQuery::new(LibraryPageRequest {
            library_id: " lib-1 ".into(),
            library_kind: LibraryKind::Movies,
            sort_by: LibrarySortBy::CommunityRating,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Unwatched,
                favorites_only: true,
                genres: vec![
                    " Sci-Fi ".into(),
                    "".into(),
                    "   ".into(),
                    "Drama".into(),
                    "Sci-Fi".into(),
                ],
                years: vec![2024, 0, 2021, 2024],
                official_ratings: vec![" PG-13 ".into(), "R".into(), "PG-13".into(), "".into()],
                tags: vec![" space ".into(), "space".into(), "4k".into()],
                starts_with: Some(" b ".into()),
            },
            start_index: 0,
            limit: 500,
        })
        .unwrap();
        assert_eq!(q.library_id.as_str(), "lib-1");
        assert_eq!(q.library_kind, LibraryKind::Movies);
        assert_eq!(q.sort_by, LibrarySortBy::CommunityRating);
        assert_eq!(q.sort_order, SortOrder::Descending);
        assert_eq!(q.filters.watch_status, WatchStatusFilter::Unwatched);
        assert!(q.filters.favorites_only);
        assert_eq!(q.filters.genres, vec!["Sci-Fi", "Drama"]);
        assert_eq!(q.filters.years, vec![2024, 2021]);
        assert_eq!(q.filters.official_ratings, vec!["PG-13", "R"]);
        assert_eq!(q.filters.tags, vec!["space", "4k"]);
        assert_eq!(q.filters.starts_with.as_deref(), Some("B"));
        assert_eq!(q.limit, 200);

        let q_hash = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::Collections,
            sort_by: LibrarySortBy::Title,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters {
                starts_with: Some("#".into()),
                ..LibraryFilters::default()
            },
            start_index: 10,
            limit: 0,
        })
        .unwrap();
        assert_eq!(q_hash.library_kind, LibraryKind::Collections);
        assert_eq!(q_hash.filters.starts_with.as_deref(), Some("#"));
        assert_eq!(q_hash.limit, 1);

        let q_blank = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::TvShows,
            sort_by: LibrarySortBy::DateAdded,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                starts_with: Some("   ".into()),
                ..LibraryFilters::default()
            },
            start_index: 0,
            limit: 25,
        })
        .unwrap();
        assert_eq!(q_blank.filters.starts_with, None);

        assert!(
            LibraryQuery::new(LibraryPageRequest {
                library_id: "lib-1".into(),
                library_kind: LibraryKind::Movies,
                sort_by: LibrarySortBy::Title,
                sort_order: SortOrder::Ascending,
                filters: LibraryFilters {
                    starts_with: Some("AB".into()),
                    ..LibraryFilters::default()
                },
                start_index: 0,
                limit: 20,
            })
            .is_err()
        );

        assert!(
            LibraryQuery::new(LibraryPageRequest {
                library_id: "   ".into(),
                library_kind: LibraryKind::Movies,
                sort_by: LibrarySortBy::Title,
                sort_order: SortOrder::Ascending,
                filters: LibraryFilters::default(),
                start_index: 0,
                limit: 20,
            })
            .is_err()
        );

        let genre = GenreQuery::new("  Sci-Fi  ", 500).unwrap();
        assert_eq!(genre.genre, "Sci-Fi");
        assert_eq!(genre.limit, 200);
        assert_eq!(GenreQuery::new("Drama", 0).unwrap().limit, 1);
        assert!(matches!(
            GenreQuery::new("   ", 20),
            Err(ButterfinError::InvalidInput { .. })
        ));
    }

    #[test]
    fn library_view_preferences_normalizes_and_deserializes_partial_json() {
        assert_eq!(
            LibraryViewPreferences::default(),
            LibraryViewPreferences {
                sort_by: LibrarySortBy::Title,
                sort_order: SortOrder::Ascending,
                filters: LibraryFilters::default(),
            }
        );

        let normalized = LibraryViewPreferences {
            sort_by: LibrarySortBy::Random,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Resumable,
                favorites_only: true,
                genres: vec![" Drama ".into(), "".into(), "Drama".into(), "Sci-Fi".into()],
                years: vec![2024, 0, 2024, 2020],
                official_ratings: vec![" R ".into(), "R".into()],
                tags: vec![" 4k ".into(), "   ".into(), "4k".into()],
                starts_with: Some(" m ".into()),
            },
        }
        .normalized()
        .unwrap();
        assert_eq!(normalized.sort_by, LibrarySortBy::Random);
        assert_eq!(normalized.sort_order, SortOrder::Descending);
        assert_eq!(normalized.filters.genres, vec!["Drama", "Sci-Fi"]);
        assert_eq!(normalized.filters.years, vec![2024, 2020]);
        assert_eq!(normalized.filters.official_ratings, vec!["R"]);
        assert_eq!(normalized.filters.tags, vec!["4k"]);
        assert_eq!(normalized.filters.starts_with.as_deref(), Some("M"));

        let partial: LibraryViewPreferences =
            serde_json::from_str(r#"{"sort_by":"DateAdded","filters":{"favorites_only":true}}"#)
                .unwrap();
        assert_eq!(partial.sort_by, LibrarySortBy::DateAdded);
        assert_eq!(partial.sort_order, SortOrder::Ascending);
        assert!(partial.filters.favorites_only);
        assert_eq!(partial.filters.watch_status, WatchStatusFilter::All);
        assert!(partial.filters.genres.is_empty());

        let invalid = LibraryViewPreferences {
            filters: LibraryFilters {
                starts_with: Some("ZZ".into()),
                ..LibraryFilters::default()
            },
            ..LibraryViewPreferences::default()
        };
        assert!(matches!(
            invalid.normalized(),
            Err(ButterfinError::InvalidInput { .. })
        ));
    }

    #[test]
    fn search_query_trims_validates_and_clamps_limit() {
        let global = SearchQuery::new("  dune  ", SearchScope::All, 500).unwrap();
        assert_eq!(global.target, SearchTarget::Text("dune".into()));
        assert_eq!(global.scope, SearchScope::All);
        assert_eq!(global.limit, 100);

        let scoped = SearchQuery::new("andor", SearchScope::Shows, 0).unwrap();
        assert_eq!(scoped.target, SearchTarget::Text("andor".into()));
        assert_eq!(scoped.scope, SearchScope::Shows);
        assert_eq!(scoped.limit, 1);

        let normal = SearchQuery::new("arrival", SearchScope::Movies, 40).unwrap();
        assert_eq!(normal.scope, SearchScope::Movies);
        assert_eq!(normal.limit, 40);

        assert!(matches!(
            SearchQuery::new("", SearchScope::All, 20),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            SearchQuery::new("   \t\n  ", SearchScope::Shows, 20),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let person_max = SearchQuery::by_person("  person-1  ", SearchScope::All, 500).unwrap();
        assert_eq!(
            person_max.target,
            SearchTarget::Person(ItemId::parse("person-1").unwrap())
        );
        assert_eq!(person_max.scope, SearchScope::All);
        assert_eq!(person_max.limit, 100);

        let person_min = SearchQuery::by_person("person-2", SearchScope::Movies, 0).unwrap();
        assert_eq!(
            person_min.target,
            SearchTarget::Person(ItemId::parse("person-2").unwrap())
        );
        assert_eq!(person_min.scope, SearchScope::Movies);
        assert_eq!(person_min.limit, 1);

        assert!(matches!(
            SearchQuery::by_person("", SearchScope::All, 20),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            SearchQuery::by_person("   \t\n  ", SearchScope::Shows, 20),
            Err(ButterfinError::InvalidInput { .. })
        ));
    }

    #[test]
    fn accent_palette_keys_round_trip_and_reject_unknown() {
        let all = [
            AccentPalette::Lavender,
            AccentPalette::Sky,
            AccentPalette::Sage,
            AccentPalette::Butter,
            AccentPalette::Amber,
            AccentPalette::Coral,
        ];
        for palette in all {
            assert_eq!(AccentPalette::from_key(palette.as_key()), Some(palette));
        }

        assert_eq!(
            AccentPalette::from_key("  LAVENDER \n"),
            Some(AccentPalette::Lavender)
        );
        assert_eq!(AccentPalette::from_key("unknown"), None);
        assert_eq!(AccentPalette::from_key(""), None);
        assert_eq!(AccentPalette::default(), AccentPalette::Lavender);
        assert_eq!(
            AppSettings::default(),
            AppSettings {
                accent: AccentPalette::Lavender,
                max_bitrate_bps: None,
                seek_back_seconds: DEFAULT_SEEK_BACK_SECONDS,
                seek_forward_seconds: DEFAULT_SEEK_FORWARD_SECONDS,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences {
                    intro: SegmentSkipMode::Ask,
                    recap: SegmentSkipMode::Ask,
                    outro: SegmentSkipMode::Ask,
                    preview: SegmentSkipMode::Ask,
                    commercial: SegmentSkipMode::Ask,
                },
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(DEFAULT_IDLE_TIMEOUT_MINUTES),
                startup_behavior: StartupBehavior::AutoSignInLastUser,
                match_frame_rate_mode: MatchFrameRateMode::Off,
                audio_offset_ms: 0,
                audio_normalization_mode: AudioNormalizationMode::Off,
                time_format: TimeFormatPreference::System,
                date_format: DateFormatPreference::System,
                download_quality: DownloadQuality::Balanced720p,
                download_wifi_only: true,
                delete_download_after_watching: false,
            }
        );
    }

    #[test]
    fn startup_behavior_keys_round_trip_and_reject_unknown() {
        for behavior in [
            StartupBehavior::AutoSignInLastUser,
            StartupBehavior::ShowProfilePicker,
        ] {
            assert_eq!(StartupBehavior::from_key(behavior.as_key()), Some(behavior));
        }

        assert_eq!(
            StartupBehavior::from_key("  SHOW_PROFILE_PICKER \n"),
            Some(StartupBehavior::ShowProfilePicker)
        );
        assert_eq!(StartupBehavior::from_key("picker"), None);
        assert_eq!(StartupBehavior::from_key(""), None);
        assert_eq!(
            StartupBehavior::default(),
            StartupBehavior::AutoSignInLastUser
        );
    }

    #[test]
    fn match_frame_rate_mode_keys_round_trip_and_reject_unknown() {
        let all = [
            MatchFrameRateMode::Off,
            MatchFrameRateMode::SeamlessOnly,
            MatchFrameRateMode::Always,
        ];
        for mode in all {
            assert_eq!(MatchFrameRateMode::from_key(mode.as_key()), Some(mode));
        }

        assert_eq!(
            MatchFrameRateMode::from_key("  SEAMLESS_ONLY \n"),
            Some(MatchFrameRateMode::SeamlessOnly)
        );
        assert_eq!(
            MatchFrameRateMode::from_key(" ALWAYS "),
            Some(MatchFrameRateMode::Always)
        );
        assert_eq!(MatchFrameRateMode::from_key("auto"), None);
        assert_eq!(MatchFrameRateMode::from_key(""), None);
        assert_eq!(MatchFrameRateMode::default(), MatchFrameRateMode::Off);
    }

    #[test]
    fn audio_normalization_mode_keys_round_trip_and_reject_unknown() {
        let all = [
            AudioNormalizationMode::Off,
            AudioNormalizationMode::DialogueBoost,
            AudioNormalizationMode::NightMode,
        ];
        for mode in all {
            assert_eq!(AudioNormalizationMode::from_key(mode.as_key()), Some(mode));
        }

        assert_eq!(
            AudioNormalizationMode::from_key("  DIALOGUE_BOOST \n"),
            Some(AudioNormalizationMode::DialogueBoost)
        );
        assert_eq!(
            AudioNormalizationMode::from_key(" night_mode "),
            Some(AudioNormalizationMode::NightMode)
        );
        assert_eq!(AudioNormalizationMode::from_key("unknown"), None);
        assert_eq!(AudioNormalizationMode::from_key(""), None);
        assert_eq!(
            AudioNormalizationMode::default(),
            AudioNormalizationMode::Off
        );
    }

    #[test]
    fn time_and_date_format_preference_keys_round_trip_and_reject_unknown() {
        for time_format in [
            TimeFormatPreference::System,
            TimeFormatPreference::Hour24,
            TimeFormatPreference::Hour12,
        ] {
            assert_eq!(
                TimeFormatPreference::from_key(time_format.as_key()),
                Some(time_format)
            );
        }
        assert_eq!(
            TimeFormatPreference::from_key("  HOUR_24 \n"),
            Some(TimeFormatPreference::Hour24)
        );
        assert_eq!(
            TimeFormatPreference::from_key(" hour_12 "),
            Some(TimeFormatPreference::Hour12)
        );
        assert_eq!(TimeFormatPreference::from_key("24h"), None);
        assert_eq!(TimeFormatPreference::from_key(""), None);
        assert_eq!(
            TimeFormatPreference::default(),
            TimeFormatPreference::System
        );

        for date_format in [
            DateFormatPreference::System,
            DateFormatPreference::DayMonthYear,
            DateFormatPreference::MonthDayYear,
            DateFormatPreference::Iso8601,
        ] {
            assert_eq!(
                DateFormatPreference::from_key(date_format.as_key()),
                Some(date_format)
            );
        }
        assert_eq!(
            DateFormatPreference::from_key("  DAY_MONTH_YEAR \n"),
            Some(DateFormatPreference::DayMonthYear)
        );
        assert_eq!(
            DateFormatPreference::from_key(" ISO_8601 "),
            Some(DateFormatPreference::Iso8601)
        );
        assert_eq!(DateFormatPreference::from_key("dmy"), None);
        assert_eq!(DateFormatPreference::from_key(""), None);
        assert_eq!(
            DateFormatPreference::default(),
            DateFormatPreference::System
        );
    }

    #[test]
    fn subtitle_style_keys_round_trip_and_reject_unknown() {
        for size in [
            SubtitleSize::Small,
            SubtitleSize::Medium,
            SubtitleSize::Large,
            SubtitleSize::ExtraLarge,
        ] {
            assert_eq!(SubtitleSize::from_key(size.as_key()), Some(size));
        }
        assert_eq!(
            SubtitleSize::from_key("  EXTRA_LARGE \n"),
            Some(SubtitleSize::ExtraLarge)
        );
        assert_eq!(SubtitleSize::from_key("giant"), None);
        assert_eq!(SubtitleSize::from_key(""), None);

        for color in [
            SubtitleColor::White,
            SubtitleColor::Yellow,
            SubtitleColor::Cyan,
            SubtitleColor::LightGray,
        ] {
            assert_eq!(SubtitleColor::from_key(color.as_key()), Some(color));
        }
        assert_eq!(
            SubtitleColor::from_key(" Light_Gray "),
            Some(SubtitleColor::LightGray)
        );
        assert_eq!(SubtitleColor::from_key("magenta"), None);

        for background in [
            SubtitleBackground::None,
            SubtitleBackground::SemiTransparent,
            SubtitleBackground::Opaque,
        ] {
            assert_eq!(
                SubtitleBackground::from_key(background.as_key()),
                Some(background)
            );
        }
        assert_eq!(
            SubtitleBackground::from_key(" SEMI_TRANSPARENT "),
            Some(SubtitleBackground::SemiTransparent)
        );
        assert_eq!(SubtitleBackground::from_key("blur"), None);

        for edge in [
            SubtitleEdge::None,
            SubtitleEdge::DropShadow,
            SubtitleEdge::Outline,
        ] {
            assert_eq!(SubtitleEdge::from_key(edge.as_key()), Some(edge));
        }
        assert_eq!(
            SubtitleEdge::from_key(" DROP_SHADOW "),
            Some(SubtitleEdge::DropShadow)
        );
        assert_eq!(SubtitleEdge::from_key("glow"), None);

        for position in [
            SubtitlePosition::Low,
            SubtitlePosition::Default,
            SubtitlePosition::Raised,
        ] {
            assert_eq!(
                SubtitlePosition::from_key(position.as_key()),
                Some(position)
            );
        }
        assert_eq!(
            SubtitlePosition::from_key(" RAISED "),
            Some(SubtitlePosition::Raised)
        );
        assert_eq!(SubtitlePosition::from_key("top"), None);

        assert_eq!(
            SubtitleStyle::default(),
            SubtitleStyle {
                size: SubtitleSize::Medium,
                color: SubtitleColor::White,
                background: SubtitleBackground::SemiTransparent,
                edge: SubtitleEdge::DropShadow,
                position: SubtitlePosition::Default,
            }
        );
    }

    #[test]
    fn segment_skip_mode_keys_round_trip_and_reject_unknown() {
        let all = [
            SegmentSkipMode::Ask,
            SegmentSkipMode::AutoSkip,
            SegmentSkipMode::Off,
        ];
        for mode in all {
            assert_eq!(SegmentSkipMode::from_key(mode.as_key()), Some(mode));
        }

        assert_eq!(
            SegmentSkipMode::from_key("  AUTO_SKIP \n"),
            Some(SegmentSkipMode::AutoSkip)
        );
        assert_eq!(SegmentSkipMode::from_key("unknown"), None);
        assert_eq!(SegmentSkipMode::from_key(""), None);
        assert_eq!(SegmentSkipMode::default(), SegmentSkipMode::Ask);
    }

    #[test]
    fn subtitle_mode_serde_round_trips_and_language_preferences_normalize() {
        let cases = [
            (SubtitleMode::Default, "Default"),
            (SubtitleMode::Smart, "Smart"),
            (SubtitleMode::OnlyForced, "OnlyForced"),
            (SubtitleMode::Always, "Always"),
            (SubtitleMode::None, "None"),
        ];
        for (mode, expected) in cases {
            assert_eq!(mode.as_jellyfin_str(), expected);
            assert_eq!(SubtitleMode::from_jellyfin_str(expected), mode);
            let encoded = serde_json::to_string(&mode).unwrap();
            assert_eq!(encoded, format!("\"{expected}\""));
            let decoded: SubtitleMode = serde_json::from_str(&encoded).unwrap();
            assert_eq!(decoded, mode);
        }
        assert_eq!(
            SubtitleMode::from_jellyfin_str("  onlyforced  "),
            SubtitleMode::OnlyForced
        );
        assert_eq!(
            SubtitleMode::from_jellyfin_str("unknown"),
            SubtitleMode::Default
        );
        assert_eq!(SubtitleMode::default(), SubtitleMode::Default);

        assert_eq!(
            LanguagePreferences::default(),
            LanguagePreferences {
                audio_language: None,
                subtitle_language: None,
                subtitle_mode: SubtitleMode::Default,
                remember_audio_selections: true,
                remember_subtitle_selections: true,
            }
        );

        let normalized = LanguagePreferences {
            audio_language: Some("  ENG  ".into()),
            subtitle_language: Some("   ".into()),
            subtitle_mode: SubtitleMode::Smart,
            remember_audio_selections: false,
            remember_subtitle_selections: true,
        }
        .normalized();
        assert_eq!(normalized.audio_language.as_deref(), Some("eng"));
        assert_eq!(normalized.subtitle_language, None);
        assert_eq!(normalized.subtitle_mode, SubtitleMode::Smart);
        assert!(!normalized.remember_audio_selections);
        assert!(normalized.remember_subtitle_selections);
    }

    #[test]
    fn classifies_local_and_remote_server_urls() {
        let local_urls = [
            "http://10.0.0.5:8096",
            "http://172.16.0.1:8096",
            "http://172.31.255.254:8096/jellyfin",
            "http://192.168.1.50:8096",
            "http://169.254.10.20:8096",
            "http://127.0.0.1:8096",
            "http://[::1]:8096",
            "http://[fd12:3456:789a::1]:8096",
            "http://[fc00::1]:8096",
            "http://[fe80::1%eth0]:8096",
            "http://[::ffff:192.168.1.50]:8096",
            "http://localhost:8096",
            "http://media.localhost:8096",
            "https://jellyfin.local",
            "https://jellyfin.local.",
            "http://nas.lan:8096",
            "https://tv.home",
            "https://media.internal:8920",
            "http://mediaserver:8096",
        ];
        for raw in local_urls {
            let url = ServerUrl::parse(raw).unwrap();
            assert_eq!(
                classify_endpoint_kind(&url),
                ServerEndpointKind::Local,
                "expected Local for {raw}"
            );
        }

        let remote_urls = [
            "https://jellyfin.example.com",
            "https://media.example.org:8920/jellyfin",
            "http://172.15.0.1:8096",
            "http://172.32.0.1:8096",
            "http://100.64.0.5:8096",
            "http://8.8.8.8:8096",
            "http://[2001:db8::1]:8096",
            "http://[::ffff:8.8.8.8]:8096",
        ];
        for raw in remote_urls {
            let url = ServerUrl::parse(raw).unwrap();
            assert_eq!(
                classify_endpoint_kind(&url),
                ServerEndpointKind::Remote,
                "expected Remote for {raw}"
            );
        }
    }

    #[test]
    fn remote_subtitle_query_and_id_validate_and_normalize() {
        let query = RemoteSubtitleQuery::new("  mov-42 ", "  ENG  ").unwrap();
        assert_eq!(query.item_id.as_str(), "mov-42");
        assert_eq!(query.language_code, "eng");

        let regional = RemoteSubtitleQuery::new("ep-7", "pt-BR_01").unwrap();
        assert_eq!(regional.language_code, "pt-br_01");

        assert!(matches!(
            RemoteSubtitleQuery::new("   ", "eng"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", ""),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", "   "),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", "en/us"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", "eng?foo=1"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", "en us"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            RemoteSubtitleQuery::new("mov-1", "français"),
            Err(ButterfinError::InvalidInput { .. })
        ));

        assert_eq!(
            parse_remote_subtitle_id("  a1b2c3_en_srt  ").unwrap(),
            "a1b2c3_en_srt"
        );
        assert_eq!(
            parse_remote_subtitle_id("opensubtitles:12345/abc+def=").unwrap(),
            "opensubtitles:12345/abc+def="
        );
        assert!(matches!(
            parse_remote_subtitle_id(""),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            parse_remote_subtitle_id("   "),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            parse_remote_subtitle_id("sub\nid"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            parse_remote_subtitle_id("."),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            parse_remote_subtitle_id(" .. "),
            Err(ButterfinError::InvalidInput { .. })
        ));
    }

    #[test]
    fn resolves_configured_endpoint_kind_and_rewrites_url_bases() {
        let split_local = ServerUrl::parse("https://lan.example.com").unwrap();
        let tailscale_remote = ServerUrl::parse("http://100.64.1.2:8096").unwrap();

        assert_eq!(
            resolve_endpoint_kind(&split_local, Some(&split_local), Some(&tailscale_remote)),
            ServerEndpointKind::Local
        );
        assert_eq!(
            resolve_endpoint_kind(
                &tailscale_remote,
                Some(&split_local),
                Some(&tailscale_remote)
            ),
            ServerEndpointKind::Remote
        );

        let merged =
            ServerEndpoints::merge_sign_in(tailscale_remote.clone(), Some(&split_local), None);
        assert_eq!(merged.local_url, Some(split_local.clone()));
        assert_eq!(merged.remote_url, Some(tailscale_remote.clone()));
        assert_eq!(merged.active_url, tailscale_remote);
        assert_eq!(merged.active_kind, ServerEndpointKind::Remote);

        let split_remote = ServerUrl::parse("https://public.example.com").unwrap();
        let split_reauth = ServerEndpoints::merge_sign_in(
            split_local.clone(),
            Some(&split_local),
            Some(&split_remote),
        );
        assert_eq!(split_reauth.local_url, Some(split_local.clone()));
        assert_eq!(split_reauth.remote_url, Some(split_remote.clone()));
        assert_eq!(split_reauth.active_url, split_local);
        assert_eq!(split_reauth.active_kind, ServerEndpointKind::Local);

        let vpn_local = ServerUrl::parse("http://192.168.1.50:8096").unwrap();
        let vpn_remote = ServerUrl::parse("http://10.8.0.5:8096").unwrap();
        let vpn_reauth =
            ServerEndpoints::merge_sign_in(vpn_remote.clone(), Some(&vpn_local), Some(&vpn_remote));
        assert_eq!(vpn_reauth.local_url, Some(vpn_local));
        assert_eq!(vpn_reauth.remote_url, Some(vpn_remote.clone()));
        assert_eq!(vpn_reauth.active_url, vpn_remote);
        assert_eq!(vpn_reauth.active_kind, ServerEndpointKind::Remote);

        assert_eq!(
            rewrite_url_base(
                "http://192.168.1.50:8096/Items/i1/Images/Primary?tag=abc",
                &["http://192.168.1.50:8096"],
                "https://jellyfin.example.com/jf",
            ),
            Some("https://jellyfin.example.com/jf/Items/i1/Images/Primary?tag=abc".into())
        );
        assert_eq!(
            rewrite_url_base(
                "http://192.168.1.50:80960/Items/i1",
                &["http://192.168.1.50:8096"],
                "https://jellyfin.example.com",
            ),
            None
        );
    }

    #[test]
    fn iso_639_table_is_strictly_sorted_and_series_track_preference_normalizes() {
        for pair in ISO_639_2_TO_1.windows(2) {
            assert!(
                pair[0].0 < pair[1].0,
                "ISO_639_2_TO_1 not sorted at {:?}",
                pair
            );
        }

        assert_eq!(normalize_language_code(Some("JPN")), Some("ja".into()));
        assert_eq!(normalize_language_code(Some("ja")), Some("ja".into()));
        assert_eq!(normalize_language_code(Some("eng")), Some("en".into()));
        assert_eq!(normalize_language_code(Some("en-US")), Some("en".into()));
        assert_eq!(normalize_language_code(Some("chi")), Some("zh".into()));
        assert_eq!(normalize_language_code(Some("zho")), Some("zh".into()));
        assert_eq!(normalize_language_code(Some("fre")), Some("fr".into()));
        assert_eq!(normalize_language_code(Some("fra")), Some("fr".into()));
        assert_eq!(normalize_language_code(Some("ger")), Some("de".into()));
        assert_eq!(normalize_language_code(Some("deu")), Some("de".into()));
        assert_eq!(normalize_language_code(Some("spa")), Some("es".into()));
        assert_eq!(normalize_language_code(Some("und")), None);
        assert_eq!(normalize_language_code(Some("  ")), None);

        let normalized = SeriesTrackPreference {
            audio_language: Some(" JPN ".into()),
            subtitle: SeriesSubtitlePreference::Track {
                language: "ENG-US".into(),
                forced: true,
            },
        }
        .normalized();
        assert_eq!(
            normalized,
            SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: true,
                },
            }
        );
        assert!(!normalized.is_empty());

        let blank = SeriesTrackPreference {
            audio_language: Some("und".into()),
            subtitle: SeriesSubtitlePreference::Track {
                language: "   ".into(),
                forced: false,
            },
        }
        .normalized();
        assert!(blank.is_empty());
        assert_eq!(blank, SeriesTrackPreference::default());
    }

    #[test]
    fn home_layout_preferences_builds_default_and_reconciles_libraries() {
        let libraries = vec![
            LibrarySummary {
                id: "lib-movies".into(),
                name: "Movies".into(),
                kind: LibraryKind::Movies,
            },
            LibrarySummary {
                id: "lib-shows".into(),
                name: "TV Shows".into(),
                kind: LibraryKind::TvShows,
            },
            LibrarySummary {
                id: "lib-collections".into(),
                name: "Collections".into(),
                kind: LibraryKind::Collections,
            },
            LibrarySummary {
                id: "lib-docs".into(),
                name: "Documentaries".into(),
                kind: LibraryKind::Other,
            },
        ];

        let default_layout =
            HomeLayoutPreferences::default().reconcile(&libraries, DisplayProfile::Tv);
        assert_eq!(
            default_layout.sections,
            vec![
                HomeSectionConfig {
                    id: HomeSectionId::ContinueWatching,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-movies".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-shows".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-docs".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Collections,
                    visible: false,
                },
            ]
        );
        assert!(default_layout.is_section_visible(&HomeSectionId::ContinueWatching));
        assert!(!default_layout.is_section_visible(&HomeSectionId::Favorites));
        assert!(!default_layout.is_section_visible(&HomeSectionId::Collections));

        let custom = HomeLayoutPreferences {
            sections: vec![
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: " lib-shows ".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-deleted".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-shows".into(),
                    },
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-movies".into(),
                    },
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-collections".into(),
                    },
                    visible: true,
                },
            ],
        };

        let reconciled = custom.reconcile(&libraries, DisplayProfile::Tv);
        assert_eq!(
            reconciled.sections,
            vec![
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-shows".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-movies".into(),
                    },
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-docs".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::ContinueWatching,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Collections,
                    visible: false,
                },
            ]
        );
        assert!(custom.is_section_visible(&HomeSectionId::ContinueWatching));
        assert!(custom.is_section_visible(&HomeSectionId::Favorites));
        assert!(!custom.is_section_visible(&HomeSectionId::Collections));

        let mobile_default =
            HomeLayoutPreferences::default().reconcile(&libraries, DisplayProfile::Mobile);
        assert!(
            mobile_default
                .sections
                .iter()
                .any(|s| s.id == HomeSectionId::Downloads && s.visible)
        );
        let tv_pruned = mobile_default.reconcile(&libraries, DisplayProfile::Tv);
        assert!(
            !tv_pruned
                .sections
                .iter()
                .any(|s| s.id == HomeSectionId::Downloads)
        );
    }

    #[test]
    fn rail_kind_latest_deserializes_legacy_json_without_library_id() {
        let legacy: RailKind =
            serde_json::from_str(r#"{"Latest":{"library_name":"Movies"}}"#).unwrap();
        assert_eq!(
            legacy,
            RailKind::Latest {
                library_id: String::new(),
                library_name: "Movies".into(),
            }
        );

        let current = RailKind::Latest {
            library_id: "lib-movies".into(),
            library_name: "Movies".into(),
        };
        let encoded = serde_json::to_string(&current).unwrap();
        let decoded: RailKind = serde_json::from_str(&encoded).unwrap();
        assert_eq!(decoded, current);
    }

    #[test]
    fn normalizes_quick_connect_codes_and_rejects_malformed_values() {
        assert_eq!(
            normalize_quick_connect_code("123456"),
            Some("123456".into())
        );
        assert_eq!(
            normalize_quick_connect_code(" 123 456 "),
            Some("123456".into())
        );
        assert_eq!(
            normalize_quick_connect_code("123-456\t"),
            Some("123456".into())
        );
        assert_eq!(
            normalize_quick_connect_code("00-11 22"),
            Some("001122".into())
        );
        assert_eq!(normalize_quick_connect_code(""), None);
        assert_eq!(normalize_quick_connect_code("   ---  "), None);
        assert_eq!(normalize_quick_connect_code("12345"), None);
        assert_eq!(normalize_quick_connect_code("1234567"), None);
        assert_eq!(normalize_quick_connect_code("123abc"), None);
        assert_eq!(normalize_quick_connect_code("123!56"), None);
    }

    #[test]
    fn parses_rfc3339_utc_timestamps_with_offsets_fractional_ticks_and_leap_days() {
        assert_eq!(parse_rfc3339_utc_ms("1970-01-01T00:00:00Z"), Some(0));
        assert_eq!(parse_rfc3339_utc_ms("1970-01-01T00:00:00.5Z"), Some(500));
        assert_eq!(
            parse_rfc3339_utc_ms("1970-01-01T00:00:01.2345678Z"),
            Some(1_234)
        );
        assert_eq!(parse_rfc3339_utc_ms("1970-01-01T02:00:00+02:00"), Some(0));
        assert_eq!(parse_rfc3339_utc_ms("1969-12-31T19:00:00-05:00"), Some(0));
        assert!(parse_rfc3339_utc_ms("2024-02-29T12:00:00Z").is_some());
        assert_eq!(parse_rfc3339_utc_ms("2025-02-29T12:00:00Z"), None);
        assert_eq!(parse_rfc3339_utc_ms("2026-13-01T00:00:00Z"), None);
        assert_eq!(parse_rfc3339_utc_ms("2026-01-01T00:00:00"), None);
        assert_eq!(parse_rfc3339_utc_ms("not-a-timestamp"), None);
    }
}
