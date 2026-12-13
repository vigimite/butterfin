use std::borrow::Cow;
use std::collections::HashMap;
use std::fmt;

use serde::de::{DeserializeOwned, DeserializeSeed, IgnoredAny, MapAccess, SeqAccess, Visitor};
use serde::{Deserialize, Deserializer, Serialize};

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
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) media_streams: Vec<RawMediaStream>,
    #[serde(default)]
    pub(super) production_year: Option<u32>,
    #[serde(default)]
    pub(super) community_rating: Option<f32>,
    #[serde(default)]
    pub(super) critic_rating: Option<f32>,
    #[serde(default)]
    pub(super) official_rating: Option<String>,
    #[serde(default)]
    pub(super) series_name: Option<String>,
    #[serde(default)]
    pub(super) series_id: Option<String>,
    #[serde(default)]
    pub(super) season_id: Option<String>,
    #[serde(default)]
    pub(super) season_name: Option<String>,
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

macro_rules! ignore_json_fallbacks {
    ($val:expr; $($kind:ident),* $(,)?) => {
        $(ignore_json_fallbacks!(@arm $kind, $val);)*
    };
    (@arm unit, $val:expr) => {
        fn visit_unit<E>(self) -> Result<Self::Value, E> {
            Ok($val)
        }

        fn visit_none<E>(self) -> Result<Self::Value, E> {
            Ok($val)
        }
    };
    (@arm bool, $val:expr) => {
        fn visit_bool<E>(self, _: bool) -> Result<Self::Value, E> {
            Ok($val)
        }
    };
    (@arm num, $val:expr) => {
        fn visit_i64<E>(self, _: i64) -> Result<Self::Value, E> {
            Ok($val)
        }

        fn visit_u64<E>(self, _: u64) -> Result<Self::Value, E> {
            Ok($val)
        }

        fn visit_f64<E>(self, _: f64) -> Result<Self::Value, E> {
            Ok($val)
        }
    };
    (@arm float, $val:expr) => {
        fn visit_f64<E>(self, _: f64) -> Result<Self::Value, E> {
            Ok($val)
        }
    };
    (@arm str, $val:expr) => {
        fn visit_str<E>(self, _: &str) -> Result<Self::Value, E> {
            Ok($val)
        }
    };
    (@arm seq, $val:expr) => {
        fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
            while seq.next_element::<IgnoredAny>()?.is_some() {}
            Ok($val)
        }
    };
    (@arm map, $val:expr) => {
        fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
            while map.next_entry::<IgnoredAny, IgnoredAny>()?.is_some() {}
            Ok($val)
        }
    };
}

fn deserialize_chapters<'de, D>(deserializer: D) -> Result<Vec<RawChapterInfo>, D::Error>
where
    D: Deserializer<'de>,
{
    deserializer.deserialize_any(ChaptersVisitor)
}

enum LenientTicks {
    Valid(u64),
    Invalid,
}

impl<'de> Deserialize<'de> for LenientTicks {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct TicksVisitor;

        impl<'de> Visitor<'de> for TicksVisitor {
            type Value = LenientTicks;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("optional non-negative chapter ticks")
            }

            fn visit_u64<E>(self, v: u64) -> Result<Self::Value, E> {
                Ok(LenientTicks::Valid(v))
            }

            fn visit_i64<E>(self, v: i64) -> Result<Self::Value, E> {
                Ok(match u64::try_from(v) {
                    Ok(ticks) => LenientTicks::Valid(ticks),
                    Err(_) => LenientTicks::Invalid,
                })
            }

            ignore_json_fallbacks!(LenientTicks::Valid(0); unit);
            ignore_json_fallbacks!(LenientTicks::Invalid; bool, float, str, seq, map);
        }

        deserializer.deserialize_any(TicksVisitor)
    }
}

#[derive(Deserialize)]
struct BorrowedKey<'a>(#[serde(borrow)] Cow<'a, str>);

struct LenientString(Option<String>);

