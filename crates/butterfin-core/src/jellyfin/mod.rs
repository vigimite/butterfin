mod client;
mod discovery;
mod dto;
mod mapper;
pub(crate) mod socket;

use std::cmp::Ordering;
use std::collections::{HashMap, HashSet};
use std::future::Future;
use std::net::Ipv4Addr;
use std::time::{Duration, Instant};

use serde::Serialize;
use tokio::sync::watch;

use crate::domain::presentation;
use crate::domain::{
    ActiveSession, AdjacentEpisode, AudioCodec, AudioCodecPreference, ButterfinError, CardAspect,
    CardBadge, CardClickAction, DeviceIdentity, DiscoveredServer, DisplayProfile,
    DownloadPlanRequest, EpisodeItem, FavoritesFeed, GenreQuery, HdrCapabilities, HomeFeed,
    HomeLayoutPreferences, HomeSectionId, IdleBackdropItem, ImageWidths, ItemDetail, ItemId,
    LanguageOption, LanguagePreferences, LibraryFilterOptions, LibraryKind, LibraryPage,
    LibraryQuery, LibraryScanStatus, LibrarySortBy, LibrarySummary, MediaCard, MediaRail,
    MediaSegment, MediaServer, PlayMethod, PlaybackEvent, PlaybackPlan, PlaybackReport,
    PlaybackRequest, PublicUser, QuickConnectAuthorizeOutcome, QuickConnectSession,
    QuickConnectStatus, RailKind, RemoteGeneralCommand, RemotePlaystateCommand, RemoteSession,
    RemoteSubtitleQuery, RemoteSubtitleResult, SearchQuery, SearchScope, SearchTarget,
    SeriesDownloadCandidate, SeriesOverview, ServerDownloadPlan, ServerEndpoints, ServerInfo,
    ServerItemUserData, ServerUrl, SortOrder, StreamFileOutcome, StreamFileRequest,
    SubtitleSelection, TransferError, TransferProgressCallback, UtcTimestamp, VideoCodec,
    VideoCodecPreference, WatchStatusFilter, normalize_quick_connect_code,
};

use client::{HttpClient, append_query, build_auth_header, push_percent_encoded};
use dto::{
    AuthByNameRequest, QuickConnectAuthRequest, RawAuthResponse, RawBaseItem, RawCollectionType,
    RawCulture, RawItemType, RawItemsResponse, RawMediaSegmentsResponse, RawPersonsResponse,
    RawPublicUser, RawQuickConnectResult, RawRemoteSubtitleInfo, RawScheduledTask, RawSessionInfo,
    decode,
};

const OVERVIEW_FIELD: &str = "Overview";
const PLAYBACK_FIELDS: &str = "Chapters,Trickplay,MediaSources";
const DOWNLOAD_ITEM_FIELDS: &str = "Chapters,MediaSources,Overview,Genres,Taglines";
const SERIES_DOWNLOAD_EPISODE_FIELDS: &str = "MediaSources";
const USER_PROFILE_CACHE_TTL: Duration = Duration::from_secs(2);

const RAIL_CONTINUE_WATCHING: &str = "continue-watching";
const RAIL_FAVORITES: &str = "favorites";
const RAIL_COLLECTIONS: &str = "collections";
const RAIL_LATEST: &str = "latest";
const DEFAULT_MAX_STREAMING_BITRATE: u32 = 120_000_000;
const JELLYFIN_SUBTITLE_OFF_INDEX: i32 = -1;
const MIN_PERSON_SEARCH_CHARS: usize = 3;
const MAX_SEARCH_PERSONS: usize = 5;
const PERSON_SEARCH_SORT_BY: &str = "CommunityRating,SortName";
const PERSON_SEARCH_SORT_ORDER: &str = "Descending";
const MIN_IDLE_BACKDROPS: usize = 12;
const COLLECTION_ITEMS_LIMIT: &str = "200";

type UserProfileKey = (String, String, String);

struct CachedUserProfile {
    key: UserProfileKey,
    fetched_at: Instant,
    profile: mapper::ParsedUserProfile,
}

#[derive(Default)]
struct UserProfileCacheState {
    generation: u64,
    entry: Option<CachedUserProfile>,
    in_flight: Vec<(UserProfileKey, u64, tokio::sync::watch::Sender<bool>)>,
}

pub(crate) struct JellyfinServer {
    client: HttpClient,
    user_profile_cache: std::sync::Mutex<UserProfileCacheState>,
}

impl JellyfinServer {
    pub(crate) fn new(extra_root_certs_der: &[Vec<u8>]) -> Result<Self, ButterfinError> {
        Ok(Self {
            client: HttpClient::new(extra_root_certs_der)?,
            user_profile_cache: std::sync::Mutex::new(UserProfileCacheState::default()),
        })
    }

    #[cfg(test)]
    pub(crate) fn new_direct() -> Result<Self, ButterfinError> {
        Ok(Self {
            client: HttpClient::new_direct()?,
            user_profile_cache: std::sync::Mutex::new(UserProfileCacheState::default()),
        })
    }

    pub(crate) fn clear_caches(&self) -> Result<(), ButterfinError> {
        invalidate_user_profile_cache(&self.user_profile_cache)
    }

    async fn fetch_user_profile(
        &self,
        base: &str,
        uid: &str,
        auth: &str,
    ) -> Result<mapper::ParsedUserProfile, ButterfinError> {
        fetch_user_profile_with(
            &self.user_profile_cache,
            base,
            uid,
            auth,
            USER_PROFILE_CACHE_TTL,
            |url| async move { self.client.get_text(&url, Some(auth)).await },
        )
        .await
    }

    async fn get_item(
        &self,
        base: &str,
        uid: &str,
        item_id: &str,
        fields: Option<&str>,
        auth: &str,
    ) -> Result<RawBaseItem, ButterfinError> {
        let url = build_item_url(base, uid, item_id, fields);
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
        let (next_up_url, next_up_query) = build_series_next_up_request(base, uid, series_id);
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

        let (episodes_url, episodes_query) =
            build_series_first_episode_request(base, uid, series_id);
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

    async fn resolve_season_episode(
        &self,
        base: &str,
        uid: &str,
        season: &RawBaseItem,
        auth: &str,
    ) -> Result<RawBaseItem, ButterfinError> {
        execute_resolve_season_episode(
            base,
            uid,
            season,
            |url, query| async move {
                self.client
                    .get_text_with_query(&url, &query, Some(auth))
                    .await
            },
            |episode_id| async move {
                self.get_item(base, uid, &episode_id, Some(PLAYBACK_FIELDS), auth)
                    .await
            },
            |series_id| async move {
                self.resolve_series_episode(base, uid, &series_id, auth)
                    .await
            },
        )
        .await
    }

    async fn list_season_episodes(
        &self,
        base: &str,
        uid: &str,
        series_id: &str,
        season_id: &str,
        auth: &str,
    ) -> Result<Vec<RawBaseItem>, ButterfinError> {
        let (url, query) = build_season_episodes_request(base, uid, series_id, season_id);
        let body = self
            .client
            .get_text_with_query(&url, &query, Some(auth))
            .await?;
        Ok(decode::<RawItemsResponse>(&body)?.items)
    }

    async fn first_item_hint(
        &self,
        url: &str,
        query: &[(&str, &str)],
        auth: &str,
    ) -> Option<RawBaseItem> {
        let response = self
            .client
            .get_text_with_query(url, query, Some(auth))
            .await;
        parse_first_item_response(response)
    }

    async fn adjacent_episodes(
        &self,
        base: &str,
        uid: &str,
        item: &RawBaseItem,
        image_width: u32,
        auth: &str,
    ) -> (Option<AdjacentEpisode>, Option<AdjacentEpisode>) {
        let Some((url, query)) = build_adjacent_episodes_request(base, uid, item) else {
            return (None, None);
        };
        let response = self
            .client
            .get_text_with_query(&url, &query, Some(auth))
            .await;
        parse_adjacent_episodes_response(base, &item.id, image_width, response)
    }

    async fn media_segments(&self, base: &str, item_id: &str, auth: &str) -> Vec<MediaSegment> {
        let url = build_media_segments_url(base, item_id);
        let response = self.client.get_text(&url, Some(auth)).await;
        parse_media_segments_response(response)
    }

    pub(crate) async fn open_websocket(
        &self,
        url: &str,
        auth_header: &str,
    ) -> Result<reqwest_websocket::WebSocket, ButterfinError> {
        self.client.open_websocket(url, auth_header).await
    }

    pub(crate) async fn report_capabilities(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let (url, payload) = build_capabilities_request(session.server_url.as_str());
        self.client.post_json_empty(&url, &auth, &payload).await
    }
}

fn map_sign_in_forbidden(err: ButterfinError) -> ButterfinError {
    match err {
        ButterfinError::Http { status: 403, .. } => ButterfinError::Auth {
            reason: "authentication failed (HTTP 403)".into(),
        },
        err @ (ButterfinError::Http { .. }
        | ButterfinError::InvalidUrl { .. }
        | ButterfinError::InvalidInput { .. }
        | ButterfinError::Auth { .. }
        | ButterfinError::PermissionDenied { .. }
        | ButterfinError::NotSignedIn
        | ButterfinError::Network { .. }
        | ButterfinError::Decode { .. }
        | ButterfinError::Storage { .. }
        | ButterfinError::ServerMismatch { .. }) => err,
    }
}

impl MediaServer for JellyfinServer {
    async fn discover_servers(&self, broadcast_targets: &[Ipv4Addr]) -> Vec<DiscoveredServer> {
        discovery::discover_servers(broadcast_targets).await
    }

    async fn ping(&self, server_url: &ServerUrl) -> Result<ServerInfo, ButterfinError> {
        let url = format!("{}/System/Info/Public", server_url.as_str());
        let body = self.client.get_text(&url, None).await?;
        Ok(mapper::map_server_info(decode(&body)?))
    }

    async fn probe(
        &self,
        server_url: &ServerUrl,
        timeout: Duration,
    ) -> Result<ServerInfo, ButterfinError> {
        let url = format!("{}/System/Info/Public", server_url.as_str());
        let body = self
            .client
            .get_text_with_timeout(&url, None, timeout)
            .await?;
        Ok(mapper::map_server_info(decode(&body)?))
    }

    async fn quick_connect_enabled(&self, server_url: &ServerUrl) -> Result<bool, ButterfinError> {
        let url = format!("{}/QuickConnect/Enabled", server_url.as_str());
        let body = self.client.get_text(&url, None).await?;
        decode(&body)
    }

    async fn public_users(
        &self,
        server_url: &ServerUrl,
    ) -> Result<Vec<PublicUser>, ButterfinError> {
        let base = server_url.as_str();
        let url = format!("{base}/Users/Public");
        let body = self.client.get_text(&url, None).await?;
        let raw_users: Vec<RawPublicUser> = decode(&body)?;
        Ok(mapper::map_public_users(base, raw_users))
    }

    async fn initiate_quick_connect(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
    ) -> Result<QuickConnectSession, ButterfinError> {
        let url = format!("{}/QuickConnect/Initiate", server_url.as_str());
        let auth_header = build_auth_header(identity, None);
        let body = self.client.post_text(&url, &auth_header).await?;
        mapper::map_quick_connect_session(decode(&body)?)
    }

    async fn poll_quick_connect(
        &self,
        server_url: &ServerUrl,
        secret: &str,
    ) -> Result<QuickConnectStatus, ButterfinError> {
        let url = build_quick_connect_poll_url(server_url.as_str(), secret);
        let response = self.client.get_text(&url, None).await;
        parse_quick_connect_poll_response(response)
    }

    async fn authenticate_quick_connect(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
        secret: &str,
    ) -> Result<ActiveSession, ButterfinError> {
        let base = server_url.as_str();
        let auth_header = build_auth_header(identity, None);
        let auth_url = format!("{base}/Users/AuthenticateWithQuickConnect");
        let auth_req = QuickConnectAuthRequest { secret };

        let auth_future = async {
            self.client
                .post_json_text(&auth_url, &auth_header, &auth_req)
                .await
                .map_err(map_sign_in_forbidden)
        };

        let (auth_res, public_info) = tokio::try_join!(auth_future, self.ping(server_url))?;

        Ok(build_active_session(
            server_url,
            decode(&auth_res)?,
            public_info,
        ))
    }

    async fn authorize_quick_connect(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        code: &str,
    ) -> Result<QuickConnectAuthorizeOutcome, ButterfinError> {
        let Some(normalized) = normalize_quick_connect_code(code) else {
            return Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode);
        };
        let url = build_quick_connect_authorize_url(
            session.server_url.as_str(),
            &normalized,
            &session.user_id,
        );
        let auth = build_auth_header(identity, Some(&session.access_token));
        let response = self.client.post_text(&url, &auth).await;
        parse_quick_connect_authorize_response(response)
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

        let auth_future = async {
            self.client
                .post_json_text(&auth_url, &auth_header, &auth_req)
                .await
                .map_err(map_sign_in_forbidden)
        };

        let (auth_res, public_info) = tokio::try_join!(auth_future, self.ping(server_url))?;

        Ok(build_active_session(
            server_url,
            decode(&auth_res)?,
            public_info,
        ))
    }

    async fn logout(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<(), ButterfinError> {
        let (url, auth) = build_logout_request(session, identity);
        self.client.post_empty(&url, &auth).await
    }

    async fn home(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        widths: ImageWidths,
        layout: &HomeLayoutPreferences,
    ) -> Result<HomeFeed, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let client = self.client.clone();
        execute_home(
            session.server_url.as_str(),
            session.user_id.as_str(),
            widths,
            layout,
            move |url| {
                let client = client.clone();
                let auth = auth.clone();
                async move { client.get_text(&url, Some(&auth)).await }
            },
        )
        .await
    }

    async fn favorites(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        unwatched_only: bool,
        widths: ImageWidths,
    ) -> Result<FavoritesFeed, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let (url, params) = build_favorites_request(base, &session.user_id, unwatched_only);
        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(mapper::map_favorites_feed(base, envelope.items, widths))
    }

    async fn idle_backdrops(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        limit: u32,
        widths: ImageWidths,
    ) -> Result<Vec<IdleBackdropItem>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        execute_idle_backdrops(
            session.server_url.as_str(),
            session.user_id.as_str(),
            limit,
            widths,
            |url, params| {
                let auth = auth.as_str();
                async move {
                    self.client
                        .get_text_with_query(&url, &params, Some(auth))
                        .await
                }
            },
        )
        .await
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
        let params = build_library_page_params(query);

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
        let next_start_index = if query.start_index == 0 {
            (loaded < envelope.total_record_count && !items.is_empty()).then_some(loaded)
        } else {
            (items.len() as u32 == query.limit).then_some(loaded)
        };

        Ok(LibraryPage {
            items,
            total_count: envelope.total_record_count,
            next_start_index,
        })
    }

    async fn library_filters(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        library_id: &ItemId,
        library_kind: LibraryKind,
    ) -> Result<LibraryFilterOptions, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let (url, query) = build_library_filters_request(
            session.server_url.as_str(),
            &session.user_id,
            library_id.as_str(),
            library_kind,
        );
        let body = self
            .client
            .get_text_with_query(&url, &query, Some(&auth))
            .await?;
        Ok(mapper::map_library_filter_options(decode(&body)?))
    }

    async fn collection_items(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        collection_id: &ItemId,
        widths: ImageWidths,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let (url, params) =
            build_collection_items_request(base, &session.user_id, collection_id.as_str());
        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(envelope
            .items
            .into_iter()
            .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
            .collect())
    }

    async fn genre_items(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &GenreQuery,
        widths: ImageWidths,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let (url, params) = build_genre_items_request(base, &session.user_id, query);
        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(envelope
            .items
            .into_iter()
            .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
            .collect())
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

        let (seasons_url, seasons_query) = build_series_seasons_request(base, uid, sid);
        let (resume_url, resume_query) = build_series_resume_episode_request(base, uid, sid);
        let (next_up_url, next_up_query) = build_series_overview_next_up_request(base, uid, sid);
        let (latest_url, latest_query) = build_series_latest_played_episode_request(base, uid, sid);

        let (series_res, seasons_res, resumable, next_up, latest_played) = tokio::join!(
            self.get_item(base, uid, sid, None, &auth),
            self.client
                .get_text_with_query(&seasons_url, &seasons_query, Some(&auth)),
            self.first_item_hint(&resume_url, &resume_query, &auth),
            self.first_item_hint(&next_up_url, &next_up_query, &auth),
            self.first_item_hint(&latest_url, &latest_query, &auth),
        );

        let series = series_res?;
        let seasons = decode::<RawItemsResponse>(&seasons_res?)?.items;
        let (selected_season_id, preferred_focus_episode_id) = mapper::resolve_series_target(
            &seasons,
            resumable.as_ref(),
            next_up.as_ref(),
            latest_played.as_ref(),
        );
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
            preferred_focus_episode_id,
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
        let uid = session.user_id.as_str();
        let id = item_id.as_str();
        let (similar_url, similar_query) = build_similar_items_request(base, uid, id);
        let (extras_url, extras_query) = build_special_features_request(base, uid, id);
        let trailers_url = build_local_trailers_url(base, uid, id);

        let (item_res, similar_res, extras_res, trailers_res) = tokio::join!(
            self.get_item(base, uid, id, None, &auth),
            self.client
                .get_text_with_query(&similar_url, &similar_query, Some(&auth)),
            self.client
                .get_text_with_query(&extras_url, &extras_query, Some(&auth)),
            self.client.get_text(&trailers_url, Some(&auth)),
        );

        let item = item_res?;
        let similar = parse_similar_items_response(base, widths, similar_res);
        let extras = parse_special_features_response(base, widths, extras_res);
        let local_trailer_id = parse_local_trailers_response(trailers_res);
        Ok(mapper::map_item_detail(
            base,
            item,
            similar,
            extras,
            local_trailer_id,
            widths,
        ))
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

    async fn set_favorite(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        favorite: bool,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = format!(
            "{}/Users/{}/FavoriteItems/{}",
            session.server_url.as_str(),
            session.user_id,
            item_id.as_str(),
        );
        if favorite {
            self.client.post_empty(&url, &auth).await
        } else {
            self.client.delete_empty(&url, &auth).await
        }
    }

    async fn clear_resume_progress(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        execute_update_resume_position(
            session.server_url.as_str(),
            &session.user_id,
            item_id.as_str(),
            0,
            |url, payload| {
                let auth = auth.as_str();
                async move { self.client.post_json_empty(&url, auth, &payload).await }
            },
        )
        .await
    }

    async fn search(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &SearchQuery,
        widths: ImageWidths,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        execute_search(
            session.server_url.as_str(),
            session.user_id.as_str(),
            query,
            widths,
            |url, params| {
                let auth = auth.as_str();
                async move {
                    self.client
                        .get_text_with_query(&url, &params, Some(auth))
                        .await
                }
            },
        )
        .await
    }

    async fn playback(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        request: &PlaybackRequest,
        widths: ImageWidths,
    ) -> Result<PlaybackPlan, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let uid = session.user_id.as_str();

        let mut item = self
            .get_item(
                base,
                uid,
                request.item_id.as_str(),
                Some(PLAYBACK_FIELDS),
                &auth,
            )
            .await?;

        match item.item_type {
            RawItemType::Series => {
                let series_id = item.id.clone();
                item = self
                    .resolve_series_episode(base, uid, &series_id, &auth)
                    .await?;
                if item
                    .series_id
                    .as_deref()
                    .is_none_or(|s| s.trim().is_empty())
                {
                    item.series_id = Some(series_id);
                }
            }
            RawItemType::Season => {
                let season_series_id = item.series_id.clone();
                item = self.resolve_season_episode(base, uid, &item, &auth).await?;
                if item
                    .series_id
                    .as_deref()
                    .is_none_or(|s| s.trim().is_empty())
                {
                    item.series_id = season_series_id;
                }
            }
            RawItemType::Movie
            | RawItemType::Episode
            | RawItemType::BoxSet
            | RawItemType::Other => {}
        }

        let playback_url = append_query(
            &format!("{base}/Items/{}/PlaybackInfo", item.id),
            &[("UserId", uid)],
        );
        let request_body = build_android_playback_request(uid, request);

        let (playback_result, (previous_episode, next_episode), segments) = tokio::join!(
            self.client
                .post_json_text(&playback_url, &auth, &request_body),
            self.adjacent_episodes(base, uid, &item, widths.card_px, &auth),
            self.media_segments(base, &item.id, &auth),
        );
        let playback_json = playback_result?;
        let playback_info = decode(&playback_json)?;

        mapper::map_playback_plan(
            mapper::PlaybackContext {
                base_url: base,
                device_id: &identity.device_id,
                auth_header: &auth,
                image_widths: widths,
                max_bitrate_bps: request.max_bitrate_bps,
                media_source_id: request.media_source_id.as_deref(),
                audio_stream_index: request.audio_stream_index,
                subtitle_selection: request.subtitle_selection,
                force_transcode: request.force_transcode,
                previous_episode,
                next_episode,
                segments,
            },
            &item,
            playback_info,
        )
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
        self.client
            .post_json_empty(&endpoint, &auth, &payload)
            .await
    }

    async fn search_remote_subtitles(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &RemoteSubtitleQuery,
    ) -> Result<Vec<RemoteSubtitleResult>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        execute_search_remote_subtitles(base, query, |url| {
            let auth = auth.clone();
            async move { self.client.get_text(&url, Some(&auth)).await }
        })
        .await
    }

    async fn download_remote_subtitle(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        subtitle_id: &str,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        execute_download_remote_subtitle(base, item_id, subtitle_id, |url| {
            let auth = auth.clone();
            async move { self.client.post_empty(&url, &auth).await }
        })
        .await
    }

    async fn user_language_preferences(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<LanguagePreferences, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let profile = self
            .fetch_user_profile(session.server_url.as_str(), &session.user_id, &auth)
            .await?;
        Ok(profile.language_preferences)
    }

    async fn update_user_language_preferences(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        preferences: &LanguagePreferences,
    ) -> Result<LanguagePreferences, ButterfinError> {
        invalidate_user_profile_cache(&self.user_profile_cache)?;
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let user_url = build_user_url(base, &session.user_id);
        let body = self.client.get_text(&user_url, Some(&auth)).await?;
        let (patched_config, normalized) = mapper::patch_user_configuration(&body, preferences)?;
        let config_url = build_user_configuration_url(base, &session.user_id);
        self.client
            .post_json_empty(&config_url, &auth, &patched_config)
            .await?;
        invalidate_user_profile_cache(&self.user_profile_cache)?;
        Ok(normalized)
    }

    async fn languages(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<Vec<LanguageOption>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_localization_cultures_url(session.server_url.as_str());
        let body = self.client.get_text(&url, Some(&auth)).await?;
        let cultures: Vec<RawCulture> = decode(&body)?;
        Ok(mapper::map_language_options(cultures))
    }

    async fn can_scan_libraries(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<bool, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let profile = self
            .fetch_user_profile(session.server_url.as_str(), &session.user_id, &auth)
            .await?;
        Ok(profile.is_administrator)
    }

    async fn trigger_library_scan(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        library_id: Option<&ItemId>,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_library_scan_url(session.server_url.as_str(), library_id);
        self.client.post_empty(&url, &auth).await
    }

    async fn library_scan_status(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> Result<LibraryScanStatus, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_scheduled_tasks_url(session.server_url.as_str());
        let body = self.client.get_text(&url, Some(&auth)).await?;
        let tasks: Vec<RawScheduledTask> = decode(&body)?;
        Ok(mapper::map_library_scan_status(tasks))
    }

    async fn list_remote_sessions(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        widths: ImageWidths,
    ) -> Result<Vec<RemoteSession>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let url = build_list_sessions_url(base, &session.user_id);
        let body = self.client.get_text(&url, Some(&auth)).await?;
        let raw_sessions: Vec<RawSessionInfo> = decode(&body)?;
        Ok(mapper::map_remote_sessions(
            base,
            &identity.device_id,
            raw_sessions,
            widths,
        ))
    }

    async fn send_remote_play(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        item_id: &ItemId,
        start_position_ms: Option<u64>,
        media_source_id: Option<&str>,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_remote_play_url(
            session.server_url.as_str(),
            target_session_id,
            item_id,
            start_position_ms,
            media_source_id,
        );
        self.client.post_empty(&url, &auth).await
    }

    async fn send_remote_playstate(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        command: RemotePlaystateCommand,
        seek_position_ms: Option<u64>,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_remote_playstate_url(
            session.server_url.as_str(),
            target_session_id,
            command,
            seek_position_ms,
        )?;
        self.client.post_empty(&url, &auth).await
    }

    async fn send_remote_command(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        command: RemoteGeneralCommand,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let (url, payload) =
            build_remote_command_request(session.server_url.as_str(), target_session_id, command);
        self.client.post_json_empty(&url, &auth, &payload).await
    }

    async fn download_plan(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        request: &DownloadPlanRequest,
        widths: ImageWidths,
    ) -> Result<ServerDownloadPlan, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let uid = session.user_id.as_str();
        let item_id = request.item_id.as_str();

        let playback_url = append_query(
            &format!("{base}/Items/{item_id}/PlaybackInfo"),
            &[("UserId", uid)],
        );
        let request_body = build_download_playback_request(uid, request);

        let (item_res, playback_res, segments) = tokio::join!(
            self.get_item(base, uid, item_id, Some(DOWNLOAD_ITEM_FIELDS), &auth),
            self.client
                .post_json_text(&playback_url, &auth, &request_body),
            self.media_segments(base, item_id, &auth),
        );
        let item = item_res?;
        let playback_json = playback_res?;
        let playback_info = decode(&playback_json)?;

        mapper::map_server_download_plan(
            mapper::DownloadPlanContext {
                base_url: base,
                device_id: &identity.device_id,
                auth_header: &auth,
                image_widths: widths,
                quality: request.quality,
                hdr: request.hdr,
                audio_codecs: &request.audio_codecs,
                video_codecs: &request.video_codecs,
                media_source_id: request.media_source_id.as_deref(),
                audio_stream_index: request.audio_stream_index,
                burn_in_subtitle_index: request.burn_in_subtitle_index,
                segments,
            },
            &item,
            playback_info,
        )
    }

    async fn series_download_candidates(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        season_id: Option<&ItemId>,
        hdr: HdrCapabilities,
        audio_codecs: &AudioCodecPreference,
        video_codecs: &VideoCodecPreference,
    ) -> Result<Vec<SeriesDownloadCandidate>, ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let base = session.server_url.as_str();
        let url = format!("{base}/Shows/{}/Episodes", series_id.as_str());
        let mut params = vec![
            ("UserId", session.user_id.clone()),
            ("Fields", SERIES_DOWNLOAD_EPISODE_FIELDS.into()),
            ("EnableUserData", "true".into()),
            ("IsMissing", "false".into()),
            ("IsVirtualUnaired", "false".into()),
        ];
        if let Some(season_id) = season_id {
            params.push(("SeasonId", season_id.as_str().to_string()));
        }
        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(mapper::map_series_download_candidates(
            series_id.as_str(),
            envelope.items,
            hdr,
            audio_codecs,
            video_codecs,
        ))
    }

    async fn stop_active_encoding(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        play_session_id: &str,
    ) -> Result<(), ButterfinError> {
        let trimmed = play_session_id.trim();
        if trimmed.is_empty() {
            return Ok(());
        }
        let auth = build_auth_header(identity, Some(&session.access_token));
        let url = build_stop_active_encoding_url(
            session.server_url.as_str(),
            &identity.device_id,
            trimmed,
        );
        self.client.delete_empty(&url, &auth).await
    }

    async fn items_user_data(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_ids: &[String],
    ) -> Result<HashMap<String, ServerItemUserData>, ButterfinError> {
        if item_ids.is_empty() {
            return Ok(HashMap::new());
        }
        let auth = build_auth_header(identity, Some(&session.access_token));
        let (url, params) =
            build_items_user_data_request(session.server_url.as_str(), &session.user_id, item_ids);
        let body = self
            .client
            .get_text_with_query(&url, &params, Some(&auth))
            .await?;
        let envelope: RawItemsResponse = decode(&body)?;
        Ok(mapper::map_items_user_data(envelope.items))
    }

    async fn update_item_resume_position(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        position_ms: u64,
    ) -> Result<(), ButterfinError> {
        let auth = build_auth_header(identity, Some(&session.access_token));
        let ticks = presentation::ms_to_ticks(position_ms);
        execute_update_resume_position(
            session.server_url.as_str(),
            &session.user_id,
            item_id.as_str(),
            ticks,
            |url, payload| {
                let auth = auth.as_str();
                async move { self.client.post_json_empty(&url, auth, &payload).await }
            },
        )
        .await
    }

    async fn fetch_download_bytes(
        &self,
        url: &str,
        auth_header: Option<&str>,
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<Vec<u8>, TransferError> {
        self.client
            .fetch_download_bytes(url, auth_header, cancel)
            .await
    }

    async fn stream_download_file<'a>(
        &'a self,
        request: StreamFileRequest<'a>,
        cancel: &'a mut watch::Receiver<bool>,
        on_progress: TransferProgressCallback<'a>,
    ) -> Result<StreamFileOutcome, TransferError> {
        self.client
            .stream_download_file(request, cancel, on_progress)
            .await
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "PascalCase")]
struct GeneralCommandIndexArgs {
    index: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "PascalCase")]
