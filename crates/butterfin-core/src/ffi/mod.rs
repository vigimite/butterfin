use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Arc;

use crate::application::{
    AuthService, CatalogService, DownloadService, PlaybackService, RemoteControlService,
    SettingsService,
};
use crate::domain::presentation::DEFAULT_DOWNLOAD_MIN_FREE_BYTES;
use crate::domain::{DeviceIdentity, LocalStore};
use crate::jellyfin::JellyfinServer;
use crate::sqlite::SqliteStore;

pub use crate::domain::{
    AccentPalette, AdjacentEpisode, AppSettings, AudioChannelLayout, AudioCodec,
    AudioCodecPreference, AudioNormalizationMode, AudioTrack, BitrateOption, ButterfinError,
    CardAspect, CardBadge, CardClickAction, CriticRating, DateFormatPreference, DiscoveredServer,
    DisplayProfile, DownloadBatchEpisode, DownloadCompatibilityWarning, DownloadDeleteScope,
    DownloadFailureReason, DownloadItem, DownloadPrepareResult, DownloadQuality,
    DownloadQualityOption, DownloadStatus, DownloadStepOutcome, DownloadTarget,
    EnqueueDownloadRequest, EpisodeItem, FavoritesFeed, HdrCapabilities, HomeFeed,
    HomeLayoutPreferences, HomeSectionConfig, HomeSectionId, IdleBackdropItem, IdleTimeoutOption,
    ItemDetail, ItemMetadata, ItemSubtitle, LanguageOption, LanguagePreferences,
    LibraryFilterOptions, LibraryFilters, LibraryKind, LibraryPage, LibraryPageRequest,
    LibraryScanStatus, LibrarySortBy, LibrarySummary, LibraryViewPreferences, MatchFrameRateMode,
    MediaBadges, MediaCard, MediaKind, MediaRail, MediaSegment, MediaSegmentKind, MediaStreamInfo,
    MediaVersionOption, OfflineSyncOutcome, PersonCredit, PlaybackChapter, PlaybackEvent,
    PlaybackMode, PlaybackOptions, PlaybackPlan, PlaybackPreference, PlaybackReportOutcome,
    PublicUser, QuickConnectAuthorizeOutcome, QuickConnectSession, QuickConnectStatus, RailKind,
    RemoteGeneralCommand, RemoteNowPlaying, RemotePlaystateCommand, RemoteSession,
    RemoteSubtitleResult, SavedAccount, SavedServer, SearchScope, SeasonSummary, SegmentSkipMode,
    SegmentSkipPreferences, SeriesOverview, SeriesSubtitlePreference, SeriesTrackPreference,
    ServerConnectionInfo, ServerEndpointKind, ServerInfo, ServerPushEvent, SessionSummary,
    SortOrder, StartupBehavior, SubtitleBackground, SubtitleCodec, SubtitleColor, SubtitleDelivery,
    SubtitleEdge, SubtitleMode, SubtitlePosition, SubtitleSelection, SubtitleSize, SubtitleStyle,
    SubtitleTrack, TimeFormatPreference, TrickplayTrack, VideoCodec, VideoCodecPreference,
    VideoResolutionTier, WatchStatusFilter,
};

#[derive(uniffi::Object)]
pub struct ButterfinClient {
    media_server: Arc<JellyfinServer>,
    auth: AuthService<JellyfinServer, SqliteStore>,
    catalog: CatalogService<JellyfinServer, SqliteStore>,
    downloads: Arc<DownloadService<JellyfinServer, SqliteStore>>,
    playback: PlaybackService<JellyfinServer, SqliteStore>,
    remote: RemoteControlService<JellyfinServer, SqliteStore>,
    settings: SettingsService<JellyfinServer, SqliteStore>,
}