impl<'de> Deserialize<'de> for LenientString {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct StringVisitor;

        impl<'de> Visitor<'de> for StringVisitor {
            type Value = LenientString;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("optional string")
            }

            fn visit_str<E>(self, v: &str) -> Result<Self::Value, E> {
                Ok(LenientString(Some(v.to_owned())))
            }

            fn visit_string<E>(self, v: String) -> Result<Self::Value, E> {
                Ok(LenientString(Some(v)))
            }

            ignore_json_fallbacks!(LenientString(None); unit, bool, num, seq, map);
        }

        deserializer.deserialize_any(StringVisitor)
    }
}

struct LenientBool(Option<bool>);

impl<'de> Deserialize<'de> for LenientBool {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct BoolVisitor;

        impl<'de> Visitor<'de> for BoolVisitor {
            type Value = LenientBool;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("optional boolean")
            }

            fn visit_bool<E>(self, v: bool) -> Result<Self::Value, E> {
                Ok(LenientBool(Some(v)))
            }

            ignore_json_fallbacks!(LenientBool(None); unit, num, str, seq, map);
        }

        deserializer.deserialize_any(BoolVisitor)
    }
}

struct ChapterElementSeed(u32);

impl<'de> DeserializeSeed<'de> for ChapterElementSeed {
    type Value = Option<RawChapterInfo>;

    fn deserialize<D: Deserializer<'de>>(self, deserializer: D) -> Result<Self::Value, D::Error> {
        deserializer.deserialize_any(self)
    }
}

impl<'de> Visitor<'de> for ChapterElementSeed {
    type Value = Option<RawChapterInfo>;

    fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        formatter.write_str("chapter entry")
    }

    ignore_json_fallbacks!(None; unit, bool, num, str, seq);

    fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
        let mut start_position_ticks = 0_u64;
        let mut valid_ticks = true;
        let mut name = None;
        let mut image_tag = None;

        while let Some(BorrowedKey(key)) = map.next_key::<BorrowedKey<'de>>()? {
            match key.as_ref() {
                "StartPositionTicks" => match map.next_value::<LenientTicks>()? {
                    LenientTicks::Valid(ticks) => {
                        start_position_ticks = ticks;
                        valid_ticks = true;
                    }
                    LenientTicks::Invalid => {
                        valid_ticks = false;
                    }
                },
                "Name" => name = map.next_value::<LenientString>()?.0,
                "ImageTag" => image_tag = map.next_value::<LenientString>()?.0,
                _ => {
                    map.next_value::<IgnoredAny>()?;
                }
            }
        }

        if !valid_ticks {
            return Ok(None);
        }

        Ok(Some(RawChapterInfo {
            index: self.0,
            start_position_ticks,
            name,
            image_tag,
        }))
    }
}

struct ChaptersVisitor;

impl<'de> Visitor<'de> for ChaptersVisitor {
    type Value = Vec<RawChapterInfo>;

    fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        formatter.write_str("chapters array")
    }

    ignore_json_fallbacks!(Vec::new(); unit, bool, num, str, map);

    fn visit_seq<A: SeqAccess<'de>>(self, mut seq: A) -> Result<Self::Value, A::Error> {
        let mut chapters = Vec::with_capacity(seq.size_hint().unwrap_or(0));
        let mut idx = 0_usize;
        loop {
            match u32::try_from(idx) {
                Ok(index) => match seq.next_element_seed(ChapterElementSeed(index))? {
                    Some(Some(chapter)) => chapters.push(chapter),
                    Some(None) => {}
                    None => break,
                },
                Err(_) => {
                    while seq.next_element::<IgnoredAny>()?.is_some() {}
                    break;
                }
            }
            idx += 1;
        }
        Ok(chapters)
    }
}

#[derive(Debug, Default, Clone)]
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

struct LenientU32(u32);

impl<'de> Deserialize<'de> for LenientU32 {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct U32Visitor;

        impl<'de> Visitor<'de> for U32Visitor {
            type Value = LenientU32;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("optional non-negative 32-bit integer")
            }

