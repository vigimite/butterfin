mod client;
mod dto;
mod mapper;

use serde::Serialize;

use crate::domain::presentation;
use crate::domain::{
    ActiveSession, ButterfinError, CardAspect, DeviceIdentity, EpisodeItem, HdrCapabilities,
    HomeFeed, ImageWidths, ItemDetail, ItemId, LibraryPage, LibraryQuery, LibrarySort, MediaCard,
    MediaRail, MediaServer, PlayMethod, PlaybackEvent, PlaybackPlan, PlaybackReport, RailKind,
    SeriesOverview, ServerInfo, ServerUrl,
};

use client::{HttpClient, append_query, build_auth_header};
use dto::{
    AuthByNameRequest, RawAuthResponse, RawBaseItem, RawCollectionType, RawItemType,
    RawItemsResponse, decode,
};

const HOME_FIELDS: &str = "Overview,CommunityRating,OfficialRating,PrimaryImageAspectRatio";
const LIBRARY_FIELDS: &str = "Overview,CommunityRating,OfficialRating";
const EPISODE_FIELDS: &str = "Overview,CommunityRating,OfficialRating,PrimaryImageAspectRatio";

const RAIL_CONTINUE_WATCHING: &str = "continue-watching";
const RAIL_NEXT_UP: &str = "next-up";
const RAIL_LATEST: &str = "latest";

pub(crate) struct JellyfinServer {
    client: HttpClient,
}

impl JellyfinServer {
    pub(crate) fn new() -> Result<Self, ButterfinError> {
        Ok(Self {
            client: HttpClient::new()?,
        })
    }

    async fn get_item(
        &self,
        base: &str,
        uid: &str,
        item_id: &str,
        auth: &str,
    ) -> Result<RawBaseItem, ButterfinError> {
        let url = format!("{base}/Users/{uid}/Items/{item_id}");
        let body = self.client.get_text(&url, Some(auth)).await?;
        decode(&body)
    }

