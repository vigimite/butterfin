use std::collections::HashMap;

use serde::{Deserialize, Serialize, de::DeserializeOwned};

use crate::domain::ButterfinError;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPublicServerInfo {
    pub(super) id: String,
    pub(super) server_name: String,
    pub(super) version: String,
    pub(super) product_name: String,
    #[serde(default)]
    pub(super) startup_wizard_completed: bool,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct AuthByNameRequest<'a> {
    pub(super) username: &'a str,
    pub(super) pw: &'a str,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawAuthResponse {
    pub(super) access_token: String,
    #[serde(default)]
    pub(super) server_id: Option<String>,
    pub(super) user: RawAuthUser,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawAuthUser {
    pub(super) id: String,
    pub(super) name: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawItemsResponse {
    #[serde(default)]
    pub(super) items: Vec<RawBaseItem>,
    #[serde(default)]
    pub(super) total_record_count: u32,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawItemType {
    Movie,
    Series,
    Episode,
    #[default]
    #[serde(other)]
    Other,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "lowercase")]
pub(super) enum RawCollectionType {
    Movies,
    TvShows,
    HomeVideos,
    MusicVideos,
    #[serde(other)]
    Other,
}

impl RawCollectionType {
    pub(super) const fn is_video(self) -> bool {
        match self {
            Self::Movies | Self::TvShows | Self::HomeVideos | Self::MusicVideos => true,
            Self::Other => false,
        }
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawBaseItem {
    pub(super) id: String,
    #[serde(default)]
    pub(super) name: String,
    #[serde(rename = "Type", default)]
    pub(super) item_type: RawItemType,
    #[serde(default)]
    pub(super) collection_type: Option<RawCollectionType>,
    #[serde(default)]
    pub(super) overview: Option<String>,
    #[serde(default)]
    pub(super) production_year: Option<u32>,
    #[serde(default)]
    pub(super) community_rating: Option<f32>,
    #[serde(default)]
    pub(super) official_rating: Option<String>,
    #[serde(default)]
    pub(super) series_name: Option<String>,
    #[serde(default)]
    pub(super) series_id: Option<String>,
    #[serde(default)]
    pub(super) series_primary_image_tag: Option<String>,
    #[serde(default)]
    pub(super) parent_index_number: Option<u32>,
    #[serde(default)]
    pub(super) index_number: Option<u32>,
    #[serde(default)]
    pub(super) child_count: Option<u32>,
    #[serde(default)]
    pub(super) recursive_item_count: Option<u32>,
    #[serde(default)]
    pub(super) run_time_ticks: Option<u64>,
    #[serde(default)]
    pub(super) image_tags: HashMap<String, String>,
    #[serde(default)]
    pub(super) backdrop_image_tags: Vec<String>,
    #[serde(default)]
    pub(super) parent_backdrop_item_id: Option<String>,
    #[serde(default)]
    pub(super) parent_backdrop_image_tags: Vec<String>,
    #[serde(default)]
    pub(super) parent_thumb_item_id: Option<String>,
    #[serde(default)]
    pub(super) parent_thumb_image_tag: Option<String>,
    #[serde(default)]
    pub(super) user_data: Option<RawUserData>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawUserData {
    #[serde(default)]
    pub(super) played_percentage: Option<f64>,
    #[serde(default)]
    pub(super) playback_position_ticks: Option<u64>,
    #[serde(default)]
    pub(super) unplayed_item_count: Option<u32>,
    #[serde(default)]
    pub(super) played: bool,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPlaybackInfoResponse {
    #[serde(default)]
    pub(super) play_session_id: String,
    #[serde(default)]
    pub(super) media_sources: Vec<RawMediaSource>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawMediaSource {
    pub(super) id: String,
    #[serde(default)]
    pub(super) container: Option<String>,
    #[serde(default)]
    pub(super) run_time_ticks: Option<u64>,
    #[serde(default)]
    pub(super) supports_direct_play: bool,
    #[serde(default)]
    pub(super) supports_direct_stream: bool,
    #[serde(default)]
    pub(super) transcoding_url: Option<String>,
    #[serde(default)]
    pub(super) media_streams: Vec<RawMediaStream>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawStreamType {
    Subtitle,
    #[default]
    #[serde(other)]
    Other,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawDeliveryMethod {
    External,
    #[serde(other)]
    Other,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawMediaStream {
    #[serde(default)]
    pub(super) index: u32,
    #[serde(rename = "Type", default)]
    pub(super) stream_type: RawStreamType,
    #[serde(default)]
    pub(super) codec: Option<String>,
    #[serde(default)]
    pub(super) language: Option<String>,
    #[serde(default)]
    pub(super) display_title: Option<String>,
    #[serde(default)]
    pub(super) is_default: bool,
    #[serde(default)]
    pub(super) is_external: bool,
    #[serde(default)]
    pub(super) delivery_method: Option<RawDeliveryMethod>,
    #[serde(default)]
    pub(super) delivery_url: Option<String>,
}

pub(super) fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ButterfinError> {
    serde_json::from_str(body).map_err(|err| ButterfinError::Decode {
        reason: err.to_string(),
    })
}