            fn visit_u64<E>(self, v: u64) -> Result<Self::Value, E> {
                Ok(LenientU32(u32::try_from(v).unwrap_or(0)))
            }

            fn visit_i64<E>(self, v: i64) -> Result<Self::Value, E> {
                Ok(LenientU32(u32::try_from(v).unwrap_or(0)))
            }

            ignore_json_fallbacks!(LenientU32(0); unit, bool, float, str, seq, map);
        }

        deserializer.deserialize_any(U32Visitor)
    }
}

fn apply_trickplay_info_field<'de, A: MapAccess<'de>>(
    key: &str,
    info: &mut RawTrickplayInfo,
    map: &mut A,
) -> Result<bool, A::Error> {
    match key {
        "Width" => info.width = map.next_value::<LenientU32>()?.0,
        "Height" => info.height = map.next_value::<LenientU32>()?.0,
        "TileWidth" => info.tile_width = map.next_value::<LenientU32>()?.0,
        "TileHeight" => info.tile_height = map.next_value::<LenientU32>()?.0,
        "ThumbnailCount" => info.thumbnail_count = map.next_value::<LenientU32>()?.0,
        "Interval" => info.interval = map.next_value::<LenientU32>()?.0,
        "Bandwidth" => info.bandwidth = map.next_value::<LenientU32>()?.0,
        _ => return Ok(false),
    }
    Ok(true)
}

struct OptionalTrickplayInfo(Option<RawTrickplayInfo>);

impl<'de> Deserialize<'de> for OptionalTrickplayInfo {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct InfoVisitor;

        impl<'de> Visitor<'de> for InfoVisitor {
            type Value = OptionalTrickplayInfo;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("trickplay info object")
            }

            ignore_json_fallbacks!(OptionalTrickplayInfo(None); unit, bool, num, str, seq);

            fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
                let mut info = RawTrickplayInfo::default();
                let mut has_info_key = false;
                while let Some(BorrowedKey(key)) = map.next_key::<BorrowedKey<'de>>()? {
                    if apply_trickplay_info_field(key.as_ref(), &mut info, &mut map)? {
                        has_info_key = true;
                    } else {
                        map.next_value::<IgnoredAny>()?;
                    }
                }
                Ok(OptionalTrickplayInfo(has_info_key.then_some(info)))
            }
        }

        deserializer.deserialize_any(InfoVisitor)
    }
}

enum TrickplayRootEntry {
    Info(RawTrickplayInfo),
    WidthMap(HashMap<String, RawTrickplayInfo>),
    Other,
}

impl<'de> Deserialize<'de> for TrickplayRootEntry {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> Result<Self, D::Error> {
        struct EntryVisitor;

        impl<'de> Visitor<'de> for EntryVisitor {
            type Value = TrickplayRootEntry;

            fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
                formatter.write_str("trickplay root entry")
            }

            ignore_json_fallbacks!(TrickplayRootEntry::Other; unit, bool, num, str, seq);

            fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
                let mut info = RawTrickplayInfo::default();
                let mut has_info_key = false;
                let mut widths = HashMap::new();

                while let Some(BorrowedKey(key)) = map.next_key::<BorrowedKey<'de>>()? {
                    if apply_trickplay_info_field(key.as_ref(), &mut info, &mut map)? {
                        has_info_key = true;
                    } else if !has_info_key {
                        if let Some(child_info) = map.next_value::<OptionalTrickplayInfo>()?.0 {
                            widths.insert(key.into_owned(), child_info);
                        }
                    } else {
                        map.next_value::<IgnoredAny>()?;
                    }
                }

                if has_info_key {
                    Ok(TrickplayRootEntry::Info(info))
                } else {
                    Ok(TrickplayRootEntry::WidthMap(widths))
                }
            }
        }

        deserializer.deserialize_any(EntryVisitor)
    }
}

struct TrickplayRootVisitor;

