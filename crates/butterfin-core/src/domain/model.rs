use serde::{Deserialize, Serialize};

use crate::domain::ButterfinError;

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

        let (scheme, rest) = trimmed
            .split_once("://")
            .ok_or_else(|| ButterfinError::InvalidUrl {
                reason: "expected http:// or https:// scheme".into(),
            })?;

        if !matches!(scheme, "http" | "https")
            || rest.is_empty()
            || rest.starts_with('/')
            || rest.chars().any(char::is_whitespace)
        {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid http:// or https:// host".into(),
            });
        }

        let authority = rest.split('/').next().unwrap_or("");
        if authority.is_empty() || authority.starts_with(':') {
            return Err(ButterfinError::InvalidUrl {
                reason: "expected a valid http:// or https:// host".into(),
            });
        }

        Ok(Self(trimmed.to_string()))
    }

    pub(crate) fn as_str(&self) -> &str {
        &self.0
    }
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

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct HdrCapabilities {
    pub hdr10: bool,
    pub hdr10_plus: bool,
    pub hlg: bool,
    pub dolby_vision: bool,
}

impl HdrCapabilities {
    #[cfg(test)]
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
    pub(crate) card_px: u32,
    pub(crate) backdrop_px: u32,
}

impl DisplayProfile {
    pub(crate) const fn image_widths(self) -> ImageWidths {
        match self {
            Self::Tv => ImageWidths {
                card_px: 480,
                backdrop_px: 1280,
            },
            Self::Mobile => ImageWidths {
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
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct ActiveSession {
    pub(crate) server_url: ServerUrl,
    pub(crate) server_name: String,
    pub(crate) server_id: String,
    pub(crate) user_id: String,
    pub(crate) username: String,
    pub(crate) access_token: String,
}

impl ActiveSession {
    pub(crate) fn summary(&self) -> SessionSummary {
        SessionSummary {
            server_url: self.server_url.as_str().to_string(),
            server_name: self.server_name.clone(),
            user_id: self.user_id.clone(),
            username: self.username.clone(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SessionSummary {
    pub server_url: String,
    pub server_name: String,
    pub user_id: String,
    pub username: String,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ServerInfo {
    pub id: String,
    pub server_name: String,
    pub version: String,
    pub product_name: String,
    pub startup_wizard_completed: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum LibraryKind {
    Movies,
    TvShows,
    Other,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, uniffi::Record)]
pub struct LibrarySummary {
    pub id: String,
    pub name: String,
    pub kind: LibraryKind,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum RailKind {
    ContinueWatching,
    NextUp,
    Latest,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum MediaKind {
    Movie,
    Series,
    Episode,
    Other,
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
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaCard {
    pub id: String,
    pub title: String,
    pub subtitle: Option<String>,
    pub meta_line: Option<String>,
    pub overview: Option<String>,
    pub badge: Option<String>,
    pub kind: MediaKind,
    pub aspect: CardAspect,
    pub click_action: CardClickAction,
    pub image_url: Option<String>,
    pub backdrop_url: Option<String>,
    pub progress_fraction: Option<f32>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct MediaRail {
    pub id: String,
    pub title: String,
    pub kind: RailKind,
    pub items: Vec<MediaCard>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, uniffi::Record)]
pub struct HomeFeed {
    pub libraries: Vec<LibrarySummary>,
    pub rails: Vec<MediaRail>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum LibrarySort {
    TitleAsc,
    RecentlyAdded,
    Unwatched,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct LibraryQuery {
    pub(crate) library_id: ItemId,
    pub(crate) sort: LibrarySort,
    pub(crate) starts_with: Option<String>,
    pub(crate) start_index: u32,
    pub(crate) limit: u32,
}

impl LibraryQuery {
    pub(crate) fn new(
        library_id: ItemId,
        sort: LibrarySort,
        starts_with: Option<String>,
        start_index: u32,
        limit: u32,
    ) -> Result<Self, ButterfinError> {
        let starts_with = match starts_with {
            None => None,
            Some(raw) => {
                let trimmed = raw.trim();
                if trimmed.is_empty() {
                    None
                } else if trimmed == "#" {
                    Some("#".into())
                } else {
                    let mut chars = trimmed.chars();
                    match (chars.next(), chars.next()) {
                        (Some(ch), None) if ch.is_ascii_alphabetic() => {
                            Some(ch.to_ascii_uppercase().to_string())
                        }
                        _ => {
                            return Err(ButterfinError::InvalidInput {
                                reason: format!(
                                    "starts_with filter must be '#' or a single ASCII letter, got '{trimmed}'"
                                ),
                            });
                        }
                    }
                }
            }
        };

        Ok(Self {
            library_id,
            sort,
            starts_with,
            start_index,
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
    pub episode_label: String,
    pub meta_line: Option<String>,
    pub overview: Option<String>,
    pub image_url: Option<String>,
    pub progress_fraction: Option<f32>,
    pub is_played: bool,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SeriesOverview {
    pub id: String,
    pub title: String,
    pub meta_line: Option<String>,
    pub overview: Option<String>,
    pub backdrop_url: Option<String>,
    pub seasons: Vec<SeasonSummary>,
    pub selected_season_id: Option<String>,
    pub episodes: Vec<EpisodeItem>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct ItemDetail {
    pub id: String,
    pub title: String,
    pub subtitle: Option<String>,
    pub meta_line: Option<String>,
    pub overview: Option<String>,
    pub kind: MediaKind,
    pub backdrop_url: Option<String>,
    pub poster_url: Option<String>,
    pub series_id: Option<String>,
    pub series_name: Option<String>,
    pub primary_action_label: String,
    pub can_start_over: bool,
    pub is_played: bool,
    pub resume_position_ms: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PlayMethod {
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

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct SubtitleTrack {
    pub index: u32,
    pub title: String,
    pub language: Option<String>,
    pub mime_type: String,
    pub url: String,
    pub is_default: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PlaybackPlan {
    pub item_id: String,
    pub media_source_id: String,
    pub play_session_id: String,
    pub title: String,
    pub subtitle: Option<String>,
    pub stream_url: String,
    pub auth_header: String,
    pub play_method: PlayMethod,
    pub method_label: String,
    pub is_hls: bool,
    pub resume_position_ms: u64,
    pub duration_ms: Option<u64>,
    pub external_subtitles: Vec<SubtitleTrack>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) struct PlaybackReport {
    pub(crate) item_id: ItemId,
    pub(crate) media_source_id: String,
    pub(crate) play_session_id: String,
    pub(crate) play_method: PlayMethod,
    pub(crate) position_ms: u64,
    pub(crate) event: PlaybackEvent,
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
                card_px: 480,
                backdrop_px: 1280,
            }
        );
        assert_eq!(
            DisplayProfile::Mobile.image_widths(),
            ImageWidths {
                card_px: 360,
                backdrop_px: 960,
            }
        );
    }

    #[test]
    fn library_query_normalizes_starts_with_and_clamps_limit() {
        let id = ItemId::parse("lib-1").unwrap();
        let q = LibraryQuery::new(
            id.clone(),
            LibrarySort::TitleAsc,
            Some(" b ".into()),
            0,
            500,
        )
        .unwrap();
        assert_eq!(q.starts_with.as_deref(), Some("B"));
        assert_eq!(q.limit, 100);

        let q_hash = LibraryQuery::new(
            id.clone(),
            LibrarySort::Unwatched,
            Some("#".into()),
            10,
            0,
        )
        .unwrap();
        assert_eq!(q_hash.starts_with.as_deref(), Some("#"));
        assert_eq!(q_hash.limit, 1);

        let q_blank = LibraryQuery::new(
            id.clone(),
            LibrarySort::RecentlyAdded,
            Some("   ".into()),
            0,
            25,
        )
        .unwrap();
        assert_eq!(q_blank.starts_with, None);

        assert!(
            LibraryQuery::new(id, LibrarySort::TitleAsc, Some("AB".into()), 0, 20).is_err()
        );
    }
}
