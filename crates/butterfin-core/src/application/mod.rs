use std::future::Future;
use std::time::Duration;

use crate::domain::{ActiveSession, ButterfinError, LocalStore, MediaServer, ServerEndpointKind};

mod auth;
mod catalog;
mod downloads;
mod playback;
mod remote;
mod settings;

pub(crate) use auth::AuthService;
pub(crate) use catalog::CatalogService;
pub(crate) use downloads::DownloadService;
pub(crate) use playback::PlaybackService;
pub(crate) use remote::RemoteControlService;
pub(crate) use settings::SettingsService;

pub(crate) const LOCAL_PROBE_TIMEOUT: Duration = Duration::from_millis(700);
pub(crate) const REMOTE_FAILOVER_PROBE_TIMEOUT: Duration = Duration::from_millis(3_000);

pub(crate) async fn execute_with_failover<M, S, T, F, Fut>(
    media_server: &M,
    store: &S,
    session: ActiveSession,
    local_probe_timeout: Duration,
    mut operation: F,
) -> Result<(T, ActiveSession), ButterfinError>
where
    M: MediaServer,
    S: LocalStore,
    F: FnMut(ActiveSession) -> Fut,
    Fut: Future<Output = Result<T, ButterfinError>>,
{
    match operation(session.clone()).await {
        Ok(value) => Ok((value, session)),
        Err(err) => match err {
            ButterfinError::Network { .. } => {
                if let Some(latest) = store.account_session(&session.account_id)?
                    && latest.server_id == session.server_id
                    && latest.server_url != session.server_url
                {
                    let value = operation(latest.clone()).await?;
                    return Ok((value, latest));
                }

                let Some((alternate_url, alternate_kind)) = session.alternate_endpoint() else {
                    return Err(err);
                };
                let probe_timeout = match alternate_kind {
                    ServerEndpointKind::Local => local_probe_timeout,
                    ServerEndpointKind::Remote => REMOTE_FAILOVER_PROBE_TIMEOUT,
                };
                match media_server.probe(&alternate_url, probe_timeout).await {
                    Ok(info) if info.id == session.server_id => {
                        let updated_session = store
                            .set_active_server_url(&session.server_id, &alternate_url)?
                            .filter(|current| current.account_id == session.account_id)
                            .unwrap_or_else(|| session.with_active_url(alternate_url));
                        let value = operation(updated_session.clone()).await?;
                        Ok((value, updated_session))
                    }
                    Ok(_) | Err(_) => Err(err),
                }
            }
            ButterfinError::InvalidUrl { .. }
            | ButterfinError::InvalidInput { .. }
            | ButterfinError::Auth { .. }
            | ButterfinError::PermissionDenied { .. }
            | ButterfinError::NotSignedIn
            | ButterfinError::Http { .. }
            | ButterfinError::Decode { .. }
            | ButterfinError::Storage { .. }
            | ButterfinError::ServerMismatch { .. } => Err(err),
        },
    }
}

#[cfg(test)]
mod tests {
    use std::collections::HashMap;
    use std::sync::{Arc, Mutex};

    use tokio::sync::watch;

    use super::*;
    use crate::domain::{
        AccentPalette, ActiveSession, AppSettings, AudioCodec, AudioCodecPreference,
        AudioNormalizationMode, AudioTrack, ButterfinError, CardAspect, CardClickAction,
        DateFormatPreference, DeviceIdentity, DiscoveredServer, DisplayProfile,
        DownloadDeleteQuery, DownloadFailureReason, DownloadPlanRequest, DownloadQuality,
        DownloadStatus, DownloadSummaryRow, DownloadTransferProgress, EpisodeItem, FavoritesFeed,
        GenreQuery, HdrCapabilities, HomeFeed, HomeLayoutPreferences, HomeSectionConfig,
        HomeSectionId, IdleBackdropItem, ImageWidths, ItemDetail, ItemId, ItemMetadata,
        ItemSubtitle, LanguageOption, LanguagePreferences, LibraryFilterOptions, LibraryFilters,
        LibraryKind, LibraryPage, LibraryPageRequest, LibraryQuery, LibraryScanStatus,
        LibrarySortBy, LibrarySummary, LibraryViewPreferences, LocalStore, MatchFrameRateMode,
        MediaBadges, MediaCard, MediaKind, MediaRail, MediaServer, MediaStreamInfo,
        OfflineItemSnapshot, PendingPlaybackReport, PlayMethod, PlaybackEvent, PlaybackMode,
        PlaybackOptions, PlaybackPlan, PlaybackPreference, PlaybackReport, PlaybackRequest,
        PublicUser, QuickConnectAuthorizeOutcome, QuickConnectSession, QuickConnectStatus,
        RailKind, ReconcileDownloadRow, RemoteGeneralCommand, RemotePlaystateCommand,
        RemoteSession, RemoteSubtitleQuery, RemoteSubtitleResult, SavedAccount, SavedServer,
        SearchQuery, SearchScope, SegmentSkipMode, SegmentSkipPreferences, SeriesDownloadCandidate,
        SeriesOverview, SeriesSubtitlePreference, SeriesTrackPreference, ServerDownloadPlan,
        ServerEndpointKind, ServerEndpoints, ServerInfo, ServerItemUserData, ServerUrl, SortOrder,
        StartupBehavior, StoredAccountPin, StoredDownload, StreamFileOutcome, StreamFileRequest,
        SubtitleBackground, SubtitleCodec, SubtitleColor, SubtitleDelivery, SubtitleEdge,
        SubtitleMode, SubtitlePosition, SubtitleSelection, SubtitleSize, SubtitleStyle,
        SubtitleTrack, TimeFormatPreference, TransferError, TransferProgressCallback, VideoCodec,
        VideoCodecPreference, WatchStatusFilter, resolve_endpoint_kind, rewrite_url_base,
    };

    fn make_test_session(
        server_id: &str,
        server_name: &str,
        server_url: &str,
        user_id: &str,
        username: &str,
        avatar_url: Option<&str>,
        access_token: &str,
    ) -> ActiveSession {
        let parsed = ServerUrl::parse(server_url).unwrap();
        let endpoints = ServerEndpoints::from_single(parsed);
        ActiveSession {
            account_id: ActiveSession::account_id_for(server_id, user_id),
            server_url: endpoints.active_url,
            local_url: endpoints.local_url,
            remote_url: endpoints.remote_url,
            active_endpoint_kind: endpoints.active_kind,
            server_name: server_name.into(),
            server_id: server_id.into(),
            user_id: user_id.into(),
            username: username.into(),
            avatar_url: avatar_url.map(str::to_owned),
            access_token: access_token.into(),
            has_pin: false,
        }
    }

    #[derive(Default)]
    struct FakeStore {
        servers: Mutex<HashMap<String, (SavedServer, u64)>>,
        accounts: Mutex<HashMap<String, (ActiveSession, u64)>>,
        pins: Mutex<HashMap<String, StoredAccountPin>>,
        active_account_id: Mutex<Option<String>>,
        next_ts: Mutex<u64>,
        cache: Mutex<HashMap<String, HomeFeed>>,
        settings: Mutex<AppSettings>,
        settings_reads: Mutex<u32>,
        library_views: Mutex<HashMap<(String, String, String), LibraryViewPreferences>>,
        series_track_prefs: Mutex<HashMap<(String, String), SeriesTrackPreference>>,
        home_layouts: Mutex<HashMap<String, HomeLayoutPreferences>>,
    }

    impl FakeStore {
        fn next_timestamp(&self) -> u64 {
            let mut ts = self.next_ts.lock().unwrap();
            *ts += 1;
            *ts
        }

        fn rewrite_server_avatars(&self, server_id: &str, old_url: &str, new_url: &str) {
            if old_url == new_url {
                return;
            }
            for (session, _) in self.accounts.lock().unwrap().values_mut() {
                if session.server_id == server_id
                    && let Some(ref avatar) = session.avatar_url
                    && let Some(rewritten) = rewrite_url_base(avatar, &[old_url], new_url)
                {
                    session.avatar_url = Some(rewritten);
                }
            }
        }

        fn purge_account_state(&self, account_id: &str, server_id: &str, user_id: &str) {
            self.pins.lock().unwrap().remove(account_id);
            self.home_layouts.lock().unwrap().remove(account_id);
            let prefix = format!("{server_id}:{user_id}:");
            self.cache
                .lock()
                .unwrap()
                .retain(|key, _| !key.starts_with(&prefix));
            self.library_views
                .lock()
                .unwrap()
                .retain(|(srv, usr, _), _| srv != server_id || usr != user_id);
            self.series_track_prefs
                .lock()
                .unwrap()
                .retain(|(acc, _), _| acc != account_id);
            let mut active = self.active_account_id.lock().unwrap();
            if active.as_deref() == Some(account_id) {
                *active = None;
            }
        }
    }

    impl LocalStore for FakeStore {
        fn device_id(&self) -> Result<String, ButterfinError> {
            Ok("dev-test".into())
        }

        fn session(&self) -> Result<Option<ActiveSession>, ButterfinError> {
            let Some(active_id) = self.active_account_id.lock().unwrap().clone() else {
                return Ok(None);
            };
            self.account_session(&active_id)
        }

        fn saved_accounts(&self) -> Result<Vec<SavedAccount>, ButterfinError> {
            let active_id = self.active_account_id.lock().unwrap().clone();
            let servers = self.servers.lock().unwrap();
            let accounts = self.accounts.lock().unwrap();
            let pins = self.pins.lock().unwrap();
            let mut entries: Vec<(u64, SavedAccount)> = accounts
                .values()
                .filter_map(|(session, ts)| {
                    let (server, _) = servers.get(&session.server_id)?;
                    Some((
                        *ts,
                        SavedAccount {
                            account_id: session.account_id.clone(),
                            server_id: session.server_id.clone(),
                            server_name: server.server_name.clone(),
                            server_url: server.server_url.clone(),
                            user_id: session.user_id.clone(),
                            username: session.username.clone(),
                            avatar_url: session.avatar_url.clone(),
                            is_active: active_id.as_deref() == Some(session.account_id.as_str()),
                            has_pin: pins.contains_key(&session.account_id),
                        },
                    ))
                })
                .collect();
            entries.sort_by(|(ts_a, a), (ts_b, b)| {
                ts_b.cmp(ts_a)
                    .then_with(|| a.username.cmp(&b.username))
                    .then_with(|| a.account_id.cmp(&b.account_id))
            });
            Ok(entries.into_iter().map(|(_, account)| account).collect())
        }

        fn saved_servers(&self) -> Result<Vec<SavedServer>, ButterfinError> {
            let servers = self.servers.lock().unwrap();
            let mut entries: Vec<(u64, SavedServer)> = servers
                .values()
                .map(|(server, ts)| (*ts, server.clone()))
                .collect();
            entries.sort_by(|(ts_a, a), (ts_b, b)| {
                ts_b.cmp(ts_a)
                    .then_with(|| a.server_name.cmp(&b.server_name))
                    .then_with(|| a.server_id.cmp(&b.server_id))
            });
            Ok(entries.into_iter().map(|(_, server)| server).collect())
        }

        fn saved_server(&self, server_id: &str) -> Result<Option<SavedServer>, ButterfinError> {
            Ok(self
                .servers
                .lock()
                .unwrap()
                .get(server_id)
                .map(|(server, _)| server.clone()))
        }

        fn account_session(
            &self,
            account_id: &str,
        ) -> Result<Option<ActiveSession>, ButterfinError> {
            let servers = self.servers.lock().unwrap();
            let accounts = self.accounts.lock().unwrap();
            let pins = self.pins.lock().unwrap();
            let Some((session, _)) = accounts.get(account_id) else {
                return Ok(None);
            };
            let Some((server, _)) = servers.get(&session.server_id) else {
                return Ok(None);
            };
            let mut resolved = session.clone();
            resolved.server_name = server.server_name.clone();
            resolved.server_url = ServerUrl::parse(&server.server_url)?;
            resolved.local_url = server
                .local_url
                .as_deref()
                .and_then(|raw| ServerUrl::parse(raw).ok());
            resolved.remote_url = server
                .remote_url
                .as_deref()
                .and_then(|raw| ServerUrl::parse(raw).ok());
            resolved.active_endpoint_kind = server.active_endpoint_kind;
            resolved.has_pin = pins.contains_key(account_id);
            Ok(Some(resolved))
        }