impl<'de> Visitor<'de> for TrickplayRootVisitor {
    type Value = Option<RawTrickplayMap>;

    fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        formatter.write_str("trickplay map")
    }

    ignore_json_fallbacks!(None; unit, bool, num, str, seq);

    fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
        let mut entries = HashMap::with_capacity(map.size_hint().unwrap_or(0));

        while let Some((key, entry)) = map.next_entry::<String, TrickplayRootEntry>()? {
            entries.insert(key, entry);
        }

        if entries.is_empty() {
            return Ok(None);
        }

        let is_flat = entries
            .values()
            .any(|entry| matches!(entry, TrickplayRootEntry::Info(_)));

        if is_flat {
            let mut flat = HashMap::new();
            for (key, entry) in entries {
                if let TrickplayRootEntry::Info(info) = entry {
                    flat.insert(key, info);
                }
            }
            return Ok((!flat.is_empty()).then_some(RawTrickplayMap::Flat(flat)));
        }

        let mut nested = HashMap::with_capacity(entries.len());
        for (source_key, entry) in entries {
            let widths = match entry {
                TrickplayRootEntry::WidthMap(widths) => widths,
                TrickplayRootEntry::Info(_) | TrickplayRootEntry::Other => HashMap::new(),
            };
            nested.insert(source_key, widths);
        }
        Ok(Some(RawTrickplayMap::Nested(nested)))
    }
}

fn deserialize_trickplay<'de, D>(deserializer: D) -> Result<Option<RawTrickplayMap>, D::Error>
where
    D: Deserializer<'de>,
{
    deserializer.deserialize_any(TrickplayRootVisitor)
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
    pub(super) size: Option<u64>,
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
    #[serde(default, deserialize_with = "deserialize_user_policy")]
    pub(super) policy: Option<RawUserPolicy>,
    #[serde(default, deserialize_with = "deserialize_user_configuration")]
    pub(super) configuration: Option<RawUserConfiguration>,
}

#[derive(Debug, Default)]
pub(super) struct RawUserPolicy {
    pub(super) is_administrator: Option<bool>,
}

#[derive(Debug, Default)]
pub(super) struct RawUserConfiguration {
    pub(super) play_default_audio_track: Option<bool>,
    pub(super) audio_language_preference: Option<String>,
    pub(super) subtitle_language_preference: Option<String>,
    pub(super) subtitle_mode: Option<String>,
    pub(super) remember_audio_selections: Option<bool>,
    pub(super) remember_subtitle_selections: Option<bool>,
}

fn deserialize_user_policy<'de, D>(deserializer: D) -> Result<Option<RawUserPolicy>, D::Error>
where
    D: Deserializer<'de>,
{
    struct PolicyVisitor;

    impl<'de> Visitor<'de> for PolicyVisitor {
        type Value = Option<RawUserPolicy>;

        fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
            formatter.write_str("user policy object")
        }

        ignore_json_fallbacks!(None; unit, bool, num, str, seq);

        fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
            let mut policy = RawUserPolicy::default();
            while let Some(BorrowedKey(key)) = map.next_key::<BorrowedKey<'de>>()? {
                if key.as_ref() == "IsAdministrator" {
                    policy.is_administrator = map.next_value::<LenientBool>()?.0;
                } else {
                    map.next_value::<IgnoredAny>()?;
                }
            }
            Ok(Some(policy))
        }
    }

    deserializer.deserialize_any(PolicyVisitor)
}

