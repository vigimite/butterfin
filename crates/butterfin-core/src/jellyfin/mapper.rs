use crate::domain::presentation;
use crate::domain::{
    ButterfinError, CardAspect, EpisodeItem, ImageWidths, ItemDetail, LibraryKind, LibrarySummary,
    MediaCard, MediaKind, PlayMethod, PlaybackPlan, SeasonSummary, SeriesOverview, ServerInfo,
    SubtitleTrack,
};

use super::client::append_query;
use super::dto::{
    RawBaseItem, RawCollectionType, RawDeliveryMethod, RawItemType, RawPlaybackInfoResponse,
    RawPublicServerInfo, RawStreamType,
};

#[derive(Clone, Copy)]
enum ImageSlot {
    Backdrop,
    Thumb,
    Primary,
    EpisodePrimary,
    ParentBackdrop,
    ParentThumb,
    SeriesPrimary,
}

const BACKDROP_CARD_SLOTS: &[ImageSlot] = &[
    ImageSlot::Backdrop,
    ImageSlot::Thumb,
    ImageSlot::ParentBackdrop,
    ImageSlot::ParentThumb,
    ImageSlot::Primary,
    ImageSlot::SeriesPrimary,
];

const POSTER_CARD_SLOTS: &[ImageSlot] = &[
    ImageSlot::Primary,
    ImageSlot::SeriesPrimary,
    ImageSlot::Backdrop,
    ImageSlot::Thumb,
];

const HERO_BACKDROP_SLOTS: &[ImageSlot] = &[
    ImageSlot::Backdrop,
    ImageSlot::ParentBackdrop,
    ImageSlot::Thumb,
    ImageSlot::ParentThumb,
    ImageSlot::EpisodePrimary,
];

const EPISODE_SLOTS: &[ImageSlot] = &[
    ImageSlot::Primary,
    ImageSlot::Thumb,
    ImageSlot::Backdrop,
    ImageSlot::ParentBackdrop,
    ImageSlot::ParentThumb,
];

pub(super) fn map_server_info(raw: RawPublicServerInfo) -> ServerInfo {
    ServerInfo {
        id: raw.id,
        server_name: raw.server_name,
        version: raw.version,
        product_name: raw.product_name,
        startup_wizard_completed: raw.startup_wizard_completed,
    }
}

pub(super) fn map_library_summary(raw: &RawBaseItem) -> LibrarySummary {
    let kind = match raw.collection_type {
        Some(RawCollectionType::Movies) => LibraryKind::Movies,
        Some(RawCollectionType::TvShows) => LibraryKind::TvShows,
        Some(
            RawCollectionType::HomeVideos
            | RawCollectionType::MusicVideos
            | RawCollectionType::Other,
        )
        | None => LibraryKind::Other,
    };

    LibrarySummary {
        id: raw.id.clone(),
        name: raw.name.clone(),
        kind,
    }
}

pub(super) fn map_card(
    base_url: &str,
    item: RawBaseItem,
    aspect: CardAspect,
    widths: ImageWidths,
) -> MediaCard {
    let kind = map_media_kind(item.item_type);
    let (title, subtitle) = format_item_titles(&item);
    let meta_line = item_meta_line(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());

    let user_data = item.user_data.as_ref();
    let position_ticks = user_data.and_then(|u| u.playback_position_ticks);
    let played_percentage = user_data.and_then(|u| u.played_percentage);

    let badge = presentation::format_remaining_badge(position_ticks, item.run_time_ticks)
        .or_else(|| match kind {
            MediaKind::Series => user_data
                .and_then(|u| u.unplayed_item_count)
                .filter(|&n| n > 0)
                .map(|n| format!("{n} unwatched")),
            MediaKind::Movie | MediaKind::Episode | MediaKind::Other => None,
        });

    let card_slots = match aspect {
        CardAspect::Backdrop => BACKDROP_CARD_SLOTS,
        CardAspect::Poster => POSTER_CARD_SLOTS,
    };
    let image_url = resolve_image_url(base_url, &item, widths.card_px, card_slots);
    let backdrop_url = resolve_image_url(base_url, &item, widths.backdrop_px, HERO_BACKDROP_SLOTS);
    let progress_fraction =
        presentation::progress_fraction(played_percentage, position_ticks, item.run_time_ticks);

    MediaCard {
        id: item.id,
        title,
        subtitle,
        meta_line,
        overview,
        badge,
        kind,
        aspect,
        click_action: presentation::click_action_for(kind),
        image_url,
        backdrop_url,
        progress_fraction,
    }
}

