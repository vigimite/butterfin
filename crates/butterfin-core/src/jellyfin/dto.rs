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

#[derive(Debug, Serialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct QuickConnectAuthRequest<'a> {
    pub(super) secret: &'a str,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPublicUser {
    #[serde(default)]
    pub(super) id: String,
    #[serde(default)]
    pub(super) name: String,
    #[serde(default)]
    pub(super) primary_image_tag: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawQuickConnectResult {
    #[serde(default)]
    pub(super) secret: String,
    #[serde(default)]
    pub(super) code: String,
    #[serde(default)]
    pub(super) authenticated: bool,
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
    #[serde(default)]
    pub(super) primary_image_tag: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawItemsResponse {
    #[serde(default)]
    pub(super) items: Vec<RawBaseItem>,
    #[serde(default)]
    pub(super) total_record_count: u32,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPersonsResponse {
    #[serde(default)]
    pub(super) items: Vec<RawPersonSummary>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPersonSummary {
    #[serde(default)]
    pub(super) id: String,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawItemType {
    Movie,
    Series,
    Season,
    Episode,
    BoxSet,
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
    #[serde(rename = "boxsets")]
    BoxSets,
    #[serde(other)]
    Other,
}

impl RawCollectionType {
    pub(super) const fn is_video(self) -> bool {
        match self {
            Self::Movies | Self::TvShows | Self::HomeVideos | Self::MusicVideos | Self::BoxSets => {
                true
            }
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
    pub(super) taglines: Vec<String>,
    #[serde(default)]
    pub(super) genres: Vec<String>,
    #[serde(default)]
    pub(super) people: Vec<RawPerson>,
    #[serde(default)]
    pub(super) media_sources: Vec<RawMediaSource>,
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
    pub(super) season_id: Option<String>,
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
    #[serde(default, deserialize_with = "deserialize_chapters")]
    pub(super) chapters: Vec<RawChapterInfo>,
    #[serde(default, deserialize_with = "deserialize_trickplay")]
    pub(super) trickplay: Option<RawTrickplayMap>,
}

#[derive(Debug)]
pub(super) struct RawChapterInfo {
    pub(super) index: u32,
    pub(super) start_position_ticks: u64,
    pub(super) name: Option<String>,
    pub(super) image_tag: Option<String>,
}

fn deserialize_chapters<'de, D>(deserializer: D) -> Result<Vec<RawChapterInfo>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let Some(serde_json::Value::Array(items)) =
        Option::<serde_json::Value>::deserialize(deserializer)?
    else {
        return Ok(Vec::new());
    };

    let mut chapters = Vec::with_capacity(items.len());
    for (idx, val) in items.into_iter().enumerate() {
        let Ok(index) = u32::try_from(idx) else {
            break;
        };
        let Some(obj) = val.as_object() else {
            continue;
        };
        let start_position_ticks = match obj.get("StartPositionTicks") {
            None | Some(serde_json::Value::Null) => 0,
            Some(v) => match v.as_u64() {
                Some(ticks) => ticks,
                None => continue,
            },
        };
        let name = obj
            .get("Name")
            .and_then(serde_json::Value::as_str)
            .map(str::to_owned);
        let image_tag = obj
            .get("ImageTag")
            .and_then(serde_json::Value::as_str)
            .map(str::to_owned);
        chapters.push(RawChapterInfo {
            index,
            start_position_ticks,
            name,
            image_tag,
        });
    }
    Ok(chapters)
}

#[derive(Debug, Clone)]
pub(super) struct RawTrickplayInfo {
    pub(super) width: u32,
    pub(super) height: u32,
    pub(super) tile_width: u32,
    pub(super) tile_height: u32,
    pub(super) thumbnail_count: u32,
    pub(super) interval: u32,
    pub(super) bandwidth: u32,
}

#[derive(Debug)]
pub(super) enum RawTrickplayMap {
    Nested(HashMap<String, HashMap<String, RawTrickplayInfo>>),
    Flat(HashMap<String, RawTrickplayInfo>),
}

const TRICKPLAY_INFO_KEYS: [&str; 7] = [
    "Width",
    "Height",
    "TileWidth",
    "TileHeight",
    "ThumbnailCount",
    "Interval",
    "Bandwidth",
];

fn is_trickplay_info_object(obj: &serde_json::Map<String, serde_json::Value>) -> bool {
    TRICKPLAY_INFO_KEYS.iter().any(|key| obj.contains_key(*key))
}

fn parse_json_u32(obj: &serde_json::Map<String, serde_json::Value>, key: &str) -> u32 {
    obj.get(key)
        .and_then(serde_json::Value::as_u64)
        .and_then(|v| u32::try_from(v).ok())
        .unwrap_or(0)
}

fn parse_trickplay_info(
    obj: &serde_json::Map<String, serde_json::Value>,
) -> Option<RawTrickplayInfo> {
    if !is_trickplay_info_object(obj) {
        return None;
    }
    Some(RawTrickplayInfo {
        width: parse_json_u32(obj, "Width"),
        height: parse_json_u32(obj, "Height"),
        tile_width: parse_json_u32(obj, "TileWidth"),
        tile_height: parse_json_u32(obj, "TileHeight"),
        thumbnail_count: parse_json_u32(obj, "ThumbnailCount"),
        interval: parse_json_u32(obj, "Interval"),
        bandwidth: parse_json_u32(obj, "Bandwidth"),
    })
}

fn deserialize_trickplay<'de, D>(deserializer: D) -> Result<Option<RawTrickplayMap>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let Some(serde_json::Value::Object(root)) =
        Option::<serde_json::Value>::deserialize(deserializer)?
    else {
        return Ok(None);
    };
    if root.is_empty() {
        return Ok(None);
    }

    let is_flat = root
        .values()
        .any(|val| val.as_object().is_some_and(is_trickplay_info_object));

    if is_flat {
        let mut flat = HashMap::new();
        for (key, val) in root {
            if let Some(info) = val.as_object().and_then(parse_trickplay_info) {
                flat.insert(key, info);
            }
        }
        return Ok((!flat.is_empty()).then_some(RawTrickplayMap::Flat(flat)));
    }

    let mut nested = HashMap::with_capacity(root.len());
    for (source_key, val) in root {
        let mut widths = HashMap::new();
        if let serde_json::Value::Object(width_map) = val {
            for (width_key, info_val) in width_map {
                if let Some(info) = info_val.as_object().and_then(parse_trickplay_info) {
                    widths.insert(width_key, info);
                }
            }
        }
        nested.insert(source_key, widths);
    }
    Ok(Some(RawTrickplayMap::Nested(nested)))
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawPerson {
    #[serde(default)]
    pub(super) id: Option<String>,
    #[serde(default)]
    pub(super) name: Option<String>,
    #[serde(default)]
    pub(super) role: Option<String>,
    #[serde(rename = "Type", default)]
    pub(super) person_type: Option<String>,
    #[serde(default)]
    pub(super) primary_image_tag: Option<String>,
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
    #[serde(default)]
    pub(super) is_favorite: bool,
    #[serde(default)]
    pub(super) last_played_date: Option<String>,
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
    #[serde(default)]
    pub(super) id: String,
    #[serde(default)]
    pub(super) name: Option<String>,
    #[serde(default)]
    pub(super) container: Option<String>,
    #[serde(default)]
    pub(super) bitrate: Option<u32>,
    #[serde(default)]
    pub(super) run_time_ticks: Option<u64>,
    #[serde(default)]
    pub(super) supports_direct_play: bool,
    #[serde(default)]
    pub(super) supports_direct_stream: bool,
    #[serde(default)]
    pub(super) transcoding_url: Option<String>,
    #[serde(default)]
    pub(super) default_audio_stream_index: Option<i32>,
    #[serde(default)]
    pub(super) default_subtitle_stream_index: Option<i32>,
    #[serde(default)]
    pub(super) media_streams: Vec<RawMediaStream>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawStreamType {
    Video,
    Audio,
    Subtitle,
    #[default]
    #[serde(other)]
    Other,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawDeliveryMethod {
    External,
    Embed,
    Encode,
    Hls,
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
    pub(super) title: Option<String>,
    #[serde(default)]
    pub(super) channels: Option<u32>,
    #[serde(default)]
    pub(super) channel_layout: Option<String>,
    #[serde(default)]
    pub(super) width: Option<u32>,
    #[serde(default)]
    pub(super) height: Option<u32>,
    #[serde(default)]
    pub(super) average_frame_rate: Option<f32>,
    #[serde(default)]
    pub(super) real_frame_rate: Option<f32>,
    #[serde(default)]
    pub(super) video_range: Option<String>,
    #[serde(default)]
    pub(super) video_range_type: Option<String>,
    #[serde(default)]
    pub(super) bit_rate: Option<u32>,
    #[serde(default)]
    pub(super) is_default: bool,
    #[serde(default)]
    pub(super) is_forced: bool,
    #[serde(default)]
    pub(super) is_external: bool,
    #[serde(default)]
    pub(super) delivery_method: Option<RawDeliveryMethod>,
    #[serde(default)]
    pub(super) delivery_url: Option<String>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawQueryFilters {
    #[serde(default)]
    pub(super) genres: Option<Vec<String>>,
    #[serde(default)]
    pub(super) years: Option<Vec<i32>>,
    #[serde(default)]
    pub(super) official_ratings: Option<Vec<String>>,
    #[serde(default)]
    pub(super) tags: Option<Vec<String>>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawMediaSegmentType {
    Intro,
    Outro,
    Recap,
    Preview,
    Commercial,
    #[default]
    #[serde(other)]
    Unknown,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawMediaSegmentsResponse {
    #[serde(default)]
    pub(super) items: Option<Vec<RawMediaSegment>>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawMediaSegment {
    #[serde(default)]
    pub(super) id: Option<String>,
    #[serde(rename = "Type", default)]
    pub(super) segment_type: Option<RawMediaSegmentType>,
    #[serde(default)]
    pub(super) start_ticks: Option<i64>,
    #[serde(default)]
    pub(super) end_ticks: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawCulture {
    #[serde(default)]
    pub(super) name: Option<String>,
    #[serde(default)]
    pub(super) display_name: Option<String>,
    #[serde(rename = "ThreeLetterISOLanguageName", default)]
    pub(super) three_letter_iso_language_name: Option<String>,
    #[serde(rename = "ThreeLetterISOLanguageNames", default)]
    pub(super) three_letter_iso_language_names: Vec<String>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawUserProfile {
    #[serde(default)]
    pub(super) policy: Option<RawUserPolicy>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawUserPolicy {
    #[serde(default)]
    pub(super) is_administrator: Option<bool>,
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq, Deserialize)]
pub(super) enum RawScheduledTaskState {
    Running,
    Idle,
    Cancelling,
    #[default]
    #[serde(other)]
    Other,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawScheduledTask {
    #[serde(default)]
    pub(super) key: Option<String>,
    #[serde(default)]
    pub(super) state: Option<RawScheduledTaskState>,
    #[serde(default)]
    pub(super) current_progress_percentage: Option<f32>,
}

pub(super) fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ButterfinError> {
    serde_json::from_str(body).map_err(|err| ButterfinError::Decode {
        reason: err.to_string(),
    })
}
