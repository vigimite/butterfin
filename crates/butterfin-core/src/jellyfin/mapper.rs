use std::cmp::{Ordering, Reverse};
use std::collections::{HashMap, HashSet};

use crate::domain::presentation;
use crate::domain::{
    AdjacentEpisode, AudioChannelLayout, AudioCodec, AudioCodecPreference, AudioTrack,
    ButterfinError, CardAspect, CardBadge, CriticRating, DownloadCompatibilityWarning,
    DownloadQuality, EpisodeItem, FavoritesFeed, HdrCapabilities, IdleBackdropItem, ImageWidths,
    ItemDetail, ItemMetadata, ItemSubtitle, LanguageOption, LanguagePreferences,
    LibraryFilterOptions, LibraryKind, LibraryScanStatus, LibrarySummary, MediaBadges, MediaCard,
    MediaKind, MediaSegment, MediaSegmentKind, MediaStreamInfo, MediaVersionOption,
    OfflineItemSnapshot, PersonCredit, PlaybackChapter, PlaybackMode, PlaybackPlan, PublicUser,
    QuickConnectSession, RemoteNowPlaying, RemoteSession, RemoteSubtitleResult, SeasonSummary,
    SeriesDownloadCandidate, SeriesOverview, ServerDownloadPlan, ServerInfo, ServerItemUserData,
    SubtitleCodec, SubtitleDelivery, SubtitleMode, SubtitleSelection, SubtitleTrack,
    TrickplayTrack, VideoCodec, VideoCodecPreference, VideoResolutionTier, normalize_language_code,
    parse_remote_subtitle_id, parse_rfc3339_utc_ms, subtitle_file_extension,
};

use super::client::append_query;
use super::dto::{
    RawBaseItem, RawChapterInfo, RawCollectionType, RawCulture, RawDeliveryMethod, RawItemType,
    RawMediaSegment, RawMediaSegmentType, RawMediaSource, RawMediaStream, RawPerson,
    RawPlaybackInfoResponse, RawPublicServerInfo, RawPublicUser, RawQueryFilters,
    RawQuickConnectResult, RawRemoteSubtitleInfo, RawScheduledTask, RawScheduledTaskState,
    RawSessionInfo, RawStreamType, RawTrickplayInfo, RawTrickplayMap, RawUserProfile, decode,
};

const MAX_DETAIL_GENRES: usize = 5;
const MAX_DETAIL_CREW: usize = 5;
const MAX_DETAIL_ACTORS: usize = 12;
const PERSON_IMAGE_WIDTH_PX: u32 = 240;
const USER_AVATAR_WIDTH_PX: u32 = 240;
const CHAPTER_IMAGE_WIDTH_PX: u32 = 320;
const LOGO_IMAGE_WIDTH_PX: u32 = 600;
const DEFAULT_IMAGE_QUALITY: &str = "85";
const LOGO_IMAGE_QUALITY: &str = "90";
const TRICKPLAY_TARGET_WIDTH: u32 = 320;
const MAX_TRICKPLAY_TILES: u32 = 2048;
const REFRESH_LIBRARY_TASK_KEY: &str = "RefreshLibrary";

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

const EPISODE_POSTER_SLOTS: &[ImageSlot] = &[
    ImageSlot::SeriesPrimary,
    ImageSlot::Primary,
    ImageSlot::ParentBackdrop,
    ImageSlot::Backdrop,
    ImageSlot::Thumb,
];

fn poster_slots(item_type: RawItemType) -> &'static [ImageSlot] {
    match item_type {
        RawItemType::Episode => EPISODE_POSTER_SLOTS,
        RawItemType::Movie
        | RawItemType::Series
        | RawItemType::Season
        | RawItemType::BoxSet
        | RawItemType::Other => POSTER_CARD_SLOTS,
    }
}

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

const PLAYBACK_EPISODE_ARTWORK_SLOTS: &[ImageSlot] = &[
    ImageSlot::Primary,
    ImageSlot::SeriesPrimary,
    ImageSlot::Thumb,
    ImageSlot::Backdrop,
    ImageSlot::ParentThumb,
    ImageSlot::ParentBackdrop,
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

#[derive(Debug, Clone, PartialEq, Eq)]
pub(super) struct ParsedUserProfile {
    pub(super) is_administrator: bool,
    pub(super) language_preferences: LanguagePreferences,
}

pub(super) fn parse_user_profile(body: &str) -> Result<ParsedUserProfile, ButterfinError> {
    let user: RawUserProfile = decode(body)?;
    let is_administrator = user
        .policy
        .and_then(|policy| policy.is_administrator)
        .unwrap_or(false);
    let language_preferences = match user.configuration {
        None => LanguagePreferences::default(),
        Some(cfg) => {
            let audio_language = if cfg.play_default_audio_track == Some(true) {
                None
            } else {
                non_empty_trimmed(cfg.audio_language_preference.as_deref())
                    .map(|code| code.to_ascii_lowercase())
            };
            let subtitle_language = non_empty_trimmed(cfg.subtitle_language_preference.as_deref())
                .map(|code| code.to_ascii_lowercase());
            let subtitle_mode = cfg
                .subtitle_mode
                .as_deref()
                .map(SubtitleMode::from_jellyfin_str)
                .unwrap_or_default();
            LanguagePreferences {
                audio_language,
                subtitle_language,
                subtitle_mode,
                remember_audio_selections: cfg.remember_audio_selections.unwrap_or(true),
                remember_subtitle_selections: cfg.remember_subtitle_selections.unwrap_or(true),
            }
        }
    };
    Ok(ParsedUserProfile {
        is_administrator,
        language_preferences,
    })
}

#[cfg(test)]
pub(super) fn parse_user_is_administrator(body: &str) -> Result<bool, ButterfinError> {
    Ok(parse_user_profile(body)?.is_administrator)
}

pub(super) fn map_library_scan_status(tasks: Vec<RawScheduledTask>) -> LibraryScanStatus {
    let Some(task) = tasks
        .into_iter()
        .find(|task| task.key.as_deref() == Some(REFRESH_LIBRARY_TASK_KEY))
    else {
        return LibraryScanStatus::default();
    };

    let is_running = match task.state {
        Some(RawScheduledTaskState::Running) => true,
        Some(
            RawScheduledTaskState::Idle
            | RawScheduledTaskState::Cancelling
            | RawScheduledTaskState::Other,
        )
        | None => false,
    };

    let progress_percent = if is_running {
        task.current_progress_percentage
            .filter(|value| value.is_finite())
            .map(|value| value.clamp(0.0, 100.0))
    } else {
        None
    };

    LibraryScanStatus {
        is_running,
        progress_percent,
    }
}

pub(super) fn map_remote_sessions(
    base_url: &str,
    own_device_id: &str,
    raw_sessions: Vec<RawSessionInfo>,
    widths: ImageWidths,
) -> Vec<RemoteSession> {
    let own = own_device_id.trim();
    let mut by_device: HashMap<String, (Option<String>, RemoteSession)> = HashMap::new();
    for raw in raw_sessions {
        let (Some(session_id), Some(device_id)) = (
            non_empty_trimmed(Some(raw.id.as_str())),
            non_empty_trimmed(Some(raw.device_id.as_str())),
        ) else {
            continue;
        };
        if device_id == own || !raw.supports_remote_control {
            continue;
        }
        let client_name = non_empty_trimmed(Some(raw.client.as_str())).unwrap_or_default();
        let device_name = non_empty_trimmed(Some(raw.device_name.as_str()))
            .or_else(|| (!client_name.is_empty()).then(|| client_name.clone()))
            .unwrap_or_else(|| device_id.clone());
        let has_command = |expected: &str| {
            raw.supported_commands
                .iter()
                .chain(
                    raw.capabilities
                        .as_ref()
                        .into_iter()
                        .flat_map(|caps| caps.supported_commands.iter()),
                )
                .any(|cmd| cmd.trim().eq_ignore_ascii_case(expected))
        };
        let supports_audio_stream_selection = has_command("SetAudioStreamIndex");
        let supports_subtitle_stream_selection = has_command("SetSubtitleStreamIndex");
        let activity = non_empty_trimmed(raw.last_activity_date.as_deref());
        let now_playing = raw.now_playing_item.and_then(|mut item| {
            let item_id = non_empty_trimmed(Some(item.id.as_str()))?;
            let is_episode = item.item_type == RawItemType::Episode;
            let (title, subtitle) = map_item_titles(&item);
            let ps = raw.play_state.as_ref();
            let active_source_id = ps
                .and_then(|s| s.media_source_id.as_deref())
                .and_then(|s| non_empty_trimmed(Some(s)));
            let matched_source = active_source_id
                .as_deref()
                .and_then(|sid| item.media_sources.iter_mut().find(|src| src.id == sid));
            let matched_source_duration = matched_source
                .as_ref()
                .and_then(|src| src.run_time_ticks)
                .filter(|&t| t > 0);
            let matched_source_streams = matched_source
                .filter(|src| !src.media_streams.is_empty())
                .map(|src| std::mem::take(&mut src.media_streams));
            let raw_streams = matched_source_streams
                .or_else(|| {
                    (!item.media_streams.is_empty())
                        .then(|| std::mem::take(&mut item.media_streams))
                })
                .or_else(|| {
                    item.media_sources
                        .iter_mut()
                        .find(|src| !src.media_streams.is_empty())
                        .map(|src| std::mem::take(&mut src.media_streams))
                })
                .unwrap_or_default();
            let mut audio_tracks = Vec::new();
            let mut subtitle_tracks = Vec::new();
            for stream in raw_streams {
                match stream.stream_type {
                    RawStreamType::Audio => audio_tracks.push(map_audio_track(&stream)),
                    RawStreamType::Subtitle => {
                        subtitle_tracks.push(map_subtitle_track(base_url, &stream));
                    }
                    RawStreamType::Video | RawStreamType::Other => {}
                }
            }
            let selected_audio_index = ps
                .and_then(|s| s.audio_stream_index)
                .and_then(|idx| u32::try_from(idx).ok());
            let selected_subtitle = ps
                .and_then(|s| s.subtitle_stream_index)
                .and_then(|idx| u32::try_from(idx).ok())
                .map_or(SubtitleSelection::Off, |index| SubtitleSelection::Track {
                    index,
                });
            let position_ms = ps
                .and_then(|s| s.position_ticks)
                .and_then(|t| u64::try_from(t).ok())
                .map_or(0, presentation::ticks_to_ms);
            let duration_ms = matched_source_duration
                .or_else(|| item.run_time_ticks.filter(|&t| t > 0))
                .map(presentation::ticks_to_ms);
            let artwork_slots = poster_slots(item.item_type);
            Some(RemoteNowPlaying {
                item_id,
                title,
                subtitle,
                is_episode,
                position_ms,
                duration_ms,
                is_paused: ps.is_some_and(|s| s.is_paused),
                image_url: resolve_image_url(base_url, &item, widths.poster_px, artwork_slots),
                audio_tracks,
                subtitle_tracks,
                selected_audio_index,
                selected_subtitle,
            })
        });
        let candidate = RemoteSession {
            session_id,
            device_id: device_id.clone(),
            device_name,
            client_name,
            user_name: non_empty_trimmed(raw.user_name.as_deref()),
            supports_audio_stream_selection,
            supports_subtitle_stream_selection,
            now_playing,
        };
        let should_replace = by_device
            .get(&device_id)
            .is_none_or(|(existing_act, existing)| {
                (candidate.now_playing.is_some(), activity.as_deref())
                    > (existing.now_playing.is_some(), existing_act.as_deref())
            });
        if should_replace {
            by_device.insert(device_id, (activity, candidate));
        }
    }
    let mut sessions: Vec<RemoteSession> = by_device.into_values().map(|(_, s)| s).collect();
    sessions.sort_by(|a, b| {
        super::cmp_ascii_case_insensitive(&a.device_name, &b.device_name)
            .then_with(|| super::cmp_ascii_case_insensitive(&a.client_name, &b.client_name))
            .then_with(|| a.device_id.cmp(&b.device_id))
    });
    sessions
}

pub(super) fn map_public_users(base_url: &str, raw_users: Vec<RawPublicUser>) -> Vec<PublicUser> {
    let mut seen_ids = HashSet::new();
    raw_users
        .into_iter()
        .filter_map(|raw| {
            let id = non_empty_trimmed(Some(raw.id.as_str()))?;
            let name = non_empty_trimmed(Some(raw.name.as_str()))?;
            if !seen_ids.insert(id.clone()) {
                return None;
            }
            let avatar_url =
                optional_user_avatar_url(base_url, &id, raw.primary_image_tag.as_deref());
            Some(PublicUser {
                id,
                name,
                avatar_url,
            })
        })
        .collect()
}

pub(super) fn map_quick_connect_session(
    raw: RawQuickConnectResult,
) -> Result<QuickConnectSession, ButterfinError> {
    let secret =
        non_empty_trimmed(Some(raw.secret.as_str())).ok_or_else(|| ButterfinError::Decode {
            reason: "quick connect response missing secret".into(),
        })?;
    let code =
        non_empty_trimmed(Some(raw.code.as_str())).ok_or_else(|| ButterfinError::Decode {
            reason: "quick connect response missing code".into(),
        })?;
    Ok(QuickConnectSession { secret, code })
}
#[cfg(test)]
pub(super) fn parse_user_language_preferences(
    body: &str,
) -> Result<LanguagePreferences, ButterfinError> {
    Ok(parse_user_profile(body)?.language_preferences)
}

pub(super) fn patch_user_configuration(
    body: &str,
    prefs: &LanguagePreferences,
) -> Result<(serde_json::Value, LanguagePreferences), ButterfinError> {
    let mut root: serde_json::Value = super::dto::decode(body)?;
    let config_value = root
        .as_object_mut()
        .and_then(|obj| obj.remove("Configuration"))
        .ok_or_else(|| ButterfinError::Decode {
            reason: "user Configuration missing from server response".into(),
        })?;
    let serde_json::Value::Object(mut config) = config_value else {
        return Err(ButterfinError::Decode {
            reason: "user Configuration must be a JSON object".into(),
        });
    };

    let normalized = prefs.normalized();
    config.insert(
        "AudioLanguagePreference".into(),
        normalized
            .audio_language
            .clone()
            .map(serde_json::Value::String)
            .unwrap_or(serde_json::Value::Null),
    );
    config.insert(
        "PlayDefaultAudioTrack".into(),
        serde_json::Value::Bool(normalized.audio_language.is_none()),
    );
    config.insert(
        "SubtitleLanguagePreference".into(),
        normalized
            .subtitle_language
            .clone()
            .map(serde_json::Value::String)
            .unwrap_or(serde_json::Value::Null),
    );
    config.insert(
        "SubtitleMode".into(),
        serde_json::Value::String(normalized.subtitle_mode.as_jellyfin_str().to_string()),
    );
    config.insert(
        "RememberAudioSelections".into(),
        serde_json::Value::Bool(normalized.remember_audio_selections),
    );
    config.insert(
        "RememberSubtitleSelections".into(),
        serde_json::Value::Bool(normalized.remember_subtitle_selections),
    );

    Ok((serde_json::Value::Object(config), normalized))
}

pub(super) fn map_language_options(raw_cultures: Vec<RawCulture>) -> Vec<LanguageOption> {
    let mut seen_codes = HashSet::new();
    let mut options: Vec<LanguageOption> = raw_cultures
        .into_iter()
        .filter_map(|culture| {
            let code = non_empty_trimmed(culture.three_letter_iso_language_name.as_deref())
                .or_else(|| {
                    culture
                        .three_letter_iso_language_names
                        .iter()
                        .find_map(|c| non_empty_trimmed(Some(c.as_str())))
                })?
                .to_ascii_lowercase();
            let display_name = non_empty_trimmed(culture.display_name.as_deref())
                .or_else(|| non_empty_trimmed(culture.name.as_deref()))?;
            seen_codes
                .insert(code.clone())
                .then_some(LanguageOption { code, display_name })
        })
        .collect();

    options.sort_by(|a, b| {
        super::cmp_ascii_case_insensitive(&a.display_name, &b.display_name)
            .then_with(|| a.display_name.cmp(&b.display_name))
            .then_with(|| a.code.cmp(&b.code))
    });
    options
}

pub(super) fn map_library_summary(raw: &RawBaseItem) -> LibrarySummary {
    let kind = match raw.collection_type {
        Some(RawCollectionType::Movies) => LibraryKind::Movies,
        Some(RawCollectionType::TvShows) => LibraryKind::TvShows,
        Some(RawCollectionType::BoxSets) => LibraryKind::Collections,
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

pub(super) fn map_library_filter_options(raw: RawQueryFilters) -> LibraryFilterOptions {
    let genres = clean_filter_strings(raw.genres.unwrap_or_default(), true);
    let official_ratings = clean_filter_strings(raw.official_ratings.unwrap_or_default(), false);
    let tags = clean_filter_strings(raw.tags.unwrap_or_default(), true);
    let mut years: Vec<u32> = raw
        .years
        .unwrap_or_default()
        .into_iter()
        .filter_map(|year| u32::try_from(year).ok().filter(|&v| v > 0))
        .collect();
    years.sort_by(|a, b| b.cmp(a));
    years.dedup();

    LibraryFilterOptions {
        genres,
        years,
        official_ratings,
        tags,
    }
}

fn clean_filter_strings(items: Vec<String>, sort_case_insensitive: bool) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut cleaned: Vec<String> = items
        .into_iter()
        .filter_map(|item| {
            let trimmed = item.trim();
            if trimmed.is_empty() {
                return None;
            }
            let owned = trimmed.to_string();
            seen.insert(owned.clone()).then_some(owned)
        })
        .collect();
    if sort_case_insensitive {
        cleaned.sort_by(|a, b| super::cmp_ascii_case_insensitive(a, b).then_with(|| a.cmp(b)));
    }
    cleaned
}

pub(super) fn map_card(
    base_url: &str,
    item: RawBaseItem,
    aspect: CardAspect,
    widths: ImageWidths,
) -> MediaCard {
    let kind = map_media_kind(item.item_type);
    let (title, subtitle) = map_item_titles(&item);
    let metadata = map_item_metadata(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());

    let user_data = item.user_data.as_ref();
    let position_ticks = user_data.and_then(|u| u.playback_position_ticks);
    let played_percentage = user_data.and_then(|u| u.played_percentage);

    let badge = presentation::remaining_minutes(position_ticks, item.run_time_ticks)
        .map(|minutes| CardBadge::RemainingMinutes { minutes })
        .or_else(|| match kind {
            MediaKind::Series | MediaKind::Season => user_data
                .and_then(|u| u.unplayed_item_count)
                .filter(|&count| count > 0)
                .map(|count| CardBadge::UnwatchedCount { count }),
            MediaKind::Movie | MediaKind::Episode | MediaKind::Collection | MediaKind::Other => {
                None
            }
        });

    let (card_slots, image_width) = match aspect {
        CardAspect::Backdrop => (BACKDROP_CARD_SLOTS, widths.card_px),
        CardAspect::Poster => (poster_slots(item.item_type), widths.poster_px),
    };
    let image_url = resolve_image_url(base_url, &item, image_width, card_slots);
    let backdrop_url = resolve_image_url(base_url, &item, widths.backdrop_px, HERO_BACKDROP_SLOTS);
    let series_id = non_empty_trimmed(item.series_id.as_deref());
    let series_name = non_empty_trimmed(item.series_name.as_deref());
    let progress_fraction =
        presentation::progress_fraction(played_percentage, position_ticks, item.run_time_ticks);
    let can_resume = position_ticks.is_some_and(|ticks| ticks > 0)
        || progress_fraction.is_some_and(|frac| frac > 0.0);
    let is_played = user_data.is_some_and(|u| u.played);
    let is_favorite = user_data.is_some_and(|u| u.is_favorite);

    MediaCard {
        id: item.id,
        title,
        subtitle,
        metadata,
        overview,
        badge,
        kind,
        aspect,
        click_action: presentation::click_action_for(kind),
        series_id,
        series_name,
        image_url,
        backdrop_url,
        progress_fraction,
        can_resume,
        is_played,
        is_favorite,
    }
}

pub(super) fn map_favorites_feed(
    base_url: &str,
    items: Vec<RawBaseItem>,
    widths: ImageWidths,
) -> FavoritesFeed {
    let mut feed = FavoritesFeed::default();
    for item in items {
        match item.item_type {
            RawItemType::Movie => {
                feed.movies
                    .push(map_card(base_url, item, CardAspect::Poster, widths));
            }
            RawItemType::Series => {
                feed.series
                    .push(map_card(base_url, item, CardAspect::Poster, widths));
            }
            RawItemType::Episode => {
                feed.episodes
                    .push(map_card(base_url, item, CardAspect::Backdrop, widths));
            }
            RawItemType::Season | RawItemType::BoxSet | RawItemType::Other => {}
        }
    }
    feed
}

pub(super) fn map_idle_backdrop(
    base_url: &str,
    item: RawBaseItem,
    widths: ImageWidths,
) -> Option<IdleBackdropItem> {
    let id = non_empty_trimmed(Some(item.id.as_str()))?;
    let (backdrop_idx, backdrop_tag) = item
        .backdrop_image_tags
        .iter()
        .enumerate()
        .find_map(|(idx, tag)| non_empty_trimmed(Some(tag.as_str())).map(|clean| (idx, clean)))?;
    let backdrop_path = format!("Backdrop/{backdrop_idx}");
    let backdrop_url = image_url(
        base_url,
        &id,
        &backdrop_path,
        widths.backdrop_px,
        &backdrop_tag,
    );
    let logo_url = item
        .image_tags
        .get("Logo")
        .and_then(|tag| non_empty_trimmed(Some(tag.as_str())))
        .map(|tag| {
            image_url_with_quality(
                base_url,
                &id,
                "Logo",
                LOGO_IMAGE_WIDTH_PX,
                LOGO_IMAGE_QUALITY,
                &tag,
            )
        });

    Some(IdleBackdropItem {
        id,
        title: item.name.trim().to_string(),
        year: item.production_year.filter(|&y| y > 0),
        backdrop_url,
        logo_url,
    })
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

fn candidate_series_target(
    seasons: &[RawBaseItem],
    episode: Option<&RawBaseItem>,
) -> Option<(String, String)> {
    let episode = episode?;
    let season_id = non_empty_trimmed(episode.season_id.as_deref())?;
    if !seasons.iter().any(|season| season.id == season_id) {
        return None;
    }
    let episode_id = non_empty_trimmed(Some(episode.id.as_str()))?;
    Some((season_id, episode_id))
}

pub(super) fn resolve_series_target(
    seasons: &[RawBaseItem],
    resumable: Option<&RawBaseItem>,
    next_up: Option<&RawBaseItem>,
    latest_played: Option<&RawBaseItem>,
) -> (Option<String>, Option<String>) {
    for candidate in [resumable, next_up, latest_played] {
        if let Some((season_id, episode_id)) = candidate_series_target(seasons, candidate) {
            return (Some(season_id), Some(episode_id));
        }
    }
    (select_default_season_id(seasons), None)
}

pub(super) fn resolve_focus_episode_id(
    episodes: &[RawBaseItem],
    preferred_episode_id: Option<&str>,
) -> Option<String> {
    if let Some(preferred) = preferred_episode_id
        && episodes.iter().any(|ep| ep.id == preferred)
    {
        return Some(preferred.to_string());
    }
    episodes
        .iter()
        .find(|ep| !ep.user_data.as_ref().is_some_and(|u| u.played))
        .or_else(|| episodes.first())
        .map(|ep| ep.id.clone())
}

pub(super) fn map_episode_item(
    base_url: &str,
    item: RawBaseItem,
    widths: ImageWidths,
) -> EpisodeItem {
    let metadata = map_item_metadata(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());
    let image_url = resolve_image_url(base_url, &item, widths.card_px, EPISODE_SLOTS);

    let user_data = item.user_data.as_ref();
    let position_ticks = user_data.and_then(|u| u.playback_position_ticks);
    let resume_position_ms = position_ticks.map(presentation::ticks_to_ms).unwrap_or(0);
    let remaining_minutes = presentation::remaining_minutes(position_ticks, item.run_time_ticks);
    let progress_fraction = presentation::progress_fraction(
        user_data.and_then(|u| u.played_percentage),
        position_ticks,
        item.run_time_ticks,
    );
    let can_resume = position_ticks.is_some_and(|ticks| ticks > 0)
        || progress_fraction.is_some_and(|frac| frac > 0.0);
    let is_played = user_data.is_some_and(|u| u.played);
    let is_favorite = user_data.is_some_and(|u| u.is_favorite);

    EpisodeItem {
        id: item.id,
        title: item.name,
        season_number: item.parent_index_number,
        episode_number: item.index_number,
        metadata,
        overview,
        image_url,
        progress_fraction,
        resume_position_ms,
        remaining_minutes,
        can_resume,
        is_played,
        is_favorite,
    }
}

pub(super) fn map_series_overview(
    base_url: &str,
    series: RawBaseItem,
    seasons: Vec<RawBaseItem>,
    selected_season_id: Option<String>,
    preferred_focus_episode_id: Option<String>,
    episodes: Vec<RawBaseItem>,
    widths: ImageWidths,
) -> SeriesOverview {
    let metadata = map_item_metadata(&series);
    let overview = non_empty_trimmed(series.overview.as_deref());
    let backdrop_url =
        resolve_image_url(base_url, &series, widths.backdrop_px, HERO_BACKDROP_SLOTS);
    let focus_episode_id =
        resolve_focus_episode_id(&episodes, preferred_focus_episode_id.as_deref());

    let seasons = seasons.iter().map(map_season_summary).collect();
    let episodes = episodes
        .into_iter()
        .map(|ep| map_episode_item(base_url, ep, widths))
        .collect();

    SeriesOverview {
        id: series.id,
        title: series.name,
        metadata,
        overview,
        backdrop_url,
        seasons,
        selected_season_id,
        focus_episode_id,
        episodes,
        saved_track_preference: None,
    }
}

pub(super) fn map_item_detail(
    base_url: &str,
    item: RawBaseItem,
    similar: Vec<MediaCard>,
    extras: Vec<MediaCard>,
    local_trailer_id: Option<String>,
    widths: ImageWidths,
) -> ItemDetail {
    let kind = map_media_kind(item.item_type);
    let (title, subtitle) = map_item_titles(&item);
    let metadata = map_item_metadata(&item);
    let overview = non_empty_trimmed(item.overview.as_deref());
    let tagline = item
        .taglines
        .iter()
        .find_map(|t| non_empty_trimmed(Some(t.as_str())));
    let genres = map_genres(&item.genres);
    let (directors, writers, cast) = map_credits(base_url, &item.people);
    let media_badges = item
        .media_sources
        .first()
        .map(map_media_badges)
        .unwrap_or_default();
    let media_versions = map_media_versions(&item.media_sources);
    let backdrop_url = resolve_image_url(base_url, &item, widths.backdrop_px, HERO_BACKDROP_SLOTS);
    let poster_url = resolve_image_url(
        base_url,
        &item,
        widths.poster_px,
        poster_slots(item.item_type),
    );
    let series_id = non_empty_trimmed(item.series_id.as_deref());
    let series_name = non_empty_trimmed(item.series_name.as_deref());

    let user_data = item.user_data.as_ref();
    let position_ticks = user_data.and_then(|u| u.playback_position_ticks);
    let played_percentage = user_data.and_then(|u| u.played_percentage);
    let resume_position_ms = position_ticks.map(presentation::ticks_to_ms).unwrap_or(0);
    let progress_fraction =
        presentation::progress_fraction(played_percentage, position_ticks, item.run_time_ticks);
    let is_played = user_data.is_some_and(|u| u.played);
    let is_favorite = user_data.is_some_and(|u| u.is_favorite);

    ItemDetail {
        id: item.id,
        title,
        subtitle,
        metadata,
        overview,
        tagline,
        genres,
        directors,
        writers,
        cast,
        media_badges,
        media_versions,
        kind,
        backdrop_url,
        poster_url,
        series_id,
        series_name,
        progress_fraction,
        can_start_over: resume_position_ms > 0,
        is_played,
        is_favorite,
        resume_position_ms,
        similar,
        extras,
        local_trailer_id,
    }
}

fn map_genres(raw_genres: &[String]) -> Vec<String> {
    let mut seen = HashSet::new();
    let mut genres = Vec::new();
    for raw in raw_genres {
        let Some(genre) = non_empty_trimmed(Some(raw.as_str())) else {
            continue;
        };
        if seen.insert(genre.to_lowercase()) {
            genres.push(genre);
            if genres.len() >= MAX_DETAIL_GENRES {
                break;
            }
        }
    }
    genres
}

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
enum CreditRole {
    Actor,
    Director,
    Writer,
}

fn map_credits(
    base_url: &str,
    raw_people: &[RawPerson],
) -> (Vec<String>, Vec<String>, Vec<PersonCredit>) {
    let mut seen = HashSet::new();
    let mut directors = Vec::new();
    let mut writers = Vec::new();
    let mut cast = Vec::new();

    for raw in raw_people {
        let Some(role) = raw.person_type.as_deref().and_then(parse_credit_role) else {
            continue;
        };
        let (len, cap) = match role {
            CreditRole::Actor => (cast.len(), MAX_DETAIL_ACTORS),
            CreditRole::Director => (directors.len(), MAX_DETAIL_CREW),
            CreditRole::Writer => (writers.len(), MAX_DETAIL_CREW),
        };
        if len >= cap {
            continue;
        }
        let Some(id) = non_empty_trimmed(raw.id.as_deref()) else {
            continue;
        };
        let Some(name) = non_empty_trimmed(raw.name.as_deref()) else {
            continue;
        };
        if !seen.insert((role, id.clone())) {
            continue;
        }
        match role {
            CreditRole::Director => directors.push(name),
            CreditRole::Writer => writers.push(name),
            CreditRole::Actor => {
                let image_url = non_empty_trimmed(raw.primary_image_tag.as_deref())
                    .map(|tag| image_url(base_url, &id, "Primary", PERSON_IMAGE_WIDTH_PX, &tag));
                let initials = person_initials(&name);
                cast.push(PersonCredit {
                    id,
                    name,
                    role: non_empty_trimmed(raw.role.as_deref()),
                    image_url,
                    initials,
                });
            }
        }
    }

    (directors, writers, cast)
}

fn parse_credit_role(raw: &str) -> Option<CreditRole> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "actor" => Some(CreditRole::Actor),
        "director" => Some(CreditRole::Director),
        "writer" => Some(CreditRole::Writer),
        _ => None,
    }
}

fn person_initials(name: &str) -> String {
    name.split_whitespace()
        .take(2)
        .filter_map(|part| part.chars().next())
        .flat_map(char::to_uppercase)
        .collect()
}

fn primary_video_stream(source: &RawMediaSource) -> Option<&RawMediaStream> {
    source
        .media_streams
        .iter()
        .filter(|s| s.stream_type == RawStreamType::Video)
        .find(|s| s.is_default)
        .or_else(|| {
            source
                .media_streams
                .iter()
                .find(|s| s.stream_type == RawStreamType::Video)
        })
}

fn fallback_version_name(video_codec: Option<&str>, container: Option<&str>, id: &str) -> String {
    match (video_codec, container) {
        (Some(codec), Some(ext)) => format!("{codec} ({ext})"),
        (Some(codec), None) => codec.to_string(),
        (None, Some(ext)) => ext.to_string(),
        (None, None) => id.to_string(),
    }
}

fn map_media_versions(sources: &[RawMediaSource]) -> Vec<MediaVersionOption> {
    let mut seen_ids = HashSet::with_capacity(sources.len());
    sources
        .iter()
        .filter_map(|source| {
            let id = non_empty_trimmed(Some(source.id.as_str()))?;
            if !seen_ids.insert(id.clone()) {
                return None;
            }
            let video_stream = primary_video_stream(source);
            let resolution =
                video_stream.and_then(|v| classify_video_resolution(v.width, v.height));
            let video_range = video_stream.and_then(|v| {
                normalize_video_range(v.video_range_type.as_deref(), v.video_range.as_deref())
            });
            let video_codec = video_stream.and_then(|v| non_empty_uppercase(v.codec.as_deref()));
            let container = non_empty_uppercase(source.container.as_deref());
            let bitrate_bps = source
                .bitrate
                .filter(|&b| b > 0)
                .or_else(|| video_stream.and_then(|v| v.bit_rate).filter(|&b| b > 0));
            let name = non_empty_trimmed(source.name.as_deref()).unwrap_or_else(|| {
                fallback_version_name(video_codec.as_deref(), container.as_deref(), &id)
            });
            Some(MediaVersionOption {
                id,
                name,
                resolution,
                video_range,
                video_codec,
                container,
                bitrate_bps,
            })
        })
        .collect()
}

fn map_playback_media_versions(
    item_sources: &[RawMediaSource],
    info_sources: &[RawMediaSource],
) -> Vec<MediaVersionOption> {
    let info_versions = map_media_versions(info_sources);
    if item_sources.is_empty() {
        return info_versions;
    }
    let item_versions = map_media_versions(item_sources);
    if item_versions.is_empty() {
        return info_versions;
    }
    let mut info_by_id: HashMap<String, MediaVersionOption> = info_versions
        .iter()
        .cloned()
        .map(|version| (version.id.clone(), version))
        .collect();
    let mut merged: Vec<MediaVersionOption> = item_versions
        .into_iter()
        .map(|version| info_by_id.remove(&version.id).unwrap_or(version))
        .collect();
    for version in info_versions {
        if info_by_id.remove(&version.id).is_some() {
            merged.push(version);
        }
    }
    merged
}

fn map_media_badges(source: &RawMediaSource) -> MediaBadges {
    let video_stream = primary_video_stream(source);

    let default_audio_index = source
        .default_audio_stream_index
        .and_then(|idx| u32::try_from(idx).ok());
    let audio_stream = default_audio_index
        .and_then(|idx| {
            source
                .media_streams
                .iter()
                .find(|s| s.stream_type == RawStreamType::Audio && s.index == idx)
        })
        .or_else(|| {
            source
                .media_streams
                .iter()
                .find(|s| s.stream_type == RawStreamType::Audio && s.is_default)
        })
        .or_else(|| {
            source
                .media_streams
                .iter()
                .find(|s| s.stream_type == RawStreamType::Audio)
        });

    let has_subtitles = source
        .media_streams
        .iter()
        .any(|s| s.stream_type == RawStreamType::Subtitle);

    MediaBadges {
        resolution: video_stream.and_then(|v| classify_video_resolution(v.width, v.height)),
        video_range: video_stream.and_then(|v| {
            normalize_video_range(v.video_range_type.as_deref(), v.video_range.as_deref())
        }),
        audio_codec: audio_stream.and_then(|a| non_empty_uppercase(a.codec.as_deref())),
        audio_channels: audio_stream.and_then(|a| classify_audio_channels(a.channels)),
        has_subtitles,
    }
}

fn classify_video_resolution(
    width: Option<u32>,
    height: Option<u32>,
) -> Option<VideoResolutionTier> {
    let w = width.unwrap_or(0);
    let h = height.unwrap_or(0);
    if w >= 3800 || h >= 2160 {
        Some(VideoResolutionTier::Uhd4k)
    } else if w >= 1900 || h >= 1080 {
        Some(VideoResolutionTier::Hd1080p)
    } else if w >= 1200 || h >= 720 {
        Some(VideoResolutionTier::Hd720p)
    } else if h > 0 {
        Some(VideoResolutionTier::Other { height: h })
    } else {
        None
    }
}

fn classify_audio_channels(channels: Option<u32>) -> Option<AudioChannelLayout> {
    let count = channels.filter(|&c| c > 0)?;
    Some(match count {
        8 => AudioChannelLayout::Surround71,
        6 => AudioChannelLayout::Surround51,
        2 => AudioChannelLayout::Stereo,
        other => AudioChannelLayout::Other { channels: other },
    })
}

fn normalize_video_range(range_type: Option<&str>, range: Option<&str>) -> Option<String> {
    for candidate in [range_type, range].into_iter().flatten() {
        let Some(trimmed) = non_empty_trimmed(Some(candidate)) else {
            continue;
        };
        let lower = trimmed.to_ascii_lowercase();
        match lower.as_str() {
            "sdr" | "doviinvalid" => return None,
            "unknown" => continue,
            "hdr10plus" | "hdr10+" => return Some("HDR10+".into()),
            "hdr10" => return Some("HDR10".into()),
            "hlg" => return Some("HLG".into()),
            "hdr" => return Some("HDR".into()),
            "dovi" => return Some("DOVI".into()),
            _ if lower.starts_with("doviwith") => return Some("DOVI".into()),
            _ => return Some(trimmed.to_ascii_uppercase()),
        }
    }
    None
}

pub(super) struct PlaybackContext<'a> {
    pub(super) base_url: &'a str,
    pub(super) device_id: &'a str,
    pub(super) auth_header: &'a str,
    pub(super) image_widths: ImageWidths,
    pub(super) max_bitrate_bps: Option<u32>,
    pub(super) media_source_id: Option<&'a str>,
    pub(super) audio_stream_index: Option<u32>,
    pub(super) subtitle_selection: Option<SubtitleSelection>,
    pub(super) force_transcode: bool,
    pub(super) previous_episode: Option<AdjacentEpisode>,
    pub(super) next_episode: Option<AdjacentEpisode>,
    pub(super) segments: Vec<MediaSegment>,
}