pub(super) fn select_default_season_id(seasons: &[RawBaseItem]) -> Option<String> {
    let is_regular = |s: &&RawBaseItem| s.index_number != Some(0);
    let is_unplayed = |s: &&RawBaseItem| {
        s.user_data
            .as_ref()
            .map(|u| !u.played || u.unplayed_item_count.is_some_and(|n| n > 0))
            .unwrap_or(true)
    };

    seasons
        .iter()
        .find(|s| is_regular(s) && is_unplayed(s))
        .or_else(|| seasons.iter().find(|s| s.index_number == Some(1)))
        .or_else(|| seasons.iter().find(is_regular))
        .or_else(|| seasons.first())
        .map(|s| s.id.clone())
}

pub(super) fn map_episode_item(
    base_url: &str,
    item: RawBaseItem,
    widths: ImageWidths,
) -> EpisodeItem {
    let meta_line = item_meta_line(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());
    let image_url = resolve_image_url(base_url, &item, widths.card_px, EPISODE_SLOTS);

    let user_data = item.user_data.as_ref();
    let progress_fraction = presentation::progress_fraction(
        user_data.and_then(|u| u.played_percentage),
        user_data.and_then(|u| u.playback_position_ticks),
        item.run_time_ticks,
    );
    let is_played = user_data.is_some_and(|u| u.played);

    EpisodeItem {
        id: item.id,
        title: item.name,
        episode_label: presentation::format_episode_label(
            item.parent_index_number,
            item.index_number,
        ),
        meta_line,
        overview,
        image_url,
        progress_fraction,
        is_played,
    }
}

pub(super) fn map_series_overview(
    base_url: &str,
    series: RawBaseItem,
    seasons: Vec<RawBaseItem>,
    selected_season_id: Option<String>,
    episodes: Vec<RawBaseItem>,
    widths: ImageWidths,
) -> SeriesOverview {
    let meta_line = item_meta_line(&series);
    let overview = non_empty_trimmed(series.overview.as_deref());
    let backdrop_url =
        resolve_image_url(base_url, &series, widths.backdrop_px, HERO_BACKDROP_SLOTS);

    let seasons = seasons.iter().map(map_season_summary).collect();
    let episodes = episodes
        .into_iter()
        .map(|ep| map_episode_item(base_url, ep, widths))
        .collect();

    SeriesOverview {
        id: series.id,
        title: series.name,
        meta_line,
        overview,
        backdrop_url,
        seasons,
        selected_season_id,
        episodes,
    }
}

pub(super) fn map_item_detail(
    base_url: &str,
    item: RawBaseItem,
    widths: ImageWidths,
) -> ItemDetail {
    let kind = map_media_kind(item.item_type);
    let (title, subtitle) = format_item_titles(&item);
    let meta_line = item_meta_line(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());
    let backdrop_url = resolve_image_url(base_url, &item, widths.backdrop_px, HERO_BACKDROP_SLOTS);
    let poster_url = resolve_image_url(base_url, &item, widths.card_px, POSTER_CARD_SLOTS);
    let series_id = non_empty_trimmed(item.series_id.as_deref());
    let series_name = non_empty_trimmed(item.series_name.as_deref());

    let user_data = item.user_data.as_ref();
    let resume_position_ms = user_data
        .and_then(|u| u.playback_position_ticks)
        .map(presentation::ticks_to_ms)
        .unwrap_or(0);
    let is_played = user_data.is_some_and(|u| u.played);

    ItemDetail {
        id: item.id,
        title,
        subtitle,
        meta_line,
        overview,
        kind,
        backdrop_url,
        poster_url,
        series_id,
        series_name,
        primary_action_label: presentation::format_resume_action(resume_position_ms),
        can_start_over: resume_position_ms > 0,
        is_played,
        resume_position_ms,
    }
}