    async fn resolve_series_episode(
        &self,
        base: &str,
        uid: &str,
        series_id: &str,
        auth: &str,
    ) -> Result<RawBaseItem, ButterfinError> {
        let next_up_url = format!("{base}/Shows/NextUp");
        let next_up_query = [
            ("SeriesId", series_id),
            ("UserId", uid),
            ("Limit", "1"),
        ];
        match self
            .client
            .get_text_with_query(&next_up_url, &next_up_query, Some(auth))
            .await
        {
            Ok(body) => {
                let envelope: RawItemsResponse = decode(&body)?;
                if let Some(first) = envelope.items.into_iter().next() {
                    return Ok(first);
                }
            }
            Err(ButterfinError::Http { status: 404, .. }) => {}
            Err(err) => return Err(err),
        }

        let episodes_url = format!("{base}/Shows/{series_id}/Episodes");
        let episodes_query = [("UserId", uid), ("Limit", "1")];
        let body = self
            .client
            .get_text_with_query(&episodes_url, &episodes_query, Some(auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        envelope
            .items
            .into_iter()
            .next()
            .ok_or_else(|| ButterfinError::Decode {
                reason: "series has no playable episodes".into(),
            })
    }

    async fn list_season_episodes(
        &self,
        base: &str,
        uid: &str,
        series_id: &str,
        season_id: &str,
        auth: &str,
    ) -> Result<Vec<RawBaseItem>, ButterfinError> {
        let url = format!("{base}/Shows/{series_id}/Episodes");
        let query = [
            ("SeasonId", season_id),
            ("UserId", uid),
            ("Fields", EPISODE_FIELDS),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Thumb,Backdrop"),
        ];
        let body = self
            .client
            .get_text_with_query(&url, &query, Some(auth))
            .await?;
        Ok(decode::<RawItemsResponse>(&body)?.items)
    }
}

impl MediaServer for JellyfinServer {
    async fn ping(&self, server_url: &ServerUrl) -> Result<ServerInfo, ButterfinError> {
        let url = format!("{}/System/Info/Public", server_url.as_str());
        let body = self.client.get_text(&url, None).await?;
        Ok(mapper::map_server_info(decode(&body)?))
    }

    async fn authenticate(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
        username: &str,
        password: &str,
    ) -> Result<ActiveSession, ButterfinError> {
        let base = server_url.as_str();
        let auth_header = build_auth_header(identity, None);
        let auth_url = format!("{base}/Users/AuthenticateByName");
        let auth_req = AuthByNameRequest {
            username,
            pw: password,
        };

        let (auth_res, public_info) = tokio::try_join!(
            self.client.post_json_text(&auth_url, &auth_header, &auth_req),
            self.ping(server_url),
        )?;

        let parsed: RawAuthResponse = decode(&auth_res)?;

        Ok(ActiveSession {
            server_url: server_url.clone(),
            server_name: public_info.server_name,
            server_id: parsed.server_id.unwrap_or(public_info.id),
            user_id: parsed.user.id,
            username: parsed.user.name,
            access_token: parsed.access_token,
        })
    }

    async fn home(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        widths: ImageWidths,
    ) -> Result<HomeFeed, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let uid = session.user_id.as_str();

        let resume_url = format!("{base}/Users/{uid}/Items/Resume");
        let resume_query = [
            ("Limit", "20"),
            ("Recursive", "true"),
            ("Fields", HOME_FIELDS),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("MediaTypes", "Video"),
        ];

        let next_up_url = format!("{base}/Shows/NextUp");
        let next_up_query = [
            ("UserId", uid),
            ("Limit", "20"),
            ("Fields", HOME_FIELDS),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("EnableResumable", "false"),
        ];

        let views_url = format!("{base}/Users/{uid}/Views");

        let (resume_body, next_up_body, views_body) = tokio::try_join!(
            self.client
                .get_text_with_query(&resume_url, &resume_query, Some(&auth)),
            self.client
                .get_text_with_query(&next_up_url, &next_up_query, Some(&auth)),
            self.client.get_text(&views_url, Some(&auth)),
        )?;

        let resume_items = decode::<RawItemsResponse>(&resume_body)?.items;
        let next_up_items = decode::<RawItemsResponse>(&next_up_body)?.items;
        let views = decode::<RawItemsResponse>(&views_body)?.items;

        let video_libraries: Vec<RawBaseItem> = views
            .into_iter()
            .filter(|v| v.collection_type.is_none_or(RawCollectionType::is_video))
            .collect();

        let libraries = video_libraries
            .iter()
            .map(mapper::map_library_summary)
            .collect();

        let mut latest_tasks = Vec::with_capacity(video_libraries.len());
        for lib in &video_libraries {
            let client = self.client.clone();
            let auth = auth.clone();
            let latest_url = format!("{base}/Users/{uid}/Items/Latest");
            let latest_query = [
                ("ParentId", lib.id.clone()),
                ("Limit", "20".into()),
                ("Fields", HOME_FIELDS.into()),
                ("ImageTypeLimit", "1".into()),
                ("EnableImageTypes", "Primary,Backdrop,Thumb".into()),
            ];
            latest_tasks.push(tokio::spawn(async move {
                let body = client
                    .get_text_with_query(&latest_url, &latest_query, Some(&auth))
                    .await?;
                decode::<Vec<RawBaseItem>>(&body)
            }));
        }

        let mut rails = Vec::new();

        if !resume_items.is_empty() {
            rails.push(MediaRail {
                id: RAIL_CONTINUE_WATCHING.into(),
                title: "Continue Watching".into(),
                kind: RailKind::ContinueWatching,
                items: resume_items
                    .into_iter()
                    .map(|item| mapper::map_card(base, item, CardAspect::Backdrop, widths))
                    .collect(),
            });
        }

        if !next_up_items.is_empty() {
            rails.push(MediaRail {
                id: RAIL_NEXT_UP.into(),
                title: "Next Up".into(),
                kind: RailKind::NextUp,
                items: next_up_items
                    .into_iter()
                    .map(|item| mapper::map_card(base, item, CardAspect::Backdrop, widths))
                    .collect(),
            });
        }

        for (lib, task) in video_libraries.into_iter().zip(latest_tasks) {
            let items = task
                .await
                .map_err(|e| ButterfinError::Network {
                    reason: format!("latest rail task failed: {e}"),
                })??;
            if items.is_empty() {
                continue;
            }
            rails.push(MediaRail {
                id: format!("{RAIL_LATEST}-{}", lib.id),
                title: format!("Latest in {}", lib.name),
                kind: RailKind::Latest,
                items: items
                    .into_iter()
                    .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
                    .collect(),
            });
        }

        Ok(HomeFeed { libraries, rails })
    }

    async fn library_page(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &LibraryQuery,
        widths: ImageWidths,
    ) -> Result<LibraryPage, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let url = format!("{base}/Users/{}/Items", session.user_id);

        let mut params: Vec<(&str, String)> = vec![
            ("ParentId", query.library_id.as_str().to_string()),
            ("Recursive", "true".into()),
            ("IncludeItemTypes", "Movie,Series".into()),
            ("Fields", LIBRARY_FIELDS.into()),
            ("ImageTypeLimit", "1".into()),
            ("EnableImageTypes", "Primary,Backdrop".into()),
            ("StartIndex", query.start_index.to_string()),
            ("Limit", query.limit.to_string()),
        ];

        match query.sort {
            LibrarySort::TitleAsc => {
                params.push(("SortBy", "SortName".into()));
                params.push(("SortOrder", "Ascending".into()));
            }
            LibrarySort::RecentlyAdded => {
                params.push(("SortBy", "DateCreated,SortName".into()));
                params.push(("SortOrder", "Descending".into()));
            }
            LibrarySort::Unwatched => {
                params.push(("Filters", "IsUnplayed".into()));
                params.push(("SortBy", "SortName".into()));
                params.push(("SortOrder", "Ascending".into()));
            }
        }

        if let Some(starts_with) = query.starts_with.as_deref() {
            if starts_with == "#" {
                params.push(("NameLessThan", "A".into()));
            } else {
                params.push(("NameStartsWith", starts_with.to_string()));
            }
        }

        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        let items: Vec<MediaCard> = envelope
            .items
            .into_iter()
            .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
            .collect();
        let loaded = query.start_index.saturating_add(items.len() as u32);
        let next_start_index =
            (loaded < envelope.total_record_count && !items.is_empty()).then_some(loaded);

        Ok(LibraryPage {
            items,
            total_count: envelope.total_record_count,
            next_start_index,
        })
    }