pub(super) fn map_remote_subtitles(
    raw_items: Vec<RawRemoteSubtitleInfo>,
) -> Vec<RemoteSubtitleResult> {
    let mut results: Vec<RemoteSubtitleResult> = raw_items
        .into_iter()
        .filter_map(|raw| {
            let id = parse_remote_subtitle_id(raw.id?).ok()?;
            let name = non_empty_trimmed(raw.name.as_deref()).unwrap_or_else(|| id.clone());
            let provider_name = non_empty_trimmed(raw.provider_name.as_deref());
            let format = non_empty_trimmed(raw.format.as_deref())
                .map(|fmt| fmt.trim_start_matches('.').trim().to_ascii_lowercase())
                .filter(|fmt| !fmt.is_empty());
            let language = non_empty_trimmed(raw.three_letter_iso_language_name.as_deref())
                .or_else(|| non_empty_trimmed(raw.language.as_deref()))
                .map(|lang| lang.to_ascii_lowercase());
            let normalized_language = normalize_language_code(language.as_deref());
            let download_count = raw
                .download_count
                .and_then(|count| u32::try_from(count).ok());
            let community_rating = raw
                .community_rating
                .filter(|rating| rating.is_finite() && *rating > 0.0);

            Some(RemoteSubtitleResult {
                id,
                name,
                provider_name,
                format,
                language,
                normalized_language,
                download_count,
                community_rating,
                is_hash_match: raw.is_hash_match.unwrap_or(false),
                is_forced: raw.forced.or(raw.is_forced).unwrap_or(false),
                is_hearing_impaired: raw
                    .hearing_impaired
                    .or(raw.is_hearing_impaired)
                    .unwrap_or(false),
            })
        })
        .collect();

    results.sort_by(|a, b| {
        b.is_hash_match
            .cmp(&a.is_hash_match)
            .then_with(|| match (a.community_rating, b.community_rating) {
                (Some(ra), Some(rb)) => rb.total_cmp(&ra),
                (Some(_), None) => Ordering::Less,
                (None, Some(_)) => Ordering::Greater,
                (None, None) => Ordering::Equal,
            })
            .then_with(|| b.download_count.cmp(&a.download_count))
            .then_with(|| super::cmp_ascii_case_insensitive(&a.name, &b.name))
            .then_with(|| a.id.cmp(&b.id))
            .then_with(|| a.name.cmp(&b.name))
    });

    let mut seen_ids = HashSet::with_capacity(results.len());
    results.retain(|item| seen_ids.insert(item.id.clone()));
    results
}

pub(super) fn map_media_segments(raw_items: Vec<RawMediaSegment>) -> Vec<MediaSegment> {
    let mut segments: Vec<MediaSegment> = raw_items
        .into_iter()
        .filter_map(|raw| {
            let kind = match raw.segment_type? {
                RawMediaSegmentType::Intro => MediaSegmentKind::Intro,
                RawMediaSegmentType::Outro => MediaSegmentKind::Outro,
                RawMediaSegmentType::Recap => MediaSegmentKind::Recap,
                RawMediaSegmentType::Preview => MediaSegmentKind::Preview,
                RawMediaSegmentType::Commercial => MediaSegmentKind::Commercial,
                RawMediaSegmentType::Unknown => return None,
            };
            let start_ticks = u64::try_from(raw.start_ticks?).ok()?;
            let end_ticks = u64::try_from(raw.end_ticks?).ok()?;
            let start_position_ms = presentation::ticks_to_ms(start_ticks);
            let end_position_ms = presentation::ticks_to_ms(end_ticks);
            if end_position_ms <= start_position_ms {
                return None;
            }
            let id = non_empty_trimmed(raw.id.as_deref()).unwrap_or_else(|| {
                format!(
                    "{}-{start_position_ms}-{end_position_ms}",
                    segment_kind_id_prefix(kind)
                )
            });
            Some(MediaSegment {
                id,
                kind,
                start_position_ms,
                end_position_ms,
            })
        })
        .collect();
    segments.sort_by_key(|segment| (segment.start_position_ms, segment.end_position_ms));
    segments
}

fn segment_kind_id_prefix(kind: MediaSegmentKind) -> &'static str {
    match kind {
        MediaSegmentKind::Intro => "intro",
        MediaSegmentKind::Outro => "outro",
        MediaSegmentKind::Recap => "recap",
        MediaSegmentKind::Preview => "preview",
        MediaSegmentKind::Commercial => "commercial",
    }
}

pub(super) fn extract_adjacent_episodes(
    base_url: &str,
    current_item_id: &str,
    image_width: u32,
    items: &[RawBaseItem],
) -> (Option<AdjacentEpisode>, Option<AdjacentEpisode>) {
    let Some(pos) = items.iter().position(|ep| ep.id == current_item_id) else {
        return (None, None);
    };
    let previous = pos
        .checked_sub(1)
        .and_then(|idx| items.get(idx))
        .map(|item| map_adjacent_episode(base_url, image_width, item));
    let next = items
        .get(pos + 1)
        .map(|item| map_adjacent_episode(base_url, image_width, item));
    (previous, next)
}

fn select_media_source(
    mut sources: Vec<RawMediaSource>,
    media_source_id: Option<&str>,
    empty_reason: &'static str,
) -> Result<(RawMediaSource, String), ButterfinError> {
    if sources.is_empty() {
        return Err(ButterfinError::Decode {
            reason: empty_reason.into(),
        });
    }
    let selected_index = media_source_id
        .map(str::trim)
        .filter(|id| !id.is_empty())
        .and_then(|target_id| sources.iter().position(|s| s.id.trim() == target_id))
        .unwrap_or(0);
    let source = sources.swap_remove(selected_index);
    let media_source_id =
        non_empty_trimmed(Some(source.id.as_str())).unwrap_or_else(|| source.id.clone());
    Ok((source, media_source_id))
}

fn extract_video_fps(video_stream: Option<&RawMediaStream>) -> Option<f32> {
    let valid_fps = |fps: Option<f32>| fps.filter(|f| f.is_finite() && *f > 0.0);
    video_stream
        .and_then(|v| valid_fps(v.average_frame_rate).or_else(|| valid_fps(v.real_frame_rate)))
}

fn build_media_stream_info(
    source: &RawMediaSource,
    video_stream: Option<&RawMediaStream>,
    source_bitrate_bps: Option<u32>,
    active_audio: Option<&AudioTrack>,
) -> MediaStreamInfo {
    MediaStreamInfo {
        container: non_empty_uppercase(source.container.as_deref()),
        source_bitrate_bps,
        video_codec: video_stream.and_then(|v| non_empty_uppercase(v.codec.as_deref())),
        video_width: video_stream.and_then(|v| v.width).filter(|&w| w > 0),
        video_height: video_stream.and_then(|v| v.height).filter(|&h| h > 0),
        video_fps: extract_video_fps(video_stream),
        video_range: video_stream.and_then(|v| {
            normalize_video_range(v.video_range_type.as_deref(), v.video_range.as_deref())
        }),
        audio_codec: active_audio.and_then(|a| a.codec.clone()),
        audio_channels: active_audio.and_then(|a| a.channels),
        audio_language: active_audio.and_then(|a| a.language.clone()),
    }
}

fn url_query_param<'a>(url: &'a reqwest::Url, key: &str) -> Option<std::borrow::Cow<'a, str>> {
    url.query_pairs()
        .find(|(k, _)| k.eq_ignore_ascii_case(key))
        .map(|(_, v)| v)
        .filter(|v| !v.trim().is_empty())
}

fn transcoded_media_stream_info(
    src: MediaStreamInfo,
    video_stream: Option<&RawMediaStream>,
    has_audio: bool,
    ctx: &DownloadPlanContext<'_>,
    url: &reqwest::Url,
) -> MediaStreamInfo {
    let (video_width, video_height) =
        match (src.video_width, src.video_height, ctx.quality.max_height()) {
            (Some(w), Some(h), Some(max_h)) if h > max_h => {
                let scaled =
                    ((u64::from(w) * u64::from(max_h)) + (u64::from(h) / 2)) / u64::from(h);
                (u32::try_from(scaled).ok().filter(|&v| v > 0), Some(max_h))
            }
            (w, Some(h), Some(max_h)) => (w, Some(h.min(max_h))),
            (w, None, Some(max_h)) => (w, Some(max_h)),
            (w, h, None) => (w, h),
        };
    let container = url_query_param(url, "SegmentContainer")
        .or_else(|| url_query_param(url, "Container"))
        .and_then(|v| non_empty_uppercase(Some(v.as_ref())))
        .or_else(|| Some("TS".into()));
    let url_vcodecs: Vec<String> = url_query_param(url, "VideoCodec")
        .map(|v| {
            v.split(',')
                .filter_map(|t| non_empty_uppercase(Some(t)))
                .collect()
        })
        .unwrap_or_default();
    let allow_hevc = if url_vcodecs.is_empty() {
        device_supports_video_codec(ctx.video_codecs, Some(VideoCodec::Hevc))
    } else {
        url_vcodecs.iter().any(|c| c == "HEVC" || c == "H265")
    };
    let video_range = (allow_hevc
        && video_stream.is_some_and(|v| device_supports_video_range(ctx.hdr, v)))
    .then_some(src.video_range)
    .flatten();
    let can_copy_hevc = ctx.burn_in_subtitle_index.is_none()
        && video_stream
            .and_then(|v| v.codec.as_deref())
            .and_then(parse_video_codec)
            == Some(VideoCodec::Hevc)
        && src
            .video_height
            .zip(ctx.quality.max_height())
            .is_some_and(|(h, m)| h <= m)
        && src
            .source_bitrate_bps
            .zip(ctx.quality.target_video_bitrate_bps())
            .is_some_and(|(s, t)| s <= t);
    let video_codec = if url_vcodecs.len() == 1 {
        url_vcodecs.into_iter().next()
    } else if allow_hevc && (video_range.is_some() || can_copy_hevc) {
        Some("HEVC".into())
    } else {
        url_vcodecs
            .into_iter()
            .next()
            .or_else(|| Some("H264".into()))
    };
    let source_bitrate_bps = match (
        src.source_bitrate_bps,
        ctx.quality.target_video_bitrate_bps(),
    ) {
        (Some(s), Some(t)) => Some(s.min(t)),
        (s, t) => t.or(s),
    };
    let q_u32 = |k| {
        url_query_param(url, k)
            .and_then(|v| v.trim().parse::<u32>().ok())
            .filter(|&n| n > 0)
    };
    let (audio_codec, audio_channels) = if has_audio {
        let codec = url_query_param(url, "AudioCodec")
            .and_then(|v| v.split(',').find_map(|t| non_empty_uppercase(Some(t))))
            .or_else(|| {
                matches!(
                    src.audio_codec.as_deref().and_then(parse_audio_codec),
                    Some(AudioCodec::Aac | AudioCodec::Mp3)
                )
                .then(|| src.audio_codec.clone())
                .flatten()
            })
            .or_else(|| Some("AAC".into()));
        let max_ch = ctx
            .quality
            .max_audio_channels()
            .or_else(|| q_u32("TranscodingMaxAudioChannels"));
        let channels = q_u32("AudioChannels").or_else(|| match (src.audio_channels, max_ch) {
            (Some(ch), Some(cap)) => Some(ch.min(cap)),
            (ch, cap) => ch.or(cap),
        });
        (codec, channels)
    } else {
        (None, None)
    };
    MediaStreamInfo {
        container,
        source_bitrate_bps,
        video_codec,
        video_width,
        video_height,
        video_fps: src.video_fps,
        video_range,
        audio_codec,
        audio_channels,
        audio_language: src.audio_language,
    }
}

pub(super) fn map_playback_plan(
    ctx: PlaybackContext<'_>,
    item: &RawBaseItem,
    info: RawPlaybackInfoResponse,
) -> Result<PlaybackPlan, ButterfinError> {
    if info.media_sources.is_empty() {
        return Err(ButterfinError::Decode {
            reason: "no playable media source returned by server".into(),
        });
    }
    let media_versions = map_playback_media_versions(&item.media_sources, &info.media_sources);
    let (source, media_source_id) = select_media_source(
        info.media_sources,
        ctx.media_source_id,
        "no playable media source returned by server",
    )?;

    let (stream_url, mode) = if source.supports_direct_play && !ctx.force_transcode {
        (
            append_query(
                &format!("{}/Videos/{}/stream", ctx.base_url, item.id),
                &[
                    ("Static", "true"),
                    ("MediaSourceId", media_source_id.as_str()),
                    ("DeviceId", ctx.device_id),
                ],
            ),
            PlaybackMode::OnlineDirectPlay,
        )
    } else if let Some(transcoding_url) = source.transcoding_url.as_deref() {
        let full = resolve_server_relative_url(ctx.base_url, transcoding_url);
        let is_hls = full.contains(".m3u8");
        (full, PlaybackMode::OnlineTranscode { is_hls })
    } else if source.supports_direct_stream && !ctx.force_transcode {
        let ext = source.container.as_deref().unwrap_or("mkv");
        (
            append_query(
                &format!("{}/Videos/{}/stream.{ext}", ctx.base_url, item.id),
                &[
                    ("MediaSourceId", media_source_id.as_str()),
                    ("DeviceId", ctx.device_id),
                ],
            ),
            PlaybackMode::OnlineDirectPlay,
        )
    } else {
        return Err(ButterfinError::Decode {
            reason: "server returned neither direct play nor transcoding URL".into(),
        });
    };

    let video_stream = primary_video_stream(&source);
    let mut audio_tracks = Vec::new();
    let mut subtitle_tracks = Vec::new();

    for stream in &source.media_streams {
        match stream.stream_type {
            RawStreamType::Video | RawStreamType::Other => {}
            RawStreamType::Audio => audio_tracks.push(map_audio_track(stream)),
            RawStreamType::Subtitle => {
                subtitle_tracks.push(map_subtitle_track(ctx.base_url, stream));
            }
        }
    }

    let active_audio = primary_audio_track(&source, &audio_tracks, ctx.audio_stream_index);
    let selected_audio_index = ctx
        .audio_stream_index
        .or_else(|| active_audio.map(|t| t.index));

    let selected_subtitle = ctx
        .subtitle_selection
        .or_else(|| {
            source
                .default_subtitle_stream_index
                .and_then(|idx| u32::try_from(idx).ok())
                .map(|index| SubtitleSelection::Track { index })
        })
        .unwrap_or(SubtitleSelection::Off);

    let source_bitrate_bps = source
        .bitrate
        .filter(|&b| b > 0)
        .or_else(|| video_stream.and_then(|v| v.bit_rate).filter(|&b| b > 0));

    let media_info =
        build_media_stream_info(&source, video_stream, source_bitrate_bps, active_audio);

    let bitrate_options =
        presentation::bitrate_options_for(source_bitrate_bps, ctx.max_bitrate_bps);

    let (title, subtitle) = map_item_titles(item);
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
    let trickplay = map_trickplay(
        ctx.base_url,
        &item.id,
        &media_source_id,
        item.trickplay.as_ref(),
    );
    let chapters = map_chapters(ctx.base_url, &item.id, &item.chapters);
    let artwork_url = match item.item_type {
        RawItemType::Episode => resolve_image_url(
            ctx.base_url,
            item,
            ctx.image_widths.card_px,
            PLAYBACK_EPISODE_ARTWORK_SLOTS,
        ),
        RawItemType::Movie
        | RawItemType::Series
        | RawItemType::Season
        | RawItemType::BoxSet
        | RawItemType::Other => resolve_image_url(
            ctx.base_url,
            item,
            ctx.image_widths.poster_px,
            POSTER_CARD_SLOTS,
        ),
    };
    let media_kind = Some(map_media_kind(item.item_type));
    let series_id = non_empty_trimmed(item.series_id.as_deref());

    Ok(PlaybackPlan {
        item_id: item.id.clone(),
        media_source_id,
        play_session_id: info.play_session_id,
        title,
        subtitle,
        stream_url,
        auth_header: ctx.auth_header.to_string(),
        mode,
        resume_position_ms,
        duration_ms,
        audio_tracks,
        subtitle_tracks,
        previous_episode: ctx.previous_episode,
        next_episode: ctx.next_episode,
        selected_audio_index,
        selected_subtitle,
        max_bitrate_bps: ctx.max_bitrate_bps,
        bitrate_options,
        media_versions,
        media_info,
        trickplay,
        chapters,
        segments: ctx.segments,
        artwork_url,
        media_kind,
        series_id,
    })
}