pub(super) fn map_playback_plan(
    base_url: &str,
    device_id: &str,
    auth_header: &str,
    item: &RawBaseItem,
    info: RawPlaybackInfoResponse,
) -> Result<PlaybackPlan, ButterfinError> {
    let source = info
        .media_sources
        .into_iter()
        .next()
        .ok_or_else(|| ButterfinError::Decode {
            reason: "no playable media source returned by server".into(),
        })?;

    let (stream_url, play_method, is_hls) = if source.supports_direct_play {
        (
            append_query(
                &format!("{base_url}/Videos/{}/stream", item.id),
                &[
                    ("Static", "true"),
                    ("MediaSourceId", source.id.as_str()),
                    ("DeviceId", device_id),
                ],
            ),
            PlayMethod::DirectPlay,
            false,
        )
    } else if let Some(transcoding_url) = source.transcoding_url.as_deref() {
        let full = resolve_server_relative_url(base_url, transcoding_url);
        let is_hls = full.contains(".m3u8");
        (full, PlayMethod::Transcode, is_hls)
    } else if source.supports_direct_stream {
        let ext = source.container.as_deref().unwrap_or("mkv");
        (
            append_query(
                &format!("{base_url}/Videos/{}/stream.{ext}", item.id),
                &[
                    ("MediaSourceId", source.id.as_str()),
                    ("DeviceId", device_id),
                ],
            ),
            PlayMethod::DirectPlay,
            false,
        )
    } else {
        return Err(ButterfinError::Decode {
            reason: "server returned neither direct play nor transcoding URL".into(),
        });
    };

    let external_subtitles = source
        .media_streams
        .into_iter()
        .filter(|s| s.stream_type == RawStreamType::Subtitle)
        .filter(|s| s.is_external || s.delivery_method == Some(RawDeliveryMethod::External))
        .filter_map(|s| {
            let delivery = s.delivery_url?;
            let mime = subtitle_mime_type(s.codec.as_deref(), &delivery)?;
            let url = resolve_server_relative_url(base_url, &delivery);
            Some(SubtitleTrack {
                index: s.index,
                title: s
                    .display_title
                    .or_else(|| s.language.clone())
                    .unwrap_or_else(|| format!("Subtitle {}", s.index)),
                language: s.language,
                mime_type: mime.into(),
                url,
                is_default: s.is_default,
            })
        })
        .collect();

    let (title, subtitle) = format_item_titles(item);
    let resume_position_ms = item
        .user_data
        .as_ref()
        .and_then(|u| u.playback_position_ticks)
        .map(presentation::ticks_to_ms)
        .unwrap_or(0);
    let duration_ms = source
        .run_time_ticks
        .or(item.run_time_ticks)
        .map(presentation::ticks_to_ms);

    Ok(PlaybackPlan {
        item_id: item.id.clone(),
        media_source_id: source.id,
        play_session_id: info.play_session_id,
        title,
        subtitle,
        stream_url,
        auth_header: auth_header.to_string(),
        play_method,
        method_label: presentation::play_method_label(play_method),
        is_hls,
        resume_position_ms,
        duration_ms,
        external_subtitles,
    })
}

fn item_meta_line(item: &RawBaseItem) -> Option<String> {
    presentation::format_meta_line(
        item.production_year,
        presentation::format_duration_minutes(item.run_time_ticks),
        item.community_rating,
        item.official_rating.as_deref(),
    )
}

fn map_season_summary(item: &RawBaseItem) -> SeasonSummary {
    SeasonSummary {
        id: item.id.clone(),
        name: item.name.clone(),
        index_number: item.index_number,
        episode_count: item.child_count.or(item.recursive_item_count),
    }
}

fn map_media_kind(item_type: RawItemType) -> MediaKind {
    match item_type {
        RawItemType::Movie => MediaKind::Movie,
        RawItemType::Series => MediaKind::Series,
        RawItemType::Episode => MediaKind::Episode,
        RawItemType::Other => MediaKind::Other,
    }
}

fn non_empty_trimmed(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn resolve_server_relative_url(base_url: &str, path: &str) -> String {
    if path.starts_with("http://") || path.starts_with("https://") {
        path.to_string()
    } else {
        let sep = if path.starts_with('/') { "" } else { "/" };
        format!("{base_url}{sep}{path}")
    }
}

fn subtitle_mime_type(codec: Option<&str>, url: &str) -> Option<&'static str> {
    let c = codec.unwrap_or("").to_ascii_lowercase();
    if c.contains("vtt") || url.contains(".vtt") {
        Some("text/vtt")
    } else if c.contains("srt") || c.contains("subrip") || url.contains(".srt") {
        Some("application/x-subrip")
    } else if c.contains("ttml") || url.contains(".ttml") {
        Some("application/ttml+xml")
    } else {
        None
    }
}