    async fn series(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        widths: ImageWidths,
    ) -> Result<SeriesOverview, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let uid = session.user_id.as_str();
        let sid = series_id.as_str();

        let seasons_url = format!("{base}/Shows/{sid}/Seasons");
        let seasons_query = [("UserId", uid), ("Fields", "ItemCounts")];

        let (series, seasons_body) = tokio::try_join!(
            self.get_item(base, uid, sid, &auth),
            self.client
                .get_text_with_query(&seasons_url, &seasons_query, Some(&auth)),
        )?;

        let seasons = decode::<RawItemsResponse>(&seasons_body)?.items;
        let selected_season_id = mapper::select_default_season_id(&seasons);
        let episodes = match selected_season_id.as_deref() {
            Some(season_id) => {
                self.list_season_episodes(base, uid, sid, season_id, &auth)
                    .await?
            }
            None => Vec::new(),
        };

        Ok(mapper::map_series_overview(
            base,
            series,
            seasons,
            selected_season_id,
            episodes,
            widths,
        ))
    }

    async fn season_episodes(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        season_id: &ItemId,
        widths: ImageWidths,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let episodes = self
            .list_season_episodes(
                base,
                &session.user_id,
                series_id.as_str(),
                season_id.as_str(),
                &auth,
            )
            .await?;
        Ok(episodes
            .into_iter()
            .map(|ep| mapper::map_episode_item(base, ep, widths))
            .collect())
    }

    async fn detail(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        widths: ImageWidths,
    ) -> Result<ItemDetail, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let item = self
            .get_item(base, &session.user_id, item_id.as_str(), &auth)
            .await?;
        Ok(mapper::map_item_detail(base, item, widths))
    }

    async fn set_played(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        played: bool,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = format!(
            "{}/Users/{}/PlayedItems/{}",
            session.server_url.as_str(),
            session.user_id,
            item_id.as_str(),
        );
        if played {
            self.client.post_empty(&url, &auth).await
        } else {
            self.client.delete_empty(&url, &auth).await
        }
    }

    async fn search(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &str,
        limit: u32,
        widths: ImageWidths,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let url = format!("{base}/Users/{}/Items", session.user_id);
        let limit_str = limit.to_string();
        let params = [
            ("SearchTerm", query),
            ("Recursive", "true"),
            ("IncludeItemTypes", "Movie,Series,Episode"),
            ("Fields", LIBRARY_FIELDS),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("Limit", limit_str.as_str()),
        ];

        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(envelope
            .items
            .into_iter()
            .map(|item| {
                let aspect = match item.item_type {
                    RawItemType::Episode => CardAspect::Backdrop,
                    RawItemType::Movie | RawItemType::Series | RawItemType::Other => {
                        CardAspect::Poster
                    }
                };
                mapper::map_card(base, item, aspect, widths)
            })
            .collect())
    }

    async fn playback(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        hdr: HdrCapabilities,
    ) -> Result<PlaybackPlan, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let uid = session.user_id.as_str();

        let mut item = self.get_item(base, uid, item_id.as_str(), &auth).await?;

        if item.item_type == RawItemType::Series {
            item = self
                .resolve_series_episode(base, uid, &item.id, &auth)
                .await?;
        }

        let playback_url = append_query(
            &format!("{base}/Items/{}/PlaybackInfo", item.id),
            &[("UserId", uid)],
        );
        let request_body = build_android_playback_request(uid, hdr);
        let playback_json = self
            .client
            .post_json_text(&playback_url, &auth, &request_body)
            .await?;
        let playback_info = decode(&playback_json)?;

        mapper::map_playback_plan(base, &identity.device_id, &auth, &item, playback_info)
    }

    async fn report_playback(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        report: &PlaybackReport,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let (endpoint, payload) = build_playback_report(base, report);
        self.client.post_json_empty(&endpoint, &auth, &payload).await
    }
}