pub(super) struct DownloadPlanContext<'a> {
    pub(super) base_url: &'a str,
    pub(super) device_id: &'a str,
    pub(super) auth_header: &'a str,
    pub(super) image_widths: ImageWidths,
    pub(super) quality: DownloadQuality,
    pub(super) hdr: HdrCapabilities,
    pub(super) audio_codecs: &'a AudioCodecPreference,
    pub(super) video_codecs: &'a VideoCodecPreference,
    pub(super) media_source_id: Option<&'a str>,
    pub(super) audio_stream_index: Option<u32>,
    pub(super) burn_in_subtitle_index: Option<u32>,
    pub(super) segments: Vec<MediaSegment>,
}

pub(super) fn map_server_download_plan(
    ctx: DownloadPlanContext<'_>,
    item: &RawBaseItem,
    info: RawPlaybackInfoResponse,
) -> Result<ServerDownloadPlan, ButterfinError> {
    let (source, media_source_id) = select_media_source(
        info.media_sources,
        ctx.media_source_id,
        "no downloadable media source returned by server",
    )?;

    let item_source = item
        .media_sources
        .iter()
        .find(|s| s.id.trim() == media_source_id)
        .or_else(|| item.media_sources.first());

    let (media_url, play_session_id, transcoding_parsed_url) = match ctx.quality {
        DownloadQuality::Original => (
            append_query(
                &format!("{}/Videos/{}/stream", ctx.base_url, item.id),
                &[
                    ("Static", "true"),
                    ("MediaSourceId", media_source_id.as_str()),
                    ("DeviceId", ctx.device_id),
                ],
            ),
            None,
            None,
        ),
        DownloadQuality::High1080p
        | DownloadQuality::Balanced720p
        | DownloadQuality::Compact720p
        | DownloadQuality::DataSaver480p => {
            let Some(transcoding_url) = non_empty_trimmed(source.transcoding_url.as_deref()) else {
                return Err(ButterfinError::Decode {
                    reason: "server did not return an HLS transcoding URL for download".into(),
                });
            };
            let full = if reqwest::Url::parse(&transcoding_url).is_ok() {
                transcoding_url
            } else {
                resolve_server_relative_url(ctx.base_url, &transcoding_url)
            };
            let parsed = reqwest::Url::parse(&full).map_err(|err| ButterfinError::Decode {
                reason: format!("invalid transcoding URL: {err}"),
            })?;
            if !matches!(parsed.scheme(), "http" | "https")
                || !parsed.path().to_ascii_lowercase().ends_with(".m3u8")
            {
                return Err(ButterfinError::Decode {
                    reason: "server transcoding URL is not an HLS (.m3u8) playlist".into(),
                });
            }
            let session_id = non_empty_trimmed(Some(info.play_session_id.as_str()));
            (full, session_id, Some(parsed))
        }
    };

    let video_stream = primary_video_stream(&source);
    let mut audio_tracks = Vec::new();
    let mut subtitle_tracks = Vec::new();

    for stream in &source.media_streams {
        match stream.stream_type {
            RawStreamType::Video | RawStreamType::Other => {}
            RawStreamType::Audio => audio_tracks.push(map_audio_track(stream)),
            RawStreamType::Subtitle => {
                let mut track = map_subtitle_track(ctx.base_url, stream);
                if ctx.quality.is_transcoded()
                    && track.is_text
                    && track.url.is_none()
                    && track.delivery != SubtitleDelivery::BurnedIn
                {
                    let ext = subtitle_file_extension(
                        track.codec_kind,
                        track.codec.as_deref(),
                        track.mime_type.as_deref(),
                    );
                    let fallback_url = format!(
                        "{}/Videos/{}/{}/Subtitles/{}/0/Stream.{ext}",
                        ctx.base_url, item.id, media_source_id, track.index
                    );
                    track.mime_type = subtitle_mime_type(track.codec.as_deref(), &fallback_url)
                        .map(str::to_owned);
                    track.url = Some(fallback_url);
                    track.delivery = SubtitleDelivery::External;
                    track.direct_play_supported = track.mime_type.is_some();
                }
                subtitle_tracks.push(track);
            }
        }
    }

    let active_audio = primary_audio_track(&source, &audio_tracks, ctx.audio_stream_index);
    let original_compatibility_warning = detect_original_compatibility_warning(
        &source,
        video_stream,
        active_audio,
        ctx.hdr,
        ctx.audio_codecs,
        ctx.video_codecs,
    );
    let selected_audio_index = ctx
        .audio_stream_index
        .or_else(|| active_audio.map(|t| t.index));

    let selected_subtitle = match ctx.burn_in_subtitle_index {
        Some(index) => SubtitleSelection::Track { index },
        None => source
            .default_subtitle_stream_index
            .and_then(|idx| u32::try_from(idx).ok())
            .filter(|idx| {
                subtitle_tracks
                    .iter()
                    .any(|t| t.index == *idx && (!ctx.quality.is_transcoded() || t.is_text))
            })
            .or_else(|| {
                ctx.quality
                    .is_transcoded()
                    .then(|| {
                        subtitle_tracks
                            .iter()
                            .find(|t| t.is_text && (t.is_forced || t.is_default))
                            .map(|t| t.index)
                    })
                    .flatten()
            })
            .map_or(SubtitleSelection::Off, |index| SubtitleSelection::Track {
                index,
            }),
    };

    let source_bitrate_bps = source
        .bitrate
        .filter(|&b| b > 0)
        .or_else(|| item_source.and_then(|s| s.bitrate).filter(|&b| b > 0))
        .or_else(|| video_stream.and_then(|v| v.bit_rate).filter(|&b| b > 0));
    let source_size_bytes = source
        .size
        .filter(|&size| size > 0)
        .or_else(|| item_source.and_then(|s| s.size).filter(|&size| size > 0));
    let duration_ticks = source.run_time_ticks.or(item.run_time_ticks);
    let duration_ms = duration_ticks
        .filter(|&t| t > 0)
        .map(presentation::ticks_to_ms);

    let source_media_info =
        build_media_stream_info(&source, video_stream, source_bitrate_bps, active_audio);
    let media_info = match transcoding_parsed_url.as_ref() {
        Some(url) => transcoded_media_stream_info(
            source_media_info,
            video_stream,
            active_audio.is_some(),
            &ctx,
            url,
        ),
        None => source_media_info,
    };

    let (audio_tracks, media_badges) = if ctx.quality.is_transcoded() {
        let normalized_audio = active_audio
            .cloned()
            .map(|mut track| {
                let codec_changed = track.codec != media_info.audio_codec;
                let channels_changed = track.channels != media_info.audio_channels;
                track.codec = media_info.audio_codec.clone();
                track.codec_kind = track.codec.as_deref().and_then(parse_audio_codec);
                track.channels = media_info.audio_channels;
                if channels_changed {
                    track.channel_layout = media_info.audio_channels.and_then(|ch| match ch {
                        1 => Some("mono".into()),
                        2 => Some("stereo".into()),
                        6 => Some("5.1".into()),
                        8 => Some("7.1".into()),
                        _ => None,
                    });
                }
                if codec_changed || channels_changed {
                    track.title = None;
                }
                track.is_default = true;
                vec![track]
            })
            .unwrap_or_default();
        let badges = MediaBadges {
            resolution: classify_video_resolution(media_info.video_width, media_info.video_height),
            video_range: media_info.video_range.clone(),
            audio_codec: media_info.audio_codec.clone(),
            audio_channels: classify_audio_channels(media_info.audio_channels),
            has_subtitles: ctx.burn_in_subtitle_index.is_some()
                || subtitle_tracks.iter().any(|t| t.is_text),
        };
        (normalized_audio, badges)
    } else {
        (audio_tracks, map_media_badges(&source))
    };

    let (title, subtitle) = map_item_titles(item);
    let media_kind = map_media_kind(item.item_type);
    let metadata = map_item_metadata(item);
    let overview = non_empty_trimmed(item.overview.as_deref());
    let tagline = item
        .taglines
        .iter()
        .find_map(|t| non_empty_trimmed(Some(t.as_str())));
    let genres = map_genres(&item.genres);
    let chapters = map_chapters(ctx.base_url, &item.id, &item.chapters)
        .into_iter()
        .map(|chapter| PlaybackChapter {
            image_url: None,
            ..chapter
        })
        .collect();

    let poster_url = resolve_image_url(
        ctx.base_url,
        item,
        ctx.image_widths.poster_px,
        poster_slots(item.item_type),
    );
    let backdrop_url = resolve_image_url(
        ctx.base_url,
        item,
        ctx.image_widths.backdrop_px,
        HERO_BACKDROP_SLOTS,
    );

    let user_data = item.user_data.as_ref();
    let resume_position_ms = user_data
        .and_then(|u| u.playback_position_ticks)
        .map(presentation::ticks_to_ms)
        .unwrap_or(0);
    let is_played = user_data.is_some_and(|u| u.played);

    let snapshot = OfflineItemSnapshot {
        subtitle,
        metadata,
        overview,
        tagline,
        genres,
        media_badges,
        duration_ms,
        media_info,
        audio_tracks,
        subtitle_tracks,
        subtitle_rel_paths: HashMap::new(),
        chapters,
        segments: ctx.segments,
        selected_audio_index,
        selected_subtitle,
        season_name: non_empty_trimmed(item.season_name.as_deref()),
    };

    Ok(ServerDownloadPlan {
        item_id: item.id.clone(),
        media_source_id,
        media_kind,
        series_id: non_empty_trimmed(item.series_id.as_deref()),
        series_name: non_empty_trimmed(item.series_name.as_deref()),
        season_id: non_empty_trimmed(item.season_id.as_deref()),
        season_number: item.parent_index_number,
        episode_number: item.index_number,
        title,
        source_size_bytes,
        source_bitrate_bps,
        duration_ms,
        container: non_empty_trimmed(source.container.as_deref()).map(|c| c.to_ascii_lowercase()),
        media_url,
        auth_header: ctx.auth_header.to_string(),
        play_session_id,
        poster_url,
        backdrop_url,
        original_compatibility_warning,
        snapshot,
        resume_position_ms,
        is_played,
    })
}

pub(super) fn map_series_download_candidates(
    series_id: &str,
    items: Vec<RawBaseItem>,
    hdr: HdrCapabilities,
    audio_codecs: &AudioCodecPreference,
    video_codecs: &VideoCodecPreference,
) -> Vec<SeriesDownloadCandidate> {
    items
        .into_iter()
        .filter_map(|item| {
            let source = item.media_sources.first()?;
            let media_source_id = non_empty_trimmed(Some(source.id.as_str()))?;
            let video_stream = primary_video_stream(source);
            let audio_tracks: Vec<AudioTrack> = source
                .media_streams
                .iter()
                .filter(|stream| stream.stream_type == RawStreamType::Audio)
                .map(map_audio_track)
                .collect();
            let primary_audio = primary_audio_track(source, &audio_tracks, None);
            let original_compatibility_warning = detect_original_compatibility_warning(
                source,
                video_stream,
                primary_audio,
                hdr,
                audio_codecs,
                video_codecs,
            );
            let source_size_bytes = source.size.filter(|&size| size > 0);
            let source_bitrate_bps = source
                .bitrate
                .filter(|&b| b > 0)
                .or_else(|| video_stream.and_then(|v| v.bit_rate).filter(|&b| b > 0));
            let duration_ms = source
                .run_time_ticks
                .or(item.run_time_ticks)
                .filter(|&t| t > 0)
                .map(presentation::ticks_to_ms);
            let (title, subtitle) = map_episode_titles(&item);
            let user_data = item.user_data.as_ref();
            let resume_position_ms = presentation::ticks_to_ms(
                user_data
                    .and_then(|u| u.playback_position_ticks)
                    .unwrap_or(0),
            );
            Some(SeriesDownloadCandidate {
                item_id: item.id,
                media_source_id,
                series_id: non_empty_trimmed(item.series_id.as_deref())
                    .unwrap_or_else(|| series_id.to_string()),
                series_name: non_empty_trimmed(item.series_name.as_deref()),
                season_id: non_empty_trimmed(item.season_id.as_deref()),
                season_number: item.parent_index_number,
                episode_number: item.index_number,
                title,
                subtitle,
                is_played: user_data.is_some_and(|u| u.played),
                resume_position_ms,
                source_size_bytes,
                source_bitrate_bps,
                duration_ms,
                original_compatibility_warning,
            })
        })
        .collect()
}

pub(super) fn map_items_user_data(items: Vec<RawBaseItem>) -> HashMap<String, ServerItemUserData> {
    items
        .into_iter()
        .map(|item| {
            let data = match item.user_data {
                Some(user_data) => ServerItemUserData {
                    played: user_data.played,
                    playback_position_ms: user_data
                        .playback_position_ticks
                        .map(presentation::ticks_to_ms)
                        .unwrap_or(0),
                    last_played_epoch_ms: user_data
                        .last_played_date
                        .as_deref()
                        .and_then(parse_rfc3339_utc_ms),
                },
                None => ServerItemUserData {
                    played: false,
                    playback_position_ms: 0,
                    last_played_epoch_ms: None,
                },
            };
            (item.id, data)
        })
        .collect()
}

fn parse_video_codec(raw: &str) -> Option<VideoCodec> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "h264" | "avc" | "avc1" => Some(VideoCodec::H264),
        "hevc" | "h265" | "hvc1" | "hev1" => Some(VideoCodec::Hevc),
        "vp9" | "vp09" => Some(VideoCodec::Vp9),
        "av1" | "av01" => Some(VideoCodec::Av1),
        _ => None,
    }
}

fn device_supports_video_codec(
    preference: &VideoCodecPreference,
    codec: Option<VideoCodec>,
) -> bool {
    let Some(codec) = codec else {
        return false;
    };
    match preference {
        VideoCodecPreference::SafeFallback => matches!(codec, VideoCodec::H264 | VideoCodec::Hevc),
        VideoCodecPreference::DeviceSupported { codecs } => {
            if codecs.is_empty() {
                matches!(codec, VideoCodec::H264 | VideoCodec::Hevc)
            } else {
                codecs.contains(&codec)
            }
        }
    }
}

fn device_supports_video_range(hdr: HdrCapabilities, stream: &RawMediaStream) -> bool {
    let raw_type =
        non_empty_trimmed(stream.video_range_type.as_deref()).map(|s| s.to_ascii_lowercase());
    let raw_range =
        non_empty_trimmed(stream.video_range.as_deref()).map(|s| s.to_ascii_lowercase());

    match raw_type.as_deref() {
        None | Some("unknown") => {
            raw_range.as_deref() != Some("hdr")
                || hdr.hdr10
                || hdr.hdr10_plus
                || hdr.hlg
                || hdr.dolby_vision
        }
        Some("sdr" | "doviinvalid" | "doviwithsdr") => true,
        Some("hdr10") => hdr.hdr10,
        Some("hdr10plus" | "hdr10+") => hdr.hdr10_plus || hdr.hdr10,
        Some("hlg") => hdr.hlg,
        Some("dovi") => hdr.dolby_vision,
        Some("doviwithhdr10" | "doviwithel") => hdr.dolby_vision || hdr.hdr10,
        Some("doviwithhdr10plus" | "doviwithelhdr10plus") => {
            hdr.dolby_vision || hdr.hdr10_plus || hdr.hdr10
        }
        Some("doviwithhlg") => hdr.dolby_vision || hdr.hlg,
        Some(_) => true,
    }
}

fn primary_audio_track<'a>(
    source: &RawMediaSource,
    audio_tracks: &'a [AudioTrack],
    requested_audio_index: Option<u32>,
) -> Option<&'a AudioTrack> {
    requested_audio_index
        .and_then(|idx| audio_tracks.iter().find(|t| t.index == idx))
        .or_else(|| {
            source
                .default_audio_stream_index
                .and_then(|idx| u32::try_from(idx).ok())
                .and_then(|idx| audio_tracks.iter().find(|t| t.index == idx))
        })
        .or_else(|| audio_tracks.iter().find(|t| t.is_default))
        .or_else(|| audio_tracks.first())
}

fn detect_original_compatibility_warning(
    source: &RawMediaSource,
    video_stream: Option<&RawMediaStream>,
    primary_audio: Option<&AudioTrack>,
    hdr: HdrCapabilities,
    audio_codecs: &AudioCodecPreference,
    video_codecs: &VideoCodecPreference,
) -> Option<DownloadCompatibilityWarning> {
    if source.container.as_deref().is_some_and(|raw| {
        raw.split(',').any(|token| {
            matches!(
                token.trim().to_ascii_lowercase().as_str(),
                "avi" | "wmv" | "flv" | "asf"
            )
        })
    }) {
        return Some(DownloadCompatibilityWarning::UnsupportedVideo);
    }
    if let Some(video) = video_stream {
        let parsed_video = video.codec.as_deref().and_then(parse_video_codec);
        if non_empty_trimmed(video.codec.as_deref()).is_some()
            && !device_supports_video_codec(video_codecs, parsed_video)
        {
            return Some(DownloadCompatibilityWarning::UnsupportedVideo);
        }
        if !device_supports_video_range(hdr, video) {
            return Some(DownloadCompatibilityWarning::UnsupportedHdr);
        }
    }
    if let Some(audio) = primary_audio
        && audio.codec.is_some()
        && !audio_codecs.supports_direct_play(audio.codec_kind, source.container.as_deref())
    {
        return Some(DownloadCompatibilityWarning::UnsupportedAudio);
    }
    None
}

fn map_audio_track(stream: &RawMediaStream) -> AudioTrack {
    AudioTrack {
        index: stream.index,
        title: non_empty_trimmed(stream.display_title.as_deref())
            .or_else(|| non_empty_trimmed(stream.title.as_deref())),
        language: non_empty_uppercase(stream.language.as_deref()),
        normalized_language: normalize_language_code(stream.language.as_deref()),
        codec: non_empty_uppercase(stream.codec.as_deref()),
        codec_kind: stream.codec.as_deref().and_then(parse_audio_codec),
        channels: stream.channels.filter(|&c| c > 0),
        channel_layout: non_empty_trimmed(stream.channel_layout.as_deref()),
        is_default: stream.is_default,
    }
}

fn map_subtitle_track(base_url: &str, stream: &RawMediaStream) -> SubtitleTrack {
    let delivery = match stream.delivery_method {
        Some(RawDeliveryMethod::External) => SubtitleDelivery::External,
        Some(RawDeliveryMethod::Hls) => SubtitleDelivery::Hls,
        Some(RawDeliveryMethod::Encode) => SubtitleDelivery::BurnedIn,
        Some(RawDeliveryMethod::Embed) => SubtitleDelivery::Embedded,
        Some(RawDeliveryMethod::Other) | None => {
            if stream.is_external {
                SubtitleDelivery::External
            } else {
                SubtitleDelivery::Embedded
            }
        }
    };
    let is_external = delivery == SubtitleDelivery::External;
    let raw_codec = stream.codec.as_deref();
    let raw_language = stream.language.as_deref();
    let codec = non_empty_uppercase(raw_codec);
    let codec_kind = raw_codec.and_then(parse_subtitle_codec);
    let url = is_external
        .then(|| {
            non_empty_trimmed(stream.delivery_url.as_deref())
                .map(|path| resolve_server_relative_url(base_url, &path))
        })
        .flatten();
    let mime_type = url
        .as_deref()
        .and_then(|resolved| subtitle_mime_type(raw_codec, resolved))
        .map(str::to_owned);
    let is_text = is_text_subtitle_codec(codec_kind, raw_codec, mime_type.as_deref());
    let direct_play_supported = is_direct_play_subtitle_supported(
        is_external,
        is_text,
        url.as_deref(),
        mime_type.as_deref(),
        codec_kind,
    );

    SubtitleTrack {
        index: stream.index,
        title: non_empty_trimmed(stream.display_title.as_deref())
            .or_else(|| non_empty_trimmed(stream.title.as_deref())),
        language: non_empty_uppercase(raw_language),
        normalized_language: normalize_language_code(raw_language),
        codec,
        codec_kind,
        mime_type,
        url,
        is_default: stream.is_default,
        is_forced: stream.is_forced,
        is_text,
        direct_play_supported,
        delivery,
    }
}

fn map_chapters(
    base_url: &str,
    item_id: &str,
    raw_chapters: &[RawChapterInfo],
) -> Vec<PlaybackChapter> {
    let mut chapters: Vec<PlaybackChapter> = raw_chapters
        .iter()
        .map(|raw| {
            let image_url = non_empty_trimmed(raw.image_tag.as_deref()).map(|tag| {
                image_url(
                    base_url,
                    item_id,
                    &format!("Chapter/{}", raw.index),
                    CHAPTER_IMAGE_WIDTH_PX,
                    &tag,
                )
            });
            PlaybackChapter {
                index: raw.index,
                name: non_empty_trimmed(raw.name.as_deref()),
                start_position_ms: presentation::ticks_to_ms(raw.start_position_ticks),
                image_url,
            }
        })
        .collect();
    chapters.sort_by_key(|chapter| chapter.start_position_ms);
    chapters
}

fn map_trickplay(
    base_url: &str,
    item_id: &str,
    media_source_id: &str,
    raw: Option<&RawTrickplayMap>,
) -> Option<TrickplayTrack> {
    let by_width: &HashMap<String, RawTrickplayInfo> = match raw? {
        RawTrickplayMap::Nested(by_source) => by_source.get(media_source_id).or_else(|| {
            if by_source.len() == 1 {
                by_source.values().next()
            } else {
                None
            }
        })?,
        RawTrickplayMap::Flat(by_width) => by_width,
    };

    let valid: Vec<(&RawTrickplayInfo, u32)> = by_width
        .values()
        .filter_map(|info| {
            if info.width == 0
                || info.height == 0
                || info.tile_width == 0
                || info.tile_height == 0
                || info.thumbnail_count == 0
                || info.interval == 0
            {
                return None;
            }
            info.width.checked_mul(info.tile_width)?;
            info.height.checked_mul(info.tile_height)?;
            let tiles_per_sheet = info.tile_width.checked_mul(info.tile_height)?;
            Some((info, tiles_per_sheet))
        })
        .collect();

    let &(selected, tiles_per_sheet) = valid
        .iter()
        .filter(|(info, _)| info.width >= TRICKPLAY_TARGET_WIDTH)
        .min_by_key(|(info, _)| (info.width, Reverse(info.bandwidth)))
        .or_else(|| {
            valid
                .iter()
                .max_by_key(|(info, _)| (info.width, info.bandwidth))
        })?;

    let tile_count = selected
        .thumbnail_count
        .div_ceil(tiles_per_sheet)
        .min(MAX_TRICKPLAY_TILES);
    let thumbnail_count = selected
        .thumbnail_count
        .min(tile_count.saturating_mul(tiles_per_sheet));
    let tile_url_prefix = format!("{base_url}/Videos/{item_id}/Trickplay/{}/", selected.width);
    let query: &[(&str, &str)] = if media_source_id.is_empty() {
        &[]
    } else {
        &[("mediaSourceId", media_source_id)]
    };
    let tile_url_suffix = append_query(".jpg", query);

    Some(TrickplayTrack {
        width: selected.width,
        height: selected.height,
        tile_width: selected.tile_width,
        tile_height: selected.tile_height,
        thumbnail_count,
        interval_ms: selected.interval,
        tile_count,
        tile_url_prefix,
        tile_url_suffix,
    })
}

fn map_adjacent_episode(base_url: &str, image_width: u32, item: &RawBaseItem) -> AdjacentEpisode {
    AdjacentEpisode {
        id: item.id.clone(),
        season_number: item.parent_index_number,
        episode_number: item.index_number,
        title: item.name.clone(),
        image_url: resolve_image_url(base_url, item, image_width, EPISODE_SLOTS),
    }
}

const CRITIC_RATING_FRESH_THRESHOLD: u32 = 60;

fn map_critic_rating(raw: Option<f32>) -> Option<CriticRating> {
    let value = raw.filter(|r| r.is_finite() && *r > 0.0)?;
    let score = value.clamp(1.0, 100.0).round() as u32;
    Some(CriticRating {
        score,
        is_fresh: score >= CRITIC_RATING_FRESH_THRESHOLD,
    })
}

