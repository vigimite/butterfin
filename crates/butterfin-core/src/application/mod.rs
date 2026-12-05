mod auth;
mod catalog;
mod playback;

pub(crate) use auth::AuthService;
pub(crate) use catalog::CatalogService;
pub(crate) use playback::PlaybackService;

#[cfg(test)]
mod tests {
    use std::collections::HashMap;
    use std::sync::{Arc, Mutex};

    use super::*;
    use crate::domain::{
        ActiveSession, ButterfinError, CardAspect, CardClickAction, DeviceIdentity, DisplayProfile,
        EpisodeItem, HdrCapabilities, HomeFeed, ImageWidths, ItemDetail, ItemId, LibraryKind,
        LibraryPage, LibraryQuery, LibrarySort, LibrarySummary, LocalStore, MediaCard, MediaKind,
        MediaRail, MediaServer, PlayMethod, PlaybackEvent, PlaybackPlan, PlaybackReport, RailKind,
        SeriesOverview, ServerInfo, ServerUrl,
    };

    #[derive(Default)]
    struct FakeStore {
        session: Mutex<Option<ActiveSession>>,
        cache: Mutex<HashMap<String, HomeFeed>>,
    }

    impl LocalStore for FakeStore {
        fn device_id(&self) -> Result<String, ButterfinError> {
            Ok("dev-test".into())
        }

        fn session(&self) -> Result<Option<ActiveSession>, ButterfinError> {
            Ok(self.session.lock().unwrap().clone())
        }

        fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError> {
            *self.session.lock().unwrap() = Some(session.clone());
            Ok(())
        }

        fn delete_session(&self) -> Result<(), ButterfinError> {
            *self.session.lock().unwrap() = None;
            self.cache.lock().unwrap().clear();
            Ok(())
        }

        fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError> {
            Ok(self.cache.lock().unwrap().get(cache_key).cloned())
        }

        fn save_home_cache(&self, cache_key: &str, feed: &HomeFeed) -> Result<(), ButterfinError> {
            self.cache
                .lock()
                .unwrap()
                .insert(cache_key.to_string(), feed.clone());
            Ok(())
        }
    }

    #[derive(Default)]
    struct FakeServer {
        home_feed: Mutex<Option<HomeFeed>>,
        home_widths: Mutex<Vec<ImageWidths>>,
        search_queries: Mutex<Vec<(String, u32)>>,
        playback_plan: Mutex<Option<PlaybackPlan>>,
        reported: Mutex<Vec<PlaybackReport>>,
        played_updates: Mutex<Vec<(String, bool)>>,
    }

    impl MediaServer for FakeServer {
        async fn ping(&self, server_url: &ServerUrl) -> Result<ServerInfo, ButterfinError> {
            Ok(ServerInfo {
                id: "srv-1".into(),
                server_name: format!("Server at {}", server_url.as_str()),
                version: "10.11.0".into(),
                product_name: "Jellyfin Server".into(),
                startup_wizard_completed: true,
            })
        }

        async fn authenticate(
            &self,
            server_url: &ServerUrl,
            _identity: &DeviceIdentity,
            username: &str,
            _password: &str,
        ) -> Result<ActiveSession, ButterfinError> {
            Ok(ActiveSession {
                server_url: server_url.clone(),
                server_name: "Home Jellyfin".into(),
                server_id: "srv-1".into(),
                user_id: "usr-1".into(),
                username: username.to_string(),
                access_token: "tok-123".into(),
            })
        }