struct GeneralCommandPayload {
    name: &'static str,
    arguments: GeneralCommandIndexArgs,
}

fn build_remote_command_request(
    base: &str,
    target_session_id: &str,
    command: RemoteGeneralCommand,
) -> (String, GeneralCommandPayload) {
    let url = format!(
        "{base}/Sessions/{}/Command",
        encode_path_segment(target_session_id)
    );
    let (name, index) = match command {
        RemoteGeneralCommand::SetAudioStreamIndex { index } => {
            ("SetAudioStreamIndex", index.to_string())
        }
        RemoteGeneralCommand::SetSubtitleStreamIndex { selection } => {
            let raw = match selection {
                SubtitleSelection::Off => "-1".to_owned(),
                SubtitleSelection::Track { index } => index.to_string(),
            };
            ("SetSubtitleStreamIndex", raw)
        }
    };
    (
        url,
        GeneralCommandPayload {
            name,
            arguments: GeneralCommandIndexArgs { index },
        },
    )
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "PascalCase")]
struct SessionCapabilitiesPayload {
    playable_media_types: &'static [&'static str],
    supported_commands: &'static [&'static str],
    supports_media_control: bool,
}

fn build_list_sessions_url(base: &str, user_id: &str) -> String {
    append_query(
        &format!("{base}/Sessions"),
        &[("controllableByUserId", user_id)],
    )
}

fn build_capabilities_request(base: &str) -> (String, SessionCapabilitiesPayload) {
    (
        format!("{base}/Sessions/Capabilities/Full"),
        SessionCapabilitiesPayload {
            playable_media_types: &["Video"],
            supported_commands: &["SetAudioStreamIndex", "SetSubtitleStreamIndex"],
            supports_media_control: true,
        },
    )
}

fn build_remote_play_url(
    base: &str,
    target_session_id: &str,
    item_id: &ItemId,
    start_position_ms: Option<u64>,
    media_source_id: Option<&str>,
) -> String {
    let endpoint = format!(
        "{base}/Sessions/{}/Playing",
        encode_path_segment(target_session_id)
    );
    let mut query: Vec<(&str, String)> = vec![
        ("playCommand", "PlayNow".into()),
        ("itemIds", item_id.as_str().into()),
    ];
    if let Some(position_ms) = start_position_ms {
        query.push((
            "startPositionTicks",
            presentation::ms_to_ticks(position_ms).to_string(),
        ));
    }
    if let Some(source_id) = media_source_id.map(str::trim).filter(|id| !id.is_empty()) {
        query.push(("mediaSourceId", source_id.into()));
    }
    append_query(&endpoint, &query)
}

fn build_remote_playstate_url(
    base: &str,
    target_session_id: &str,
    command: RemotePlaystateCommand,
    seek_position_ms: Option<u64>,
) -> Result<String, ButterfinError> {
    let endpoint = format!(
        "{base}/Sessions/{}/Playing/{}",
        encode_path_segment(target_session_id),
        command.as_jellyfin_str()
    );
    match command {
        RemotePlaystateCommand::Seek => {
            let Some(position_ms) = seek_position_ms else {
                return Err(ButterfinError::InvalidInput {
                    reason: "seek command requires seek_position_ms".into(),
                });
            };
            let ticks = presentation::ms_to_ticks(position_ms).to_string();
            Ok(append_query(
                &endpoint,
                &[("seekPositionTicks", ticks.as_str())],
            ))
        }
        RemotePlaystateCommand::PlayPause
        | RemotePlaystateCommand::Pause
        | RemotePlaystateCommand::Unpause
        | RemotePlaystateCommand::Stop
        | RemotePlaystateCommand::NextTrack
        | RemotePlaystateCommand::PreviousTrack => Ok(endpoint),
    }
}

fn build_active_session(
    server_url: &ServerUrl,
    parsed: RawAuthResponse,
    public_info: ServerInfo,
) -> ActiveSession {
    let server_id = parsed
        .server_id
        .filter(|id| !id.trim().is_empty())
        .unwrap_or(public_info.id);
    let account_id = ActiveSession::account_id_for(&server_id, &parsed.user.id);
    let avatar_url = mapper::optional_user_avatar_url(
        server_url.as_str(),
        &parsed.user.id,
        parsed.user.primary_image_tag.as_deref(),
    );
    let endpoints = ServerEndpoints::from_single(server_url.clone());
    ActiveSession {
        account_id,
        server_url: endpoints.active_url,
        local_url: endpoints.local_url,
        remote_url: endpoints.remote_url,
        active_endpoint_kind: endpoints.active_kind,
        server_name: public_info.server_name,
        server_id,
        user_id: parsed.user.id,
        username: parsed.user.name,
        avatar_url,
        access_token: parsed.access_token,
        has_pin: false,
    }
}

fn build_logout_request(session: &ActiveSession, identity: &DeviceIdentity) -> (String, String) {
    let url = format!("{}/Sessions/Logout", session.server_url.as_str());
    let auth = build_auth_header(identity, Some(&session.access_token));
    (url, auth)
}

fn encode_path_segment(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    push_percent_encoded(&mut out, input);
    out
}

fn build_remote_subtitle_search_url(base: &str, query: &RemoteSubtitleQuery) -> String {
    format!(
        "{base}/Items/{}/RemoteSearch/Subtitles/{}",
        encode_path_segment(query.item_id.as_str()),
        encode_path_segment(&query.language_code)
    )
}

fn build_remote_subtitle_download_url(base: &str, item_id: &ItemId, subtitle_id: &str) -> String {
    format!(
        "{base}/Items/{}/RemoteSearch/Subtitles/{}",
        encode_path_segment(item_id.as_str()),
        encode_path_segment(subtitle_id)
    )
}

fn map_remote_subtitle_error(err: ButterfinError) -> ButterfinError {
    match err {
        ButterfinError::Http {
            status: 403,
            reason,
        } => ButterfinError::PermissionDenied { reason },
        err @ (ButterfinError::InvalidUrl { .. }
        | ButterfinError::InvalidInput { .. }
        | ButterfinError::Auth { .. }
        | ButterfinError::PermissionDenied { .. }
        | ButterfinError::NotSignedIn
        | ButterfinError::Network { .. }
        | ButterfinError::Http { .. }
        | ButterfinError::Decode { .. }
        | ButterfinError::Storage { .. }
        | ButterfinError::ServerMismatch { .. }) => err,
    }
}

async fn execute_search_remote_subtitles<F, Fut>(
    base: &str,
    query: &RemoteSubtitleQuery,
    fetch: F,
) -> Result<Vec<RemoteSubtitleResult>, ButterfinError>
where
    F: FnOnce(String) -> Fut,
    Fut: Future<Output = Result<String, ButterfinError>>,
{
    let url = build_remote_subtitle_search_url(base, query);
    let body = fetch(url).await.map_err(map_remote_subtitle_error)?;
    let raw_items: Vec<RawRemoteSubtitleInfo> = decode(&body)?;
    Ok(mapper::map_remote_subtitles(raw_items))
}

async fn execute_download_remote_subtitle<F, Fut>(
    base: &str,
    item_id: &ItemId,
    subtitle_id: &str,
    post: F,
) -> Result<(), ButterfinError>
where
    F: FnOnce(String) -> Fut,
    Fut: Future<Output = Result<(), ButterfinError>>,
{
    let url = build_remote_subtitle_download_url(base, item_id, subtitle_id);
    post(url).await.map_err(map_remote_subtitle_error)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "PascalCase")]
struct ClearResumeProgressPayload {
    playback_position_ticks: u64,
}

async fn execute_update_resume_position<F, Fut>(
    base: &str,
    uid: &str,
    item_id: &str,
    playback_position_ticks: u64,
    mut post_json: F,
) -> Result<(), ButterfinError>
where
    F: FnMut(String, ClearResumeProgressPayload) -> Fut,
    Fut: Future<Output = Result<(), ButterfinError>>,
{
    let payload = ClearResumeProgressPayload {
        playback_position_ticks,
    };
    let primary_url = format!("{base}/UserItems/{item_id}/UserData");
    match post_json(primary_url, payload).await {
        Ok(()) => Ok(()),
        Err(ButterfinError::Http {
            status: 404 | 405, ..
        }) => {
            let fallback_url = format!("{base}/Users/{uid}/Items/{item_id}/UserData");
            post_json(fallback_url, payload).await
        }
        Err(err) => Err(err),
    }
}

fn build_stop_active_encoding_url(base: &str, device_id: &str, play_session_id: &str) -> String {
    append_query(
        &format!("{base}/Videos/ActiveEncodings"),
        &[("DeviceId", device_id), ("PlaySessionId", play_session_id)],
    )
}

fn build_items_user_data_request(
    base: &str,
    uid: &str,
    item_ids: &[String],
) -> (String, Vec<(&'static str, String)>) {
    let url = format!("{base}/Users/{uid}/Items");
    let params = vec![
        ("Ids", item_ids.join(",")),
        ("EnableUserData", "true".into()),
        ("EnableImages", "false".into()),
        ("EnableTotalRecordCount", "false".into()),
    ];
    (url, params)
}

fn build_quick_connect_poll_url(base: &str, secret: &str) -> String {
    append_query(
        &format!("{base}/QuickConnect/Connect"),
        &[("secret", secret)],
    )
}

fn parse_quick_connect_poll_response(
    response: Result<String, ButterfinError>,
) -> Result<QuickConnectStatus, ButterfinError> {
    match response {
        Ok(body) => {
            let parsed: RawQuickConnectResult = decode(&body)?;
            if parsed.authenticated {
                Ok(QuickConnectStatus::Authorized)
            } else {
                Ok(QuickConnectStatus::Pending)
            }
        }
        Err(ButterfinError::Http {
            status: 400 | 404, ..
        }) => Ok(QuickConnectStatus::Expired),
        Err(err) => Err(err),
    }
}

fn build_quick_connect_authorize_url(base: &str, code: &str, user_id: &str) -> String {
    append_query(
        &format!("{base}/QuickConnect/Authorize"),
        &[("code", code), ("userId", user_id)],
    )
}

fn parse_quick_connect_authorize_response(
    response: Result<String, ButterfinError>,
) -> Result<QuickConnectAuthorizeOutcome, ButterfinError> {
    match response {
        Ok(body) => {
            let trimmed = body.trim();
            if trimmed.is_empty() || decode::<bool>(trimmed)? {
                Ok(QuickConnectAuthorizeOutcome::Authorized)
            } else {
                Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode)
            }
        }
        Err(ButterfinError::Http {
            status: 400 | 404, ..
        }) => Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode),
        Err(ButterfinError::Http { status: 403, .. }) => {
            Ok(QuickConnectAuthorizeOutcome::DisabledOnServer)
        }
        Err(
            err @ (ButterfinError::Http { .. }
            | ButterfinError::InvalidUrl { .. }
            | ButterfinError::InvalidInput { .. }
            | ButterfinError::Auth { .. }
            | ButterfinError::PermissionDenied { .. }
            | ButterfinError::NotSignedIn
            | ButterfinError::Network { .. }
            | ButterfinError::Decode { .. }
            | ButterfinError::Storage { .. }
            | ButterfinError::ServerMismatch { .. }),
        ) => Err(err),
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
    audio_stream_index: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    subtitle_stream_index: Option<i32>,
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
    #[serde(skip_serializing_if = "Option::is_none")]
    audio_stream_index: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    subtitle_stream_index: Option<i32>,
}

#[derive(Serialize)]
#[serde(untagged)]
enum PlaybackReportPayload<'a> {
    Playing(PlaybackPlayingPayload<'a>),
    Stopped(PlaybackStopPayload<'a>),
}

fn subtitle_stream_index(selection: SubtitleSelection) -> Option<i32> {
    match selection {
        SubtitleSelection::Off => Some(JELLYFIN_SUBTITLE_OFF_INDEX),
        SubtitleSelection::Track { index } => i32::try_from(index).ok(),
    }
}

fn build_playback_report<'a>(
    base: &str,
    report: &'a PlaybackReport,
) -> (String, PlaybackReportPayload<'a>) {
    let position_ticks = presentation::ms_to_ticks(report.position_ms);
    let subtitle_stream_index = subtitle_stream_index(report.subtitle_selection);
    let playing = |event_name, is_paused| {
        PlaybackReportPayload::Playing(PlaybackPlayingPayload {
            item_id: report.item_id.as_str(),
            media_source_id: &report.media_source_id,
            play_session_id: &report.play_session_id,
            position_ticks,
            play_method: report.play_method.into(),
            is_paused,
            can_seek: true,
            audio_stream_index: report.audio_stream_index,
            subtitle_stream_index,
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
                audio_stream_index: report.audio_stream_index,
                subtitle_stream_index,
            }),
        ),
    };

    (format!("{base}{path}"), payload)
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct PlaybackInfoRequest<'a> {
    user_id: &'a str,
    max_streaming_bitrate: u32,
    #[serde(skip_serializing_if = "Option::is_none")]
    media_source_id: Option<&'a str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    audio_stream_index: Option<u32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    subtitle_stream_index: Option<i32>,
    enable_direct_play: bool,
    enable_direct_stream: bool,
    auto_open_live_stream: bool,
    device_profile: DeviceProfilePayload,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct DeviceProfilePayload {
    name: &'static str,
    max_streaming_bitrate: u32,
    direct_play_profiles: Vec<DirectPlayProfile>,
    codec_profiles: [CodecProfile; 4],
    transcoding_profiles: [TranscodingProfile; 1],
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
    video_codec: String,
    audio_codec: String,
}

#[derive(Clone, Copy, Serialize)]
enum ProfileConditionType {
    EqualsAny,
    LessThanEqual,
}

#[derive(Clone, Copy, Serialize)]
enum ProfileConditionProperty {
    VideoRangeType,
    Height,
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
    conditions: Vec<ProfileCondition>,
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
    #[serde(skip_serializing_if = "Option::is_none")]
    max_audio_channels: Option<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    conditions: Vec<ProfileCondition>,
}

#[derive(Clone, Copy, Serialize)]
enum SubtitleDeliveryMethod {
    External,
    Embed,
    Encode,
}

#[derive(Serialize)]
#[serde(rename_all = "PascalCase")]
struct SubtitleProfile {
    format: &'static str,
    method: SubtitleDeliveryMethod,
}

const CANONICAL_AUDIO_CODECS: [AudioCodec; 9] = [
    AudioCodec::Aac,
    AudioCodec::Mp3,
    AudioCodec::Ac3,
    AudioCodec::Eac3,
    AudioCodec::Opus,
    AudioCodec::Flac,
    AudioCodec::Vorbis,
    AudioCodec::Dts,
    AudioCodec::TrueHd,
];

const FALLBACK_AUDIO_CODECS: &str = "aac,mp3";

const CANONICAL_VIDEO_CODECS: [VideoCodec; 4] = [
    VideoCodec::H264,
    VideoCodec::Hevc,
    VideoCodec::Vp9,
    VideoCodec::Av1,
];

const FALLBACK_VIDEO_CODECS: &str = "h264,hevc";
const H264_VIDEO_CODEC: &str = "h264";

const SUBTITLE_PROFILES: &[SubtitleProfile] = &[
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
        format: "ass",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "ssa",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "ttml",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "subrip",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "srt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "vtt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ass",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ssa",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ttml",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "pgssub",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "dvdsub",
        method: SubtitleDeliveryMethod::Embed,
    },
    SubtitleProfile {
        format: "pgssub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvdsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvbsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "xsub",
        method: SubtitleDeliveryMethod::Encode,
    },
];

const DOWNLOAD_TRANSCODE_SUBTITLE_PROFILES: &[SubtitleProfile] = &[
    SubtitleProfile {
        format: "subrip",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "srt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "vtt",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ass",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ssa",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "ttml",
        method: SubtitleDeliveryMethod::External,
    },
    SubtitleProfile {
        format: "pgssub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvdsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvbsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "xsub",
        method: SubtitleDeliveryMethod::Encode,
    },
];

const BURN_IN_SUBTITLE_PROFILES: &[SubtitleProfile] = &[
    SubtitleProfile {
        format: "vtt",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "srt",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "subrip",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "ass",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "ssa",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "ttml",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "pgssub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvdsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "dvbsub",
        method: SubtitleDeliveryMethod::Encode,
    },
    SubtitleProfile {
        format: "xsub",
        method: SubtitleDeliveryMethod::Encode,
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

fn jellyfin_audio_codec_name(codec: AudioCodec) -> &'static str {
    match codec {
        AudioCodec::Aac => "aac",
        AudioCodec::Mp3 => "mp3",
        AudioCodec::Ac3 => "ac3",
        AudioCodec::Eac3 => "eac3",
        AudioCodec::Opus => "opus",
        AudioCodec::Flac => "flac",
        AudioCodec::Vorbis => "vorbis",
        AudioCodec::Dts => "dts",
        AudioCodec::TrueHd => "truehd",
    }
}

fn format_direct_play_audio_codecs(
    preference: &AudioCodecPreference,
    include_mkv_only: bool,
) -> String {
    let codecs = match preference {
        AudioCodecPreference::SafeFallback => return FALLBACK_AUDIO_CODECS.to_string(),
        AudioCodecPreference::DeviceSupported { codecs } => codecs.as_slice(),
    };
    let names: Vec<&'static str> = CANONICAL_AUDIO_CODECS
        .into_iter()
        .filter(|codec| codecs.contains(codec) && (include_mkv_only || codec.supported_in_mp4()))
        .map(jellyfin_audio_codec_name)
        .collect();
    if names.is_empty() {
        FALLBACK_AUDIO_CODECS.to_string()
    } else {
        names.join(",")
    }
}

fn jellyfin_video_codec_name(codec: VideoCodec) -> &'static str {
    match codec {
        VideoCodec::H264 => "h264",
        VideoCodec::Hevc => "hevc",
        VideoCodec::Vp9 => "vp9",
        VideoCodec::Av1 => "av1",
    }
}

fn format_direct_play_video_codecs(preference: &VideoCodecPreference) -> String {
    let codecs = match preference {
        VideoCodecPreference::SafeFallback => return FALLBACK_VIDEO_CODECS.to_string(),
        VideoCodecPreference::DeviceSupported { codecs } => codecs.as_slice(),
    };
    let names: Vec<&'static str> = CANONICAL_VIDEO_CODECS
        .into_iter()
        .filter(|codec| codecs.contains(codec))
        .map(jellyfin_video_codec_name)
        .collect();
    if names.is_empty() {
        FALLBACK_VIDEO_CODECS.to_string()
    } else {
        names.join(",")
    }
}

fn format_transcode_video_codecs(
    preference: &VideoCodecPreference,
    force_transcode: bool,
) -> &'static str {
    if force_transcode {
        return H264_VIDEO_CODEC;
    }
    match preference {
        VideoCodecPreference::SafeFallback => FALLBACK_VIDEO_CODECS,
        VideoCodecPreference::DeviceSupported { codecs } => {
            if codecs.is_empty() || codecs.contains(&VideoCodec::Hevc) {
                FALLBACK_VIDEO_CODECS
            } else {
                H264_VIDEO_CODEC
            }
        }
    }
}

fn build_transcoding_profile(
    video_codecs: &VideoCodecPreference,
    force_transcode: bool,
    max_audio_channels: Option<u32>,
    conditions: Vec<ProfileCondition>,
) -> TranscodingProfile {
    TranscodingProfile {
        profile_type: ProfileType::Video,
        container: "ts",
        protocol: "hls",
        video_codec: format_transcode_video_codecs(video_codecs, force_transcode),
        audio_codec: FALLBACK_AUDIO_CODECS,
        context: TranscodeContext::Streaming,
        min_segments: 1,
        segment_length: 6,
        break_on_non_key_frames: true,
        max_audio_channels: max_audio_channels.map(|ch| ch.to_string()),
        conditions,
    }
}

fn build_direct_play_profiles(
    audio_codecs: &AudioCodecPreference,
    video_codecs: &VideoCodecPreference,
) -> Vec<DirectPlayProfile> {
    let video_codec = format_direct_play_video_codecs(video_codecs);
    vec![
        DirectPlayProfile {
            profile_type: ProfileType::Video,
            container: "mp4,m4v,mov",
            video_codec: video_codec.clone(),
            audio_codec: format_direct_play_audio_codecs(audio_codecs, false),
        },
        DirectPlayProfile {
            profile_type: ProfileType::Video,
            container: "mkv,webm",
            video_codec,
            audio_codec: format_direct_play_audio_codecs(audio_codecs, true),
        },
    ]
}

struct PlaybackProfileParams<'a> {
    user_id: &'a str,
    profile_name: &'static str,
    max_streaming_bitrate: u32,
    media_source_id: Option<&'a str>,
    audio_stream_index: Option<u32>,
    subtitle_stream_index: Option<i32>,
    hdr: HdrCapabilities,
    audio_codecs: &'a AudioCodecPreference,
    video_codecs: &'a VideoCodecPreference,
    allow_direct_play: bool,
    force_h264_transcode: bool,
    auto_open_live_stream: bool,
    max_height: Option<u32>,
    max_audio_channels: Option<u32>,
    subtitle_profiles: &'static [SubtitleProfile],
}

fn build_playback_info_request<'a>(params: PlaybackProfileParams<'a>) -> PlaybackInfoRequest<'a> {
    let range_condition = ProfileCondition {
        condition: ProfileConditionType::EqualsAny,
        property: ProfileConditionProperty::VideoRangeType,
        value: video_range_types(params.hdr),
        is_required: false,
    };
    let mut base_conditions = vec![range_condition];
    let mut transcode_conditions = Vec::new();
    if let Some(max_height) = params.max_height {
        let height_condition = ProfileCondition {
            condition: ProfileConditionType::LessThanEqual,
            property: ProfileConditionProperty::Height,
            value: max_height.to_string(),
            is_required: false,
        };
        base_conditions.push(height_condition.clone());
        transcode_conditions.push(height_condition);
    }
    let codec_profiles = CANONICAL_VIDEO_CODECS.map(|codec| CodecProfile {
        profile_type: ProfileType::Video,
        codec: jellyfin_video_codec_name(codec),
        conditions: base_conditions.clone(),
    });
    let direct_play_profiles = if params.allow_direct_play {
        build_direct_play_profiles(params.audio_codecs, params.video_codecs)
    } else {
        Vec::new()
    };
    let media_source_id = params
        .media_source_id
        .map(str::trim)
        .filter(|id| !id.is_empty());

    PlaybackInfoRequest {
        user_id: params.user_id,
        max_streaming_bitrate: params.max_streaming_bitrate,
        media_source_id,
        audio_stream_index: params.audio_stream_index,
        subtitle_stream_index: params.subtitle_stream_index,
        enable_direct_play: params.allow_direct_play,
        enable_direct_stream: params.allow_direct_play,
        auto_open_live_stream: params.auto_open_live_stream,
        device_profile: DeviceProfilePayload {
            name: params.profile_name,
            max_streaming_bitrate: params.max_streaming_bitrate,
            direct_play_profiles,
            codec_profiles,
            transcoding_profiles: [build_transcoding_profile(
                params.video_codecs,
                params.force_h264_transcode,
                params.max_audio_channels,
                transcode_conditions,
            )],
            subtitle_profiles: params.subtitle_profiles,
        },
    }
}

fn build_android_playback_request<'a>(
    user_id: &'a str,
    request: &'a PlaybackRequest,
) -> PlaybackInfoRequest<'a> {
    build_playback_info_request(PlaybackProfileParams {
        user_id,
        profile_name: "Butterfin Android Media3",
        max_streaming_bitrate: request
            .max_bitrate_bps
            .unwrap_or(DEFAULT_MAX_STREAMING_BITRATE),
        media_source_id: request.media_source_id.as_deref(),
        audio_stream_index: request.audio_stream_index,
        subtitle_stream_index: request.subtitle_selection.and_then(subtitle_stream_index),
        hdr: if request.force_transcode {
            HdrCapabilities::SDR_ONLY
        } else {
            request.hdr
        },
        audio_codecs: &request.audio_codecs,
        video_codecs: &request.video_codecs,
        allow_direct_play: !request.force_transcode,
        force_h264_transcode: request.force_transcode,
        auto_open_live_stream: true,
        max_height: None,
        max_audio_channels: None,
        subtitle_profiles: if request.force_burn_in_subtitles {
            BURN_IN_SUBTITLE_PROFILES
        } else {
            SUBTITLE_PROFILES
        },
    })
}