fn map_item_metadata(item: &RawBaseItem) -> ItemMetadata {
    ItemMetadata {
        year: item.production_year.filter(|&y| y > 0),
        runtime_minutes: presentation::duration_minutes(item.run_time_ticks),
        community_rating: item.community_rating.filter(|r| r.is_finite() && *r > 0.0),
        critic_rating: map_critic_rating(item.critic_rating),
        official_rating: non_empty_trimmed(item.official_rating.as_deref()),
    }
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
        RawItemType::Season => MediaKind::Season,
        RawItemType::Episode => MediaKind::Episode,
        RawItemType::BoxSet => MediaKind::Collection,
        RawItemType::Other => MediaKind::Other,
    }
}

fn non_empty_trimmed(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(ToOwned::to_owned)
}

fn non_empty_uppercase(raw: Option<&str>) -> Option<String> {
    raw.map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_ascii_uppercase)
}

fn parse_audio_codec(raw: &str) -> Option<AudioCodec> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "aac" => Some(AudioCodec::Aac),
        "mp3" => Some(AudioCodec::Mp3),
        "ac3" | "ac-3" => Some(AudioCodec::Ac3),
        "eac3" | "ec-3" | "e-ac-3" => Some(AudioCodec::Eac3),
        "opus" => Some(AudioCodec::Opus),
        "flac" => Some(AudioCodec::Flac),
        "vorbis" => Some(AudioCodec::Vorbis),
        "dts" | "dca" => Some(AudioCodec::Dts),
        "truehd" => Some(AudioCodec::TrueHd),
        _ => None,
    }
}

fn parse_subtitle_codec(raw: &str) -> Option<SubtitleCodec> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "srt" | "subrip" => Some(SubtitleCodec::Srt),
        "vtt" | "webvtt" => Some(SubtitleCodec::Vtt),
        "ass" | "ssa" => Some(SubtitleCodec::Ass),
        "ttml" => Some(SubtitleCodec::Ttml),
        "mov_text" | "tx3g" => Some(SubtitleCodec::Tx3g),
        "pgssub" | "pgs" | "hdmv_pgs_subtitle" => Some(SubtitleCodec::Pgs),
        "dvdsub" | "vobsub" | "dvd_subtitle" => Some(SubtitleCodec::VobSub),
        _ => None,
    }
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
    let c = codec.unwrap_or("").trim().to_ascii_lowercase();
    let u = url.to_ascii_lowercase();
    if c.contains("vtt") || u.contains(".vtt") {
        Some("text/vtt")
    } else if c.contains("srt") || c.contains("subrip") || u.contains(".srt") {
        Some("application/x-subrip")
    } else if c.contains("ttml") || u.contains(".ttml") {
        Some("application/ttml+xml")
    } else if c == "ass" || c == "ssa" || u.contains(".ass") || u.contains(".ssa") {
        Some("text/x-ssa")
    } else {
        None
    }
}

fn is_text_subtitle_codec(
    codec_kind: Option<SubtitleCodec>,
    codec: Option<&str>,
    mime_type: Option<&str>,
) -> bool {
    match codec_kind {
        Some(
            SubtitleCodec::Srt
            | SubtitleCodec::Vtt
            | SubtitleCodec::Ass
            | SubtitleCodec::Ttml
            | SubtitleCodec::Tx3g,
        ) => true,
        Some(SubtitleCodec::Pgs | SubtitleCodec::VobSub) => false,
        None => match codec.map(|c| c.trim().to_ascii_lowercase()).as_deref() {
            Some("dvbsub" | "xsub") => false,
            _ => mime_type.is_some(),
        },
    }
}

fn is_direct_play_subtitle_supported(
    is_external: bool,
    is_text: bool,
    url: Option<&str>,
    mime_type: Option<&str>,
    codec_kind: Option<SubtitleCodec>,
) -> bool {
    if is_external {
        return is_text && url.is_some() && mime_type.is_some();
    }
    if is_text {
        return true;
    }
    match codec_kind {
        Some(SubtitleCodec::Pgs | SubtitleCodec::VobSub) => true,
        Some(
            SubtitleCodec::Srt
            | SubtitleCodec::Vtt
            | SubtitleCodec::Ass
            | SubtitleCodec::Ttml
            | SubtitleCodec::Tx3g,
        )
        | None => false,
    }
}

fn map_episode_titles(item: &RawBaseItem) -> (String, Option<ItemSubtitle>) {
    let series_name = non_empty_trimmed(item.series_name.as_deref());
    let episode_name = non_empty_trimmed(Some(&item.name));
    let show = series_name.clone().unwrap_or_else(|| item.name.clone());
    let episode_number = item.index_number;
    let season_number = episode_number.and(item.parent_index_number);
    let episode_title = episode_name.filter(|_| series_name.is_some());
    let subtitle = if episode_number.is_some() || episode_title.is_some() {
        Some(ItemSubtitle::Episode {
            season_number,
            episode_number,
            episode_title,
        })
    } else {
        None
    };
    (show, subtitle)
}

fn map_item_titles(item: &RawBaseItem) -> (String, Option<ItemSubtitle>) {
    match item.item_type {
        RawItemType::Episode => map_episode_titles(item),
        RawItemType::Season => {
            let series_name = non_empty_trimmed(item.series_name.as_deref());
            let season_name = non_empty_trimmed(Some(&item.name));
            let show = series_name.clone().unwrap_or_else(|| item.name.clone());
            let season_title = season_name.filter(|_| series_name.is_some());
            let subtitle = if season_title.is_some() || item.index_number.is_some() {
                Some(ItemSubtitle::Season {
                    season_number: item.index_number,
                    season_title,
                })
            } else {
                item.production_year
                    .filter(|&y| y > 0)
                    .map(|year| ItemSubtitle::Year { year })
            };
            (show, subtitle)
        }
        RawItemType::Movie | RawItemType::Series | RawItemType::BoxSet | RawItemType::Other => (
            item.name.clone(),
            item.production_year
                .filter(|&y| y > 0)
                .map(|year| ItemSubtitle::Year { year }),
        ),
    }
}

pub(super) fn optional_user_avatar_url(
    base_url: &str,
    user_id: &str,
    primary_image_tag: Option<&str>,
) -> Option<String> {
    non_empty_trimmed(primary_image_tag).map(|tag| user_avatar_url(base_url, user_id, &tag))
}

fn user_avatar_url(base_url: &str, user_id: &str, tag: &str) -> String {
    let width = USER_AVATAR_WIDTH_PX.to_string();
    append_query(
        &format!("{base_url}/Users/{user_id}/Images/Primary"),
        &[
            ("maxWidth", width.as_str()),
            ("quality", "90"),
            ("format", "webp"),
            ("tag", tag),
        ],
    )
}

fn image_url(base_url: &str, item_id: &str, path: &str, width: u32, tag: &str) -> String {
    image_url_with_quality(base_url, item_id, path, width, DEFAULT_IMAGE_QUALITY, tag)
}