fn deserialize_user_configuration<'de, D>(
    deserializer: D,
) -> Result<Option<RawUserConfiguration>, D::Error>
where
    D: Deserializer<'de>,
{
    struct ConfigurationVisitor;

    impl<'de> Visitor<'de> for ConfigurationVisitor {
        type Value = Option<RawUserConfiguration>;

        fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
            formatter.write_str("user configuration object")
        }

        ignore_json_fallbacks!(None; unit, bool, num, str, seq);

        fn visit_map<A: MapAccess<'de>>(self, mut map: A) -> Result<Self::Value, A::Error> {
            let mut cfg = RawUserConfiguration::default();
            while let Some(BorrowedKey(key)) = map.next_key::<BorrowedKey<'de>>()? {
                match key.as_ref() {
                    "PlayDefaultAudioTrack" => {
                        cfg.play_default_audio_track = map.next_value::<LenientBool>()?.0;
                    }
                    "AudioLanguagePreference" => {
                        cfg.audio_language_preference = map.next_value::<LenientString>()?.0;
                    }
                    "SubtitleLanguagePreference" => {
                        cfg.subtitle_language_preference = map.next_value::<LenientString>()?.0;
                    }
                    "SubtitleMode" => {
                        cfg.subtitle_mode = map.next_value::<LenientString>()?.0;
                    }
                    "RememberAudioSelections" => {
                        cfg.remember_audio_selections = map.next_value::<LenientBool>()?.0;
                    }
                    "RememberSubtitleSelections" => {
                        cfg.remember_subtitle_selections = map.next_value::<LenientBool>()?.0;
                    }
                    _ => {
                        map.next_value::<IgnoredAny>()?;
                    }
                }
            }
            Ok(Some(cfg))
        }
    }

    deserializer.deserialize_any(ConfigurationVisitor)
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

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawRemoteSubtitleInfo {
    #[serde(default)]
    pub(super) id: Option<String>,
    #[serde(default)]
    pub(super) name: Option<String>,
    #[serde(default)]
    pub(super) provider_name: Option<String>,
    #[serde(default)]
    pub(super) format: Option<String>,
    #[serde(rename = "ThreeLetterISOLanguageName", default)]
    pub(super) three_letter_iso_language_name: Option<String>,
    #[serde(default)]
    pub(super) language: Option<String>,
    #[serde(default)]
    pub(super) download_count: Option<i64>,
    #[serde(default)]
    pub(super) community_rating: Option<f32>,
    #[serde(default)]
    pub(super) is_hash_match: Option<bool>,
    #[serde(default)]
    pub(super) forced: Option<bool>,
    #[serde(default)]
    pub(super) is_forced: Option<bool>,
    #[serde(default)]
    pub(super) hearing_impaired: Option<bool>,
    #[serde(default)]
    pub(super) is_hearing_impaired: Option<bool>,
}

fn null_to_default<'de, D, T>(deserializer: D) -> Result<T, D::Error>
where
    D: Deserializer<'de>,
    T: Default + Deserialize<'de>,
{
    Ok(Option::<T>::deserialize(deserializer)?.unwrap_or_default())
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawSessionPlayState {
    #[serde(default)]
    pub(super) position_ticks: Option<i64>,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) is_paused: bool,
    #[serde(default)]
    pub(super) audio_stream_index: Option<i32>,
    #[serde(default)]
    pub(super) subtitle_stream_index: Option<i32>,
    #[serde(default)]
    pub(super) media_source_id: Option<String>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawSessionCapabilities {
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) supported_commands: Vec<String>,
}

#[derive(Debug, Default, Deserialize)]
#[serde(rename_all = "PascalCase")]
pub(super) struct RawSessionInfo {
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) id: String,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) device_id: String,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) device_name: String,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) client: String,
    #[serde(default)]
    pub(super) user_name: Option<String>,
    #[serde(default)]
    pub(super) last_activity_date: Option<String>,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) supports_remote_control: bool,
    #[serde(default, deserialize_with = "null_to_default")]
    pub(super) supported_commands: Vec<String>,
    #[serde(default)]
    pub(super) capabilities: Option<RawSessionCapabilities>,
    #[serde(default)]
    pub(super) now_playing_item: Option<RawBaseItem>,
    #[serde(default)]
    pub(super) play_state: Option<RawSessionPlayState>,
}

pub(super) fn decode<T: DeserializeOwned>(body: &str) -> Result<T, ButterfinError> {
    serde_json::from_str(body).map_err(|err| ButterfinError::Decode {
        reason: err.to_string(),
    })
}