fn build_download_playback_request<'a>(
    user_id: &'a str,
    request: &'a DownloadPlanRequest,
) -> PlaybackInfoRequest<'a> {
    let is_original = !request.quality.is_transcoded();
    let subtitle_stream_index = if is_original {
        None
    } else {
        Some(
            request
                .burn_in_subtitle_index
                .and_then(|idx| i32::try_from(idx).ok())
                .unwrap_or(JELLYFIN_SUBTITLE_OFF_INDEX),
        )
    };
    build_playback_info_request(PlaybackProfileParams {
        user_id,
        profile_name: "Butterfin Android Download",
        max_streaming_bitrate: request
            .quality
            .target_total_bitrate_bps()
            .unwrap_or(DEFAULT_MAX_STREAMING_BITRATE),
        media_source_id: request.media_source_id.as_deref(),
        audio_stream_index: if is_original {
            None
        } else {
            request.audio_stream_index
        },
        subtitle_stream_index,
        hdr: request.hdr,
        audio_codecs: &request.audio_codecs,
        video_codecs: &request.video_codecs,
        allow_direct_play: is_original,
        force_h264_transcode: false,
        auto_open_live_stream: false,
        max_height: request.quality.max_height(),
        max_audio_channels: request.quality.max_audio_channels(),
        subtitle_profiles: if is_original {
            SUBTITLE_PROFILES
        } else {
            DOWNLOAD_TRANSCODE_SUBTITLE_PROFILES
        },
    })
}

fn library_sort_by_param(sort_by: LibrarySortBy) -> &'static str {
    match sort_by {
        LibrarySortBy::Title => "SortName",
        LibrarySortBy::DateAdded => "DateCreated,SortName",
        LibrarySortBy::ReleaseDate => "PremiereDate,ProductionYear,SortName",
        LibrarySortBy::CommunityRating => "CommunityRating,SortName",
        LibrarySortBy::CriticRating => "CriticRating,SortName",
        LibrarySortBy::Runtime => "Runtime,SortName",
        LibrarySortBy::Random => "Random",
    }
}

fn sort_order_param(sort_order: SortOrder) -> &'static str {
    match sort_order {
        SortOrder::Ascending => "Ascending",
        SortOrder::Descending => "Descending",
    }
}

pub(super) fn cmp_ascii_case_insensitive(a: &str, b: &str) -> Ordering {
    a.bytes()
        .map(|byte| byte.to_ascii_lowercase())
        .cmp(b.bytes().map(|byte| byte.to_ascii_lowercase()))
}

fn lock_user_profile_cache(
    cache: &std::sync::Mutex<UserProfileCacheState>,
) -> Result<std::sync::MutexGuard<'_, UserProfileCacheState>, ButterfinError> {
    cache.lock().map_err(|_| ButterfinError::Storage {
        reason: "user profile cache lock poisoned".into(),
    })
}

fn invalidate_user_profile_cache(
    cache: &std::sync::Mutex<UserProfileCacheState>,
) -> Result<(), ButterfinError> {
    let mut state = lock_user_profile_cache(cache)?;
    state.generation = state.generation.wrapping_add(1);
    state.entry = None;
    Ok(())
}

struct InFlightUserProfileGuard<'a> {
    cache: &'a std::sync::Mutex<UserProfileCacheState>,
    tx: tokio::sync::watch::Sender<bool>,
    finished: bool,
}

impl<'a> InFlightUserProfileGuard<'a> {
    fn complete(
        mut self,
        key: UserProfileKey,
        fetch_generation: u64,
        profile: mapper::ParsedUserProfile,
    ) -> Result<(), ButterfinError> {
        {
            let mut state = lock_user_profile_cache(self.cache)?;
            if state.generation == fetch_generation {
                state.entry = Some(CachedUserProfile {
                    key,
                    fetched_at: Instant::now(),
                    profile,
                });
            }
            state
                .in_flight
                .retain(|(_, _, sender)| !sender.same_channel(&self.tx));
        }
        self.finished = true;
        self.tx.send_replace(true);
        Ok(())
    }
}

impl Drop for InFlightUserProfileGuard<'_> {
    fn drop(&mut self) {
        if self.finished {
            return;
        }
        if let Ok(mut state) = self.cache.lock() {
            state
                .in_flight
                .retain(|(_, _, sender)| !sender.same_channel(&self.tx));
        }
        self.tx.send_replace(true);
    }
}

enum UserProfileFetchRole<'a> {
    Hit(mapper::ParsedUserProfile),
    Wait(tokio::sync::watch::Receiver<bool>),
    Leader(u64, InFlightUserProfileGuard<'a>),
}

async fn fetch_user_profile_with<F, Fut>(
    cache: &std::sync::Mutex<UserProfileCacheState>,
    base: &str,
    uid: &str,
    auth: &str,
    ttl: Duration,
    fetch: F,
) -> Result<mapper::ParsedUserProfile, ButterfinError>
where
    F: FnOnce(String) -> Fut,
    Fut: Future<Output = Result<String, ButterfinError>>,
{
    let key: UserProfileKey = (base.to_string(), uid.to_string(), auth.to_string());
    loop {
        let role = {
            let mut state = lock_user_profile_cache(cache)?;
            if let Some(ref entry) = state.entry
                && entry.key == key
                && entry.fetched_at.elapsed() < ttl
            {
                UserProfileFetchRole::Hit(entry.profile.clone())
            } else if let Some((_, _, sender)) =
                state
                    .in_flight
                    .iter()
                    .find(|(in_flight_key, in_flight_generation, _)| {
                        *in_flight_key == key && *in_flight_generation == state.generation
                    })
            {
                UserProfileFetchRole::Wait(sender.subscribe())
            } else {
                let fetch_generation = state.generation;
                let (tx, _rx) = tokio::sync::watch::channel(false);
                state
                    .in_flight
                    .push((key.clone(), fetch_generation, tx.clone()));
                UserProfileFetchRole::Leader(
                    fetch_generation,
                    InFlightUserProfileGuard {
                        cache,
                        tx,
                        finished: false,
                    },
                )
            }
        };

        match role {
            UserProfileFetchRole::Hit(profile) => return Ok(profile),
            UserProfileFetchRole::Wait(mut rx) => match rx.wait_for(|&done| done).await {
                Ok(_) | Err(_) => {}
            },
            UserProfileFetchRole::Leader(fetch_generation, guard) => {
                let url = build_user_url(base, uid);
                let body = fetch(url).await?;
                let profile = mapper::parse_user_profile(&body)?;
                guard.complete(key, fetch_generation, profile.clone())?;
                return Ok(profile);
            }
        }
    }
}