fn image_url_with_quality(
    base_url: &str,
    item_id: &str,
    path: &str,
    width: u32,
    quality: &str,
    tag: &str,
) -> String {
    let width = width.to_string();
    append_query(
        &format!("{base_url}/Items/{item_id}/Images/{path}"),
        &[
            ("maxWidth", width.as_str()),
            ("quality", quality),
            ("format", "webp"),
            ("tag", tag),
        ],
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
                item.series_id
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())?,
                "Primary",
                item.series_primary_image_tag
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())?,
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
                { "Id": "l3", "Name": "Collections", "CollectionType": "boxsets" },
                { "Id": "l4", "Name": "Clips", "CollectionType": "homevideos" },
                { "Id": "l5", "Name": "Audio", "CollectionType": "music" },
                { "Id": "l6", "Name": "Mixed" }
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
                LibraryKind::Collections,
                LibraryKind::Other,
                LibraryKind::Other,
                LibraryKind::Other,
            ]
        );
        assert!(items[2].collection_type.unwrap().is_video());
        assert!(!items[4].collection_type.unwrap().is_video());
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
                    "PlaybackPositionTicks": 14_400_000_000_u64,
                    "IsFavorite": true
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
        assert_eq!(
            card.subtitle,
            Some(ItemSubtitle::Episode {
                season_number: Some(5),
                episode_number: Some(14),
                episode_title: Some("Ozymandias".into()),
            })
        );
        assert_eq!(
            card.metadata,
            ItemMetadata {
                year: None,
                runtime_minutes: Some(48),
                community_rating: Some(9.9),
                critic_rating: None,
                official_rating: Some("TV-MA".into()),
            }
        );
        assert_eq!(
            card.badge,
            Some(CardBadge::RemainingMinutes { minutes: 24 })
        );
        assert_eq!(card.kind, MediaKind::Episode);
        assert_eq!(card.click_action, CardClickAction::OpenDetail);
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Backdrop/0?maxWidth=560&quality=85&format=webp&tag=bdtag"
            )
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Backdrop/0?maxWidth=1280&quality=85&format=webp&tag=bdtag"
            )
        );
        assert_eq!(card.progress_fraction, Some(0.5));
        assert!(card.can_resume);
        assert_eq!(card.series_id.as_deref(), Some("series-1"));
        assert_eq!(card.series_name.as_deref(), Some("Breaking Bad"));
        assert!(!card.is_played);
        assert!(card.is_favorite);
    }

    #[test]
    fn maps_episode_poster_card_with_series_primary_and_fallback() {
        let with_series_poster = json!({
            "Id": "ep-1",
            "Name": "Pilot",
            "Type": "Episode",
            "SeriesName": "Andor",
            "SeriesId": "series-1",
            "SeriesPrimaryImageTag": "series-p1",
            "ImageTags": { "Primary": "ep-still-1" },
            "ParentBackdropItemId": "series-1",
            "ParentBackdropImageTags": ["bdtag"]
        })
        .to_string();
        let card = map_card(
            "https://jf.local",
            decode(&with_series_poster).unwrap(),
            CardAspect::Poster,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Primary?maxWidth=260&quality=85&format=webp&tag=series-p1"
            )
        );

        let without_series_poster = json!({
            "Id": "ep-2",
            "Name": "Episode 2",
            "Type": "Episode",
            "SeriesName": "Andor",
            "SeriesId": "series-1",
            "ImageTags": { "Primary": "ep-still-2" }
        })
        .to_string();
        let fallback_card = map_card(
            "https://jf.local",
            decode(&without_series_poster).unwrap(),
            CardAspect::Poster,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            fallback_card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/ep-2/Images/Primary?maxWidth=260&quality=85&format=webp&tag=ep-still-2"
            )
        );
    }

    #[test]
    fn maps_episode_detail_poster_with_series_primary_and_fallback() {
        let with_series_poster = json!({
            "Id": "ep-1",
            "Name": "Pilot",
            "Type": "Episode",
            "SeriesName": "Andor",
            "SeriesId": "series-1",
            "SeriesPrimaryImageTag": "series-p1",
            "ImageTags": { "Primary": "ep-still-1" },
            "ParentBackdropItemId": "series-1",
            "ParentBackdropImageTags": ["bdtag"]
        })
        .to_string();
        let detail = map_item_detail(
            "https://jf.local",
            decode(&with_series_poster).unwrap(),
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            detail.poster_url.as_deref(),
            Some(
                "https://jf.local/Items/series-1/Images/Primary?maxWidth=260&quality=85&format=webp&tag=series-p1"
            )
        );

        let without_series_poster = json!({
            "Id": "ep-2",
            "Name": "Episode 2",
            "Type": "Episode",
            "SeriesName": "Andor",
            "SeriesId": "series-1",
            "ImageTags": { "Primary": "ep-still-2" }
        })
        .to_string();
        let fallback_detail = map_item_detail(
            "https://jf.local",
            decode(&without_series_poster).unwrap(),
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            fallback_detail.poster_url.as_deref(),
            Some(
                "https://jf.local/Items/ep-2/Images/Primary?maxWidth=260&quality=85&format=webp&tag=ep-still-2"
            )
        );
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
        assert_eq!(card.subtitle, Some(ItemSubtitle::Year { year: 2021 }));
        assert_eq!(
            card.metadata,
            ItemMetadata {
                year: Some(2021),
                runtime_minutes: Some(155),
                community_rating: Some(8.0),
                critic_rating: None,
                official_rating: Some("PG-13".into()),
            }
        );
        assert_eq!(card.click_action, CardClickAction::OpenDetail);
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-1/Images/Primary?maxWidth=300&quality=85&format=webp&tag=ptag"
            )
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-1/Images/Backdrop/0?maxWidth=960&quality=85&format=webp&tag=btag"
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
                "UserData": { "Played": false, "IsFavorite": true, "PlaybackPositionTicks": 6_000_000_000_u64 }
            }]
        })
        .to_string();
        let episodes = decode::<RawItemsResponse>(&episodes_json).unwrap().items;

        let overview = map_series_overview(
            "https://jf.local",
            series,
            seasons,
            selected,
            None,
            episodes,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(overview.title, "Andor");
        assert_eq!(
            overview.metadata,
            ItemMetadata {
                year: Some(2022),
                runtime_minutes: None,
                community_rating: Some(8.4),
                critic_rating: None,
                official_rating: Some("TV-14".into()),
            }
        );
        assert_eq!(
            overview.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-1/Images/Backdrop/0?maxWidth=1280&quality=85&format=webp&tag=sbd"
            )
        );
        assert_eq!(overview.seasons.len(), 3);
        assert_eq!(overview.seasons[2].episode_count, Some(12));
        assert_eq!(overview.selected_season_id.as_deref(), Some("s2"));
        assert_eq!(overview.focus_episode_id.as_deref(), Some("ep-201"));
        assert_eq!(overview.episodes.len(), 1);
        assert_eq!(overview.episodes[0].season_number, Some(2));
        assert_eq!(overview.episodes[0].episode_number, Some(1));
        assert_eq!(
            overview.episodes[0].metadata,
            ItemMetadata {
                year: None,
                runtime_minutes: Some(50),
                community_rating: None,
                critic_rating: None,
                official_rating: None,
            }
        );
        assert_eq!(overview.episodes[0].progress_fraction, Some(0.2));
        assert_eq!(overview.episodes[0].resume_position_ms, 600_000);
        assert_eq!(overview.episodes[0].remaining_minutes, Some(40));
        assert!(overview.episodes[0].can_resume);
        assert!(!overview.episodes[0].is_played);
        assert!(overview.episodes[0].is_favorite);
        assert_eq!(
            overview.episodes[0].image_url.as_deref(),
            Some(
                "https://jf.local/Items/ep-201/Images/Primary?maxWidth=560&quality=85&format=webp&tag=epstill"
            )
        );
    }

    #[test]
    fn resolves_series_target_and_focus_episode_across_all_precedence_levels() {
        let seasons: Vec<RawBaseItem> = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    { "Id": "s0", "Name": "Specials", "Type": "Season", "IndexNumber": 0, "UserData": { "Played": false } },
                    { "Id": "s1", "Name": "Season 1", "Type": "Season", "IndexNumber": 1, "UserData": { "Played": true, "UnplayedItemCount": 0 } },
                    { "Id": "s2", "Name": "Season 2", "Type": "Season", "IndexNumber": 2, "UserData": { "Played": false, "UnplayedItemCount": 5 } },
                    { "Id": "s3", "Name": "Season 3", "Type": "Season", "IndexNumber": 3, "UserData": { "Played": false, "UnplayedItemCount": 10 } }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;
        let episode = |id: &str, season_id: Option<&str>| -> RawBaseItem {
            decode(
                &json!({
                    "Id": id,
                    "Name": id,
                    "Type": "Episode",
                    "SeasonId": season_id
                })
                .to_string(),
            )
            .unwrap()
        };

        let resumable_s3 = episode("ep-307", Some("s3"));
        let next_up_s2 = episode("ep-205", Some("s2"));
        let latest_s1 = episode("ep-110", Some("s1"));
        let orphan_resumable = episode("ep-orphan", Some("s-missing"));
        let no_season_resumable = episode("ep-noseason", None);

        assert_eq!(
            resolve_series_target(
                &seasons,
                Some(&resumable_s3),
                Some(&next_up_s2),
                Some(&latest_s1),
            ),
            (Some("s3".into()), Some("ep-307".into()))
        );

        assert_eq!(
            resolve_series_target(
                &seasons,
                Some(&orphan_resumable),
                Some(&next_up_s2),
                Some(&latest_s1),
            ),
            (Some("s2".into()), Some("ep-205".into()))
        );
        assert_eq!(
            resolve_series_target(
                &seasons,
                Some(&no_season_resumable),
                Some(&next_up_s2),
                Some(&latest_s1),
            ),
            (Some("s2".into()), Some("ep-205".into()))
        );

        assert_eq!(
            resolve_series_target(&seasons, None, None, Some(&latest_s1)),
            (Some("s1".into()), Some("ep-110".into()))
        );

        assert_eq!(
            resolve_series_target(&seasons, None, None, None),
            (Some("s2".into()), None)
        );

        let mixed_episodes = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    { "Id": "ep-1", "Name": "One", "Type": "Episode", "UserData": { "Played": true } },
                    { "Id": "ep-2", "Name": "Two", "Type": "Episode", "UserData": { "Played": false } },
                    { "Id": "ep-3", "Name": "Three", "Type": "Episode", "UserData": { "Played": false } }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;
        assert_eq!(
            resolve_focus_episode_id(&mixed_episodes, Some("ep-3")).as_deref(),
            Some("ep-3")
        );
        assert_eq!(
            resolve_focus_episode_id(&mixed_episodes, Some("ep-deleted")).as_deref(),
            Some("ep-2")
        );
        assert_eq!(
            resolve_focus_episode_id(&mixed_episodes, None).as_deref(),
            Some("ep-2")
        );

        let all_played = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    { "Id": "ep-1", "Name": "One", "Type": "Episode", "UserData": { "Played": true } },
                    { "Id": "ep-2", "Name": "Two", "Type": "Episode", "UserData": { "Played": true } }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;
        assert_eq!(
            resolve_focus_episode_id(&all_played, None).as_deref(),
            Some("ep-1")
        );
        assert_eq!(resolve_focus_episode_id(&[], None), None);
    }

    #[test]
    fn maps_episode_resume_position_and_remaining_minutes() {
        let partial: RawBaseItem = decode(
            &json!({
                "Id": "ep-partial",
                "Name": "Halfway",
                "Type": "Episode",
                "ParentIndexNumber": 3,
                "IndexNumber": 7,
                "RunTimeTicks": 21_200_000_000_u64,
                "UserData": {
                    "PlaybackPositionTicks": 8_600_000_000_u64,
                    "Played": false
                }
            })
            .to_string(),
        )
        .unwrap();
        let partial_ep = map_episode_item(
            "https://jf.local",
            partial,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(partial_ep.resume_position_ms, 860_000);
        assert_eq!(partial_ep.remaining_minutes, Some(21));
        assert!(partial_ep.can_resume);
        assert!(!partial_ep.is_played);
        assert!(partial_ep.progress_fraction.is_some());

        let played: RawBaseItem = decode(
            &json!({
                "Id": "ep-played",
                "Name": "Done",
                "Type": "Episode",
                "RunTimeTicks": 24_000_000_000_u64,
                "UserData": {
                    "PlaybackPositionTicks": 0_u64,
                    "Played": true
                }
            })
            .to_string(),
        )
        .unwrap();
        let played_ep = map_episode_item(
            "https://jf.local",
            played,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(played_ep.resume_position_ms, 0);
        assert_eq!(played_ep.remaining_minutes, None);
        assert_eq!(played_ep.progress_fraction, None);
        assert!(!played_ep.can_resume);
        assert!(played_ep.is_played);

        let no_runtime: RawBaseItem = decode(
            &json!({
                "Id": "ep-no-rt",
                "Name": "Unknown Duration",
                "Type": "Episode",
                "UserData": {
                    "PlaybackPositionTicks": 3_000_000_000_u64,
                    "PlayedPercentage": 50.0,
                    "Played": false
                }
            })
            .to_string(),
        )
        .unwrap();
        let no_runtime_ep = map_episode_item(
            "https://jf.local",
            no_runtime,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(no_runtime_ep.resume_position_ms, 300_000);
        assert_eq!(no_runtime_ep.remaining_minutes, None);
        assert_eq!(no_runtime_ep.progress_fraction, Some(0.5));
        assert!(no_runtime_ep.can_resume);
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
        assert_eq!(card.badge, Some(CardBadge::UnwatchedCount { count: 9 }));
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-7/Images/Primary?maxWidth=260&quality=85&format=webp&tag=sp7"
            )
        );
        assert_eq!(
            card.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-7/Images/Backdrop/0?maxWidth=1280&quality=85&format=webp&tag=sb7"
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
            "UserData": { "PlaybackPositionTicks": 12_000_000_000_u64, "Played": false, "IsFavorite": true }
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let detail = map_item_detail(
            "https://jf.local",
            item,
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(detail.title, "Blade Runner 2049");
        assert_eq!(detail.subtitle, Some(ItemSubtitle::Year { year: 2017 }));
        assert_eq!(
            detail.metadata,
            ItemMetadata {
                year: Some(2017),
                runtime_minutes: Some(164),
                community_rating: Some(8.0),
                critic_rating: None,
                official_rating: Some("R".into()),
            }
        );
        assert_eq!(detail.resume_position_ms, 1_200_000);
        assert!(detail.can_start_over);
        assert!(!detail.is_played);
        assert!(detail.is_favorite);
        assert_eq!(detail.tagline, None);
        assert!(detail.genres.is_empty());
        assert!(detail.directors.is_empty());
        assert!(detail.writers.is_empty());
        assert!(detail.cast.is_empty());
        assert_eq!(detail.media_badges, MediaBadges::default());
        assert!((detail.progress_fraction.unwrap() - (12.0 / 98.4)).abs() < 0.001);
        assert_eq!(
            detail.poster_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-42/Images/Primary?maxWidth=260&quality=85&format=webp&tag=p42"
            )
        );
        assert_eq!(
            detail.backdrop_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-42/Images/Backdrop/0?maxWidth=1280&quality=85&format=webp&tag=b42"
            )
        );
    }

    #[test]
    fn maps_item_detail_tagline_genres_people_badges_and_progress() {
        let mut raw_people = vec![
            json!({
                "Id": "dir-1",
                "Name": "Denis Villeneuve",
                "Type": "Director",
                "PrimaryImageTag": "dirtag"
            }),
            json!({
                "Id": "dir-1",
                "Name": "Denis Villeneuve",
                "Type": "Writer"
            }),
            json!({
                "Id": "wri-1",
                "Name": "Hampton Fancher",
                "Type": "Writer",
                "Role": "   "
            }),
            json!({
                "Id": "comp-1",
                "Name": "Hans Zimmer",
                "Type": "Composer"
            }),
            json!({
                "Id": "act-0",
                "Name": "Ryan Gosling",
                "Role": "  Officer K ",
                "Type": "Actor",
                "PrimaryImageTag": "ktag"
            }),
            json!({
                "Id": "act-0",
                "Name": "Ryan Gosling",
                "Role": "Duplicate",
                "Type": "Actor"
            }),
        ];
        for i in 1..=14 {
            raw_people.push(json!({
                "Id": format!("act-{i}"),
                "Name": format!("Actor {i}"),
                "Role": format!("Role {i}"),
                "Type": "Actor"
            }));
        }

        let item_json = json!({
            "Id": "mov-2049",
            "Name": "Blade Runner 2049",
            "Type": "Movie",
            "ProductionYear": 2017,
            "RunTimeTicks": 100_000_000_000_u64,
            "Taglines": ["   ", "  The key to the future is finally unearthed.  ", "Second tagline"],
            "Genres": [" Sci-Fi ", "", "sci-fi", "Drama", "Thriller", "Mystery", "Action", "Adventure"],
            "People": raw_people,
            "MediaSources": [{
                "Id": "src-1",
                "DefaultAudioStreamIndex": 2,
                "MediaStreams": [
                    {
                        "Index": 0,
                        "Type": "Video",
                        "Width": 3840,
                        "Height": 2160,
                        "VideoRange": "HDR",
                        "VideoRangeType": "HDR10",
                        "IsDefault": true
                    },
                    {
                        "Index": 1,
                        "Type": "Audio",
                        "Codec": "aac",
                        "Channels": 2,
                        "IsDefault": true
                    },
                    {
                        "Index": 2,
                        "Type": "Audio",
                        "Codec": "eac3",
                        "Channels": 6,
                        "IsDefault": false
                    },
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip"
                    }
                ]
            }],
            "UserData": {
                "PlayedPercentage": 35.0,
                "PlaybackPositionTicks": 35_000_000_000_u64,
                "Played": false,
                "IsFavorite": false
            }
        })
        .to_string();

        let item: RawBaseItem = decode(&item_json).unwrap();
        let detail = map_item_detail(
            "https://jf.local",
            item,
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );

        assert_eq!(
            detail.tagline.as_deref(),
            Some("The key to the future is finally unearthed.")
        );
        assert_eq!(
            detail.genres,
            vec!["Sci-Fi", "Drama", "Thriller", "Mystery", "Action"]
        );

        assert_eq!(detail.directors, vec!["Denis Villeneuve"]);
        assert_eq!(detail.writers, vec!["Denis Villeneuve", "Hampton Fancher"]);
        assert_eq!(detail.cast.len(), 12);
        assert_eq!(
            detail.cast[0],
            PersonCredit {
                id: "act-0".into(),
                name: "Ryan Gosling".into(),
                role: Some("Officer K".into()),
                image_url: Some(
                    "https://jf.local/Items/act-0/Images/Primary?maxWidth=240&quality=85&format=webp&tag=ktag"
                        .into()
                ),
                initials: "RG".into(),
            }
        );
        assert_eq!(detail.cast[1].image_url, None);
        assert_eq!(detail.cast[1].initials, "A1");
        assert_eq!(detail.cast[11].id, "act-11");

        assert_eq!(
            detail.media_badges,
            MediaBadges {
                resolution: Some(VideoResolutionTier::Uhd4k),
                video_range: Some("HDR10".into()),
                audio_codec: Some("EAC3".into()),
                audio_channels: Some(AudioChannelLayout::Surround51),
                has_subtitles: true,
            }
        );
        assert_eq!(detail.progress_fraction, Some(0.35));
    }

    #[test]
    fn maps_media_badges_omitting_sdr_and_normalizing_hdr_variants() {
        let sdr_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-sdr",
                "Name": "Classic",
                "Type": "Movie",
                "MediaSources": [{
                    "Id": "src-sdr",
                    "MediaStreams": [
                        {
                            "Index": 0,
                            "Type": "Video",
                            "Width": 1920,
                            "Height": 1080,
                            "VideoRange": "SDR",
                            "VideoRangeType": "SDR"
                        },
                        {
                            "Index": 1,
                            "Type": "Audio",
                            "Codec": "aac",
                            "Channels": 2
                        }
                    ]
                }]
            })
            .to_string(),
        )
        .unwrap();

        let sdr_detail = map_item_detail(
            "https://jf.local",
            sdr_item,
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            sdr_detail.media_badges,
            MediaBadges {
                resolution: Some(VideoResolutionTier::Hd1080p),
                video_range: None,
                audio_codec: Some("AAC".into()),
                audio_channels: Some(AudioChannelLayout::Stereo),
                has_subtitles: false,
            }
        );

        assert_eq!(
            normalize_video_range(Some("DOVIWithHDR10"), Some("HDR")).as_deref(),
            Some("DOVI")
        );
        assert_eq!(
            normalize_video_range(Some("HDR10Plus"), Some("HDR")).as_deref(),
            Some("HDR10+")
        );
        assert_eq!(
            normalize_video_range(Some("HLG"), Some("HDR")).as_deref(),
            Some("HLG")
        );
        assert_eq!(
            normalize_video_range(Some("Unknown"), Some("HDR")).as_deref(),
            Some("HDR")
        );
        assert_eq!(normalize_video_range(Some("SDR"), Some("SDR")), None);
        assert_eq!(
            normalize_video_range(Some("DOVIInvalid"), Some("HDR")),
            None
        );
    }

    #[test]
    fn maps_cropped_4k_badges_caps_crew_and_ignores_null_people() {
        let mut raw_people = vec![
            json!({ "Id": null, "Name": "Missing Id", "Type": "Actor" }),
            json!({ "Id": "p-null-name", "Name": null, "Type": "Director" }),
            json!({ "Id": null, "Name": null, "Type": "Writer" }),
        ];
        for i in 1..=7 {
            raw_people.push(json!({
                "Id": format!("dir-{i}"),
                "Name": format!("Director {i}"),
                "Type": "Director"
            }));
            raw_people.push(json!({
                "Id": format!("wri-{i}"),
                "Name": format!("Writer {i}"),
                "Type": "Writer"
            }));
        }
        raw_people.push(json!({
            "Id": "dir-1",
            "Name": "Director 1",
            "Type": "Director"
        }));

        let item: RawBaseItem = decode(
            &json!({
                "Id": "mov-scope",
                "Name": "Cinemascope",
                "Type": "Movie",
                "People": raw_people,
                "MediaSources": [{
                    "Id": "src-scope",
                    "MediaStreams": [{
                        "Index": 0,
                        "Type": "Video",
                        "Width": 3840,
                        "Height": 1600,
                        "VideoRangeType": "HDR10"
                    }]
                }]
            })
            .to_string(),
        )
        .unwrap();

        let detail = map_item_detail(
            "https://jf.local",
            item,
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            detail.media_badges,
            MediaBadges {
                resolution: Some(VideoResolutionTier::Uhd4k),
                video_range: Some("HDR10".into()),
                audio_codec: None,
                audio_channels: None,
                has_subtitles: false,
            }
        );

        assert_eq!(
            detail.directors,
            vec![
                "Director 1",
                "Director 2",
                "Director 3",
                "Director 4",
                "Director 5",
            ]
        );
        assert_eq!(
            detail.writers,
            vec!["Writer 1", "Writer 2", "Writer 3", "Writer 4", "Writer 5"]
        );
    }

    fn default_playback_context() -> PlaybackContext<'static> {
        PlaybackContext {
            base_url: "https://jf.local",
            device_id: "dev-1",
            auth_header: "MediaBrowser ...",
            image_widths: DisplayProfile::Tv.image_widths(),
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: None,
            force_transcode: false,
            previous_episode: None,
            next_episode: None,
            segments: Vec::new(),
        }
    }

    #[test]
    fn resolves_direct_play_plan_with_tracks_stream_info_and_bitrate_options() {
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
                "Bitrate": 25_000_000,
                "SupportsDirectPlay": true,
                "SupportsDirectStream": true,
                "DefaultAudioStreamIndex": 1,
                "DefaultSubtitleStreamIndex": 3,
                "MediaStreams": [
                    {
                        "Index": 0,
                        "Type": "Video",
                        "Codec": "hevc",
                        "Width": 3840,
                        "Height": 2160,
                        "AverageFrameRate": 23.976,
                        "RealFrameRate": 24.0,
                        "VideoRange": "HDR",
                        "VideoRangeType": "HDR10",
                        "BitRate": 22_000_000,
                        "IsDefault": true
                    },
                    {
                        "Index": 1,
                        "Type": "Audio",
                        "Codec": "eac3",
                        "Language": "eng",
                        "DisplayTitle": "English Dolby Digital+ 5.1",
                        "Channels": 6,
                        "ChannelLayout": "5.1",
                        "IsDefault": true
                    },
                    {
                        "Index": 2,
                        "Type": "Audio",
                        "Codec": "aac",
                        "Language": "jpn",
                        "Title": "Commentary",
                        "Channels": 2,
                        "ChannelLayout": "stereo",
                        "IsDefault": false
                    },
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "DisplayTitle": "English",
                        "IsDefault": true,
                        "IsForced": false,
                        "IsExternal": true,
                        "DeliveryMethod": "External",
                        "DeliveryUrl": "/Videos/mov-42/src-42/Subtitles/3/0/Stream.srt"
                    },
                    {
                        "Index": 4,
                        "Type": "Subtitle",
                        "Codec": "ass",
                        "Language": "spa",
                        "Title": "Spanish ASS",
                        "IsDefault": false,
                        "IsForced": true,
                        "IsExternal": false,
                        "DeliveryMethod": "Embed"
                    },
                    {
                        "Index": 5,
                        "Type": "Subtitle",
                        "Codec": "pgssub",
                        "Language": "eng",
                        "IsDefault": false,
                        "IsForced": false,
                        "IsExternal": false,
                        "DeliveryMethod": "Encode"
                    },
                    {
                        "Index": 6,
                        "Type": "Subtitle",
                        "Codec": "dvdsub",
                        "Language": "fra",
                        "DisplayTitle": "French VobSub",
                        "IsExternal": false,
                        "DeliveryMethod": "Encode"
                    }
                ]
            }]
        })
        .to_string();
        let playback_info = decode(&playback_json).unwrap();

        let plan = map_playback_plan(default_playback_context(), &item, playback_info).unwrap();
        assert_eq!(plan.mode, PlaybackMode::OnlineDirectPlay);
        assert_eq!(
            plan.stream_url,
            "https://jf.local/Videos/mov-42/stream?Static=true&MediaSourceId=src-42&DeviceId=dev-1"
        );
        assert_eq!(plan.resume_position_ms, 120_000);
        assert_eq!(plan.duration_ms, Some(9_800_000));
        assert_eq!(plan.selected_audio_index, Some(1));
        assert_eq!(
            plan.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );
        assert_eq!(plan.max_bitrate_bps, None);

        assert_eq!(plan.audio_tracks.len(), 2);
        assert_eq!(
            plan.audio_tracks[0],
            AudioTrack {
                index: 1,
                title: Some("English Dolby Digital+ 5.1".into()),
                language: Some("ENG".into()),
                normalized_language: Some("en".into()),
                codec: Some("EAC3".into()),
                codec_kind: Some(AudioCodec::Eac3),
                channels: Some(6),
                channel_layout: Some("5.1".into()),
                is_default: true,
            }
        );
        assert_eq!(plan.audio_tracks[1].title.as_deref(), Some("Commentary"));
        assert_eq!(plan.audio_tracks[1].language.as_deref(), Some("JPN"));
        assert_eq!(
            plan.audio_tracks[1].normalized_language.as_deref(),
            Some("ja")
        );
        assert_eq!(plan.audio_tracks[1].codec.as_deref(), Some("AAC"));
        assert_eq!(plan.audio_tracks[1].codec_kind, Some(AudioCodec::Aac));

        assert_eq!(plan.subtitle_tracks.len(), 4);
        assert_eq!(
            plan.subtitle_tracks[0],
            SubtitleTrack {
                index: 3,
                title: Some("English".into()),
                language: Some("ENG".into()),
                normalized_language: Some("en".into()),
                codec: Some("SUBRIP".into()),
                codec_kind: Some(SubtitleCodec::Srt),
                mime_type: Some("application/x-subrip".into()),
                url: Some("https://jf.local/Videos/mov-42/src-42/Subtitles/3/0/Stream.srt".into()),
                is_default: true,
                is_forced: false,
                is_text: true,
                direct_play_supported: true,
                delivery: SubtitleDelivery::External,
            }
        );
        assert_eq!(
            plan.subtitle_tracks[1].title.as_deref(),
            Some("Spanish ASS")
        );
        assert_eq!(plan.subtitle_tracks[1].language.as_deref(), Some("SPA"));
        assert_eq!(
            plan.subtitle_tracks[1].normalized_language.as_deref(),
            Some("es")
        );
        assert_eq!(plan.subtitle_tracks[1].codec.as_deref(), Some("ASS"));
        assert_eq!(plan.subtitle_tracks[1].codec_kind, Some(SubtitleCodec::Ass));
        assert!(plan.subtitle_tracks[1].is_forced);
        assert!(plan.subtitle_tracks[1].is_text);
        assert!(plan.subtitle_tracks[1].direct_play_supported);
        assert_eq!(plan.subtitle_tracks[1].delivery, SubtitleDelivery::Embedded);
        assert_eq!(plan.subtitle_tracks[1].url, None);
        assert_eq!(plan.subtitle_tracks[1].mime_type, None);

        assert_eq!(plan.subtitle_tracks[2].title, None);
        assert_eq!(plan.subtitle_tracks[2].codec_kind, Some(SubtitleCodec::Pgs));
        assert!(!plan.subtitle_tracks[2].is_text);
        assert!(plan.subtitle_tracks[2].direct_play_supported);
        assert_eq!(plan.subtitle_tracks[2].delivery, SubtitleDelivery::BurnedIn);
        assert_eq!(
            plan.subtitle_tracks[3].codec_kind,
            Some(SubtitleCodec::VobSub)
        );
        assert_eq!(
            plan.subtitle_tracks[3].normalized_language.as_deref(),
            Some("fr")
        );
        assert!(!plan.subtitle_tracks[3].is_text);
        assert!(plan.subtitle_tracks[3].direct_play_supported);
        assert_eq!(plan.subtitle_tracks[3].delivery, SubtitleDelivery::BurnedIn);

        assert_eq!(
            plan.media_info,
            MediaStreamInfo {
                container: Some("MKV".into()),
                source_bitrate_bps: Some(25_000_000),
                video_codec: Some("HEVC".into()),
                video_width: Some(3840),
                video_height: Some(2160),
                video_fps: Some(23.976),
                video_range: Some("HDR10".into()),
                audio_codec: Some("EAC3".into()),
                audio_channels: Some(6),
                audio_language: Some("ENG".into()),
            }
        );

        let caps: Vec<Option<u32>> = plan
            .bitrate_options
            .iter()
            .map(|o| o.max_bitrate_bps)
            .collect();
        assert_eq!(
            caps,
            vec![
                None,
                Some(20_000_000),
                Some(10_000_000),
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ]
        );
    }

    #[test]
    fn resolves_track_selection_precedence_and_stream_info_fallbacks() {
        let item_json = json!({
            "Id": "mov-2",
            "Name": "Arrival",
            "Type": "Movie"
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();

        let playback_json = json!({
            "PlaySessionId": "sess-2",
            "MediaSources": [{
                "Id": "src-2",
                "Container": "mp4",
                "SupportsDirectPlay": true,
                "MediaStreams": [
                    {
                        "Index": 0,
                        "Type": "Video",
                        "Codec": "h264",
                        "Width": 1920,
                        "Height": 1080,
                        "RealFrameRate": 24.0,
                        "VideoRange": "SDR",
                        "BitRate": 8_500_000
                    },
                    {
                        "Index": 1,
                        "Type": "Audio",
                        "Codec": "aac",
                        "Language": "eng",
                        "Channels": 2,
                        "IsDefault": false
                    },
                    {
                        "Index": 2,
                        "Type": "Audio",
                        "Codec": "ac3",
                        "Language": "deu",
                        "Channels": 6,
                        "IsDefault": true
                    },
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "vtt",
                        "Language": "eng",
                        "IsDefault": false
                    }
                ]
            }]
        })
        .to_string();

        let fallback_plan = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(fallback_plan.selected_audio_index, Some(2));
        assert_eq!(fallback_plan.selected_subtitle, SubtitleSelection::Off);
        assert_eq!(fallback_plan.media_info.container.as_deref(), Some("MP4"));
        assert_eq!(
            fallback_plan.media_info.video_codec.as_deref(),
            Some("H264")
        );
        assert_eq!(fallback_plan.media_info.source_bitrate_bps, Some(8_500_000));
        assert_eq!(fallback_plan.media_info.video_fps, Some(24.0));
        assert_eq!(fallback_plan.media_info.video_range, None);
        assert_eq!(fallback_plan.media_info.audio_codec.as_deref(), Some("AC3"));
        assert_eq!(fallback_plan.media_info.audio_channels, Some(6));
        assert_eq!(
            fallback_plan.media_info.audio_language.as_deref(),
            Some("DEU")
        );

        let explicit_plan = map_playback_plan(
            PlaybackContext {
                max_bitrate_bps: Some(6_000_000),
                audio_stream_index: Some(1),
                subtitle_selection: Some(SubtitleSelection::Track { index: 3 }),
                ..default_playback_context()
            },
            &item,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(explicit_plan.selected_audio_index, Some(1));
        assert_eq!(
            explicit_plan.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );
        assert_eq!(explicit_plan.max_bitrate_bps, Some(6_000_000));
        assert_eq!(explicit_plan.media_info.audio_codec.as_deref(), Some("AAC"));
        assert_eq!(
            explicit_plan.media_info.audio_language.as_deref(),
            Some("ENG")
        );
        let caps: Vec<Option<u32>> = explicit_plan
            .bitrate_options
            .iter()
            .map(|o| o.max_bitrate_bps)
            .collect();
        assert_eq!(
            caps,
            vec![
                None,
                Some(6_000_000),
                Some(4_000_000),
                Some(3_000_000),
                Some(2_000_000),
                Some(1_000_000),
            ]
        );

        let server_off_json = json!({
            "PlaySessionId": "sess-off",
            "MediaSources": [{
                "Id": "src-off",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "DefaultSubtitleStreamIndex": -1,
                "MediaStreams": [
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "IsDefault": true
                    }
                ]
            }]
        })
        .to_string();
        let server_off_plan = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&server_off_json).unwrap(),
        )
        .unwrap();
        assert_eq!(server_off_plan.selected_subtitle, SubtitleSelection::Off);

        let server_null_json = json!({
            "PlaySessionId": "sess-null",
            "MediaSources": [{
                "Id": "src-null",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "DefaultSubtitleStreamIndex": null,
                "MediaStreams": [
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "IsDefault": true
                    }
                ]
            }]
        })
        .to_string();
        let server_null_plan = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&server_null_json).unwrap(),
        )
        .unwrap();
        assert_eq!(server_null_plan.selected_subtitle, SubtitleSelection::Off);

        let server_omitted_json = json!({
            "PlaySessionId": "sess-omitted",
            "MediaSources": [{
                "Id": "src-omitted",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "MediaStreams": [
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "IsDefault": true
                    }
                ]
            }]
        })
        .to_string();
        let server_omitted_plan = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&server_omitted_json).unwrap(),
        )
        .unwrap();
        assert_eq!(
            server_omitted_plan.selected_subtitle,
            SubtitleSelection::Off
        );

        let server_default_json = json!({
            "PlaySessionId": "sess-default-sub",
            "MediaSources": [{
                "Id": "src-default-sub",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "DefaultSubtitleStreamIndex": 3,
                "MediaStreams": [
                    {
                        "Index": 3,
                        "Type": "Subtitle",
                        "Codec": "subrip",
                        "Language": "eng",
                        "IsDefault": true
                    }
                ]
            }]
        })
        .to_string();
        let server_default_plan = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&server_default_json).unwrap(),
        )
        .unwrap();
        assert_eq!(
            server_default_plan.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );
        let explicit_off_plan = map_playback_plan(
            PlaybackContext {
                subtitle_selection: Some(SubtitleSelection::Off),
                ..default_playback_context()
            },
            &item,
            decode(&server_default_json).unwrap(),
        )
        .unwrap();
        assert_eq!(explicit_off_plan.selected_subtitle, SubtitleSelection::Off);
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

        let plan = map_playback_plan(default_playback_context(), &item, playback_info).unwrap();
        assert_eq!(plan.mode, PlaybackMode::OnlineTranscode { is_hls: true });
        assert_eq!(plan.title, "Severance");
        assert_eq!(
            plan.subtitle,
            Some(ItemSubtitle::Episode {
                season_number: Some(1),
                episode_number: Some(1),
                episode_title: Some("Pilot".into()),
            })
        );
        assert_eq!(
            plan.stream_url,
            "https://jf.local/videos/ep-9/master.m3u8?MediaSourceId=src-9&PlaySessionId=sess-100"
        );

        let forced_json = json!({
            "PlaySessionId": "sess-101",
            "MediaSources": [{
                "Id": "src-9",
                "SupportsDirectPlay": true,
                "SupportsDirectStream": true,
                "TranscodingUrl": "/videos/ep-9/master.m3u8?MediaSourceId=src-9&PlaySessionId=sess-101"
            }]
        })
        .to_string();
        let forced_plan = map_playback_plan(
            PlaybackContext {
                force_transcode: true,
                ..default_playback_context()
            },
            &item,
            decode(&forced_json).unwrap(),
        )
        .unwrap();
        assert_eq!(
            forced_plan.mode,
            PlaybackMode::OnlineTranscode { is_hls: true }
        );
        assert_eq!(
            forced_plan.stream_url,
            "https://jf.local/videos/ep-9/master.m3u8?MediaSourceId=src-9&PlaySessionId=sess-101"
        );
    }

    #[test]
    fn selects_requested_media_source_id_with_fallback_to_first() {
        let item: RawBaseItem = decode(
            &json!({
                "Id": "mov-multi",
                "Name": "Dune",
                "Type": "Movie"
            })
            .to_string(),
        )
        .unwrap();

        let multi_source_json = json!({
            "PlaySessionId": "sess-multi",
            "MediaSources": [
                {
                    "Id": "src-1",
                    "Name": "Dune - 4K HDR",
                    "Container": "mkv",
                    "Bitrate": 24_500_000,
                    "SupportsDirectPlay": true,
                    "MediaStreams": [
                        {
                            "Index": 0,
                            "Type": "Video",
                            "Codec": "hevc",
                            "Width": 3840,
                            "Height": 2160,
                            "VideoRange": "HDR",
                            "VideoRangeType": "HDR10",
                            "IsDefault": true
                        },
                        { "Index": 1, "Type": "Audio", "Codec": "ac3", "Language": "eng" }
                    ]
                },
                {
                    "Id": "src-2",
                    "Name": "Dune - 1080p SDR",
                    "Container": "mp4",
                    "Bitrate": 8_000_000,
                    "SupportsDirectPlay": true,
                    "MediaStreams": [
                        {
                            "Index": 0,
                            "Type": "Video",
                            "Codec": "h264",
                            "Width": 1920,
                            "Height": 1080,
                            "VideoRange": "SDR",
                            "IsDefault": true
                        },
                        { "Index": 2, "Type": "Audio", "Codec": "aac", "Language": "ger" }
                    ]
                }
            ]
        })
        .to_string();

        let matched = map_playback_plan(
            PlaybackContext {
                media_source_id: Some(" src-2 "),
                ..default_playback_context()
            },
            &item,
            decode(&multi_source_json).unwrap(),
        )
        .unwrap();
        assert_eq!(matched.media_source_id, "src-2");
        assert!(matched.stream_url.contains("MediaSourceId=src-2"));
        assert_eq!(matched.audio_tracks.len(), 1);
        assert_eq!(matched.audio_tracks[0].index, 2);
        assert_eq!(
            matched.audio_tracks[0].normalized_language.as_deref(),
            Some("de")
        );
        assert_eq!(
            matched.media_versions,
            vec![
                MediaVersionOption {
                    id: "src-1".into(),
                    name: "Dune - 4K HDR".into(),
                    resolution: Some(VideoResolutionTier::Uhd4k),
                    video_range: Some("HDR10".into()),
                    video_codec: Some("HEVC".into()),
                    container: Some("MKV".into()),
                    bitrate_bps: Some(24_500_000),
                },
                MediaVersionOption {
                    id: "src-2".into(),
                    name: "Dune - 1080p SDR".into(),
                    resolution: Some(VideoResolutionTier::Hd1080p),
                    video_range: None,
                    video_codec: Some("H264".into()),
                    container: Some("MP4".into()),
                    bitrate_bps: Some(8_000_000),
                },
            ]
        );

        let default_first = map_playback_plan(
            default_playback_context(),
            &item,
            decode(&multi_source_json).unwrap(),
        )
        .unwrap();
        assert_eq!(default_first.media_source_id, "src-1");
        assert!(default_first.stream_url.contains("MediaSourceId=src-1"));
        assert_eq!(default_first.media_versions.len(), 2);

        let missing_fallback = map_playback_plan(
            PlaybackContext {
                media_source_id: Some("src-missing"),
                ..default_playback_context()
            },
            &item,
            decode(&multi_source_json).unwrap(),
        )
        .unwrap();
        assert_eq!(missing_fallback.media_source_id, "src-1");
        assert!(missing_fallback.stream_url.contains("MediaSourceId=src-1"));
    }

    #[test]
    fn maps_multi_version_options_on_detail_and_preserves_all_versions_when_playback_info_filters()
    {
        let item: RawBaseItem = decode(
            &json!({
                "Id": "mov-2049",
                "Name": "Blade Runner 2049",
                "Type": "Movie",
                "MediaSources": [
                    {
                        "Id": "  ",
                        "Name": "Blank Id Ignored",
                        "Container": "mkv"
                    },
                    {
                        "Id": " src-4k ",
                        "Name": "  Blade Runner - 4K DoVi  ",
                        "Container": " mkv ",
                        "Bitrate": 62_400_000,
                        "Size": 48_000_000_000_u64,
                        "MediaStreams": [
                            {
                                "Index": 0,
                                "Type": "Video",
                                "Codec": " hevc ",
                                "Width": 3840,
                                "Height": 1600,
                                "VideoRange": "HDR",
                                "VideoRangeType": "DOVIWithHDR10",
                                "IsDefault": true
                            }
                        ]
                    },
                    {
                        "Id": "src-4k",
                        "Name": "Duplicate Id Ignored",
                        "Container": "mp4"
                    },
                    {
                        "Id": "src-1080p",
                        "Name": "   ",
                        "Container": "mp4",
                        "Bitrate": 0,
                        "MediaStreams": [
                            {
                                "Index": 0,
                                "Type": "Video",
                                "Codec": "h264",
                                "Width": 1920,
                                "Height": 800,
                                "BitRate": 9_500_000,
                                "VideoRange": "SDR"
                            }
                        ]
                    },
                    {
                        "Id": "src-bare",
                        "MediaStreams": []
                    }
                ]
            })
            .to_string(),
        )
        .unwrap();

        let filtered_playback_info: RawPlaybackInfoResponse = decode(
            &json!({
                "PlaySessionId": "sess-filtered",
                "MediaSources": [
                    {
                        "Id": "src-1080p",
                        "Name": "1080p SDR",
                        "Container": "mp4",
                        "Bitrate": 9_500_000,
                        "SupportsDirectPlay": true,
                        "MediaStreams": [
                            {
                                "Index": 0,
                                "Type": "Video",
                                "Codec": "h264",
                                "Width": 1920,
                                "Height": 800,
                                "VideoRange": "SDR"
                            }
                        ]
                    }
                ]
            })
            .to_string(),
        )
        .unwrap();

        let plan = map_playback_plan(
            PlaybackContext {
                media_source_id: Some("src-1080p"),
                ..default_playback_context()
            },
            &item,
            filtered_playback_info,
        )
        .unwrap();
        assert_eq!(plan.media_source_id, "src-1080p");
        assert_eq!(
            plan.media_versions,
            vec![
                MediaVersionOption {
                    id: "src-4k".into(),
                    name: "Blade Runner - 4K DoVi".into(),
                    resolution: Some(VideoResolutionTier::Uhd4k),
                    video_range: Some("DOVI".into()),
                    video_codec: Some("HEVC".into()),
                    container: Some("MKV".into()),
                    bitrate_bps: Some(62_400_000),
                },
                MediaVersionOption {
                    id: "src-1080p".into(),
                    name: "1080p SDR".into(),
                    resolution: Some(VideoResolutionTier::Hd1080p),
                    video_range: None,
                    video_codec: Some("H264".into()),
                    container: Some("MP4".into()),
                    bitrate_bps: Some(9_500_000),
                },
                MediaVersionOption {
                    id: "src-bare".into(),
                    name: "src-bare".into(),
                    resolution: None,
                    video_range: None,
                    video_codec: None,
                    container: None,
                    bitrate_bps: None,
                },
            ]
        );

        let detail = map_item_detail(
            "https://jf.local",
            item,
            Vec::new(),
            Vec::new(),
            None,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(
            detail.media_versions,
            vec![
                MediaVersionOption {
                    id: "src-4k".into(),
                    name: "Blade Runner - 4K DoVi".into(),
                    resolution: Some(VideoResolutionTier::Uhd4k),
                    video_range: Some("DOVI".into()),
                    video_codec: Some("HEVC".into()),
                    container: Some("MKV".into()),
                    bitrate_bps: Some(62_400_000),
                },
                MediaVersionOption {
                    id: "src-1080p".into(),
                    name: "H264 (MP4)".into(),
                    resolution: Some(VideoResolutionTier::Hd1080p),
                    video_range: None,
                    video_codec: Some("H264".into()),
                    container: Some("MP4".into()),
                    bitrate_bps: Some(9_500_000),
                },
                MediaVersionOption {
                    id: "src-bare".into(),
                    name: "src-bare".into(),
                    resolution: None,
                    video_range: None,
                    video_codec: None,
                    container: None,
                    bitrate_bps: None,
                },
            ]
        );
    }

    #[test]
    fn classifies_text_bitmap_and_direct_play_subtitle_codecs() {
        for codec in [
            "srt", "subrip", "vtt", "webvtt", "ass", "ssa", "ttml", "mov_text", "tx3g", "SRT",
        ] {
            let kind = parse_subtitle_codec(codec);
            assert!(kind.is_some(), "expected parsed subtitle codec: {codec}");
            assert!(
                is_text_subtitle_codec(kind, Some(codec), None),
                "expected text codec: {codec}"
            );
            assert!(is_direct_play_subtitle_supported(
                false, true, None, None, kind
            ));
        }
        for codec in [
            "pgssub",
            "pgs",
            "hdmv_pgs_subtitle",
            "dvdsub",
            "vobsub",
            "dvd_subtitle",
            "PGSSUB",
        ] {
            let kind = parse_subtitle_codec(codec);
            assert!(matches!(
                kind,
                Some(SubtitleCodec::Pgs | SubtitleCodec::VobSub)
            ));
            assert!(
                !is_text_subtitle_codec(kind, Some(codec), None),
                "expected bitmap codec: {codec}"
            );
            assert!(is_direct_play_subtitle_supported(
                false, false, None, None, kind
            ));
            assert!(!is_direct_play_subtitle_supported(
                true,
                false,
                Some("https://jf.local/sub.sup"),
                None,
                kind
            ));
        }
        for codec in ["dvbsub", "xsub"] {
            assert_eq!(parse_subtitle_codec(codec), None);
            assert!(!is_text_subtitle_codec(None, Some(codec), None));
            assert!(!is_direct_play_subtitle_supported(
                false, false, None, None, None
            ));
        }
        assert!(is_text_subtitle_codec(None, None, Some("text/vtt")));
        assert!(!is_text_subtitle_codec(None, None, None));
        assert!(is_direct_play_subtitle_supported(
            true,
            true,
            Some("https://jf.local/sub.ass"),
            Some("text/x-ssa"),
            Some(SubtitleCodec::Ass),
        ));
        assert!(!is_direct_play_subtitle_supported(
            true,
            true,
            None,
            Some("text/x-ssa"),
            Some(SubtitleCodec::Ass),
        ));
        assert!(!is_direct_play_subtitle_supported(
            true,
            true,
            Some("https://jf.local/sub.ass"),
            None,
            Some(SubtitleCodec::Ass),
        ));
    }

    #[test]
    fn normalizes_languages_codecs_badges_initials_and_resume_flags() {
        assert_eq!(normalize_language_code(Some("eng")).as_deref(), Some("en"));
        assert_eq!(
            normalize_language_code(Some("  GER  ")).as_deref(),
            Some("de")
        );
        assert_eq!(normalize_language_code(Some("deu")).as_deref(), Some("de"));
        assert_eq!(normalize_language_code(Some("fre")).as_deref(), Some("fr"));
        assert_eq!(normalize_language_code(Some("fra")).as_deref(), Some("fr"));
        assert_eq!(normalize_language_code(Some("chi")).as_deref(), Some("zh"));
        assert_eq!(normalize_language_code(Some("zho")).as_deref(), Some("zh"));
        assert_eq!(
            normalize_language_code(Some("en-US")).as_deref(),
            Some("en")
        );
        assert_eq!(
            normalize_language_code(Some("pt_BR")).as_deref(),
            Some("pt")
        );
        assert_eq!(normalize_language_code(Some("iw")).as_deref(), Some("he"));
        assert_eq!(normalize_language_code(Some("mo")).as_deref(), Some("ro"));
        assert_eq!(normalize_language_code(Some("mol")).as_deref(), Some("ro"));
        assert_eq!(normalize_language_code(Some("cmn")).as_deref(), Some("cmn"));
        assert_eq!(normalize_language_code(Some("arb")).as_deref(), Some("arb"));
        assert_eq!(normalize_language_code(Some("hak")).as_deref(), Some("hak"));
        assert_eq!(normalize_language_code(Some("nan")).as_deref(), Some("nan"));
        assert_eq!(normalize_language_code(Some("hsn")).as_deref(), Some("hsn"));
        assert_eq!(normalize_language_code(Some("fil")).as_deref(), Some("fil"));
        assert_eq!(normalize_language_code(Some("und")), None);
        assert_eq!(normalize_language_code(Some("UND")), None);
        assert_eq!(normalize_language_code(Some("unknown")), None);
        assert_eq!(normalize_language_code(Some("   ")), None);
        assert_eq!(normalize_language_code(None), None);

        assert_eq!(parse_audio_codec("aac"), Some(AudioCodec::Aac));
        assert_eq!(parse_audio_codec("MP3"), Some(AudioCodec::Mp3));
        assert_eq!(parse_audio_codec("ac3"), Some(AudioCodec::Ac3));
        assert_eq!(parse_audio_codec("ec-3"), Some(AudioCodec::Eac3));
        assert_eq!(parse_audio_codec("eac3"), Some(AudioCodec::Eac3));
        assert_eq!(parse_audio_codec("opus"), Some(AudioCodec::Opus));
        assert_eq!(parse_audio_codec("flac"), Some(AudioCodec::Flac));
        assert_eq!(parse_audio_codec("vorbis"), Some(AudioCodec::Vorbis));
        assert_eq!(parse_audio_codec("dca"), Some(AudioCodec::Dts));
        assert_eq!(parse_audio_codec("truehd"), Some(AudioCodec::TrueHd));
        assert_eq!(parse_audio_codec("pcm_s16le"), None);

        assert_eq!(
            classify_video_resolution(Some(3840), Some(1600)),
            Some(VideoResolutionTier::Uhd4k)
        );
        assert_eq!(
            classify_video_resolution(Some(1920), Some(800)),
            Some(VideoResolutionTier::Hd1080p)
        );
        assert_eq!(
            classify_video_resolution(Some(1280), Some(720)),
            Some(VideoResolutionTier::Hd720p)
        );
        assert_eq!(
            classify_video_resolution(Some(720), Some(480)),
            Some(VideoResolutionTier::Other { height: 480 })
        );
        assert_eq!(classify_video_resolution(Some(0), Some(0)), None);
        assert_eq!(classify_video_resolution(None, None), None);

        assert_eq!(
            classify_audio_channels(Some(8)),
            Some(AudioChannelLayout::Surround71)
        );
        assert_eq!(
            classify_audio_channels(Some(6)),
            Some(AudioChannelLayout::Surround51)
        );
        assert_eq!(
            classify_audio_channels(Some(2)),
            Some(AudioChannelLayout::Stereo)
        );
        assert_eq!(
            classify_audio_channels(Some(1)),
            Some(AudioChannelLayout::Other { channels: 1 })
        );
        assert_eq!(classify_audio_channels(Some(0)), None);

        assert_eq!(person_initials("Amy Adams"), "AA");
        assert_eq!(person_initials("  Zendaya  "), "Z");
        assert_eq!(person_initials("Robert Downey Jr."), "RD");
        assert_eq!(person_initials("élodie yung"), "ÉY");
        assert_eq!(person_initials("   "), "");

        let partial_without_runtime: RawBaseItem = decode(
            &json!({
                "Id": "ep-no-rt",
                "Name": "Pilot",
                "Type": "Episode",
                "SeriesName": "  Severance  ",
                "UserData": { "PlaybackPositionTicks": 5_000_000_u64 }
            })
            .to_string(),
        )
        .unwrap();
        let card = map_card(
            "https://jf.local",
            partial_without_runtime,
            CardAspect::Backdrop,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(card.series_name.as_deref(), Some("Severance"));
        assert_eq!(card.progress_fraction, None);
        assert!(card.can_resume);

        let ep_no_progress: RawBaseItem = decode(
            &json!({
                "Id": "ep-fresh",
                "Name": "Fresh",
                "Type": "Episode",
                "UserData": { "PlaybackPositionTicks": 0_u64 }
            })
            .to_string(),
        )
        .unwrap();
        let ep = map_episode_item(
            "https://jf.local",
            ep_no_progress,
            DisplayProfile::Tv.image_widths(),
        );
        assert!(!ep.can_resume);
    }

    #[test]
    fn extracts_adjacent_episodes_across_boundary_positions() {
        let episodes_json = json!({
            "Items": [
                {
                    "Id": "ep-1",
                    "Name": "Good News About Hell",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 1,
                    "ImageTags": { "Primary": "ep1-primary", "Thumb": "ep1-thumb" }
                },
                {
                    "Id": "ep-2",
                    "Name": "Half Loop",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 2
                },
                {
                    "Id": "ep-3",
                    "Name": "In Perpetuity",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 3,
                    "ParentBackdropItemId": "ser-1",
                    "ParentBackdropImageTags": ["ser-bd"]
                }
            ]
        })
        .to_string();
        let items = decode::<RawItemsResponse>(&episodes_json).unwrap().items;
        let tv_width = DisplayProfile::Tv.image_widths().card_px;
        let mobile_width = DisplayProfile::Mobile.image_widths().card_px;

        let (prev, next) = extract_adjacent_episodes("https://jf.local", "ep-2", tv_width, &items);
        assert_eq!(
            prev,
            Some(AdjacentEpisode {
                id: "ep-1".into(),
                season_number: Some(1),
                episode_number: Some(1),
                title: "Good News About Hell".into(),
                image_url: Some(
                    "https://jf.local/Items/ep-1/Images/Primary?maxWidth=560&quality=85&format=webp&tag=ep1-primary"
                        .into()
                ),
            })
        );
        assert_eq!(
            next,
            Some(AdjacentEpisode {
                id: "ep-3".into(),
                season_number: Some(1),
                episode_number: Some(3),
                title: "In Perpetuity".into(),
                image_url: Some(
                    "https://jf.local/Items/ser-1/Images/Backdrop/0?maxWidth=560&quality=85&format=webp&tag=ser-bd"
                        .into()
                ),
            })
        );

        let (first_prev, first_next) =
            extract_adjacent_episodes("https://jf.local", "ep-1", mobile_width, &items[..2]);
        assert_eq!(first_prev, None);
        assert_eq!(first_next.as_ref().map(|e| e.id.as_str()), Some("ep-2"));
        assert_eq!(
            first_next.as_ref().and_then(|e| e.image_url.as_deref()),
            None
        );

        let (last_prev, last_next) =
            extract_adjacent_episodes("https://jf.local", "ep-3", mobile_width, &items[1..]);
        assert_eq!(last_prev.as_ref().map(|e| e.id.as_str()), Some("ep-2"));
        assert_eq!(last_next, None);

        let (_, mobile_next) =
            extract_adjacent_episodes("https://jf.local", "ep-2", mobile_width, &items);
        assert_eq!(
            mobile_next.and_then(|e| e.image_url),
            Some(
                "https://jf.local/Items/ser-1/Images/Backdrop/0?maxWidth=360&quality=85&format=webp&tag=ser-bd"
                    .into()
            )
        );

        assert_eq!(
            extract_adjacent_episodes("https://jf.local", "ep-missing", tv_width, &items),
            (None, None)
        );
        assert_eq!(
            extract_adjacent_episodes("https://jf.local", "ep-1", tv_width, &[]),
            (None, None)
        );
    }

    #[test]
    fn maps_item_titles_and_metadata_edge_cases() {
        let ep_no_series: RawBaseItem = decode(
            &json!({
                "Id": "ep-a",
                "Name": "Pilot",
                "Type": "Episode",
                "ParentIndexNumber": 1,
                "IndexNumber": 1
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_item_titles(&ep_no_series),
            (
                "Pilot".into(),
                Some(ItemSubtitle::Episode {
                    season_number: Some(1),
                    episode_number: Some(1),
                    episode_title: None,
                }),
            )
        );

        let ep_special: RawBaseItem = decode(
            &json!({
                "Id": "ep-b",
                "Name": "Behind the Scenes",
                "Type": "Episode",
                "SeriesName": "Andor"
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_item_titles(&ep_special),
            (
                "Andor".into(),
                Some(ItemSubtitle::Episode {
                    season_number: None,
                    episode_number: None,
                    episode_title: Some("Behind the Scenes".into()),
                }),
            )
        );

        let movie_zeroed: RawBaseItem = decode(
            &json!({
                "Id": "mov-0",
                "Name": "Untitled",
                "Type": "Movie",
                "ProductionYear": 0,
                "RunTimeTicks": 0,
                "CommunityRating": 0.0,
                "CriticRating": 0.0,
                "OfficialRating": "   "
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(map_item_titles(&movie_zeroed), ("Untitled".into(), None));
        assert_eq!(map_item_metadata(&movie_zeroed), ItemMetadata::default());

        let fresh_int: RawBaseItem = decode(
            &json!({
                "Id": "mov-fresh",
                "Name": "Fresh",
                "Type": "Movie",
                "CriticRating": 60
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_item_metadata(&fresh_int).critic_rating,
            Some(CriticRating {
                score: 60,
                is_fresh: true,
            })
        );

        let rotten_float: RawBaseItem = decode(
            &json!({
                "Id": "mov-rotten",
                "Name": "Rotten",
                "Type": "Movie",
                "CriticRating": 59.4
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_item_metadata(&rotten_float).critic_rating,
            Some(CriticRating {
                score: 59,
                is_fresh: false,
            })
        );

        let clamped_high: RawBaseItem = decode(
            &json!({
                "Id": "mov-high",
                "Name": "Over",
                "Type": "Movie",
                "CriticRating": 145.6
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_item_metadata(&clamped_high).critic_rating,
            Some(CriticRating {
                score: 100,
                is_fresh: true,
            })
        );

        assert_eq!(map_critic_rating(Some(-10.0)), None);
        assert_eq!(map_critic_rating(Some(f32::NAN)), None);
        assert_eq!(map_critic_rating(Some(f32::INFINITY)), None);
        assert_eq!(map_critic_rating(Some(f32::NEG_INFINITY)), None);
        assert_eq!(
            map_critic_rating(Some(59.5)),
            Some(CriticRating {
                score: 60,
                is_fresh: true,
            })
        );
        assert_eq!(
            map_critic_rating(Some(0.2)),
            Some(CriticRating {
                score: 1,
                is_fresh: false,
            })
        );
    }

    #[test]
    fn maps_query_filters_cleaning_deduping_and_sorting() {
        let json = json!({
            "Genres": [" Sci-Fi ", "action", "", "Drama", "Drama", "   "],
            "Years": [2019, -5, 0, 2024, 2019, 2021],
            "OfficialRatings": [" PG-13 ", "R", "PG-13", "", "TV-MA"],
            "Tags": [" space ", "4k", "4k", "Anime"]
        })
        .to_string();

        let options = map_library_filter_options(decode(&json).unwrap());
        assert_eq!(options.genres, vec!["action", "Drama", "Sci-Fi"]);
        assert_eq!(options.years, vec![2024, 2021, 2019]);
        assert_eq!(options.official_ratings, vec!["PG-13", "R", "TV-MA"]);
        assert_eq!(options.tags, vec!["4k", "Anime", "space"]);

        let sparse = json!({
            "Genres": null,
            "Tags": null
        })
        .to_string();
        assert_eq!(
            map_library_filter_options(decode(&sparse).unwrap()),
            LibraryFilterOptions::default()
        );
    }

    #[test]
    fn maps_nested_trickplay_selecting_matching_source_and_target_width() {
        let item_json = json!({
            "Id": "mov-42",
            "Name": "Blade Runner 2049",
            "Type": "Movie",
            "Trickplay": {
                "src-other": {
                    "320": {
                        "Width": 320,
                        "Height": 180,
                        "TileWidth": 10,
                        "TileHeight": 10,
                        "ThumbnailCount": 50,
                        "Interval": 10000,
                        "Bandwidth": 90000
                    }
                },
                "src-42": {
                    "160": {
                        "Width": 160,
                        "Height": 90,
                        "TileWidth": 10,
                        "TileHeight": 10,
                        "ThumbnailCount": 205,
                        "Interval": 10000,
                        "Bandwidth": 40000
                    },
                    "320": {
                        "Width": 320,
                        "Height": 180,
                        "TileWidth": 10,
                        "TileHeight": 10,
                        "ThumbnailCount": 205,
                        "Interval": 10000,
                        "Bandwidth": 120000
                    },
                    "640": {
                        "Width": 640,
                        "Height": 360,
                        "TileWidth": 10,
                        "TileHeight": 10,
                        "ThumbnailCount": 205,
                        "Interval": 10000,
                        "Bandwidth": 320000
                    }
                }
            }
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();
        let playback_info: RawPlaybackInfoResponse = decode(
            &json!({
                "PlaySessionId": "sess-tp",
                "MediaSources": [{
                    "Id": "src-42",
                    "SupportsDirectPlay": true
                }]
            })
            .to_string(),
        )
        .unwrap();

        let plan = map_playback_plan(default_playback_context(), &item, playback_info).unwrap();
        assert_eq!(
            plan.trickplay,
            Some(TrickplayTrack {
                width: 320,
                height: 180,
                tile_width: 10,
                tile_height: 10,
                thumbnail_count: 205,
                interval_ms: 10_000,
                tile_count: 3,
                tile_url_prefix: "https://jf.local/Videos/mov-42/Trickplay/320/".into(),
                tile_url_suffix: ".jpg?mediaSourceId=src-42".into(),
            })
        );
    }

    #[test]
    fn maps_flat_and_fallback_trickplay_widths_and_unique_source() {
        let flat_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-flat",
                "Name": "Dune",
                "Type": "Movie",
                "Trickplay": {
                    "160": {
                        "Width": 160,
                        "Height": 90,
                        "TileWidth": 5,
                        "TileHeight": 5,
                        "ThumbnailCount": 50,
                        "Interval": 5000,
                        "Bandwidth": 50000
                    },
                    "240": {
                        "Width": 240,
                        "Height": 135,
                        "TileWidth": 5,
                        "TileHeight": 5,
                        "ThumbnailCount": 50,
                        "Interval": 5000,
                        "Bandwidth": 80000
                    }
                }
            })
            .to_string(),
        )
        .unwrap();

        let flat_track = map_trickplay(
            "https://jf.local",
            &flat_item.id,
            "src+1",
            flat_item.trickplay.as_ref(),
        )
        .unwrap();
        assert_eq!(flat_track.width, 240);
        assert_eq!(flat_track.height, 135);
        assert_eq!(flat_track.tile_count, 2);
        assert_eq!(
            flat_track.tile_url_prefix,
            "https://jf.local/Videos/mov-flat/Trickplay/240/"
        );
        assert_eq!(flat_track.tile_url_suffix, ".jpg?mediaSourceId=src%2B1");

        let no_source_track = map_trickplay(
            "https://jf.local",
            &flat_item.id,
            "",
            flat_item.trickplay.as_ref(),
        )
        .unwrap();
        assert_eq!(no_source_track.tile_url_suffix, ".jpg");

        let unique_nested: RawBaseItem = decode(
            &json!({
                "Id": "mov-uniq",
                "Name": "Arrival",
                "Type": "Movie",
                "Trickplay": {
                    "only-key": {
                        "480": {
                            "Width": 480,
                            "Height": 270,
                            "TileWidth": 4,
                            "TileHeight": 4,
                            "ThumbnailCount": 17,
                            "Interval": 10000
                        },
                        "640": {
                            "Width": 640,
                            "Height": 360,
                            "TileWidth": 4,
                            "TileHeight": 4,
                            "ThumbnailCount": 17,
                            "Interval": 10000
                        }
                    }
                }
            })
            .to_string(),
        )
        .unwrap();

        let unique_track = map_trickplay(
            "https://jf.local",
            &unique_nested.id,
            "active-src",
            unique_nested.trickplay.as_ref(),
        )
        .unwrap();
        assert_eq!(unique_track.width, 480);
        assert_eq!(unique_track.tile_count, 2);
        assert_eq!(
            unique_track.tile_url_prefix,
            "https://jf.local/Videos/mov-uniq/Trickplay/480/"
        );
        assert_eq!(
            unique_track.tile_url_suffix,
            ".jpg?mediaSourceId=active-src"
        );
    }

    #[test]
    fn rejects_invalid_trickplay_entries_and_caps_huge_tile_counts() {
        let invalid_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-bad",
                "Name": "Broken",
                "Type": "Movie",
                "Trickplay": {
                    "src-1": {
                        "0": {
                            "Width": 0,
                            "Height": 180,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        },
                        "320": {
                            "Width": 320,
                            "Height": 0,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        },
                        "480": {
                            "Width": 480,
                            "Height": 270,
                            "TileWidth": 0,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        },
                        "640": {
                            "Width": 640,
                            "Height": 360,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 0,
                            "Interval": 10000
                        },
                        "720": {
                            "Width": 720,
                            "Height": 405,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 0
                        },
                        "overflow": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 100000,
                            "TileHeight": 100000,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        }
                    }
                }
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_trickplay(
                "https://jf.local",
                &invalid_item.id,
                "src-1",
                invalid_item.trickplay.as_ref()
            ),
            None
        );

        let ambiguous_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-ambig",
                "Name": "Multi",
                "Type": "Movie",
                "Trickplay": {
                    "src-a": {
                        "320": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        }
                    },
                    "src-b": {
                        "320": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        }
                    }
                }
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_trickplay(
                "https://jf.local",
                &ambiguous_item.id,
                "src-missing",
                ambiguous_item.trickplay.as_ref()
            ),
            None
        );

        let huge_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-huge",
                "Name": "Long",
                "Type": "Movie",
                "Trickplay": {
                    "src-1": {
                        "320": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 2,
                            "TileHeight": 2,
                            "ThumbnailCount": 4_000_000_000_u32,
                            "Interval": 1000
                        }
                    }
                }
            })
            .to_string(),
        )
        .unwrap();
        let capped = map_trickplay(
            "https://jf.local",
            &huge_item.id,
            "src-1",
            huge_item.trickplay.as_ref(),
        )
        .unwrap();
        assert_eq!(capped.tile_count, MAX_TRICKPLAY_TILES);
        assert_eq!(capped.thumbnail_count, MAX_TRICKPLAY_TILES * 4);
    }

    #[test]
    fn tolerates_null_empty_and_malformed_trickplay_json_without_aborting_decode() {
        let cases = [
            json!({
                "Id": "mov-null",
                "Name": "Null Trickplay",
                "Type": "Movie",
                "Trickplay": null
            }),
            json!({
                "Id": "mov-empty",
                "Name": "Empty Trickplay",
                "Type": "Movie",
                "Trickplay": {}
            }),
            json!({
                "Id": "mov-empty-src",
                "Name": "Empty Source",
                "Type": "Movie",
                "Trickplay": { "src-1": {} }
            }),
            json!({
                "Id": "mov-null-inner",
                "Name": "Null Inner",
                "Type": "Movie",
                "Trickplay": {
                    "src-1": {
                        "320": null,
                        "640": "unexpected"
                    }
                }
            }),
            json!({
                "Id": "mov-malformed-root",
                "Name": "Array Root",
                "Type": "Movie",
                "Trickplay": [1, 2, 3]
            }),
            json!({
                "Id": "mov-null-src",
                "Name": "Null Source Alongside Valid",
                "Type": "Movie",
                "Trickplay": {
                    "src-1": null,
                    "src-2": {
                        "320": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 10,
                            "TileHeight": 10,
                            "ThumbnailCount": 10,
                            "Interval": 10000
                        }
                    }
                }
            }),
        ];

        for raw in cases {
            let item: RawBaseItem = decode(&raw.to_string()).unwrap();
            assert_eq!(
                map_trickplay(
                    "https://jf.local",
                    &item.id,
                    "src-1",
                    item.trickplay.as_ref()
                ),
                None
            );
        }

        let negative_bandwidth: RawBaseItem = decode(
            &json!({
                "Id": "mov-neg-bw",
                "Name": "Negative Bandwidth",
                "Type": "Movie",
                "Trickplay": {
                    "src-1": {
                        "320": {
                            "Width": 320,
                            "Height": 180,
                            "TileWidth": 5,
                            "TileHeight": 5,
                            "ThumbnailCount": 25,
                            "Interval": 10000,
                            "Bandwidth": -1
                        }
                    }
                }
            })
            .to_string(),
        )
        .unwrap();
        let track = map_trickplay(
            "https://jf.local",
            &negative_bandwidth.id,
            "src-1",
            negative_bandwidth.trickplay.as_ref(),
        )
        .unwrap();
        assert_eq!(track.width, 320);
        assert_eq!(track.tile_count, 1);

        let duplicate_overwritten: RawBaseItem = decode(
            r#"{"Id":"mov-dup","Name":"Dup","Type":"Movie","Trickplay":{"320":{"Width":320,"Height":180,"TileWidth":5,"TileHeight":5,"ThumbnailCount":25,"Interval":10000},"320":null}}"#,
        )
        .unwrap();
        assert_eq!(
            map_trickplay(
                "https://jf.local",
                &duplicate_overwritten.id,
                "src-1",
                duplicate_overwritten.trickplay.as_ref(),
            ),
            None
        );
    }

    #[test]
    fn maps_chapters_preserving_original_image_index_converting_ticks_and_sorting() {
        let item_json = json!({
            "Id": "mov-ch",
            "Name": "Dune",
            "Type": "Movie",
            "Chapters": [
                {
                    "StartPositionTicks": 6_000_000_000_u64,
                    "Name": "  The Desert  ",
                    "ImageTag": "tag+0"
                },
                {
                    "StartPositionTicks": 0_u64,
                    "Name": "   ",
                    "ImageTag": "tag1"
                },
                {
                    "StartPositionTicks": 1_850_000_000_u64,
                    "Name": "Arrival on Arrakis",
                    "ImageTag": "   "
                },
                {
                    "StartPositionTicks": 1_850_000_000_u64,
                    "ImageTag": "tag3"
                }
            ]
        })
        .to_string();
        let item: RawBaseItem = decode(&item_json).unwrap();
        let playback_info: RawPlaybackInfoResponse = decode(
            &json!({
                "PlaySessionId": "sess-ch",
                "MediaSources": [{
                    "Id": "src-ch",
                    "SupportsDirectPlay": true
                }]
            })
            .to_string(),
        )
        .unwrap();

        let plan = map_playback_plan(default_playback_context(), &item, playback_info).unwrap();
        assert_eq!(
            plan.chapters,
            vec![
                PlaybackChapter {
                    index: 1,
                    name: None,
                    start_position_ms: 0,
                    image_url: Some(
                        "https://jf.local/Items/mov-ch/Images/Chapter/1?maxWidth=320&quality=85&format=webp&tag=tag1"
                            .into()
                    ),
                },
                PlaybackChapter {
                    index: 2,
                    name: Some("Arrival on Arrakis".into()),
                    start_position_ms: 185_000,
                    image_url: None,
                },
                PlaybackChapter {
                    index: 3,
                    name: None,
                    start_position_ms: 185_000,
                    image_url: Some(
                        "https://jf.local/Items/mov-ch/Images/Chapter/3?maxWidth=320&quality=85&format=webp&tag=tag3"
                            .into()
                    ),
                },
                PlaybackChapter {
                    index: 0,
                    name: Some("The Desert".into()),
                    start_position_ms: 600_000,
                    image_url: Some(
                        "https://jf.local/Items/mov-ch/Images/Chapter/0?maxWidth=320&quality=85&format=webp&tag=tag%2B0"
                            .into()
                    ),
                },
            ]
        );

        let null_chapters: RawBaseItem = decode(
            &json!({
                "Id": "mov-null-ch",
                "Name": "No Chapters",
                "Type": "Movie",
                "Chapters": null
            })
            .to_string(),
        )
        .unwrap();
        assert!(
            map_chapters(
                "https://jf.local",
                &null_chapters.id,
                &null_chapters.chapters
            )
            .is_empty()
        );
    }

    #[test]
    fn tolerates_malformed_chapters_json_while_preserving_original_server_indices() {
        let non_array_cases = [
            json!({
                "Id": "mov-null",
                "Name": "Null",
                "Type": "Movie",
                "Chapters": null
            }),
            json!({
                "Id": "mov-obj",
                "Name": "Object",
                "Type": "Movie",
                "Chapters": { "0": { "StartPositionTicks": 0 } }
            }),
            json!({
                "Id": "mov-str",
                "Name": "String",
                "Type": "Movie",
                "Chapters": "unexpected"
            }),
        ];
        for raw in non_array_cases {
            let item: RawBaseItem = decode(&raw.to_string()).unwrap();
            assert!(map_chapters("https://jf.local", &item.id, &item.chapters).is_empty());
        }

        let mixed: RawBaseItem = decode(
            &json!({
                "Id": "mov-mixed",
                "Name": "Mixed",
                "Type": "Movie",
                "Chapters": [
                    null,
                    "not-an-object",
                    {
                        "StartPositionTicks": -100,
                        "Name": "Negative Ticks",
                        "ImageTag": "neg"
                    },
                    {
                        "StartPositionTicks": "bad-type",
                        "Name": "String Ticks",
                        "ImageTag": "str"
                    },
                    {
                        "StartPositionTicks": 1_200_000_000_u64,
                        "Name": 42,
                        "ImageTag": ["not-a-string"]
                    },
                    {
                        "StartPositionTicks": null,
                        "Name": "Opening",
                        "ImageTag": "tag5"
                    }
                ]
            })
            .to_string(),
        )
        .unwrap();

        assert_eq!(
            map_chapters("https://jf.local", &mixed.id, &mixed.chapters),
            vec![
                PlaybackChapter {
                    index: 5,
                    name: Some("Opening".into()),
                    start_position_ms: 0,
                    image_url: Some(
                        "https://jf.local/Items/mov-mixed/Images/Chapter/5?maxWidth=320&quality=85&format=webp&tag=tag5"
                            .into()
                    ),
                },
                PlaybackChapter {
                    index: 4,
                    name: None,
                    start_position_ms: 120_000,
                    image_url: None,
                },
            ]
        );
    }

    #[test]
    fn maps_media_segments_filtering_unknown_invalid_ranges_and_sorting() {
        use super::super::dto::RawMediaSegmentsResponse;

        let raw_json = json!({
            "Items": [
                {
                    "Id": "seg-outro",
                    "Type": "Outro",
                    "StartTicks": 25_000_000_000_u64,
                    "EndTicks": 26_500_000_000_u64
                },
                {
                    "Id": "seg-unknown-explicit",
                    "Type": "Unknown",
                    "StartTicks": 100_000_000_u64,
                    "EndTicks": 200_000_000_u64
                },
                {
                    "Id": "seg-future-kind",
                    "Type": "Sponsor",
                    "StartTicks": 300_000_000_u64,
                    "EndTicks": 400_000_000_u64
                },
                {
                    "Id": "seg-zero-len",
                    "Type": "Intro",
                    "StartTicks": 500_000_000_u64,
                    "EndTicks": 500_000_000_u64
                },
                {
                    "Id": "seg-inverted",
                    "Type": "Recap",
                    "StartTicks": 900_000_000_u64,
                    "EndTicks": 400_000_000_u64
                },
                {
                    "Id": "seg-sub-ms",
                    "Type": "Commercial",
                    "StartTicks": 5_000_u64,
                    "EndTicks": 9_999_u64
                },
                {
                    "Id": "  seg-intro  ",
                    "Type": "Intro",
                    "StartTicks": 1_200_000_000_u64,
                    "EndTicks": 2_100_000_000_u64
                },
                {
                    "Id": "seg-recap",
                    "Type": "Recap",
                    "StartTicks": 0_u64,
                    "EndTicks": 450_000_000_u64
                },
                {
                    "Id": "seg-commercial",
                    "Type": "Commercial",
                    "StartTicks": 12_000_000_000_u64,
                    "EndTicks": 12_300_000_000_u64
                },
                {
                    "Id": "",
                    "Type": "Preview",
                    "StartTicks": 26_500_000_000_u64,
                    "EndTicks": 27_000_000_000_u64
                }
            ]
        })
        .to_string();

        let parsed: RawMediaSegmentsResponse = decode(&raw_json).unwrap();
        let segments = map_media_segments(parsed.items.unwrap_or_default());
        assert_eq!(
            segments,
            vec![
                MediaSegment {
                    id: "seg-recap".into(),
                    kind: MediaSegmentKind::Recap,
                    start_position_ms: 0,
                    end_position_ms: 45_000,
                },
                MediaSegment {
                    id: "seg-intro".into(),
                    kind: MediaSegmentKind::Intro,
                    start_position_ms: 120_000,
                    end_position_ms: 210_000,
                },
                MediaSegment {
                    id: "seg-commercial".into(),
                    kind: MediaSegmentKind::Commercial,
                    start_position_ms: 1_200_000,
                    end_position_ms: 1_230_000,
                },
                MediaSegment {
                    id: "seg-outro".into(),
                    kind: MediaSegmentKind::Outro,
                    start_position_ms: 2_500_000,
                    end_position_ms: 2_650_000,
                },
                MediaSegment {
                    id: "preview-2650000-2700000".into(),
                    kind: MediaSegmentKind::Preview,
                    start_position_ms: 2_650_000,
                    end_position_ms: 2_700_000,
                },
            ]
        );
    }

    #[test]
    fn maps_media_segments_tolerating_null_items_null_fields_and_negative_ticks() {
        use super::super::dto::RawMediaSegmentsResponse;

        let null_items: RawMediaSegmentsResponse =
            decode(&json!({ "Items": null }).to_string()).unwrap();
        assert!(map_media_segments(null_items.items.unwrap_or_default()).is_empty());

        let mixed_json = json!({
            "Items": [
                {
                    "Id": null,
                    "Type": "Intro",
                    "StartTicks": 100_000_000_i64,
                    "EndTicks": 500_000_000_i64
                },
                {
                    "Id": "seg-null-type",
                    "Type": null,
                    "StartTicks": 100_000_000_i64,
                    "EndTicks": 500_000_000_i64
                },
                {
                    "Id": "seg-neg-start",
                    "Type": "Recap",
                    "StartTicks": -1_i64,
                    "EndTicks": 500_000_000_i64
                },
                {
                    "Id": "seg-neg-end",
                    "Type": "Outro",
                    "StartTicks": 100_000_000_i64,
                    "EndTicks": -5_i64
                },
                {
                    "Id": "seg-null-ticks",
                    "Type": "Preview",
                    "StartTicks": null,
                    "EndTicks": 500_000_000_i64
                },
                {
                    "Id": "seg-valid",
                    "Type": "Commercial",
                    "StartTicks": 600_000_000_i64,
                    "EndTicks": 900_000_000_i64
                }
            ]
        })
        .to_string();

        let parsed: RawMediaSegmentsResponse = decode(&mixed_json).unwrap();
        assert_eq!(
            map_media_segments(parsed.items.unwrap_or_default()),
            vec![
                MediaSegment {
                    id: "intro-10000-50000".into(),
                    kind: MediaSegmentKind::Intro,
                    start_position_ms: 10_000,
                    end_position_ms: 50_000,
                },
                MediaSegment {
                    id: "seg-valid".into(),
                    kind: MediaSegmentKind::Commercial,
                    start_position_ms: 60_000,
                    end_position_ms: 90_000,
                },
            ]
        );
    }
    #[test]
    fn maps_favorites_feed_partitioning_types_and_card_aspects() {
        let json = json!({
            "Items": [
                {
                    "Id": "mov-1",
                    "Name": "Arrival",
                    "Type": "Movie",
                    "ProductionYear": 2016,
                    "ImageTags": { "Primary": "p-mov" },
                    "UserData": { "IsFavorite": true, "Played": false }
                },
                {
                    "Id": "ser-1",
                    "Name": "Andor",
                    "Type": "Series",
                    "ProductionYear": 2022,
                    "ImageTags": { "Primary": "p-ser" },
                    "UserData": { "IsFavorite": true, "UnplayedItemCount": 4 }
                },
                {
                    "Id": "ep-1",
                    "Name": "One Way Out",
                    "Type": "Episode",
                    "SeriesId": "ser-1",
                    "SeriesName": "Andor",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 10,
                    "ImageTags": { "Primary": "p-ep" },
                    "ParentBackdropItemId": "ser-1",
                    "ParentBackdropImageTags": ["bg-ser"],
                    "UserData": { "IsFavorite": true, "Played": false }
                },
                {
                    "Id": "box-1",
                    "Name": "Sci-Fi Collection",
                    "Type": "BoxSet",
                    "UserData": { "IsFavorite": true }
                }
            ]
        })
        .to_string();

        let parsed: RawItemsResponse = decode(&json).unwrap();
        let feed = map_favorites_feed(
            "https://jf.local",
            parsed.items,
            DisplayProfile::Tv.image_widths(),
        );

        assert_eq!(feed.movies.len(), 1);
        assert_eq!(feed.movies[0].id, "mov-1");
        assert_eq!(feed.movies[0].kind, MediaKind::Movie);
        assert_eq!(feed.movies[0].aspect, CardAspect::Poster);
        assert_eq!(feed.movies[0].click_action, CardClickAction::OpenDetail);
        assert!(feed.movies[0].is_favorite);
        assert!(
            feed.movies[0]
                .image_url
                .as_deref()
                .unwrap()
                .contains("/Items/mov-1/Images/Primary")
        );

        assert_eq!(feed.series.len(), 1);
        assert_eq!(feed.series[0].id, "ser-1");
        assert_eq!(feed.series[0].kind, MediaKind::Series);
        assert_eq!(feed.series[0].aspect, CardAspect::Poster);
        assert_eq!(feed.series[0].click_action, CardClickAction::OpenSeries);
        assert!(feed.series[0].is_favorite);

        assert_eq!(feed.episodes.len(), 1);
        assert_eq!(feed.episodes[0].id, "ep-1");
        assert_eq!(feed.episodes[0].kind, MediaKind::Episode);
        assert_eq!(feed.episodes[0].aspect, CardAspect::Backdrop);
        assert_eq!(feed.episodes[0].click_action, CardClickAction::OpenDetail);
        assert_eq!(feed.episodes[0].series_id.as_deref(), Some("ser-1"));
        assert!(feed.episodes[0].is_favorite);
    }

    #[test]
    fn parses_and_patches_user_configuration_preserving_unknown_fields() {
        let raw_user = json!({
            "Id": "usr-1",
            "Name": "alice",
            "Configuration": {
                "AudioLanguagePreference": "ENG",
                "PlayDefaultAudioTrack": false,
                "SubtitleLanguagePreference": "ger",
                "SubtitleMode": "Smart",
                "RememberAudioSelections": false,
                "RememberSubtitleSelections": true,
                "DisplayMissingEpisodes": true,
                "GroupedFolders": ["lib-1", "lib-2"],
                "OrderedViews": ["lib-2", "lib-1"],
                "CustomPluginData": { "nested": 42, "enabled": true }
            }
        })
        .to_string();

        let parsed = parse_user_language_preferences(&raw_user).unwrap();
        assert_eq!(
            parsed,
            LanguagePreferences {
                audio_language: Some("eng".into()),
                subtitle_language: Some("ger".into()),
                subtitle_mode: SubtitleMode::Smart,
                remember_audio_selections: false,
                remember_subtitle_selections: true,
            }
        );

        let default_audio_user = json!({
            "Id": "usr-1",
            "Configuration": {
                "AudioLanguagePreference": "eng",
                "PlayDefaultAudioTrack": true,
                "SubtitleLanguagePreference": "",
                "SubtitleMode": "OnlyForced"
            }
        })
        .to_string();
        assert_eq!(
            parse_user_language_preferences(&default_audio_user).unwrap(),
            LanguagePreferences {
                audio_language: None,
                subtitle_language: None,
                subtitle_mode: SubtitleMode::OnlyForced,
                remember_audio_selections: true,
                remember_subtitle_selections: true,
            }
        );

        let sparse_user = json!({ "Id": "usr-1" }).to_string();
        assert_eq!(
            parse_user_language_preferences(&sparse_user).unwrap(),
            LanguagePreferences::default()
        );

        let selected_prefs = LanguagePreferences {
            audio_language: Some("  JPN ".into()),
            subtitle_language: Some(" ENG ".into()),
            subtitle_mode: SubtitleMode::Always,
            remember_audio_selections: true,
            remember_subtitle_selections: false,
        };
        let (patched_selected, normalized_selected) =
            patch_user_configuration(&raw_user, &selected_prefs).unwrap();
        assert_eq!(normalized_selected.audio_language.as_deref(), Some("jpn"));
        assert_eq!(
            normalized_selected.subtitle_language.as_deref(),
            Some("eng")
        );
        assert_eq!(patched_selected["AudioLanguagePreference"], "jpn");
        assert_eq!(patched_selected["PlayDefaultAudioTrack"], false);
        assert_eq!(patched_selected["SubtitleLanguagePreference"], "eng");
        assert_eq!(patched_selected["SubtitleMode"], "Always");
        assert_eq!(patched_selected["RememberAudioSelections"], true);
        assert_eq!(patched_selected["RememberSubtitleSelections"], false);
        assert_eq!(patched_selected["DisplayMissingEpisodes"], true);
        assert_eq!(
            patched_selected["GroupedFolders"],
            json!(["lib-1", "lib-2"])
        );
        assert_eq!(patched_selected["OrderedViews"], json!(["lib-2", "lib-1"]));
        assert_eq!(
            patched_selected["CustomPluginData"],
            json!({ "nested": 42, "enabled": true })
        );

        let original_audio_prefs = LanguagePreferences {
            audio_language: None,
            subtitle_language: None,
            subtitle_mode: SubtitleMode::None,
            remember_audio_selections: false,
            remember_subtitle_selections: false,
        };
        let (patched_original, _) =
            patch_user_configuration(&raw_user, &original_audio_prefs).unwrap();
        assert!(patched_original["AudioLanguagePreference"].is_null());
        assert_eq!(patched_original["PlayDefaultAudioTrack"], true);
        assert!(patched_original["SubtitleLanguagePreference"].is_null());
        assert_eq!(patched_original["SubtitleMode"], "None");
        assert_eq!(patched_original["RememberAudioSelections"], false);
        assert_eq!(patched_original["RememberSubtitleSelections"], false);
        assert_eq!(patched_original["DisplayMissingEpisodes"], true);

        assert!(matches!(
            patch_user_configuration(&sparse_user, &original_audio_prefs),
            Err(ButterfinError::Decode { .. })
        ));
    }

    #[test]
    fn maps_localization_cultures_deduplicating_and_sorting() {
        let json = json!([
            {
                "Name": "Japanese",
                "DisplayName": "Japanese",
                "ThreeLetterISOLanguageName": "jpn",
                "ThreeLetterISOLanguageNames": ["jpn"]
            },
            {
                "Name": "Invariant Language",
                "DisplayName": "Invariant Language",
                "ThreeLetterISOLanguageName": "",
                "ThreeLetterISOLanguageNames": []
            },
            {
                "Name": "German",
                "DisplayName": "german",
                "ThreeLetterISOLanguageName": null,
                "ThreeLetterISOLanguageNames": ["GER", "deu"]
            },
            {
                "Name": "English",
                "DisplayName": "English",
                "ThreeLetterISOLanguageName": "ENG",
                "ThreeLetterISOLanguageNames": ["eng"]
            },
            {
                "Name": "English Duplicate",
                "DisplayName": "English (US)",
                "ThreeLetterISOLanguageName": "eng",
                "ThreeLetterISOLanguageNames": ["eng"]
            },
            {
                "Name": "French",
                "DisplayName": "   ",
                "ThreeLetterISOLanguageName": "fre",
                "ThreeLetterISOLanguageNames": ["fra", "fre"]
            }
        ])
        .to_string();

        let cultures: Vec<RawCulture> = decode(&json).unwrap();
        let options = map_language_options(cultures);
        assert_eq!(
            options,
            vec![
                LanguageOption {
                    code: "eng".into(),
                    display_name: "English".into(),
                },
                LanguageOption {
                    code: "fre".into(),
                    display_name: "French".into(),
                },
                LanguageOption {
                    code: "ger".into(),
                    display_name: "german".into(),
                },
                LanguageOption {
                    code: "jpn".into(),
                    display_name: "Japanese".into(),
                },
            ]
        );
    }

    #[test]
    fn maps_subtitle_delivery_for_transcode_external_hls_embedded_and_burned_in() {
        let item: RawBaseItem = decode(
            &json!({
                "Id": "mov-hls",
                "Name": "Dune",
                "Type": "Movie"
            })
            .to_string(),
        )
        .unwrap();
        let playback: RawPlaybackInfoResponse = decode(
            &json!({
                "PlaySessionId": "sess-hls",
                "MediaSources": [{
                    "Id": "src-hls",
                    "Container": "mkv",
                    "SupportsDirectPlay": false,
                    "TranscodingUrl": "/videos/mov-hls/master.m3u8?PlaySessionId=sess-hls",
                    "DefaultSubtitleStreamIndex": 3,
                    "MediaStreams": [
                        {
                            "Index": 3,
                            "Type": "Subtitle",
                            "Codec": "subrip",
                            "Language": "eng",
                            "IsExternal": false,
                            "DeliveryMethod": "External",
                            "DeliveryUrl": "/Videos/mov-hls/src-hls/Subtitles/3/0/Stream.srt"
                        },
                        {
                            "Index": 4,
                            "Type": "Subtitle",
                            "Codec": "vtt",
                            "Language": "ger",
                            "IsExternal": false,
                            "DeliveryMethod": "Hls"
                        },
                        {
                            "Index": 5,
                            "Type": "Subtitle",
                            "Codec": "pgssub",
                            "Language": "jpn",
                            "IsExternal": false,
                            "DeliveryMethod": "Encode"
                        },
                        {
                            "Index": 6,
                            "Type": "Subtitle",
                            "Codec": "srt",
                            "Language": "spa",
                            "IsExternal": true,
                            "DeliveryMethod": "Encode",
                            "DeliveryUrl": "/Videos/mov-hls/src-hls/Subtitles/6/0/Stream.srt"
                        },
                        {
                            "Index": 7,
                            "Type": "Subtitle",
                            "Codec": "srt",
                            "Language": "ita",
                            "IsExternal": true,
                            "DeliveryUrl": "/Videos/mov-hls/src-hls/Subtitles/7/0/Stream.srt"
                        }
                    ]
                }]
            })
            .to_string(),
        )
        .unwrap();

        let plan = map_playback_plan(default_playback_context(), &item, playback).unwrap();
        assert_eq!(plan.mode, PlaybackMode::OnlineTranscode { is_hls: true });
        assert_eq!(plan.subtitle_tracks[0].delivery, SubtitleDelivery::External);
        assert_eq!(
            plan.subtitle_tracks[0].url.as_deref(),
            Some("https://jf.local/Videos/mov-hls/src-hls/Subtitles/3/0/Stream.srt")
        );
        assert_eq!(
            plan.subtitle_tracks[0].mime_type.as_deref(),
            Some("application/x-subrip")
        );
        assert_eq!(plan.subtitle_tracks[1].delivery, SubtitleDelivery::Hls);
        assert_eq!(plan.subtitle_tracks[2].delivery, SubtitleDelivery::BurnedIn);
        assert_eq!(plan.subtitle_tracks[3].delivery, SubtitleDelivery::BurnedIn);
        assert_eq!(plan.subtitle_tracks[3].url, None);
        assert_eq!(plan.subtitle_tracks[4].delivery, SubtitleDelivery::External);
    }

    #[test]
    fn maps_latest_season_card_with_series_title_season_subtitle_and_open_series_action() {
        let raw: RawBaseItem = decode(
            &json!({
                "Id": "sea-2",
                "Name": "Season 2",
                "Type": "Season",
                "SeriesId": "ser-punisher",
                "SeriesName": "The Punisher",
                "IndexNumber": 2,
                "ProductionYear": 2019,
                "ImageTags": { "Primary": "p-s2" },
                "ParentBackdropItemId": "ser-punisher",
                "ParentBackdropImageTags": ["bg-p"],
                "UserData": { "UnplayedItemCount": 13, "Played": false }
            })
            .to_string(),
        )
        .unwrap();

        let card = map_card(
            "https://jf.local",
            raw,
            CardAspect::Poster,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(card.id, "sea-2");
        assert_eq!(card.kind, MediaKind::Season);
        assert_eq!(card.click_action, CardClickAction::OpenSeries);
        assert_eq!(card.title, "The Punisher");
        assert_eq!(
            card.subtitle,
            Some(ItemSubtitle::Season {
                season_number: Some(2),
                season_title: Some("Season 2".into()),
            })
        );
        assert_eq!(card.series_id.as_deref(), Some("ser-punisher"));
        assert_eq!(card.series_name.as_deref(), Some("The Punisher"));
        assert_eq!(card.badge, Some(CardBadge::UnwatchedCount { count: 13 }));
    }

    #[test]
    fn parses_user_administrator_policy_with_safe_defaults() {
        assert!(
            parse_user_is_administrator(
                &json!({ "Id": "usr-1", "Policy": { "IsAdministrator": true } }).to_string()
            )
            .unwrap()
        );
        for payload in [
            json!({ "Id": "usr-2", "Policy": { "IsAdministrator": false } }),
            json!({ "Id": "usr-3", "Policy": {} }),
            json!({ "Id": "usr-4", "Policy": null }),
            json!({ "Id": "usr-5" }),
        ] {
            assert!(!parse_user_is_administrator(&payload.to_string()).unwrap());
        }
        assert!(matches!(
            parse_user_is_administrator("not-json"),
            Err(ButterfinError::Decode { .. })
        ));

        let malformed = parse_user_profile(
            &json!({
                "Id": "usr-admin-weird-cfg",
                "Policy": { "IsAdministrator": true },
                "Configuration": {
                    "PlayDefaultAudioTrack": "nope",
                    "AudioLanguagePreference": "eng",
                    "SubtitleLanguagePreference": 42,
                    "SubtitleMode": 2,
                    "RememberAudioSelections": "false",
                    "RememberSubtitleSelections": false
                }
            })
            .to_string(),
        )
        .unwrap();
        assert!(malformed.is_administrator);
        assert_eq!(
            malformed.language_preferences,
            LanguagePreferences {
                audio_language: Some("eng".into()),
                subtitle_language: None,
                subtitle_mode: SubtitleMode::Default,
                remember_audio_selections: true,
                remember_subtitle_selections: false,
            }
        );

        let non_object = parse_user_profile(
            &json!({ "Id": "u", "Policy": { "IsAdministrator": true }, "Configuration": "x" })
                .to_string(),
        )
        .unwrap();
        assert!(non_object.is_administrator);
        assert_eq!(
            non_object.language_preferences,
            LanguagePreferences::default()
        );
    }

    #[test]
    fn maps_scheduled_tasks_refresh_library_status_clamping_and_absent_fallback() {
        let running: Vec<RawScheduledTask> = decode(
            &json!([
                { "Key": "CleanCache", "State": "Running", "CurrentProgressPercentage": 99.0 },
                { "Key": "RefreshLibrary", "State": "Running", "CurrentProgressPercentage": 42.5 }
            ])
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_library_scan_status(running),
            LibraryScanStatus {
                is_running: true,
                progress_percent: Some(42.5),
            }
        );
        for (key, state, pct) in [
            ("RefreshLibrary", "Idle", 100.0),
            ("RefreshLibrary", "Cancelling", 80.0),
            ("RefreshLibrary", "Scheduled", 15.0),
            ("RefreshGuide", "Running", 50.0),
        ] {
            let tasks: Vec<RawScheduledTask> = decode(
                &json!([{ "Key": key, "State": state, "CurrentProgressPercentage": pct }])
                    .to_string(),
            )
            .unwrap();
            assert_eq!(map_library_scan_status(tasks), LibraryScanStatus::default());
        }
        for (raw, expected) in [
            (140.0, Some(100.0)),
            (-12.5, Some(0.0)),
            (f32::NAN, None),
            (f32::INFINITY, None),
        ] {
            assert_eq!(
                map_library_scan_status(vec![RawScheduledTask {
                    key: Some("RefreshLibrary".into()),
                    state: Some(RawScheduledTaskState::Running),
                    current_progress_percentage: Some(raw),
                }]),
                LibraryScanStatus {
                    is_running: true,
                    progress_percent: expected,
                }
            );
        }
    }

    #[test]
    fn maps_public_users_and_avatar_urls_without_has_password() {
        let json = json!([
            {
                "Id": "usr-1",
                "Name": "Alice",
                "PrimaryImageTag": "tag-abc"
            },
            {
                "Id": "usr-2",
                "Name": " Bob ",
                "PrimaryImageTag": "   "
            },
            {
                "Id": "usr-3",
                "Name": "Charlie"
            },
            {
                "Id": "usr-1",
                "Name": "Duplicate Alice",
                "PrimaryImageTag": "tag-dup"
            },
            {
                "Id": "  ",
                "Name": "Missing Id"
            },
            {
                "Id": "usr-4",
                "Name": "   "
            }
        ])
        .to_string();

        let raw: Vec<RawPublicUser> = decode(&json).unwrap();
        let users = map_public_users("https://jf.local", raw);
        assert_eq!(
            users,
            vec![
                PublicUser {
                    id: "usr-1".into(),
                    name: "Alice".into(),
                    avatar_url: Some(
                        "https://jf.local/Users/usr-1/Images/Primary?maxWidth=240&quality=90&format=webp&tag=tag-abc"
                            .into()
                    ),
                },
                PublicUser {
                    id: "usr-2".into(),
                    name: "Bob".into(),
                    avatar_url: None,
                },
                PublicUser {
                    id: "usr-3".into(),
                    name: "Charlie".into(),
                    avatar_url: None,
                },
            ]
        );
    }

    #[test]
    fn maps_quick_connect_initiate_session_and_rejects_empty_fields() {
        let valid: RawQuickConnectResult = decode(
            &json!({
                "Secret": " sec-xyz ",
                "Code": " 123456 ",
                "Authenticated": false
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            map_quick_connect_session(valid).unwrap(),
            QuickConnectSession {
                secret: "sec-xyz".into(),
                code: "123456".into(),
            }
        );

        let missing_code: RawQuickConnectResult = decode(
            &json!({
                "Secret": "sec-xyz",
                "Code": "   ",
                "Authenticated": false
            })
            .to_string(),
        )
        .unwrap();
        assert!(matches!(
            map_quick_connect_session(missing_code),
            Err(ButterfinError::Decode { .. })
        ));

        let missing_secret: RawQuickConnectResult = decode(
            &json!({
                "Secret": "",
                "Code": "123456",
                "Authenticated": false
            })
            .to_string(),
        )
        .unwrap();
        assert!(matches!(
            map_quick_connect_session(missing_secret),
            Err(ButterfinError::Decode { .. })
        ));
    }

    #[test]
    fn maps_idle_backdrop_with_and_without_logo_and_filters_missing_backdrops() {
        let with_logo: RawBaseItem = decode(
            &json!({
                "Id": "mov-1",
                "Name": "Dune",
                "Type": "Movie",
                "ProductionYear": 2021,
                "BackdropImageTags": ["bd-1"],
                "ImageTags": { "Logo": "logo-1", "Primary": "prim-1" }
            })
            .to_string(),
        )
        .unwrap();
        let without_logo: RawBaseItem = decode(
            &json!({
                "Id": "ser-1",
                "Name": "Andor",
                "Type": "Series",
                "ProductionYear": 0,
                "BackdropImageTags": [" ", "bd-2"],
                "ImageTags": { "Logo": "   " }
            })
            .to_string(),
        )
        .unwrap();
        let missing_backdrop: RawBaseItem = decode(
            &json!({
                "Id": "mov-2",
                "Name": "No Backdrop",
                "Type": "Movie",
                "ProductionYear": 2023,
                "BackdropImageTags": [],
                "ImageTags": { "Logo": "logo-2" }
            })
            .to_string(),
        )
        .unwrap();

        let widths = DisplayProfile::Tv.image_widths();
        assert_eq!(
            map_idle_backdrop("https://jf.local", with_logo, widths),
            Some(IdleBackdropItem {
                id: "mov-1".into(),
                title: "Dune".into(),
                year: Some(2021),
                backdrop_url: "https://jf.local/Items/mov-1/Images/Backdrop/0?maxWidth=1280&quality=85&format=webp&tag=bd-1".into(),
                logo_url: Some("https://jf.local/Items/mov-1/Images/Logo?maxWidth=600&quality=90&format=webp&tag=logo-1".into()),
            })
        );
        assert_eq!(
            map_idle_backdrop("https://jf.local", without_logo, widths),
            Some(IdleBackdropItem {
                id: "ser-1".into(),
                title: "Andor".into(),
                year: None,
                backdrop_url: "https://jf.local/Items/ser-1/Images/Backdrop/1?maxWidth=1280&quality=85&format=webp&tag=bd-2".into(),
                logo_url: None,
            })
        );
        assert_eq!(
            map_idle_backdrop("https://jf.local", missing_backdrop, widths),
            None
        );
    }

    #[test]
    fn maps_box_set_item_as_collection_card() {
        let raw: RawBaseItem = decode(
            &json!({
                "Id": "col-dune",
                "Name": "Dune Collection",
                "Type": "BoxSet",
                "Overview": "Epic desert saga.",
                "ImageTags": { "Primary": "p-col" },
                "BackdropImageTags": ["bg-col"],
                "UserData": { "Played": false, "IsFavorite": true }
            })
            .to_string(),
        )
        .unwrap();

        let card = map_card(
            "https://jf.local",
            raw,
            CardAspect::Poster,
            DisplayProfile::Tv.image_widths(),
        );
        assert_eq!(card.id, "col-dune");
        assert_eq!(card.title, "Dune Collection");
        assert_eq!(card.kind, MediaKind::Collection);
        assert_eq!(card.click_action, CardClickAction::OpenCollection);
        assert_eq!(card.badge, None);
        assert!(card.is_favorite);
        assert_eq!(
            card.image_url.as_deref(),
            Some(
                "https://jf.local/Items/col-dune/Images/Primary?maxWidth=260&quality=85&format=webp&tag=p-col"
            )
        );
    }

    #[test]
    fn maps_item_detail_forwards_similar_extras_and_local_trailer_id() {
        let widths = DisplayProfile::Tv.image_widths();
        let main_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-1",
                "Name": "Arrival",
                "Type": "Movie",
                "ProductionYear": 2016
            })
            .to_string(),
        )
        .unwrap();
        let similar_raw: RawBaseItem = decode(
            &json!({
                "Id": "mov-2",
                "Name": "Interstellar",
                "Type": "Movie",
                "ProductionYear": 2014
            })
            .to_string(),
        )
        .unwrap();
        let extra_raw: RawBaseItem = decode(
            &json!({
                "Id": "ext-1",
                "Name": "Behind the Scenes",
                "Type": "Video"
            })
            .to_string(),
        )
        .unwrap();

        let similar = vec![map_card(
            "https://jf.local",
            similar_raw,
            CardAspect::Poster,
            widths,
        )];
        let extras = vec![map_card(
            "https://jf.local",
            extra_raw,
            CardAspect::Backdrop,
            widths,
        )];
        let detail = map_item_detail(
            "https://jf.local",
            main_item,
            similar.clone(),
            extras.clone(),
            Some("trl-1".into()),
            widths,
        );

        assert_eq!(detail.similar, similar);
        assert_eq!(detail.extras, extras);
        assert_eq!(detail.local_trailer_id.as_deref(), Some("trl-1"));
    }

    #[test]
    fn maps_playback_plan_artwork_url_and_media_kind_for_movies_and_episodes() {
        let playback_json = json!({
            "PlaySessionId": "sess-art",
            "MediaSources": [{
                "Id": "src-art",
                "Container": "mkv",
                "SupportsDirectPlay": true,
                "MediaStreams": []
            }]
        })
        .to_string();

        let movie_item: RawBaseItem = decode(
            &json!({
                "Id": "mov-7",
                "Name": "Arrival",
                "Type": "Movie",
                "ProductionYear": 2016,
                "ImageTags": { "Primary": "mov-tag" }
            })
            .to_string(),
        )
        .unwrap();
        let tv_widths = DisplayProfile::Tv.image_widths();
        let movie_plan = map_playback_plan(
            PlaybackContext {
                image_widths: tv_widths,
                ..default_playback_context()
            },
            &movie_item,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(movie_plan.media_kind, Some(MediaKind::Movie));
        assert_eq!(movie_plan.series_id, None);
        assert_eq!(
            movie_plan.artwork_url.as_deref(),
            Some(
                "https://jf.local/Items/mov-7/Images/Primary?maxWidth=260&quality=85&format=webp&tag=mov-tag"
            )
        );

        let episode_item: RawBaseItem = decode(
            &json!({
                "Id": "ep-4",
                "Name": "The You You Are",
                "Type": "Episode",
                "SeriesId": "ser-1",
                "SeriesName": "Severance",
                "ParentIndexNumber": 1,
                "IndexNumber": 4,
                "ImageTags": { "Primary": "ep-tag" },
                "SeriesPrimaryImageTag": "ser-tag"
            })
            .to_string(),
        )
        .unwrap();
        let mobile_widths = DisplayProfile::Mobile.image_widths();
        let episode_plan = map_playback_plan(
            PlaybackContext {
                image_widths: mobile_widths,
                ..default_playback_context()
            },
            &episode_item,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(episode_plan.media_kind, Some(MediaKind::Episode));
        assert_eq!(episode_plan.series_id.as_deref(), Some("ser-1"));
        assert_eq!(
            episode_plan.artwork_url.as_deref(),
            Some(
                "https://jf.local/Items/ep-4/Images/Primary?maxWidth=360&quality=85&format=webp&tag=ep-tag"
            )
        );

        let fallback_episode_item: RawBaseItem = decode(
            &json!({
                "Id": "ep-5",
                "Name": "The Grim Barbarity of Optics and Design",
                "Type": "Episode",
                "SeriesId": "ser-1",
                "SeriesName": "Severance",
                "ParentIndexNumber": 1,
                "IndexNumber": 5,
                "SeriesPrimaryImageTag": "ser-tag"
            })
            .to_string(),
        )
        .unwrap();
        let fallback_episode_plan = map_playback_plan(
            PlaybackContext {
                image_widths: tv_widths,
                ..default_playback_context()
            },
            &fallback_episode_item,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(fallback_episode_plan.media_kind, Some(MediaKind::Episode));
        assert_eq!(
            fallback_episode_plan.artwork_url.as_deref(),
            Some(
                "https://jf.local/Items/ser-1/Images/Primary?maxWidth=560&quality=85&format=webp&tag=ser-tag"
            )
        );

        let untagged_movie: RawBaseItem = decode(
            &json!({
                "Id": "mov-empty",
                "Name": "No Art",
                "Type": "Movie"
            })
            .to_string(),
        )
        .unwrap();
        let untagged_plan = map_playback_plan(
            default_playback_context(),
            &untagged_movie,
            decode(&playback_json).unwrap(),
        )
        .unwrap();
        assert_eq!(untagged_plan.media_kind, Some(MediaKind::Movie));
        assert_eq!(untagged_plan.artwork_url, None);
    }

    #[test]
    fn maps_and_sorts_remote_subtitles_deterministically_handling_nan_and_missing_fields() {
        let json_payload = json!([
            { "Id": "   ", "Name": "Blank" },
            { "Id": "..", "Name": "DotDot" },
            { "Id": ".", "Name": "Dot" },
            { "Id": "sub\nid", "Name": "Ctrl" },
            {
                "Id": "sub-low", "Name": "  zeta.srt ", "ProviderName": "  OpenSubtitles  ",
                "Format": " .SRT ", "ThreeLetterISOLanguageName": " FRE ", "Language": "eng",
                "DownloadCount": 40, "CommunityRating": 7.5, "IsHashMatch": false,
                "Forced": true, "IsForced": false, "HearingImpaired": true, "IsHearingImpaired": false
            },
            { "Id": "sub-hash-unrated", "Name": "Hash Match Unrated", "ProviderName": "SubDB", "Format": "ASS", "Language": "ger", "DownloadCount": 5, "IsHashMatch": true },
            { "Id": "sub-hash-rated", "Name": "Hash Match Rated", "ProviderName": "OpenSubtitles", "Format": "vtt", "ThreeLetterISOLanguageName": "eng", "DownloadCount": 2, "CommunityRating": 9.2, "IsHashMatch": true, "IsForced": false, "IsHearingImpaired": true },
            { "Id": "sub-high-rating-low-dl", "Name": "Beta Release", "DownloadCount": 10, "CommunityRating": 8.0, "IsHashMatch": false },
            { "Id": "sub-high-rating-high-dl-b", "Name": "alpha release", "DownloadCount": 500, "CommunityRating": 8.0, "IsHashMatch": false },
            { "Id": "sub-high-rating-high-dl-a", "Name": "Alpha Release", "DownloadCount": 500, "CommunityRating": 8.0, "IsHashMatch": false },
            { "Id": "sub-zero-rating-low-dl", "Name": "Zero Rated Low DL", "DownloadCount": 50, "CommunityRating": 0.0, "IsHashMatch": false },
            { "Id": "sub-negative-rating", "Name": "Negative Rated", "DownloadCount": 150, "CommunityRating": -2.0, "IsHashMatch": false },
            { "Id": "sub-negative-dl", "Name": "   ", "ProviderName": "   ", "Format": "...", "DownloadCount": -3 },
            { "Id": "sub-hash-rated", "Name": "Duplicate Lower Ranked Entry", "IsHashMatch": false, "DownloadCount": 1 }
        ])
        .to_string();

        let mut parsed: Vec<RawRemoteSubtitleInfo> = decode(&json_payload).unwrap();
        for (id, dl, rating) in [
            ("sub-nan-rating", 100, f32::NAN),
            ("sub-inf-rating", 200, f32::INFINITY),
        ] {
            parsed.push(RawRemoteSubtitleInfo {
                id: Some(id.into()),
                name: Some(id.into()),
                provider_name: None,
                format: None,
                three_letter_iso_language_name: None,
                language: None,
                download_count: Some(dl),
                community_rating: Some(rating),
                is_hash_match: Some(false),
                forced: None,
                is_forced: None,
                hearing_impaired: None,
                is_hearing_impaired: None,
            });
        }

        let results = map_remote_subtitles(parsed);
        let ids: Vec<&str> = results.iter().map(|r| r.id.as_str()).collect();
        assert_eq!(
            ids,
            vec![
                "sub-hash-rated",
                "sub-hash-unrated",
                "sub-high-rating-high-dl-a",
                "sub-high-rating-high-dl-b",
                "sub-high-rating-low-dl",
                "sub-low",
                "sub-inf-rating",
                "sub-negative-rating",
                "sub-nan-rating",
                "sub-zero-rating-low-dl",
                "sub-negative-dl",
            ]
        );
        assert_eq!(
            results[0],
            RemoteSubtitleResult {
                id: "sub-hash-rated".into(),
                name: "Hash Match Rated".into(),
                provider_name: Some("OpenSubtitles".into()),
                format: Some("vtt".into()),
                language: Some("eng".into()),
                normalized_language: Some("en".into()),
                download_count: Some(2),
                community_rating: Some(9.2),
                is_hash_match: true,
                is_forced: false,
                is_hearing_impaired: true,
            }
        );
        assert_eq!(
            (
                results[1].language.as_deref(),
                results[1].normalized_language.as_deref()
            ),
            (Some("ger"), Some("de"))
        );
        assert_eq!(
            (
                results[5].name.as_str(),
                results[5].provider_name.as_deref(),
                results[5].format.as_deref(),
                results[5].language.as_deref(),
                results[5].normalized_language.as_deref(),
                results[5].is_forced,
                results[5].is_hearing_impaired,
            ),
            (
                "zeta.srt",
                Some("OpenSubtitles"),
                Some("srt"),
                Some("fre"),
                Some("fr"),
                true,
                true
            )
        );
        for item in &results[6..=9] {
            assert_eq!(item.community_rating, None);
        }
        assert_eq!(
            (
                results[10].name.as_str(),
                results[10].provider_name.as_deref(),
                results[10].format.as_deref(),
                results[10].download_count,
            ),
            ("sub-negative-dl", None, None, None)
        );
    }

    #[test]
    fn original_compatibility_warning_handles_audio_containers_hdr_and_missing_user_data() {
        let phone_audio = AudioCodecPreference::DeviceSupported {
            codecs: vec![AudioCodec::Aac, AudioCodec::Ac3, AudioCodec::Eac3],
        };
        let phone_video = VideoCodecPreference::DeviceSupported {
            codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
        };
        let ep = |id,
                  container,
                  video: serde_json::Value,
                  audio: serde_json::Value|
         -> RawBaseItem {
            decode(
                &json!({
                    "Id": id, "Name": id, "Type": "Episode", "SeriesId": "ser-1",
                    "MediaSources": [{ "Id": format!("ms-{id}"), "Container": container, "MediaStreams": [video, audio] }]
                })
                .to_string(),
            )
            .unwrap()
        };
        let items = vec![
            decode(&json!({
                "Id": "ep-1", "Name": "Kassa", "Type": "Episode", "SeriesId": "ser-1", "SeriesName": "Andor",
                "UserData": { "Played": false, "PlaybackPositionTicks": 600_000_000_u64 },
                "MediaSources": [{
                    "Id": "ms-1", "Container": "mkv", "DefaultAudioStreamIndex": 1,
                    "MediaStreams": [
                        { "Index": 0, "Type": "Video", "Codec": "hevc", "VideoRange": "SDR", "IsDefault": true },
                        { "Index": 1, "Type": "Audio", "Codec": "truehd", "Channels": 8, "IsDefault": true },
                        { "Index": 2, "Type": "Audio", "Codec": "aac", "Channels": 2, "IsDefault": false }
                    ]
                }]
            }).to_string()).unwrap(),
            ep("ep-2", "avi", json!({ "Index": 0, "Type": "Video", "Codec": "h264" }), json!({ "Index": 1, "Type": "Audio", "Channels": 2 })),
            ep("ep-3", "mkv", json!({ "Index": 0, "Type": "Video", "Codec": "hevc", "VideoRange": "HDR", "VideoRangeType": "Unknown" }), json!({ "Index": 1, "Type": "Audio", "Channels": 2 })),
            ep("ep-4", "mkv", json!({ "Index": 0, "Type": "Video", "Codec": "hevc", "VideoRangeType": "DOVIWithELHDR10Plus" }), json!({ "Index": 1, "Type": "Audio", "Channels": 2 })),
        ];
        let c = map_series_download_candidates(
            "ser-1",
            items,
            HdrCapabilities::SDR_ONLY,
            &phone_audio,
            &phone_video,
        );
        assert_eq!(c[0].resume_position_ms, 60_000);
        assert_eq!(
            c.iter()
                .map(|x| x.original_compatibility_warning)
                .collect::<Vec<_>>(),
            vec![
                Some(DownloadCompatibilityWarning::UnsupportedAudio),
                Some(DownloadCompatibilityWarning::UnsupportedVideo),
                Some(DownloadCompatibilityWarning::UnsupportedHdr),
                Some(DownloadCompatibilityWarning::UnsupportedHdr),
            ]
        );
        let hdr10 = HdrCapabilities {
            hdr10: true,
            hdr10_plus: false,
            hlg: false,
            dolby_vision: false,
        };
        let ok = map_series_download_candidates(
            "ser-1",
            vec![ep(
                "ep-5",
                "mkv",
                json!({ "Index": 0, "Type": "Video", "Codec": "hevc", "VideoRangeType": "DOVIWithEL" }),
                json!({ "Index": 1, "Type": "Audio", "Channels": 2 }),
            )],
            hdr10,
            &phone_audio,
            &phone_video,
        );
        assert_eq!(ok[0].original_compatibility_warning, None);

        let no_ud: RawBaseItem =
            decode(&json!({ "Id": "mov-u", "Name": "New", "Type": "Movie" }).to_string()).unwrap();
        assert_eq!(
            map_items_user_data(vec![no_ud]).get("mov-u"),
            Some(&ServerItemUserData {
                played: false,
                playback_position_ms: 0,
                last_played_epoch_ms: None
            })
        );
    }

    #[test]
    fn download_plan_validates_m3u8_normalizes_transcoded_metadata_and_selects_default_srt() {
        let episode: RawBaseItem = decode(
            &json!({
                "Id": "ep-1", "Name": "Kassa", "Type": "Episode", "SeriesId": "ser-1",
                "SeriesName": "Andor", "SeriesPrimaryImageTag": "tag-ser", "ImageTags": { "Primary": "tag-ep" },
                "ParentIndexNumber": 1, "IndexNumber": 1, "RunTimeTicks": 24_000_000_000_u64
            })
            .to_string(),
        )
        .unwrap();
        let phone_audio = AudioCodecPreference::DeviceSupported {
            codecs: vec![AudioCodec::Aac],
        };
        let phone_video = VideoCodecPreference::DeviceSupported {
            codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
        };
        let plan_with = |quality, hdr, url: &str| {
            let info: RawPlaybackInfoResponse = decode(
                &json!({
                    "PlaySessionId": "ps-dl",
                    "MediaSources": [{
                        "Id": "ms-1", "Container": "mkv", "Bitrate": 52_000_000_u32,
                        "TranscodingUrl": url, "DefaultSubtitleStreamIndex": -1,
                        "MediaStreams": [
                            { "Index": 0, "Type": "Video", "Codec": "hevc", "Width": 3840, "Height": 2160, "AverageFrameRate": 23.976, "VideoRange": "HDR", "VideoRangeType": "HDR10", "IsDefault": true },
                            { "Index": 1, "Type": "Audio", "Codec": "truehd", "Language": "eng", "Channels": 8, "DisplayTitle": "English TrueHD 7.1", "IsDefault": true },
                            { "Index": 2, "Type": "Audio", "Codec": "aac", "Language": "fra", "Channels": 2, "IsDefault": false },
                            { "Index": 3, "Type": "Subtitle", "Codec": "subrip", "Language": "eng", "IsForced": true, "DeliveryMethod": "Embed" }
                        ]
                    }]
                })
                .to_string(),
            )
            .unwrap();
            map_server_download_plan(
                DownloadPlanContext {
                    base_url: "https://jf.local",
                    device_id: "dev-phone",
                    auth_header: "MediaBrowser Token=\"tok\"",
                    image_widths: DisplayProfile::Mobile.image_widths(),
                    quality,
                    hdr,
                    audio_codecs: &phone_audio,
                    video_codecs: &phone_video,
                    media_source_id: None,
                    audio_stream_index: None,
                    burn_in_subtitle_index: None,
                    segments: Vec::new(),
                },
                &episode,
                info,
            )
        };

        for bad in [
            "/videos/ep-1/stream.mp4?PlaySessionId=p",
            "/videos/ep-1/stream.mp4?x=.m3u8",
            "file:///a.m3u8",
            "  ",
        ] {
            assert!(matches!(
                plan_with(
                    DownloadQuality::DataSaver480p,
                    HdrCapabilities::SDR_ONLY,
                    bad
                ),
                Err(ButterfinError::Decode { .. })
            ));
        }

        let p480 = plan_with(
            DownloadQuality::DataSaver480p,
            HdrCapabilities::SDR_ONLY,
            " /videos/ep-1/master.m3u8?PlaySessionId=ps ",
        )
        .unwrap();
        let (mi, mb) = (&p480.snapshot.media_info, &p480.snapshot.media_badges);
        assert!(
            p480.poster_url
                .as_deref()
                .unwrap()
                .contains("/Items/ser-1/Images/Primary")
        );
        assert_eq!(
            (
                mi.container.as_deref(),
                mi.video_codec.as_deref(),
                mi.video_width,
                mi.video_height,
                mi.video_range.as_deref()
            ),
            (Some("TS"), Some("H264"), Some(853), Some(480), None)
        );
        assert_eq!(
            (mi.audio_codec.as_deref(), mi.audio_channels),
            (Some("AAC"), Some(2))
        );
        assert_eq!(
            (
                p480.snapshot.audio_tracks.len(),
                p480.snapshot.audio_tracks[0].title.as_deref(),
                p480.snapshot.audio_tracks[0].channel_layout.as_deref()
            ),
            (1, None, Some("stereo"))
        );
        assert_eq!(
            (
                mb.resolution,
                mb.video_range.as_deref(),
                mb.audio_codec.as_deref(),
                mb.audio_channels
            ),
            (
                Some(VideoResolutionTier::Other { height: 480 }),
                None,
                Some("AAC"),
                Some(AudioChannelLayout::Stereo)
            )
        );
        assert_eq!(
            p480.snapshot.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );
        assert_eq!(
            p480.snapshot.subtitle_tracks[0].url.as_deref(),
            Some("https://jf.local/Videos/ep-1/ms-1/Subtitles/3/0/Stream.srt")
        );

        let hdr10 = HdrCapabilities {
            hdr10: true,
            hdr10_plus: false,
            hlg: false,
            dolby_vision: false,
        };
        let p1080 = plan_with(
            DownloadQuality::High1080p,
            hdr10,
            "/videos/ep-1/master.m3u8?SegmentContainer=mp4&VideoCodec=hevc&AudioChannels=6",
        )
        .unwrap();
        let (mi2, mb2) = (&p1080.snapshot.media_info, &p1080.snapshot.media_badges);
        assert_eq!(
            (
                mi2.container.as_deref(),
                mi2.video_codec.as_deref(),
                mi2.video_range.as_deref(),
                mi2.audio_channels
            ),
            (Some("MP4"), Some("HEVC"), Some("HDR10"), Some(6))
        );
        assert_eq!(
            (
                mb2.resolution,
                mb2.video_range.as_deref(),
                mb2.audio_channels
            ),
            (
                Some(VideoResolutionTier::Hd1080p),
                Some("HDR10"),
                Some(AudioChannelLayout::Surround51)
            )
        );
    }
}
