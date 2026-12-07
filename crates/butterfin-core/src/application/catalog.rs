use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::presentation::MAX_IDLE_BACKDROPS;
use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DisplayProfile, EpisodeItem, FavoritesFeed,
    GenreQuery, HomeFeed, HomeLayoutPreferences, IdleBackdropItem, ItemDetail, ItemId,
    LibraryFilterOptions, LibraryKind, LibraryPage, LibraryPageRequest, LibraryQuery,
    LibraryScanStatus, LibrarySummary, LibraryViewPreferences, LocalStore, MediaCard, MediaServer,
    SearchQuery, SearchScope, SeriesOverview,
};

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
            caches: Mutex::new(CatalogCaches::default()),
        }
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
                    .insert(session.account_id, feed.libraries.clone());
            }
        }
        Ok(cached)
    }

    pub(crate) async fn refresh_home(&self) -> Result<HomeFeed, ButterfinError> {
        let session = self.store.require_session()?;
        let layout = self
            .store
            .home_layout_preferences(&session.account_id)?
            .unwrap_or_default();
        let generation = self.lock_caches()?.home_libraries_generation;
        let widths = self.profile.image_widths();
        let (feed, used_session) = execute_with_failover(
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
        .await?;
        let key = self.home_cache_key(&used_session);
        let saved = self
            .store
            .save_home_cache_if_current(&used_session, &layout, &key, &feed)?;
        if saved {
            let mut cache = self.lock_caches()?;
            if cache.home_libraries_generation == generation {
                cache
                    .home_libraries
                    .insert(used_session.account_id.clone(), feed.libraries.clone());
            }
        }
        Ok(feed)
    }

    pub(crate) fn home_layout_preferences(&self) -> Result<HomeLayoutPreferences, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(HomeLayoutPreferences::default());
        };
        let stored = self.store.home_layout_preferences(&session.account_id)?;
        let libraries = self.known_home_libraries(&session)?;
        Ok(match (stored, libraries) {
            (stored, Some(libs)) => stored.unwrap_or_default().reconcile(&libs),
            (Some(prefs), None) if !prefs.sections.is_empty() => prefs.normalized_without_pruning(),
            (Some(_), None) | (None, None) => HomeLayoutPreferences::default_for_libraries(&[]),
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
            ));
        }
        let normalized = match libraries.as_deref() {
            Some(libs) => prefs.reconcile(libs),
            None => prefs.normalized_without_pruning(),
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
        let (mut overview, used_session) = execute_with_failover(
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
        .await?;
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

    pub(crate) async fn season_episodes(
        &self,
        series_id: String,
        season_id: String,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        let season_id = ItemId::parse(season_id)?;
        let widths = self.profile.image_widths();
        let (episodes, _) = execute_with_failover(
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
        .await?;
        Ok(episodes)
    }

    pub(crate) async fn item_detail(&self, item_id: String) -> Result<ItemDetail, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let widths = self.profile.image_widths();
        let (detail, _) = execute_with_failover(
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
        .await?;
        Ok(detail)
    }

    pub(crate) async fn set_played(
        &self,
        item_id: String,
        played: bool,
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
                        .set_played(&active_session, identity, item_id, played)
                        .await
                }
            },
        )
        .await?;
        Ok(())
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
                        .clear_resume_progress(&active_session, identity, item_id)
                        .await
                }
            },
        )
        .await?;
        Ok(())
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
        let session = self.store.require_session()?;
        let search_query = SearchQuery::new(trimmed, scope, limit)?;
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let search_query = &search_query;
                async move {
                    media_server
                        .search(&active_session, identity, search_query, widths)
                        .await
                }
            },
        )
        .await?;
        Ok(items)
    }

    pub(crate) async fn search_by_person(
        &self,
        person_id: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let search_query = SearchQuery::by_person(person_id, scope, limit)?;
        let widths = self.profile.image_widths();
        let (items, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let search_query = &search_query;
                async move {
                    media_server
                        .search(&active_session, identity, search_query, widths)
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
}
