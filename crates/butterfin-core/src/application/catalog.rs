use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::domain::presentation::MAX_IDLE_BACKDROPS;
use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DisplayProfile, EpisodeItem, FavoritesFeed,
    GenreQuery, HomeFeed, IdleBackdropItem, ItemDetail, ItemId, LibraryFilterOptions, LibraryKind,
    LibraryPage, LibraryPageRequest, LibraryQuery, LibraryScanStatus, LibraryViewPreferences,
    LocalStore, MediaCard, MediaServer, SearchQuery, SearchScope, SeriesOverview,
};

type FilterOptionsCacheKey = (String, String, String, LibraryKind);
type SessionCacheKey = (String, String);

#[derive(Default)]
struct CatalogCaches {
    filter_options_generation: u64,
    filter_options: HashMap<FilterOptionsCacheKey, LibraryFilterOptions>,
    can_scan_generation: u64,
    can_scan_libraries: HashMap<SessionCacheKey, bool>,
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
        Ok(())
    }

    pub(crate) fn cached_home(&self) -> Result<Option<HomeFeed>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(None);
        };
        let key = self.home_cache_key(&session);
        self.store.home_cache(&key)
    }

    pub(crate) async fn refresh_home(&self) -> Result<HomeFeed, ButterfinError> {
        let session = self.store.require_session()?;
        let feed = self
            .media_server
            .home(&session, &self.identity, self.profile.image_widths())
            .await?;
        if self
            .store
            .account_session(&session.account_id)?
            .is_some_and(|current| current.access_token == session.access_token)
        {
            let key = self.home_cache_key(&session);
            self.store.save_home_cache(&key, &feed)?;
        }
        Ok(feed)
    }

    pub(crate) async fn favorites(
        &self,
        unwatched_only: bool,
    ) -> Result<FavoritesFeed, ButterfinError> {
        let session = self.store.require_session()?;
        self.media_server
            .favorites(
                &session,
                &self.identity,
                unwatched_only,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn idle_backdrops(
        &self,
        limit: u32,
    ) -> Result<Vec<IdleBackdropItem>, ButterfinError> {
        let session = self.store.require_session()?;
        let clamped_limit = limit.clamp(1, MAX_IDLE_BACKDROPS);
        self.media_server
            .idle_backdrops(
                &session,
                &self.identity,
                clamped_limit,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn library_page(
        &self,
        request: LibraryPageRequest,
    ) -> Result<LibraryPage, ButterfinError> {
        let session = self.store.require_session()?;
        let query = LibraryQuery::new(request)?;
        self.media_server
            .library_page(
                &session,
                &self.identity,
                &query,
                self.profile.image_widths(),
            )
            .await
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
        let options = self
            .media_server
            .library_filters(&session, &self.identity, &library_id, library_kind)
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
        self.media_server
            .collection_items(
                &session,
                &self.identity,
                &collection_id,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn genre_items(
        &self,
        genre: String,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let query = GenreQuery::new(genre, limit)?;
        self.media_server
            .genre_items(
                &session,
                &self.identity,
                &query,
                self.profile.image_widths(),
            )
            .await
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
        let can_scan = self
            .media_server
            .can_scan_libraries(&session, &self.identity)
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
        self.media_server
            .trigger_library_scan(&session, &self.identity, library_id.as_ref())
            .await?;
        self.clear_filter_options_cache()?;
        Ok(())
    }

    pub(crate) async fn library_scan_status(&self) -> Result<LibraryScanStatus, ButterfinError> {
        let session = self.store.require_session()?;
        self.media_server
            .library_scan_status(&session, &self.identity)
            .await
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
        self.media_server
            .series(
                &session,
                &self.identity,
                &series_id,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn season_episodes(
        &self,
        series_id: String,
        season_id: String,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        let season_id = ItemId::parse(season_id)?;
        self.media_server
            .season_episodes(
                &session,
                &self.identity,
                &series_id,
                &season_id,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn item_detail(&self, item_id: String) -> Result<ItemDetail, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        self.media_server
            .detail(
                &session,
                &self.identity,
                &item_id,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn set_played(
        &self,
        item_id: String,
        played: bool,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        self.media_server
            .set_played(&session, &self.identity, &item_id, played)
            .await
    }

    pub(crate) async fn set_favorite(
        &self,
        item_id: String,
        favorite: bool,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        self.media_server
            .set_favorite(&session, &self.identity, &item_id, favorite)
            .await
    }

    pub(crate) async fn clear_resume_progress(
        &self,
        item_id: String,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        self.media_server
            .clear_resume_progress(&session, &self.identity, &item_id)
            .await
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
        self.media_server
            .search(
                &session,
                &self.identity,
                &search_query,
                self.profile.image_widths(),
            )
            .await
    }

    pub(crate) async fn search_by_person(
        &self,
        person_id: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        let session = self.store.require_session()?;
        let search_query = SearchQuery::by_person(person_id, scope, limit)?;
        self.media_server
            .search(
                &session,
                &self.identity,
                &search_query,
                self.profile.image_widths(),
            )
            .await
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