        async fn home(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            widths: ImageWidths,
        ) -> Result<HomeFeed, ButterfinError> {
            self.home_widths.lock().unwrap().push(widths);
            Ok(self
                .home_feed
                .lock()
                .unwrap()
                .clone()
                .unwrap_or(HomeFeed {
                    libraries: vec![LibrarySummary {
                        id: "lib-1".into(),
                        name: "Movies".into(),
                        kind: LibraryKind::Movies,
                    }],
                    rails: vec![MediaRail {
                        id: "continue-watching".into(),
                        title: "Continue Watching".into(),
                        kind: RailKind::ContinueWatching,
                        items: vec![sample_card("mov-1")],
                    }],
                }))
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
                meta_line: None,
                overview: None,
                backdrop_url: None,
                seasons: Vec::new(),
                selected_season_id: None,
                episodes: Vec::new(),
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
                subtitle: Some("2021".into()),
                meta_line: Some("2021 · 2h 35m".into()),
                overview: None,
                kind: MediaKind::Movie,
                backdrop_url: None,
                poster_url: None,
                series_id: None,
                series_name: None,
                primary_action_label: "Play".into(),
                can_start_over: false,
                is_played: false,
                resume_position_ms: 0,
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

        async fn search(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            query: &str,
            limit: u32,
            _widths: ImageWidths,
        ) -> Result<Vec<MediaCard>, ButterfinError> {
            self.search_queries
                .lock()
                .unwrap()
                .push((query.to_string(), limit));
            Ok(vec![sample_card("found-1")])
        }

        async fn playback(
            &self,
            _session: &ActiveSession,
            _identity: &DeviceIdentity,
            item_id: &ItemId,
            _hdr: HdrCapabilities,
        ) -> Result<PlaybackPlan, ButterfinError> {
            Ok(self
                .playback_plan
                .lock()
                .unwrap()
                .clone()
                .unwrap_or(PlaybackPlan {
                    item_id: item_id.as_str().into(),
                    media_source_id: "src-1".into(),
                    play_session_id: "ps-1".into(),
                    title: "Dune".into(),
                    subtitle: Some("2021".into()),
                    stream_url: "https://jf.local/Videos/mov-1/stream".into(),
                    auth_header: "MediaBrowser ...".into(),
                    play_method: PlayMethod::DirectPlay,
                    method_label: "Direct Play".into(),
                    is_hls: false,
                    resume_position_ms: 95_000,
                    duration_ms: Some(9_300_000),
                    external_subtitles: Vec::new(),
                }))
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
    }

    fn sample_card(id: &str) -> MediaCard {
        MediaCard {
            id: id.into(),
            title: "Dune".into(),
            subtitle: Some("2021".into()),
            meta_line: Some("2021 · 2h 35m".into()),
            overview: None,
            badge: None,
            kind: MediaKind::Movie,
            aspect: CardAspect::Poster,
            click_action: CardClickAction::Play,
            image_url: None,
            backdrop_url: None,
            progress_fraction: None,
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
        assert!(
            auth.sign_in("https://jf.local", "   ", "pw")
                .await
                .is_err()
        );

        let info = auth.ping("https://jf.local/").await.unwrap();
        assert_eq!(info.server_name, "Server at https://jf.local");

        let summary = auth
            .sign_in("https://jf.local/", " alice ", "pw")
            .await
            .unwrap();
        assert_eq!(summary.server_url, "https://jf.local");
        assert_eq!(summary.username, "alice");
        assert_eq!(auth.session().unwrap(), Some(summary));

        auth.sign_out().unwrap();
        assert!(auth.session().unwrap().is_none());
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
        assert_eq!(catalog.refresh_home().await, Err(ButterfinError::NotSignedIn));

        assert!(catalog.search("   ".into(), 20).await.unwrap().is_empty());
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

        let hits = catalog.search("  dune  ".into(), 999).await.unwrap();
        assert_eq!(hits.len(), 1);
        assert_eq!(
            *server.search_queries.lock().unwrap(),
            vec![("dune".to_string(), 100)]
        );

        let page = catalog
            .library_page("lib-1".into(), LibrarySort::TitleAsc, Some("d".into()), 0, 24)
            .await
            .unwrap();
        assert_eq!(page.total_count, 10);

        catalog.set_played("mov-1".into(), true).await.unwrap();
        assert_eq!(
            *server.played_updates.lock().unwrap(),
            vec![("mov-1".to_string(), true)]
        );

        auth.sign_out().unwrap();
        assert_eq!(catalog.cached_home().unwrap(), None);
    }

    #[tokio::test]
    async fn playback_service_zeroes_resume_position_when_start_over_requested() {
        let server = Arc::new(FakeServer::default());
        let store = Arc::new(FakeStore::default());
        let auth = AuthService::new(Arc::clone(&server), Arc::clone(&store), test_identity());
        let playback = PlaybackService::new(
            Arc::clone(&server),
            Arc::clone(&store),
            test_identity(),
            HdrCapabilities::SDR_ONLY,
        );

        assert_eq!(
            playback.resolve("mov-1".into(), true).await,
            Err(ButterfinError::NotSignedIn)
        );

        auth.sign_in("https://jf.local", "alice", "pw")
            .await
            .unwrap();

        let resumed = playback.resolve("mov-1".into(), true).await.unwrap();
        assert_eq!(resumed.resume_position_ms, 95_000);

        let fresh = playback.resolve("mov-1".into(), false).await.unwrap();
        assert_eq!(fresh.resume_position_ms, 0);

        playback
            .report(
                "mov-1".into(),
                "src-1".into(),
                "ps-1".into(),
                PlayMethod::DirectPlay,
                12_000,
                PlaybackEvent::Paused,
            )
            .await
            .unwrap();
        let reports = server.reported.lock().unwrap();
        assert_eq!(reports.len(), 1);
        assert_eq!(reports[0].event, PlaybackEvent::Paused);
        assert_eq!(reports[0].position_ms, 12_000);
    }
}