        fn account_pin(
            &self,
            account_id: &str,
        ) -> Result<Option<StoredAccountPin>, ButterfinError> {
            if !self.accounts.lock().unwrap().contains_key(account_id) {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown account: {account_id}"),
                });
            }
            Ok(self.pins.lock().unwrap().get(account_id).cloned())
        }

        fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError> {
            let ts = self.next_timestamp();
            let merged = {
                let servers = self.servers.lock().unwrap();
                let existing = servers.get(&session.server_id).map(|(server, _)| server);
                let existing_local = existing
                    .and_then(|server| server.local_url.as_deref())
                    .and_then(|raw| ServerUrl::parse(raw).ok());
                let existing_remote = existing
                    .and_then(|server| server.remote_url.as_deref())
                    .and_then(|raw| ServerUrl::parse(raw).ok());
                ServerEndpoints::merge_sign_in(
                    session.server_url.clone(),
                    existing_local.as_ref(),
                    existing_remote.as_ref(),
                )
            };
            self.servers.lock().unwrap().insert(
                session.server_id.clone(),
                (
                    SavedServer {
                        server_id: session.server_id.clone(),
                        server_name: session.server_name.clone(),
                        server_url: merged.active_url.as_str().to_string(),
                        local_url: merged.local_url.as_ref().map(|u| u.as_str().to_string()),
                        remote_url: merged.remote_url.as_ref().map(|u| u.as_str().to_string()),
                        active_endpoint_kind: merged.active_kind,
                    },
                    ts,
                ),
            );
            let mut stored = session.clone();
            stored.server_url = merged.active_url;
            stored.local_url = merged.local_url;
            stored.remote_url = merged.remote_url;
            stored.active_endpoint_kind = merged.active_kind;
            stored.has_pin = false;
            self.accounts
                .lock()
                .unwrap()
                .insert(session.account_id.clone(), (stored, ts));
            self.pins.lock().unwrap().remove(&session.account_id);
            *self.active_account_id.lock().unwrap() = Some(session.account_id.clone());
            Ok(())
        }

        fn set_active_account(&self, account_id: &str) -> Result<ActiveSession, ButterfinError> {
            let session =
                self.account_session(account_id)?
                    .ok_or_else(|| ButterfinError::InvalidInput {
                        reason: format!("unknown account: {account_id}"),
                    })?;
            let ts = self.next_timestamp();
            if let Some((_, account_ts)) = self.accounts.lock().unwrap().get_mut(account_id) {
                *account_ts = ts;
            }
            if let Some((_, server_ts)) = self.servers.lock().unwrap().get_mut(&session.server_id) {
                *server_ts = ts;
            }
            *self.active_account_id.lock().unwrap() = Some(session.account_id.clone());
            Ok(session)
        }

        fn update_server_endpoints(
            &self,
            server_id: &str,
            local_url: Option<&ServerUrl>,
            remote_url: Option<&ServerUrl>,
            active_url: &ServerUrl,
        ) -> Result<SavedServer, ButterfinError> {
            let mut servers = self.servers.lock().unwrap();
            let Some((server, _)) = servers.get_mut(server_id) else {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown server: {server_id}"),
                });
            };
            let old_url = server.server_url.clone();
            server.server_url = active_url.as_str().to_string();
            server.local_url = local_url.map(|u| u.as_str().to_string());
            server.remote_url = remote_url.map(|u| u.as_str().to_string());
            server.active_endpoint_kind = resolve_endpoint_kind(active_url, local_url, remote_url);
            let saved = server.clone();
            drop(servers);
            self.rewrite_server_avatars(server_id, &old_url, active_url.as_str());
            Ok(saved)
        }

        fn set_active_server_url(
            &self,
            server_id: &str,
            active_url: &ServerUrl,
        ) -> Result<Option<ActiveSession>, ButterfinError> {
            let old_url = {
                let mut servers = self.servers.lock().unwrap();
                let Some((server, _)) = servers.get_mut(server_id) else {
                    return Ok(None);
                };
                let target = active_url.as_str();
                let configured = server.server_url == target
                    || server.local_url.as_deref() == Some(target)
                    || server.remote_url.as_deref() == Some(target);
                let old = server.server_url.clone();
                if configured && server.server_url != target {
                    let local = server
                        .local_url
                        .as_deref()
                        .and_then(|raw| ServerUrl::parse(raw).ok());
                    let remote = server
                        .remote_url
                        .as_deref()
                        .and_then(|raw| ServerUrl::parse(raw).ok());
                    server.server_url = target.to_string();
                    server.active_endpoint_kind =
                        resolve_endpoint_kind(active_url, local.as_ref(), remote.as_ref());
                }
                old
            };
            self.rewrite_server_avatars(server_id, &old_url, active_url.as_str());
            self.session()
        }

        fn set_account_pin(
            &self,
            account_id: &str,
            pin: &StoredAccountPin,
        ) -> Result<(), ButterfinError> {
            if !self.accounts.lock().unwrap().contains_key(account_id) {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown account: {account_id}"),
                });
            }
            self.pins
                .lock()
                .unwrap()
                .insert(account_id.to_string(), pin.clone());
            Ok(())
        }

        fn clear_account_pin(&self, account_id: &str) -> Result<(), ButterfinError> {
            if !self.accounts.lock().unwrap().contains_key(account_id) {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown account: {account_id}"),
                });
            }
            self.pins.lock().unwrap().remove(account_id);
            Ok(())
        }

        fn remove_account(&self, account_id: &str) -> Result<(), ButterfinError> {
            if let Some((session, _)) = self.accounts.lock().unwrap().remove(account_id) {
                self.purge_account_state(account_id, &session.server_id, &session.user_id);
            } else {
                self.pins.lock().unwrap().remove(account_id);
                self.home_layouts.lock().unwrap().remove(account_id);
            }
            Ok(())
        }

        fn remove_server(&self, server_id: &str) -> Result<Vec<ActiveSession>, ButterfinError> {
            let server_info = self
                .servers
                .lock()
                .unwrap()
                .get(server_id)
                .map(|(server, _)| server.clone());
            let mut removed_entries: Vec<(u64, ActiveSession)> = {
                let mut accounts = self.accounts.lock().unwrap();
                let ids: Vec<String> = accounts
                    .iter()
                    .filter(|(_, (session, _))| session.server_id == server_id)
                    .map(|(id, _)| id.clone())
                    .collect();
                let pins = self.pins.lock().unwrap();
                ids.into_iter()
                    .filter_map(|id| {
                        let (mut session, ts) = accounts.remove(&id)?;
                        if let Some(ref server) = server_info {
                            session.server_name = server.server_name.clone();
                            if let Ok(url) = ServerUrl::parse(&server.server_url) {
                                session.server_url = url;
                            }
                        }
                        session.has_pin = pins.contains_key(&session.account_id);
                        Some((ts, session))
                    })
                    .collect()
            };
            removed_entries.sort_by(|(ts_a, a), (ts_b, b)| {
                ts_b.cmp(ts_a)
                    .then_with(|| a.username.cmp(&b.username))
                    .then_with(|| a.account_id.cmp(&b.account_id))
            });
            let removed_accounts: Vec<ActiveSession> =
                removed_entries.into_iter().map(|(_, s)| s).collect();
            for session in &removed_accounts {
                self.purge_account_state(&session.account_id, &session.server_id, &session.user_id);
            }
            self.library_views
                .lock()
                .unwrap()
                .retain(|(srv, _, _), _| srv != server_id);
            self.servers.lock().unwrap().remove(server_id);
            Ok(removed_accounts)
        }

        fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError> {
            Ok(self.cache.lock().unwrap().get(cache_key).cloned())
        }

        fn save_home_cache_if_current(
            &self,
            session: &ActiveSession,
            expected_layout: &HomeLayoutPreferences,
            cache_key: &str,
            feed: &HomeFeed,
        ) -> Result<bool, ButterfinError> {
            let session_matches = self
                .account_session(&session.account_id)?
                .is_some_and(|cur| {
                    cur.access_token == session.access_token && cur.server_url == session.server_url
                });
            if !session_matches {
                return Ok(false);
            }
            let current_layout = self
                .home_layouts
                .lock()
                .unwrap()
                .get(&session.account_id)
                .cloned()
                .unwrap_or_default();
            if current_layout != *expected_layout {
                return Ok(false);
            }
            self.cache
                .lock()
                .unwrap()
                .insert(cache_key.to_string(), feed.clone());
            Ok(true)
        }

        fn settings(&self) -> Result<AppSettings, ButterfinError> {
            *self.settings_reads.lock().unwrap() += 1;
            Ok(*self.settings.lock().unwrap())
        }

        fn save_settings(&self, settings: &AppSettings) -> Result<(), ButterfinError> {
            *self.settings.lock().unwrap() = *settings;
            Ok(())
        }

        fn library_view_preferences(
            &self,
            server_id: &str,
            user_id: &str,
        ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError> {
            let views = self.library_views.lock().unwrap();
            Ok(views
                .iter()
                .filter(|((srv, usr, _), _)| srv == server_id && usr == user_id)
                .map(|((_, _, library_id), prefs)| (library_id.clone(), prefs.clone()))
                .collect())
        }

        fn save_library_view_preferences(
            &self,
            server_id: &str,
            user_id: &str,
            library_id: &str,
            prefs: &LibraryViewPreferences,
        ) -> Result<(), ButterfinError> {
            let mut views = self.library_views.lock().unwrap();
            let key = (
                server_id.to_string(),
                user_id.to_string(),
                library_id.to_string(),
            );
            if *prefs == LibraryViewPreferences::default() {
                views.remove(&key);
            } else {
                views.insert(key, prefs.clone());
            }
            Ok(())
        }

        fn has_any_series_track_preferences(
            &self,
            account_id: &str,
        ) -> Result<bool, ButterfinError> {
            Ok(self
                .series_track_prefs
                .lock()
                .unwrap()
                .keys()
                .any(|(acc, _)| acc == account_id))
        }

        fn series_track_preference(
            &self,
            account_id: &str,
            series_id: &str,
        ) -> Result<Option<SeriesTrackPreference>, ButterfinError> {
            Ok(self
                .series_track_prefs
                .lock()
                .unwrap()
                .get(&(account_id.to_string(), series_id.to_string()))
                .cloned())
        }

        fn save_series_track_preference(
            &self,
            account_id: &str,
            series_id: &str,
            pref: &SeriesTrackPreference,
        ) -> Result<(), ButterfinError> {
            let normalized = pref.normalized();
            let mut prefs = self.series_track_prefs.lock().unwrap();
            let key = (account_id.to_string(), series_id.to_string());
            if normalized.is_empty() {
                prefs.remove(&key);
            } else {
                prefs.insert(key, normalized);
            }
            Ok(())
        }

        fn clear_series_track_preference(
            &self,
            account_id: &str,
            series_id: &str,
        ) -> Result<(), ButterfinError> {
            self.series_track_prefs
                .lock()
                .unwrap()
                .remove(&(account_id.to_string(), series_id.to_string()));
            Ok(())
        }

        fn home_layout_preferences(
            &self,
            account_id: &str,
        ) -> Result<Option<HomeLayoutPreferences>, ButterfinError> {
            Ok(self.home_layouts.lock().unwrap().get(account_id).cloned())
        }

        fn save_home_layout_preferences(
            &self,
            account_id: &str,
            prefs: &HomeLayoutPreferences,
        ) -> Result<(), ButterfinError> {
            let account = self
                .accounts
                .lock()
                .unwrap()
                .get(account_id)
                .map(|(session, _)| (session.server_id.clone(), session.user_id.clone()));
            let Some((server_id, user_id)) = account else {
                return Err(ButterfinError::InvalidInput {
                    reason: format!("unknown account: {account_id}"),
                });
            };
            self.home_layouts
                .lock()
                .unwrap()
                .insert(account_id.to_string(), prefs.clone());
            let prefix = format!("{server_id}:{user_id}:");
            self.cache
                .lock()
                .unwrap()
                .retain(|key, _| !key.starts_with(&prefix));
            Ok(())
        }

        fn clear_home_layout_preferences(&self, account_id: &str) -> Result<(), ButterfinError> {
            self.home_layouts.lock().unwrap().remove(account_id);
            if let Some((server_id, user_id)) = self
                .accounts
                .lock()
                .unwrap()
                .get(account_id)
                .map(|(session, _)| (session.server_id.clone(), session.user_id.clone()))
            {
                let prefix = format!("{server_id}:{user_id}:");
                self.cache
                    .lock()
                    .unwrap()
                    .retain(|key, _| !key.starts_with(&prefix));
            }
            Ok(())
        }

        fn download_summaries_for_account(
            &self,
            _: &str,
        ) -> Result<Vec<DownloadSummaryRow>, ButterfinError> {
            Ok(Vec::new())
        }
        fn downloads_for_account(&self, _: &str) -> Result<Vec<StoredDownload>, ButterfinError> {
            Ok(Vec::new())
        }
        fn downloads_for_series(
            &self,
            _: &str,
            _: &str,
        ) -> Result<Vec<StoredDownload>, ButterfinError> {
            Ok(Vec::new())
        }
        fn completed_reconcile_rows(&self) -> Result<Vec<ReconcileDownloadRow>, ButterfinError> {
            Ok(Vec::new())
        }
        fn download_by_id(&self, _: &str) -> Result<Option<StoredDownload>, ButterfinError> {
            Ok(None)
        }
        fn download_for_item(
            &self,
            _: &str,
            _: &str,
        ) -> Result<Option<StoredDownload>, ButterfinError> {
            Ok(None)
        }
        fn next_queued_download_id(&self, _: &str) -> Result<Option<String>, ButterfinError> {
            Ok(None)
        }
        fn all_download_ids(&self) -> Result<Vec<String>, ButterfinError> {
            Ok(Vec::new())
        }
        fn download_ids_for_account(&self, _: &str) -> Result<Vec<String>, ButterfinError> {
            Ok(Vec::new())
        }
        fn download_ids_for_server(&self, _: &str) -> Result<Vec<String>, ButterfinError> {
            Ok(Vec::new())
        }
        fn upsert_downloads(&self, _: &[StoredDownload]) -> Result<Vec<String>, ButterfinError> {
            Ok(Vec::new())
        }
        fn update_download_status(
            &self,
            _: &str,
            _: DownloadStatus,
            _: DownloadStatus,
            _: Option<DownloadFailureReason>,
        ) -> Result<bool, ButterfinError> {
            Ok(false)
        }
        fn set_account_downloads_paused(&self, _: &str, _: bool) -> Result<u32, ButterfinError> {
            Ok(0)
        }
        fn update_download_transfer_progress(
            &self,
            _: &str,
            _: &DownloadTransferProgress,
        ) -> Result<bool, ButterfinError> {
            Ok(false)
        }
        fn mark_download_completed(
            &self,
            _: &str,
            _: &str,
            _: u64,
            _: &str,
            _: bool,
            _: &OfflineItemSnapshot,
        ) -> Result<bool, ButterfinError> {
            Ok(false)
        }
        fn clear_download_poster(&self, _: &str) -> Result<(), ButterfinError> {
            Ok(())
        }
        fn update_download_playback_state(
            &self,
            _: &str,
            _: &str,
            _: u64,
            _: bool,
            _: bool,
        ) -> Result<(), ButterfinError> {
            Ok(())
        }
        fn record_offline_playback(&self, _: &PendingPlaybackReport) -> Result<(), ButterfinError> {
            Ok(())
        }
        fn apply_server_playback_state_if_unchanged(
            &self,
            _: &str,
            _: &str,
            _: i64,
            _: u64,
            _: bool,
        ) -> Result<bool, ButterfinError> {
            Ok(false)
        }
        fn reset_stale_downloading_to_queued(&self, _: &[String]) -> Result<u32, ButterfinError> {
            Ok(0)
        }
        fn reorder_downloads(&self, _: &str, _: &[String]) -> Result<(), ButterfinError> {
            Ok(())
        }
        fn delete_downloads(
            &self,
            _: DownloadDeleteQuery<'_>,
        ) -> Result<Vec<String>, ButterfinError> {
            Ok(Vec::new())
        }
        fn pending_playback_reports(&self) -> Result<Vec<PendingPlaybackReport>, ButterfinError> {
            Ok(Vec::new())
        }
        fn delete_pending_playback_report(
            &self,
            _: &str,
            _: &str,
            _: Option<i64>,
        ) -> Result<(), ButterfinError> {
            Ok(())
        }
    }

    type RecordedRemotePlay = (String, String, Option<u64>, Option<String>);
    type RecordedRemotePlaystate = (String, RemotePlaystateCommand, Option<u64>);

    #[derive(Default)]
    struct FakeServer {
        discovered: Mutex<Vec<DiscoveredServer>>,
        discovered_targets: Mutex<Vec<Vec<std::net::Ipv4Addr>>>,
        ping_error: Mutex<Option<ButterfinError>>,
        ping_overrides: Mutex<HashMap<String, Result<ServerInfo, ButterfinError>>>,
        probe_overrides: Mutex<HashMap<String, Result<ServerInfo, ButterfinError>>>,
        probe_calls: Mutex<Vec<(String, Duration)>>,
        request_errors_by_url: Mutex<HashMap<String, ButterfinError>>,
        home_urls: Mutex<Vec<String>>,
        playback_urls: Mutex<Vec<String>>,
        language_pref_urls: Mutex<Vec<String>>,
        auth_overrides: Mutex<HashMap<(String, String), ActiveSession>>,
        logout_calls: Mutex<Vec<(String, String, String)>>,
        logout_error: Mutex<Option<ButterfinError>>,
        logout_delay: Mutex<Option<std::time::Duration>>,
        logout_started: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
        logout_release: Mutex<Option<tokio::sync::oneshot::Receiver<()>>>,
        quick_connect_enabled: Mutex<Option<Result<bool, ButterfinError>>>,
        public_users: Mutex<Option<Result<Vec<PublicUser>, ButterfinError>>>,
        quick_connect_status: Mutex<Option<QuickConnectStatus>>,
        quick_connect_authorize_calls: Mutex<Vec<(String, String, String)>>,
        quick_connect_authorize_results:
            Mutex<HashMap<String, Result<QuickConnectAuthorizeOutcome, ButterfinError>>>,
        quick_connect_authorize_default:
            Mutex<Option<Result<QuickConnectAuthorizeOutcome, ButterfinError>>>,
        home_feed: Mutex<Option<HomeFeed>>,
        home_widths: Mutex<Vec<ImageWidths>>,
        home_layouts: Mutex<Vec<HomeLayoutPreferences>>,
        home_started: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
        home_release: Mutex<Option<tokio::sync::oneshot::Receiver<()>>>,
        favorites_requests: Mutex<Vec<(bool, ImageWidths)>>,
        idle_backdrops_requests: Mutex<Vec<(u32, ImageWidths)>>,
        library_filter_requests: Mutex<Vec<(String, String, String, LibraryKind)>>,
        library_filter_started: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
        library_filter_release: Mutex<Option<tokio::sync::oneshot::Receiver<()>>>,
        collection_requests: Mutex<Vec<String>>,
        genre_requests: Mutex<Vec<GenreQuery>>,
        search_queries: Mutex<Vec<SearchQuery>>,
        playback_plan: Mutex<Option<PlaybackPlan>>,
        playback_plans_by_item: Mutex<HashMap<String, PlaybackPlan>>,
        playback_requests: Mutex<Vec<PlaybackRequest>>,
        playback_widths: Mutex<Vec<ImageWidths>>,
        reported: Mutex<Vec<PlaybackReport>>,
        remote_subtitle_results: Mutex<Vec<RemoteSubtitleResult>>,
        remote_subtitle_search_calls: Mutex<Vec<(String, RemoteSubtitleQuery)>>,
        remote_subtitle_download_calls: Mutex<Vec<(String, String, String)>>,
        played_updates: Mutex<Vec<(String, bool)>>,
        favorite_updates: Mutex<Vec<(String, bool)>>,
        cleared_resume_items: Mutex<Vec<String>>,
        clear_resume_progress_error: Mutex<Option<ButterfinError>>,
        language_prefs: Mutex<LanguagePreferences>,
        language_prefs_error: Mutex<Option<ButterfinError>>,
        language_updates: Mutex<Vec<LanguagePreferences>>,
        languages_requests: Mutex<Vec<(String, String)>>,
        languages_started: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
        languages_release: Mutex<Option<tokio::sync::oneshot::Receiver<()>>>,
        can_scan: Mutex<bool>,
        can_scan_requests: Mutex<Vec<(String, String)>>,
        can_scan_started: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
        can_scan_release: Mutex<Option<tokio::sync::oneshot::Receiver<()>>>,
        scan_triggers: Mutex<Vec<Option<String>>>,
        scan_status: Mutex<LibraryScanStatus>,
        remote_sessions: Mutex<Vec<RemoteSession>>,
        remote_play_calls: Mutex<Vec<RecordedRemotePlay>>,
        remote_playstate_calls: Mutex<Vec<RecordedRemotePlaystate>>,
        remote_command_calls: Mutex<Vec<(String, RemoteGeneralCommand)>>,
        remote_stale_session_ids: Mutex<Vec<String>>,
    }

    impl MediaServer for FakeServer {
        async fn discover_servers(
            &self,
            broadcast_targets: &[std::net::Ipv4Addr],
        ) -> Vec<DiscoveredServer> {
            self.discovered_targets
                .lock()
                .unwrap()
                .push(broadcast_targets.to_vec());
            self.discovered.lock().unwrap().clone()
        }

        async fn ping(&self, server_url: &ServerUrl) -> Result<ServerInfo, ButterfinError> {
            if let Some(result) = self
                .ping_overrides
                .lock()
                .unwrap()
                .get(server_url.as_str())
                .cloned()
            {
                return result;
            }
            if let Some(err) = self.ping_error.lock().unwrap().clone() {
                return Err(err);
            }
            Ok(ServerInfo {
                id: "srv-1".into(),
                server_name: format!("Server at {}", server_url.as_str()),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            })
        }

        async fn probe(
            &self,
            server_url: &ServerUrl,
            timeout: Duration,
        ) -> Result<ServerInfo, ButterfinError> {
            self.probe_calls
                .lock()
                .unwrap()
                .push((server_url.as_str().to_string(), timeout));
            if let Some(result) = self
                .probe_overrides
                .lock()
                .unwrap()
                .get(server_url.as_str())
                .cloned()
            {
                return result;
            }
            self.ping(server_url).await
        }

        async fn quick_connect_enabled(
            &self,
            _server_url: &ServerUrl,
        ) -> Result<bool, ButterfinError> {
            self.quick_connect_enabled
                .lock()
                .unwrap()
                .clone()
                .unwrap_or(Ok(true))
        }

        async fn public_users(
            &self,
            _server_url: &ServerUrl,
        ) -> Result<Vec<PublicUser>, ButterfinError> {
            self.public_users
                .lock()
                .unwrap()
                .clone()
                .unwrap_or_else(|| {
                    Ok(vec![PublicUser {
                        id: "usr-1".into(),
                        name: "Alice".into(),
                        avatar_url: None,
                    }])
                })
        }

        async fn initiate_quick_connect(
            &self,
            _server_url: &ServerUrl,
            _identity: &DeviceIdentity,
        ) -> Result<QuickConnectSession, ButterfinError> {
            Ok(QuickConnectSession {
                secret: "sec-123".into(),
                code: "654321".into(),
            })
        }

        async fn poll_quick_connect(
            &self,
            _server_url: &ServerUrl,
            _secret: &str,
        ) -> Result<QuickConnectStatus, ButterfinError> {
            Ok(self
                .quick_connect_status
                .lock()
                .unwrap()
                .unwrap_or(QuickConnectStatus::Pending))
        }

        async fn authenticate_quick_connect(
            &self,
            server_url: &ServerUrl,
            _identity: &DeviceIdentity,
            secret: &str,
        ) -> Result<ActiveSession, ButterfinError> {
            Ok(make_test_session(
                "srv-1",
                "Home Jellyfin",
                server_url.as_str(),
                "usr-qc",
                &format!("qc-{secret}"),
                None,
                "tok-qc",
            ))
        }

        async fn authorize_quick_connect(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            code: &str,
        ) -> Result<QuickConnectAuthorizeOutcome, ButterfinError> {
            self.quick_connect_authorize_calls.lock().unwrap().push((
                session.server_url.as_str().to_string(),
                session.user_id.clone(),
                code.to_string(),
            ));
            if let Some(result) = self
                .quick_connect_authorize_results
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return result;
            }
            self.quick_connect_authorize_default
                .lock()
                .unwrap()
                .clone()
                .unwrap_or(Ok(QuickConnectAuthorizeOutcome::Authorized))
        }

        async fn authenticate(
            &self,
            server_url: &ServerUrl,
            _identity: &DeviceIdentity,
            username: &str,
            _password: &str,
        ) -> Result<ActiveSession, ButterfinError> {
            if let Some(custom) = self
                .auth_overrides
                .lock()
                .unwrap()
                .get(&(server_url.as_str().to_string(), username.to_string()))
                .cloned()
            {
                return Ok(custom);
            }
            Ok(make_test_session(
                "srv-1",
                "Home Jellyfin",
                server_url.as_str(),
                "usr-1",
                username,
                None,
                "tok-123",
            ))
        }

        async fn logout(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
        ) -> Result<(), ButterfinError> {
            self.logout_calls.lock().unwrap().push((
                session.server_url.as_str().to_string(),
                session.user_id.clone(),
                session.access_token.clone(),
            ));
            if let Some(started) = self.logout_started.lock().unwrap().take() {
                started.send(()).unwrap();
            }
            let release = self.logout_release.lock().unwrap().take();
            if let Some(rx) = release {
                rx.await.unwrap();
            }
            let delay = *self.logout_delay.lock().unwrap();
            if let Some(duration) = delay {
                tokio::time::sleep(duration).await;
            }
            if let Some(err) = self.logout_error.lock().unwrap().clone() {
                return Err(err);
            }
            Ok(())
        }

        async fn home(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            widths: ImageWidths,
            layout: &HomeLayoutPreferences,
        ) -> Result<HomeFeed, ButterfinError> {
            self.home_urls
                .lock()
                .unwrap()
                .push(session.server_url.as_str().to_string());
            self.home_layouts.lock().unwrap().push(layout.clone());
            if let Some(err) = self
                .request_errors_by_url
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return Err(err);
            }
            self.home_widths.lock().unwrap().push(widths);
            if let Some(started) = self.home_started.lock().unwrap().take() {
                started.send(()).unwrap();
            }
            let release = self.home_release.lock().unwrap().take();
            if let Some(rx) = release {
                rx.await.unwrap();
            }
            Ok(self.home_feed.lock().unwrap().clone().unwrap_or(HomeFeed {
                libraries: vec![LibrarySummary {
                    id: "lib-1".into(),
                    name: "Movies".into(),
                    kind: LibraryKind::Movies,
                }],
                rails: vec![MediaRail {
                    id: "continue-watching".into(),
                    kind: RailKind::ContinueWatching,
                    items: vec![sample_card("mov-1")],
                }],
                is_offline: false,
            }))
        }

        async fn favorites(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            unwatched_only: bool,
            widths: ImageWidths,
        ) -> Result<FavoritesFeed, ButterfinError> {
            self.favorites_requests
                .lock()
                .unwrap()
                .push((unwatched_only, widths));
            Ok(FavoritesFeed {
                movies: vec![sample_card("fav-mov-1")],
                series: Vec::new(),
                episodes: Vec::new(),
            })
        }

        async fn idle_backdrops(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            limit: u32,
            widths: ImageWidths,
        ) -> Result<Vec<IdleBackdropItem>, ButterfinError> {
            self.idle_backdrops_requests
                .lock()
                .unwrap()
                .push((limit, widths));
            Ok(vec![IdleBackdropItem {
                id: "idle-1".into(),
                title: "Dune".into(),
                year: Some(2021),
                backdrop_url: "https://jf.local/Items/idle-1/Images/Backdrop/0?maxWidth=1280"
                    .into(),
                logo_url: Some(
                    "https://jf.local/Items/idle-1/Images/Logo?maxWidth=600&quality=90&format=webp&tag=l1"
                        .into(),
                ),
            }])
        }

        async fn library_page(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            query: &LibraryQuery,
            _widths: ImageWidths,
        ) -> Result<LibraryPage, ButterfinError> {
            Ok(LibraryPage {
                items: vec![sample_card(query.library_id.as_str())],
                total_count: 10,
                next_start_index: Some(query.start_index + 1),
            })
        }

        async fn library_filters(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            library_id: &ItemId,
            library_kind: LibraryKind,
        ) -> Result<LibraryFilterOptions, ButterfinError> {
            self.library_filter_requests.lock().unwrap().push((
                session.server_id.clone(),
                session.user_id.clone(),
                library_id.as_str().to_string(),
                library_kind,
            ));
            if let Some(started) = self.library_filter_started.lock().unwrap().take() {
                started.send(()).unwrap();
            }
            let release = self.library_filter_release.lock().unwrap().take();
            if let Some(rx) = release {
                rx.await.unwrap();
            }
            Ok(LibraryFilterOptions {
                genres: vec!["Drama".into(), "Sci-Fi".into()],
                years: vec![2024, 2021],
                official_ratings: vec!["PG-13".into()],
                tags: vec![format!(
                    "{}:{}:{}:{library_kind:?}",
                    session.server_id,
                    session.user_id,
                    library_id.as_str()
                )],
            })
        }

        async fn collection_items(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            collection_id: &ItemId,
            _widths: ImageWidths,
        ) -> Result<Vec<MediaCard>, ButterfinError> {
            self.collection_requests
                .lock()
                .unwrap()
                .push(collection_id.as_str().to_string());
            Ok(vec![sample_card("col-item-1")])
        }

        async fn genre_items(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            query: &GenreQuery,
            _widths: ImageWidths,
        ) -> Result<Vec<MediaCard>, ButterfinError> {
            self.genre_requests.lock().unwrap().push(query.clone());
            Ok(vec![sample_card("genre-item-1")])
        }

        async fn series(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            series_id: &ItemId,
            _widths: ImageWidths,
        ) -> Result<SeriesOverview, ButterfinError> {
            Ok(SeriesOverview {
                id: series_id.as_str().into(),
                title: "Andor".into(),
                metadata: ItemMetadata::default(),
                overview: None,
                backdrop_url: None,
                seasons: Vec::new(),
                selected_season_id: None,
                focus_episode_id: None,
                episodes: Vec::new(),
                saved_track_preference: None,
            })
        }

        async fn season_episodes(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            _series_id: &ItemId,
            _season_id: &ItemId,
            _widths: ImageWidths,
        ) -> Result<Vec<EpisodeItem>, ButterfinError> {
            Ok(Vec::new())
        }

        async fn detail(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
            _widths: ImageWidths,
        ) -> Result<ItemDetail, ButterfinError> {
            Ok(ItemDetail {
                id: item_id.as_str().into(),
                title: "Dune".into(),
                subtitle: Some(ItemSubtitle::Year { year: 2021 }),
                metadata: ItemMetadata {
                    year: Some(2021),
                    runtime_minutes: Some(155),
                    community_rating: None,
                    critic_rating: None,
                    official_rating: None,
                },
                overview: None,
                tagline: None,
                genres: Vec::new(),
                directors: Vec::new(),
                writers: Vec::new(),
                cast: Vec::new(),
                media_badges: MediaBadges::default(),
                media_versions: Vec::new(),
                kind: MediaKind::Movie,
                backdrop_url: None,
                poster_url: None,
                series_id: None,
                series_name: None,
                progress_fraction: None,
                can_start_over: false,
                is_played: false,
                is_favorite: false,
                resume_position_ms: 0,
                similar: Vec::new(),
                extras: Vec::new(),
                local_trailer_id: None,
            })
        }

        async fn set_played(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
            played: bool,
        ) -> Result<(), ButterfinError> {
            self.played_updates
                .lock()
                .unwrap()
                .push((item_id.as_str().to_string(), played));
            Ok(())
        }

        async fn set_favorite(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
            favorite: bool,
        ) -> Result<(), ButterfinError> {
            self.favorite_updates
                .lock()
                .unwrap()
                .push((item_id.as_str().to_string(), favorite));
            Ok(())
        }

        async fn clear_resume_progress(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
        ) -> Result<(), ButterfinError> {
            self.cleared_resume_items
                .lock()
                .unwrap()
                .push(item_id.as_str().to_string());
            if let Some(err) = self.clear_resume_progress_error.lock().unwrap().clone() {
                return Err(err);
            }
            Ok(())
        }

        async fn search(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            query: &SearchQuery,
            _widths: ImageWidths,
        ) -> Result<Vec<MediaCard>, ButterfinError> {
            self.search_queries.lock().unwrap().push(query.clone());
            Ok(vec![sample_card("found-1")])
        }

        async fn playback(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            request: &PlaybackRequest,
            widths: ImageWidths,
        ) -> Result<PlaybackPlan, ButterfinError> {
            self.playback_urls
                .lock()
                .unwrap()
                .push(session.server_url.as_str().to_string());
            if let Some(err) = self
                .request_errors_by_url
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return Err(err);
            }
            self.playback_requests.lock().unwrap().push(request.clone());
            self.playback_widths.lock().unwrap().push(widths);
            let mut plan = self
                .playback_plans_by_item
                .lock()
                .unwrap()
                .get(request.item_id.as_str())
                .cloned()
                .or_else(|| self.playback_plan.lock().unwrap().clone())
                .unwrap_or(PlaybackPlan {
                    item_id: request.item_id.as_str().into(),
                    media_source_id: "src-1".into(),
                    play_session_id: "ps-1".into(),
                    title: "Dune".into(),
                    subtitle: Some(ItemSubtitle::Year { year: 2021 }),
                    stream_url: "https://jf.local/Videos/mov-1/stream".into(),
                    auth_header: "MediaBrowser ...".into(),
                    mode: PlaybackMode::OnlineDirectPlay,
                    resume_position_ms: 95_000,
                    duration_ms: Some(9_300_000),
                    audio_tracks: Vec::new(),
                    subtitle_tracks: Vec::new(),
                    previous_episode: None,
                    next_episode: None,
                    selected_audio_index: request.audio_stream_index,
                    selected_subtitle: request.subtitle_selection.unwrap_or(SubtitleSelection::Off),
                    max_bitrate_bps: request.max_bitrate_bps,
                    bitrate_options: crate::domain::presentation::default_bitrate_options(),
                    media_versions: Vec::new(),
                    media_info: MediaStreamInfo::default(),
                    trickplay: None,
                    chapters: Vec::new(),
                    segments: Vec::new(),
                    artwork_url: None,
                    media_kind: Some(MediaKind::Movie),
                    series_id: None,
                });
            if let Some(audio_idx) = request.audio_stream_index {
                plan.selected_audio_index = Some(audio_idx);
            }
            if let Some(subtitle) = request.subtitle_selection {
                plan.selected_subtitle = subtitle;
            }
            Ok(plan)
        }

        async fn report_playback(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            report: &PlaybackReport,
        ) -> Result<(), ButterfinError> {
            self.reported.lock().unwrap().push(report.clone());
            Ok(())
        }

        async fn search_remote_subtitles(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            query: &RemoteSubtitleQuery,
        ) -> Result<Vec<RemoteSubtitleResult>, ButterfinError> {
            self.remote_subtitle_search_calls
                .lock()
                .unwrap()
                .push((session.server_url.as_str().to_string(), query.clone()));
            if let Some(err) = self
                .request_errors_by_url
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return Err(err);
            }
            Ok(self.remote_subtitle_results.lock().unwrap().clone())
        }

        async fn download_remote_subtitle(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
            subtitle_id: &str,
        ) -> Result<(), ButterfinError> {
            self.remote_subtitle_download_calls.lock().unwrap().push((
                session.server_url.as_str().to_string(),
                item_id.as_str().to_string(),
                subtitle_id.to_string(),
            ));
            if let Some(err) = self
                .request_errors_by_url
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return Err(err);
            }
            Ok(())
        }

        async fn user_language_preferences(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
        ) -> Result<LanguagePreferences, ButterfinError> {
            self.language_pref_urls
                .lock()
                .unwrap()
                .push(session.server_url.as_str().to_string());
            if let Some(err) = self
                .request_errors_by_url
                .lock()
                .unwrap()
                .get(session.server_url.as_str())
                .cloned()
            {
                return Err(err);
            }
            if let Some(err) = self.language_prefs_error.lock().unwrap().clone() {
                return Err(err);
            }
            Ok(self.language_prefs.lock().unwrap().clone())
        }

        async fn update_user_language_preferences(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            preferences: &LanguagePreferences,
        ) -> Result<LanguagePreferences, ButterfinError> {
            *self.language_prefs.lock().unwrap() = preferences.clone();
            self.language_updates
                .lock()
                .unwrap()
                .push(preferences.clone());
            Ok(preferences.clone())
        }

        async fn languages(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
        ) -> Result<Vec<LanguageOption>, ButterfinError> {
            self.languages_requests
                .lock()
                .unwrap()
                .push((session.server_id.clone(), session.user_id.clone()));
            if let Some(started) = self.languages_started.lock().unwrap().take() {
                started.send(()).unwrap();
            }
            let release = self.languages_release.lock().unwrap().take();
            if let Some(rx) = release {
                rx.await.unwrap();
            }
            Ok(vec![
                LanguageOption {
                    code: "eng".into(),
                    display_name: "English".into(),
                },
                LanguageOption {
                    code: "jpn".into(),
                    display_name: format!("Japanese ({}:{})", session.server_id, session.user_id),
                },
            ])
        }

        async fn can_scan_libraries(
            &self,
            session: &ActiveSession,
            _identity: &DeviceIdentity,
        ) -> Result<bool, ButterfinError> {
            self.can_scan_requests
                .lock()
                .unwrap()
                .push((session.server_id.clone(), session.user_id.clone()));
            if let Some(started) = self.can_scan_started.lock().unwrap().take() {
                started.send(()).unwrap();
            }
            let release = self.can_scan_release.lock().unwrap().take();
            if let Some(rx) = release {
                rx.await.unwrap();
            }
            Ok(*self.can_scan.lock().unwrap())
        }

        async fn trigger_library_scan(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            library_id: Option<&ItemId>,
        ) -> Result<(), ButterfinError> {
            self.scan_triggers
                .lock()
                .unwrap()
                .push(library_id.map(|id| id.as_str().to_string()));
            Ok(())
        }

        async fn library_scan_status(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
        ) -> Result<LibraryScanStatus, ButterfinError> {
            Ok(self.scan_status.lock().unwrap().clone())
        }

        async fn list_remote_sessions(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            _widths: ImageWidths,
        ) -> Result<Vec<RemoteSession>, ButterfinError> {
            Ok(self.remote_sessions.lock().unwrap().clone())
        }

        async fn send_remote_play(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            target_session_id: &str,
            item_id: &ItemId,
            start_position_ms: Option<u64>,
            media_source_id: Option<&str>,
        ) -> Result<(), ButterfinError> {
            self.remote_play_calls.lock().unwrap().push((
                target_session_id.to_string(),
                item_id.as_str().to_string(),
                start_position_ms,
                media_source_id.map(str::to_owned),
            ));
            if self
                .remote_stale_session_ids
                .lock()
                .unwrap()
                .iter()
                .any(|stale| stale == target_session_id)
            {
                return Err(ButterfinError::Http {
                    status: 404,
                    reason: "session expired".into(),
                });
            }
            Ok(())
        }

        async fn send_remote_playstate(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            target_session_id: &str,
            command: RemotePlaystateCommand,
            seek_position_ms: Option<u64>,
        ) -> Result<(), ButterfinError> {
            self.remote_playstate_calls.lock().unwrap().push((
                target_session_id.to_string(),
                command,
                seek_position_ms,
            ));
            if self
                .remote_stale_session_ids
                .lock()
                .unwrap()
                .iter()
                .any(|stale| stale == target_session_id)
            {
                return Err(ButterfinError::Http {
                    status: 400,
                    reason: "stale session".into(),
                });
            }
            Ok(())
        }

        async fn send_remote_command(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            target_session_id: &str,
            command: RemoteGeneralCommand,
        ) -> Result<(), ButterfinError> {
            self.remote_command_calls
                .lock()
                .unwrap()
                .push((target_session_id.to_string(), command));
            if self
                .remote_stale_session_ids
                .lock()
                .unwrap()
                .iter()
                .any(|stale| stale == target_session_id)
            {
                return Err(ButterfinError::Http {
                    status: 404,
                    reason: "stale session".into(),
                });
            }
            Ok(())
        }

        async fn download_plan(
            &self,
            _: &ActiveSession,
            _: &DeviceIdentity,
            _: &DownloadPlanRequest,
            _: ImageWidths,
        ) -> Result<ServerDownloadPlan, ButterfinError> {
            Err(ButterfinError::Storage {
                reason: "unused".into(),
            })
        }
        async fn series_download_candidates(
            &self,
            _: &ActiveSession,
            _: &DeviceIdentity,
            _: &ItemId,
            _: Option<&ItemId>,
            _: HdrCapabilities,
            _: &AudioCodecPreference,
            _: &VideoCodecPreference,
        ) -> Result<Vec<SeriesDownloadCandidate>, ButterfinError> {
            Ok(Vec::new())
        }
        async fn stop_active_encoding(
            &self,
            _: &ActiveSession,
            _: &DeviceIdentity,
            _: &str,
        ) -> Result<(), ButterfinError> {
            Ok(())
        }
        async fn items_user_data(
            &self,
            _: &ActiveSession,
            _: &DeviceIdentity,
            _: &[String],
        ) -> Result<HashMap<String, ServerItemUserData>, ButterfinError> {
            Ok(HashMap::new())
        }
        async fn update_item_resume_position(
            &self,
            _: &ActiveSession,
            _: &DeviceIdentity,
            _: &ItemId,
            _: u64,
        ) -> Result<(), ButterfinError> {
            Ok(())
        }
        async fn fetch_download_bytes(
            &self,
            _: &str,
            _: Option<&str>,
            _: &mut watch::Receiver<bool>,
        ) -> Result<Vec<u8>, TransferError> {
            Err(TransferError::NotFound {
                reason: "unused".into(),
            })
        }
        async fn stream_download_file<'a>(
            &'a self,
            _: StreamFileRequest<'a>,
            _: &'a mut watch::Receiver<bool>,
            _: TransferProgressCallback<'a>,
        ) -> Result<StreamFileOutcome, TransferError> {
            Err(TransferError::NotFound {
                reason: "unused".into(),
            })
        }
    }

    fn sample_card(id: &str) -> MediaCard {
        MediaCard {
            id: id.into(),
            title: "Dune".into(),
            subtitle: Some(ItemSubtitle::Year { year: 2021 }),
            metadata: ItemMetadata {
                year: Some(2021),
                runtime_minutes: Some(155),
                community_rating: None,
                critic_rating: None,
                official_rating: None,
            },
            overview: None,
            badge: None,
            kind: MediaKind::Movie,
            aspect: CardAspect::Poster,
            click_action: CardClickAction::Play,
            series_id: None,
            series_name: None,
            image_url: None,
            backdrop_url: None,
            progress_fraction: None,
            can_resume: false,
            is_played: false,
            is_favorite: false,
        }
    }

    fn test_identity() -> DeviceIdentity {
        DeviceIdentity::new("dev-1".into(), "Shield TV".into())
    }

    #[tokio::test]
    async fn auth_service_signs_in_and_out_and_validates_inputs() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(server, store, test_identity());

        assert!(auth.session().unwrap().is_none());
        assert!(auth.ping("not-a-url").await.is_err());
        assert!(auth.sign_in("https://jf.local", "   ", "pw").await.is_err());

        let info = auth.ping("https://jf.local/").await.unwrap();
        assert_eq!(info.server_name, "Server at https://jf.local");

        let summary = auth
            .sign_in("https://jf.local/", " alice ", "pw")
            .await
            .unwrap();
        assert_eq!(summary.server_url, "https://jf.local");
        assert_eq!(summary.username, "alice");
        assert_eq!(auth.session().unwrap(), Some(summary));

        auth.sign_out().await.unwrap();
        assert!(auth.session().unwrap().is_none());
    }

    #[tokio::test]
    async fn auth_service_manages_multi_account_switching_best_effort_logout_and_server_removal() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        let alice = make_test_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-1",
            "Alice",
            Some("https://home.local/Users/usr-1/Images/Primary?tag=a1"),
            "tok-alice",
        );
        let bob = make_test_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-2",
            "Bob",
            None,
            "tok-bob",
        );
        let carol = make_test_session(
            "srv-2",
            "Cabin",
            "https://cabin.local",
            "usr-3",
            "Carol",
            Some("https://cabin.local/Users/usr-3/Images/Primary?tag=c1"),
            "tok-carol",
        );
        {
            let mut overrides = server.auth_overrides.lock().unwrap();
            overrides.insert(("https://home.local".into(), "Alice".into()), alice.clone());
            overrides.insert(("https://home.local".into(), "Bob".into()), bob.clone());
            overrides.insert(
                ("https://cabin.local".into(), "Carol".into()),
                carol.clone(),
            );
        }

        let alice_summary = auth
            .sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        assert_eq!(alice_summary.account_id, "srv-1:usr-1");
        assert_eq!(
            alice_summary.avatar_url.as_deref(),
            Some("https://home.local/Users/usr-1/Images/Primary?tag=a1")
        );
        catalog.refresh_home().await.unwrap();

        auth.sign_in("https://home.local", "Bob", "pw")
            .await
            .unwrap();
        catalog.refresh_home().await.unwrap();

        auth.sign_in("https://cabin.local", "Carol", "pw")
            .await
            .unwrap();
        catalog.refresh_home().await.unwrap();

        assert_eq!(
            auth.saved_accounts()
                .unwrap()
                .iter()
                .map(|a| (a.account_id.as_str(), a.is_active))
                .collect::<Vec<_>>(),
            vec![
                ("srv-2:usr-3", true),
                ("srv-1:usr-2", false),
                ("srv-1:usr-1", false),
            ]
        );
        assert_eq!(
            auth.saved_servers()
                .unwrap()
                .iter()
                .map(|s| s.server_id.as_str())
                .collect::<Vec<_>>(),
            vec!["srv-2", "srv-1"]
        );

        assert!(matches!(
            auth.switch_account("   "),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            auth.switch_account("srv-1:missing"),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let switched = auth.switch_account(" srv-1:usr-1 ").unwrap();
        assert_eq!(switched, alice_summary);
        assert_eq!(
            auth.saved_accounts()
                .unwrap()
                .iter()
                .map(|a| (a.account_id.as_str(), a.is_active))
                .collect::<Vec<_>>(),
            vec![
                ("srv-1:usr-1", true),
                ("srv-2:usr-3", false),
                ("srv-1:usr-2", false),
            ]
        );

        *server.logout_error.lock().unwrap() = Some(ButterfinError::Network {
            reason: "offline".into(),
        });
        auth.sign_out().await.unwrap();
        assert_eq!(auth.session().unwrap(), None);
        assert_eq!(
            *server.logout_calls.lock().unwrap(),
            vec![(
                "https://home.local".into(),
                "usr-1".into(),
                "tok-alice".into()
            )]
        );
        assert_eq!(
            auth.saved_accounts()
                .unwrap()
                .iter()
                .map(|a| (a.account_id.as_str(), a.is_active))
                .collect::<Vec<_>>(),
            vec![("srv-2:usr-3", false), ("srv-1:usr-2", false)]
        );

        auth.switch_account("srv-1:usr-2").unwrap();
        assert!(catalog.cached_home().unwrap().is_some());

        *server.logout_error.lock().unwrap() = Some(ButterfinError::Auth {
            reason: "authentication failed (HTTP 401)".into(),
        });
        assert!(matches!(
            auth.remove_account("   ").await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        auth.remove_account("srv-2:usr-3").await.unwrap();
        assert_eq!(auth.session().unwrap().unwrap().account_id, "srv-1:usr-2");
        assert!(catalog.cached_home().unwrap().is_some());
        assert_eq!(
            server.logout_calls.lock().unwrap().last().unwrap(),
            &(
                "https://cabin.local".into(),
                "usr-3".into(),
                "tok-carol".into()
            )
        );

        auth.sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        assert!(catalog.cached_home().unwrap().is_none());
        catalog.refresh_home().await.unwrap();

        *server.logout_error.lock().unwrap() = None;
        assert!(matches!(
            auth.remove_server("   ").await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        auth.remove_server("srv-1").await.unwrap();
        assert_eq!(auth.session().unwrap(), None);
        assert!(auth.saved_accounts().unwrap().is_empty());
        assert_eq!(
            auth.saved_servers()
                .unwrap()
                .iter()
                .map(|s| s.server_id.as_str())
                .collect::<Vec<_>>(),
            vec!["srv-2"]
        );
        let logout_tokens: Vec<String> = server
            .logout_calls
            .lock()
            .unwrap()
            .iter()
            .map(|(_, _, tok)| tok.clone())
            .collect();
        assert_eq!(logout_tokens.len(), 4);
        assert_eq!(&logout_tokens[..2], &["tok-alice", "tok-carol"]);
        let mut server_logout_tokens = logout_tokens[2..].to_vec();
        server_logout_tokens.sort();
        assert_eq!(server_logout_tokens, vec!["tok-alice", "tok-bob"]);

        auth.sign_out().await.unwrap();
        auth.remove_account("srv-1:missing").await.unwrap();
        assert_eq!(server.logout_calls.lock().unwrap().len(), 4);

        auth.sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        auth.sign_in("https://home.local", "Bob", "pw")
            .await
            .unwrap();
        server.logout_calls.lock().unwrap().clear();
        *server.logout_error.lock().unwrap() = Some(ButterfinError::Auth {
            reason: "expired".into(),
        });
        auth.remove_server("srv-1").await.unwrap();
        assert_eq!(server.logout_calls.lock().unwrap().len(), 2);

        auth.sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        auth.sign_in("https://home.local", "Bob", "pw")
            .await
            .unwrap();
        server.logout_calls.lock().unwrap().clear();
        *server.logout_error.lock().unwrap() = Some(ButterfinError::Network {
            reason: "unreachable".into(),
        });
        auth.remove_server("srv-1").await.unwrap();
        let unreachable_calls = server.logout_calls.lock().unwrap().len();
        assert!((1..=2).contains(&unreachable_calls));
        assert!(auth.saved_accounts().unwrap().is_empty());

        *server.logout_error.lock().unwrap() = None;
        auth.sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        let (logout_started_tx, logout_started_rx) = tokio::sync::oneshot::channel();
        let (logout_release_tx, logout_release_rx) = tokio::sync::oneshot::channel();
        *server.logout_started.lock().unwrap() = Some(logout_started_tx);
        *server.logout_release.lock().unwrap() = Some(logout_release_rx);
        let auth = Arc::new(auth);
        let in_flight_auth = Arc::clone(&auth);
        let sign_out_task = tokio::spawn(async move { in_flight_auth.sign_out().await.unwrap() });
        logout_started_rx.await.unwrap();
        assert_eq!(auth.session().unwrap(), None);
        assert!(auth.saved_accounts().unwrap().is_empty());
        logout_release_tx.send(()).unwrap();
        sign_out_task.await.unwrap();

        auth.sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        let (home_started_tx, home_started_rx) = tokio::sync::oneshot::channel();
        let (home_release_tx, home_release_rx) = tokio::sync::oneshot::channel();
        *server.home_started.lock().unwrap() = Some(home_started_tx);
        *server.home_release.lock().unwrap() = Some(home_release_rx);
        let catalog = Arc::new(catalog);
        let in_flight_catalog = Arc::clone(&catalog);
        let refresh_task =
            tokio::spawn(async move { in_flight_catalog.refresh_home().await.unwrap() });
        home_started_rx.await.unwrap();
        auth.remove_account("srv-1:usr-1").await.unwrap();
        home_release_tx.send(()).unwrap();
        refresh_task.await.unwrap();
        assert_eq!(
            store.home_cache("srv-1:usr-1:tv:260x480x1280").unwrap(),
            None
        );
    }

    #[tokio::test]
    async fn auth_service_loads_server_info_for_active_session_and_requires_sign_in() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), store, test_identity());

        assert_eq!(auth.server_info().await, Err(ButterfinError::NotSignedIn));

        auth.sign_in("https://jf.local/", "alice", "pw")
            .await
            .unwrap();
        let info = auth.server_info().await.unwrap();
        assert_eq!(info.server_name, "Server at https://jf.local");
        assert_eq!(info.product_name, "Jellyfin Server");
        assert_eq!(info.version, "10.11.0");

        *server.ping_error.lock().unwrap() = Some(ButterfinError::Network {
            reason: "offline".into(),
        });
        assert_eq!(
            auth.server_info().await,
            Err(ButterfinError::Network {
                reason: "offline".into(),
            })
        );
    }

    #[tokio::test]
    async fn auth_service_connects_with_non_fatal_capabilities_and_quick_connect() {
        let server = Arc::new(FakeServer::default());
        *server.discovered.lock().unwrap() = vec![DiscoveredServer {
            id: "srv-lan".into(),
            name: "LAN Jellyfin".into(),
            url: "http://192.168.1.50:8096".into(),
        }];
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());

        assert_eq!(auth.discover_servers(&[]).await.len(), 1);
        assert_eq!(
            server.discovered_targets.lock().unwrap().last(),
            Some(&vec![std::net::Ipv4Addr::BROADCAST])
        );
        assert_eq!(
            auth.discover_servers(&[
                " 192.168.33.255 ".into(),
                "0.0.0.0".into(),
                "127.0.0.1".into(),
                "224.0.0.251".into(),
                "not-an-ip".into(),
                "192.168.33.255".into(),
                "255.255.255.255".into(),
                "10.0.0.255".into(),
            ])
            .await
            .len(),
            1
        );
        assert_eq!(
            server.discovered_targets.lock().unwrap().last(),
            Some(&vec![
                std::net::Ipv4Addr::BROADCAST,
                std::net::Ipv4Addr::new(192, 168, 33, 255),
                std::net::Ipv4Addr::new(10, 0, 0, 255),
            ])
        );
        assert!(auth.connect_server("not a url").await.is_err());
        assert!(auth.connect_server("ftp://jf.local").await.is_err());

        {
            let mut probes = server.probe_overrides.lock().unwrap();
            probes.insert(
                "http://192.168.1.66:8096".into(),
                Err(ButterfinError::Network {
                    reason: "connection refused".into(),
                }),
            );
        }
        let bare_fallback = auth.connect_server("192.168.1.66:8096").await.unwrap();
        assert_eq!(bare_fallback.server_url, "https://192.168.1.66:8096");
        server.probe_overrides.lock().unwrap().clear();

        let bare_local = auth.connect_server("192.168.1.66").await.unwrap();
        assert_eq!(bare_local.server_url, "http://192.168.1.66:8096");

        let connected = auth.connect_server(" https://jf.local/ ").await.unwrap();
        assert_eq!(connected.server_url, "https://jf.local");
        assert_eq!(connected.info.server_name, "Server at https://jf.local");
        assert!(connected.quick_connect_enabled);
        assert_eq!(connected.public_users.len(), 1);

        *server.quick_connect_enabled.lock().unwrap() = Some(Err(ButterfinError::Http {
            status: 404,
            reason: "Not Found".into(),
        }));
        *server.public_users.lock().unwrap() = Some(Err(ButterfinError::Network {
            reason: "reset".into(),
        }));
        let degraded = auth.connect_server("https://jf.local").await.unwrap();
        assert!(!degraded.quick_connect_enabled);
        assert!(degraded.public_users.is_empty());

        *server.quick_connect_enabled.lock().unwrap() = Some(Ok(true));
        *server.public_users.lock().unwrap() = None;
        *server.ping_error.lock().unwrap() = Some(ButterfinError::Network {
            reason: "connection refused".into(),
        });
        assert!(matches!(
            auth.connect_server("https://jf.local").await,
            Err(ButterfinError::Network { .. })
        ));
        *server.ping_error.lock().unwrap() = None;

        let qc = auth
            .initiate_quick_connect("https://jf.local/")
            .await
            .unwrap();
        assert_eq!(qc.code, "654321");
        assert!(matches!(
            auth.poll_quick_connect("https://jf.local", "   ").await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(
            auth.poll_quick_connect("https://jf.local", &qc.secret)
                .await
                .unwrap(),
            QuickConnectStatus::Pending
        );

        *server.quick_connect_status.lock().unwrap() = Some(QuickConnectStatus::Authorized);
        assert_eq!(
            auth.poll_quick_connect("https://jf.local", &qc.secret)
                .await
                .unwrap(),
            QuickConnectStatus::Authorized
        );

        assert!(matches!(
            auth.complete_quick_connect("https://jf.local", "   ").await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        let summary = auth
            .complete_quick_connect("https://jf.local/", " sec-123 ")
            .await
            .unwrap();
        assert_eq!(summary.server_url, "https://jf.local");
        assert_eq!(summary.user_id, "usr-qc");
        assert_eq!(summary.username, "qc-sec-123");
        assert_eq!(auth.session().unwrap(), Some(summary));
    }

    #[tokio::test]
    async fn auth_service_authorizes_quick_connect_with_normalization_and_failover() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());

        assert!(matches!(
            auth.authorize_quick_connect("123456").await,
            Err(ButterfinError::NotSignedIn)
        ));

        auth.sign_in("https://home.local", "alice", "secret")
            .await
            .unwrap();

        assert_eq!(
            auth.authorize_quick_connect("   ").await.unwrap(),
            QuickConnectAuthorizeOutcome::InvalidOrExpiredCode
        );
        assert_eq!(
            auth.authorize_quick_connect("12345").await.unwrap(),
            QuickConnectAuthorizeOutcome::InvalidOrExpiredCode
        );
        assert_eq!(
            auth.authorize_quick_connect("12ab56").await.unwrap(),
            QuickConnectAuthorizeOutcome::InvalidOrExpiredCode
        );
        assert!(
            server
                .quick_connect_authorize_calls
                .lock()
                .unwrap()
                .is_empty()
        );

        assert_eq!(
            auth.authorize_quick_connect(" 123-456 ").await.unwrap(),
            QuickConnectAuthorizeOutcome::Authorized
        );
        assert_eq!(
            *server.quick_connect_authorize_calls.lock().unwrap(),
            vec![("https://home.local".into(), "usr-1".into(), "123456".into())]
        );

        *server.quick_connect_authorize_default.lock().unwrap() =
            Some(Ok(QuickConnectAuthorizeOutcome::DisabledOnServer));
        assert_eq!(
            auth.authorize_quick_connect("654 321").await.unwrap(),
            QuickConnectAuthorizeOutcome::DisabledOnServer
        );

        *server.quick_connect_authorize_default.lock().unwrap() = Some(Err(ButterfinError::Auth {
            reason: "authentication failed (HTTP 401)".into(),
        }));
        *server.quick_connect_enabled.lock().unwrap() = Some(Ok(false));
        assert_eq!(
            auth.authorize_quick_connect("111222").await.unwrap(),
            QuickConnectAuthorizeOutcome::DisabledOnServer
        );

        *server.quick_connect_enabled.lock().unwrap() = Some(Ok(true));
        assert!(matches!(
            auth.authorize_quick_connect("111222").await,
            Err(ButterfinError::Auth { .. })
        ));

        *server.quick_connect_authorize_default.lock().unwrap() = None;
        auth.update_server_endpoints(
            "srv-1",
            Some("http://192.168.1.50:8096"),
            Some("https://media.example.com"),
            false,
        )
        .await
        .unwrap();
        let active_before = auth.session().unwrap().unwrap();
        assert_eq!(active_before.server_url, "http://192.168.1.50:8096");

        server
            .quick_connect_authorize_results
            .lock()
            .unwrap()
            .insert(
                "http://192.168.1.50:8096".into(),
                Err(ButterfinError::Network {
                    reason: "unreachable".into(),
                }),
            );
        server
            .quick_connect_authorize_results
            .lock()
            .unwrap()
            .insert(
                "https://media.example.com".into(),
                Ok(QuickConnectAuthorizeOutcome::Authorized),
            );
        server.quick_connect_authorize_calls.lock().unwrap().clear();

        assert_eq!(
            auth.authorize_quick_connect("987 654").await.unwrap(),
            QuickConnectAuthorizeOutcome::Authorized
        );
        assert_eq!(
            *server.quick_connect_authorize_calls.lock().unwrap(),
            vec![
                (
                    "http://192.168.1.50:8096".into(),
                    "usr-1".into(),
                    "987654".into()
                ),
                (
                    "https://media.example.com".into(),
                    "usr-1".into(),
                    "987654".into()
                ),
            ]
        );
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "https://media.example.com"
        );
    }

    #[tokio::test]
    async fn catalog_service_caches_home_and_short_circuits_empty_search() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        assert_eq!(catalog.cached_home().unwrap(), None);
        assert_eq!(
            catalog.refresh_home().await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            catalog.favorites(false).await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            catalog
                .search_by_person("person-1".into(), SearchScope::All, 20)
                .await,
            Err(ButterfinError::NotSignedIn)
        );

        assert!(
            catalog
                .search("   ".into(), SearchScope::All, 20)
                .await
                .unwrap()
                .is_empty()
        );
        assert!(
            catalog
                .search("   ".into(), SearchScope::Movies, 20)
                .await
                .unwrap()
                .is_empty()
        );
        assert!(server.search_queries.lock().unwrap().is_empty());

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        assert_eq!(catalog.cached_home().unwrap(), None);

        let refreshed = catalog.refresh_home().await.unwrap();
        assert_eq!(refreshed.libraries.len(), 1);
        assert_eq!(refreshed.rails.len(), 1);
        assert_eq!(
            *server.home_widths.lock().unwrap(),
            vec![DisplayProfile::Tv.image_widths()]
        );
        assert_eq!(catalog.cached_home().unwrap(), Some(refreshed));

        let hits = catalog
            .search("  dune  ".into(), SearchScope::All, 999)
            .await
            .unwrap();
        assert_eq!(hits.len(), 1);
        let scoped_hits = catalog
            .search("  andor  ".into(), SearchScope::Shows, 0)
            .await
            .unwrap();
        assert_eq!(scoped_hits.len(), 1);
        let person_hits = catalog
            .search_by_person("  person-42  ".into(), SearchScope::Movies, 200)
            .await
            .unwrap();
        assert_eq!(person_hits.len(), 1);
        assert!(matches!(
            catalog
                .search_by_person("   ".into(), SearchScope::All, 20)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(
            *server.search_queries.lock().unwrap(),
            vec![
                SearchQuery::new("dune", SearchScope::All, 100).unwrap(),
                SearchQuery::new("andor", SearchScope::Shows, 1).unwrap(),
                SearchQuery::by_person("person-42", SearchScope::Movies, 100).unwrap(),
            ]
        );

        let page = catalog
            .library_page(LibraryPageRequest {
                library_id: "lib-1".into(),
                library_kind: LibraryKind::Movies,
                sort_by: LibrarySortBy::Title,
                sort_order: SortOrder::Ascending,
                filters: LibraryFilters {
                    watch_status: WatchStatusFilter::All,
                    starts_with: Some("d".into()),
                    ..LibraryFilters::default()
                },
                start_index: 0,
                limit: 24,
            })
            .await
            .unwrap();
        assert_eq!(page.total_count, 10);

        let filter_options = catalog
            .library_filters(" lib-1 ".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(filter_options.genres, vec!["Drama", "Sci-Fi"]);
        assert_eq!(filter_options.years, vec![2024, 2021]);
        assert!(matches!(
            catalog
                .library_filters("   ".into(), LibraryKind::Movies)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));

        let col_items = catalog.collection_items(" col-1 ".into()).await.unwrap();
        assert_eq!(col_items.len(), 1);
        assert_eq!(
            *server.collection_requests.lock().unwrap(),
            vec!["col-1".to_string()]
        );
        assert!(matches!(
            catalog.collection_items("   ".into()).await,
            Err(ButterfinError::InvalidInput { .. })
        ));

        let genre_hits = catalog.genre_items("  Sci-Fi  ".into(), 999).await.unwrap();
        assert_eq!(genre_hits.len(), 1);
        assert_eq!(
            *server.genre_requests.lock().unwrap(),
            vec![GenreQuery::new("Sci-Fi", 200).unwrap()]
        );
        assert!(matches!(
            catalog.genre_items("   ".into(), 20).await,
            Err(ButterfinError::InvalidInput { .. })
        ));

        catalog.set_played("mov-1".into(), true).await.unwrap();
        assert_eq!(
            *server.played_updates.lock().unwrap(),
            vec![("mov-1".to_string(), true)]
        );

        catalog.set_favorite("mov-1".into(), true).await.unwrap();
        assert_eq!(
            *server.favorite_updates.lock().unwrap(),
            vec![("mov-1".to_string(), true)]
        );

        catalog
            .clear_resume_progress("  mov-1  ".into())
            .await
            .unwrap();
        assert_eq!(
            *server.cleared_resume_items.lock().unwrap(),
            vec!["mov-1".to_string()]
        );
        assert!(matches!(
            catalog.clear_resume_progress("   ".into()).await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        *server.clear_resume_progress_error.lock().unwrap() = Some(ButterfinError::Http {
            status: 503,
            reason: "unavailable".into(),
        });
        assert_eq!(
            catalog.clear_resume_progress("mov-1".into()).await,
            Err(ButterfinError::Http {
                status: 503,
                reason: "unavailable".into(),
            })
        );
        *server.clear_resume_progress_error.lock().unwrap() = None;

        let all_favorites = catalog.favorites(false).await.unwrap();
        assert_eq!(all_favorites.movies.len(), 1);
        let unwatched_favorites = catalog.favorites(true).await.unwrap();
        assert_eq!(unwatched_favorites.movies.len(), 1);
        assert_eq!(
            *server.favorites_requests.lock().unwrap(),
            vec![
                (false, DisplayProfile::Tv.image_widths()),
                (true, DisplayProfile::Tv.image_widths()),
            ]
        );

        auth.sign_out().await.unwrap();
        assert_eq!(catalog.cached_home().unwrap(), None);
        assert_eq!(
            catalog.clear_resume_progress("mov-1".into()).await,
            Err(ButterfinError::NotSignedIn)
        );
    }

    #[tokio::test]
    async fn catalog_service_caches_library_filters_per_session_and_clears_on_sign_out() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        assert_eq!(
            catalog
                .library_filters("lib-1".into(), LibraryKind::Movies)
                .await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        let first = catalog
            .library_filters(" lib-1 ".into(), LibraryKind::Movies)
            .await
            .unwrap();
        let second = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(first, second);
        assert_eq!(first.tags, vec!["srv-1:usr-1:lib-1:Movies"]);
        assert_eq!(
            *server.library_filter_requests.lock().unwrap(),
            vec![(
                "srv-1".into(),
                "usr-1".into(),
                "lib-1".into(),
                LibraryKind::Movies
            )]
        );

        let collections_same_id = catalog
            .library_filters("lib-1".into(), LibraryKind::Collections)
            .await
            .unwrap();
        assert_eq!(
            collections_same_id.tags,
            vec!["srv-1:usr-1:lib-1:Collections"]
        );
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 2);
        assert_eq!(
            server.library_filter_requests.lock().unwrap()[1],
            (
                "srv-1".into(),
                "usr-1".into(),
                "lib-1".into(),
                LibraryKind::Collections
            )
        );

        let other_lib = catalog
            .library_filters("lib-2".into(), LibraryKind::TvShows)
            .await
            .unwrap();
        assert_eq!(other_lib.tags, vec!["srv-1:usr-1:lib-2:TvShows"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 3);

        store
            .save_session(&make_test_session(
                "srv-1",
                "Home",
                "https://jf.local",
                "usr-2",
                "bob",
                None,
                "tok-456",
            ))
            .unwrap();
        let bob_filters = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(bob_filters.tags, vec!["srv-1:usr-2:lib-1:Movies"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 4);

        store
            .save_session(&make_test_session(
                "srv-2",
                "Other",
                "https://jf.local",
                "usr-1",
                "alice",
                None,
                "tok-789",
            ))
            .unwrap();
        let other_server_filters = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(other_server_filters.tags, vec!["srv-2:usr-1:lib-1:Movies"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 5);

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        let cached_again = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(cached_again.tags, vec!["srv-1:usr-1:lib-1:Movies"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 5);

        auth.sign_out().await.unwrap();
        catalog.clear_caches().unwrap();
        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        let refetched = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(refetched.tags, vec!["srv-1:usr-1:lib-1:Movies"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 6);

        catalog.clear_caches().unwrap();
        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        *server.library_filter_started.lock().unwrap() = Some(started_tx);
        *server.library_filter_release.lock().unwrap() = Some(release_rx);
        let catalog = Arc::new(catalog);
        let in_flight_catalog = Arc::clone(&catalog);
        let in_flight = tokio::spawn(async move {
            in_flight_catalog
                .library_filters("lib-1".into(), LibraryKind::Movies)
                .await
                .unwrap()
        });
        started_rx.await.unwrap();
        catalog.clear_caches().unwrap();
        release_tx.send(()).unwrap();
        in_flight.await.unwrap();
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 7);

        let after_in_flight = catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(after_in_flight.tags, vec!["srv-1:usr-1:lib-1:Movies"]);
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 8);
    }

    #[tokio::test]
    async fn catalog_service_persists_normalizes_and_isolates_library_view_preferences() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        assert!(catalog.library_view_preferences().unwrap().is_empty());
        assert_eq!(
            catalog.save_library_view_preferences(
                "lib-movies".into(),
                LibraryViewPreferences::default(),
            ),
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        assert!(matches!(
            catalog.save_library_view_preferences("   ".into(), LibraryViewPreferences::default()),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            catalog.save_library_view_preferences(
                "lib-movies".into(),
                LibraryViewPreferences {
                    filters: LibraryFilters {
                        starts_with: Some("AB".into()),
                        ..LibraryFilters::default()
                    },
                    ..LibraryViewPreferences::default()
                },
            ),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let saved_movies = catalog
            .save_library_view_preferences(
                " lib-movies ".into(),
                LibraryViewPreferences {
                    sort_by: LibrarySortBy::DateAdded,
                    sort_order: SortOrder::Descending,
                    filters: LibraryFilters {
                        watch_status: WatchStatusFilter::Unwatched,
                        favorites_only: true,
                        genres: vec![
                            " Sci-Fi ".into(),
                            "".into(),
                            "Sci-Fi".into(),
                            "Drama".into(),
                        ],
                        years: vec![2024, 0, 2024],
                        official_ratings: vec![" PG-13 ".into()],
                        tags: vec![" 4k ".into()],
                        starts_with: Some(" d ".into()),
                    },
                },
            )
            .unwrap();
        assert_eq!(saved_movies.filters.genres, vec!["Sci-Fi", "Drama"]);
        assert_eq!(saved_movies.filters.years, vec![2024]);
        assert_eq!(saved_movies.filters.official_ratings, vec!["PG-13"]);
        assert_eq!(saved_movies.filters.tags, vec!["4k"]);
        assert_eq!(saved_movies.filters.starts_with.as_deref(), Some("D"));

        let saved_shows = catalog
            .save_library_view_preferences(
                "lib-shows".into(),
                LibraryViewPreferences {
                    sort_by: LibrarySortBy::Random,
                    sort_order: SortOrder::Descending,
                    filters: LibraryFilters::default(),
                },
            )
            .unwrap();
        assert_eq!(saved_shows.sort_by, LibrarySortBy::Random);
        assert_eq!(saved_shows.sort_order, SortOrder::Descending);

        let loaded = catalog.library_view_preferences().unwrap();
        assert_eq!(loaded.len(), 2);
        assert_eq!(loaded.get("lib-movies"), Some(&saved_movies));
        assert_eq!(loaded.get("lib-shows"), Some(&saved_shows));

        store
            .save_session(&make_test_session(
                "srv-1",
                "Home",
                "https://jf.local",
                "usr-2",
                "bob",
                None,
                "tok-456",
            ))
            .unwrap();
        assert!(catalog.library_view_preferences().unwrap().is_empty());

        store
            .save_session(&make_test_session(
                "srv-2",
                "Other",
                "https://jf.local",
                "usr-1",
                "alice",
                None,
                "tok-789",
            ))
            .unwrap();
        assert!(catalog.library_view_preferences().unwrap().is_empty());

        auth.sign_out().await.unwrap();
        assert!(catalog.library_view_preferences().unwrap().is_empty());

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();
        let restored = catalog.library_view_preferences().unwrap();
        assert_eq!(restored.get("lib-movies"), Some(&saved_movies));
        assert_eq!(restored.get("lib-shows"), Some(&saved_shows));

        let reset = catalog
            .save_library_view_preferences(
                "lib-movies".into(),
                LibraryViewPreferences {
                    filters: LibraryFilters {
                        genres: vec!["   ".into()],
                        starts_with: Some("  ".into()),
                        ..LibraryFilters::default()
                    },
                    ..LibraryViewPreferences::default()
                },
            )
            .unwrap();
        assert_eq!(reset, LibraryViewPreferences::default());
        let after_reset = catalog.library_view_preferences().unwrap();
        assert_eq!(after_reset.get("lib-movies"), None);
        assert_eq!(after_reset.get("lib-shows"), Some(&saved_shows));
    }

    #[tokio::test]
    async fn playback_service_honors_position_precedence_bitrate_caps_and_overrides() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let settings =
            SettingsService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );

        let resume_default = PlaybackOptions {
            resume: true,
            ..PlaybackOptions::default()
        };
        assert_eq!(
            playback
                .resolve("mov-1".into(), resume_default.clone())
                .await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        let resumed = playback
            .resolve("mov-1".into(), resume_default)
            .await
            .unwrap();
        assert_eq!(resumed.resume_position_ms, 95_000);
        assert_eq!(resumed.max_bitrate_bps, None);
        assert_eq!(
            *server.playback_widths.lock().unwrap(),
            vec![DisplayProfile::Tv.image_widths()]
        );

        let fresh = playback
            .resolve("mov-1".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(fresh.resume_position_ms, 0);

        settings.set_max_bitrate(Some(10_000_000)).unwrap();

        let inherited_cap = playback
            .resolve(
                "mov-1".into(),
                PlaybackOptions {
                    resume: false,
                    start_position_ms: Some(42_000),
                    max_bitrate_bps: None,
                    media_source_id: Some("   ".into()),
                    audio_stream_index: Some(1),
                    subtitle_selection: Some(SubtitleSelection::Off),
                    audio_codecs: AudioCodecPreference::DeviceSupported {
                        codecs: vec![AudioCodec::Aac, AudioCodec::Ac3],
                    },
                    video_codecs: VideoCodecPreference::DeviceSupported {
                        codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
                    },
                    force_burn_in_subtitles: false,
                    force_transcode: false,
                    preference: PlaybackPreference::PreferOffline,
                },
            )
            .await
            .unwrap();
        assert_eq!(inherited_cap.resume_position_ms, 42_000);
        assert_eq!(inherited_cap.max_bitrate_bps, Some(10_000_000));
        assert_eq!(inherited_cap.selected_subtitle, SubtitleSelection::Off);

        let explicit_override = playback
            .resolve(
                "mov-1".into(),
                PlaybackOptions {
                    resume: true,
                    start_position_ms: Some(0),
                    max_bitrate_bps: Some(4_000_000),
                    media_source_id: Some(" src-42 ".into()),
                    audio_stream_index: Some(2),
                    subtitle_selection: Some(SubtitleSelection::Track { index: 5 }),
                    audio_codecs: AudioCodecPreference::DeviceSupported {
                        codecs: vec![AudioCodec::Aac],
                    },
                    video_codecs: VideoCodecPreference::DeviceSupported {
                        codecs: vec![VideoCodec::H264],
                    },
                    force_burn_in_subtitles: true,
                    force_transcode: true,
                    preference: PlaybackPreference::PreferOffline,
                },
            )
            .await
            .unwrap();
        assert_eq!(explicit_override.resume_position_ms, 0);
        assert_eq!(explicit_override.max_bitrate_bps, Some(4_000_000));
        assert_eq!(
            explicit_override.selected_subtitle,
            SubtitleSelection::Track { index: 5 }
        );

        let requests_before_invalid = server.playback_requests.lock().unwrap().len();
        assert!(matches!(
            playback
                .resolve(
                    "mov-1".into(),
                    PlaybackOptions {
                        max_bitrate_bps: Some(0),
                        ..PlaybackOptions::default()
                    },
                )
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        {
            let requests = server.playback_requests.lock().unwrap();
            assert_eq!(requests.len(), requests_before_invalid);
            assert_eq!(requests[2].max_bitrate_bps, Some(10_000_000));
            assert_eq!(requests[2].media_source_id, None);
            assert_eq!(requests[2].audio_stream_index, Some(1));
            assert_eq!(requests[2].subtitle_selection, Some(SubtitleSelection::Off));
            assert_eq!(
                requests[2].audio_codecs,
                AudioCodecPreference::DeviceSupported {
                    codecs: vec![AudioCodec::Aac, AudioCodec::Ac3],
                }
            );
            assert_eq!(
                requests[2].video_codecs,
                VideoCodecPreference::DeviceSupported {
                    codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
                }
            );
            assert!(!requests[2].force_burn_in_subtitles);
            assert!(!requests[2].force_transcode);
            assert_eq!(requests[3].max_bitrate_bps, Some(4_000_000));
            assert_eq!(requests[3].media_source_id.as_deref(), Some("src-42"));
            assert_eq!(requests[3].audio_stream_index, Some(2));
            assert_eq!(
                requests[3].subtitle_selection,
                Some(SubtitleSelection::Track { index: 5 })
            );
            assert_eq!(
                requests[3].audio_codecs,
                AudioCodecPreference::DeviceSupported {
                    codecs: vec![AudioCodec::Aac],
                }
            );
            assert_eq!(
                requests[3].video_codecs,
                VideoCodecPreference::DeviceSupported {
                    codecs: vec![VideoCodec::H264],
                }
            );
            assert!(requests[3].force_burn_in_subtitles);
            assert!(requests[3].force_transcode);
        }

        playback
            .report(
                "mov-1".into(),
                "src-1".into(),
                "ps-1".into(),
                PlaybackMode::OnlineDirectPlay,
                12_000,
                Some(2),
                SubtitleSelection::Track { index: 5 },
                PlaybackEvent::Paused,
            )
            .await
            .unwrap();
        let reports = server.reported.lock().unwrap();
        assert_eq!(reports.len(), 1);
        assert_eq!(reports[0].event, PlaybackEvent::Paused);
        assert_eq!(reports[0].position_ms, 12_000);
        assert_eq!(reports[0].audio_stream_index, Some(2));
        assert_eq!(
            reports[0].subtitle_selection,
            SubtitleSelection::Track { index: 5 }
        );
    }

    #[test]
    fn settings_service_updates_accent_bitrate_and_seek_intervals() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let service = SettingsService::new(server, store, test_identity());

        assert_eq!(
            service.get().unwrap(),
            AppSettings {
                accent: AccentPalette::Lavender,
                max_bitrate_bps: None,
                seek_back_seconds: 10,
                seek_forward_seconds: 30,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences::default(),
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(5),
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

        let updated = service.set_accent(AccentPalette::Coral).unwrap();
        assert_eq!(
            updated,
            AppSettings {
                accent: AccentPalette::Coral,
                max_bitrate_bps: None,
                seek_back_seconds: 10,
                seek_forward_seconds: 30,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences::default(),
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(5),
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

        let capped = service.set_max_bitrate(Some(10_000_000)).unwrap();
        assert_eq!(
            capped,
            AppSettings {
                accent: AccentPalette::Coral,
                max_bitrate_bps: Some(10_000_000),
                seek_back_seconds: 10,
                seek_forward_seconds: 30,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences::default(),
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(5),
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

        assert!(matches!(
            service.set_max_bitrate(Some(0)),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(service.get().unwrap(), capped);

        let cleared = service.set_max_bitrate(None).unwrap();
        assert_eq!(
            cleared,
            AppSettings {
                accent: AccentPalette::Coral,
                max_bitrate_bps: None,
                seek_back_seconds: 10,
                seek_forward_seconds: 30,
                subtitle_style: SubtitleStyle::default(),
                segment_skip_preferences: SegmentSkipPreferences::default(),
                auto_play_next_episode: true,
                idle_timeout_minutes: Some(5),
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

        let back = service.set_seek_back_seconds(15).unwrap();
        assert_eq!(back.seek_back_seconds, 15);
        assert_eq!(back.seek_forward_seconds, 30);

        let forward = service.set_seek_forward_seconds(120).unwrap();
        assert_eq!(forward.seek_back_seconds, 15);
        assert_eq!(forward.seek_forward_seconds, 120);

        let min_back = service.set_seek_back_seconds(5).unwrap();
        assert_eq!(min_back.seek_back_seconds, 5);

        for invalid in [0, 4, 121] {
            assert!(matches!(
                service.set_seek_back_seconds(invalid),
                Err(ButterfinError::InvalidInput { .. })
            ));
            assert!(matches!(
                service.set_seek_forward_seconds(invalid),
                Err(ButterfinError::InvalidInput { .. })
            ));
        }
        assert_eq!(service.get().unwrap(), min_back);
        let custom_style = SubtitleStyle {
            size: SubtitleSize::Large,
            color: SubtitleColor::Yellow,
            background: SubtitleBackground::Opaque,
            edge: SubtitleEdge::Outline,
            position: SubtitlePosition::Raised,
        };
        let styled = service.set_subtitle_style(custom_style).unwrap();
        assert_eq!(styled.subtitle_style, custom_style);
        assert_eq!(service.get().unwrap().subtitle_style, custom_style);

        let custom_segments = SegmentSkipPreferences {
            intro: SegmentSkipMode::AutoSkip,
            recap: SegmentSkipMode::Ask,
            outro: SegmentSkipMode::Off,
            preview: SegmentSkipMode::AutoSkip,
            commercial: SegmentSkipMode::Off,
        };
        let with_segments = service
            .set_segment_skip_preferences(custom_segments)
            .unwrap();
        assert_eq!(with_segments.segment_skip_preferences, custom_segments);
        assert_eq!(service.get().unwrap(), with_segments);

        let auto_play_off = service.set_auto_play_next_episode(false).unwrap();
        assert!(!auto_play_off.auto_play_next_episode);
        assert_eq!(service.get().unwrap(), auto_play_off);

        let auto_play_on = service.set_auto_play_next_episode(true).unwrap();
        assert!(auto_play_on.auto_play_next_episode);
        assert_eq!(service.get().unwrap(), auto_play_on);

        let idle_off = service.set_idle_timeout_minutes(None).unwrap();
        assert_eq!(idle_off.idle_timeout_minutes, None);
        assert_eq!(service.get().unwrap(), idle_off);

        let idle_15 = service.set_idle_timeout_minutes(Some(15)).unwrap();
        assert_eq!(idle_15.idle_timeout_minutes, Some(15));
        let idle_60 = service.set_idle_timeout_minutes(Some(60)).unwrap();
        assert_eq!(idle_60.idle_timeout_minutes, Some(60));
        let idle_1 = service.set_idle_timeout_minutes(Some(1)).unwrap();
        assert_eq!(idle_1.idle_timeout_minutes, Some(1));

        for invalid in [0, 61, 120] {
            assert!(matches!(
                service.set_idle_timeout_minutes(Some(invalid)),
                Err(ButterfinError::InvalidInput { .. })
            ));
        }
        assert_eq!(service.get().unwrap(), idle_1);

        let picker = service
            .set_startup_behavior(StartupBehavior::ShowProfilePicker)
            .unwrap();
        assert_eq!(picker.startup_behavior, StartupBehavior::ShowProfilePicker);
        assert_eq!(service.get().unwrap(), picker);

        let auto_sign_in = service
            .set_startup_behavior(StartupBehavior::AutoSignInLastUser)
            .unwrap();
        assert_eq!(
            auto_sign_in.startup_behavior,
            StartupBehavior::AutoSignInLastUser
        );
        assert_eq!(service.get().unwrap(), auto_sign_in);

        let seamless = service
            .set_match_frame_rate_mode(MatchFrameRateMode::SeamlessOnly)
            .unwrap();
        assert_eq!(
            seamless.match_frame_rate_mode,
            MatchFrameRateMode::SeamlessOnly
        );
        assert_eq!(service.get().unwrap(), seamless);

        let always = service
            .set_match_frame_rate_mode(MatchFrameRateMode::Always)
            .unwrap();
        assert_eq!(always.match_frame_rate_mode, MatchFrameRateMode::Always);
        assert_eq!(service.get().unwrap(), always);

        let off = service
            .set_match_frame_rate_mode(MatchFrameRateMode::Off)
            .unwrap();
        assert_eq!(off.match_frame_rate_mode, MatchFrameRateMode::Off);
        assert_eq!(service.get().unwrap(), off);

        let offset_pos = service.set_audio_offset_ms(175).unwrap();
        assert_eq!(offset_pos.audio_offset_ms, 175);
        assert_eq!(service.get().unwrap(), offset_pos);

        let offset_min = service.set_audio_offset_ms(-5_000).unwrap();
        assert_eq!(offset_min.audio_offset_ms, -5_000);
        let offset_max = service.set_audio_offset_ms(5_000).unwrap();
        assert_eq!(offset_max.audio_offset_ms, 5_000);
        let offset_zero = service.set_audio_offset_ms(0).unwrap();
        assert_eq!(offset_zero.audio_offset_ms, 0);

        for invalid in [-5_001, 5_001, i32::MIN, i32::MAX] {
            assert!(matches!(
                service.set_audio_offset_ms(invalid),
                Err(ButterfinError::InvalidInput { .. })
            ));
        }
        assert_eq!(service.get().unwrap(), offset_zero);

        let dialogue_boost = service
            .set_audio_normalization_mode(AudioNormalizationMode::DialogueBoost)
            .unwrap();
        assert_eq!(
            dialogue_boost.audio_normalization_mode,
            AudioNormalizationMode::DialogueBoost
        );
        assert_eq!(service.get().unwrap(), dialogue_boost);

        let night_mode = service
            .set_audio_normalization_mode(AudioNormalizationMode::NightMode)
            .unwrap();
        assert_eq!(
            night_mode.audio_normalization_mode,
            AudioNormalizationMode::NightMode
        );
        assert_eq!(service.get().unwrap(), night_mode);

        let off_mode = service
            .set_audio_normalization_mode(AudioNormalizationMode::Off)
            .unwrap();
        assert_eq!(
            off_mode.audio_normalization_mode,
            AudioNormalizationMode::Off
        );
        assert_eq!(service.get().unwrap(), off_mode);

        let time_24h = service
            .set_time_format(TimeFormatPreference::Hour24)
            .unwrap();
        assert_eq!(time_24h.time_format, TimeFormatPreference::Hour24);
        assert_eq!(service.get().unwrap(), time_24h);

        let time_12h = service
            .set_time_format(TimeFormatPreference::Hour12)
            .unwrap();
        assert_eq!(time_12h.time_format, TimeFormatPreference::Hour12);
        assert_eq!(service.get().unwrap(), time_12h);

        let date_dmy = service
            .set_date_format(DateFormatPreference::DayMonthYear)
            .unwrap();
        assert_eq!(date_dmy.date_format, DateFormatPreference::DayMonthYear);
        assert_eq!(service.get().unwrap(), date_dmy);

        let date_iso = service
            .set_date_format(DateFormatPreference::Iso8601)
            .unwrap();
        assert_eq!(date_iso.date_format, DateFormatPreference::Iso8601);
        assert_eq!(service.get().unwrap(), date_iso);
    }

    #[tokio::test]
    async fn catalog_service_clamps_idle_backdrops_limit_and_requires_session() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        assert_eq!(
            catalog.idle_backdrops(30).await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        let _ = catalog.idle_backdrops(0).await.unwrap();
        let _ = catalog.idle_backdrops(30).await.unwrap();
        let _ = catalog.idle_backdrops(99).await.unwrap();

        let requests = server.idle_backdrops_requests.lock().unwrap().clone();
        assert_eq!(
            requests,
            vec![
                (1, DisplayProfile::Tv.image_widths()),
                (30, DisplayProfile::Tv.image_widths()),
                (50, DisplayProfile::Tv.image_widths()),
            ]
        );
    }

    #[tokio::test]
    async fn settings_service_syncs_language_prefs_and_caches_languages_per_session() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let service = Arc::new(SettingsService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
        ));

        assert_eq!(
            service.user_language_preferences().await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            service
                .update_user_language_preferences(LanguagePreferences::default())
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            service.available_languages().await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        assert_eq!(
            service.user_language_preferences().await.unwrap(),
            LanguagePreferences::default()
        );

        let updated = service
            .update_user_language_preferences(LanguagePreferences {
                audio_language: Some("  JPN  ".into()),
                subtitle_language: Some(" ENG ".into()),
                subtitle_mode: SubtitleMode::Smart,
                remember_audio_selections: false,
                remember_subtitle_selections: false,
            })
            .await
            .unwrap();
        assert_eq!(updated.audio_language.as_deref(), Some("jpn"));
        assert_eq!(updated.subtitle_language.as_deref(), Some("eng"));
        assert_eq!(updated.subtitle_mode, SubtitleMode::Smart);
        assert!(!updated.remember_audio_selections);
        assert!(!updated.remember_subtitle_selections);
        assert_eq!(service.user_language_preferences().await.unwrap(), updated);

        let first = service.available_languages().await.unwrap();
        let second = service.available_languages().await.unwrap();
        assert_eq!(first, second);
        assert_eq!(first[1].display_name, "Japanese (srv-1:usr-1)");
        assert_eq!(server.languages_requests.lock().unwrap().len(), 1);

        service.clear_caches().unwrap();
        let refetched = service.available_languages().await.unwrap();
        assert_eq!(refetched, first);
        assert_eq!(server.languages_requests.lock().unwrap().len(), 2);

        service.clear_caches().unwrap();
        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        *server.languages_started.lock().unwrap() = Some(started_tx);
        *server.languages_release.lock().unwrap() = Some(release_rx);
        let in_flight_service = Arc::clone(&service);
        let in_flight =
            tokio::spawn(async move { in_flight_service.available_languages().await.unwrap() });
        started_rx.await.unwrap();
        service.clear_caches().unwrap();
        release_tx.send(()).unwrap();
        in_flight.await.unwrap();
        assert_eq!(server.languages_requests.lock().unwrap().len(), 3);

        service.available_languages().await.unwrap();
        assert_eq!(server.languages_requests.lock().unwrap().len(), 4);
    }

    #[tokio::test]
    async fn catalog_service_caches_scan_permission_validates_target_and_reads_status() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = Arc::new(CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        ));

        assert_eq!(
            catalog.can_scan_libraries().await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            catalog.trigger_library_scan(None).await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            catalog.library_scan_status().await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        *server.can_scan.lock().unwrap() = true;

        assert!(catalog.can_scan_libraries().await.unwrap());
        assert!(catalog.can_scan_libraries().await.unwrap());
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 1);

        store
            .save_session(&make_test_session(
                "srv-1",
                "Home",
                "https://jf.local",
                "usr-2",
                "bob",
                None,
                "tok-456",
            ))
            .unwrap();
        *server.can_scan.lock().unwrap() = false;
        assert!(!catalog.can_scan_libraries().await.unwrap());
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 2);

        store
            .save_session(&make_test_session(
                "srv-2",
                "Other",
                "https://jf.local",
                "usr-1",
                "alice",
                None,
                "tok-789",
            ))
            .unwrap();
        *server.can_scan.lock().unwrap() = true;
        assert!(catalog.can_scan_libraries().await.unwrap());
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 3);

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        assert!(catalog.can_scan_libraries().await.unwrap());
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 3);

        catalog.clear_caches().unwrap();
        *server.can_scan.lock().unwrap() = false;
        assert!(!catalog.can_scan_libraries().await.unwrap());
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 4);

        catalog.clear_caches().unwrap();
        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        *server.can_scan_started.lock().unwrap() = Some(started_tx);
        *server.can_scan_release.lock().unwrap() = Some(release_rx);
        let in_flight_catalog = Arc::clone(&catalog);
        let in_flight =
            tokio::spawn(async move { in_flight_catalog.can_scan_libraries().await.unwrap() });
        started_rx.await.unwrap();
        catalog.clear_caches().unwrap();
        release_tx.send(()).unwrap();
        in_flight.await.unwrap();
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 5);

        catalog.can_scan_libraries().await.unwrap();
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 6);

        catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 1);
        catalog.trigger_library_scan(None).await.unwrap();
        catalog
            .library_filters("lib-1".into(), LibraryKind::Movies)
            .await
            .unwrap();
        assert_eq!(server.library_filter_requests.lock().unwrap().len(), 2);
        catalog.can_scan_libraries().await.unwrap();
        assert_eq!(server.can_scan_requests.lock().unwrap().len(), 6);

        catalog
            .trigger_library_scan(Some(" lib-movies ".into()))
            .await
            .unwrap();
        assert!(matches!(
            catalog.trigger_library_scan(Some("   ".into())).await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(
            *server.scan_triggers.lock().unwrap(),
            vec![None, Some("lib-movies".into())]
        );

        *server.scan_status.lock().unwrap() = LibraryScanStatus {
            is_running: true,
            progress_percent: Some(64.5),
        };
        assert_eq!(
            catalog.library_scan_status().await.unwrap(),
            LibraryScanStatus {
                is_running: true,
                progress_percent: Some(64.5),
            }
        );
    }

    #[tokio::test]
    async fn auth_service_manages_account_pins_switching_backoff_and_reauth_recovery() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::with_pin_backoff_base(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            std::time::Duration::from_millis(50),
        );

        let alice = make_test_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-1",
            "Alice",
            None,
            "tok-alice",
        );
        let bob = make_test_session(
            "srv-1",
            "Home",
            "https://home.local",
            "usr-2",
            "Bob",
            None,
            "tok-bob",
        );
        {
            let mut overrides = server.auth_overrides.lock().unwrap();
            overrides.insert(("https://home.local".into(), "Alice".into()), alice.clone());
            overrides.insert(("https://home.local".into(), "Bob".into()), bob.clone());
        }

        let alice_summary = auth
            .sign_in("https://home.local", "Alice", "pw")
            .await
            .unwrap();
        assert!(!alice_summary.has_pin);
        let bob_summary = auth
            .sign_in("https://home.local", "Bob", "pw")
            .await
            .unwrap();
        assert!(!bob_summary.has_pin);

        assert!(matches!(
            auth.set_account_pin(&alice.account_id, "12a4"),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            auth.set_account_pin("   ", "1234"),
            Err(ButterfinError::InvalidInput { .. })
        ));

        auth.set_account_pin(&alice.account_id, "4821").unwrap();
        let saved = auth.saved_accounts().unwrap();
        let alice_saved = saved
            .iter()
            .find(|account| account.account_id == alice.account_id)
            .unwrap();
        let bob_saved = saved
            .iter()
            .find(|account| account.account_id == bob.account_id)
            .unwrap();
        assert!(alice_saved.has_pin);
        assert!(!bob_saved.has_pin);

        assert!(matches!(
            auth.switch_account(&alice.account_id),
            Err(ButterfinError::Auth { .. })
        ));
        assert!(matches!(
            auth.switch_account_with_pin(&alice.account_id, None),
            Err(ButterfinError::Auth { .. })
        ));
        assert_eq!(
            auth.session().unwrap().map(|s| s.account_id),
            Some(bob.account_id.clone())
        );

        assert!(!auth.verify_account_pin(&alice.account_id, "0000").unwrap());

        let second_attempt_start = std::time::Instant::now();
        assert!(matches!(
            auth.switch_account_with_pin(&alice.account_id, Some("9999")),
            Err(ButterfinError::Auth { .. })
        ));
        assert!(second_attempt_start.elapsed() >= std::time::Duration::from_millis(40));
        assert_eq!(
            auth.session().unwrap().map(|s| s.account_id),
            Some(bob.account_id.clone())
        );

        let third_attempt_start = std::time::Instant::now();
        let switched_alice = auth
            .switch_account_with_pin(&alice.account_id, Some("4821"))
            .unwrap();
        assert!(third_attempt_start.elapsed() >= std::time::Duration::from_millis(80));
        assert_eq!(switched_alice.account_id, alice.account_id);
        assert!(switched_alice.has_pin);

        let switched_bob = auth.switch_account_with_pin(&bob.account_id, None).unwrap();
        assert_eq!(switched_bob.account_id, bob.account_id);
        assert!(!switched_bob.has_pin);

        assert!(matches!(
            auth.clear_account_pin(&alice.account_id, "1111"),
            Err(ButterfinError::Auth { .. })
        ));
        auth.clear_account_pin(&alice.account_id, "4821").unwrap();
        assert!(!auth.verify_account_pin(&alice.account_id, "4821").unwrap());
        let unlocked_alice = auth.switch_account(&alice.account_id).unwrap();
        assert!(!unlocked_alice.has_pin);

        auth.set_account_pin(&alice.account_id, "7391").unwrap();
        assert!(auth.session().unwrap().unwrap().has_pin);
        let recovered_alice = auth
            .sign_in("https://home.local", "Alice", "new-pw")
            .await
            .unwrap();
        assert!(!recovered_alice.has_pin);
        assert!(!auth.session().unwrap().unwrap().has_pin);

        let qc_summary = auth
            .complete_quick_connect("https://home.local", "sec-1")
            .await
            .unwrap();
        auth.set_account_pin(&qc_summary.account_id, "1357")
            .unwrap();
        assert!(auth.session().unwrap().unwrap().has_pin);
        let recovered_qc = auth
            .complete_quick_connect("https://home.local", "sec-2")
            .await
            .unwrap();
        assert_eq!(recovered_qc.account_id, qc_summary.account_id);
        assert!(!recovered_qc.has_pin);
        assert!(!auth.session().unwrap().unwrap().has_pin);
    }

    #[tokio::test]
    async fn playback_service_avoids_reading_settings_when_bitrate_override_provided() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();
        store
            .save_settings(&AppSettings {
                max_bitrate_bps: Some(10_000_000),
                ..AppSettings::default()
            })
            .unwrap();
        *store.settings_reads.lock().unwrap() = 0;

        let explicit = playback
            .resolve(
                "mov-1".into(),
                PlaybackOptions {
                    max_bitrate_bps: Some(4_000_000),
                    ..PlaybackOptions::default()
                },
            )
            .await
            .unwrap();
        assert_eq!(explicit.max_bitrate_bps, Some(4_000_000));
        assert_eq!(*store.settings_reads.lock().unwrap(), 0);

        let defaulted = playback
            .resolve("mov-1".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(defaulted.max_bitrate_bps, Some(10_000_000));
        assert_eq!(*store.settings_reads.lock().unwrap(), 1);
    }

    #[tokio::test]
    async fn auth_service_runs_remove_server_logouts_concurrently_under_shared_timeout() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity())
            .with_logout_timeout(std::time::Duration::from_millis(120));

        for (user_id, name, token) in [
            ("usr-1", "Alice", "tok-a"),
            ("usr-2", "Bob", "tok-b"),
            ("usr-3", "Carol", "tok-c"),
        ] {
            server.auth_overrides.lock().unwrap().insert(
                ("https://slow.local".into(), name.into()),
                make_test_session(
                    "srv-slow",
                    "Slow",
                    "https://slow.local",
                    user_id,
                    name,
                    None,
                    token,
                ),
            );
            auth.sign_in("https://slow.local", name, "pw")
                .await
                .unwrap();
        }

        *server.logout_delay.lock().unwrap() = Some(std::time::Duration::from_millis(45));
        *server.logout_error.lock().unwrap() = Some(ButterfinError::Http {
            status: 500,
            reason: "Internal Server Error".into(),
        });

        let started_slow = std::time::Instant::now();
        auth.remove_server("srv-slow").await.unwrap();
        assert!(started_slow.elapsed() < std::time::Duration::from_millis(115));
        assert_eq!(auth.session().unwrap(), None);
        assert!(auth.saved_accounts().unwrap().is_empty());
        assert_eq!(server.logout_calls.lock().unwrap().len(), 3);

        let hang_auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity())
            .with_logout_timeout(std::time::Duration::from_millis(25));
        for name in ["Alice", "Bob"] {
            hang_auth
                .sign_in("https://slow.local", name, "pw")
                .await
                .unwrap();
        }
        server.logout_calls.lock().unwrap().clear();
        *server.logout_error.lock().unwrap() = None;
        *server.logout_delay.lock().unwrap() = Some(std::time::Duration::from_secs(5));

        let started_hang = std::time::Instant::now();
        hang_auth.remove_server("srv-slow").await.unwrap();
        assert!(started_hang.elapsed() < std::time::Duration::from_millis(300));
        assert_eq!(hang_auth.session().unwrap(), None);
        assert!(hang_auth.saved_accounts().unwrap().is_empty());
    }

    #[tokio::test]
    async fn update_server_endpoints_validates_urls_and_rejects_server_id_mismatch() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();

        assert!(matches!(
            auth.update_server_endpoints(" ", Some("http://192.168.1.50:8096"), None, false)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            auth.update_server_endpoints("unknown", Some("http://192.168.1.50:8096"), None, false)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            auth.update_server_endpoints("srv-1", Some("   "), None, false)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            auth.update_server_endpoints("srv-1", Some("not-a-url"), None, false)
                .await,
            Err(ButterfinError::InvalidUrl { .. })
        ));
        assert!(matches!(
            auth.update_server_endpoints(
                "srv-1",
                Some("http://192.168.1.50:8096"),
                Some("http://192.168.1.50:8096/"),
                false,
            )
            .await,
            Err(ButterfinError::InvalidInput { .. })
        ));

        server.ping_overrides.lock().unwrap().insert(
            "https://wrong.example.com".into(),
            Ok(ServerInfo {
                id: "srv-other".into(),
                server_name: "Other Jellyfin".into(),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            }),
        );
        let mismatch = auth
            .update_server_endpoints(
                "srv-1",
                Some("http://192.168.1.50:8096"),
                Some("https://wrong.example.com"),
                true,
            )
            .await;
        assert_eq!(
            mismatch,
            Err(ButterfinError::ServerMismatch {
                expected_server_id: "srv-1".into(),
                actual_server_id: "srv-other".into(),
                actual_server_name: "Other Jellyfin".into(),
            })
        );

        server.probe_overrides.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            Err(ButterfinError::Network {
                reason: "lan unreachable".into(),
            }),
        );
        server.ping_overrides.lock().unwrap().insert(
            "https://jellyfin.example.com".into(),
            Ok(ServerInfo {
                id: "srv-1".into(),
                server_name: "Home Jellyfin".into(),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            }),
        );
        server.probe_calls.lock().unwrap().clear();
        let saved = auth
            .update_server_endpoints(
                "srv-1",
                Some("http://192.168.1.50:8096"),
                Some("https://jellyfin.example.com"),
                true,
            )
            .await
            .unwrap();
        assert_eq!(
            server.probe_calls.lock().unwrap().as_slice(),
            &[
                ("http://192.168.1.50:8096".to_string(), LOCAL_PROBE_TIMEOUT),
                (
                    "https://jellyfin.example.com".to_string(),
                    REMOTE_FAILOVER_PROBE_TIMEOUT,
                ),
            ]
        );
        assert_eq!(saved.server_url, "https://jellyfin.example.com");
        assert_eq!(saved.local_url.as_deref(), Some("http://192.168.1.50:8096"));
        assert_eq!(
            saved.remote_url.as_deref(),
            Some("https://jellyfin.example.com")
        );
        assert_eq!(saved.active_endpoint_kind, ServerEndpointKind::Remote);
        assert_eq!(auth.saved_accounts().unwrap().len(), 1);
        assert_eq!(auth.saved_servers().unwrap().len(), 1);

        server.probe_calls.lock().unwrap().clear();
        let unverified = auth
            .update_server_endpoints(
                "srv-1",
                Some("http://192.168.1.99:8096"),
                Some("https://jellyfin.example.com"),
                false,
            )
            .await
            .unwrap();
        assert!(server.probe_calls.lock().unwrap().is_empty());
        assert_eq!(unverified.server_url, "https://jellyfin.example.com");
        assert_eq!(
            unverified.local_url.as_deref(),
            Some("http://192.168.1.99:8096")
        );
    }

    #[tokio::test]
    async fn recheck_server_endpoint_skips_single_url_and_handles_lan_probe_and_failover() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity())
            .with_local_probe_timeout(Duration::from_millis(650));

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();

        let (single_summary, changed) = auth.recheck_server_endpoint().await.unwrap();
        assert!(!changed);
        assert_eq!(
            single_summary.unwrap().server_url,
            "http://192.168.1.50:8096"
        );
        assert!(server.probe_calls.lock().unwrap().is_empty());

        auth.update_server_endpoints(
            "srv-1",
            Some("http://192.168.1.50:8096"),
            Some("https://jellyfin.example.com"),
            false,
        )
        .await
        .unwrap();

        server.probe_overrides.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            Err(ButterfinError::Network {
                reason: "timeout".into(),
            }),
        );
        let (remote_summary, changed) = auth.recheck_server_endpoint().await.unwrap();
        assert!(changed);
        let remote_summary = remote_summary.unwrap();
        assert_eq!(remote_summary.server_url, "https://jellyfin.example.com");
        assert_eq!(
            remote_summary.active_endpoint_kind,
            ServerEndpointKind::Remote
        );
        assert_eq!(
            server.probe_calls.lock().unwrap().as_slice(),
            &[(
                "http://192.168.1.50:8096".to_string(),
                Duration::from_millis(650)
            )]
        );

        server.probe_overrides.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            Ok(ServerInfo {
                id: "srv-friends-house".into(),
                server_name: "Friend Server".into(),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            }),
        );
        let (still_remote, changed) = auth.recheck_server_endpoint().await.unwrap();
        assert!(!changed);
        assert_eq!(
            still_remote.unwrap().server_url,
            "https://jellyfin.example.com"
        );

        server.probe_overrides.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            Ok(ServerInfo {
                id: "srv-1".into(),
                server_name: "Home".into(),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            }),
        );
        let (back_local, changed) = auth.recheck_server_endpoint().await.unwrap();
        assert!(changed);
        let back_local = back_local.unwrap();
        assert_eq!(back_local.server_url, "http://192.168.1.50:8096");
        assert_eq!(back_local.active_endpoint_kind, ServerEndpointKind::Local);
    }

    #[tokio::test]
    async fn network_errors_automatically_fail_over_to_verified_alternate_endpoint() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );
        let settings =
            SettingsService::new(Arc::clone(&server), Arc::clone(&store), test_identity());

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();
        auth.update_server_endpoints(
            "srv-1",
            Some("http://192.168.1.50:8096"),
            Some("https://jellyfin.example.com"),
            false,
        )
        .await
        .unwrap();

        server.request_errors_by_url.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            ButterfinError::Network {
                reason: "left home wifi".into(),
            },
        );
        catalog.refresh_home().await.unwrap();
        assert_eq!(
            server.home_urls.lock().unwrap().as_slice(),
            &[
                "http://192.168.1.50:8096".to_string(),
                "https://jellyfin.example.com".to_string(),
            ]
        );
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "https://jellyfin.example.com"
        );
        assert_eq!(
            auth.session().unwrap().unwrap().active_endpoint_kind,
            ServerEndpointKind::Remote
        );

        server.request_errors_by_url.lock().unwrap().clear();
        server.request_errors_by_url.lock().unwrap().insert(
            "https://jellyfin.example.com".into(),
            ButterfinError::Network {
                reason: "remote down".into(),
            },
        );
        playback
            .resolve("mov-1".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(
            server.playback_urls.lock().unwrap().as_slice(),
            &[
                "https://jellyfin.example.com".to_string(),
                "http://192.168.1.50:8096".to_string(),
            ]
        );
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "http://192.168.1.50:8096"
        );

        server.request_errors_by_url.lock().unwrap().clear();
        server.request_errors_by_url.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            ButterfinError::Auth {
                reason: "expired".into(),
            },
        );
        server.probe_calls.lock().unwrap().clear();
        assert!(matches!(
            settings.user_language_preferences().await,
            Err(ButterfinError::Auth { .. })
        ));
        assert!(server.probe_calls.lock().unwrap().is_empty());

        server.request_errors_by_url.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            ButterfinError::Network {
                reason: "offline".into(),
            },
        );
        server.probe_overrides.lock().unwrap().insert(
            "https://jellyfin.example.com".into(),
            Ok(ServerInfo {
                id: "srv-different".into(),
                server_name: "Wrong".into(),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            }),
        );
        assert!(matches!(
            settings.user_language_preferences().await,
            Err(ButterfinError::Network { .. })
        ));
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "http://192.168.1.50:8096"
        );
    }

    #[tokio::test]
    async fn refresh_home_does_not_overwrite_home_cache_after_concurrent_endpoint_flip() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = Arc::new(CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        ));

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();
        auth.update_server_endpoints(
            "srv-1",
            Some("http://192.168.1.50:8096"),
            Some("https://jellyfin.example.com"),
            false,
        )
        .await
        .unwrap();

        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        *server.home_started.lock().unwrap() = Some(started_tx);
        *server.home_release.lock().unwrap() = Some(release_rx);

        let catalog_task = Arc::clone(&catalog);
        let refresh_handle = tokio::spawn(async move { catalog_task.refresh_home().await });

        started_rx.await.unwrap();
        let remote = ServerUrl::parse("https://jellyfin.example.com").unwrap();
        store.set_active_server_url("srv-1", &remote).unwrap();
        release_tx.send(()).unwrap();

        refresh_handle.await.unwrap().unwrap();
        assert_eq!(catalog.cached_home().unwrap(), None);
    }

    #[tokio::test]
    async fn remote_subtitles_search_and_download_failover_validate_and_preserve_permission_denied()
    {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities {
                hdr10: false,
                hdr10_plus: false,
                hlg: false,
                dolby_vision: false,
            },
        );

        assert_eq!(
            playback
                .search_remote_subtitles("mov-1".into(), "eng".into())
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            playback
                .download_remote_subtitle("mov-1".into(), "sub-1".into())
                .await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();
        auth.update_server_endpoints(
            "srv-1",
            Some("http://192.168.1.50:8096"),
            Some("https://jellyfin.example.com"),
            false,
        )
        .await
        .unwrap();

        assert!(matches!(
            playback
                .search_remote_subtitles("mov-1".into(), "bad/lang".into())
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            playback
                .download_remote_subtitle("mov-1".into(), "   ".into())
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));

        *server.remote_subtitle_results.lock().unwrap() = vec![RemoteSubtitleResult {
            id: "opensubtitles:123_en_srt".into(),
            name: "Dune.2021.srt".into(),
            provider_name: Some("OpenSubtitles".into()),
            format: Some("srt".into()),
            language: Some("eng".into()),
            normalized_language: Some("en".into()),
            download_count: Some(900),
            community_rating: Some(9.5),
            is_hash_match: true,
            is_forced: false,
            is_hearing_impaired: false,
        }];
        server.request_errors_by_url.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            ButterfinError::Network {
                reason: "lan unreachable".into(),
            },
        );

        let found = playback
            .search_remote_subtitles(" mov-1 ".into(), " ENG ".into())
            .await
            .unwrap();
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].id, "opensubtitles:123_en_srt");
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "https://jellyfin.example.com"
        );
        let search_calls = server.remote_subtitle_search_calls.lock().unwrap().clone();
        assert_eq!(search_calls.len(), 2);
        assert_eq!(search_calls[0].0, "http://192.168.1.50:8096");
        assert_eq!(search_calls[1].0, "https://jellyfin.example.com");
        assert_eq!(search_calls[1].1.item_id.as_str(), "mov-1");
        assert_eq!(search_calls[1].1.language_code, "eng");

        server.request_errors_by_url.lock().unwrap().clear();
        server.request_errors_by_url.lock().unwrap().insert(
            "https://jellyfin.example.com".into(),
            ButterfinError::Network {
                reason: "wan down".into(),
            },
        );
        playback
            .download_remote_subtitle(" mov-1 ".into(), " opensubtitles:123_en_srt ".into())
            .await
            .unwrap();
        assert_eq!(
            auth.session().unwrap().unwrap().server_url,
            "http://192.168.1.50:8096"
        );
        let download_calls = server
            .remote_subtitle_download_calls
            .lock()
            .unwrap()
            .clone();
        assert_eq!(
            download_calls,
            vec![
                (
                    "https://jellyfin.example.com".into(),
                    "mov-1".into(),
                    "opensubtitles:123_en_srt".into(),
                ),
                (
                    "http://192.168.1.50:8096".into(),
                    "mov-1".into(),
                    "opensubtitles:123_en_srt".into(),
                ),
            ]
        );

        server.request_errors_by_url.lock().unwrap().clear();
        server.probe_calls.lock().unwrap().clear();
        server.request_errors_by_url.lock().unwrap().insert(
            "http://192.168.1.50:8096".into(),
            ButterfinError::PermissionDenied {
                reason: "forbidden".into(),
            },
        );
        assert_eq!(
            playback
                .search_remote_subtitles("mov-1".into(), "eng".into())
                .await,
            Err(ButterfinError::PermissionDenied {
                reason: "forbidden".into(),
            })
        );
        assert!(server.probe_calls.lock().unwrap().is_empty());
    }

    fn make_audio_track(
        index: u32,
        language: Option<&str>,
        normalized_language: Option<&str>,
        channels: Option<u32>,
        is_default: bool,
    ) -> AudioTrack {
        AudioTrack {
            index,
            title: None,
            language: language.map(str::to_owned),
            normalized_language: normalized_language.map(str::to_owned),
            codec: Some("AAC".into()),
            codec_kind: Some(AudioCodec::Aac),
            channels,
            channel_layout: None,
            is_default,
        }
    }

    fn make_subtitle_track(
        index: u32,
        language: Option<&str>,
        is_default: bool,
        is_forced: bool,
        is_text: bool,
        direct_play_supported: bool,
        delivery: SubtitleDelivery,
    ) -> SubtitleTrack {
        SubtitleTrack {
            index,
            title: None,
            language: language.map(str::to_owned),
            normalized_language: crate::domain::normalize_language_code(language),
            codec: Some(if is_text { "SRT" } else { "PGSSUB" }.into()),
            codec_kind: Some(if is_text {
                SubtitleCodec::Srt
            } else {
                SubtitleCodec::Pgs
            }),
            mime_type: None,
            url: None,
            is_default,
            is_forced,
            is_text,
            direct_play_supported,
            delivery,
        }
    }

    fn make_episode_plan(
        item_id: &str,
        series_id: Option<&str>,
        play_method: PlayMethod,
        audio_tracks: Vec<AudioTrack>,
        subtitle_tracks: Vec<SubtitleTrack>,
        selected_audio_index: Option<u32>,
        selected_subtitle: SubtitleSelection,
    ) -> PlaybackPlan {
        let active_audio = selected_audio_index
            .and_then(|idx| audio_tracks.iter().find(|t| t.index == idx))
            .or_else(|| audio_tracks.first());
        let mode = match play_method {
            PlayMethod::DirectPlay => PlaybackMode::OnlineDirectPlay,
            PlayMethod::Transcode => PlaybackMode::OnlineTranscode { is_hls: true },
        };
        PlaybackPlan {
            item_id: item_id.into(),
            media_source_id: format!("src-{item_id}"),
            play_session_id: format!("ps-{item_id}"),
            title: "Anime Show".into(),
            subtitle: None,
            stream_url: format!("https://jf.local/Videos/{item_id}/stream"),
            auth_header: "MediaBrowser ...".into(),
            mode,
            resume_position_ms: 0,
            duration_ms: Some(1_440_000),
            audio_tracks: audio_tracks.clone(),
            subtitle_tracks,
            previous_episode: None,
            next_episode: None,
            selected_audio_index,
            selected_subtitle,
            max_bitrate_bps: None,
            bitrate_options: crate::domain::presentation::default_bitrate_options(),
            media_versions: Vec::new(),
            media_info: MediaStreamInfo {
                audio_codec: active_audio.and_then(|a| a.codec.clone()),
                audio_channels: active_audio.and_then(|a| a.channels),
                audio_language: active_audio.and_then(|a| a.language.clone()),
                ..MediaStreamInfo::default()
            },
            trickplay: None,
            chapters: Vec::new(),
            segments: Vec::new(),
            artwork_url: None,
            media_kind: Some(MediaKind::Episode),
            series_id: series_id.map(str::to_owned),
        }
    }

    #[tokio::test]
    async fn series_track_memory_matches_across_episodes_merges_updates_and_populates_overview() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        assert!(matches!(
            playback
                .save_series_track_preference("   ".into(), Some("ja".into()), None)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            playback.clear_series_track_preference("  ".into()),
            Err(ButterfinError::InvalidInput { .. })
        ));

        let saved_audio = playback
            .save_series_track_preference("ser-anime".into(), Some(" JPN ".into()), None)
            .await
            .unwrap();
        assert_eq!(
            saved_audio,
            Some(SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Unset,
            })
        );

        let merged = playback
            .save_series_track_preference(
                "ser-anime".into(),
                None,
                Some(SeriesSubtitlePreference::Track {
                    language: "ENG".into(),
                    forced: false,
                }),
            )
            .await
            .unwrap();
        let expected_pref = SeriesTrackPreference {
            audio_language: Some("ja".into()),
            subtitle: SeriesSubtitlePreference::Track {
                language: "en".into(),
                forced: false,
            },
        };
        assert_eq!(merged, Some(expected_pref.clone()));

        let ignored_blank = playback
            .save_series_track_preference(
                "ser-anime".into(),
                Some("   ".into()),
                Some(SeriesSubtitlePreference::Track {
                    language: "und".into(),
                    forced: true,
                }),
            )
            .await
            .unwrap();
        assert_eq!(ignored_blank, Some(expected_pref.clone()));

        let overview = catalog.series_overview("ser-anime".into()).await.unwrap();
        assert_eq!(overview.saved_track_preference, Some(expected_pref));

        let ep2_plan = make_episode_plan(
            "ep-2",
            Some("ser-anime"),
            PlayMethod::DirectPlay,
            vec![
                make_audio_track(1, Some("ENG"), Some("en"), Some(6), true),
                make_audio_track(2, Some("JPN"), Some("ja"), Some(2), false),
                make_audio_track(3, Some("JPN"), Some("ja"), Some(6), false),
            ],
            vec![
                make_subtitle_track(
                    1,
                    Some("ENG"),
                    true,
                    true,
                    true,
                    true,
                    SubtitleDelivery::Embedded,
                ),
                make_subtitle_track(
                    2,
                    Some("ENG"),
                    false,
                    false,
                    true,
                    true,
                    SubtitleDelivery::Embedded,
                ),
                make_subtitle_track(
                    3,
                    Some("ENG"),
                    true,
                    false,
                    false,
                    true,
                    SubtitleDelivery::Embedded,
                ),
            ],
            Some(1),
            SubtitleSelection::Track { index: 1 },
        );
        server
            .playback_plans_by_item
            .lock()
            .unwrap()
            .insert("ep-2".into(), ep2_plan);

        server.playback_requests.lock().unwrap().clear();
        let resolved_ep2 = playback
            .resolve("ep-2".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(resolved_ep2.selected_audio_index, Some(3));
        assert_eq!(
            resolved_ep2.selected_subtitle,
            SubtitleSelection::Track { index: 2 }
        );
        assert_eq!(
            resolved_ep2.media_info.audio_language.as_deref(),
            Some("JPN")
        );
        assert_eq!(resolved_ep2.media_info.audio_channels, Some(6));
        assert_eq!(server.playback_requests.lock().unwrap().len(), 1);

        let overridden = playback
            .resolve(
                "ep-2".into(),
                PlaybackOptions {
                    audio_stream_index: Some(1),
                    subtitle_selection: Some(SubtitleSelection::Track { index: 1 }),
                    ..PlaybackOptions::default()
                },
            )
            .await
            .unwrap();
        assert_eq!(overridden.selected_audio_index, Some(1));
        assert_eq!(
            overridden.selected_subtitle,
            SubtitleSelection::Track { index: 1 }
        );

        let ep3_missing_lang = make_episode_plan(
            "ep-3",
            Some("ser-anime"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("FRA"), Some("fr"), Some(2), true)],
            vec![make_subtitle_track(
                4,
                Some("FRA"),
                true,
                false,
                true,
                true,
                SubtitleDelivery::Embedded,
            )],
            Some(1),
            SubtitleSelection::Track { index: 4 },
        );
        server
            .playback_plans_by_item
            .lock()
            .unwrap()
            .insert("ep-3".into(), ep3_missing_lang);
        let fallback = playback
            .resolve("ep-3".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(fallback.selected_audio_index, Some(1));
        assert_eq!(
            fallback.selected_subtitle,
            SubtitleSelection::Track { index: 4 }
        );

        playback
            .clear_series_track_preference("ser-anime".into())
            .unwrap();
        let cleared_overview = catalog.series_overview("ser-anime".into()).await.unwrap();
        assert_eq!(cleared_overview.saved_track_preference, None);

        let after_clear = playback
            .resolve("ep-2".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(after_clear.selected_audio_index, Some(1));
        assert_eq!(
            after_clear.selected_subtitle,
            SubtitleSelection::Track { index: 1 }
        );
    }

    #[tokio::test]
    async fn series_track_memory_persists_explicit_off_and_reresolves_transcode_and_burn_in() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        playback
            .save_series_track_preference(
                "ser-off".into(),
                None,
                Some(SeriesSubtitlePreference::Off),
            )
            .await
            .unwrap();

        let ep_off = make_episode_plan(
            "ep-off-2",
            Some("ser-off"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("ENG"), Some("en"), Some(2), true)],
            vec![make_subtitle_track(
                2,
                Some("ENG"),
                true,
                false,
                true,
                true,
                SubtitleDelivery::Embedded,
            )],
            Some(1),
            SubtitleSelection::Track { index: 2 },
        );
        let other_series_ep = make_episode_plan(
            "ep-other",
            Some("ser-other"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("ENG"), Some("en"), Some(2), true)],
            vec![make_subtitle_track(
                2,
                Some("ENG"),
                true,
                false,
                true,
                true,
                SubtitleDelivery::Embedded,
            )],
            Some(1),
            SubtitleSelection::Track { index: 2 },
        );
        {
            let mut plans = server.playback_plans_by_item.lock().unwrap();
            plans.insert("ep-off-2".into(), ep_off);
            plans.insert("ep-other".into(), other_series_ep);
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_off = playback
            .resolve("ep-off-2".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(resolved_off.selected_subtitle, SubtitleSelection::Off);
        assert_eq!(server.playback_requests.lock().unwrap().len(), 1);

        let unaffected = playback
            .resolve("ep-other".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(
            unaffected.selected_subtitle,
            SubtitleSelection::Track { index: 2 }
        );

        playback
            .save_series_track_preference(
                "ser-transcode".into(),
                Some("ja".into()),
                Some(SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                }),
            )
            .await
            .unwrap();

        let transcode_ep = make_episode_plan(
            "ep-tx",
            Some("ser-transcode"),
            PlayMethod::Transcode,
            vec![
                make_audio_track(1, Some("ENG"), Some("en"), Some(2), true),
                make_audio_track(5, Some("JPN"), Some("ja"), Some(6), false),
            ],
            vec![make_subtitle_track(
                6,
                Some("ENG"),
                false,
                false,
                true,
                true,
                SubtitleDelivery::Hls,
            )],
            Some(1),
            SubtitleSelection::Off,
        );
        let burn_in_ep = make_episode_plan(
            "ep-pgs",
            Some("ser-transcode"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("ENG"), Some("en"), Some(2), true)],
            vec![make_subtitle_track(
                7,
                Some("ENG"),
                false,
                false,
                false,
                false,
                SubtitleDelivery::BurnedIn,
            )],
            Some(1),
            SubtitleSelection::Off,
        );
        {
            let mut plans = server.playback_plans_by_item.lock().unwrap();
            plans.insert("ep-tx".into(), transcode_ep);
            plans.insert("ep-pgs".into(), burn_in_ep);
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_tx = playback
            .resolve("ep-tx".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(resolved_tx.selected_audio_index, Some(5));
        assert_eq!(
            resolved_tx.selected_subtitle,
            SubtitleSelection::Track { index: 6 }
        );
        {
            let requests = server.playback_requests.lock().unwrap();
            assert_eq!(requests.len(), 2);
            assert_eq!(requests[0].audio_stream_index, None);
            assert_eq!(requests[0].subtitle_selection, None);
            assert_eq!(requests[1].audio_stream_index, Some(5));
            assert_eq!(
                requests[1].subtitle_selection,
                Some(SubtitleSelection::Track { index: 6 })
            );
            assert_eq!(requests[1].media_source_id.as_deref(), Some("src-ep-tx"));
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_burn = playback
            .resolve("ep-pgs".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(
            resolved_burn.selected_subtitle,
            SubtitleSelection::Track { index: 7 }
        );
        {
            let requests = server.playback_requests.lock().unwrap();
            assert_eq!(requests.len(), 2);
            assert_eq!(
                requests[1].subtitle_selection,
                Some(SubtitleSelection::Track { index: 7 })
            );
            assert!(requests[1].force_burn_in_subtitles);
        }

        let direct_play_pgs_ep = make_episode_plan(
            "ep-direct-pgs",
            Some("ser-transcode"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("ENG"), Some("en"), Some(2), true)],
            vec![make_subtitle_track(
                8,
                Some("ENG"),
                false,
                false,
                false,
                true,
                SubtitleDelivery::Embedded,
            )],
            Some(1),
            SubtitleSelection::Off,
        );
        let burned_in_flag_pgs_ep = make_episode_plan(
            "ep-burned-flag-pgs",
            Some("ser-transcode"),
            PlayMethod::DirectPlay,
            vec![make_audio_track(1, Some("ENG"), Some("en"), Some(2), true)],
            vec![make_subtitle_track(
                9,
                Some("ENG"),
                false,
                false,
                false,
                true,
                SubtitleDelivery::BurnedIn,
            )],
            Some(1),
            SubtitleSelection::Off,
        );
        let mut dts_audio = make_audio_track(4, Some("JPN"), Some("ja"), Some(6), false);
        dts_audio.codec = Some("DTS".into());
        dts_audio.codec_kind = Some(AudioCodec::Dts);
        let mut unsupported_audio_ep = make_episode_plan(
            "ep-dts-audio",
            Some("ser-transcode"),
            PlayMethod::DirectPlay,
            vec![
                make_audio_track(1, Some("ENG"), Some("en"), Some(2), true),
                dts_audio.clone(),
            ],
            Vec::new(),
            Some(1),
            SubtitleSelection::Off,
        );
        unsupported_audio_ep.media_info.container = Some("MKV".into());
        let mut mp4_dts_ep = make_episode_plan(
            "ep-mp4-dts",
            Some("ser-transcode"),
            PlayMethod::DirectPlay,
            vec![
                make_audio_track(1, Some("ENG"), Some("en"), Some(2), true),
                dts_audio,
            ],
            Vec::new(),
            Some(1),
            SubtitleSelection::Off,
        );
        mp4_dts_ep.media_info.container = Some("MP4".into());
        {
            let mut plans = server.playback_plans_by_item.lock().unwrap();
            plans.insert("ep-direct-pgs".into(), direct_play_pgs_ep);
            plans.insert("ep-burned-flag-pgs".into(), burned_in_flag_pgs_ep);
            plans.insert("ep-dts-audio".into(), unsupported_audio_ep);
            plans.insert("ep-mp4-dts".into(), mp4_dts_ep);
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_direct_pgs = playback
            .resolve("ep-direct-pgs".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(
            resolved_direct_pgs.selected_subtitle,
            SubtitleSelection::Track { index: 8 }
        );
        assert_eq!(server.playback_requests.lock().unwrap().len(), 1);

        server.playback_requests.lock().unwrap().clear();
        let resolved_burned_flag = playback
            .resolve("ep-burned-flag-pgs".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(
            resolved_burned_flag.selected_subtitle,
            SubtitleSelection::Track { index: 9 }
        );
        {
            let requests = server.playback_requests.lock().unwrap();
            assert_eq!(requests.len(), 2);
            assert_eq!(
                requests[1].subtitle_selection,
                Some(SubtitleSelection::Track { index: 9 })
            );
            assert!(requests[1].force_burn_in_subtitles);
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_dts = playback
            .resolve(
                "ep-dts-audio".into(),
                PlaybackOptions {
                    audio_codecs: AudioCodecPreference::DeviceSupported {
                        codecs: vec![AudioCodec::Aac, AudioCodec::Ac3],
                    },
                    ..PlaybackOptions::default()
                },
            )
            .await
            .unwrap();
        assert_eq!(resolved_dts.selected_audio_index, Some(4));
        {
            let requests = server.playback_requests.lock().unwrap();
            assert_eq!(requests.len(), 2);
            assert_eq!(requests[1].audio_stream_index, Some(4));
            assert!(!requests[1].force_transcode);
            assert!(!requests[1].force_burn_in_subtitles);
        }

        server.playback_requests.lock().unwrap().clear();
        let resolved_mp4_dts = playback
            .resolve(
                "ep-mp4-dts".into(),
                PlaybackOptions {
                    audio_codecs: AudioCodecPreference::DeviceSupported {
                        codecs: vec![AudioCodec::Aac, AudioCodec::Dts],
                    },
                    ..PlaybackOptions::default()
                },
            )
            .await
            .unwrap();
        assert_eq!(resolved_mp4_dts.selected_audio_index, Some(4));
        assert_eq!(server.playback_requests.lock().unwrap().len(), 2);
    }

    #[tokio::test]
    async fn series_track_memory_respects_remember_toggles_and_degrades_offline() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
            HdrCapabilities::SDR_ONLY,
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        *server.language_prefs.lock().unwrap() = LanguagePreferences {
            remember_audio_selections: false,
            remember_subtitle_selections: true,
            ..LanguagePreferences::default()
        };
        let saved = playback
            .save_series_track_preference(
                "ser-toggle".into(),
                Some("ja".into()),
                Some(SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                }),
            )
            .await
            .unwrap();
        assert_eq!(
            saved,
            Some(SeriesTrackPreference {
                audio_language: None,
                subtitle: SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                },
            })
        );

        *server.language_prefs.lock().unwrap() = LanguagePreferences {
            remember_audio_selections: true,
            remember_subtitle_selections: false,
            ..LanguagePreferences::default()
        };
        let merged = playback
            .save_series_track_preference(
                "ser-toggle".into(),
                Some("ja".into()),
                Some(SeriesSubtitlePreference::Off),
            )
            .await
            .unwrap();
        assert_eq!(
            merged,
            Some(SeriesTrackPreference {
                audio_language: Some("ja".into()),
                subtitle: SeriesSubtitlePreference::Track {
                    language: "en".into(),
                    forced: false,
                },
            })
        );

        let ep = make_episode_plan(
            "ep-toggle",
            Some("ser-toggle"),
            PlayMethod::DirectPlay,
            vec![
                make_audio_track(1, Some("ENG"), Some("en"), Some(2), true),
                make_audio_track(2, Some("JPN"), Some("ja"), Some(2), false),
            ],
            vec![make_subtitle_track(
                3,
                Some("ENG"),
                false,
                false,
                true,
                true,
                SubtitleDelivery::Embedded,
            )],
            Some(1),
            SubtitleSelection::Off,
        );
        server
            .playback_plans_by_item
            .lock()
            .unwrap()
            .insert("ep-toggle".into(), ep);

        let audio_only = playback
            .resolve("ep-toggle".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(audio_only.selected_audio_index, Some(2));
        assert_eq!(audio_only.selected_subtitle, SubtitleSelection::Off);

        *server.language_prefs.lock().unwrap() = LanguagePreferences {
            remember_audio_selections: false,
            remember_subtitle_selections: true,
            ..LanguagePreferences::default()
        };
        let sub_only = playback
            .resolve("ep-toggle".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(sub_only.selected_audio_index, Some(1));
        assert_eq!(
            sub_only.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );

        *server.language_prefs_error.lock().unwrap() = Some(ButterfinError::Network {
            reason: "offline".into(),
        });
        let offline_resolved = playback
            .resolve("ep-toggle".into(), PlaybackOptions::default())
            .await
            .unwrap();
        assert_eq!(offline_resolved.selected_audio_index, Some(2));
        assert_eq!(
            offline_resolved.selected_subtitle,
            SubtitleSelection::Track { index: 3 }
        );

        let offline_saved = playback
            .save_series_track_preference("ser-offline".into(), Some("es".into()), None)
            .await
            .unwrap();
        assert_eq!(
            offline_saved,
            Some(SeriesTrackPreference {
                audio_language: Some("es".into()),
                subtitle: SeriesSubtitlePreference::Unset,
            })
        );

        server.language_pref_urls.lock().unwrap().clear();
        let noop_same = playback
            .save_series_track_preference("ser-offline".into(), Some("SPA".into()), None)
            .await
            .unwrap();
        assert_eq!(noop_same, offline_saved);
        let noop_blank = playback
            .save_series_track_preference(
                "ser-offline".into(),
                Some("  ".into()),
                Some(SeriesSubtitlePreference::Track {
                    language: "und".into(),
                    forced: false,
                }),
            )
            .await
            .unwrap();
        assert_eq!(noop_blank, offline_saved);
        assert!(server.language_pref_urls.lock().unwrap().is_empty());
    }

    #[tokio::test]
    async fn catalog_home_layout_preferences_reconcile_invalidate_cache_and_reset() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let catalog = CatalogService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            DisplayProfile::Tv,
        );

        assert_eq!(
            catalog.home_layout_preferences().unwrap(),
            HomeLayoutPreferences::default()
        );
        assert_eq!(
            catalog.save_home_layout_preferences(HomeLayoutPreferences::default()),
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            catalog.reset_home_layout_preferences(),
            Err(ButterfinError::NotSignedIn)
        );

        *server.home_feed.lock().unwrap() = Some(HomeFeed {
            libraries: vec![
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
            ],
            rails: vec![MediaRail {
                id: "continue-watching".into(),
                kind: RailKind::ContinueWatching,
                items: vec![sample_card("mov-1")],
            }],
            is_offline: false,
        });

        auth.sign_in("http://192.168.1.50:8096", "alice", "pw")
            .await
            .unwrap();
        catalog.refresh_home().await.unwrap();
        assert!(catalog.cached_home().unwrap().is_some());

        let initial = catalog.home_layout_preferences().unwrap();
        assert_eq!(
            initial.sections,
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
                    id: HomeSectionId::Favorites,
                    visible: false,
                },
                HomeSectionConfig {
                    id: HomeSectionId::Collections,
                    visible: false,
                },
            ]
        );

        let custom = HomeLayoutPreferences {
            sections: vec![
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
                    id: HomeSectionId::Collections,
                    visible: false,
                },
            ],
        };
        let saved = catalog
            .save_home_layout_preferences(custom.clone())
            .unwrap();
        assert_eq!(saved, custom);
        assert_eq!(catalog.cached_home().unwrap(), None);

        let after_second_save = catalog
            .save_home_layout_preferences(HomeLayoutPreferences {
                sections: vec![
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
                        visible: true,
                    },
                    HomeSectionConfig {
                        id: HomeSectionId::Collections,
                        visible: true,
                    },
                ],
            })
            .unwrap();
        assert_eq!(after_second_save.sections.len(), 5);

        catalog.refresh_home().await.unwrap();
        assert_eq!(
            server.home_layouts.lock().unwrap().last(),
            Some(&after_second_save)
        );
        assert!(catalog.cached_home().unwrap().is_some());

        let reset = catalog.reset_home_layout_preferences().unwrap();
        assert_eq!(reset, initial);
        assert_eq!(catalog.cached_home().unwrap(), None);

        catalog.refresh_home().await.unwrap();
        assert_eq!(
            server.home_layouts.lock().unwrap().last(),
            Some(&HomeLayoutPreferences::default())
        );

        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let (release_tx, release_rx) = tokio::sync::oneshot::channel();
        *server.home_started.lock().unwrap() = Some(started_tx);
        *server.home_release.lock().unwrap() = Some(release_rx);
        let catalog = Arc::new(catalog);
        let catalog_task = Arc::clone(&catalog);
        let refresh_handle = tokio::spawn(async move { catalog_task.refresh_home().await });

        started_rx.await.unwrap();
        catalog.save_home_layout_preferences(custom).unwrap();
        release_tx.send(()).unwrap();

        refresh_handle.await.unwrap().unwrap();
        assert_eq!(catalog.cached_home().unwrap(), None);
    }

    #[tokio::test]
    async fn remote_control_service_rebinds_stale_session_id_by_permanent_device_id() {
        let tv = |session_id: &str| RemoteSession {
            session_id: session_id.into(),
            device_id: "tv-living".into(),
            device_name: "Living Room TV".into(),
            client_name: "Butterfin".into(),
            user_name: Some("alice".into()),
            supports_audio_stream_selection: true,
            supports_subtitle_stream_selection: true,
            now_playing: None,
        };
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        store
            .save_session(&make_test_session(
                "srv-1",
                "Home",
                "https://jf.local",
                "usr-1",
                "alice",
                None,
                "tok-1",
            ))
            .unwrap();
        *server.remote_sessions.lock().unwrap() = vec![tv("sess-old")];

        let remote = RemoteControlService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            DeviceIdentity::new("phone-1".into(), "Pixel 8".into()),
            DisplayProfile::Mobile,
        );
        assert_eq!(remote.list_sessions().await.unwrap().len(), 1);

        *server.remote_stale_session_ids.lock().unwrap() = vec!["sess-old".into()];
        *server.remote_sessions.lock().unwrap() = vec![tv("sess-rotated")];
        remote
            .send_play("tv-living", "mov-1".into(), Some(0), Some("src-1".into()))
            .await
            .unwrap();
        assert_eq!(
            *server.remote_play_calls.lock().unwrap(),
            vec![
                (
                    "sess-old".into(),
                    "mov-1".into(),
                    Some(0),
                    Some("src-1".into())
                ),
                (
                    "sess-rotated".into(),
                    "mov-1".into(),
                    Some(0),
                    Some("src-1".into())
                ),
            ]
        );

        *server.remote_stale_session_ids.lock().unwrap() = vec!["sess-rotated".into()];
        *server.remote_sessions.lock().unwrap() = vec![tv("sess-third")];
        remote
            .send_playstate("tv-living", RemotePlaystateCommand::PlayPause, None)
            .await
            .unwrap();
        assert_eq!(
            *server.remote_playstate_calls.lock().unwrap(),
            vec![
                (
                    "sess-rotated".into(),
                    RemotePlaystateCommand::PlayPause,
                    None
                ),
                ("sess-third".into(), RemotePlaystateCommand::PlayPause, None),
            ]
        );
        assert!(matches!(
            remote
                .send_playstate("tv-living", RemotePlaystateCommand::Seek, None)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            remote
                .send_playstate("unknown-tv", RemotePlaystateCommand::Stop, None)
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        remote
            .send_command(
                "tv-living",
                RemoteGeneralCommand::SetSubtitleStreamIndex {
                    selection: SubtitleSelection::Track { index: 3 },
                },
            )
            .await
            .unwrap();
        assert_eq!(
            *server.remote_command_calls.lock().unwrap(),
            vec![(
                "sess-third".into(),
                RemoteGeneralCommand::SetSubtitleStreamIndex {
                    selection: SubtitleSelection::Track { index: 3 },
                }
            )]
        );
    }
}
