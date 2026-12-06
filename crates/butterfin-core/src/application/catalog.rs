use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DisplayProfile, EpisodeItem, FavoritesFeed,
    HomeFeed, ItemDetail, ItemId, LibraryFilterOptions, LibraryPage, LibraryPageRequest,
    LibraryQuery, LibraryViewPreferences, LocalStore, MediaCard, MediaServer, SearchQuery,
    SearchScope, SeriesOverview,
};

type FilterOptionsCacheKey = (String, String, String);

#[derive(Default)]
struct FilterOptionsCache {
    generation: u64,
    entries: HashMap<FilterOptionsCacheKey, LibraryFilterOptions>,
}

pub(crate) struct CatalogService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    filter_options_cache: Mutex<FilterOptionsCache>,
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
            filter_options_cache: Mutex::new(FilterOptionsCache::default()),
        }
    }

    pub(crate) fn clear_caches(&self) -> Result<(), ButterfinError> {
        let mut cache = self.lock_filter_options_cache()?;
        cache.generation = cache.generation.wrapping_add(1);
        cache.entries.clear();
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
        let key = self.home_cache_key(&session);
        self.store.save_home_cache(&key, &feed)?;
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

    pub(crate) async fn library_page(
        &self,
        request: LibraryPageRequest,
    ) -> Result<LibraryPage, ButterfinError> {
        let session = self.store.require_session()?;
        let query = LibraryQuery::new(request)?;
        self.media_server
            .library_page(&session, &self.identity, &query, self.profile.image_widths())
            .await
    }

    pub(crate) async fn library_filters(
        &self,
        library_id: String,
    ) -> Result<LibraryFilterOptions, ButterfinError> {
        let session = self.store.require_session()?;
        let library_id = ItemId::parse(library_id)?;
        let cache_key = (
            session.server_id.clone(),
            session.user_id.clone(),
            library_id.as_str().to_string(),
        );
        let generation = {
            let cache = self.lock_filter_options_cache()?;
            if let Some(cached) = cache.entries.get(&cache_key) {
                return Ok(cached.clone());
            }
            cache.generation
        };
        let options = self
            .media_server
            .library_filters(&session, &self.identity, &library_id)
            .await?;
        {
            let mut cache = self.lock_filter_options_cache()?;
            if cache.generation == generation {
                cache.entries.insert(cache_key, options.clone());
            }
        }
        Ok(options)
    }

    fn lock_filter_options_cache(
        &self,
    ) -> Result<MutexGuard<'_, FilterOptionsCache>, ButterfinError> {
        self.filter_options_cache
            .lock()
            .map_err(|_| ButterfinError::Storage {
                reason: "filter options cache lock poisoned".into(),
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
