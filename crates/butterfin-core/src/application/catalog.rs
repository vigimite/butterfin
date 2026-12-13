use std::cmp::Reverse;
use std::collections::{BTreeMap, HashMap};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::presentation::{
    MAX_IDLE_BACKDROPS, click_action_for, ms_to_ticks, progress_fraction, remaining_minutes,
};
use crate::domain::{
    ActiveSession, BACKDROP_FILENAME, ButterfinError, CardAspect, CardBadge, CardClickAction,
    DeviceIdentity, DisplayProfile, DownloadStatus, EpisodeItem, FavoritesFeed, GenreQuery,
    HomeFeed, HomeLayoutPreferences, HomeSectionId, IdleBackdropItem, ItemDetail, ItemId,
    ItemMetadata, LibraryFilterOptions, LibraryKind, LibraryPage, LibraryPageRequest, LibraryQuery,
    LibraryScanStatus, LibrarySummary, LibraryViewPreferences, LocalStore, MediaCard, MediaKind,
    MediaRail, MediaServer, POSTER_FILENAME, RailKind, SearchQuery, SearchScope, SeasonSummary,
    SeriesOverview, StoredDownload, path_to_file_uri,
};

const RAIL_DOWNLOADS: &str = "downloads";

type FilterOptionsCacheKey = (String, String, String, LibraryKind);
type SessionCacheKey = (String, String);

#[derive(Default)]
struct CatalogCaches {
    filter_options_generation: u64,
    filter_options: HashMap<FilterOptionsCacheKey, LibraryFilterOptions>,
    can_scan_generation: u64,
    can_scan_libraries: HashMap<SessionCacheKey, bool>,
    home_libraries_generation: u64,
    home_libraries: HashMap<String, Vec<LibrarySummary>>,
}

pub(crate) struct CatalogService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    downloads_root: Option<PathBuf>,
    caches: Mutex<CatalogCaches>,
}