#[derive(Serialize)]
enum JellyfinPlayMethod {
    DirectPlay,
    Transcode,
}

impl From<PlayMethod> for JellyfinPlayMethod {
    fn from(method: PlayMethod) -> Self {
        match method {
            PlayMethod::DirectPlay => Self::DirectPlay,
            PlayMethod::Transcode => Self::Transcode,
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "lowercase")]
enum PlaybackProgressEvent {
    TimeUpdate,
    Pause,
    Unpause,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct PlaybackPlayingPayload<'a> {
    item_id: &'a str,
    media_source_id: &'a str,
    play_session_id: &'a str,
    position_ticks: u64,
    play_method: JellyfinPlayMethod,
    is_paused: bool,
    can_seek: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    event_name: Option<PlaybackProgressEvent>,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct PlaybackStopPayload<'a> {
    item_id: &'a str,
    media_source_id: &'a str,
    play_session_id: &'a str,
    position_ticks: u64,
}

#[derive(Serialize)]
#[serde(untagged)]
enum PlaybackReportPayload<'a> {
    Playing(PlaybackPlayingPayload<'a>),
    Stopped(PlaybackStopPayload<'a>),
}

fn build_playback_report<'a>(
    base: &str,
    report: &'a PlaybackReport,
) -> (String, PlaybackReportPayload<'a>) {
    let position_ticks = presentation::ms_to_ticks(report.position_ms);
    let playing = |event_name, is_paused| {
        PlaybackReportPayload::Playing(PlaybackPlayingPayload {
            item_id: report.item_id.as_str(),
            media_source_id: &report.media_source_id,
            play_session_id: &report.play_session_id,
            position_ticks,
            play_method: report.play_method.into(),
            is_paused,
            can_seek: true,
            event_name,
        })
    };

    let (path, payload) = match report.event {
        PlaybackEvent::Started => ("/Sessions/Playing", playing(None, false)),
        PlaybackEvent::Progress => (
            "/Sessions/Playing/Progress",
            playing(Some(PlaybackProgressEvent::TimeUpdate), false),
        ),
        PlaybackEvent::Paused => (
            "/Sessions/Playing/Progress",
            playing(Some(PlaybackProgressEvent::Pause), true),
        ),
        PlaybackEvent::Unpaused => (
            "/Sessions/Playing/Progress",
            playing(Some(PlaybackProgressEvent::Unpause), false),
        ),
        PlaybackEvent::Stopped => (
            "/Sessions/Playing/Stopped",
            PlaybackReportPayload::Stopped(PlaybackStopPayload {
                item_id: report.item_id.as_str(),
                media_source_id: &report.media_source_id,
                play_session_id: &report.play_session_id,
                position_ticks,
            }),
        ),
    };

    (format!("{base}{path}"), payload)
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct PlaybackInfoRequest<'a> {
    user_id: &'a str,
    auto_open_live_stream: bool,
    device_profile: DeviceProfilePayload,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct DeviceProfilePayload {
    name: &'static str,
    max_streaming_bitrate: u32,
    direct_play_profiles: &'static [DirectPlayProfile],
    codec_profiles: [CodecProfile; 4],
    transcoding_profiles: &'static [TranscodingProfile],
    subtitle_profiles: &'static [SubtitleProfile],
}

#[derive(Clone, Copy, Serialize)]
enum ProfileType {
    Video,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct DirectPlayProfile {
    #[serde(rename = "Type")]
    profile_type: ProfileType,
    container: &'static str,
    video_codec: &'static str,
    audio_codec: &'static str,
}

#[derive(Clone, Copy, Serialize)]
enum ProfileConditionType {
    EqualsAny,
}

#[derive(Clone, Copy, Serialize)]
enum ProfileConditionProperty {
    VideoRangeType,
}

#[derive(Clone, Serialize)]
#[serde(rename_all = "PascalCase")]
struct ProfileCondition {
    condition: ProfileConditionType,
    property: ProfileConditionProperty,
    value: String,
    is_required: bool,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct CodecProfile {
    #[serde(rename = "Type")]
    profile_type: ProfileType,
    codec: &'static str,
    conditions: [ProfileCondition; 1],
}

#[derive(Clone, Copy, Serialize)]
enum TranscodeContext {
    Streaming,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct TranscodingProfile {
    #[serde(rename = "Type")]
    profile_type: ProfileType,
    container: &'static str,
    protocol: &'static str,
    video_codec: &'static str,
    audio_codec: &'static str,
    context: TranscodeContext,
    min_segments: u32,
    segment_length: u32,
    break_on_non_key_frames: bool,
}

#[derive(Clone, Copy, Serialize)]
enum SubtitleDeliveryMethod {
    External,
    Embed,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct SubtitleProfile {
    format: &'static str,
    method: SubtitleDeliveryMethod,
}

const DIRECT_PLAY_PROFILES: &[DirectPlayProfile] = &[
    DirectPlayProfile {
        profile_type: ProfileType::Video,
        container: "mp4,m4v,mov",
        video_codec: "h264,hevc,vp9,av1",
        audio_codec: "aac,mp3,ac3,eac3,opus,flac",
    },
    DirectPlayProfile {
        profile_type: ProfileType::Video,
        container: "mkv,webm",
        video_codec: "h264,hevc,vp9,av1",
        audio_codec: "aac,mp3,ac3,eac3,opus,flac,vorbis",
    },
];

const VIDEO_CODECS: [&str; 4] = ["h264", "hevc", "vp9", "av1"];

const TRANSCODING_PROFILES: &[TranscodingProfile] = &[TranscodingProfile {
    profile_type: ProfileType::Video,
    container: "ts",
    protocol: "hls",
    video_codec: "h264",
    audio_codec: "aac,mp3",
    context: TranscodeContext::Streaming,
    min_segments: 1,
    segment_length: 6,
    break_on_non_key_frames: true,
}];

const SUBTITLE_PROFILES: &[SubtitleProfile] = &[
    SubtitleProfile {
        format: "vtt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "srt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "subrip",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "srt",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "vtt",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "ttml",
        method: SubtitleDeliveryMethod::Embed,
    },
];

fn video_range_types(hdr: HdrCapabilities) -> String {
    let mut ranges = vec!["SDR"];
    if hdr.hdr10 {
        ranges.push("HDR10");
    }
    if hdr.hdr10_plus {
        ranges.push("HDR10Plus");
    }
    if hdr.hlg {
        ranges.push("HLG");
    }
    if hdr.dolby_vision {
        ranges.push("DOVI");
        ranges.push("DOVIWithHDR10");
        ranges.push("DOVIWithHLG");
        ranges.push("DOVIWithSDR");
    }
    ranges.join("|")
}

fn build_android_playback_request(user_id: &str, hdr: HdrCapabilities) -> PlaybackInfoRequest<'_> {
    let range_condition = ProfileCondition {
        condition: ProfileConditionType::EqualsAny,
        property: ProfileConditionProperty::VideoRangeType,
        value: video_range_types(hdr),
        is_required: false,
    };

    let codec_profiles = VIDEO_CODECS.map(|codec| CodecProfile {
        profile_type: ProfileType::Video,
        codec,
        conditions: [range_condition.clone()],
    });

    PlaybackInfoRequest {
        user_id,
        auto_open_live_stream: true,
        device_profile: DeviceProfilePayload {
            name: "Butterfin Android Media3",
            max_streaming_bitrate: 120_000_000,
            direct_play_profiles: DIRECT_PLAY_PROFILES,
            codec_profiles,
            transcoding_profiles: TRANSCODING_PROFILES,
            subtitle_profiles: SUBTITLE_PROFILES,
        },
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn video_range_types_formats_supported_hdr_capabilities() {
        assert_eq!(video_range_types(HdrCapabilities::SDR_ONLY), "SDR");
        let full = HdrCapabilities {
            hdr10: true,
            hdr10_plus: true,
            hlg: true,
            dolby_vision: true,
        };
        assert_eq!(
            video_range_types(full),
            "SDR|HDR10|HDR10Plus|HLG|DOVI|DOVIWithHDR10|DOVIWithHLG|DOVIWithSDR"
        );
    }

    #[test]
    fn serializes_playback_info_request_with_jellyfin_schema() {
        let req = build_android_playback_request("usr-1", HdrCapabilities::SDR_ONLY);
        let value = serde_json::to_value(req).unwrap();
        assert_eq!(value["UserId"], "usr-1");
        assert_eq!(value["AutoOpenLiveStream"], true);
        assert_eq!(value["DeviceProfile"]["Name"], "Butterfin Android Media3");
        assert_eq!(value["DeviceProfile"]["MaxStreamingBitrate"], 120_000_000);
        assert_eq!(value["DeviceProfile"]["DirectPlayProfiles"][0]["Type"], "Video");
        assert_eq!(
            value["DeviceProfile"]["CodecProfiles"][1],
            json!({
                "Type": "Video",
                "Codec": "hevc",
                "Conditions": [{
                    "Condition": "EqualsAny",
                    "Property": "VideoRangeType",
                    "Value": "SDR",
                    "IsRequired": false
                }]
            })
        );
        assert_eq!(
            value["DeviceProfile"]["TranscodingProfiles"][0]["Context"],
            "Streaming"
        );
        assert_eq!(
            value["DeviceProfile"]["SubtitleProfiles"][0],
            json!({ "Format": "vtt", "Method": "External" })
        );
    }

    #[test]
    fn serializes_playback_reports_for_all_events() {
        let make = |event| PlaybackReport {
            item_id: ItemId::parse("mov-1").unwrap(),
            media_source_id: "src-1".into(),
            play_session_id: "ps-1".into(),
            play_method: PlayMethod::DirectPlay,
            position_ms: 12_000,
            event,
        };

        let started = make(PlaybackEvent::Started);
        let (url, payload) = build_playback_report("https://jf.local", &started);
        assert_eq!(url, "https://jf.local/Sessions/Playing");
        assert_eq!(
            serde_json::to_value(payload).unwrap(),
            json!({
                "ItemId": "mov-1",
                "MediaSourceId": "src-1",
                "PlaySessionId": "ps-1",
                "PositionTicks": 120_000_000_u64,
                "PlayMethod": "DirectPlay",
                "IsPaused": false,
                "CanSeek": true
            })
        );

        let progress = make(PlaybackEvent::Progress);
        let (url, payload) = build_playback_report("https://jf.local", &progress);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Progress");
        assert_eq!(
            serde_json::to_value(payload).unwrap()["EventName"],
            "timeupdate"
        );

        let paused = make(PlaybackEvent::Paused);
        let (url, payload) = build_playback_report("https://jf.local", &paused);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Progress");
        assert_eq!(
            serde_json::to_value(payload).unwrap(),
            json!({
                "ItemId": "mov-1",
                "MediaSourceId": "src-1",
                "PlaySessionId": "ps-1",
                "PositionTicks": 120_000_000_u64,
                "PlayMethod": "DirectPlay",
                "IsPaused": true,
                "CanSeek": true,
                "EventName": "pause"
            })
        );

        let unpaused = make(PlaybackEvent::Unpaused);
        let (url, payload) = build_playback_report("https://jf.local", &unpaused);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Progress");
        assert_eq!(
            serde_json::to_value(payload).unwrap()["EventName"],
            "unpause"
        );

        let stopped = make(PlaybackEvent::Stopped);
        let (url, payload) = build_playback_report("https://jf.local", &stopped);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Stopped");
        assert_eq!(
            serde_json::to_value(payload).unwrap(),
            json!({
                "ItemId": "mov-1",
                "MediaSourceId": "src-1",
                "PlaySessionId": "ps-1",
                "PositionTicks": 120_000_000_u64
            })
        );
    }
}