#[uniffi::export(async_runtime = "tokio")]
impl ButterfinClient {
    #[uniffi::constructor]
    pub fn new(
        data_dir: String,
        downloads_dir: Option<String>,
        device_name: String,
        profile: DisplayProfile,
        hdr: HdrCapabilities,
        extra_root_certs_der: Vec<Vec<u8>>,
    ) -> Result<Self, ButterfinError> {
        let store = Arc::new(SqliteStore::open(&data_dir)?);
        let device_id = store.device_id()?;
        let identity = DeviceIdentity::new(device_id, device_name);
        let media_server = Arc::new(JellyfinServer::new(&extra_root_certs_der)?);
        let effective_downloads_root = profile
            .supports_downloads()
            .then_some(downloads_dir)
            .flatten()
            .and_then(|dir| {
                let trimmed = dir.trim();
                (!trimmed.is_empty()).then(|| PathBuf::from(trimmed))
            });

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
        )
        .with_downloads_root(effective_downloads_root.clone());
        let downloads = Arc::new(DownloadService::new(
            Arc::clone(&media_server),
            Arc::clone(&store),
            identity.clone(),
            profile,
            hdr,
            effective_downloads_root,
        ));
        let settings = SettingsService::new(
            Arc::clone(&media_server),
            Arc::clone(&store),
            identity.clone(),
        );
        let playback = PlaybackService::new(
            Arc::clone(&media_server),
            Arc::clone(&store),
            identity.clone(),
            profile,
            hdr,
        )
        .with_downloads(Arc::clone(&downloads));
        let remote = RemoteControlService::new(Arc::clone(&media_server), store, identity, profile);