fn build_home_resume_request(base: &str, uid: &str) -> (String, [(&'static str, &'static str); 7]) {
    (
        format!("{base}/Users/{uid}/Items/Resume"),
        [
            ("Limit", "20"),
            ("Recursive", "true"),
            ("Fields", OVERVIEW_FIELD),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("MediaTypes", "Video"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_home_next_up_request<'a>(
    base: &str,
    uid: &'a str,
) -> (String, [(&'static str, &'a str); 7]) {
    (
        format!("{base}/Shows/NextUp"),
        [
            ("UserId", uid),
            ("Limit", "20"),
            ("Fields", OVERVIEW_FIELD),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("EnableResumable", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_home_latest_request<'a>(
    base: &str,
    uid: &str,
    parent_id: &'a str,
) -> (String, [(&'static str, &'a str); 5]) {
    (
        format!("{base}/Users/{uid}/Items/Latest"),
        [
            ("ParentId", parent_id),
            ("Limit", "20"),
            ("Fields", OVERVIEW_FIELD),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
        ],
    )
}

fn build_recently_played_episodes_request(
    base: &str,
    uid: &str,
) -> (String, [(&'static str, &'static str); 8]) {
    (
        format!("{base}/Users/{uid}/Items"),
        [
            ("Recursive", "true"),
            ("IncludeItemTypes", "Episode"),
            ("Filters", "IsPlayed"),
            ("SortBy", "DatePlayed"),
            ("SortOrder", "Descending"),
            ("Limit", "60"),
            ("EnableImages", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_home_favorites_request(
    base: &str,
    uid: &str,
) -> (String, [(&'static str, &'static str); 10]) {
    (
        format!("{base}/Users/{uid}/Items"),
        [
            ("Filters", "IsFavorite"),
            ("Recursive", "true"),
            ("IncludeItemTypes", "Movie,Series"),
            ("SortBy", "SortName"),
            ("SortOrder", "Ascending"),
            ("Limit", "20"),
            ("Fields", OVERVIEW_FIELD),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_home_collections_request(
    base: &str,
    uid: &str,
) -> (String, [(&'static str, &'static str); 9]) {
    (
        format!("{base}/Users/{uid}/Items"),
        [
            ("Recursive", "true"),
            ("IncludeItemTypes", "BoxSet"),
            ("SortBy", "SortName"),
            ("SortOrder", "Ascending"),
            ("Limit", "20"),
            ("Fields", OVERVIEW_FIELD),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

async fn execute_home<F, Fut>(
    base: &str,
    uid: &str,
    widths: ImageWidths,
    layout: &HomeLayoutPreferences,
    fetch: F,
) -> Result<HomeFeed, ButterfinError>
where
    F: Fn(String) -> Fut + Clone + Send + Sync + 'static,
    Fut: Future<Output = Result<String, ButterfinError>> + Send + 'static,
{
    let fetch_continue_watching = layout.is_section_visible(&HomeSectionId::ContinueWatching);
    let fetch_favorites = layout.is_section_visible(&HomeSectionId::Favorites);
    let fetch_collections = layout.is_section_visible(&HomeSectionId::Collections);

    let views_url = format!("{base}/Users/{uid}/Views");

    let continue_watching_future = async {
        if !fetch_continue_watching {
            return Ok::<
                Option<(Vec<RawBaseItem>, Vec<RawBaseItem>, Vec<RawBaseItem>)>,
                ButterfinError,
            >(None);
        }
        let (resume_url, resume_query) = build_home_resume_request(base, uid);
        let (next_up_url, next_up_query) = build_home_next_up_request(base, uid);
        let (played_url, played_query) = build_recently_played_episodes_request(base, uid);

        let resume_full = append_query(&resume_url, &resume_query);
        let next_up_full = append_query(&next_up_url, &next_up_query);
        let played_full = append_query(&played_url, &played_query);

        let played_episodes_future = async {
            Ok::<Vec<RawBaseItem>, ButterfinError>(parse_optional_items_response(
                fetch(played_full).await,
            ))
        };

        let (resume_body, next_up_body, played_episodes) = tokio::try_join!(
            fetch(resume_full),
            fetch(next_up_full),
            played_episodes_future
        )?;

        let resume_items = decode::<RawItemsResponse>(&resume_body)?.items;
        let next_up_items = decode::<RawItemsResponse>(&next_up_body)?.items;
        Ok(Some((resume_items, next_up_items, played_episodes)))
    };

    let favorites_future = async {
        if !fetch_favorites {
            return Ok::<Vec<RawBaseItem>, ButterfinError>(Vec::new());
        }
        let (url, query) = build_home_favorites_request(base, uid);
        let body = fetch(append_query(&url, &query)).await?;
        Ok(decode::<RawItemsResponse>(&body)?.items)
    };

    let collections_future = async {
        if !fetch_collections {
            return Ok::<Vec<RawBaseItem>, ButterfinError>(Vec::new());
        }
        let (url, query) = build_home_collections_request(base, uid);
        let body = fetch(append_query(&url, &query)).await?;
        Ok(decode::<RawItemsResponse>(&body)?.items)
    };

    let (views_body, continue_watching_raw, favorite_raw, collection_raw) = tokio::try_join!(
        fetch(views_url),
        continue_watching_future,
        favorites_future,
        collections_future,
    )?;

    let views = decode::<RawItemsResponse>(&views_body)?.items;
    let (libraries, latest_libraries) = partition_home_libraries(views);
    let reconciled = layout.reconcile(&libraries, DisplayProfile::Tv);

    let latest_name_by_id: HashMap<&str, &str> = latest_libraries
        .iter()
        .map(|lib| (lib.id.trim(), lib.name.as_str()))
        .collect();

    let visible_latest: Vec<(String, String)> = reconciled
        .sections
        .iter()
        .filter(|section| section.visible)
        .filter_map(|section| match &section.id {
            HomeSectionId::LatestLibrary { library_id } => latest_name_by_id
                .get(library_id.as_str())
                .map(|name| (library_id.clone(), (*name).to_string())),
            HomeSectionId::ContinueWatching
            | HomeSectionId::Downloads
            | HomeSectionId::Favorites
            | HomeSectionId::Collections => None,
        })
        .collect();

    let mut latest_tasks = tokio::task::JoinSet::new();
    for (library_id, library_name) in visible_latest {
        let fetch = fetch.clone();
        let (latest_url, latest_query) = build_home_latest_request(base, uid, &library_id);
        let full_url = append_query(&latest_url, &latest_query);
        latest_tasks.spawn(async move {
            let body = fetch(full_url).await?;
            let items = decode::<Vec<RawBaseItem>>(&body)?;
            Ok::<(String, String, Vec<RawBaseItem>), ButterfinError>((
                library_id,
                library_name,
                items,
            ))
        });
    }

    let mut continue_watching_cards = continue_watching_raw.map(|(resume, next_up, played)| {
        merge_continue_watching_items(base, resume, next_up, played, widths)
    });
    let mut favorite_cards: Option<Vec<MediaCard>> = if fetch_favorites {
        Some(
            favorite_raw
                .into_iter()
                .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
                .collect(),
        )
    } else {
        None
    };
    let mut collection_cards: Option<Vec<MediaCard>> = if fetch_collections {
        Some(
            collection_raw
                .into_iter()
                .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
                .collect(),
        )
    } else {
        None
    };

    let mut latest_by_id: HashMap<String, (String, Vec<MediaCard>)> = HashMap::new();
    while let Some(joined) = latest_tasks.join_next().await {
        let (library_id, library_name, items) = joined.map_err(|e| ButterfinError::Network {
            reason: format!("latest rail task failed: {e}"),
        })??;
        let cards = items
            .into_iter()
            .map(|item| mapper::map_card(base, item, CardAspect::Poster, widths))
            .collect();
        latest_by_id.insert(library_id, (library_name, cards));
    }

    let mut rails = Vec::with_capacity(reconciled.sections.len());
    for section in reconciled.sections {
        if !section.visible {
            continue;
        }
        match section.id {
            HomeSectionId::ContinueWatching => {
                if let Some(items) = continue_watching_cards
                    .take()
                    .filter(|items| !items.is_empty())
                {
                    rails.push(MediaRail {
                        id: RAIL_CONTINUE_WATCHING.into(),
                        kind: RailKind::ContinueWatching,
                        items,
                    });
                }
            }
            HomeSectionId::Downloads => {}
            HomeSectionId::Favorites => {
                if let Some(items) = favorite_cards.take().filter(|items| !items.is_empty()) {
                    rails.push(MediaRail {
                        id: RAIL_FAVORITES.into(),
                        kind: RailKind::Favorites,
                        items,
                    });
                }
            }
            HomeSectionId::Collections => {
                if let Some(items) = collection_cards.take().filter(|items| !items.is_empty()) {
                    rails.push(MediaRail {
                        id: RAIL_COLLECTIONS.into(),
                        kind: RailKind::Collections,
                        items,
                    });
                }
            }
            HomeSectionId::LatestLibrary { library_id } => {
                if let Some((library_name, items)) = latest_by_id.remove(&library_id)
                    && !items.is_empty()
                {
                    rails.push(MediaRail {
                        id: format!("{RAIL_LATEST}-{library_id}"),
                        kind: RailKind::Latest {
                            library_id,
                            library_name,
                        },
                        items,
                    });
                }
            }
        }
    }

    Ok(HomeFeed {
        libraries,
        rails,
        is_offline: false,
    })
}

fn trimmed_non_empty(value: Option<&str>) -> Option<&str> {
    value.map(str::trim).filter(|v| !v.is_empty())
}

fn item_last_played(item: &RawBaseItem) -> Option<UtcTimestamp> {
    item.user_data
        .as_ref()
        .and_then(|u| u.last_played_date.as_deref())
        .and_then(UtcTimestamp::parse)
}

fn max_timestamp(a: Option<UtcTimestamp>, b: Option<UtcTimestamp>) -> Option<UtcTimestamp> {
    match (a, b) {
        (Some(x), Some(y)) => Some(x.max(y)),
        (Some(x), None) => Some(x),
        (None, Some(y)) => Some(y),
        (None, None) => None,
    }
}

fn compare_optional_timestamps_desc(a: Option<UtcTimestamp>, b: Option<UtcTimestamp>) -> Ordering {
    match (a, b) {
        (Some(a), Some(b)) => b.cmp(&a),
        (Some(_), None) => Ordering::Less,
        (None, Some(_)) => Ordering::Greater,
        (None, None) => Ordering::Equal,
    }
}

struct ContinueWatchingCandidate {
    item: RawBaseItem,
    last_played: Option<UtcTimestamp>,
    source_rank: u8,
    original_index: usize,
    is_next_up: bool,
}

fn merge_continue_watching_items(
    base: &str,
    resume_items: Vec<RawBaseItem>,
    next_up_items: Vec<RawBaseItem>,
    played_episodes: Vec<RawBaseItem>,
    widths: ImageWidths,
) -> Vec<MediaCard> {
    let mut series_last_played: HashMap<String, UtcTimestamp> = HashMap::new();
    for episode in played_episodes {
        let Some(series_id) = trimmed_non_empty(episode.series_id.as_deref()) else {
            continue;
        };
        let Some(played_at) = item_last_played(&episode) else {
            continue;
        };
        match series_last_played.get_mut(series_id) {
            Some(existing) if *existing >= played_at => {}
            Some(existing) => *existing = played_at,
            None => {
                series_last_played.insert(series_id.to_string(), played_at);
            }
        }
    }

    let mut resume_candidates: Vec<ContinueWatchingCandidate> = resume_items
        .into_iter()
        .enumerate()
        .map(|(original_index, item)| {
            let own_ts = item_last_played(&item);
            let series_ts = trimmed_non_empty(item.series_id.as_deref())
                .and_then(|sid| series_last_played.get(sid).copied());
            let last_played = own_ts.or(series_ts);
            ContinueWatchingCandidate {
                item,
                last_played,
                source_rank: 0,
                original_index,
                is_next_up: false,
            }
        })
        .collect();
    resume_candidates.sort_by(|a, b| {
        compare_optional_timestamps_desc(a.last_played, b.last_played)
            .then_with(|| a.original_index.cmp(&b.original_index))
    });

    let mut next_up_candidates: Vec<ContinueWatchingCandidate> = next_up_items
        .into_iter()
        .enumerate()
        .map(|(original_index, item)| {
            let own_ts = item_last_played(&item);
            let series_ts = trimmed_non_empty(item.series_id.as_deref())
                .and_then(|sid| series_last_played.get(sid).copied());
            let last_played = max_timestamp(own_ts, series_ts);
            ContinueWatchingCandidate {
                item,
                last_played,
                source_rank: 1,
                original_index,
                is_next_up: true,
            }
        })
        .collect();
    next_up_candidates.sort_by(|a, b| {
        compare_optional_timestamps_desc(a.last_played, b.last_played)
            .then_with(|| a.original_index.cmp(&b.original_index))
    });

    let mut seen_ids = HashSet::with_capacity(resume_candidates.len() + next_up_candidates.len());
    let mut seen_series = HashSet::new();
    let mut merged = Vec::with_capacity(resume_candidates.len() + next_up_candidates.len());

    for candidate in resume_candidates.into_iter().chain(next_up_candidates) {
        if !seen_ids.insert(candidate.item.id.clone()) {
            continue;
        }
        if let Some(series_id) = trimmed_non_empty(candidate.item.series_id.as_deref())
            && !seen_series.insert(series_id.to_string())
        {
            continue;
        }
        merged.push(candidate);
    }

    merged.sort_by(|a, b| {
        compare_optional_timestamps_desc(a.last_played, b.last_played)
            .then_with(|| a.source_rank.cmp(&b.source_rank))
            .then_with(|| a.original_index.cmp(&b.original_index))
    });

    merged
        .into_iter()
        .map(|entry| {
            let mut card = mapper::map_card(base, entry.item, CardAspect::Backdrop, widths);
            card.click_action = CardClickAction::Play;
            if entry.is_next_up {
                card.progress_fraction = None;
                card.can_resume = false;
                card.badge = Some(CardBadge::NextUp);
            }
            card
        })
        .collect()
}

fn partition_home_libraries(views: Vec<RawBaseItem>) -> (Vec<LibrarySummary>, Vec<RawBaseItem>) {
    let video_libraries: Vec<RawBaseItem> = views
        .into_iter()
        .filter(|v| v.collection_type.is_none_or(RawCollectionType::is_video))
        .collect();
    let libraries = video_libraries
        .iter()
        .map(mapper::map_library_summary)
        .collect();
    let latest_libraries = video_libraries
        .into_iter()
        .filter(|lib| lib.collection_type != Some(RawCollectionType::BoxSets))
        .collect();
    (libraries, latest_libraries)
}

fn library_include_item_types(kind: LibraryKind) -> &'static str {
    match kind {
        LibraryKind::Collections => "BoxSet",
        LibraryKind::Movies | LibraryKind::TvShows | LibraryKind::Other => "Movie,Series",
    }
}

fn build_library_filters_request<'a>(
    base: &str,
    uid: &'a str,
    library_id: &'a str,
    library_kind: LibraryKind,
) -> (String, [(&'static str, &'a str); 3]) {
    (
        format!("{base}/Items/Filters"),
        [
            ("UserId", uid),
            ("ParentId", library_id),
            ("IncludeItemTypes", library_include_item_types(library_kind)),
        ],
    )
}

fn build_library_page_params(query: &LibraryQuery) -> Vec<(&'static str, String)> {
    let mut params: Vec<(&'static str, String)> = vec![
        ("ParentId", query.library_id.as_str().to_string()),
        ("Recursive", "true".into()),
        (
            "IncludeItemTypes",
            library_include_item_types(query.library_kind).into(),
        ),
        ("ImageTypeLimit", "1".into()),
        ("EnableImageTypes", "Primary".into()),
        ("StartIndex", query.start_index.to_string()),
        ("Limit", query.limit.to_string()),
        ("SortBy", library_sort_by_param(query.sort_by).into()),
    ];

    if query.start_index > 0 {
        params.push(("EnableTotalRecordCount", "false".into()));
    }

    if query.sort_by != LibrarySortBy::Random {
        params.push(("SortOrder", sort_order_param(query.sort_order).into()));
    }

    let mut status_filters: Vec<&'static str> = Vec::new();
    match query.filters.watch_status {
        WatchStatusFilter::All => {}
        WatchStatusFilter::Unwatched => status_filters.push("IsUnplayed"),
        WatchStatusFilter::Watched => status_filters.push("IsPlayed"),
        WatchStatusFilter::Resumable => status_filters.push("IsResumable"),
    }
    if query.filters.favorites_only {
        status_filters.push("IsFavorite");
    }
    if !status_filters.is_empty() {
        params.push(("Filters", status_filters.join(",")));
    }

    if !query.filters.genres.is_empty() {
        params.push(("Genres", query.filters.genres.join("|")));
    }
    if !query.filters.official_ratings.is_empty() {
        params.push(("OfficialRatings", query.filters.official_ratings.join("|")));
    }
    if !query.filters.tags.is_empty() {
        params.push(("Tags", query.filters.tags.join("|")));
    }
    if !query.filters.years.is_empty() {
        let years = query
            .filters
            .years
            .iter()
            .map(u32::to_string)
            .collect::<Vec<_>>()
            .join(",");
        params.push(("Years", years));
    }

    if let Some(starts_with) = query.filters.starts_with.as_deref() {
        if starts_with == "#" {
            params.push(("NameLessThan", "A".into()));
        } else {
            params.push(("NameStartsWith", starts_with.to_string()));
        }
    }

    params
}

fn search_include_item_types(scope: SearchScope) -> &'static str {
    match scope {
        SearchScope::All => "Movie,Series",
        SearchScope::Movies => "Movie",
        SearchScope::Shows => "Series",
    }
}

fn build_favorites_request(
    base: &str,
    user_id: &str,
    unwatched_only: bool,
) -> (String, [(&'static str, &'static str); 9]) {
    let url = format!("{base}/Users/{user_id}/Items");
    let filters = if unwatched_only {
        "IsFavorite,IsUnplayed"
    } else {
        "IsFavorite"
    };
    let params = [
        ("Recursive", "true"),
        ("IncludeItemTypes", "Movie,Series,Episode"),
        ("Filters", filters),
        ("SortBy", "SortName"),
        ("SortOrder", "Ascending"),
        ("ImageTypeLimit", "1"),
        ("EnableImageTypes", "Primary,Backdrop,Thumb"),
        ("Limit", "150"),
        ("EnableTotalRecordCount", "false"),
    ];
    (url, params)
}

fn build_idle_backdrops_request(
    base: &str,
    user_id: &str,
    favorites_only: bool,
    limit: u32,
) -> (String, Vec<(&'static str, String)>) {
    let url = format!("{base}/Users/{user_id}/Items");
    let mut params = vec![
        ("Recursive", "true".into()),
        ("IncludeItemTypes", "Movie,Series".into()),
    ];
    if favorites_only {
        params.push(("Filters", "IsFavorite".into()));
    }
    params.extend([
        ("SortBy", "Random".into()),
        ("ImageTypes", "Backdrop".into()),
        ("EnableImageTypes", "Backdrop,Logo".into()),
        ("ImageTypeLimit", "1".into()),
        ("EnableTotalRecordCount", "false".into()),
        ("EnableUserData", "false".into()),
        ("Limit", limit.to_string()),
    ]);
    (url, params)
}

fn append_idle_backdrops(
    base: &str,
    raw_items: Vec<RawBaseItem>,
    widths: ImageWidths,
    cap: usize,
    seen: &mut HashSet<String>,
    out: &mut Vec<IdleBackdropItem>,
) {
    for raw in raw_items {
        if out.len() >= cap {
            break;
        }
        let Some(mapped) = mapper::map_idle_backdrop(base, raw, widths) else {
            continue;
        };
        if seen.insert(mapped.id.clone()) {
            out.push(mapped);
        }
    }
}

async fn execute_idle_backdrops<F, Fut>(
    base: &str,
    uid: &str,
    limit: u32,
    widths: ImageWidths,
    fetch: F,
) -> Result<Vec<IdleBackdropItem>, ButterfinError>
where
    F: Fn(String, Vec<(&'static str, String)>) -> Fut,
    Fut: Future<Output = Result<String, ButterfinError>>,
{
    let clamped_limit = limit.clamp(1, presentation::MAX_IDLE_BACKDROPS);
    let cap = clamped_limit as usize;
    let min_pool = MIN_IDLE_BACKDROPS.min(cap);

    let (fav_url, fav_params) = build_idle_backdrops_request(base, uid, true, clamped_limit);
    let fav_body = fetch(fav_url, fav_params).await?;
    let fav_items = decode::<RawItemsResponse>(&fav_body)?.items;

    let mut seen = HashSet::with_capacity(cap);
    let mut result = Vec::with_capacity(cap);
    append_idle_backdrops(base, fav_items, widths, cap, &mut seen, &mut result);

    if result.len() >= min_pool {
        return Ok(result);
    }

    let (all_url, all_params) = build_idle_backdrops_request(base, uid, false, clamped_limit);
    let all_items = match fetch(all_url, all_params)
        .await
        .and_then(|body| decode::<RawItemsResponse>(&body))
    {
        Ok(envelope) => envelope.items,
        Err(_) if !result.is_empty() => return Ok(result),
        Err(err) => return Err(err),
    };
    append_idle_backdrops(base, all_items, widths, cap, &mut seen, &mut result);

    Ok(result)
}

async fn execute_search<F, Fut>(
    base: &str,
    uid: &str,
    query: &SearchQuery,
    widths: ImageWidths,
    fetch: F,
) -> Result<Vec<MediaCard>, ButterfinError>
where
    F: Fn(String, Vec<(&'static str, String)>) -> Fut,
    Fut: Future<Output = Result<String, ButterfinError>>,
{
    let items = match &query.target {
        SearchTarget::Person(person_id) => {
            let (url, params) =
                build_person_items_request(base, uid, person_id.as_str(), query.scope, query.limit);
            let body = fetch(url, params).await?;
            let envelope: RawItemsResponse = decode(&body)?;
            merge_search_items(envelope.items, Vec::new(), query.limit)
        }
        SearchTarget::Text(term) => {
            let (title_url, title_params) =
                build_text_search_request(base, uid, term, query.scope, query.limit);
            let person_lookup = build_person_lookup_request(base, uid, term);
            let (title_response, person_ids) =
                tokio::join!(fetch(title_url, title_params), async {
                    let Some((url, params)) = person_lookup else {
                        return Vec::new();
                    };
                    parse_person_lookup_response(fetch(url, params).await)
                });
            let title_items = merge_search_items(
                decode::<RawItemsResponse>(&title_response?)?.items,
                Vec::new(),
                query.limit,
            );
            if person_ids.is_empty() || title_items.len() >= query.limit as usize {
                title_items
            } else {
                let joined_ids = person_ids.join(",");
                let (person_url, person_params) =
                    build_person_items_request(base, uid, &joined_ids, query.scope, query.limit);
                let person_items =
                    parse_optional_items_response(fetch(person_url, person_params).await);
                merge_search_items(title_items, person_items, query.limit)
            }
        }
    };

    Ok(map_search_cards(base, items, widths))
}

fn build_text_search_request(
    base: &str,
    user_id: &str,
    term: &str,
    scope: SearchScope,
    limit: u32,
) -> (String, Vec<(&'static str, String)>) {
    let url = format!("{base}/Users/{user_id}/Items");
    let params = vec![
        ("SearchTerm", term.to_string()),
        ("Recursive", "true".into()),
        ("IncludeItemTypes", search_include_item_types(scope).into()),
        ("ImageTypeLimit", "1".into()),
        ("EnableImageTypes", "Primary".into()),
        ("Limit", limit.to_string()),
        ("EnableTotalRecordCount", "false".into()),
    ];
    (url, params)
}

fn build_person_lookup_request(
    base: &str,
    user_id: &str,
    term: &str,
) -> Option<(String, Vec<(&'static str, String)>)> {
    if term.chars().count() < MIN_PERSON_SEARCH_CHARS {
        return None;
    }
    let url = format!("{base}/Persons");
    let params = vec![
        ("SearchTerm", term.to_string()),
        ("UserId", user_id.to_string()),
        ("Limit", MAX_SEARCH_PERSONS.to_string()),
        ("EnableImages", "false".into()),
        ("EnableUserData", "false".into()),
        ("EnableTotalRecordCount", "false".into()),
    ];
    Some((url, params))
}

fn build_person_items_request(
    base: &str,
    user_id: &str,
    person_ids: &str,
    scope: SearchScope,
    limit: u32,
) -> (String, Vec<(&'static str, String)>) {
    let url = format!("{base}/Users/{user_id}/Items");
    let params = vec![
        ("PersonIds", person_ids.to_string()),
        ("Recursive", "true".into()),
        ("IncludeItemTypes", search_include_item_types(scope).into()),
        ("ImageTypeLimit", "1".into()),
        ("EnableImageTypes", "Primary".into()),
        ("SortBy", PERSON_SEARCH_SORT_BY.into()),
        ("SortOrder", PERSON_SEARCH_SORT_ORDER.into()),
        ("Limit", limit.to_string()),
        ("EnableTotalRecordCount", "false".into()),
    ];
    (url, params)
}

fn parse_person_lookup_response(response: Result<String, ButterfinError>) -> Vec<String> {
    let Ok(body) = response else {
        return Vec::new();
    };
    let Ok(envelope) = decode::<RawPersonsResponse>(&body) else {
        return Vec::new();
    };
    let mut seen = HashSet::with_capacity(MAX_SEARCH_PERSONS);
    let mut ids = Vec::with_capacity(MAX_SEARCH_PERSONS);
    for person in envelope.items {
        if ids.len() >= MAX_SEARCH_PERSONS {
            break;
        }
        let trimmed = person.id.trim();
        if trimmed.is_empty() {
            continue;
        }
        let id = trimmed.to_string();
        if seen.insert(id.clone()) {
            ids.push(id);
        }
    }
    ids
}

fn parse_optional_items_response(response: Result<String, ButterfinError>) -> Vec<RawBaseItem> {
    match response {
        Ok(body) => match decode::<RawItemsResponse>(&body) {
            Ok(envelope) => envelope.items,
            Err(_) => Vec::new(),
        },
        Err(_) => Vec::new(),
    }
}

fn merge_search_items(
    title_items: Vec<RawBaseItem>,
    person_items: Vec<RawBaseItem>,
    limit: u32,
) -> Vec<RawBaseItem> {
    let cap = limit as usize;
    let mut seen = HashSet::with_capacity(cap);
    let mut merged = Vec::with_capacity(cap);
    for item in title_items.into_iter().chain(person_items) {
        if merged.len() >= cap {
            break;
        }
        if seen.insert(item.id.clone()) {
            merged.push(item);
        }
    }
    merged
}

fn map_search_cards(base: &str, items: Vec<RawBaseItem>, widths: ImageWidths) -> Vec<MediaCard> {
    items
        .into_iter()
        .map(|item| {
            let aspect = match item.item_type {
                RawItemType::Episode => CardAspect::Backdrop,
                RawItemType::Movie
                | RawItemType::Series
                | RawItemType::Season
                | RawItemType::BoxSet
                | RawItemType::Other => CardAspect::Poster,
            };
            mapper::map_card(base, item, aspect, widths)
        })
        .collect()
}

fn build_collection_items_request<'a>(
    base: &str,
    uid: &str,
    collection_id: &'a str,
) -> (String, [(&'static str, &'a str); 7]) {
    (
        format!("{base}/Users/{uid}/Items"),
        [
            ("ParentId", collection_id),
            ("SortBy", "PremiereDate,SortName"),
            ("SortOrder", "Ascending"),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary"),
            ("Limit", COLLECTION_ITEMS_LIMIT),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_genre_items_request(
    base: &str,
    uid: &str,
    query: &GenreQuery,
) -> (String, Vec<(&'static str, String)>) {
    (
        format!("{base}/Users/{uid}/Items"),
        vec![
            ("Recursive", "true".into()),
            ("IncludeItemTypes", "Movie,Series".into()),
            ("Genres", query.genre.clone()),
            ("SortBy", "CommunityRating,SortName".into()),
            ("SortOrder", "Descending".into()),
            ("ImageTypeLimit", "1".into()),
            ("EnableImageTypes", "Primary".into()),
            ("Limit", query.limit.to_string()),
            ("EnableTotalRecordCount", "false".into()),
        ],
    )
}

fn build_similar_items_request<'a>(
    base: &str,
    uid: &'a str,
    item_id: &str,
) -> (String, [(&'static str, &'a str); 5]) {
    (
        format!("{base}/Items/{item_id}/Similar"),
        [
            ("UserId", uid),
            ("Limit", "12"),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn parse_similar_items_response(
    base_url: &str,
    widths: ImageWidths,
    response: Result<String, ButterfinError>,
) -> Vec<MediaCard> {
    parse_optional_items_response(response)
        .into_iter()
        .map(|item| mapper::map_card(base_url, item, CardAspect::Poster, widths))
        .collect()
}

fn build_special_features_request(
    base: &str,
    uid: &str,
    item_id: &str,
) -> (String, [(&'static str, &'static str); 2]) {
    (
        format!("{base}/Users/{uid}/Items/{item_id}/SpecialFeatures"),
        [
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Backdrop,Thumb"),
        ],
    )
}

fn parse_special_features_response(
    base_url: &str,
    widths: ImageWidths,
    response: Result<String, ButterfinError>,
) -> Vec<MediaCard> {
    let Ok(body) = response else {
        return Vec::new();
    };
    let Ok(items) = decode::<Vec<RawBaseItem>>(&body) else {
        return Vec::new();
    };
    items
        .into_iter()
        .map(|item| {
            let mut card = mapper::map_card(base_url, item, CardAspect::Backdrop, widths);
            card.click_action = CardClickAction::Play;
            card
        })
        .collect()
}

fn build_local_trailers_url(base: &str, uid: &str, item_id: &str) -> String {
    format!("{base}/Users/{uid}/Items/{item_id}/LocalTrailers")
}

fn parse_local_trailers_response(response: Result<String, ButterfinError>) -> Option<String> {
    let body = response.ok()?;
    let items: Vec<RawBaseItem> = decode(&body).ok()?;
    items.into_iter().find_map(|item| {
        let trimmed = item.id.trim();
        (!trimmed.is_empty()).then(|| trimmed.to_string())
    })
}

fn build_item_url(base: &str, uid: &str, item_id: &str, fields: Option<&str>) -> String {
    let url = format!("{base}/Users/{uid}/Items/{item_id}");
    match fields {
        Some(fields) => append_query(&url, &[("Fields", fields)]),
        None => url,
    }
}

fn build_series_seasons_request<'a>(
    base: &str,
    uid: &'a str,
    series_id: &str,
) -> (String, [(&'static str, &'a str); 4]) {
    (
        format!("{base}/Shows/{series_id}/Seasons"),
        [
            ("UserId", uid),
            ("Fields", "ItemCounts"),
            ("EnableImages", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_season_episodes_request<'a>(
    base: &str,
    uid: &'a str,
    series_id: &str,
    season_id: &'a str,
) -> (String, [(&'static str, &'a str); 7]) {
    (
        format!("{base}/Shows/{series_id}/Episodes"),
        [
            ("SeasonId", season_id),
            ("UserId", uid),
            ("Fields", OVERVIEW_FIELD),
            ("EnableUserData", "true"),
            ("ImageTypeLimit", "1"),
            ("EnableImageTypes", "Primary,Thumb,Backdrop"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_series_resume_episode_request<'a>(
    base: &str,
    uid: &str,
    series_id: &'a str,
) -> (String, [(&'static str, &'a str); 7]) {
    (
        format!("{base}/Users/{uid}/Items/Resume"),
        [
            ("ParentId", series_id),
            ("Recursive", "true"),
            ("IncludeItemTypes", "Episode"),
            ("Limit", "1"),
            ("EnableImages", "false"),
            ("EnableUserData", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_series_overview_next_up_request<'a>(
    base: &str,
    uid: &'a str,
    series_id: &'a str,
) -> (String, [(&'static str, &'a str); 7]) {
    (
        format!("{base}/Shows/NextUp"),
        [
            ("SeriesId", series_id),
            ("UserId", uid),
            ("Limit", "1"),
            ("EnableResumable", "true"),
            ("EnableImages", "false"),
            ("EnableUserData", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_series_latest_played_episode_request<'a>(
    base: &str,
    uid: &str,
    series_id: &'a str,
) -> (String, [(&'static str, &'a str); 10]) {
    (
        format!("{base}/Users/{uid}/Items"),
        [
            ("ParentId", series_id),
            ("Recursive", "true"),
            ("IncludeItemTypes", "Episode"),
            ("Filters", "IsPlayed"),
            ("SortBy", "DatePlayed"),
            ("SortOrder", "Descending"),
            ("Limit", "1"),
            ("EnableImages", "false"),
            ("EnableUserData", "false"),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn parse_first_item_response(response: Result<String, ButterfinError>) -> Option<RawBaseItem> {
    match response {
        Ok(body) => match decode::<RawItemsResponse>(&body) {
            Ok(envelope) => envelope.items.into_iter().next(),
            Err(_) => None,
        },
        Err(_) => None,
    }
}

fn build_series_next_up_request<'a>(
    base: &str,
    uid: &'a str,
    series_id: &'a str,
) -> (String, [(&'static str, &'a str); 5]) {
    (
        format!("{base}/Shows/NextUp"),
        [
            ("SeriesId", series_id),
            ("UserId", uid),
            ("Limit", "1"),
            ("Fields", PLAYBACK_FIELDS),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_series_first_episode_request<'a>(
    base: &str,
    uid: &'a str,
    series_id: &str,
) -> (String, [(&'static str, &'a str); 4]) {
    (
        format!("{base}/Shows/{series_id}/Episodes"),
        [
            ("UserId", uid),
            ("Limit", "1"),
            ("Fields", PLAYBACK_FIELDS),
            ("EnableTotalRecordCount", "false"),
        ],
    )
}

fn build_season_playback_episodes_request<'a>(
    base: &str,
    uid: &'a str,
    season_id: &'a str,
    series_id: Option<&str>,
) -> (String, Vec<(&'static str, &'a str)>) {
    match series_id {
        Some(series_id) => (
            format!("{base}/Shows/{series_id}/Episodes"),
            vec![
                ("SeasonId", season_id),
                ("UserId", uid),
                ("EnableUserData", "true"),
                ("EnableImages", "false"),
                ("EnableTotalRecordCount", "false"),
            ],
        ),
        None => (
            format!("{base}/Users/{uid}/Items"),
            vec![
                ("ParentId", season_id),
                ("IncludeItemTypes", "Episode"),
                ("SortBy", "IndexNumber"),
                ("SortOrder", "Ascending"),
                ("EnableUserData", "true"),
                ("EnableImages", "false"),
                ("EnableTotalRecordCount", "false"),
            ],
        ),
    }
}

fn pick_season_playback_episode_id(episodes: &[RawBaseItem]) -> Option<&str> {
    let target_index = episodes
        .iter()
        .position(|ep| {
            ep.user_data
                .as_ref()
                .and_then(|u| u.playback_position_ticks)
                .is_some_and(|ticks| ticks > 0)
        })
        .or_else(|| {
            episodes
                .iter()
                .position(|ep| !ep.user_data.as_ref().is_some_and(|u| u.played))
        })
        .or_else(|| (!episodes.is_empty()).then_some(0))?;
    episodes.get(target_index).map(|ep| ep.id.as_str())
}

async fn execute_resolve_season_episode<FList, FutList, FGet, FutGet, FFallback, FutFallback>(
    base: &str,
    uid: &str,
    season: &RawBaseItem,
    fetch_list: FList,
    fetch_episode: FGet,
    fallback_series: FFallback,
) -> Result<RawBaseItem, ButterfinError>
where
    FList: FnOnce(String, Vec<(&'static str, String)>) -> FutList,
    FutList: Future<Output = Result<String, ButterfinError>>,
    FGet: FnOnce(String) -> FutGet,
    FutGet: Future<Output = Result<RawBaseItem, ButterfinError>>,
    FFallback: FnOnce(String) -> FutFallback,
    FutFallback: Future<Output = Result<RawBaseItem, ButterfinError>>,
{
    let series_id = season
        .series_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty());
    let (url, query) = build_season_playback_episodes_request(base, uid, &season.id, series_id);
    let owned_query = query.into_iter().map(|(k, v)| (k, v.to_string())).collect();
    let body = fetch_list(url, owned_query).await?;
    let episodes = decode::<RawItemsResponse>(&body)?.items;
    if let Some(target_id) = pick_season_playback_episode_id(&episodes) {
        return fetch_episode(target_id.to_string()).await;
    }
    if let Some(series_id) = series_id {
        return fallback_series(series_id.to_string()).await;
    }
    Err(ButterfinError::Decode {
        reason: "season has no playable episodes".into(),
    })
}

fn build_adjacent_episodes_request<'a>(
    base: &str,
    uid: &'a str,
    item: &'a RawBaseItem,
) -> Option<(String, [(&'static str, &'a str); 7])> {
    if item.item_type != RawItemType::Episode {
        return None;
    }
    let series_id = item
        .series_id
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())?;
    let url = format!("{base}/Shows/{series_id}/Episodes");
    let query = [
        ("UserId", uid),
        ("AdjacentTo", item.id.as_str()),
        ("Limit", "3"),
        ("ImageTypeLimit", "1"),
        ("EnableImageTypes", "Primary,Thumb,Backdrop"),
        ("EnableUserData", "false"),
        ("EnableTotalRecordCount", "false"),
    ];
    Some((url, query))
}

fn parse_adjacent_episodes_response(
    base_url: &str,
    item_id: &str,
    image_width: u32,
    response: Result<String, ButterfinError>,
) -> (Option<AdjacentEpisode>, Option<AdjacentEpisode>) {
    match response {
        Ok(body) => match decode::<RawItemsResponse>(&body) {
            Ok(envelope) => {
                mapper::extract_adjacent_episodes(base_url, item_id, image_width, &envelope.items)
            }
            Err(_) => (None, None),
        },
        Err(_) => (None, None),
    }
}

fn build_media_segments_url(base: &str, item_id: &str) -> String {
    format!("{base}/MediaSegments/{item_id}")
}

fn build_user_url(base: &str, uid: &str) -> String {
    format!("{base}/Users/{uid}")
}

fn build_user_configuration_url(base: &str, uid: &str) -> String {
    append_query(&format!("{base}/Users/Configuration"), &[("userId", uid)])
}

fn build_localization_cultures_url(base: &str) -> String {
    format!("{base}/Localization/Cultures")
}

fn build_library_scan_url(base: &str, library_id: Option<&ItemId>) -> String {
    match library_id {
        None => format!("{base}/Library/Refresh"),
        Some(id) => append_query(
            &format!("{base}/Items/{}/Refresh", id.as_str()),
            &[
                ("Recursive", "true"),
                ("MetadataRefreshMode", "Default"),
                ("ImageRefreshMode", "Default"),
                ("ReplaceAllMetadata", "false"),
                ("ReplaceAllImages", "false"),
            ],
        ),
    }
}

fn build_scheduled_tasks_url(base: &str) -> String {
    format!("{base}/ScheduledTasks")
}

fn parse_media_segments_response(response: Result<String, ButterfinError>) -> Vec<MediaSegment> {
    match response {
        Ok(body) => match decode::<RawMediaSegmentsResponse>(&body) {
            Ok(envelope) => mapper::map_media_segments(envelope.items.unwrap_or_default()),
            Err(_) => Vec::new(),
        },
        Err(_) => Vec::new(),
    }
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use crate::domain::DownloadQuality;

    use super::*;

    #[test]
    fn video_range_types_formats_supported_hdr_capabilities() {
        assert_eq!(video_range_types(HdrCapabilities::SDR_ONLY), "SDR");
        let without_dovi = HdrCapabilities {
            hdr10: true,
            hdr10_plus: true,
            hlg: true,
            dolby_vision: false,
        };
        assert_eq!(video_range_types(without_dovi), "SDR|HDR10|HDR10Plus|HLG");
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
        let auto_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::SafeFallback,
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let value =
            serde_json::to_value(build_android_playback_request("usr-1", &auto_request)).unwrap();
        assert_eq!(value["UserId"], "usr-1");
        assert_eq!(value["MaxStreamingBitrate"], 120_000_000);
        assert!(value.get("MediaSourceId").is_none());
        assert!(value.get("AudioStreamIndex").is_none());
        assert!(value.get("SubtitleStreamIndex").is_none());
        assert_eq!(value["EnableDirectPlay"], true);
        assert_eq!(value["EnableDirectStream"], true);
        assert_eq!(value["AutoOpenLiveStream"], true);
        assert_eq!(value["DeviceProfile"]["Name"], "Butterfin Android Media3");
        assert_eq!(value["DeviceProfile"]["MaxStreamingBitrate"], 120_000_000);
        assert_eq!(
            value["DeviceProfile"]["DirectPlayProfiles"][0]["Type"],
            "Video"
        );
        assert_eq!(
            value["DeviceProfile"]["DirectPlayProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            value["DeviceProfile"]["DirectPlayProfiles"][1]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            value["DeviceProfile"]["DirectPlayProfiles"][0]["AudioCodec"],
            "aac,mp3"
        );
        assert_eq!(
            value["DeviceProfile"]["DirectPlayProfiles"][1]["AudioCodec"],
            "aac,mp3"
        );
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
            value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        let subtitle_profiles = value["DeviceProfile"]["SubtitleProfiles"]
            .as_array()
            .unwrap();
        let profile_pos = |format: &str, method: &str| {
            subtitle_profiles
                .iter()
                .position(|p| p == &json!({ "Format": format, "Method": method }))
        };
        for format in ["subrip", "srt", "vtt", "ass", "ssa", "ttml"] {
            let embed_pos = profile_pos(format, "Embed").unwrap();
            let external_pos = profile_pos(format, "External").unwrap();
            assert!(
                embed_pos < external_pos,
                "expected Embed before External for {format}"
            );
        }
        for format in ["pgssub", "dvdsub"] {
            let embed_pos = profile_pos(format, "Embed").unwrap();
            let encode_pos = profile_pos(format, "Encode").unwrap();
            assert!(
                embed_pos < encode_pos,
                "expected Embed before Encode for {format}"
            );
        }

        let empty_device_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::DeviceSupported { codecs: Vec::new() },
            video_codecs: VideoCodecPreference::DeviceSupported { codecs: Vec::new() },
            max_bitrate_bps: None,
            media_source_id: Some("   ".into()),
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let empty_device_value = serde_json::to_value(build_android_playback_request(
            "usr-1",
            &empty_device_request,
        ))
        .unwrap();
        assert!(empty_device_value.get("MediaSourceId").is_none());
        assert_eq!(
            empty_device_value["DeviceProfile"]["DirectPlayProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            empty_device_value["DeviceProfile"]["DirectPlayProfiles"][1]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            empty_device_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            empty_device_value["DeviceProfile"]["DirectPlayProfiles"][0]["AudioCodec"],
            "aac,mp3"
        );
        assert_eq!(
            empty_device_value["DeviceProfile"]["DirectPlayProfiles"][1]["AudioCodec"],
            "aac,mp3"
        );

        let version_only_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::SafeFallback,
            max_bitrate_bps: None,
            media_source_id: Some(" src-4k ".into()),
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let version_only_value = serde_json::to_value(build_android_playback_request(
            "usr-1",
            &version_only_request,
        ))
        .unwrap();
        assert_eq!(version_only_value["MediaSourceId"], "src-4k");
        assert!(version_only_value.get("AudioStreamIndex").is_none());
        assert!(version_only_value.get("SubtitleStreamIndex").is_none());

        let override_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::DeviceSupported {
                codecs: vec![
                    AudioCodec::Vorbis,
                    AudioCodec::Eac3,
                    AudioCodec::Aac,
                    AudioCodec::Dts,
                    AudioCodec::Aac,
                ],
            },
            video_codecs: VideoCodecPreference::DeviceSupported {
                codecs: vec![
                    VideoCodec::Av1,
                    VideoCodec::Hevc,
                    VideoCodec::H264,
                    VideoCodec::Hevc,
                ],
            },
            max_bitrate_bps: Some(10_000_000),
            media_source_id: Some(" src-42 ".into()),
            audio_stream_index: Some(2),
            subtitle_selection: Some(SubtitleSelection::Off),
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let override_value =
            serde_json::to_value(build_android_playback_request("usr-1", &override_request))
                .unwrap();
        assert_eq!(override_value["MaxStreamingBitrate"], 10_000_000);
        assert_eq!(
            override_value["DeviceProfile"]["MaxStreamingBitrate"],
            10_000_000
        );
        assert_eq!(
            override_value["DeviceProfile"]["DirectPlayProfiles"][0]["VideoCodec"],
            "h264,hevc,av1"
        );
        assert_eq!(
            override_value["DeviceProfile"]["DirectPlayProfiles"][1]["VideoCodec"],
            "h264,hevc,av1"
        );
        assert_eq!(
            override_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            override_value["DeviceProfile"]["DirectPlayProfiles"][0]["AudioCodec"],
            "aac,eac3"
        );
        assert_eq!(
            override_value["DeviceProfile"]["DirectPlayProfiles"][1]["AudioCodec"],
            "aac,eac3,vorbis,dts"
        );
        assert_eq!(override_value["MediaSourceId"], "src-42");
        assert_eq!(override_value["AudioStreamIndex"], 2);
        assert_eq!(override_value["SubtitleStreamIndex"], -1);

        let h264_only_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::DeviceSupported {
                codecs: vec![VideoCodec::H264],
            },
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let h264_only_value =
            serde_json::to_value(build_android_playback_request("usr-1", &h264_only_request))
                .unwrap();
        assert_eq!(
            h264_only_value["DeviceProfile"]["DirectPlayProfiles"][0]["VideoCodec"],
            "h264"
        );
        assert_eq!(
            h264_only_value["DeviceProfile"]["DirectPlayProfiles"][1]["VideoCodec"],
            "h264"
        );
        assert_eq!(
            h264_only_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264"
        );

        let h264_hevc_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::DeviceSupported {
                codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
            },
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: false,
        };
        let h264_hevc_value =
            serde_json::to_value(build_android_playback_request("usr-1", &h264_hevc_request))
                .unwrap();
        assert_eq!(
            h264_hevc_value["DeviceProfile"]["DirectPlayProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            h264_hevc_value["DeviceProfile"]["DirectPlayProfiles"][1]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            h264_hevc_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );

        let burn_in_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities::SDR_ONLY,
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::SafeFallback,
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: Some(SubtitleSelection::Track { index: 3 }),
            force_burn_in_subtitles: true,
            force_transcode: false,
        };
        let burn_in_value =
            serde_json::to_value(build_android_playback_request("usr-1", &burn_in_request))
                .unwrap();
        let burn_in_profiles = burn_in_value["DeviceProfile"]["SubtitleProfiles"]
            .as_array()
            .unwrap();
        assert!(!burn_in_profiles.is_empty());
        assert!(burn_in_profiles.iter().all(|p| p["Method"] == "Encode"));
        assert!(burn_in_profiles.contains(&json!({ "Format": "pgssub", "Method": "Encode" })));
        assert!(burn_in_profiles.contains(&json!({ "Format": "dvdsub", "Method": "Encode" })));
        assert!(burn_in_profiles.contains(&json!({ "Format": "ass", "Method": "Encode" })));
        assert!(burn_in_profiles.contains(&json!({ "Format": "srt", "Method": "Encode" })));

        let force_transcode_request = PlaybackRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            hdr: HdrCapabilities {
                hdr10: true,
                hdr10_plus: true,
                hlg: true,
                dolby_vision: true,
            },
            audio_codecs: AudioCodecPreference::SafeFallback,
            video_codecs: VideoCodecPreference::DeviceSupported {
                codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
            },
            max_bitrate_bps: None,
            media_source_id: None,
            audio_stream_index: None,
            subtitle_selection: None,
            force_burn_in_subtitles: false,
            force_transcode: true,
        };
        let force_transcode_value = serde_json::to_value(build_android_playback_request(
            "usr-1",
            &force_transcode_request,
        ))
        .unwrap();
        assert_eq!(force_transcode_value["EnableDirectPlay"], false);
        assert_eq!(force_transcode_value["EnableDirectStream"], false);
        assert_eq!(
            force_transcode_value["DeviceProfile"]["DirectPlayProfiles"],
            json!([])
        );
        assert_eq!(
            force_transcode_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264"
        );
        let force_transcode_codec_profiles =
            force_transcode_value["DeviceProfile"]["CodecProfiles"]
                .as_array()
                .unwrap();
        assert_eq!(force_transcode_codec_profiles.len(), 4);
        assert!(
            force_transcode_codec_profiles
                .iter()
                .all(|profile| profile["Conditions"][0]["Value"] == "SDR")
        );

        let remux_hdr_request = PlaybackRequest {
            force_transcode: false,
            ..force_transcode_request
        };
        let remux_hdr_value =
            serde_json::to_value(build_android_playback_request("usr-1", &remux_hdr_request))
                .unwrap();
        assert_eq!(
            remux_hdr_value["DeviceProfile"]["TranscodingProfiles"][0]["VideoCodec"],
            "h264,hevc"
        );
        assert_eq!(
            remux_hdr_value["DeviceProfile"]["CodecProfiles"][1]["Conditions"][0]["Value"],
            "SDR|HDR10|HDR10Plus|HLG|DOVI|DOVIWithHDR10|DOVIWithHLG|DOVIWithSDR"
        );
    }

    #[test]
    fn adjacent_episodes_builds_episode_request_and_degrades_on_errors() {
        let movie: RawBaseItem = decode(
            &json!({
                "Id": "mov-1",
                "Name": "Dune",
                "Type": "Movie"
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            build_adjacent_episodes_request("https://jf.local", "usr-1", &movie),
            None
        );

        let episode_without_series: RawBaseItem = decode(
            &json!({
                "Id": "ep-2",
                "Name": "Half Loop",
                "Type": "Episode",
                "SeriesId": "   "
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            build_adjacent_episodes_request("https://jf.local", "usr-1", &episode_without_series),
            None
        );

        let episode: RawBaseItem = decode(
            &json!({
                "Id": "ep-2",
                "Name": "Half Loop",
                "Type": "Episode",
                "SeriesId": "ser-1"
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            build_adjacent_episodes_request("https://jf.local", "usr-1", &episode),
            Some((
                "https://jf.local/Shows/ser-1/Episodes".into(),
                [
                    ("UserId", "usr-1"),
                    ("AdjacentTo", "ep-2"),
                    ("Limit", "3"),
                    ("ImageTypeLimit", "1"),
                    ("EnableImageTypes", "Primary,Thumb,Backdrop"),
                    ("EnableUserData", "false"),
                    ("EnableTotalRecordCount", "false"),
                ],
            ))
        );

        let ok_body = json!({
            "Items": [
                {
                    "Id": "ep-1",
                    "Name": "Ep 1",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 1,
                    "ImageTags": { "Primary": "p1" }
                },
                {
                    "Id": "ep-2",
                    "Name": "Ep 2",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 2
                },
                {
                    "Id": "ep-3",
                    "Name": "Ep 3",
                    "Type": "Episode",
                    "ParentIndexNumber": 1,
                    "IndexNumber": 3,
                    "ImageTags": { "Thumb": "t3" }
                }
            ]
        })
        .to_string();
        let (prev, next) =
            parse_adjacent_episodes_response("https://jf.local", "ep-2", 480, Ok(ok_body));
        assert_eq!(prev.as_ref().map(|e| e.id.as_str()), Some("ep-1"));
        assert_eq!(
            prev.as_ref().and_then(|e| e.image_url.as_deref()),
            Some(
                "https://jf.local/Items/ep-1/Images/Primary?maxWidth=480&quality=85&format=webp&tag=p1"
            )
        );
        assert_eq!(next.as_ref().map(|e| e.id.as_str()), Some("ep-3"));
        assert_eq!(
            next.as_ref().and_then(|e| e.image_url.as_deref()),
            Some(
                "https://jf.local/Items/ep-3/Images/Thumb?maxWidth=480&quality=85&format=webp&tag=t3"
            )
        );

        assert_eq!(
            parse_adjacent_episodes_response(
                "https://jf.local",
                "ep-2",
                480,
                Ok(json!({ "Items": [] }).to_string()),
            ),
            (None, None)
        );
        assert_eq!(
            parse_adjacent_episodes_response(
                "https://jf.local",
                "ep-2",
                480,
                Ok("not-json".into())
            ),
            (None, None)
        );
        assert_eq!(
            parse_adjacent_episodes_response(
                "https://jf.local",
                "ep-2",
                480,
                Err(ButterfinError::Http {
                    status: 404,
                    reason: "Not Found".into(),
                }),
            ),
            (None, None)
        );
        assert_eq!(
            parse_adjacent_episodes_response(
                "https://jf.local",
                "ep-2",
                480,
                Err(ButterfinError::Network {
                    reason: "timeout".into(),
                }),
            ),
            (None, None)
        );
    }

    #[test]
    fn serializes_playback_reports_for_all_events() {
        let make = |event, audio_stream_index, subtitle_selection| PlaybackReport {
            item_id: ItemId::parse("mov-1").unwrap(),
            media_source_id: "src-1".into(),
            play_session_id: "ps-1".into(),
            play_method: PlayMethod::DirectPlay,
            position_ms: 12_000,
            audio_stream_index,
            subtitle_selection,
            event,
        };

        let started = make(
            PlaybackEvent::Started,
            Some(1),
            SubtitleSelection::Track { index: 3 },
        );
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
                "CanSeek": true,
                "AudioStreamIndex": 1,
                "SubtitleStreamIndex": 3
            })
        );

        let progress = make(PlaybackEvent::Progress, None, SubtitleSelection::Off);
        let (url, payload) = build_playback_report("https://jf.local", &progress);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Progress");
        let progress_value = serde_json::to_value(payload).unwrap();
        assert_eq!(progress_value["EventName"], "timeupdate");
        assert!(progress_value.get("AudioStreamIndex").is_none());
        assert_eq!(progress_value["SubtitleStreamIndex"], -1);

        let paused = make(PlaybackEvent::Paused, Some(2), SubtitleSelection::Off);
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
                "AudioStreamIndex": 2,
                "SubtitleStreamIndex": -1,
                "EventName": "pause"
            })
        );

        let unpaused = make(
            PlaybackEvent::Unpaused,
            Some(2),
            SubtitleSelection::Track { index: 4 },
        );
        let (url, payload) = build_playback_report("https://jf.local", &unpaused);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Progress");
        let unpaused_value = serde_json::to_value(payload).unwrap();
        assert_eq!(unpaused_value["EventName"], "unpause");
        assert_eq!(unpaused_value["AudioStreamIndex"], 2);
        assert_eq!(unpaused_value["SubtitleStreamIndex"], 4);

        let stopped = make(
            PlaybackEvent::Stopped,
            Some(2),
            SubtitleSelection::Track { index: 4 },
        );
        let (url, payload) = build_playback_report("https://jf.local", &stopped);
        assert_eq!(url, "https://jf.local/Sessions/Playing/Stopped");
        assert_eq!(
            serde_json::to_value(payload).unwrap(),
            json!({
                "ItemId": "mov-1",
                "MediaSourceId": "src-1",
                "PlaySessionId": "ps-1",
                "PositionTicks": 120_000_000_u64,
                "AudioStreamIndex": 2,
                "SubtitleStreamIndex": 4
            })
        );

        let stopped_off = make(PlaybackEvent::Stopped, None, SubtitleSelection::Off);
        let (_, payload) = build_playback_report("https://jf.local", &stopped_off);
        assert_eq!(
            serde_json::to_value(payload).unwrap(),
            json!({
                "ItemId": "mov-1",
                "MediaSourceId": "src-1",
                "PlaySessionId": "ps-1",
                "PositionTicks": 120_000_000_u64,
                "SubtitleStreamIndex": -1
            })
        );
    }

    #[test]
    fn builds_user_configuration_and_localization_urls() {
        assert_eq!(
            build_user_url("https://jf.local", "usr-1"),
            "https://jf.local/Users/usr-1"
        );
        assert_eq!(
            build_user_configuration_url("https://jf.local", "usr-1"),
            "https://jf.local/Users/Configuration?userId=usr-1"
        );
        assert_eq!(
            build_localization_cultures_url("https://jf.local"),
            "https://jf.local/Localization/Cultures"
        );
    }

    #[test]
    fn builds_search_request_by_scope_without_parent_id() {
        let cases = [
            (SearchScope::All, "Movie,Series"),
            (SearchScope::Movies, "Movie"),
            (SearchScope::Shows, "Series"),
        ];
        for (scope, expected_types) in cases {
            let (url, params) =
                build_text_search_request("https://jf.local", "usr-1", "harry potter", scope, 40);
            assert_eq!(url, "https://jf.local/Users/usr-1/Items");
            assert!(params.contains(&("SearchTerm", "harry potter".into())));
            assert!(params.contains(&("Recursive", "true".into())));
            assert!(params.contains(&("IncludeItemTypes", expected_types.into())));
            assert!(!params.iter().any(|(k, _)| *k == "Fields"));
            assert!(params.contains(&("ImageTypeLimit", "1".into())));
            assert!(params.contains(&("EnableImageTypes", "Primary".into())));
            assert!(params.contains(&("Limit", "40".into())));
            assert!(params.contains(&("EnableTotalRecordCount", "false".into())));
            assert!(!params.iter().any(|(k, _)| *k == "ParentId"));
            let full_url = append_query(&url, &params);
            assert!(!full_url.contains("ParentId="));
        }
    }

    #[test]
    fn builds_person_items_and_lookup_requests_with_min_char_threshold() {
        let cases = [
            (SearchScope::All, "Movie,Series"),
            (SearchScope::Movies, "Movie"),
            (SearchScope::Shows, "Series"),
        ];
        for (scope, expected_types) in cases {
            let (url, params) = build_person_items_request(
                "https://jf.local",
                "usr-1",
                "person-1,person-2",
                scope,
                25,
            );
            assert_eq!(url, "https://jf.local/Users/usr-1/Items");
            assert!(params.contains(&("PersonIds", "person-1,person-2".into())));
            assert!(params.contains(&("Recursive", "true".into())));
            assert!(params.contains(&("IncludeItemTypes", expected_types.into())));
            assert!(!params.iter().any(|(k, _)| *k == "Fields"));
            assert!(params.contains(&("ImageTypeLimit", "1".into())));
            assert!(params.contains(&("EnableImageTypes", "Primary".into())));
            assert!(params.contains(&("SortBy", "CommunityRating,SortName".into())));
            assert!(params.contains(&("SortOrder", "Descending".into())));
            assert!(params.contains(&("Limit", "25".into())));
            assert!(params.contains(&("EnableTotalRecordCount", "false".into())));
            assert!(
                !params
                    .iter()
                    .any(|(k, _)| matches!(*k, "ParentId" | "SearchTerm"))
            );
        }

        assert_eq!(
            build_person_lookup_request("https://jf.local", "usr-1", "ab"),
            None
        );
        assert_eq!(
            build_person_lookup_request("https://jf.local", "usr-1", "Éd"),
            None
        );

        let (url, params) =
            build_person_lookup_request("https://jf.local", "usr-1", "Keanu Reeves").unwrap();
        assert_eq!(url, "https://jf.local/Persons");
        assert!(params.contains(&("SearchTerm", "Keanu Reeves".into())));
        assert!(params.contains(&("UserId", "usr-1".into())));
        assert!(params.contains(&("Limit", "5".into())));
        assert!(params.contains(&("EnableImages", "false".into())));
        assert!(params.contains(&("EnableUserData", "false".into())));
        assert!(params.contains(&("EnableTotalRecordCount", "false".into())));

        assert!(build_person_lookup_request("https://jf.local", "usr-1", "李小龙").is_some());
    }

    #[test]
    fn parses_person_lookup_with_cap_dedup_and_non_fatal_errors() {
        let ok_body = json!({
            "Items": [
                { "Id": " p-1 " },
                { "Id": "" },
                { "Id": "p-1" },
                { "Id": "p-2" },
                { "Id": "p-3" },
                { "Id": "p-4" },
                { "Id": "p-5" },
                { "Id": "p-6" }
            ]
        })
        .to_string();
        assert_eq!(
            parse_person_lookup_response(Ok(ok_body)),
            vec!["p-1", "p-2", "p-3", "p-4", "p-5"]
        );

        assert!(parse_person_lookup_response(Ok("not-json".into())).is_empty());
        assert!(
            parse_person_lookup_response(Err(ButterfinError::Http {
                status: 500,
                reason: "Internal Server Error".into(),
            }))
            .is_empty()
        );
        assert!(
            parse_person_lookup_response(Err(ButterfinError::Network {
                reason: "timeout".into(),
            }))
            .is_empty()
        );

        assert!(parse_optional_items_response(Ok("not-json".into())).is_empty());
        assert!(
            parse_optional_items_response(Err(ButterfinError::Http {
                status: 503,
                reason: "Unavailable".into(),
            }))
            .is_empty()
        );
    }

    #[test]
    fn merges_title_and_person_search_items_ranked_deduplicated_and_capped() {
        let decode_item = |id: &str, name: &str| -> RawBaseItem {
            decode(&json!({ "Id": id, "Name": name, "Type": "Movie" }).to_string()).unwrap()
        };

        let title_items = vec![
            decode_item("mov-1", "The Matrix"),
            decode_item("mov-2", "Matrix Reloaded"),
        ];
        let person_items = vec![
            decode_item("mov-2", "Matrix Reloaded"),
            decode_item("mov-3", "John Wick"),
            decode_item("mov-4", "Speed"),
        ];

        let merged = merge_search_items(title_items, person_items, 3);
        let ids: Vec<&str> = merged.iter().map(|i| i.id.as_str()).collect();
        assert_eq!(ids, vec!["mov-1", "mov-2", "mov-3"]);
    }

    #[tokio::test]
    async fn execute_search_orchestrates_person_smart_merge_short_skip_and_non_fatal_fallbacks() {
        use std::sync::Mutex;

        let widths = ImageWidths {
            poster_px: 260,
            card_px: 480,
            backdrop_px: 1280,
        };
        let recorded = Mutex::new(Vec::<String>::new());

        let smart_cards = execute_search(
            "https://jf.local",
            "usr-1",
            &SearchQuery::new("Keanu", SearchScope::Movies, 3).unwrap(),
            widths,
            |url, params| {
                let full_url = append_query(&url, &params);
                recorded.lock().unwrap().push(full_url.clone());
                async move {
                    if full_url.contains("/Persons?") {
                        Ok(json!({
                            "Items": [
                                { "Id": "p-1" },
                                { "Id": "p-2" },
                                { "Id": "p-3" },
                                { "Id": "p-4" },
                                { "Id": "p-5" },
                                { "Id": "p-6" }
                            ]
                        })
                        .to_string())
                    } else if full_url.contains("PersonIds=") {
                        Ok(json!({
                            "Items": [
                                { "Id": "mov-title-dup", "Name": "Matrix", "Type": "Movie" },
                                { "Id": "mov-person-1", "Name": "John Wick", "Type": "Movie" },
                                { "Id": "mov-person-2", "Name": "Speed", "Type": "Movie" }
                            ]
                        })
                        .to_string())
                    } else {
                        Ok(json!({
                            "Items": [
                                { "Id": "mov-title-dup", "Name": "Matrix", "Type": "Movie" },
                                { "Id": "mov-title-2", "Name": "Matrix Reloaded", "Type": "Movie" }
                            ]
                        })
                        .to_string())
                    }
                }
            },
        )
        .await
        .unwrap();
        let smart_ids: Vec<&str> = smart_cards.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(
            smart_ids,
            vec!["mov-title-dup", "mov-title-2", "mov-person-1"]
        );
        {
            let calls = recorded.lock().unwrap();
            assert_eq!(calls.len(), 3);
            assert!(
                calls
                    .iter()
                    .any(|u| u.contains("/Persons?") && u.contains("Limit=5"))
            );
            assert!(calls.iter().any(|u| {
                u.contains("PersonIds=p-1%2Cp-2%2Cp-3%2Cp-4%2Cp-5") && !u.contains("p-6")
            }));
        }

        recorded.lock().unwrap().clear();
        let short_cards = execute_search(
            "https://jf.local",
            "usr-1",
            &SearchQuery::new("ab", SearchScope::All, 10).unwrap(),
            widths,
            |url, params| {
                let full_url = append_query(&url, &params);
                recorded.lock().unwrap().push(full_url);
                async move {
                    Ok(json!({
                        "Items": [
                            { "Id": "mov-1", "Name": "AB", "Type": "Movie" }
                        ]
                    })
                    .to_string())
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(short_cards.len(), 1);
        {
            let calls = recorded.lock().unwrap();
            assert_eq!(calls.len(), 1);
            assert!(!calls.iter().any(|u| u.contains("/Persons")));
        }

        recorded.lock().unwrap().clear();
        let exact_person_cards = execute_search(
            "https://jf.local",
            "usr-1",
            &SearchQuery::by_person("p-exact", SearchScope::Shows, 10).unwrap(),
            widths,
            |url, params| {
                let full_url = append_query(&url, &params);
                recorded.lock().unwrap().push(full_url);
                async move {
                    Ok(json!({
                        "Items": [
                            { "Id": "ser-1", "Name": "Severance", "Type": "Series" }
                        ]
                    })
                    .to_string())
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(exact_person_cards.len(), 1);
        assert_eq!(exact_person_cards[0].id, "ser-1");
        {
            let calls = recorded.lock().unwrap();
            assert_eq!(calls.len(), 1);
            assert!(calls[0].contains("PersonIds=p-exact"));
            assert!(calls[0].contains("IncludeItemTypes=Series"));
            assert!(calls[0].contains("SortBy=CommunityRating%2CSortName"));
            assert!(calls[0].contains("SortOrder=Descending"));
            assert!(!calls[0].contains("/Persons"));
        }

        let fallback_persons_err = execute_search(
            "https://jf.local",
            "usr-1",
            &SearchQuery::new("Dune", SearchScope::All, 10).unwrap(),
            widths,
            |url, params| {
                let full_url = append_query(&url, &params);
                async move {
                    if full_url.contains("/Persons?") {
                        Err(ButterfinError::Http {
                            status: 500,
                            reason: "Internal Server Error".into(),
                        })
                    } else {
                        Ok(json!({
                            "Items": [
                                { "Id": "mov-title-only", "Name": "Dune", "Type": "Movie" }
                            ]
                        })
                        .to_string())
                    }
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(fallback_persons_err.len(), 1);
        assert_eq!(fallback_persons_err[0].id, "mov-title-only");

        let fallback_person_items_err = execute_search(
            "https://jf.local",
            "usr-1",
            &SearchQuery::new("Arrival", SearchScope::All, 10).unwrap(),
            widths,
            |url, params| {
                let full_url = append_query(&url, &params);
                async move {
                    if full_url.contains("/Persons?") {
                        Ok(json!({ "Items": [{ "Id": "p-1" }] }).to_string())
                    } else if full_url.contains("PersonIds=") {
                        Err(ButterfinError::Http {
                            status: 503,
                            reason: "Unavailable".into(),
                        })
                    } else {
                        Ok(json!({
                            "Items": [
                                { "Id": "mov-title-survives", "Name": "Arrival", "Type": "Movie" }
                            ]
                        })
                        .to_string())
                    }
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(fallback_person_items_err.len(), 1);
        assert_eq!(fallback_person_items_err[0].id, "mov-title-survives");
    }

    #[test]
    fn builds_library_page_params_for_sort_filters_and_random() {
        use crate::domain::{LibraryFilters, LibraryPageRequest};

        let sort_cases = [
            (LibrarySortBy::Title, "SortName"),
            (LibrarySortBy::DateAdded, "DateCreated,SortName"),
            (
                LibrarySortBy::ReleaseDate,
                "PremiereDate,ProductionYear,SortName",
            ),
            (LibrarySortBy::CommunityRating, "CommunityRating,SortName"),
            (LibrarySortBy::CriticRating, "CriticRating,SortName"),
            (LibrarySortBy::Runtime, "Runtime,SortName"),
        ];
        for (sort_by, expected_sort) in sort_cases {
            let query = LibraryQuery::new(LibraryPageRequest {
                library_id: "lib-1".into(),
                library_kind: LibraryKind::Movies,
                sort_by,
                sort_order: SortOrder::Descending,
                filters: LibraryFilters::default(),
                start_index: 0,
                limit: 60,
            })
            .unwrap();
            let params = build_library_page_params(&query);
            assert!(params.contains(&("IncludeItemTypes", "Movie,Series".into())));
            assert!(params.contains(&("SortBy", expected_sort.into())));
            assert!(params.contains(&("SortOrder", "Descending".into())));
            assert!(params.contains(&("EnableImageTypes", "Primary".into())));
            assert!(
                !params
                    .iter()
                    .any(|(k, _)| matches!(*k, "Fields" | "EnableTotalRecordCount"))
            );
            assert!(!params.iter().any(|(k, _)| {
                matches!(
                    *k,
                    "Filters"
                        | "Genres"
                        | "OfficialRatings"
                        | "Tags"
                        | "Years"
                        | "NameStartsWith"
                        | "NameLessThan"
                )
            }));
        }

        let random_query = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::TvShows,
            sort_by: LibrarySortBy::Random,
            sort_order: SortOrder::Descending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Resumable,
                favorites_only: true,
                genres: vec!["Sci-Fi".into(), "Action, Adventure".into()],
                years: vec![2024, 2021],
                official_ratings: vec!["PG-13".into(), "R".into()],
                tags: vec!["4k".into(), "space".into()],
                starts_with: Some("d".into()),
            },
            start_index: 60,
            limit: 60,
        })
        .unwrap();
        let random_params = build_library_page_params(&random_query);
        assert!(random_params.contains(&("SortBy", "Random".into())));
        assert!(random_params.contains(&("EnableTotalRecordCount", "false".into())));
        assert!(!random_params.iter().any(|(k, _)| *k == "SortOrder"));
        assert!(random_params.contains(&("Filters", "IsResumable,IsFavorite".into())));
        assert!(random_params.contains(&("Genres", "Sci-Fi|Action, Adventure".into())));
        assert!(random_params.contains(&("Years", "2024,2021".into())));
        assert!(random_params.contains(&("OfficialRatings", "PG-13|R".into())));
        assert!(random_params.contains(&("Tags", "4k|space".into())));
        assert!(random_params.contains(&("NameStartsWith", "D".into())));

        let hash_watched = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::Other,
            sort_by: LibrarySortBy::Title,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Watched,
                favorites_only: false,
                starts_with: Some("#".into()),
                ..LibraryFilters::default()
            },
            start_index: 0,
            limit: 20,
        })
        .unwrap();
        let hash_params = build_library_page_params(&hash_watched);
        assert!(hash_params.contains(&("SortOrder", "Ascending".into())));
        assert!(hash_params.contains(&("Filters", "IsPlayed".into())));
        assert!(hash_params.contains(&("NameLessThan", "A".into())));
        assert!(!hash_params.iter().any(|(k, _)| *k == "NameStartsWith"));

        let unwatched_only = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::Movies,
            sort_by: LibrarySortBy::Title,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters {
                watch_status: WatchStatusFilter::Unwatched,
                ..LibraryFilters::default()
            },
            start_index: 0,
            limit: 20,
        })
        .unwrap();
        assert!(
            build_library_page_params(&unwatched_only).contains(&("Filters", "IsUnplayed".into()))
        );

        let favorites_only = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-1".into(),
            library_kind: LibraryKind::Movies,
            sort_by: LibrarySortBy::Title,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters {
                favorites_only: true,
                ..LibraryFilters::default()
            },
            start_index: 0,
            limit: 20,
        })
        .unwrap();
        assert!(
            build_library_page_params(&favorites_only).contains(&("Filters", "IsFavorite".into()))
        );

        let collections_query = LibraryQuery::new(LibraryPageRequest {
            library_id: "lib-collections".into(),
            library_kind: LibraryKind::Collections,
            sort_by: LibrarySortBy::Title,
            sort_order: SortOrder::Ascending,
            filters: LibraryFilters::default(),
            start_index: 0,
            limit: 60,
        })
        .unwrap();
        let collections_params = build_library_page_params(&collections_query);
        assert!(collections_params.contains(&("ParentId", "lib-collections".into())));
        assert!(collections_params.contains(&("IncludeItemTypes", "BoxSet".into())));
    }

    #[test]
    fn playback_item_and_series_episode_requests_include_chapters_and_trickplay_fields() {
        assert_eq!(
            build_item_url("https://jf.local", "usr-1", "mov-1", None),
            "https://jf.local/Users/usr-1/Items/mov-1"
        );
        assert_eq!(
            build_item_url("https://jf.local", "usr-1", "mov-1", Some(PLAYBACK_FIELDS)),
            "https://jf.local/Users/usr-1/Items/mov-1?Fields=Chapters%2CTrickplay%2CMediaSources"
        );

        let (next_up_url, next_up_query) =
            build_series_next_up_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(next_up_url, "https://jf.local/Shows/NextUp");
        assert!(next_up_query.contains(&("Fields", "Chapters,Trickplay,MediaSources")));
        assert!(next_up_query.contains(&("EnableTotalRecordCount", "false")));

        let (episodes_url, episodes_query) =
            build_series_first_episode_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(episodes_url, "https://jf.local/Shows/ser-1/Episodes");
        assert!(episodes_query.contains(&("Fields", "Chapters,Trickplay,MediaSources")));
        assert!(episodes_query.contains(&("EnableTotalRecordCount", "false")));
    }

    #[test]
    fn media_segments_builds_url_parses_payload_and_degrades_on_errors() {
        use crate::domain::MediaSegmentKind;

        assert_eq!(
            build_media_segments_url("https://jf.local", "ep-42"),
            "https://jf.local/MediaSegments/ep-42"
        );

        let ok_body = json!({
            "Items": [
                {
                    "Id": "seg-2",
                    "Type": "Intro",
                    "StartTicks": 300_000_000_u64,
                    "EndTicks": 950_000_000_u64
                },
                {
                    "Id": "seg-1",
                    "Type": "Recap",
                    "StartTicks": 0_u64,
                    "EndTicks": 250_000_000_u64
                }
            ]
        })
        .to_string();
        assert_eq!(
            parse_media_segments_response(Ok(ok_body)),
            vec![
                MediaSegment {
                    id: "seg-1".into(),
                    kind: MediaSegmentKind::Recap,
                    start_position_ms: 0,
                    end_position_ms: 25_000,
                },
                MediaSegment {
                    id: "seg-2".into(),
                    kind: MediaSegmentKind::Intro,
                    start_position_ms: 30_000,
                    end_position_ms: 95_000,
                },
            ]
        );

        assert!(parse_media_segments_response(Ok(json!({ "Items": [] }).to_string())).is_empty());
        assert!(parse_media_segments_response(Ok(json!({ "Items": null }).to_string())).is_empty());
        assert!(parse_media_segments_response(Ok("not-json".into())).is_empty());
        assert!(
            parse_media_segments_response(Err(ButterfinError::Http {
                status: 404,
                reason: "Not Found".into(),
            }))
            .is_empty()
        );
        assert!(
            parse_media_segments_response(Err(ButterfinError::Http {
                status: 405,
                reason: "Method Not Allowed".into(),
            }))
            .is_empty()
        );
        assert!(
            parse_media_segments_response(Err(ButterfinError::Http {
                status: 500,
                reason: "Internal Server Error".into(),
            }))
            .is_empty()
        );
        assert!(
            parse_media_segments_response(Err(ButterfinError::Network {
                reason: "connection reset".into(),
            }))
            .is_empty()
        );
    }
    #[test]
    fn series_requests_include_user_data_and_non_fatal_episode_hints() {
        let (seasons_url, seasons_query) =
            build_series_seasons_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(seasons_url, "https://jf.local/Shows/ser-1/Seasons");
        assert_eq!(
            seasons_query,
            [
                ("UserId", "usr-1"),
                ("Fields", "ItemCounts"),
                ("EnableImages", "false"),
                ("EnableTotalRecordCount", "false"),
            ]
        );

        let (episodes_url, episodes_query) =
            build_season_episodes_request("https://jf.local", "usr-1", "ser-1", "sea-3");
        assert_eq!(episodes_url, "https://jf.local/Shows/ser-1/Episodes");
        assert!(episodes_query.contains(&("SeasonId", "sea-3")));
        assert!(episodes_query.contains(&("UserId", "usr-1")));
        assert!(episodes_query.contains(&("Fields", OVERVIEW_FIELD)));
        assert!(!OVERVIEW_FIELD.contains("PrimaryImageAspectRatio"));
        assert!(episodes_query.contains(&("EnableUserData", "true")));
        assert!(episodes_query.contains(&("EnableTotalRecordCount", "false")));

        let (resume_url, resume_query) =
            build_series_resume_episode_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(resume_url, "https://jf.local/Users/usr-1/Items/Resume");
        assert_eq!(
            resume_query,
            [
                ("ParentId", "ser-1"),
                ("Recursive", "true"),
                ("IncludeItemTypes", "Episode"),
                ("Limit", "1"),
                ("EnableImages", "false"),
                ("EnableUserData", "false"),
                ("EnableTotalRecordCount", "false"),
            ]
        );

        let (next_up_url, next_up_query) =
            build_series_overview_next_up_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(next_up_url, "https://jf.local/Shows/NextUp");
        assert_eq!(
            next_up_query,
            [
                ("SeriesId", "ser-1"),
                ("UserId", "usr-1"),
                ("Limit", "1"),
                ("EnableResumable", "true"),
                ("EnableImages", "false"),
                ("EnableUserData", "false"),
                ("EnableTotalRecordCount", "false"),
            ]
        );

        let (latest_url, latest_query) =
            build_series_latest_played_episode_request("https://jf.local", "usr-1", "ser-1");
        assert_eq!(latest_url, "https://jf.local/Users/usr-1/Items");
        assert_eq!(
            latest_query,
            [
                ("ParentId", "ser-1"),
                ("Recursive", "true"),
                ("IncludeItemTypes", "Episode"),
                ("Filters", "IsPlayed"),
                ("SortBy", "DatePlayed"),
                ("SortOrder", "Descending"),
                ("Limit", "1"),
                ("EnableImages", "false"),
                ("EnableUserData", "false"),
                ("EnableTotalRecordCount", "false"),
            ]
        );

        let ok_body = json!({
            "Items": [{
                "Id": "ep-307",
                "Name": "Episode 7",
                "Type": "Episode",
                "SeasonId": "sea-3"
            }]
        })
        .to_string();
        let parsed = parse_first_item_response(Ok(ok_body)).unwrap();
        assert_eq!(parsed.id, "ep-307");
        assert_eq!(parsed.season_id.as_deref(), Some("sea-3"));

        assert!(parse_first_item_response(Ok(json!({ "Items": [] }).to_string())).is_none());
        assert!(parse_first_item_response(Ok("not-json".into())).is_none());
        assert!(
            parse_first_item_response(Err(ButterfinError::Http {
                status: 404,
                reason: "Not Found".into(),
            }))
            .is_none()
        );
    }

    #[test]
    fn builds_favorites_request_with_all_and_unwatched_filters() {
        let cases = [(false, "IsFavorite"), (true, "IsFavorite,IsUnplayed")];
        for (unwatched_only, expected_filters) in cases {
            let (url, params) =
                build_favorites_request("https://jf.local", "usr-1", unwatched_only);
            assert_eq!(url, "https://jf.local/Users/usr-1/Items");
            assert!(params.contains(&("Recursive", "true")));
            assert!(params.contains(&("IncludeItemTypes", "Movie,Series,Episode")));
            assert!(params.contains(&("Filters", expected_filters)));
            assert!(params.contains(&("SortBy", "SortName")));
            assert!(params.contains(&("SortOrder", "Ascending")));
            assert!(!params.iter().any(|(k, _)| *k == "Fields"));
            assert!(params.contains(&("ImageTypeLimit", "1")));
            assert!(params.contains(&("EnableImageTypes", "Primary,Backdrop,Thumb")));
            assert!(params.contains(&("Limit", "150")));
            assert!(params.contains(&("EnableTotalRecordCount", "false")));
            assert!(!params.iter().any(|(k, _)| *k == "ParentId"));
            let full_url = append_query(&url, &params);
            assert!(!full_url.contains("ParentId="));
        }
    }

    #[test]
    fn resolves_season_playback_request_and_picks_resumable_then_unplayed_then_first() {
        let (show_url, show_params) = build_season_playback_episodes_request(
            "https://jf.local",
            "usr-1",
            "sea-2",
            Some("ser-1"),
        );
        assert_eq!(show_url, "https://jf.local/Shows/ser-1/Episodes");
        assert!(show_params.contains(&("SeasonId", "sea-2")));
        assert!(show_params.contains(&("UserId", "usr-1")));
        assert!(!show_params.iter().any(|(k, _)| *k == "Fields"));
        assert!(show_params.contains(&("EnableUserData", "true")));
        assert!(show_params.contains(&("EnableImages", "false")));
        assert!(show_params.contains(&("EnableTotalRecordCount", "false")));

        let (parent_url, parent_params) =
            build_season_playback_episodes_request("https://jf.local", "usr-1", "sea-2", None);
        assert_eq!(parent_url, "https://jf.local/Users/usr-1/Items");
        assert!(parent_params.contains(&("ParentId", "sea-2")));
        assert!(parent_params.contains(&("IncludeItemTypes", "Episode")));
        assert!(!parent_params.iter().any(|(k, _)| *k == "Fields"));
        assert!(parent_params.contains(&("EnableUserData", "true")));
        assert!(parent_params.contains(&("EnableImages", "false")));
        assert!(parent_params.contains(&("EnableTotalRecordCount", "false")));

        let episodes: RawItemsResponse = decode(
            &json!({
                "Items": [
                    { "Id": "ep-1", "Name": "Ep 1", "Type": "Episode", "UserData": { "Played": true } },
                    { "Id": "ep-2", "Name": "Ep 2", "Type": "Episode", "UserData": { "Played": false } },
                    { "Id": "ep-3", "Name": "Ep 3", "Type": "Episode", "UserData": { "Played": false, "PlaybackPositionTicks": 50000000 } }
                ]
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            pick_season_playback_episode_id(&episodes.items),
            Some("ep-3")
        );

        let unplayed_only: RawItemsResponse = decode(
            &json!({
                "Items": [
                    { "Id": "ep-1", "Name": "Ep 1", "Type": "Episode", "UserData": { "Played": true } },
                    { "Id": "ep-2", "Name": "Ep 2", "Type": "Episode", "UserData": { "Played": false } }
                ]
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            pick_season_playback_episode_id(&unplayed_only.items),
            Some("ep-2")
        );

        let all_played: RawItemsResponse = decode(
            &json!({
                "Items": [
                    { "Id": "ep-1", "Name": "Ep 1", "Type": "Episode", "UserData": { "Played": true } },
                    { "Id": "ep-2", "Name": "Ep 2", "Type": "Episode", "UserData": { "Played": true } }
                ]
            })
            .to_string(),
        )
        .unwrap();
        assert_eq!(
            pick_season_playback_episode_id(&all_played.items),
            Some("ep-1")
        );
        assert_eq!(pick_season_playback_episode_id(&[]), None);
    }

    #[test]
    fn builds_library_scan_and_scheduled_tasks_urls() {
        assert_eq!(
            build_library_scan_url("https://jf.local", None),
            "https://jf.local/Library/Refresh"
        );
        let lib_id = ItemId::parse("lib-movies-1").unwrap();
        assert_eq!(
            build_library_scan_url("https://jf.local", Some(&lib_id)),
            "https://jf.local/Items/lib-movies-1/Refresh?Recursive=true&MetadataRefreshMode=Default&ImageRefreshMode=Default&ReplaceAllMetadata=false&ReplaceAllImages=false"
        );
        assert_eq!(
            build_scheduled_tasks_url("https://jf.local"),
            "https://jf.local/ScheduledTasks"
        );
    }

    #[test]
    fn quick_connect_request_dtos_and_poll_status_mapping() {
        let poll_url = build_quick_connect_poll_url("https://jf.local", "sec+1/2");
        assert_eq!(
            poll_url,
            "https://jf.local/QuickConnect/Connect?secret=sec%2B1%2F2"
        );

        let auth_payload =
            serde_json::to_value(QuickConnectAuthRequest { secret: "sec-1" }).unwrap();
        assert_eq!(auth_payload, json!({ "Secret": "sec-1" }));

        let auth_response: RawAuthResponse = decode(
            &json!({
                "AccessToken": "tok-qc",
                "ServerId": "srv-qc",
                "User": { "Id": "usr-qc", "Name": "Alice", "PrimaryImageTag": "avatar-tag-1" }
            })
            .to_string(),
        )
        .unwrap();
        let session = build_active_session(
            &ServerUrl::parse("https://jf.local").unwrap(),
            auth_response,
            ServerInfo {
                id: "srv-fallback".into(),
                server_name: "Home Jellyfin".into(),
                version: "10.10.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            },
        );
        assert_eq!(session.account_id, "srv-qc:usr-qc");
        assert_eq!(session.server_name, "Home Jellyfin");
        assert_eq!(session.server_id, "srv-qc");
        assert_eq!(session.user_id, "usr-qc");
        assert_eq!(session.username, "Alice");
        assert_eq!(
            session.avatar_url.as_deref(),
            Some(
                "https://jf.local/Users/usr-qc/Images/Primary?maxWidth=240&quality=90&format=webp&tag=avatar-tag-1"
            )
        );
        assert_eq!(session.access_token, "tok-qc");

        let no_avatar_response: RawAuthResponse = decode(
            &json!({
                "AccessToken": "tok-2",
                "User": { "Id": "usr-2", "Name": "Bob", "PrimaryImageTag": "   " }
            })
            .to_string(),
        )
        .unwrap();
        let fallback_session = build_active_session(
            &ServerUrl::parse("https://jf.local").unwrap(),
            no_avatar_response,
            ServerInfo {
                id: "srv-fallback".into(),
                server_name: "Home Jellyfin".into(),
                version: "10.10.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            },
        );
        assert_eq!(fallback_session.account_id, "srv-fallback:usr-2");
        assert_eq!(fallback_session.avatar_url, None);

        assert_eq!(
            parse_quick_connect_poll_response(Ok(json!({
                "Secret": "sec-1",
                "Code": "123456",
                "Authenticated": false
            })
            .to_string())),
            Ok(QuickConnectStatus::Pending)
        );
        assert_eq!(
            parse_quick_connect_poll_response(Ok(json!({
                "Secret": "sec-1",
                "Code": "123456",
                "Authenticated": true
            })
            .to_string())),
            Ok(QuickConnectStatus::Authorized)
        );
        assert_eq!(
            parse_quick_connect_poll_response(Err(ButterfinError::Http {
                status: 404,
                reason: "Not Found".into(),
            })),
            Ok(QuickConnectStatus::Expired)
        );
        assert_eq!(
            parse_quick_connect_poll_response(Err(ButterfinError::Http {
                status: 400,
                reason: "Bad Request".into(),
            })),
            Ok(QuickConnectStatus::Expired)
        );
        assert!(matches!(
            parse_quick_connect_poll_response(Err(ButterfinError::Http {
                status: 500,
                reason: "Server Error".into(),
            })),
            Err(ButterfinError::Http { status: 500, .. })
        ));
        assert!(matches!(
            parse_quick_connect_poll_response(Err(ButterfinError::Network {
                reason: "timeout".into(),
            })),
            Err(ButterfinError::Network { .. })
        ));
        assert!(matches!(
            parse_quick_connect_poll_response(Ok("not-json".into())),
            Err(ButterfinError::Decode { .. })
        ));
    }

    #[test]
    fn quick_connect_authorize_url_encoding_and_response_mapping() {
        assert_eq!(
            build_quick_connect_authorize_url("https://jf.local", "123 456", "u+1/2"),
            "https://jf.local/QuickConnect/Authorize?code=123%20456&userId=u%2B1%2F2"
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Ok("true".into())),
            Ok(QuickConnectAuthorizeOutcome::Authorized)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Ok(String::new())),
            Ok(QuickConnectAuthorizeOutcome::Authorized)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Ok("   ".into())),
            Ok(QuickConnectAuthorizeOutcome::Authorized)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Ok("false".into())),
            Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Http {
                status: 400,
                reason: "Bad Request".into(),
            })),
            Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Http {
                status: 404,
                reason: "Not Found".into(),
            })),
            Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode)
        );
        assert_eq!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Http {
                status: 403,
                reason: "Quick Connect is disabled".into(),
            })),
            Ok(QuickConnectAuthorizeOutcome::DisabledOnServer)
        );
        assert!(matches!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Auth {
                reason: "authentication failed (HTTP 401)".into(),
            })),
            Err(ButterfinError::Auth { .. })
        ));
        assert!(matches!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Http {
                status: 500,
                reason: "Server Error".into(),
            })),
            Err(ButterfinError::Http { status: 500, .. })
        ));
        assert!(matches!(
            parse_quick_connect_authorize_response(Err(ButterfinError::Network {
                reason: "timeout".into(),
            })),
            Err(ButterfinError::Network { .. })
        ));
        assert!(matches!(
            parse_quick_connect_authorize_response(Ok("not-bool".into())),
            Err(ButterfinError::Decode { .. })
        ));
    }

    #[tokio::test]
    async fn idle_backdrops_uses_favorites_directly_when_meeting_minimum_pool() {
        let requests = std::sync::Mutex::new(Vec::<(String, Vec<(&'static str, String)>)>::new());
        let fav_items: Vec<serde_json::Value> = (1..=13)
            .map(|idx| {
                let mut item = json!({
                    "Id": format!("fav-{idx}"),
                    "Name": format!("Favorite {idx}"),
                    "Type": "Movie",
                    "ProductionYear": 2000 + idx,
                    "BackdropImageTags": if idx == 13 { json!([]) } else { json!([format!("bd-{idx}")]) },
                });
                if idx == 1 {
                    item["ImageTags"] = json!({ "Logo": "logo-1" });
                }
                item
            })
            .collect();
        let fav_body = json!({ "Items": fav_items }).to_string();

        let items = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            30,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |url, params| {
                requests.lock().unwrap().push((url, params));
                let body = fav_body.clone();
                async move { Ok(body) }
            },
        )
        .await
        .unwrap();

        let recorded = requests.lock().unwrap();
        assert_eq!(recorded.len(), 1);
        assert_eq!(recorded[0].0, "https://jf.local/Users/usr-1/Items");
        assert!(recorded[0].1.contains(&("Recursive", "true".into())));
        assert!(
            recorded[0]
                .1
                .contains(&("IncludeItemTypes", "Movie,Series".into()))
        );
        assert!(recorded[0].1.contains(&("Filters", "IsFavorite".into())));
        assert!(recorded[0].1.contains(&("SortBy", "Random".into())));
        assert!(recorded[0].1.contains(&("ImageTypes", "Backdrop".into())));
        assert!(
            recorded[0]
                .1
                .contains(&("EnableImageTypes", "Backdrop,Logo".into()))
        );
        assert!(recorded[0].1.contains(&("ImageTypeLimit", "1".into())));
        assert!(
            recorded[0]
                .1
                .contains(&("EnableTotalRecordCount", "false".into()))
        );
        assert!(recorded[0].1.contains(&("EnableUserData", "false".into())));
        assert!(recorded[0].1.contains(&("Limit", "30".into())));

        assert_eq!(items.len(), 12);
        assert_eq!(items[0].id, "fav-1");
        assert_eq!(
            items[0].logo_url.as_deref(),
            Some(
                "https://jf.local/Items/fav-1/Images/Logo?maxWidth=600&quality=90&format=webp&tag=logo-1"
            )
        );
        assert_eq!(items[1].logo_url, None);
    }

    #[tokio::test]
    async fn idle_backdrops_backfills_from_library_deduplicates_filters_and_clamps_limit() {
        let requests = std::sync::Mutex::new(Vec::<(String, Vec<(&'static str, String)>)>::new());
        let fav_body = json!({
            "Items": [
                {
                    "Id": "fav-1",
                    "Name": "Favorite One",
                    "Type": "Movie",
                    "ProductionYear": 2021,
                    "BackdropImageTags": ["bd-f1"],
                    "ImageTags": { "Logo": "logo-f1" }
                },
                {
                    "Id": "fav-no-bd",
                    "Name": "No Backdrop Fav",
                    "Type": "Movie",
                    "BackdropImageTags": []
                },
                {
                    "Id": "fav-2",
                    "Name": "Favorite Two",
                    "Type": "Series",
                    "ProductionYear": 2022,
                    "BackdropImageTags": ["bd-f2"]
                }
            ]
        })
        .to_string();
        let all_body = json!({
            "Items": [
                {
                    "Id": "fav-1",
                    "Name": "Duplicate Fav One",
                    "Type": "Movie",
                    "BackdropImageTags": ["bd-dup"]
                },
                {
                    "Id": "gen-1",
                    "Name": "General One",
                    "Type": "Movie",
                    "ProductionYear": 2019,
                    "BackdropImageTags": ["bd-g1"]
                },
                {
                    "Id": "gen-no-bd",
                    "Name": "No Backdrop Gen",
                    "Type": "Series",
                    "BackdropImageTags": []
                },
                {
                    "Id": "gen-2",
                    "Name": "General Two",
                    "Type": "Series",
                    "ProductionYear": 2020,
                    "BackdropImageTags": ["bd-g2"],
                    "ImageTags": { "Logo": "logo-g2" }
                }
            ]
        })
        .to_string();

        let items = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            100,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |url, params| {
                let is_fav = params
                    .iter()
                    .any(|(k, v)| *k == "Filters" && v == "IsFavorite");
                requests.lock().unwrap().push((url, params));
                let body = if is_fav {
                    fav_body.clone()
                } else {
                    all_body.clone()
                };
                async move { Ok(body) }
            },
        )
        .await
        .unwrap();

        let recorded = requests.lock().unwrap();
        assert_eq!(recorded.len(), 2);
        assert!(recorded[0].1.contains(&("Filters", "IsFavorite".into())));
        assert!(recorded[0].1.contains(&("Limit", "50".into())));
        assert!(!recorded[1].1.iter().any(|(k, _)| *k == "Filters"));
        assert!(recorded[1].1.contains(&("Limit", "50".into())));

        let ids: Vec<&str> = items.iter().map(|i| i.id.as_str()).collect();
        assert_eq!(ids, vec!["fav-1", "fav-2", "gen-1", "gen-2"]);
        assert!(items[0].logo_url.is_some());
        assert!(items[1].logo_url.is_none());
        assert!(items[2].logo_url.is_none());
        assert!(items[3].logo_url.is_some());
    }

    #[tokio::test]
    async fn idle_backdrops_returns_without_backfill_when_limit_below_min_pool_and_degrades_on_backfill_errors()
     {
        let small_limit_calls = std::sync::atomic::AtomicUsize::new(0);
        let five_favs = json!({
            "Items": (1..=5).map(|idx| json!({
                "Id": format!("fav-{idx}"),
                "Name": format!("Fav {idx}"),
                "Type": "Movie",
                "BackdropImageTags": [format!("bd-{idx}")]
            })).collect::<Vec<_>>()
        })
        .to_string();
        let small_items = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            5,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |_, _| {
                small_limit_calls.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
                let body = five_favs.clone();
                async move { Ok(body) }
            },
        )
        .await
        .unwrap();
        assert_eq!(
            small_limit_calls.load(std::sync::atomic::Ordering::Relaxed),
            1
        );
        assert_eq!(small_items.len(), 5);

        let two_favs = json!({
            "Items": [
                { "Id": "fav-1", "Name": "Fav 1", "Type": "Movie", "BackdropImageTags": ["bd-1"] },
                { "Id": "fav-2", "Name": "Fav 2", "Type": "Series", "BackdropImageTags": ["bd-2"] }
            ]
        })
        .to_string();
        let degraded_fetch = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            30,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |_, params| {
                let is_fav = params
                    .iter()
                    .any(|(k, v)| *k == "Filters" && v == "IsFavorite");
                let body = two_favs.clone();
                async move {
                    if is_fav {
                        Ok(body)
                    } else {
                        Err(ButterfinError::Network {
                            reason: "backfill offline".into(),
                        })
                    }
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(degraded_fetch.len(), 2);

        let degraded_decode = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            30,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |_, params| {
                let is_fav = params
                    .iter()
                    .any(|(k, v)| *k == "Filters" && v == "IsFavorite");
                let body = two_favs.clone();
                async move {
                    if is_fav {
                        Ok(body)
                    } else {
                        Ok("not-valid-json".into())
                    }
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(degraded_decode.len(), 2);

        let empty_favs = json!({ "Items": [] }).to_string();
        let propagated_err = execute_idle_backdrops(
            "https://jf.local",
            "usr-1",
            30,
            crate::domain::DisplayProfile::Tv.image_widths(),
            |_, params| {
                let is_fav = params
                    .iter()
                    .any(|(k, v)| *k == "Filters" && v == "IsFavorite");
                let body = empty_favs.clone();
                async move {
                    if is_fav {
                        Ok(body)
                    } else {
                        Err(ButterfinError::Network {
                            reason: "backfill offline".into(),
                        })
                    }
                }
            },
        )
        .await;
        assert!(matches!(
            propagated_err,
            Err(ButterfinError::Network { .. })
        ));
    }

    #[test]
    fn builds_collection_and_genre_requests() {
        let (col_url, col_params) =
            build_collection_items_request("https://jf.local", "usr-1", "col-42");
        assert_eq!(col_url, "https://jf.local/Users/usr-1/Items");
        assert_eq!(
            col_params,
            [
                ("ParentId", "col-42"),
                ("SortBy", "PremiereDate,SortName"),
                ("SortOrder", "Ascending"),
                ("ImageTypeLimit", "1"),
                ("EnableImageTypes", "Primary"),
                ("Limit", COLLECTION_ITEMS_LIMIT),
                ("EnableTotalRecordCount", "false"),
            ]
        );
        assert!(!col_params.iter().any(|(k, _)| *k == "Fields"));

        let genre_query = GenreQuery::new("Sci-Fi", 80).unwrap();
        let (genre_url, genre_params) =
            build_genre_items_request("https://jf.local", "usr-1", &genre_query);
        assert_eq!(genre_url, "https://jf.local/Users/usr-1/Items");
        assert!(genre_params.contains(&("Recursive", "true".into())));
        assert!(genre_params.contains(&("IncludeItemTypes", "Movie,Series".into())));
        assert!(genre_params.contains(&("Genres", "Sci-Fi".into())));
        assert!(genre_params.contains(&("SortBy", "CommunityRating,SortName".into())));
        assert!(genre_params.contains(&("SortOrder", "Descending".into())));
        assert!(genre_params.contains(&("EnableImageTypes", "Primary".into())));
        assert!(genre_params.contains(&("Limit", "80".into())));
        assert!(genre_params.contains(&("EnableTotalRecordCount", "false".into())));
        assert!(!genre_params.iter().any(|(k, _)| *k == "ParentId"));
        assert!(!genre_params.iter().any(|(k, _)| *k == "Fields"));
    }

    #[test]
    fn builds_library_filters_request_for_collections_and_standard_libraries() {
        let (col_url, col_params) = build_library_filters_request(
            "https://jf.local",
            "usr-1",
            "lib-collections",
            LibraryKind::Collections,
        );
        assert_eq!(col_url, "https://jf.local/Items/Filters");
        assert_eq!(
            col_params,
            [
                ("UserId", "usr-1"),
                ("ParentId", "lib-collections"),
                ("IncludeItemTypes", "BoxSet"),
            ]
        );

        for kind in [
            LibraryKind::Movies,
            LibraryKind::TvShows,
            LibraryKind::Other,
        ] {
            let (url, params) =
                build_library_filters_request("https://jf.local", "usr-1", "lib-video", kind);
            assert_eq!(url, "https://jf.local/Items/Filters");
            assert_eq!(
                params,
                [
                    ("UserId", "usr-1"),
                    ("ParentId", "lib-video"),
                    ("IncludeItemTypes", "Movie,Series"),
                ]
            );
        }
    }

    #[test]
    fn home_partitions_boxsets_into_libraries_without_latest_rails() {
        let views = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    { "Id": "lib-movies", "Name": "Movies", "CollectionType": "movies" },
                    { "Id": "lib-shows", "Name": "TV Shows", "CollectionType": "tvshows" },
                    { "Id": "lib-collections", "Name": "Collections", "CollectionType": "boxsets" },
                    { "Id": "lib-music", "Name": "Music", "CollectionType": "music" }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let (libraries, latest_libraries) = partition_home_libraries(views);
        assert_eq!(
            libraries,
            vec![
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
            ]
        );
        let latest_ids: Vec<&str> = latest_libraries.iter().map(|l| l.id.as_str()).collect();
        assert_eq!(latest_ids, vec!["lib-movies", "lib-shows"]);
    }

    #[test]
    fn detail_discovery_endpoints_decode_and_degrade_non_fatally() {
        use crate::domain::{CardClickAction, DisplayProfile, MediaKind};

        let widths = DisplayProfile::Tv.image_widths();

        let (similar_url, similar_query) =
            build_similar_items_request("https://jf.local", "usr-1", "mov-1");
        assert_eq!(similar_url, "https://jf.local/Items/mov-1/Similar");
        assert_eq!(
            similar_query,
            [
                ("UserId", "usr-1"),
                ("Limit", "12"),
                ("ImageTypeLimit", "1"),
                ("EnableImageTypes", "Primary"),
                ("EnableTotalRecordCount", "false"),
            ]
        );
        assert!(!similar_query.iter().any(|(k, _)| *k == "Fields"));

        let similar_body = json!({
            "Items": [
                {
                    "Id": "mov-2",
                    "Name": "Interstellar",
                    "Type": "Movie",
                    "ProductionYear": 2014,
                    "ImageTags": { "Primary": "p2" }
                }
            ],
            "TotalRecordCount": 1
        })
        .to_string();
        let similar = parse_similar_items_response("https://jf.local", widths, Ok(similar_body));
        assert_eq!(similar.len(), 1);
        assert_eq!(similar[0].id, "mov-2");
        assert_eq!(similar[0].kind, MediaKind::Movie);
        assert_eq!(similar[0].aspect, CardAspect::Poster);
        assert!(
            parse_similar_items_response("https://jf.local", widths, Ok("not-json".into()))
                .is_empty()
        );
        assert!(
            parse_similar_items_response(
                "https://jf.local",
                widths,
                Err(ButterfinError::Http {
                    status: 500,
                    reason: "Internal Server Error".into(),
                }),
            )
            .is_empty()
        );

        let (extras_url, extras_query) =
            build_special_features_request("https://jf.local", "usr-1", "mov-1");
        assert_eq!(
            extras_url,
            "https://jf.local/Users/usr-1/Items/mov-1/SpecialFeatures"
        );
        assert_eq!(
            extras_query,
            [
                ("ImageTypeLimit", "1"),
                ("EnableImageTypes", "Primary,Backdrop,Thumb"),
            ]
        );
        assert!(!extras_query.iter().any(|(k, _)| *k == "Fields"));

        let extras_body = json!([
            {
                "Id": "ext-1",
                "Name": "Behind the Scenes",
                "Type": "Video",
                "ImageTags": { "Primary": "p-ext" }
            }
        ])
        .to_string();
        let extras = parse_special_features_response("https://jf.local", widths, Ok(extras_body));
        assert_eq!(extras.len(), 1);
        assert_eq!(extras[0].id, "ext-1");
        assert_eq!(extras[0].title, "Behind the Scenes");
        assert_eq!(extras[0].aspect, CardAspect::Backdrop);
        assert_eq!(extras[0].click_action, CardClickAction::Play);
        assert!(
            parse_special_features_response("https://jf.local", widths, Ok("[]".into())).is_empty()
        );
        assert!(
            parse_special_features_response("https://jf.local", widths, Ok("invalid".into()))
                .is_empty()
        );
        assert!(
            parse_special_features_response(
                "https://jf.local",
                widths,
                Err(ButterfinError::Network {
                    reason: "timeout".into(),
                }),
            )
            .is_empty()
        );

        assert_eq!(
            build_local_trailers_url("https://jf.local", "usr-1", "mov-1"),
            "https://jf.local/Users/usr-1/Items/mov-1/LocalTrailers"
        );
        let trailers_body = json!([
            { "Id": "   ", "Name": "Empty" },
            { "Id": " trl-1 ", "Name": "Official Trailer" },
            { "Id": "trl-2", "Name": "Teaser" }
        ])
        .to_string();
        assert_eq!(
            parse_local_trailers_response(Ok(trailers_body)).as_deref(),
            Some("trl-1")
        );
        assert_eq!(parse_local_trailers_response(Ok("[]".into())), None);
        assert_eq!(parse_local_trailers_response(Ok("not-json".into())), None);
        assert_eq!(
            parse_local_trailers_response(Err(ButterfinError::Http {
                status: 404,
                reason: "Not Found".into(),
            })),
            None
        );
    }

    #[test]
    fn builds_sessions_logout_request_with_auth_header() {
        let identity = DeviceIdentity::new("dev-1".into(), "Shield TV".into());
        let endpoints =
            ServerEndpoints::from_single(ServerUrl::parse("https://jf.local/media/").unwrap());
        let session = ActiveSession {
            account_id: ActiveSession::account_id_for("srv-1", "usr-1"),
            server_url: endpoints.active_url,
            local_url: endpoints.local_url,
            remote_url: endpoints.remote_url,
            active_endpoint_kind: endpoints.active_kind,
            server_name: "Home".into(),
            server_id: "srv-1".into(),
            user_id: "usr-1".into(),
            username: "Alice".into(),
            avatar_url: None,
            access_token: "tok-logout-123".into(),
            has_pin: false,
        };

        let (url, auth) = build_logout_request(&session, &identity);
        assert_eq!(url, "https://jf.local/media/Sessions/Logout");
        assert!(auth.starts_with(
            "MediaBrowser Client=\"Butterfin\", Device=\"Shield TV\", DeviceId=\"dev-1\""
        ));
        assert!(auth.ends_with(", Token=\"tok-logout-123\""));
    }

    #[test]
    fn builds_lightweight_recently_played_episodes_request() {
        let (url, query) = build_recently_played_episodes_request("https://jf.local", "usr-1");
        assert_eq!(url, "https://jf.local/Users/usr-1/Items");
        assert_eq!(
            query,
            [
                ("Recursive", "true"),
                ("IncludeItemTypes", "Episode"),
                ("Filters", "IsPlayed"),
                ("SortBy", "DatePlayed"),
                ("SortOrder", "Descending"),
                ("Limit", "60"),
                ("EnableImages", "false"),
                ("EnableTotalRecordCount", "false"),
            ]
        );
        assert!(!query.iter().any(|(k, _)| *k == "Fields"));
    }

    #[test]
    fn continue_watching_interleaves_chronologically_deduplicates_and_tags_next_up() {
        use crate::domain::DisplayProfile;

        let widths = DisplayProfile::Tv.image_widths();
        let resume_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "mov-old",
                        "Name": "Arrival",
                        "Type": "Movie",
                        "RunTimeTicks": 60_000_000_000_u64,
                        "ImageTags": { "Backdrop": "b-mov" },
                        "UserData": {
                            "PlaybackPositionTicks": 30_000_000_000_u64,
                            "LastPlayedDate": "2026-04-10T10:00:00Z"
                        }
                    },
                    {
                        "Id": "ep-andor-older-resume",
                        "Name": "Narkina 5",
                        "Type": "Episode",
                        "SeriesId": "ser-andor",
                        "SeriesName": "Andor",
                        "ParentIndexNumber": 1,
                        "IndexNumber": 8,
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 12_000_000_000_u64,
                            "LastPlayedDate": "2026-04-10T09:00:00Z"
                        }
                    },
                    {
                        "Id": "ep-andor-resume",
                        "Name": "One Way Out",
                        "Type": "Episode",
                        "SeriesId": "ser-andor",
                        "SeriesName": "Andor",
                        "ParentIndexNumber": 1,
                        "IndexNumber": 10,
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 15_000_000_000_u64,
                            "LastPlayedDate": "2026-04-10T12:00:00.5Z"
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let next_up_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "ep-andor-next",
                        "Name": "Daughter of Ferrix",
                        "Type": "Episode",
                        "SeriesId": "ser-andor",
                        "SeriesName": "Andor",
                        "ParentIndexNumber": 1,
                        "IndexNumber": 11,
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": { "Played": false }
                    },
                    {
                        "Id": "ep-sev-next",
                        "Name": "Hello, Ms. Cobel",
                        "Type": "Episode",
                        "SeriesId": "ser-sev",
                        "SeriesName": "Severance",
                        "ParentIndexNumber": 2,
                        "IndexNumber": 1,
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": { "Played": false }
                    },
                    {
                        "Id": "ep-silo-next",
                        "Name": "The Engineer",
                        "Type": "Episode",
                        "SeriesId": "ser-silo",
                        "SeriesName": "Silo",
                        "ParentIndexNumber": 2,
                        "IndexNumber": 2,
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": { "Played": false }
                    },
                    {
                        "Id": "mov-old",
                        "Name": "Arrival",
                        "Type": "Movie",
                        "UserData": { "Played": false }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let played_episodes = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "ep-sev-s1e9",
                        "Name": "The We We Are",
                        "Type": "Episode",
                        "SeriesId": "ser-sev",
                        "UserData": {
                            "Played": true,
                            "LastPlayedDate": "2026-04-10T11:30:00.0000000Z"
                        }
                    },
                    {
                        "Id": "ep-sev-s1e8",
                        "Name": "What's for Dinner?",
                        "Type": "Episode",
                        "SeriesId": "ser-sev",
                        "UserData": {
                            "Played": true,
                            "LastPlayedDate": "2026-04-09T20:00:00Z"
                        }
                    },
                    {
                        "Id": "ep-silo-s2e1",
                        "Name": "The Engineer Prev",
                        "Type": "Episode",
                        "SeriesId": "ser-silo",
                        "UserData": {
                            "Played": true,
                            "LastPlayedDate": "2026-04-10T12:00:00Z"
                        }
                    },
                    {
                        "Id": "ep-andor-s1e9",
                        "Name": "Nobody's Listening!",
                        "Type": "Episode",
                        "SeriesId": "ser-andor",
                        "UserData": {
                            "Played": true,
                            "LastPlayedDate": "2026-04-10T15:00:00Z"
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let cards = merge_continue_watching_items(
            "https://jf.local",
            resume_items,
            next_up_items,
            played_episodes,
            widths,
        );

        let ids: Vec<&str> = cards.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(
            ids,
            vec!["ep-andor-resume", "ep-silo-next", "ep-sev-next", "mov-old"]
        );

        assert_eq!(
            cards[0].badge,
            Some(CardBadge::RemainingMinutes { minutes: 25 })
        );
        assert_eq!(cards[0].progress_fraction, Some(0.5));

        assert_eq!(cards[1].badge, Some(CardBadge::NextUp));
        assert_eq!(cards[1].progress_fraction, None);

        assert_eq!(cards[2].badge, Some(CardBadge::NextUp));
        assert_eq!(cards[2].progress_fraction, None);

        assert_eq!(
            cards[3].badge,
            Some(CardBadge::RemainingMinutes { minutes: 50 })
        );
        assert_eq!(cards[3].progress_fraction, Some(0.5));
    }

    #[test]
    fn continue_watching_falls_back_to_server_order_when_timestamps_missing_or_equal() {
        use crate::domain::DisplayProfile;

        let widths = DisplayProfile::Tv.image_widths();
        let resume_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "res-1",
                        "Name": "Dune",
                        "Type": "Movie",
                        "RunTimeTicks": 60_000_000_000_u64,
                        "UserData": { "PlaybackPositionTicks": 12_000_000_000_u64 }
                    },
                    {
                        "Id": "res-2",
                        "Name": "Contact",
                        "Type": "Movie",
                        "RunTimeTicks": 60_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 12_000_000_000_u64,
                            "LastPlayedDate": "2026-04-10T10:00:00Z"
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let next_up_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "next-1",
                        "Name": "Ep 1",
                        "Type": "Episode",
                        "SeriesId": "ser-1",
                        "SeriesName": "Show A",
                        "UserData": { "LastPlayedDate": "2026-04-10T10:00:00.000Z" }
                    },
                    {
                        "Id": "next-2",
                        "Name": "Ep 2",
                        "Type": "Episode",
                        "SeriesId": "ser-2",
                        "SeriesName": "Show B",
                        "UserData": {}
                    },
                    {
                        "Id": "next-3",
                        "Name": "Ep 3",
                        "Type": "Episode",
                        "SeriesId": "ser-3",
                        "SeriesName": "Show C"
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let cards = merge_continue_watching_items(
            "https://jf.local",
            resume_items,
            next_up_items,
            Vec::new(),
            widths,
        );

        let ids: Vec<&str> = cards.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(ids, vec!["res-2", "next-1", "res-1", "next-2", "next-3"]);
    }

    #[test]
    fn continue_watching_parses_timezone_offsets_rejects_malformed_dates_and_clears_next_up_resume()
    {
        use crate::domain::DisplayProfile;

        assert_eq!(
            UtcTimestamp::parse("2026-04-10T10:00:00+00:00"),
            UtcTimestamp::parse("2026-04-10T10:00:00Z")
        );
        assert_eq!(
            UtcTimestamp::parse("2026-04-10T12:00:00+02:00"),
            UtcTimestamp::parse("2026-04-10T10:00:00.0000000Z")
        );
        assert!(
            UtcTimestamp::parse("2026-04-10T06:00:00-05:00").unwrap()
                > UtcTimestamp::parse("2026-04-10T12:00:00+02:00").unwrap()
        );
        assert_eq!(
            UtcTimestamp::parse("2026-04-10T06:30:00-0430"),
            UtcTimestamp::parse("2026-04-10T11:00:00Z")
        );
        assert_eq!(UtcTimestamp::parse("zzz-not-a-timestamp"), None);
        assert_eq!(UtcTimestamp::parse("2026-02-29T10:00:00Z"), None);
        assert_eq!(UtcTimestamp::parse("2026-04-10T10:00:00"), None);
        assert_eq!(UtcTimestamp::parse("2026-04-10T10:00:00.Z"), None);
        assert_eq!(UtcTimestamp::parse("2026-04-10T24:00:00Z"), None);
        assert_eq!(UtcTimestamp::parse("2026-04-10T10:00:00+25:00"), None);

        let widths = DisplayProfile::Tv.image_widths();
        let resume_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "mov-garbage",
                        "Name": "Garbage Date",
                        "Type": "Movie",
                        "RunTimeTicks": 60_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 10_000_000_000_u64,
                            "LastPlayedDate": "zzz-garbage"
                        }
                    },
                    {
                        "Id": "mov-plus-two",
                        "Name": "Berlin Watch",
                        "Type": "Movie",
                        "RunTimeTicks": 60_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 10_000_000_000_u64,
                            "LastPlayedDate": "2026-04-10T12:00:00+02:00"
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let next_up_items = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "ep-minus-five",
                        "Name": "New York Watch",
                        "Type": "Episode",
                        "SeriesId": "ser-ny",
                        "SeriesName": "NY Show",
                        "RunTimeTicks": 30_000_000_000_u64,
                        "UserData": {
                            "PlaybackPositionTicks": 15_000_000_000_u64,
                            "Played": false
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let played_episodes = decode::<RawItemsResponse>(
            &json!({
                "Items": [
                    {
                        "Id": "ep-ny-prev",
                        "Name": "Prev",
                        "Type": "Episode",
                        "SeriesId": "ser-ny",
                        "UserData": {
                            "Played": true,
                            "LastPlayedDate": "2026-04-10T06:00:00-05:00"
                        }
                    }
                ]
            })
            .to_string(),
        )
        .unwrap()
        .items;

        let cards = merge_continue_watching_items(
            "https://jf.local",
            resume_items,
            next_up_items,
            played_episodes,
            widths,
        );
        let ids: Vec<&str> = cards.iter().map(|c| c.id.as_str()).collect();
        assert_eq!(ids, vec!["ep-minus-five", "mov-plus-two", "mov-garbage"]);
        assert_eq!(cards[0].badge, Some(CardBadge::NextUp));
        assert_eq!(cards[0].progress_fraction, None);
        assert!(!cards[0].can_resume);

        let fallback_played = parse_optional_items_response(Err(ButterfinError::Network {
            reason: "timeout".into(),
        }));
        assert!(fallback_played.is_empty());
        let fallback_cards = merge_continue_watching_items(
            "https://jf.local",
            Vec::new(),
            decode::<RawItemsResponse>(
                &json!({
                    "Items": [
                        {
                            "Id": "ep-fallback",
                            "Name": "Fallback",
                            "Type": "Episode",
                            "SeriesId": "ser-fb",
                            "SeriesName": "Fallback Show"
                        }
                    ]
                })
                .to_string(),
            )
            .unwrap()
            .items,
            fallback_played,
            widths,
        );
        assert_eq!(fallback_cards.len(), 1);
        assert_eq!(fallback_cards[0].id, "ep-fallback");
        assert_eq!(fallback_cards[0].badge, Some(CardBadge::NextUp));
        assert!(!fallback_cards[0].can_resume);
    }

    #[test]
    fn home_requests_keep_overview_and_backdrops_drop_unused_aspect_ratio_and_skip_counts() {
        assert_eq!(OVERVIEW_FIELD, "Overview");

        let (resume_url, resume_query) = build_home_resume_request("https://jf.local", "usr-1");
        assert_eq!(resume_url, "https://jf.local/Users/usr-1/Items/Resume");
        assert!(resume_query.contains(&("Fields", OVERVIEW_FIELD)));
        assert!(resume_query.contains(&("EnableImageTypes", "Primary,Backdrop,Thumb")));
        assert!(resume_query.contains(&("EnableTotalRecordCount", "false")));

        let (next_up_url, next_up_query) = build_home_next_up_request("https://jf.local", "usr-1");
        assert_eq!(next_up_url, "https://jf.local/Shows/NextUp");
        assert!(next_up_query.contains(&("Fields", OVERVIEW_FIELD)));
        assert!(next_up_query.contains(&("EnableImageTypes", "Primary,Backdrop,Thumb")));
        assert!(next_up_query.contains(&("EnableTotalRecordCount", "false")));

        let (latest_url, latest_query) =
            build_home_latest_request("https://jf.local", "usr-1", "lib-1");
        assert_eq!(latest_url, "https://jf.local/Users/usr-1/Items/Latest");
        assert!(latest_query.contains(&("Fields", OVERVIEW_FIELD)));
        assert!(latest_query.contains(&("EnableImageTypes", "Primary,Backdrop,Thumb")));
    }

    #[tokio::test]
    async fn execute_resolve_season_episode_fetches_lightweight_list_then_single_target_item() {
        use std::sync::Mutex;

        let season: RawBaseItem = decode(
            &json!({
                "Id": "sea-2",
                "Name": "Season 2",
                "Type": "Season",
                "SeriesId": "ser-1"
            })
            .to_string(),
        )
        .unwrap();

        let fetched_episode_ids = Mutex::new(Vec::<String>::new());
        let resolved = execute_resolve_season_episode(
            "https://jf.local",
            "usr-1",
            &season,
            |url, params| async move {
                assert_eq!(url, "https://jf.local/Shows/ser-1/Episodes");
                assert!(!params.iter().any(|(k, _)| *k == "Fields"));
                assert!(params.contains(&("EnableUserData", "true".into())));
                assert!(params.contains(&("EnableImages", "false".into())));
                assert!(params.contains(&("EnableTotalRecordCount", "false".into())));
                Ok(json!({
                    "Items": [
                        { "Id": "ep-1", "Name": "Ep 1", "Type": "Episode", "UserData": { "Played": true } },
                        { "Id": "ep-2", "Name": "Ep 2", "Type": "Episode", "UserData": { "Played": false } },
                        { "Id": "ep-3", "Name": "Ep 3", "Type": "Episode", "UserData": { "Played": false, "PlaybackPositionTicks": 1200 } }
                    ]
                })
                .to_string())
            },
            |episode_id| {
                fetched_episode_ids.lock().unwrap().push(episode_id.clone());
                async move {
                    decode(
                        &json!({
                            "Id": episode_id,
                            "Name": "Ep 3 Full",
                            "Type": "Episode",
                            "Chapters": [{ "StartPositionTicks": 0, "Name": "Intro" }]
                        })
                        .to_string(),
                    )
                }
            },
            |_| async {
                Err(ButterfinError::Decode {
                    reason: "unexpected fallback".into(),
                })
            },
        )
        .await
        .unwrap();

        assert_eq!(resolved.id, "ep-3");
        assert_eq!(resolved.chapters.len(), 1);
        assert_eq!(*fetched_episode_ids.lock().unwrap(), vec!["ep-3"]);

        let fallback_series_ids = Mutex::new(Vec::<String>::new());
        let fallback = execute_resolve_season_episode(
            "https://jf.local",
            "usr-1",
            &season,
            |_, _| async { Ok(json!({ "Items": [] }).to_string()) },
            |_| async {
                Err(ButterfinError::Decode {
                    reason: "unexpected single item fetch".into(),
                })
            },
            |series_id| {
                fallback_series_ids.lock().unwrap().push(series_id);
                async {
                    decode(
                        &json!({
                            "Id": "ep-fallback",
                            "Name": "Fallback",
                            "Type": "Episode"
                        })
                        .to_string(),
                    )
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(fallback.id, "ep-fallback");
        assert_eq!(*fallback_series_ids.lock().unwrap(), vec!["ser-1"]);

        let orphan_season: RawBaseItem = decode(
            &json!({
                "Id": "sea-orphan",
                "Name": "Orphan Season",
                "Type": "Season"
            })
            .to_string(),
        )
        .unwrap();
        let err = execute_resolve_season_episode(
            "https://jf.local",
            "usr-1",
            &orphan_season,
            |_, _| async { Ok(json!({ "Items": [] }).to_string()) },
            |_| async {
                Err(ButterfinError::Decode {
                    reason: "unexpected".into(),
                })
            },
            |_| async {
                Err(ButterfinError::Decode {
                    reason: "unexpected".into(),
                })
            },
        )
        .await;
        assert!(matches!(err, Err(ButterfinError::Decode { .. })));
    }

    #[tokio::test]
    async fn fetch_user_profile_deduplicates_concurrent_calls_isolates_keys_and_expires() {
        use std::sync::Arc;
        use std::sync::atomic::{AtomicUsize, Ordering as AtomicOrdering};

        let cache = Arc::new(std::sync::Mutex::new(UserProfileCacheState::default()));
        let calls = Arc::new(AtomicUsize::new(0));
        let payload_jpn = json!({
            "Id": "usr-1",
            "Policy": { "IsAdministrator": true },
            "Configuration": {
                "PlayDefaultAudioTrack": false,
                "AudioLanguagePreference": "jpn",
                "SubtitleLanguagePreference": "eng",
                "SubtitleMode": "Smart",
                "RememberAudioSelections": false,
                "RememberSubtitleSelections": true
            }
        })
        .to_string();
        let payload_fra = json!({
            "Id": "usr-1",
            "Policy": { "IsAdministrator": true },
            "Configuration": {
                "PlayDefaultAudioTrack": false,
                "AudioLanguagePreference": "fra",
                "SubtitleLanguagePreference": "eng",
                "SubtitleMode": "Smart",
                "RememberAudioSelections": false,
                "RememberSubtitleSelections": true
            }
        })
        .to_string();

        let (first, second) = tokio::join!(
            fetch_user_profile_with(
                &cache,
                "https://jf.local",
                "usr-1",
                "auth-a",
                Duration::from_secs(2),
                |_| {
                    let calls = Arc::clone(&calls);
                    let payload = payload_jpn.clone();
                    async move {
                        calls.fetch_add(1, AtomicOrdering::SeqCst);
                        tokio::time::sleep(Duration::from_millis(15)).await;
                        Ok(payload)
                    }
                }
            ),
            fetch_user_profile_with(
                &cache,
                "https://jf.local",
                "usr-1",
                "auth-a",
                Duration::from_secs(2),
                |_| {
                    let calls = Arc::clone(&calls);
                    let payload = payload_jpn.clone();
                    async move {
                        calls.fetch_add(1, AtomicOrdering::SeqCst);
                        Ok(payload)
                    }
                }
            ),
        );

        let first = first.unwrap();
        let second = second.unwrap();
        assert_eq!(first, second);
        assert!(first.is_administrator);
        assert_eq!(
            first.language_preferences.audio_language.as_deref(),
            Some("jpn")
        );
        assert_eq!(calls.load(AtomicOrdering::SeqCst), 1);

        let other_token = fetch_user_profile_with(
            &cache,
            "https://jf.local",
            "usr-1",
            "auth-b",
            Duration::from_secs(2),
            |_| {
                let calls = Arc::clone(&calls);
                let payload = payload_jpn.clone();
                async move {
                    calls.fetch_add(1, AtomicOrdering::SeqCst);
                    Ok(payload)
                }
            },
        )
        .await
        .unwrap();
        assert!(other_token.is_administrator);
        assert_eq!(calls.load(AtomicOrdering::SeqCst), 2);

        let expired = fetch_user_profile_with(
            &cache,
            "https://jf.local",
            "usr-1",
            "auth-b",
            Duration::ZERO,
            |_| {
                let calls = Arc::clone(&calls);
                let payload = payload_jpn.clone();
                async move {
                    calls.fetch_add(1, AtomicOrdering::SeqCst);
                    Ok(payload)
                }
            },
        )
        .await
        .unwrap();
        assert!(expired.is_administrator);
        assert_eq!(calls.load(AtomicOrdering::SeqCst), 3);

        invalidate_user_profile_cache(&cache).unwrap();

        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        let in_flight_cache = Arc::clone(&cache);
        let in_flight_calls = Arc::clone(&calls);
        let stale_payload = payload_jpn.clone();
        let stale_fetch = tokio::spawn(async move {
            fetch_user_profile_with(
                &in_flight_cache,
                "https://jf.local",
                "usr-1",
                "auth-a",
                Duration::from_secs(2),
                |_| async move {
                    in_flight_calls.fetch_add(1, AtomicOrdering::SeqCst);
                    started_tx.send(()).unwrap();
                    release_rx.await.unwrap();
                    Ok(stale_payload)
                },
            )
            .await
        });

        started_rx.await.unwrap();

        let other_account = fetch_user_profile_with(
            &cache,
            "https://other.local",
            "usr-2",
            "auth-other",
            Duration::from_secs(2),
            |_| {
                let calls = Arc::clone(&calls);
                let payload = payload_fra.clone();
                async move {
                    calls.fetch_add(1, AtomicOrdering::SeqCst);
                    Ok(payload)
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(
            other_account.language_preferences.audio_language.as_deref(),
            Some("fra")
        );

        invalidate_user_profile_cache(&cache).unwrap();
        release_tx.send(()).unwrap();
        let stale_result = stale_fetch.await.unwrap().unwrap();
        assert_eq!(
            stale_result.language_preferences.audio_language.as_deref(),
            Some("jpn")
        );

        let after_update = fetch_user_profile_with(
            &cache,
            "https://jf.local",
            "usr-1",
            "auth-a",
            Duration::from_secs(2),
            |_| {
                let calls = Arc::clone(&calls);
                let payload = payload_fra.clone();
                async move {
                    calls.fetch_add(1, AtomicOrdering::SeqCst);
                    Ok(payload)
                }
            },
        )
        .await
        .unwrap();
        assert_eq!(
            after_update.language_preferences.audio_language.as_deref(),
            Some("fra")
        );
        assert_eq!(calls.load(AtomicOrdering::SeqCst), 6);

        invalidate_user_profile_cache(&cache).unwrap();
        let (cancel_started_tx, cancel_started_rx) = tokio::sync::oneshot::channel();
        let (_cancel_hold_tx, cancel_hold_rx) = tokio::sync::oneshot::channel::<()>();
        let cancel_cache = Arc::clone(&cache);
        let leader = tokio::spawn(async move {
            fetch_user_profile_with(
                &cancel_cache,
                "https://jf.local",
                "usr-cancel",
                "auth-c",
                Duration::from_secs(2),
                |_| async move {
                    cancel_started_tx.send(()).unwrap();
                    cancel_hold_rx.await.unwrap();
                    Ok(payload_jpn)
                },
            )
            .await
        });
        cancel_started_rx.await.unwrap();

        let waiter_cache = Arc::clone(&cache);
        let waiter_payload = payload_fra.clone();
        let waiter = tokio::spawn(async move {
            fetch_user_profile_with(
                &waiter_cache,
                "https://jf.local",
                "usr-cancel",
                "auth-c",
                Duration::from_secs(2),
                |_| async move { Ok(waiter_payload) },
            )
            .await
        });
        tokio::task::yield_now().await;
        leader.abort();

        let waiter_result = tokio::time::timeout(Duration::from_millis(500), waiter)
            .await
            .unwrap()
            .unwrap()
            .unwrap();
        assert_eq!(
            waiter_result.language_preferences.audio_language.as_deref(),
            Some("fra")
        );
    }

    #[test]
    fn cmp_ascii_case_insensitive_matches_lowercase_sort_without_allocations() {
        let mut inputs = vec![
            "beta", "Alpha", "alpha", "Éclair", "éclair", "Zeta", "1080p", "Action", "action",
        ];
        let mut expected = inputs.clone();
        expected.sort_by(|a, b| {
            a.to_ascii_lowercase()
                .cmp(&b.to_ascii_lowercase())
                .then_with(|| a.cmp(b))
        });
        inputs.sort_by(|a, b| cmp_ascii_case_insensitive(a, b).then_with(|| a.cmp(b)));
        assert_eq!(inputs, expected);
    }

    #[tokio::test]
    async fn execute_update_resume_position_sends_only_ticks_and_falls_back_on_404_or_405() {
        let primary_calls = std::sync::Mutex::new(Vec::<(String, serde_json::Value)>::new());
        execute_update_resume_position("https://jf.local", "usr-1", "mov-1", 0, |url, payload| {
            let value = serde_json::to_value(payload).unwrap();
            primary_calls.lock().unwrap().push((url, value));
            async { Ok(()) }
        })
        .await
        .unwrap();

        let recorded = primary_calls.into_inner().unwrap();
        assert_eq!(recorded.len(), 1);
        assert_eq!(recorded[0].0, "https://jf.local/UserItems/mov-1/UserData");
        assert_eq!(recorded[0].1, json!({ "PlaybackPositionTicks": 0 }));

        for fallback_status in [404_u16, 405_u16] {
            let fallback_calls = std::sync::Mutex::new(Vec::<(String, serde_json::Value)>::new());
            execute_update_resume_position(
                "https://jf.local",
                "usr-9",
                "ep-42",
                0,
                |url, payload| {
                    let value = serde_json::to_value(payload).unwrap();
                    let call_index = {
                        let mut calls = fallback_calls.lock().unwrap();
                        calls.push((url, value));
                        calls.len()
                    };
                    async move {
                        if call_index == 1 {
                            Err(ButterfinError::Http {
                                status: fallback_status,
                                reason: "fallback".into(),
                            })
                        } else {
                            Ok(())
                        }
                    }
                },
            )
            .await
            .unwrap();

            let fallback_recorded = fallback_calls.into_inner().unwrap();
            assert_eq!(fallback_recorded.len(), 2);
            assert_eq!(
                fallback_recorded[0].0,
                "https://jf.local/UserItems/ep-42/UserData"
            );
            assert_eq!(
                fallback_recorded[1].0,
                "https://jf.local/Users/usr-9/Items/ep-42/UserData"
            );
            assert_eq!(
                fallback_recorded[1].1,
                json!({ "PlaybackPositionTicks": 0 })
            );
        }

        let non_404_calls = std::sync::Mutex::new(Vec::<String>::new());
        let server_err =
            execute_update_resume_position("https://jf.local", "usr-9", "ep-42", 0, |url, _| {
                non_404_calls.lock().unwrap().push(url);
                async {
                    Err(ButterfinError::Http {
                        status: 500,
                        reason: "internal error".into(),
                    })
                }
            })
            .await;
        assert_eq!(
            server_err,
            Err(ButterfinError::Http {
                status: 500,
                reason: "internal error".into(),
            })
        );
        assert_eq!(
            non_404_calls.into_inner().unwrap(),
            vec!["https://jf.local/UserItems/ep-42/UserData".to_string()]
        );

        let fallback_err = execute_update_resume_position(
            "https://jf.local",
            "usr-9",
            "ep-42",
            0,
            |url, _| async move {
                if url.contains("/Users/") {
                    Err(ButterfinError::Network {
                        reason: "connection reset".into(),
                    })
                } else {
                    Err(ButterfinError::Http {
                        status: 404,
                        reason: "Not Found".into(),
                    })
                }
            },
        )
        .await;
        assert_eq!(
            fallback_err,
            Err(ButterfinError::Network {
                reason: "connection reset".into(),
            })
        );
    }

    #[tokio::test]
    async fn execute_remote_subtitle_search_and_download_encode_urls_and_map_403() {
        let query = RemoteSubtitleQuery::new("item/1 2", "pt-BR").unwrap();
        let captured_search_url = std::sync::Mutex::new(String::new());
        let results = execute_search_remote_subtitles("https://jf.local", &query, |url| {
            *captured_search_url.lock().unwrap() = url;
            async {
                Ok(json!([
                    {
                        "Id": "sub-2",
                        "Name": "Standard Release",
                        "ProviderName": "OpenSubtitles",
                        "Format": "SRT",
                        "ThreeLetterISOLanguageName": "por",
                        "DownloadCount": 300,
                        "CommunityRating": 8.0,
                        "IsHashMatch": false
                    },
                    {
                        "Id": "sub-1",
                        "Name": "Exact Hash Release",
                        "ProviderName": "OpenSubtitles",
                        "Format": "srt",
                        "ThreeLetterISOLanguageName": "por",
                        "DownloadCount": 12,
                        "IsHashMatch": true
                    }
                ])
                .to_string())
            }
        })
        .await
        .unwrap();

        assert_eq!(
            *captured_search_url.lock().unwrap(),
            "https://jf.local/Items/item%2F1%202/RemoteSearch/Subtitles/pt-br"
        );
        assert_eq!(results.len(), 2);
        assert_eq!(results[0].id, "sub-1");
        assert!(results[0].is_hash_match);
        assert_eq!(results[1].id, "sub-2");

        let search_403 = execute_search_remote_subtitles("https://jf.local", &query, |_| async {
            Err(ButterfinError::Http {
                status: 403,
                reason: "subtitle management forbidden".into(),
            })
        })
        .await;
        assert_eq!(
            search_403,
            Err(ButterfinError::PermissionDenied {
                reason: "subtitle management forbidden".into(),
            })
        );

        let search_500 = execute_search_remote_subtitles("https://jf.local", &query, |_| async {
            Err(ButterfinError::Http {
                status: 500,
                reason: "plugin crashed".into(),
            })
        })
        .await;
        assert_eq!(
            search_500,
            Err(ButterfinError::Http {
                status: 500,
                reason: "plugin crashed".into(),
            })
        );

        let item_id = ItemId::parse("ep-99").unwrap();
        let captured_download_url = std::sync::Mutex::new(String::new());
        execute_download_remote_subtitle(
            "https://jf.local",
            &item_id,
            "opensubtitles:abc/123+def=",
            |url| {
                *captured_download_url.lock().unwrap() = url;
                async { Ok(()) }
            },
        )
        .await
        .unwrap();
        assert_eq!(
            *captured_download_url.lock().unwrap(),
            "https://jf.local/Items/ep-99/RemoteSearch/Subtitles/opensubtitles%3Aabc%2F123%2Bdef%3D"
        );

        let download_403 =
            execute_download_remote_subtitle("https://jf.local", &item_id, "sub-1", |_| async {
                Err(ButterfinError::Http {
                    status: 403,
                    reason: "forbidden".into(),
                })
            })
            .await;
        assert_eq!(
            download_403,
            Err(ButterfinError::PermissionDenied {
                reason: "forbidden".into(),
            })
        );
    }

    #[tokio::test]
    async fn execute_home_skips_hidden_sections_and_orders_enabled_rails() {
        use crate::domain::{DisplayProfile, HomeSectionConfig, HomeSectionId};
        use std::sync::Arc;

        let views_payload = json!({
            "Items": [
                { "Id": "lib-movies", "Name": "Movies", "CollectionType": "movies" },
                { "Id": "lib-shows", "Name": "TV Shows", "CollectionType": "tvshows" },
                { "Id": "lib-kids", "Name": "Kids", "CollectionType": "movies" },
                { "Id": "lib-boxsets", "Name": "Collections", "CollectionType": "boxsets" }
            ]
        })
        .to_string();
        let resume_payload = json!({
            "Items": [
                {
                    "Id": "mov-resume",
                    "Name": "Dune",
                    "Type": "Movie",
                    "RunTimeTicks": 90_000_000_000_u64,
                    "UserData": { "PlaybackPositionTicks": 30_000_000_000_u64 }
                }
            ]
        })
        .to_string();
        let next_up_payload = json!({ "Items": [] }).to_string();
        let played_payload = json!({ "Items": [] }).to_string();
        let favorites_payload = json!({
            "Items": [
                {
                    "Id": "mov-fav",
                    "Name": "Arrival",
                    "Type": "Movie",
                    "UserData": { "IsFavorite": true }
                }
            ]
        })
        .to_string();
        let collections_payload = json!({
            "Items": [
                {
                    "Id": "col-1",
                    "Name": "Sci-Fi Saga",
                    "Type": "BoxSet"
                }
            ]
        })
        .to_string();
        let movies_latest_payload = json!([
            { "Id": "mov-1", "Name": "Blade Runner", "Type": "Movie" }
        ])
        .to_string();
        let shows_latest_payload = json!([
            { "Id": "ser-1", "Name": "Severance", "Type": "Series" }
        ])
        .to_string();
        let kids_latest_payload = json!([
            { "Id": "mov-kid", "Name": "Toy Story", "Type": "Movie" }
        ])
        .to_string();

        let make_mock = |recorded: Arc<std::sync::Mutex<Vec<String>>>| {
            let views = views_payload.clone();
            let resume = resume_payload.clone();
            let next_up = next_up_payload.clone();
            let played = played_payload.clone();
            let favorites = favorites_payload.clone();
            let collections = collections_payload.clone();
            let movies_latest = movies_latest_payload.clone();
            let shows_latest = shows_latest_payload.clone();
            let kids_latest = kids_latest_payload.clone();
            move |url: String| {
                recorded.lock().unwrap().push(url.clone());
                let views = views.clone();
                let resume = resume.clone();
                let next_up = next_up.clone();
                let played = played.clone();
                let favorites = favorites.clone();
                let collections = collections.clone();
                let movies_latest = movies_latest.clone();
                let shows_latest = shows_latest.clone();
                let kids_latest = kids_latest.clone();
                async move {
                    if url.ends_with("/Users/usr-1/Views") {
                        Ok(views)
                    } else if url.contains("/Users/usr-1/Items/Resume") {
                        Ok(resume)
                    } else if url.contains("/Shows/NextUp") {
                        Ok(next_up)
                    } else if url.contains("Filters=IsPlayed") {
                        Ok(played)
                    } else if url.contains("Filters=IsFavorite") {
                        Ok(favorites)
                    } else if url.contains("IncludeItemTypes=BoxSet") {
                        Ok(collections)
                    } else if url.contains("/Items/Latest") && url.contains("ParentId=lib-movies") {
                        Ok(movies_latest)
                    } else if url.contains("/Items/Latest") && url.contains("ParentId=lib-shows") {
                        Ok(shows_latest)
                    } else if url.contains("/Items/Latest") && url.contains("ParentId=lib-kids") {
                        Ok(kids_latest)
                    } else {
                        Err(ButterfinError::Http {
                            status: 404,
                            reason: format!("unexpected url: {url}"),
                        })
                    }
                }
            }
        };

        let widths = DisplayProfile::Tv.image_widths();

        let default_calls = Arc::new(std::sync::Mutex::new(Vec::<String>::new()));
        let default_feed = execute_home(
            "https://jf.local",
            "usr-1",
            widths,
            &HomeLayoutPreferences::default(),
            make_mock(Arc::clone(&default_calls)),
        )
        .await
        .unwrap();
        let default_urls = default_calls.lock().unwrap().clone();
        assert!(
            !default_urls
                .iter()
                .any(|u| u.contains("Filters=IsFavorite"))
        );
        assert!(
            !default_urls
                .iter()
                .any(|u| u.contains("IncludeItemTypes=BoxSet"))
        );
        assert!(
            !default_urls
                .iter()
                .any(|u| u.contains("ParentId=lib-boxsets"))
        );
        assert_eq!(
            default_feed
                .rails
                .iter()
                .map(|r| &r.kind)
                .collect::<Vec<_>>(),
            vec![
                &RailKind::ContinueWatching,
                &RailKind::Latest {
                    library_id: "lib-movies".into(),
                    library_name: "Movies".into(),
                },
                &RailKind::Latest {
                    library_id: "lib-shows".into(),
                    library_name: "TV Shows".into(),
                },
                &RailKind::Latest {
                    library_id: "lib-kids".into(),
                    library_name: "Kids".into(),
                },
            ]
        );

        assert_eq!(
            default_feed.rails[0].items[0].click_action,
            CardClickAction::Play
        );
        assert_eq!(
            default_feed.rails[1].items[0].click_action,
            CardClickAction::OpenDetail
        );
        assert_eq!(
            default_feed.rails[2].items[0].click_action,
            CardClickAction::OpenSeries
        );

        let custom_layout = HomeLayoutPreferences {
            sections: vec![
                HomeSectionConfig {
                    id: HomeSectionId::Collections,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-shows".into(),
                    },
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: true,
                },
                HomeSectionConfig {
                    id: HomeSectionId::ContinueWatching,
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-movies".into(),
                    },
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::LatestLibrary {
                        library_id: "lib-deleted".into(),
                    },
                    visible: true,
                },
            ],
        };

        let custom_calls = Arc::new(std::sync::Mutex::new(Vec::<String>::new()));
        let custom_feed = execute_home(
            "https://jf.local",
            "usr-1",
            widths,
            &custom_layout,
            make_mock(Arc::clone(&custom_calls)),
        )
        .await
        .unwrap();
        let custom_urls = custom_calls.lock().unwrap().clone();

        assert!(!custom_urls.iter().any(|u| u.contains("/Items/Resume")));
        assert!(!custom_urls.iter().any(|u| u.contains("/Shows/NextUp")));
        assert!(!custom_urls.iter().any(|u| u.contains("Filters=IsPlayed")));
        assert!(
            !custom_urls
                .iter()
                .any(|u| u.contains("ParentId=lib-movies"))
        );
        assert!(
            !custom_urls
                .iter()
                .any(|u| u.contains("ParentId=lib-deleted"))
        );
        assert!(
            !custom_urls
                .iter()
                .any(|u| u.contains("ParentId=lib-boxsets"))
        );
        assert!(custom_urls.iter().any(|u| {
            u.contains("Filters=IsFavorite")
                && u.contains("IncludeItemTypes=Movie%2CSeries")
                && u.contains("Limit=20")
                && u.contains("EnableTotalRecordCount=false")
        }));
        assert!(custom_urls.iter().any(|u| {
            u.contains("IncludeItemTypes=BoxSet")
                && u.contains("Limit=20")
                && u.contains("EnableTotalRecordCount=false")
        }));
        assert!(custom_urls.iter().any(|u| u.contains("ParentId=lib-shows")));
        assert!(custom_urls.iter().any(|u| u.contains("ParentId=lib-kids")));

        assert_eq!(
            custom_feed
                .rails
                .iter()
                .map(|r| (r.id.as_str(), &r.kind))
                .collect::<Vec<_>>(),
            vec![
                ("collections", &RailKind::Collections),
                (
                    "latest-lib-shows",
                    &RailKind::Latest {
                        library_id: "lib-shows".into(),
                        library_name: "TV Shows".into(),
                    }
                ),
                ("favorites", &RailKind::Favorites),
                (
                    "latest-lib-kids",
                    &RailKind::Latest {
                        library_id: "lib-kids".into(),
                        library_name: "Kids".into(),
                    }
                ),
            ]
        );
        assert_eq!(custom_feed.rails[0].items[0].aspect, CardAspect::Poster);
        assert_eq!(custom_feed.rails[2].items[0].aspect, CardAspect::Poster);

        let auth_err = execute_home(
            "https://jf.local",
            "usr-1",
            widths,
            &HomeLayoutPreferences {
                sections: vec![HomeSectionConfig {
                    id: HomeSectionId::Favorites,
                    visible: true,
                }],
            },
            move |url: String| {
                let views = views_payload.clone();
                let resume = resume_payload.clone();
                let next_up = next_up_payload.clone();
                let played = played_payload.clone();
                async move {
                    if url.contains("Filters=IsFavorite") {
                        Err(ButterfinError::Auth {
                            reason: "unauthorized".into(),
                        })
                    } else if url.ends_with("/Users/usr-1/Views") {
                        Ok(views)
                    } else if url.contains("/Items/Resume") {
                        Ok(resume)
                    } else if url.contains("/Shows/NextUp") {
                        Ok(next_up)
                    } else {
                        Ok(played)
                    }
                }
            },
        )
        .await;
        assert!(matches!(auth_err, Err(ButterfinError::Auth { .. })));
    }

    #[test]
    fn builds_remote_session_requests_and_maps_controllable_sessions() {
        assert_eq!(
            build_list_sessions_url("https://jf.local", "user-1"),
            "https://jf.local/Sessions?controllableByUserId=user-1"
        );
        let (cap_url, cap_payload) = build_capabilities_request("https://jf.local");
        assert_eq!(cap_url, "https://jf.local/Sessions/Capabilities/Full");
        assert_eq!(
            serde_json::to_value(cap_payload).unwrap(),
            serde_json::json!({
                "PlayableMediaTypes": ["Video"],
                "SupportedCommands": ["SetAudioStreamIndex", "SetSubtitleStreamIndex"],
                "SupportsMediaControl": true
            })
        );
        let (audio_cmd_url, audio_cmd_body) = build_remote_command_request(
            "https://jf.local",
            "sess/1",
            RemoteGeneralCommand::SetAudioStreamIndex { index: 2 },
        );
        assert_eq!(audio_cmd_url, "https://jf.local/Sessions/sess%2F1/Command");
        assert_eq!(
            serde_json::to_value(audio_cmd_body).unwrap(),
            serde_json::json!({"Name": "SetAudioStreamIndex", "Arguments": {"Index": "2"}})
        );
        let (_, sub_off_body) = build_remote_command_request(
            "https://jf.local",
            "sess-1",
            RemoteGeneralCommand::SetSubtitleStreamIndex {
                selection: SubtitleSelection::Off,
            },
        );
        assert_eq!(
            serde_json::to_value(sub_off_body).unwrap(),
            serde_json::json!({"Name": "SetSubtitleStreamIndex", "Arguments": {"Index": "-1"}})
        );

        let item = ItemId::parse("mov-42").unwrap();
        assert_eq!(
            build_remote_play_url(
                "https://jf.local",
                "sess/1",
                &item,
                Some(90_000),
                Some("src-7")
            ),
            "https://jf.local/Sessions/sess%2F1/Playing?playCommand=PlayNow&itemIds=mov-42&startPositionTicks=900000000&mediaSourceId=src-7"
        );
        assert_eq!(
            build_remote_play_url("https://jf.local", "sess-1", &item, None, None),
            "https://jf.local/Sessions/sess-1/Playing?playCommand=PlayNow&itemIds=mov-42"
        );
        assert_eq!(
            build_remote_playstate_url(
                "https://jf.local",
                "sess-1",
                RemotePlaystateCommand::PlayPause,
                None
            )
            .unwrap(),
            "https://jf.local/Sessions/sess-1/Playing/PlayPause"
        );
        assert_eq!(
            build_remote_playstate_url(
                "https://jf.local",
                "sess-1",
                RemotePlaystateCommand::Seek,
                Some(120_000)
            )
            .unwrap(),
            "https://jf.local/Sessions/sess-1/Playing/Seek?seekPositionTicks=1200000000"
        );
        assert!(matches!(
            build_remote_playstate_url(
                "https://jf.local",
                "sess-1",
                RemotePlaystateCommand::Seek,
                None
            ),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let raw: Vec<RawSessionInfo> = decode(
            &serde_json::json!([
                {"Id":null,"DeviceId":null,"DeviceName":null,"Client":null,"SupportsRemoteControl":null,"SupportedCommands":null},
                {"Id":"s-self","DeviceId":"own-phone","DeviceName":"Pixel 8","Client":"Butterfin","SupportsRemoteControl":true},
                {"Id":"s-stale","DeviceId":"tv-stale","DeviceName":"Closed TV","Client":"Butterfin","SupportsRemoteControl":false,"Capabilities":{"SupportsMediaControl":true,"SupportedCommands":null}},
                {"Id":"s-tv-play","DeviceId":"tv-living","DeviceName":"Living Room TV","Client":"Butterfin","UserName":"alice","SupportsRemoteControl":true,"LastActivityDate":"2026-12-10T10:05:00Z",
                    "SupportedCommands":["SetAudioStreamIndex","SetSubtitleStreamIndex"],
                    "NowPlayingItem":{"Id":"ep-1","Name":"One Way Out","Type":"Episode","SeriesName":"Andor","SeriesId":"ser-1","SeriesPrimaryImageTag":"tag-ser","ImageTags":{"Primary":"tag-ep-still"},"ParentIndexNumber":1,"IndexNumber":10,"RunTimeTicks":28000000000u64,
                        "MediaStreams":[
                            {"Index":1,"Type":"Audio","Language":"eng","Codec":"eac3","Channels":6,"ChannelLayout":"5.1","DisplayTitle":"English (5.1)","IsDefault":true},
                            {"Index":2,"Type":"Audio","Language":"jpn","Codec":"aac","Channels":2,"DisplayTitle":"Japanese"},
                            {"Index":3,"Type":"Subtitle","Language":"eng","Codec":"srt","DisplayTitle":"English","IsForced":false}
                        ]},
                    "PlayState":{"PositionTicks":6000000000i64,"IsPaused":true,"AudioStreamIndex":2,"SubtitleStreamIndex":3}},
                {"Id":"s-tv-dup","DeviceId":"tv-living","DeviceName":"Living Room TV","Client":"Butterfin","SupportsRemoteControl":true,"LastActivityDate":"2026-12-10T10:01:00Z"},
                {"Id":"s-bed-new","DeviceId":"tv-bedroom","DeviceName":"Bedroom TV","Client":"Butterfin","SupportsRemoteControl":true,"LastActivityDate":"2026-12-10T10:09:00Z",
                    "NowPlayingItem":{"Id":"mov-1","Name":"Dune","Type":"Movie","ImageTags":{"Primary":"tag-mov"},"MediaStreams":null,"MediaSources":[{"Id":"ms-1","RunTimeTicks":90000000000u64,"MediaStreams":[]}]},
                    "PlayState":{"PositionTicks":-1,"IsPaused":null,"MediaSourceId":"ms-1"}},
                {"Id":"s-bed-old","DeviceId":"tv-bedroom","DeviceName":"Bedroom TV","Client":"Butterfin","SupportsRemoteControl":true,"LastActivityDate":"2026-12-10T10:02:00Z"}
            ])
            .to_string(),
        )
        .unwrap();

        let mapped = mapper::map_remote_sessions(
            "https://jf.local",
            "own-phone",
            raw,
            crate::domain::DisplayProfile::Mobile.image_widths(),
        );
        assert_eq!(mapped.len(), 2);
        assert_eq!(mapped[0].session_id, "s-bed-new");
        assert_eq!(mapped[0].device_id, "tv-bedroom");
        assert!(!mapped[0].supports_audio_stream_selection);
        assert!(!mapped[0].supports_subtitle_stream_selection);
        let bed_np = mapped[0].now_playing.as_ref().unwrap();
        assert!(!bed_np.is_episode);
        assert_eq!(bed_np.position_ms, 0);
        assert_eq!(bed_np.duration_ms, Some(9_000_000));
        assert!(
            bed_np
                .image_url
                .as_deref()
                .unwrap()
                .contains("/Items/mov-1/Images/Primary")
        );
        assert_eq!(mapped[1].session_id, "s-tv-play");
        assert!(mapped[1].supports_audio_stream_selection);
        assert!(mapped[1].supports_subtitle_stream_selection);
        let np = mapped[1].now_playing.as_ref().unwrap();
        assert!(np.is_episode);
        assert_eq!(
            (
                np.item_id.as_str(),
                np.title.as_str(),
                np.position_ms,
                np.duration_ms,
                np.is_paused
            ),
            ("ep-1", "Andor", 600_000, Some(2_800_000), true)
        );
        assert_eq!(np.audio_tracks.len(), 2);
        assert_eq!(np.subtitle_tracks.len(), 1);
        assert_eq!(np.selected_audio_index, Some(2));
        assert_eq!(np.selected_subtitle, SubtitleSelection::Track { index: 3 });
        assert!(
            np.image_url
                .as_deref()
                .unwrap()
                .contains("/Items/ser-1/Images/Primary")
        );
    }

    #[test]
    fn download_playback_request_preserves_hdr_caps_height_and_guards_pgs_burn_in() {
        let req = |quality, burn_in| DownloadPlanRequest {
            item_id: ItemId::parse("mov-1").unwrap(),
            media_source_id: Some("ms-1".into()),
            quality,
            hdr: HdrCapabilities {
                hdr10: true,
                hdr10_plus: false,
                hlg: true,
                dolby_vision: false,
            },
            audio_codecs: AudioCodecPreference::DeviceSupported {
                codecs: vec![AudioCodec::Aac, AudioCodec::Ac3, AudioCodec::Eac3],
            },
            video_codecs: VideoCodecPreference::DeviceSupported {
                codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
            },
            audio_stream_index: Some(2),
            burn_in_subtitle_index: burn_in,
        };

        let p720 = serde_json::to_value(build_download_playback_request(
            "usr-1",
            &req(DownloadQuality::Balanced720p, None),
        ))
        .unwrap();
        assert_eq!(
            (
                &p720["EnableDirectPlay"],
                &p720["AudioStreamIndex"],
                &p720["SubtitleStreamIndex"]
            ),
            (
                &serde_json::json!(false),
                &serde_json::json!(2),
                &serde_json::json!(-1)
            )
        );
        assert!(
            p720["DeviceProfile"]["TranscodingProfiles"][0]
                .get("MaxAudioChannels")
                .is_none()
        );
        let subs = p720["DeviceProfile"]["SubtitleProfiles"]
            .as_array()
            .unwrap();
        for fmt in ["pgssub", "dvdsub", "dvbsub", "xsub"] {
            assert!(
                subs.iter()
                    .any(|p| p["Format"] == fmt && p["Method"] == "Encode")
            );
        }

        let p480 = serde_json::to_value(build_download_playback_request(
            "usr-1",
            &req(DownloadQuality::DataSaver480p, Some(4)),
        ))
        .unwrap();
        assert_eq!(p480["SubtitleStreamIndex"], 4);
        assert_eq!(
            p480["DeviceProfile"]["TranscodingProfiles"][0]["MaxAudioChannels"],
            "2"
        );

        let orig = serde_json::to_value(build_download_playback_request(
            "usr-1",
            &req(DownloadQuality::Original, Some(4)),
        ))
        .unwrap();
        assert_eq!(orig["EnableDirectPlay"], true);
        assert!(
            orig.get("AudioStreamIndex").is_none() && orig.get("SubtitleStreamIndex").is_none()
        );
    }
}
