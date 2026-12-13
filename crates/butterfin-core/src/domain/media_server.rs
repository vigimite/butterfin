use std::collections::HashMap;
use std::future::Future;
use std::net::Ipv4Addr;
use std::time::Duration;

use tokio::sync::watch;

use crate::domain::{
    ActiveSession, AudioCodecPreference, ButterfinError, DeviceIdentity, DiscoveredServer,
    DownloadPlanRequest, EpisodeItem, FavoritesFeed, GenreQuery, HdrCapabilities, HomeFeed,
    HomeLayoutPreferences, IdleBackdropItem, ImageWidths, ItemDetail, ItemId, LanguageOption,
    LanguagePreferences, LibraryFilterOptions, LibraryKind, LibraryPage, LibraryQuery,
    LibraryScanStatus, MediaCard, PlaybackPlan, PlaybackReport, PlaybackRequest, PublicUser,
    QuickConnectAuthorizeOutcome, QuickConnectSession, QuickConnectStatus, RemoteGeneralCommand,
    RemotePlaystateCommand, RemoteSession, RemoteSubtitleQuery, RemoteSubtitleResult, SearchQuery,
    SeriesDownloadCandidate, SeriesOverview, ServerDownloadPlan, ServerInfo, ServerItemUserData,
    ServerUrl, StreamFileOutcome, StreamFileRequest, TransferError, TransferProgressCallback,
    VideoCodecPreference,
};

pub(crate) trait MediaServer: Send + Sync {
    fn discover_servers(
        &self,
        broadcast_targets: &[Ipv4Addr],
    ) -> impl Future<Output = Vec<DiscoveredServer>> + Send;

    fn ping(
        &self,
        server_url: &ServerUrl,
    ) -> impl Future<Output = Result<ServerInfo, ButterfinError>> + Send;

    fn probe(
        &self,
        server_url: &ServerUrl,
        timeout: Duration,
    ) -> impl Future<Output = Result<ServerInfo, ButterfinError>> + Send;

    fn quick_connect_enabled(
        &self,
        server_url: &ServerUrl,
    ) -> impl Future<Output = Result<bool, ButterfinError>> + Send;

    fn public_users(
        &self,
        server_url: &ServerUrl,
    ) -> impl Future<Output = Result<Vec<PublicUser>, ButterfinError>> + Send;

    fn initiate_quick_connect(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<QuickConnectSession, ButterfinError>> + Send;

    fn poll_quick_connect(
        &self,
        server_url: &ServerUrl,
        secret: &str,
    ) -> impl Future<Output = Result<QuickConnectStatus, ButterfinError>> + Send;

    fn authenticate_quick_connect(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
        secret: &str,
    ) -> impl Future<Output = Result<ActiveSession, ButterfinError>> + Send;

    fn authorize_quick_connect(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        code: &str,
    ) -> impl Future<Output = Result<QuickConnectAuthorizeOutcome, ButterfinError>> + Send;

    fn authenticate(
        &self,
        server_url: &ServerUrl,
        identity: &DeviceIdentity,
        username: &str,
        password: &str,
    ) -> impl Future<Output = Result<ActiveSession, ButterfinError>> + Send;

    fn logout(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn home(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        widths: ImageWidths,
        layout: &HomeLayoutPreferences,
    ) -> impl Future<Output = Result<HomeFeed, ButterfinError>> + Send;

    fn favorites(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        unwatched_only: bool,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<FavoritesFeed, ButterfinError>> + Send;

    fn idle_backdrops(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        limit: u32,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<IdleBackdropItem>, ButterfinError>> + Send;

    fn library_page(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &LibraryQuery,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<LibraryPage, ButterfinError>> + Send;

    fn library_filters(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        library_id: &ItemId,
        library_kind: LibraryKind,
    ) -> impl Future<Output = Result<LibraryFilterOptions, ButterfinError>> + Send;

    fn collection_items(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        collection_id: &ItemId,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<MediaCard>, ButterfinError>> + Send;

    fn genre_items(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &GenreQuery,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<MediaCard>, ButterfinError>> + Send;

    fn series(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<SeriesOverview, ButterfinError>> + Send;

    fn season_episodes(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        season_id: &ItemId,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<EpisodeItem>, ButterfinError>> + Send;

    fn detail(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<ItemDetail, ButterfinError>> + Send;

    fn set_played(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        played: bool,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn set_favorite(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        favorite: bool,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn clear_resume_progress(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn search(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &SearchQuery,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<MediaCard>, ButterfinError>> + Send;

    fn playback(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        request: &PlaybackRequest,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<PlaybackPlan, ButterfinError>> + Send;

    fn report_playback(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        report: &PlaybackReport,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn search_remote_subtitles(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        query: &RemoteSubtitleQuery,
    ) -> impl Future<Output = Result<Vec<RemoteSubtitleResult>, ButterfinError>> + Send;

    fn download_remote_subtitle(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        subtitle_id: &str,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn user_language_preferences(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<LanguagePreferences, ButterfinError>> + Send;

    fn update_user_language_preferences(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        preferences: &LanguagePreferences,
    ) -> impl Future<Output = Result<LanguagePreferences, ButterfinError>> + Send;

    fn languages(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<Vec<LanguageOption>, ButterfinError>> + Send;

    fn can_scan_libraries(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<bool, ButterfinError>> + Send;

    fn trigger_library_scan(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        library_id: Option<&ItemId>,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn library_scan_status(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
    ) -> impl Future<Output = Result<LibraryScanStatus, ButterfinError>> + Send;

    fn list_remote_sessions(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<Vec<RemoteSession>, ButterfinError>> + Send;

    fn send_remote_play(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        item_id: &ItemId,
        start_position_ms: Option<u64>,
        media_source_id: Option<&str>,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn send_remote_playstate(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        command: RemotePlaystateCommand,
        seek_position_ms: Option<u64>,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn send_remote_command(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        target_session_id: &str,
        command: RemoteGeneralCommand,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn download_plan(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        request: &DownloadPlanRequest,
        widths: ImageWidths,
    ) -> impl Future<Output = Result<ServerDownloadPlan, ButterfinError>> + Send;

    #[allow(clippy::too_many_arguments)]
    fn series_download_candidates(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        series_id: &ItemId,
        season_id: Option<&ItemId>,
        hdr: HdrCapabilities,
        audio_codecs: &AudioCodecPreference,
        video_codecs: &VideoCodecPreference,
    ) -> impl Future<Output = Result<Vec<SeriesDownloadCandidate>, ButterfinError>> + Send;

    fn stop_active_encoding(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        play_session_id: &str,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn items_user_data(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_ids: &[String],
    ) -> impl Future<Output = Result<HashMap<String, ServerItemUserData>, ButterfinError>> + Send;

    fn update_item_resume_position(
        &self,
        session: &ActiveSession,
        identity: &DeviceIdentity,
        item_id: &ItemId,
        position_ms: u64,
    ) -> impl Future<Output = Result<(), ButterfinError>> + Send;

    fn fetch_download_bytes(
        &self,
        url: &str,
        auth_header: Option<&str>,
        cancel: &mut watch::Receiver<bool>,
    ) -> impl Future<Output = Result<Vec<u8>, TransferError>> + Send;

    fn stream_download_file<'a>(
        &'a self,
        request: StreamFileRequest<'a>,
        cancel: &'a mut watch::Receiver<bool>,
        on_progress: TransferProgressCallback<'a>,
    ) -> impl Future<Output = Result<StreamFileOutcome, TransferError>> + Send;
}
