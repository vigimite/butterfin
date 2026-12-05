use std::sync::Arc;

use crate::application::{AuthService, CatalogService, PlaybackService};
use crate::domain::{DeviceIdentity, LocalStore};
use crate::jellyfin::JellyfinServer;
use crate::sqlite::SqliteStore;

pub use crate::domain::{
    ButterfinError, CardAspect, CardClickAction, DisplayProfile, EpisodeItem, HdrCapabilities,
    HomeFeed, ItemDetail, LibraryKind, LibraryPage, LibrarySort, LibrarySummary, MediaCard,
    MediaKind, MediaRail, PlayMethod, PlaybackEvent, PlaybackPlan, RailKind, SeasonSummary,
    SeriesOverview, ServerInfo, SessionSummary, SubtitleTrack,
};

#[derive(uniffi::Object)]
pub struct ButterfinClient {
    auth: AuthService<JellyfinServer, SqliteStore>,
    catalog: CatalogService<JellyfinServer, SqliteStore>,
    playback: PlaybackService<JellyfinServer, SqliteStore>,
}

#[uniffi::export(async_runtime = "tokio")]
impl ButterfinClient {
    #[uniffi::constructor]
    pub fn new(
        data_dir: String,
        device_name: String,
        profile: DisplayProfile,
        hdr: HdrCapabilities,
    ) -> Result<Self, ButterfinError> {
        let store = Arc::new(SqliteStore::open(&data_dir)?);
        let device_id = store.device_id()?;
        let identity = DeviceIdentity::new(device_id, device_name);
        let media_server = Arc::new(JellyfinServer::new()?);

        let auth = AuthService::new(
            Arc::clone(&media_server),
            Arc::clone(&store),
            identity.clone(),
        );
        let catalog = CatalogService::new(
            Arc::clone(&media_server),
            Arc::clone(&store),
            identity.clone(),
            profile,
        );
        let playback = PlaybackService::new(media_server, store, identity, hdr);

        Ok(Self {
            auth,
            catalog,
            playback,
        })
    }

    pub fn active_session(&self) -> Result<Option<SessionSummary>, ButterfinError> {
        self.auth.session()
    }

    pub async fn ping_server(&self, server_url: String) -> Result<ServerInfo, ButterfinError> {
        self.auth.ping(&server_url).await
    }

    pub async fn sign_in(
        &self,
        server_url: String,
        username: String,
        password: String,
    ) -> Result<SessionSummary, ButterfinError> {
        self.auth.sign_in(&server_url, &username, &password).await
    }

    pub fn sign_out(&self) -> Result<(), ButterfinError> {
        self.auth.sign_out()
    }

    pub fn cached_home(&self) -> Result<Option<HomeFeed>, ButterfinError> {
        self.catalog.cached_home()
    }

    pub async fn refresh_home(&self) -> Result<HomeFeed, ButterfinError> {
        self.catalog.refresh_home().await
    }

    pub async fn library_page(
        &self,
        library_id: String,
        sort: LibrarySort,
        starts_with: Option<String>,
        start_index: u32,
        limit: u32,
    ) -> Result<LibraryPage, ButterfinError> {
        self.catalog
            .library_page(library_id, sort, starts_with, start_index, limit)
            .await
    }

    pub async fn series_overview(&self, series_id: String) -> Result<SeriesOverview, ButterfinError> {
        self.catalog.series_overview(series_id).await
    }

    pub async fn season_episodes(
        &self,
        series_id: String,
        season_id: String,
    ) -> Result<Vec<EpisodeItem>, ButterfinError> {
        self.catalog.season_episodes(series_id, season_id).await
    }

    pub async fn item_detail(&self, item_id: String) -> Result<ItemDetail, ButterfinError> {
        self.catalog.item_detail(item_id).await
    }

    pub async fn set_played(&self, item_id: String, played: bool) -> Result<(), ButterfinError> {
        self.catalog.set_played(item_id, played).await
    }

    pub async fn search(&self, query: String, limit: u32) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.search(query, limit).await
    }

    pub async fn resolve_playback(
        &self,
        item_id: String,
        resume: bool,
    ) -> Result<PlaybackPlan, ButterfinError> {
        self.playback.resolve(item_id, resume).await
    }

    pub async fn report_playback(
        &self,
        item_id: String,
        media_source_id: String,
        play_session_id: String,
        play_method: PlayMethod,
        position_ms: u64,
        event: PlaybackEvent,
    ) -> Result<(), ButterfinError> {
        self.playback
            .report(
                item_id,
                media_source_id,
                play_session_id,
                play_method,
                position_ms,
                event,
            )
            .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn butterfin_client_constructs_and_starts_signed_out() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap().to_string();

        let client = ButterfinClient::new(
            data_dir,
            "Pixel 8".into(),
            DisplayProfile::Mobile,
            HdrCapabilities {
                hdr10: false,
                hdr10_plus: false,
                hlg: false,
                dolby_vision: false,
            },
        )
        .unwrap();
        assert_eq!(client.active_session().unwrap(), None);
        assert_eq!(client.cached_home().unwrap(), None);
        client.sign_out().unwrap();
    }
}