        Ok(Self {
            media_server,
            auth,
            catalog,
            downloads,
            playback,
            remote,
            settings,
        })
    }

    pub fn active_session(&self) -> Result<Option<SessionSummary>, ButterfinError> {
        self.auth.session()
    }

    pub fn saved_accounts(&self) -> Result<Vec<SavedAccount>, ButterfinError> {
        self.auth.saved_accounts()
    }

    pub fn saved_servers(&self) -> Result<Vec<SavedServer>, ButterfinError> {
        self.auth.saved_servers()
    }

    pub fn set_account_pin(&self, account_id: String, pin: String) -> Result<(), ButterfinError> {
        self.auth.set_account_pin(&account_id, &pin)
    }

    pub fn clear_account_pin(
        &self,
        account_id: String,
        current_pin: String,
    ) -> Result<(), ButterfinError> {
        self.auth.clear_account_pin(&account_id, &current_pin)
    }

    pub fn verify_account_pin(
        &self,
        account_id: String,
        pin: String,
    ) -> Result<bool, ButterfinError> {
        self.auth.verify_account_pin(&account_id, &pin)
    }

    pub fn switch_account(&self, account_id: String) -> Result<SessionSummary, ButterfinError> {
        self.switch_account_with_pin(account_id, None)
    }

    pub fn switch_account_with_pin(
        &self,
        account_id: String,
        pin: Option<String>,
    ) -> Result<SessionSummary, ButterfinError> {
        let previous = self.active_account_id();
        let summary = self
            .auth
            .switch_account_with_pin(&account_id, pin.as_deref())?;
        if let Some(ref prev_account_id) = previous
            && prev_account_id != &summary.account_id
        {
            self.downloads.interrupt_account_active(prev_account_id)?;
        }
        self.remote.disconnect();
        self.clear_caches()?;
        Ok(summary)
    }

    pub async fn remove_account(&self, account_id: String) -> Result<(), ButterfinError> {
        let before = self.active_account_id();
        let trimmed = account_id.trim();
        let removing_active = before.as_deref() == Some(trimmed);
        let download_dirs = if !trimmed.is_empty() {
            self.downloads.interrupt_and_collect_account_dirs(trimmed)?
        } else {
            Vec::new()
        };
        if removing_active {
            self.remote.disconnect();
        }
        self.clear_caches()?;
        self.auth.remove_account(&account_id).await?;
        self.downloads.remove_dirs(&download_dirs);
        if removing_active || self.active_account_id() != before {
            self.remote.disconnect();
        }
        self.clear_caches()
    }

    pub async fn remove_server(&self, server_id: String) -> Result<(), ButterfinError> {
        let before = self.auth.session().ok().flatten();
        let before_account_id = before.as_ref().map(|s| s.account_id.clone());
        let trimmed = server_id.trim();
        let removing_active = before.as_ref().is_some_and(|s| s.server_id == trimmed);
        let download_dirs = if !trimmed.is_empty() {
            self.downloads.interrupt_and_collect_server_dirs(trimmed)?
        } else {
            Vec::new()
        };
        if removing_active {
            self.remote.disconnect();
        }
        self.clear_caches()?;
        self.auth.remove_server(&server_id).await?;
        self.downloads.remove_dirs(&download_dirs);
        if removing_active || self.active_account_id() != before_account_id {
            self.remote.disconnect();
        }
        self.clear_caches()
    }

    pub async fn discover_servers(
        &self,
        broadcast_addresses: Vec<String>,
    ) -> Vec<DiscoveredServer> {
        self.auth.discover_servers(&broadcast_addresses).await
    }

    pub async fn ping_server(&self, server_url: String) -> Result<ServerInfo, ButterfinError> {
        self.auth.ping(&server_url).await
    }

    pub async fn server_info(&self) -> Result<ServerInfo, ButterfinError> {
        self.auth.server_info().await
    }

    pub async fn update_server_endpoints(
        &self,
        server_id: String,
        local_url: Option<String>,
        remote_url: Option<String>,
        verify_connectivity: bool,
    ) -> Result<SavedServer, ButterfinError> {
        let updated = self
            .auth
            .update_server_endpoints(
                &server_id,
                local_url.as_deref(),
                remote_url.as_deref(),
                verify_connectivity,
            )
            .await?;
        self.clear_caches()?;
        self.remote.reconnect();
        Ok(updated)
    }

    pub async fn recheck_server_endpoint(&self) -> Result<Option<SessionSummary>, ButterfinError> {
        let (summary, changed) = self.auth.recheck_server_endpoint().await?;
        if changed {
            self.clear_caches()?;
            self.remote.reconnect();
        }
        Ok(summary)
    }

    pub async fn connect_server(
        &self,
        server_url: String,
    ) -> Result<ServerConnectionInfo, ButterfinError> {
        self.auth.connect_server(&server_url).await
    }

    pub async fn initiate_quick_connect(
        &self,
        server_url: String,
    ) -> Result<QuickConnectSession, ButterfinError> {
        self.auth.initiate_quick_connect(&server_url).await
    }

    pub async fn poll_quick_connect(
        &self,
        server_url: String,
        secret: String,
    ) -> Result<QuickConnectStatus, ButterfinError> {
        self.auth.poll_quick_connect(&server_url, &secret).await
    }

    pub async fn complete_quick_connect(
        &self,
        server_url: String,
        secret: String,
    ) -> Result<SessionSummary, ButterfinError> {
        let previous = self.active_account_id();
        let summary = self
            .auth
            .complete_quick_connect(&server_url, &secret)
            .await?;
        if let Some(ref prev_account_id) = previous
            && prev_account_id != &summary.account_id
        {
            self.downloads.interrupt_account_active(prev_account_id)?;
        }
        self.remote.disconnect();
        self.clear_caches()?;
        Ok(summary)
    }

    pub async fn authorize_quick_connect(
        &self,
        code: String,
    ) -> Result<QuickConnectAuthorizeOutcome, ButterfinError> {
        self.auth.authorize_quick_connect(&code).await
    }

    pub async fn sign_in(
        &self,
        server_url: String,
        username: String,
        password: String,
    ) -> Result<SessionSummary, ButterfinError> {
        let previous = self.active_account_id();
        let summary = self.auth.sign_in(&server_url, &username, &password).await?;
        if let Some(ref prev_account_id) = previous
            && prev_account_id != &summary.account_id
        {
            self.downloads.interrupt_account_active(prev_account_id)?;
        }
        self.remote.disconnect();
        self.clear_caches()?;
        Ok(summary)
    }

    pub async fn sign_out(&self) -> Result<(), ButterfinError> {
        let download_dirs = match self.active_account_id() {
            Some(ref account_id) => self
                .downloads
                .interrupt_and_collect_account_dirs(account_id)?,
            None => Vec::new(),
        };
        self.remote.disconnect();
        self.clear_caches()?;
        self.auth.sign_out().await?;
        self.downloads.remove_dirs(&download_dirs);
        self.clear_caches()
    }

    pub fn settings(&self) -> Result<AppSettings, ButterfinError> {
        self.settings.get()
    }

    pub fn set_accent(&self, accent: AccentPalette) -> Result<AppSettings, ButterfinError> {
        self.settings.set_accent(accent)
    }

    pub fn set_max_bitrate(
        &self,
        max_bitrate_bps: Option<u32>,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_max_bitrate(max_bitrate_bps)
    }

    pub fn set_seek_back_seconds(&self, seconds: u32) -> Result<AppSettings, ButterfinError> {
        self.settings.set_seek_back_seconds(seconds)
    }

    pub fn set_seek_forward_seconds(&self, seconds: u32) -> Result<AppSettings, ButterfinError> {
        self.settings.set_seek_forward_seconds(seconds)
    }

    pub fn set_subtitle_style(
        &self,
        subtitle_style: SubtitleStyle,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_subtitle_style(subtitle_style)
    }

    pub fn set_segment_skip_preferences(
        &self,
        preferences: SegmentSkipPreferences,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_segment_skip_preferences(preferences)
    }
    pub async fn user_language_preferences(&self) -> Result<LanguagePreferences, ButterfinError> {
        self.settings.user_language_preferences().await
    }

    pub async fn update_user_language_preferences(
        &self,
        preferences: LanguagePreferences,
    ) -> Result<LanguagePreferences, ButterfinError> {
        self.settings
            .update_user_language_preferences(preferences)
            .await
    }

    pub async fn available_languages(&self) -> Result<Vec<LanguageOption>, ButterfinError> {
        self.settings.available_languages().await
    }

    pub fn set_auto_play_next_episode(&self, enabled: bool) -> Result<AppSettings, ButterfinError> {
        self.settings.set_auto_play_next_episode(enabled)
    }

    pub fn set_idle_timeout_minutes(
        &self,
        minutes: Option<u32>,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_idle_timeout_minutes(minutes)
    }

    pub fn set_startup_behavior(
        &self,
        behavior: StartupBehavior,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_startup_behavior(behavior)
    }

    pub fn set_match_frame_rate_mode(
        &self,
        mode: MatchFrameRateMode,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_match_frame_rate_mode(mode)
    }

    pub fn set_audio_offset_ms(&self, offset_ms: i32) -> Result<AppSettings, ButterfinError> {
        self.settings.set_audio_offset_ms(offset_ms)
    }

    pub fn set_audio_normalization_mode(
        &self,
        mode: AudioNormalizationMode,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_audio_normalization_mode(mode)
    }

    pub fn set_time_format(
        &self,
        format: TimeFormatPreference,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_time_format(format)
    }

    pub fn set_date_format(
        &self,
        format: DateFormatPreference,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_date_format(format)
    }

    pub fn set_download_quality(
        &self,
        quality: DownloadQuality,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_download_quality(quality)
    }

    pub fn set_download_wifi_only(&self, enabled: bool) -> Result<AppSettings, ButterfinError> {
        self.settings.set_download_wifi_only(enabled)
    }

    pub fn set_delete_download_after_watching(
        &self,
        enabled: bool,
    ) -> Result<AppSettings, ButterfinError> {
        self.settings.set_delete_download_after_watching(enabled)
    }

    pub fn cached_home(&self) -> Result<Option<HomeFeed>, ButterfinError> {
        self.catalog.cached_home()
    }

    pub async fn refresh_home(&self) -> Result<HomeFeed, ButterfinError> {
        self.catalog.refresh_home().await
    }

    pub fn downloaded_library_cards(
        &self,
        library_kind: LibraryKind,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.downloaded_library_cards(library_kind)
    }

    pub fn home_layout_preferences(&self) -> Result<HomeLayoutPreferences, ButterfinError> {
        self.catalog.home_layout_preferences()
    }

    pub fn save_home_layout_preferences(
        &self,
        prefs: HomeLayoutPreferences,
    ) -> Result<HomeLayoutPreferences, ButterfinError> {
        self.catalog.save_home_layout_preferences(prefs)
    }

    pub fn reset_home_layout_preferences(&self) -> Result<HomeLayoutPreferences, ButterfinError> {
        self.catalog.reset_home_layout_preferences()
    }

    pub async fn favorites(&self, unwatched_only: bool) -> Result<FavoritesFeed, ButterfinError> {
        self.catalog.favorites(unwatched_only).await
    }

    pub async fn idle_backdrops(
        &self,
        limit: u32,
    ) -> Result<Vec<IdleBackdropItem>, ButterfinError> {
        self.catalog.idle_backdrops(limit).await
    }

    pub async fn library_page(
        &self,
        request: LibraryPageRequest,
    ) -> Result<LibraryPage, ButterfinError> {
        self.catalog.library_page(request).await
    }

    pub async fn library_filters(
        &self,
        library_id: String,
        library_kind: LibraryKind,
    ) -> Result<LibraryFilterOptions, ButterfinError> {
        self.catalog.library_filters(library_id, library_kind).await
    }

    pub async fn collection_items(
        &self,
        collection_id: String,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.collection_items(collection_id).await
    }

    pub async fn genre_items(
        &self,
        genre: String,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.genre_items(genre, limit).await
    }

    pub async fn can_scan_libraries(&self) -> Result<bool, ButterfinError> {
        self.catalog.can_scan_libraries().await
    }

    pub async fn trigger_library_scan(
        &self,
        library_id: Option<String>,
    ) -> Result<(), ButterfinError> {
        self.catalog.trigger_library_scan(library_id).await
    }

    pub async fn library_scan_status(&self) -> Result<LibraryScanStatus, ButterfinError> {
        self.catalog.library_scan_status().await
    }

    pub fn library_view_preferences(
        &self,
    ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError> {
        self.catalog.library_view_preferences()
    }

    pub fn save_library_view_preferences(
        &self,
        library_id: String,
        prefs: LibraryViewPreferences,
    ) -> Result<LibraryViewPreferences, ButterfinError> {
        self.catalog
            .save_library_view_preferences(library_id, prefs)
    }

    pub async fn series_overview(
        &self,
        series_id: String,
    ) -> Result<SeriesOverview, ButterfinError> {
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

    pub async fn set_favorite(
        &self,
        item_id: String,
        favorite: bool,
    ) -> Result<(), ButterfinError> {
        self.catalog.set_favorite(item_id, favorite).await
    }

    pub async fn clear_resume_progress(&self, item_id: String) -> Result<(), ButterfinError> {
        self.catalog.clear_resume_progress(item_id).await
    }

    pub async fn search(
        &self,
        query: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.search(query, scope, limit).await
    }

    pub async fn search_by_person(
        &self,
        person_id: String,
        scope: SearchScope,
        limit: u32,
    ) -> Result<Vec<MediaCard>, ButterfinError> {
        self.catalog.search_by_person(person_id, scope, limit).await
    }

    pub async fn resolve_playback(
        &self,
        item_id: String,
        options: PlaybackOptions,
    ) -> Result<PlaybackPlan, ButterfinError> {
        self.playback.resolve(item_id, options).await
    }

    pub async fn save_series_track_preference(
        &self,
        series_id: String,
        audio_language: Option<String>,
        subtitle: Option<SeriesSubtitlePreference>,
    ) -> Result<Option<SeriesTrackPreference>, ButterfinError> {
        self.playback
            .save_series_track_preference(series_id, audio_language, subtitle)
            .await
    }

    pub fn clear_series_track_preference(&self, series_id: String) -> Result<(), ButterfinError> {
        self.playback.clear_series_track_preference(series_id)
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn report_playback(
        &self,
        item_id: String,
        media_source_id: String,
        play_session_id: String,
        mode: PlaybackMode,
        position_ms: u64,
        audio_stream_index: Option<u32>,
        subtitle_selection: SubtitleSelection,
        event: PlaybackEvent,
    ) -> Result<PlaybackReportOutcome, ButterfinError> {
        self.playback
            .report(
                item_id,
                media_source_id,
                play_session_id,
                mode,
                position_ms,
                audio_stream_index,
                subtitle_selection,
                event,
            )
            .await
    }

    pub async fn search_remote_subtitles(
        &self,
        item_id: String,
        language_code: String,
    ) -> Result<Vec<RemoteSubtitleResult>, ButterfinError> {
        self.playback
            .search_remote_subtitles(item_id, language_code)
            .await
    }

    pub async fn download_remote_subtitle(
        &self,
        item_id: String,
        subtitle_id: String,
    ) -> Result<(), ButterfinError> {
        self.playback
            .download_remote_subtitle(item_id, subtitle_id)
            .await
    }

    pub async fn connect_remote_session(&self) -> Result<(), ButterfinError> {
        self.remote.connect().await
    }

    pub async fn disconnect_remote_session(&self) {
        self.remote.disconnect_gracefully().await;
    }

    pub fn reconnect_remote_session(&self) {
        self.remote.reconnect();
    }

    pub async fn next_remote_event(&self) -> Result<Option<ServerPushEvent>, ButterfinError> {
        self.remote.next_event().await
    }

    pub async fn list_remote_sessions(&self) -> Result<Vec<RemoteSession>, ButterfinError> {
        self.remote.list_sessions().await
    }

    pub async fn send_remote_play(
        &self,
        target_device_id: String,
        item_id: String,
        start_position_ms: Option<u64>,
        media_source_id: Option<String>,
    ) -> Result<(), ButterfinError> {
        self.remote
            .send_play(
                &target_device_id,
                item_id,
                start_position_ms,
                media_source_id,
            )
            .await
    }

    pub async fn send_remote_playstate(
        &self,
        target_device_id: String,
        command: RemotePlaystateCommand,
        seek_position_ms: Option<u64>,
    ) -> Result<(), ButterfinError> {
        self.remote
            .send_playstate(&target_device_id, command, seek_position_ms)
            .await
    }

    pub async fn send_remote_command(
        &self,
        target_device_id: String,
        command: RemoteGeneralCommand,
    ) -> Result<(), ButterfinError> {
        self.remote.send_command(&target_device_id, command).await
    }

    pub fn download_min_free_bytes(&self) -> u64 {
        DEFAULT_DOWNLOAD_MIN_FREE_BYTES
    }

    pub async fn prepare_download(
        &self,
        target: DownloadTarget,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
    ) -> Result<DownloadPrepareResult, ButterfinError> {
        self.downloads
            .prepare_download(target, audio_codecs, video_codecs)
            .await
    }

    pub async fn enqueue_download(
        &self,
        request: EnqueueDownloadRequest,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
    ) -> Result<Vec<DownloadItem>, ButterfinError> {
        self.downloads
            .enqueue_download(request, audio_codecs, video_codecs)
            .await
    }

    pub fn list_downloads(&self) -> Result<Vec<DownloadItem>, ButterfinError> {
        self.downloads.list()
    }

    pub fn next_queued_download_id(&self) -> Result<Option<String>, ButterfinError> {
        self.downloads.next_queued_download_id()
    }

    pub async fn run_download(
        &self,
        download_id: String,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
        available_bytes_at_start: Option<u64>,
        min_free_bytes: Option<u64>,
    ) -> Result<DownloadStepOutcome, ButterfinError> {
        self.downloads
            .run_download(
                &download_id,
                audio_codecs,
                video_codecs,
                available_bytes_at_start,
                min_free_bytes.unwrap_or(DEFAULT_DOWNLOAD_MIN_FREE_BYTES),
            )
            .await
    }

    pub fn interrupt_active_download(&self, download_id: String) -> Result<(), ButterfinError> {
        self.downloads.interrupt_active(&download_id).map(|_| ())
    }

    pub fn set_download_paused(
        &self,
        download_id: Option<String>,
        paused: bool,
    ) -> Result<(), ButterfinError> {
        self.downloads.set_paused(download_id.as_deref(), paused)
    }

    pub fn reorder_download_queue(
        &self,
        ordered_download_ids: Vec<String>,
    ) -> Result<(), ButterfinError> {
        self.downloads.reorder_queue(&ordered_download_ids)
    }

    pub fn delete_downloads(&self, scope: DownloadDeleteScope) -> Result<(), ButterfinError> {
        self.downloads.delete(scope)
    }

    pub fn reconcile_downloads(&self) -> Result<(), ButterfinError> {
        self.downloads.reconcile()
    }

    pub async fn flush_pending_playback_reports(
        &self,
    ) -> Result<OfflineSyncOutcome, ButterfinError> {
        self.downloads.flush_pending_playback_reports().await
    }
}

impl ButterfinClient {
    fn active_account_id(&self) -> Option<String> {
        self.auth
            .session()
            .ok()
            .flatten()
            .map(|session| session.account_id)
    }

    fn clear_caches(&self) -> Result<(), ButterfinError> {
        self.catalog.clear_caches()?;
        self.settings.clear_caches()?;
        self.media_server.clear_caches()
    }
}

#[uniffi::export]
pub fn core_version() -> String {
    env!("CARGO_PKG_VERSION").to_string()
}

#[uniffi::export]
pub fn bitrate_presets() -> Vec<BitrateOption> {
    crate::domain::presentation::default_bitrate_options()
}

#[uniffi::export]
pub fn seek_interval_presets() -> Vec<u32> {
    crate::domain::presentation::seek_interval_presets()
}

#[uniffi::export]
pub fn idle_timeout_presets() -> Vec<IdleTimeoutOption> {
    crate::domain::presentation::idle_timeout_presets()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn core_version_matches_package_version() {
        let version = core_version();
        assert!(!version.is_empty());
        assert_eq!(version, env!("CARGO_PKG_VERSION"));
    }

    #[tokio::test]
    async fn butterfin_client_constructs_and_starts_signed_out() {
        let tmp = tempfile::tempdir().unwrap();
        let data_dir = tmp.path().to_str().unwrap().to_string();

        let client = ButterfinClient::new(
            data_dir,
            None,
            "Pixel 8".into(),
            DisplayProfile::Mobile,
            HdrCapabilities {
                hdr10: false,
                hdr10_plus: false,
                hlg: false,
                dolby_vision: false,
            },
            vec![vec![0xde, 0xad, 0xbe, 0xef]],
        )
        .unwrap();
        assert_eq!(client.active_session().unwrap(), None);
        assert_eq!(
            client.download_min_free_bytes(),
            DEFAULT_DOWNLOAD_MIN_FREE_BYTES
        );
        assert!(client.saved_accounts().unwrap().is_empty());
        assert!(client.saved_servers().unwrap().is_empty());
        assert!(matches!(
            client.switch_account("srv-1:usr-1".into()),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.switch_account_with_pin("srv-1:usr-1".into(), Some("1234".into())),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.set_account_pin("srv-1:usr-1".into(), "12".into()),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.verify_account_pin("srv-1:usr-1".into(), "1234".into()),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.clear_account_pin("srv-1:usr-1".into(), "1234".into()),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.remove_account("   ".into()).await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client.remove_server("   ".into()).await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert!(matches!(
            client
                .update_server_endpoints(
                    "srv-1".into(),
                    Some("http://192.168.1.50:8096".into()),
                    None,
                    false,
                )
                .await,
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(client.recheck_server_endpoint().await.unwrap(), None);
        assert_eq!(client.cached_home().unwrap(), None);
        assert_eq!(
            client.home_layout_preferences().unwrap(),
            HomeLayoutPreferences::default()
        );
        assert_eq!(
            client.save_home_layout_preferences(HomeLayoutPreferences::default()),
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client.reset_home_layout_preferences(),
            Err(ButterfinError::NotSignedIn)
        );
        assert!(client.library_view_preferences().unwrap().is_empty());
        assert_eq!(
            client
                .save_library_view_preferences("lib-1".into(), LibraryViewPreferences::default(),),
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client.clear_resume_progress("mov-1".into()).await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .search_remote_subtitles("mov-1".into(), "eng".into())
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .download_remote_subtitle("mov-1".into(), "sub-1".into())
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .save_series_track_preference("ser-1".into(), Some("ja".into()), None)
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client.clear_series_track_preference("ser-1".into()),
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(client.settings().unwrap(), AppSettings::default());
        assert_eq!(
            client.set_accent(AccentPalette::Amber).unwrap().accent,
            AccentPalette::Amber
        );
        assert_eq!(
            client
                .set_max_bitrate(Some(4_000_000))
                .unwrap()
                .max_bitrate_bps,
            Some(4_000_000)
        );
        assert_eq!(
            client.set_seek_back_seconds(15).unwrap().seek_back_seconds,
            15
        );
        assert_eq!(
            client
                .set_seek_forward_seconds(45)
                .unwrap()
                .seek_forward_seconds,
            45
        );
        let custom_subtitle_style = SubtitleStyle {
            size: SubtitleSize::Large,
            color: SubtitleColor::Cyan,
            background: SubtitleBackground::Opaque,
            edge: SubtitleEdge::Outline,
            position: SubtitlePosition::Raised,
        };
        assert_eq!(
            client
                .set_subtitle_style(custom_subtitle_style)
                .unwrap()
                .subtitle_style,
            custom_subtitle_style
        );
        let custom_segments = SegmentSkipPreferences {
            intro: SegmentSkipMode::AutoSkip,
            recap: SegmentSkipMode::Off,
            outro: SegmentSkipMode::Ask,
            preview: SegmentSkipMode::AutoSkip,
            commercial: SegmentSkipMode::Off,
        };
        assert_eq!(
            client
                .set_segment_skip_preferences(custom_segments)
                .unwrap()
                .segment_skip_preferences,
            custom_segments
        );
        assert!(
            !client
                .set_auto_play_next_episode(false)
                .unwrap()
                .auto_play_next_episode
        );
        assert_eq!(
            client
                .set_idle_timeout_minutes(None)
                .unwrap()
                .idle_timeout_minutes,
            None
        );
        assert_eq!(
            client
                .set_idle_timeout_minutes(Some(10))
                .unwrap()
                .idle_timeout_minutes,
            Some(10)
        );
        assert_eq!(
            client
                .set_startup_behavior(StartupBehavior::ShowProfilePicker)
                .unwrap()
                .startup_behavior,
            StartupBehavior::ShowProfilePicker
        );
        assert_eq!(
            client
                .set_match_frame_rate_mode(MatchFrameRateMode::Always)
                .unwrap()
                .match_frame_rate_mode,
            MatchFrameRateMode::Always
        );
        assert_eq!(
            client.set_audio_offset_ms(-150).unwrap().audio_offset_ms,
            -150
        );
        assert!(matches!(
            client.set_audio_offset_ms(5_001),
            Err(ButterfinError::InvalidInput { .. })
        ));
        assert_eq!(
            client
                .set_audio_normalization_mode(AudioNormalizationMode::NightMode)
                .unwrap()
                .audio_normalization_mode,
            AudioNormalizationMode::NightMode
        );
        assert_eq!(
            client
                .set_time_format(TimeFormatPreference::Hour24)
                .unwrap()
                .time_format,
            TimeFormatPreference::Hour24
        );
        assert_eq!(
            client
                .set_date_format(DateFormatPreference::Iso8601)
                .unwrap()
                .date_format,
            DateFormatPreference::Iso8601
        );
        assert_eq!(bitrate_presets().first().unwrap().max_bitrate_bps, None);
        assert_eq!(seek_interval_presets(), vec![5, 10, 15, 20, 30, 45, 60]);
        assert_eq!(
            idle_timeout_presets(),
            vec![
                IdleTimeoutOption { minutes: None },
                IdleTimeoutOption { minutes: Some(2) },
                IdleTimeoutOption { minutes: Some(5) },
                IdleTimeoutOption { minutes: Some(10) },
                IdleTimeoutOption { minutes: Some(15) },
            ]
        );
        assert_eq!(
            client.connect_remote_session().await,
            Err(ButterfinError::NotSignedIn)
        );
        client.reconnect_remote_session();
        client.disconnect_remote_session().await;
        assert_eq!(client.next_remote_event().await, Ok(None));
        assert_eq!(
            client.list_remote_sessions().await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .send_remote_play("tv-1".into(), "mov-1".into(), None, None)
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .send_remote_playstate("tv-1".into(), RemotePlaystateCommand::PlayPause, None)
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        assert_eq!(
            client
                .send_remote_command(
                    "tv-1".into(),
                    RemoteGeneralCommand::SetAudioStreamIndex { index: 1 }
                )
                .await,
            Err(ButterfinError::NotSignedIn)
        );
        client.sign_out().await.unwrap();
        assert_eq!(
            client.settings().unwrap(),
            AppSettings {
                accent: AccentPalette::Amber,
                max_bitrate_bps: Some(4_000_000),
                seek_back_seconds: 15,
                seek_forward_seconds: 45,
                subtitle_style: custom_subtitle_style,
                segment_skip_preferences: custom_segments,
                auto_play_next_episode: false,
                idle_timeout_minutes: Some(10),
                startup_behavior: StartupBehavior::ShowProfilePicker,
                match_frame_rate_mode: MatchFrameRateMode::Always,
                audio_offset_ms: -150,
                audio_normalization_mode: AudioNormalizationMode::NightMode,
                time_format: TimeFormatPreference::Hour24,
                date_format: DateFormatPreference::Iso8601,
                download_quality: DownloadQuality::Balanced720p,
                download_wifi_only: true,
                delete_download_after_watching: false,
            }
        );
    }
}