fn format_item_titles(item: &RawBaseItem) -> (String, Option<String>) {
    if item.item_type == RawItemType::Episode {
        let show = item
            .series_name
            .clone()
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| item.name.clone());
        let ep_code = item.index_number.is_some().then(|| {
            presentation::format_episode_label(item.parent_index_number, item.index_number)
        });
        let sub = match (ep_code, item.name.is_empty()) {
            (Some(code), false) => Some(format!("{code} · {}", item.name)),
            (Some(code), true) => Some(code),
            (None, false) if show != item.name => Some(item.name.clone()),
            (None, _) => None,
        };
        (show, sub)
    } else {
        (item.name.clone(), item.production_year.map(|y| y.to_string()))
    }
}

fn image_url(base_url: &str, item_id: &str, path: &str, width: u32, tag: &str) -> String {
    let width = width.to_string();
    append_query(
        &format!("{base_url}/Items/{item_id}/Images/{path}"),
        &[("maxWidth", width.as_str()), ("quality", "90"), ("tag", tag)],
    )
}

fn resolve_image_url(
    base_url: &str,
    item: &RawBaseItem,
    width: u32,
    slots: &[ImageSlot],
) -> Option<String> {
    slots.iter().find_map(|&slot| {
        let (id, path, tag) = match slot {
            ImageSlot::Backdrop => (
                item.id.as_str(),
                "Backdrop/0",
                item.backdrop_image_tags.first()?.as_str(),
            ),
            ImageSlot::Thumb => (
                item.id.as_str(),
                "Thumb",
                item.image_tags.get("Thumb")?.as_str(),
            ),
            ImageSlot::Primary => (
                item.id.as_str(),
                "Primary",
                item.image_tags.get("Primary")?.as_str(),
            ),
            ImageSlot::EpisodePrimary => {
                if item.item_type != RawItemType::Episode {
                    return None;
                }
                (
                    item.id.as_str(),
                    "Primary",
                    item.image_tags.get("Primary")?.as_str(),
                )
            }
            ImageSlot::ParentBackdrop => (
                item.parent_backdrop_item_id.as_deref()?,
                "Backdrop/0",
                item.parent_backdrop_image_tags.first()?.as_str(),
            ),
            ImageSlot::ParentThumb => (
                item.parent_thumb_item_id.as_deref()?,
                "Thumb",
                item.parent_thumb_image_tag.as_deref()?,
            ),
            ImageSlot::SeriesPrimary => (
                item.series_id.as_deref()?,
                "Primary",
                item.series_primary_image_tag.as_deref()?,
            ),
        };
        Some(image_url(base_url, id, path, width, tag))
    })
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;
    use crate::domain::{CardClickAction, DisplayProfile};
    use crate::jellyfin::dto::{RawItemsResponse, decode};

    #[test]
    fn maps_jellyfin_public_info_json() {
        let json = json!({
            "ServerName": "Home Jellyfin",
            "Version": "10.11.0",
            "ProductName": "Jellyfin Server",
            "Id": "abc123",
            "StartupWizardCompleted": true
        })
        .to_string();

        let info = map_server_info(decode(&json).unwrap());
        assert_eq!(info.server_name, "Home Jellyfin");
        assert_eq!(info.version, "10.11.0");
        assert!(info.startup_wizard_completed);
    }

    #[test]
    fn maps_library_summary_collection_types() {
        let json = json!({
            "Items": [
                { "Id": "l1", "Name": "Movies", "CollectionType": "movies" },
                { "Id": "l2", "Name": "TV", "CollectionType": "tvshows" },
                { "Id": "l3", "Name": "Clips", "CollectionType": "homevideos" },
                { "Id": "l4", "Name": "Audio", "CollectionType": "music" },
                { "Id": "l5", "Name": "Mixed" }
            ]
        })
        .to_string();

        let items = decode::<RawItemsResponse>(&json).unwrap().items;
        let kinds: Vec<LibraryKind> = items.iter().map(|i| map_library_summary(i).kind).collect();
        assert_eq!(
            kinds,
            vec![
                LibraryKind::Movies,
                LibraryKind::TvShows,
                LibraryKind::Other,
                LibraryKind::Other,
                LibraryKind::Other,
            ]
        );
    }

    #[test]
    fn maps_episode_card_with_parent_backdrop_hero_url_and_progress() {
        let json = json!({
            "Items": [{
                "Id": "ep-1",
                "Name": "Ozymandias",
                "Type": "Episode",
                "SeriesName": "Breaking Bad",
                "SeriesId": "series-1",
                "ParentIndexNumber": 5,
                "IndexNumber": 14,
                "Overview": "Everyone copes with radically changed circumstances.",
                "CommunityRating": 9.9,
                "OfficialRating": "TV-MA",
                "RunTimeTicks": 28_800_000_000_u64,
                "ParentBackdropItemId": "series-1",
                "ParentBackdropImageTags": ["bdtag"],
                "UserData": {
                    "PlaybackPositionTicks": 14_400_000_000_u64
                }
            }]
        })
        .to_string();

        let items = decode::<RawItemsResponse>(&json).unwrap().items;
        let card = map_card(
            "https://jf.local",
            items.into_iter().next().unwrap(),
            CardAspect::Backdrop,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(card.title, "Breaking Bad");
        assert_eq!(card.subtitle.as_deref(), Some("S5 E14 · Ozymandias"));
        assert_eq!(card.meta_line.as_deref(), Some("48m · ★ 9.9 · TV-MA"));
        assert_eq!(card.badge.as_deref(), Some("24m left"));
        assert_eq!(card.kind, MediaKind::Episode);
        assert_eq!(card.click_action, CardClickAction::Play);
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Backdrop/0?maxWidth=480&quality=90&tag=bdtag"
            )
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Backdrop/0?maxWidth=1280&quality=90&tag=bdtag"
            )
        );
        assert_eq!(card.progress_fraction, Some(0.5));
    }

    #[test]
    fn maps_latest_array_movie_with_poster_and_hero_backdrop() {
        let json = json!([{
            "Id": "mov-1",
            "Name": "Dune",
            "Type": "Movie",
            "ProductionYear": 2021,
            "RunTimeTicks": 93_000_000_000_u64,
            "CommunityRating": 8.0,
            "OfficialRating": "PG-13",
            "Overview": "A mythic and emotionally charged hero's journey.",
            "ImageTags": { "Primary": "ptag" },
            "BackdropImageTags": ["btag"]
        }])
        .to_string();

        let items: Vec<RawBaseItem> = decode(&json).unwrap();
        let card = map_card(
            "https://jf.local",
            items.into_iter().next().unwrap(),
            CardAspect::Poster,
            DisplayProfile::Mobile.image_widths(),
        );
        assert_eq!(card.title, "Dune");
        assert_eq!(card.subtitle.as_deref(), Some("2021"));
        assert_eq!(
            card.meta_line.as_deref(),
            Some("2021 · 2h 35m · ★ 8.0 · PG-13")
        );
        assert_eq!(card.click_action, CardClickAction::Play);
        assert_eq!(
            card.image_url.as_deref(),
            Some("https://jf.local/Items/mov-1/Images/Primary?maxWidth=360&quality=90&tag=ptag")
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-1/Images/Backdrop/0?maxWidth=960&quality=90&tag=btag"
            )
        );
    }

    #[test]
    fn maps_series_overview_picking_first_unplayed_regular_season() {
        let series_json = json!({
            "Id": "ser-1",
            "Name": "Andor",
            "Type": "Series",
            "ProductionYear": 2022,
            "CommunityRating": 8.4,
            "OfficialRating": "TV-14",
            "Overview": "A rebellion begins.",
            "BackdropImageTags": ["sbd"]
        })
        .to_string();
        let series: RawBaseItem = decode(&series_json).unwrap();

        let seasons_json = json!({
            "Items": [
                {
                    "Id": "s0",
                    "Name": "Specials",
                    "Type": "Season",
                    "IndexNumber": 0,
                    "ChildCount": 2,
                    "UserData": { "Played": false, "UnplayedItemCount": 2 }
                },
                {
                    "Id": "s1",
                    "Name": "Season 1",
                    "Type": "Season",
                    "IndexNumber": 1,
                    "ChildCount": 12,
                    "UserData": { "Played": true, "UnplayedItemCount": 0 }
                },
                {
                    "Id": "s2",
                    "Name": "Season 2",
                    "Type": "Season",
                    "IndexNumber": 2,
                    "ChildCount": 12,
                    "UserData": { "Played": false, "UnplayedItemCount": 12 }
                }
            ]
        })
        .to_string();
        let seasons = decode::<RawItemsResponse>(&seasons_json).unwrap().items;

        let selected = select_default_season_id(&seasons);
        assert_eq!(selected.as_deref(), Some("s2"));

        let episodes_json = json!({
            "Items": [{
                "Id": "ep-201",
                "Name": "One Year Later",
                "Type": "Episode",
                "ParentIndexNumber": 2,
                "IndexNumber": 1,
                "RunTimeTicks": 30_000_000_000_u64,
                "Overview": "Cassian steals a prototype.",
                "ImageTags": { "Primary": "epstill" },
                "UserData": { "Played": false, "PlaybackPositionTicks": 6_000_000_000_u64 }
            }]
        })
        .to_string();
        let episodes = decode::<RawItemsResponse>(&episodes_json).unwrap().items;

        let overview = map_series_overview(
            "https://jf.local",
            series,
            seasons,
            selected,
            episodes,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(overview.title, "Andor");
        assert_eq!(overview.meta_line.as_deref(), Some("2022 · ★ 8.4 · TV-14"));
        assert_eq!(
            overview.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-1/Images/Backdrop/0?maxWidth=1280&quality=90&tag=sbd"
            )
        );
        assert_eq!(overview.seasons.len(), 3);
        assert_eq!(overview.seasons[2].episode_count, Some(12));
        assert_eq!(overview.selected_season_id.as_deref(), Some("s2"));
        assert_eq!(overview.episodes.len(), 1);
        assert_eq!(overview.episodes[0].episode_label, "S2 E1");
        assert_eq!(overview.episodes[0].progress_fraction, Some(0.2));
        assert!(!overview.episodes[0].is_played);
        assert_eq!(
            overview.episodes[0].image_url.as_deref(),
            Some(
                "https://jf.local/Items/ep-201/Images/Primary?maxWidth=480&quality=90&tag=epstill"
            )
        );
    }

    #[test]
    fn maps_series_card_with_open_series_action_and_unwatched_badge() {
        let item_json = json!({
            "Id": "ser-7",
            "Name": "Severance",
            "Type": "Series",
            "ProductionYear": 2022,
            "CommunityRating": 8.7,
            "ImageTags": { "Primary": "sp7" },
            "BackdropImageTags": ["sb7"],
            "UserData": { "UnplayedItemCount": 9 }
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let card = map_card(
            "https://jf.local",
            item,
            CardAspect::Poster,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(card.kind, MediaKind::Series);
        assert_eq!(card.click_action, CardClickAction::OpenSeries);
        assert_eq!(card.badge.as_deref(), Some("9 unwatched"));
        assert_eq!(
            card.image_url.as_deref(),
            Some("https://jf.local/Items/ser-7/Images/Primary?maxWidth=480&quality=90&tag=sp7")
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-7/Images/Backdrop/0?maxWidth=1280&quality=90&tag=sb7"
            )
        );
    }

    #[test]
    fn default_season_falls_back_to_season_one_when_all_played() {
        let seasons_json = json!({
            "Items": [
                { "Id": "s0", "Name": "Specials", "Type": "Season", "IndexNumber": 0, "UserData": { "Played": true } },
                { "Id": "s1", "Name": "Season 1", "Type": "Season", "IndexNumber": 1, "UserData": { "Played": true } },
                { "Id": "s2", "Name": "Season 2", "Type": "Season", "IndexNumber": 2, "UserData": { "Played": true } }
            ]
        })
        .to_string();
        let seasons = decode::<RawItemsResponse>(&seasons_json).unwrap().items;

        assert_eq!(select_default_season_id(&seasons).as_deref(), Some("s1"));
    }

    #[test]
    fn maps_item_detail_with_resume_and_start_over_actions() {
        let item_json = json!({
            "Id": "mov-42",
            "Name": "Blade Runner 2049",
            "Type": "Movie",
            "ProductionYear": 2017,
            "RunTimeTicks": 98_400_000_000_u64,
            "CommunityRating": 8.0,
            "OfficialRating": "R",
            "Overview": "Officer K unearths a long-buried secret.",
            "ImageTags": { "Primary": "p42" },
            "BackdropImageTags": ["b42"],
            "UserData": { "PlaybackPositionTicks": 12_000_000_000_u64, "Played": false }
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let detail = map_item_detail("https://jf.local", item, DisplayProfile::Tv.image_widths());
        assert_eq!(detail.title, "Blade Runner 2049");
        assert_eq!(
            detail.meta_line.as_deref(),
            Some("2017 · 2h 44m · ★ 8.0 · R")
        );
        assert_eq!(detail.resume_position_ms, 1_200_000);
        assert_eq!(detail.primary_action_label, "Resume 20:00");
        assert!(detail.can_start_over);
        assert!(!detail.is_played);
        assert_eq!(
            detail.poster_url.as_deref(),
            Some("https://jf.local/Items/mov-42/Images/Primary?maxWidth=480&quality=90&tag=p42")
        );
        assert_eq!(
            detail.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-42/Images/Backdrop/0?maxWidth=1280&quality=90&tag=b42"
            )
        );
    }

    #[test]
    fn resolves_direct_play_plan_with_resume_and_external_subtitles() {
        let item_json = json!({
            "Id": "mov-42",
            "Name": "Blade Runner 2049",
            "Type": "Movie",
            "ProductionYear": 2017,
            "RunTimeTicks": 98_000_000_000_u64,
            "UserData": { "PlaybackPositionTicks": 1_200_000_000_u64 }
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let playback_json = json!({
            "PlaySessionId": "sess-99",
            "MediaSources": [{
                "Id": "src-42",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "SupportsDirectStream": true,
                "MediaStreams": [
                    {
                        "Index": 2,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "DisplayTitle": "English",
                        "IsDefault": true,
                        "IsExternal": true,
                        "DeliveryMethod": "External",
                        "DeliveryUrl": "/Videos/mov-42/src-42/Subtitles/2/0/Stream.srt"
                    }
                ]
            }]
        })
        .to_string();
        let playback_info = decode(&playback_json).unwrap();

        let plan = map_playback_plan(
            "https://jf.local",
            "dev-1",
            "MediaBrowser ...",
            &item,
            playback_info,
        )
        .unwrap();
        assert_eq!(plan.play_method, PlayMethod::DirectPlay);
        assert_eq!(plan.method_label, "Direct Play");
        assert!(!plan.is_hls);
        assert_eq!(
            plan.stream_url,
            "https://jf.local/Videos/mov-42/stream?Static=true&MediaSourceId=src-42&DeviceId=dev-1"
        );
        assert_eq!(plan.resume_position_ms, 120_000);
        assert_eq!(plan.duration_ms, Some(9_800_000));
        assert_eq!(plan.external_subtitles.len(), 1);
        assert_eq!(plan.external_subtitles[0].mime_type, "application/x-subrip");
        assert_eq!(
            plan.external_subtitles[0].url,
            "https://jf.local/Videos/mov-42/src-42/Subtitles/2/0/Stream.srt"
        );
    }

    #[test]
    fn falls_back_to_hls_transcoding_url_when_direct_play_unsupported() {
        let item_json = json!({
            "Id": "ep-9",
            "Name": "Pilot",
            "Type": "Episode",
            "SeriesName": "Severance",
            "ParentIndexNumber": 1,
            "IndexNumber": 1
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let playback_json = json!({
            "PlaySessionId": "sess-100",
            "MediaSources": [{
                "Id": "src-9",
                "SupportsDirectPlay": false,
                "TranscodingUrl": "/videos/ep-9/master.m3u8?MediaSourceId=src-9&PlaySessionId=sess-100"
            }]
        })
        .to_string();
        let playback_info = decode(&playback_json).unwrap();

        let plan = map_playback_plan(
            "https://jf.local",
            "dev-1",
            "MediaBrowser ...",
            &item,
            playback_info,
        )
        .unwrap();
        assert_eq!(plan.play_method, PlayMethod::Transcode);
        assert_eq!(plan.method_label, "Transcode (HLS)");
        assert!(plan.is_hls);
        assert_eq!(plan.title, "Severance");
        assert_eq!(plan.subtitle.as_deref(), Some("S1 E1 · Pilot"));
        assert_eq!(
            plan.stream_url,
            "https://jf.local/videos/ep-9/master.m3u8?MediaSourceId=src-9&PlaySessionId=sess-100"
        );
    }
}