impl<M, S> CatalogService<M, S>
where
    M: MediaServer,
    S: LocalStore,
{
    pub(crate) fn new(
        media_server: Arc<M>,
        store: Arc<S>,
        identity: DeviceIdentity,
        profile: DisplayProfile,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            profile,
            downloads_root: None,
            caches: Mutex::new(CatalogCaches::default()),
        }
    }

    pub(crate) fn with_downloads_root(mut self, downloads_root: Option<PathBuf>) -> Self {
        self.downloads_root = downloads_root;
        self
    }

    pub(crate) fn clear_caches(&self) -> Result<(), ButterfinError> {
        let mut cache = self.lock_caches()?;
        cache.filter_options_generation = cache.filter_options_generation.wrapping_add(1);
        cache.filter_options.clear();
        cache.can_scan_generation = cache.can_scan_generation.wrapping_add(1);
        cache.can_scan_libraries.clear();
        cache.home_libraries_generation = cache.home_libraries_generation.wrapping_add(1);
        cache.home_libraries.clear();
        Ok(())
    }

    pub(crate) fn cached_home(&self) -> Result<Option<HomeFeed>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(None);
        };
        let generation = self.lock_caches()?.home_libraries_generation;
        let key = self.home_cache_key(&session);
        let cached = self.store.home_cache(&key)?;
        if let Some(ref feed) = cached {
            let mut cache = self.lock_caches()?;
            if cache.home_libraries_generation == generation {
                cache
                    .home_libraries
                    .insert(session.account_id.clone(), feed.libraries.clone());
            }
        }
        let layout = self
            .store
            .home_layout_preferences(&session.account_id)?
            .unwrap_or_default();
        match cached {
            Some(mut feed) => {
                feed.is_offline = false;
                self.inject_downloads_rail(&session.account_id, &layout, &mut feed, false)?;
                Ok(Some(feed))
            }
            None => {
                let mut feed = HomeFeed {
                    libraries: Vec::new(),
                    rails: Vec::new(),
                    is_offline: false,
                };
                self.inject_downloads_rail(&session.account_id, &layout, &mut feed, false)?;
                Ok((!feed.rails.is_empty()).then_some(feed))
            }
        }
    }

    pub(crate) async fn refresh_home(&self) -> Result<HomeFeed, ButterfinError> {
        let session = self.store.require_session()?;
        let layout = self
            .store
            .home_layout_preferences(&session.account_id)?
            .unwrap_or_default();
        let generation = self.lock_caches()?.home_libraries_generation;
        let widths = self.profile.image_widths();
        let account_id = session.account_id.clone();
        let fallback_cache_key = self.home_cache_key(&session);

        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let layout = &layout;
                async move {
                    media_server
                        .home(&active_session, identity, widths, layout)
                        .await
                }
            },
        )
        .await
        {
            Ok((mut feed, used_session)) => {
                feed.is_offline = false;
                let key = self.home_cache_key(&used_session);
                let saved =
                    self.store
                        .save_home_cache_if_current(&used_session, &layout, &key, &feed)?;
                if saved {
                    let mut cache = self.lock_caches()?;
                    if cache.home_libraries_generation == generation {
                        cache
                            .home_libraries
                            .insert(used_session.account_id.clone(), feed.libraries.clone());
                    }
                }
                self.inject_downloads_rail(&used_session.account_id, &layout, &mut feed, false)?;
                Ok(feed)
            }
            Err(ButterfinError::Network { .. }) if self.profile.supports_downloads() => {
                let mut feed = self
                    .store
                    .home_cache(&fallback_cache_key)?
                    .unwrap_or(HomeFeed {
                        libraries: Vec::new(),
                        rails: Vec::new(),
                        is_offline: true,
                    });
                feed.is_offline = true;
                self.inject_downloads_rail(&account_id, &layout, &mut feed, true)?;
                Ok(feed)
            }
            Err(err) => Err(err),
        }
    }

    pub(crate) fn downloaded_library_cards(
        &self,
        library_kind: LibraryKind,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(Vec::new());
        };
        if !self.profile.supports_downloads() {
            return Ok(Vec::new());
        }
        let completed = self.completed_downloads(&session.account_id)?;
        let root = self.downloads_root.as_deref();
        let pairs = match library_kind {
            LibraryKind::Movies => build_downloaded_movie_cards(&completed, root, false),
            LibraryKind::TvShows => build_downloaded_series_cards(&completed, root),
            LibraryKind::Collections => Vec::new(),
            LibraryKind::Other => {
                let mut all = build_downloaded_movie_cards(&completed, root, false);
                all.extend(build_downloaded_series_cards(&completed, root));
                all
            }
        };
        let mut cards: Vec<MediaCard> = pairs.into_iter().map(|(_, card)| card).collect();
        cards.sort_by(|a, b| {
            a.title
                .to_ascii_lowercase()
                .cmp(&b.title.to_ascii_lowercase())
                .then_with(|| a.id.cmp(&b.id))
        });
        Ok(cards)
    }

    pub(crate) fn home_layout_preferences(&self) -> Result<HomeLayoutPreferences, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(HomeLayoutPreferences::default());
        };
        let stored = self.store.home_layout_preferences(&session.account_id)?;
        let libraries = self.known_home_libraries(&session)?;
        Ok(match (stored, libraries) {
            (stored, Some(libs)) => stored.unwrap_or_default().reconcile(&libs, self.profile),
            (Some(prefs), None) if !prefs.sections.is_empty() => {
                prefs.normalized_without_pruning(self.profile)
            }
            (Some(_), None) | (None, None) => {
                HomeLayoutPreferences::default_for_libraries(&[], self.profile)
            }
        })
    }

    pub(crate) fn save_home_layout_preferences(
        &self,
        prefs: HomeLayoutPreferences,
    ) -> Result<HomeLayoutPreferences, ButterfinError> {
        let session = self.store.require_session()?;
        let libraries = self.known_home_libraries(&session)?;
        if prefs.sections.is_empty() {
            self.store
                .clear_home_layout_preferences(&session.account_id)?;
            return Ok(HomeLayoutPreferences::default_for_libraries(
                libraries.as_deref().unwrap_or(&[]),
                self.profile,
            ));
        }
        let normalized = match libraries.as_deref() {
            Some(libs) => prefs.reconcile(libs, self.profile),
            None => prefs.normalized_without_pruning(self.profile),
        };
        self.store
            .save_home_layout_preferences(&session.account_id, &normalized)?;
        Ok(normalized)
    }

    pub(crate) fn reset_home_layout_preferences(
        &self,
    ) -> Result<HomeLayoutPreferences, ButterfinError> {
        let session = self.store.require_session()?;
        let libraries = self.known_home_libraries(&session)?;
        self.store
            .clear_home_layout_preferences(&session.account_id)?;
        Ok(HomeLayoutPreferences::default_for_libraries(
            libraries.as_deref().unwrap_or(&[]),
            self.profile,
        ))
    }

    fn known_home_libraries(
        &self,
        session: &ActiveSession,
    ) -> Result<Option<Vec<LibrarySummary>>, ButterfinError> {
        let generation = {
            let cache = self.lock_caches()?;
            if let Some(libs) = cache.home_libraries.get(&session.account_id) {
                return Ok(Some(libs.clone()));
            }
            cache.home_libraries_generation
        };
        let key = self.home_cache_key(session);
        let Some(feed) = self.store.home_cache(&key)? else {
            return Ok(None);
        };
        {
            let mut cache = self.lock_caches()?;
            if cache.home_libraries_generation == generation {
                cache
                    .home_libraries
                    .insert(session.account_id.clone(), feed.libraries.clone());
            }
        }
        Ok(Some(feed.libraries))
    }

    pub(crate) async fn favorites(
        &self,
        unwatched_only: bool,
    ) -> Result<FavoritesFeed, ButterfinError> {
        let session = self.store.require_session()?;
        let widths = self.profile.image_widths();
        let (feed, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .favorites(&active_session, identity, unwatched_only, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(feed)
    }

    pub(crate) async fn idle_backdrops(
        &self,
        limit: u32,
    ) -> Result<Vec<IdleBackdropItem>, ButterfinError> {
        let session = self.store.require_session()?;
        let clamped_limit = limit.clamp(1, MAX_IDLE_BACKDROPS);
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .idle_backdrops(&active_session, identity, clamped_limit, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(items)
    }

    pub(crate) async fn library_page(
        &self,
        request: LibraryPageRequest,
    ) -> Result<LibraryPage, ButterfinError> {
        let session = self.store.require_session()?;
        let query = LibraryQuery::new(request)?;
        let widths = self.profile.image_widths();
        let (page, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let query = &query;
                async move {
                    media_server
                        .library_page(&active_session, identity, query, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(page)
    }

    pub(crate) async fn library_filters(
        &self,
        library_id: String,
        library_kind: LibraryKind,
    ) -> Result<LibraryFilterOptions, ButterfinError> {
        let session = self.store.require_session()?;
        let library_id = ItemId::parse(library_id)?;
        let cache_key = (
            session.server_id.clone(),
            session.user_id.clone(),
            library_id.as_str().to_string(),
            library_kind,
        );
        let generation = {
            let cache = self.lock_caches()?;
            if let Some(cached) = cache.filter_options.get(&cache_key) {
                return Ok(cached.clone());
            }
            cache.filter_options_generation
        };
        let (options, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let library_id = &library_id;
                async move {
                    media_server
                        .library_filters(&active_session, identity, library_id, library_kind)
                        .await
                }
            },
        )
        .await?;
        {
            let mut cache = self.lock_caches()?;
            if cache.filter_options_generation == generation {
                cache.filter_options.insert(cache_key, options.clone());
            }
        }
        Ok(options)
    }

    pub(crate) async fn collection_items(
        &self,
        collection_id: String,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let collection_id = ItemId::parse(collection_id)?;
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let collection_id = &collection_id;
                async move {
                    media_server
                        .collection_items(&active_session, identity, collection_id, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(items)
    }

    pub(crate) async fn genre_items(
        &self,
        genre: String,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let query = GenreQuery::new(genre, limit)?;
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let query = &query;
                async move {
                    media_server
                        .genre_items(&active_session, identity, query, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(items)
    }

    pub(crate) async fn can_scan_libraries(&self) -> Result<bool, ButterfinError> {
        let session = self.store.require_session()?;
        let cache_key = (session.server_id.clone(), session.user_id.clone());
        let generation = {
            let cache = self.lock_caches()?;
            if let Some(&cached) = cache.can_scan_libraries.get(&cache_key) {
                return Ok(cached);
            }
            cache.can_scan_generation
        };
        let (can_scan, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .can_scan_libraries(&active_session, identity)
                        .await
                }
            },
        )
        .await?;
        {
            let mut cache = self.lock_caches()?;
            if cache.can_scan_generation == generation {
                cache.can_scan_libraries.insert(cache_key, can_scan);
            }
        }
        Ok(can_scan)
    }

    pub(crate) async fn trigger_library_scan(
        &self,
        library_id: Option<String>,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let library_id = library_id.map(ItemId::parse).transpose()?;
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let library_id = library_id.as_ref();
                async move {
                    media_server
                        .trigger_library_scan(&active_session, identity, library_id)
                        .await
                }
            },
        )
        .await?;
        self.clear_filter_options_cache()?;
        Ok(())
    }

    pub(crate) async fn library_scan_status(&self) -> Result<LibraryScanStatus, ButterfinError> {
        let session = self.store.require_session()?;
        let (status, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .library_scan_status(&active_session, identity)
                        .await
                }
            },
        )
        .await?;
        Ok(status)
    }

    fn clear_filter_options_cache(&self) -> Result<(), ButterfinError> {
        let mut cache = self.lock_caches()?;
        cache.filter_options_generation = cache.filter_options_generation.wrapping_add(1);
        cache.filter_options.clear();
        Ok(())
    }

    fn lock_caches(&self) -> Result<MutexGuard<'_, CatalogCaches>, ButterfinError> {
        self.caches.lock().map_err(|_| ButterfinError::Storage {
            reason: "catalog cache lock poisoned".into(),
        })
    }

    pub(crate) fn library_view_preferences(
        &self,
    ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(HashMap::new());
        };
        self.store
            .library_view_preferences(&session.server_id, &session.user_id)
    }

    pub(crate) fn save_library_view_preferences(
        &self,
        library_id: String,
        prefs: LibraryViewPreferences,
    ) -> Result<LibraryViewPreferences, ButterfinError> {
        let session = self.store.require_session()?;
        let library_id = ItemId::parse(library_id)?;
        let normalized = prefs.normalized()?;
        self.store.save_library_view_preferences(
            &session.server_id,
            &session.user_id,
            library_id.as_str(),
            &normalized,
        )?;
        Ok(normalized)
    }

    pub(crate) async fn series_overview(
        &self,
        series_id: String,
    ) -> Result<SeriesOverview, ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        let widths = self.profile.image_widths();
        let account_id = session.account_id.clone();
        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let series_id = &series_id;
                async move {
                    media_server
                        .series(&active_session, identity, series_id, widths)
                        .await
                }
            },
        )
        .await
        {
            Ok((mut overview, used_session)) => {
                let lookup_id = if overview.id.trim().is_empty() {
                    series_id.as_str()
                } else {
                    overview.id.as_str()
                };
                overview.saved_track_preference = self
                    .store
                    .series_track_preference(&used_session.account_id, lookup_id)?;
                Ok(overview)
            }
            Err(err @ ButterfinError::Network { .. }) => {
                if let Some(offline) =
                    self.offline_series_overview(&account_id, series_id.as_str())?
                {
                    Ok(offline)
                } else {
                    Err(err)
                }
            }
            Err(err) => Err(err),
        }
    }

    pub(crate) async fn season_episodes(
        &self,
        series_id: String,
        season_id: String,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        let season_id = ItemId::parse(season_id)?;
        let widths = self.profile.image_widths();
        let account_id = session.account_id.clone();
        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let series_id = &series_id;
                let season_id = &season_id;
                async move {
                    media_server
                        .season_episodes(&active_session, identity, series_id, season_id, widths)
                        .await
                }
            },
        )
        .await
        {
            Ok((episodes, _)) => Ok(episodes),
            Err(err @ ButterfinError::Network { .. }) => {
                let offline = self.offline_season_episodes(
                    &account_id,
                    series_id.as_str(),
                    season_id.as_str(),
                )?;
                if offline.is_empty() {
                    Err(err)
                } else {
                    Ok(offline)
                }
            }
            Err(err) => Err(err),
        }
    }

    pub(crate) async fn item_detail(&self, item_id: String) -> Result<ItemDetail, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let widths = self.profile.image_widths();
        let account_id = session.account_id.clone();
        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let item_id = &item_id;
                async move {
                    media_server
                        .detail(&active_session, identity, item_id, widths)
                        .await
                }
            },
        )
        .await
        {
            Ok((detail, _)) => Ok(detail),
            Err(err @ ButterfinError::Network { .. }) => {
                if let Some(offline) = self.offline_item_detail(&account_id, item_id.as_str())? {
                    Ok(offline)
                } else {
                    Err(err)
                }
            }
            Err(err) => Err(err),
        }
    }

    pub(crate) async fn set_played(
        &self,
        item_id: String,
        played: bool,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let (_, used_session) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let item_id = &item_id;
                async move {
                    media_server
                        .set_played(&active_session, identity, item_id, played)
                        .await
                }
            },
        )
        .await?;
        let next_position_ms = if played {
            0
        } else {
            self.store
                .download_for_item(&used_session.account_id, item_id.as_str())?
                .map_or(0, |download| download.resume_position_ms)
        };
        self.store.update_download_playback_state(
            &used_session.account_id,
            item_id.as_str(),
            next_position_ms,
            played,
            true,
        )
    }

    pub(crate) async fn set_favorite(
        &self,
        item_id: String,
        favorite: bool,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let item_id = &item_id;
                async move {
                    media_server
                        .set_favorite(&active_session, identity, item_id, favorite)
                        .await
                }
            },
        )
        .await?;
        Ok(())
    }

    pub(crate) async fn clear_resume_progress(
        &self,
        item_id: String,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let (_, used_session) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let item_id = &item_id;
                async move {
                    media_server
                        .clear_resume_progress(&active_session, identity, item_id)
                        .await
                }
            },
        )
        .await?;
        let is_played = self
            .store
            .download_for_item(&used_session.account_id, item_id.as_str())?
            .is_some_and(|download| download.is_played);
        self.store.update_download_playback_state(
            &used_session.account_id,
            item_id.as_str(),
            0,
            is_played,
            true,
        )
    }

    pub(crate) async fn search(
        &self,
        query: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let trimmed = query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        self.execute_search(SearchQuery::new(trimmed, scope, limit)?)
            .await
    }

    pub(crate) async fn search_by_person(
        &self,
        person_id: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.execute_search(SearchQuery::by_person(person_id, scope, limit)?)
            .await
    }

    async fn execute_search(&self, query: SearchQuery) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let query = &query;
                async move {
                    media_server
                        .search(&active_session, identity, query, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(items)
    }

    fn home_cache_key(&self, session: &ActiveSession) -> String {
        let widths = self.profile.image_widths();
        format!(
            "{}:{}:{}:{}x{}x{}",
            session.server_id,
            session.user_id,
            self.profile.cache_tag(),
            widths.poster_px,
            widths.card_px,
            widths.backdrop_px,
        )
    }

    fn filter_completed(&self, rows: Vec<StoredDownload>) -> Vec<StoredDownload> {
        rows.into_iter()
            .filter(|row| row.status == DownloadStatus::Completed && self.has_local_media(row))
            .collect()
    }

    fn completed_downloads(&self, account_id: &str) -> Result<Vec<StoredDownload>, ButterfinError> {
        Ok(self.filter_completed(self.store.downloads_for_account(account_id)?))
    }

    fn completed_series_downloads(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Vec<StoredDownload>, ButterfinError> {
        Ok(self.filter_completed(self.store.downloads_for_series(account_id, series_id)?))
    }

    fn has_local_media(&self, row: &StoredDownload) -> bool {
        self.downloads_root
            .as_deref()
            .zip(row.media_rel_path.as_deref())
            .is_some_and(|(root, rel)| root.join(&row.download_id).join(rel).is_file())
    }

    fn inject_downloads_rail(
        &self,
        account_id: &str,
        layout: &HomeLayoutPreferences,
        feed: &mut HomeFeed,
        force_top: bool,
    ) -> Result<(), ButterfinError> {
        feed.rails.retain(|rail| rail.kind != RailKind::Downloads);
        if !self.profile.supports_downloads() {
            return Ok(());
        }
        let reconciled = layout.reconcile(&feed.libraries, self.profile);
        if !force_top && !reconciled.is_section_visible(&HomeSectionId::Downloads) {
            return Ok(());
        }
        let completed = self.completed_downloads(account_id)?;
        let cards = build_downloads_rail_cards(&completed, self.downloads_root.as_deref());
        if cards.is_empty() {
            return Ok(());
        }
        let downloads_rail = MediaRail {
            id: RAIL_DOWNLOADS.into(),
            kind: RailKind::Downloads,
            items: cards,
        };
        if force_top {
            feed.rails.insert(0, downloads_rail);
            return Ok(());
        }
        let Some(downloads_section_pos) = reconciled
            .sections
            .iter()
            .position(|section| section.id == HomeSectionId::Downloads)
        else {
            feed.rails.push(downloads_rail);
            return Ok(());
        };
        let insert_index = feed
            .rails
            .iter()
            .enumerate()
            .filter(|(_, rail)| {
                reconciled.sections[..downloads_section_pos]
                    .iter()
                    .any(|s| s.visible && rail_matches_section(&rail.kind, &s.id))
            })
            .map(|(idx, _)| idx + 1)
            .next_back()
            .unwrap_or(0);
        feed.rails.insert(insert_index, downloads_rail);
        Ok(())
    }

    fn offline_item_detail(
        &self,
        account_id: &str,
        item_id: &str,
    ) -> Result<Option<ItemDetail>, ButterfinError> {
        let Some(download) = self.store.download_for_item(account_id, item_id)? else {
            return Ok(None);
        };
        if download.status != DownloadStatus::Completed || !self.has_local_media(&download) {
            return Ok(None);
        }
        let root = self.downloads_root.as_deref();
        let poster_url = local_poster_uri(root, &download.download_id, download.has_poster);
        let backdrop_url =
            local_backdrop_uri(root, &download.download_id).or_else(|| poster_url.clone());
        let progress = download.snapshot.duration_ms.and_then(|dur| {
            progress_fraction(
                None,
                Some(ms_to_ticks(download.resume_position_ms)),
                Some(ms_to_ticks(dur)),
            )
        });
        Ok(Some(ItemDetail {
            id: download.item_id,
            title: download.title,
            subtitle: download.snapshot.subtitle,
            metadata: download.snapshot.metadata,
            overview: download.snapshot.overview,
            tagline: download.snapshot.tagline,
            genres: download.snapshot.genres,
            directors: Vec::new(),
            writers: Vec::new(),
            cast: Vec::new(),
            media_badges: download.snapshot.media_badges,
            media_versions: Vec::new(),
            kind: download.media_kind,
            backdrop_url,
            poster_url,
            series_id: download.series_id,
            series_name: download.series_name,
            progress_fraction: progress,
            can_start_over: download.resume_position_ms > 0,
            is_played: download.is_played,
            is_favorite: false,
            resume_position_ms: download.resume_position_ms,
            similar: Vec::new(),
            extras: Vec::new(),
            local_trailer_id: None,
        }))
    }

    fn offline_series_overview(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Option<SeriesOverview>, ButterfinError> {
        let mut episodes = self.completed_series_downloads(account_id, series_id)?;
        if episodes.is_empty() {
            return Ok(None);
        }
        sort_downloaded_episodes(&mut episodes);

        let mut seasons_map: BTreeMap<(u32, String), Vec<&StoredDownload>> = BTreeMap::new();
        for ep in &episodes {
            let sort_key = ep.season_number.unwrap_or(u32::MAX);
            let sid = offline_season_id(ep.season_id.as_deref(), ep.season_number);
            seasons_map.entry((sort_key, sid)).or_default().push(ep);
        }

        let seasons: Vec<SeasonSummary> = seasons_map
            .iter()
            .map(|((_, sid), eps)| SeasonSummary {
                id: sid.clone(),
                name: eps
                    .iter()
                    .find_map(|e| e.snapshot.season_name.clone())
                    .unwrap_or_default(),
                index_number: eps.iter().find_map(|e| e.season_number),
                episode_count: Some(u32::try_from(eps.len()).unwrap_or(u32::MAX)),
            })
            .collect();

        let focus = episodes
            .iter()
            .find(|ep| !ep.is_played && ep.resume_position_ms > 0)
            .or_else(|| episodes.iter().find(|ep| !ep.is_played))
            .unwrap_or(&episodes[0]);
        let selected_season_id = offline_season_id(focus.season_id.as_deref(), focus.season_number);
        let root = self.downloads_root.as_deref();
        let season_episodes: Vec<EpisodeItem> = seasons_map
            .iter()
            .find(|((_, sid), _)| *sid == selected_season_id)
            .map(|(_, eps)| {
                eps.iter()
                    .map(|ep| stored_download_to_episode_item(ep, root))
                    .collect()
            })
            .unwrap_or_default();

        let first = &episodes[0];
        let backdrop_url = episodes
            .iter()
            .find_map(|ep| local_backdrop_uri(root, &ep.download_id))
            .or_else(|| {
                episodes
                    .iter()
                    .find_map(|ep| local_poster_uri(root, &ep.download_id, ep.has_poster))
            });
        let saved_track_preference = self.store.series_track_preference(account_id, series_id)?;

        Ok(Some(SeriesOverview {
            id: series_id.to_string(),
            title: episodes
                .iter()
                .find_map(|ep| ep.series_name.clone())
                .unwrap_or_else(|| first.title.clone()),
            metadata: ItemMetadata::default(),
            overview: None,
            backdrop_url,
            seasons,
            selected_season_id: Some(selected_season_id),
            focus_episode_id: Some(focus.item_id.clone()),
            episodes: season_episodes,
            saved_track_preference,
        }))
    }

    fn offline_season_episodes(
        &self,
        account_id: &str,
        series_id: &str,
        season_id: &str,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        let mut episodes: Vec<StoredDownload> = self
            .completed_series_downloads(account_id, series_id)?
            .into_iter()
            .filter(|d| offline_season_id(d.season_id.as_deref(), d.season_number) == season_id)
            .collect();
        sort_downloaded_episodes(&mut episodes);
        let root = self.downloads_root.as_deref();
        Ok(episodes
            .iter()
            .map(|ep| stored_download_to_episode_item(ep, root))
            .collect())
    }
}

fn offline_season_id(season_id: Option<&str>, season_number: Option<u32>) -> String {
    if let Some(sid) = season_id {
        return sid.to_string();
    }
    match season_number {
        Some(num) => format!("offline-season-{num}"),
        None => "offline-season-unknown".into(),
    }
}

fn rail_matches_section(rail: &RailKind, section: &HomeSectionId) -> bool {
    match (rail, section) {
        (RailKind::ContinueWatching, HomeSectionId::ContinueWatching)
        | (RailKind::Downloads, HomeSectionId::Downloads)
        | (RailKind::Favorites, HomeSectionId::Favorites)
        | (RailKind::Collections, HomeSectionId::Collections) => true,
        (
            RailKind::Latest { library_id, .. },
            HomeSectionId::LatestLibrary {
                library_id: section_lib,
            },
        ) => library_id == section_lib,
        (
            RailKind::ContinueWatching
            | RailKind::Downloads
            | RailKind::Favorites
            | RailKind::Collections
            | RailKind::Latest { .. },
            HomeSectionId::ContinueWatching
            | HomeSectionId::Downloads
            | HomeSectionId::Favorites
            | HomeSectionId::Collections
            | HomeSectionId::LatestLibrary { .. },
        ) => false,
    }
}

fn local_poster_uri(
    downloads_root: Option<&Path>,
    download_id: &str,
    has_poster: bool,
) -> Option<String> {
    if !has_poster {
        return None;
    }
    let root = downloads_root?;
    let path = root.join(download_id).join(POSTER_FILENAME);
    path.is_file().then(|| path_to_file_uri(&path))
}

fn local_backdrop_uri(downloads_root: Option<&Path>, download_id: &str) -> Option<String> {
    let root = downloads_root?;
    let path = root.join(download_id).join(BACKDROP_FILENAME);
    path.is_file().then(|| path_to_file_uri(&path))
}

fn sort_downloaded_episodes(episodes: &mut [StoredDownload]) {
    episodes.sort_by(|a, b| a.episode_sort_key().cmp(&b.episode_sort_key()));
}

fn stored_download_to_episode_item(
    download: &StoredDownload,
    downloads_root: Option<&Path>,
) -> EpisodeItem {
    let duration_ticks = download.snapshot.duration_ms.map(ms_to_ticks);
    let pos_ticks =
        (download.resume_position_ms > 0).then(|| ms_to_ticks(download.resume_position_ms));
    EpisodeItem {
        id: download.item_id.clone(),
        title: download.episode_title().to_string(),
        season_number: download.season_number,
        episode_number: download.episode_number,
        metadata: download.snapshot.metadata.clone(),
        overview: download.snapshot.overview.clone(),
        image_url: local_poster_uri(downloads_root, &download.download_id, download.has_poster),
        progress_fraction: progress_fraction(None, pos_ticks, duration_ticks),
        resume_position_ms: download.resume_position_ms,
        remaining_minutes: remaining_minutes(pos_ticks, duration_ticks),
        can_resume: download.resume_position_ms > 0,
        is_played: download.is_played,
        is_favorite: false,
    }
}

fn build_downloaded_movie_cards(
    completed: &[StoredDownload],
    downloads_root: Option<&Path>,
    direct_play: bool,
) -> Vec<(i64, MediaCard)> {
    completed
        .iter()
        .filter(|row| row.media_kind != MediaKind::Episode)
        .map(|row| {
            let duration_ticks = row.snapshot.duration_ms.map(ms_to_ticks);
            let pos_ticks =
                (row.resume_position_ms > 0).then(|| ms_to_ticks(row.resume_position_ms));
            let image_url = local_poster_uri(downloads_root, &row.download_id, row.has_poster);
            let backdrop_url =
                local_backdrop_uri(downloads_root, &row.download_id).or_else(|| image_url.clone());
            let card = MediaCard {
                id: row.item_id.clone(),
                title: row.title.clone(),
                subtitle: row.snapshot.subtitle.clone(),
                metadata: row.snapshot.metadata.clone(),
                overview: row.snapshot.overview.clone(),
                badge: remaining_minutes(pos_ticks, duration_ticks)
                    .map(|minutes| CardBadge::RemainingMinutes { minutes }),
                kind: row.media_kind,
                aspect: CardAspect::Poster,
                click_action: if direct_play {
                    CardClickAction::Play
                } else {
                    click_action_for(row.media_kind)
                },
                series_id: None,
                series_name: None,
                image_url,
                backdrop_url,
                progress_fraction: progress_fraction(None, pos_ticks, duration_ticks),
                can_resume: row.resume_position_ms > 0,
                is_played: row.is_played,
                is_favorite: false,
            };
            (row.updated_at_ms.max(row.created_at_ms), card)
        })
        .collect()
}

fn build_downloaded_series_cards(
    completed: &[StoredDownload],
    downloads_root: Option<&Path>,
) -> Vec<(i64, MediaCard)> {
    let mut by_series: HashMap<String, Vec<&StoredDownload>> = HashMap::new();
    for row in completed {
        if row.media_kind == MediaKind::Episode
            && let Some(ref series_id) = row.series_id
        {
            by_series.entry(series_id.clone()).or_default().push(row);
        }
    }
    by_series
        .into_iter()
        .map(|(series_id, mut eps)| {
            eps.sort_by(|a, b| a.episode_sort_key().cmp(&b.episode_sort_key()));
            let first = eps[0];
            let unwatched =
                u32::try_from(eps.iter().filter(|e| !e.is_played).count()).unwrap_or(u32::MAX);
            let recency_ms = eps
                .iter()
                .map(|e| e.updated_at_ms.max(e.created_at_ms))
                .max()
                .unwrap_or(0);
            let image_url = eps
                .iter()
                .find_map(|ep| local_poster_uri(downloads_root, &ep.download_id, ep.has_poster));
            let backdrop_url = eps
                .iter()
                .find_map(|ep| local_backdrop_uri(downloads_root, &ep.download_id))
                .or_else(|| image_url.clone());
            let series_name = eps.iter().find_map(|ep| ep.series_name.clone());
            let card = MediaCard {
                id: series_id.clone(),
                title: series_name.clone().unwrap_or_else(|| first.title.clone()),
                subtitle: None,
                metadata: ItemMetadata::default(),
                overview: None,
                badge: (unwatched > 0).then_some(CardBadge::UnwatchedCount { count: unwatched }),
                kind: MediaKind::Series,
                aspect: CardAspect::Poster,
                click_action: CardClickAction::OpenSeries,
                series_id: Some(series_id),
                series_name,
                image_url,
                backdrop_url,
                progress_fraction: None,
                can_resume: false,
                is_played: unwatched == 0,
                is_favorite: false,
            };
            (recency_ms, card)
        })
        .collect()
}

fn build_downloads_rail_cards(
    completed: &[StoredDownload],
    downloads_root: Option<&Path>,
) -> Vec<MediaCard> {
    let mut cards = build_downloaded_movie_cards(completed, downloads_root, true);
    cards.extend(build_downloaded_series_cards(completed, downloads_root));
    cards.sort_by(|(ts_a, a), (ts_b, b)| {
        Reverse(*ts_a)
            .cmp(&Reverse(*ts_b))
            .then_with(|| {
                a.title
                    .to_ascii_lowercase()
                    .cmp(&b.title.to_ascii_lowercase())
            })
            .then_with(|| a.id.cmp(&b.id))
    });
    cards.into_iter().map(|(_, card)| card).collect()
}
