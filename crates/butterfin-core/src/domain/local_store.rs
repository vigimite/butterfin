use std::collections::HashMap;

use crate::domain::{
    ActiveSession, AppSettings, ButterfinError, DownloadDeleteQuery, DownloadFailureReason,
    DownloadStatus, DownloadSummaryRow, DownloadTransferProgress, HomeFeed, HomeLayoutPreferences,
    LibraryViewPreferences, OfflineItemSnapshot, PendingPlaybackReport, ReconcileDownloadRow,
    SavedAccount, SavedServer, SeriesTrackPreference, ServerUrl, StoredAccountPin, StoredDownload,
};

pub(crate) trait LocalStore: Send + Sync {
    fn device_id(&self) -> Result<String, ButterfinError>;
    fn session(&self) -> Result<Option<ActiveSession>, ButterfinError>;
    fn saved_accounts(&self) -> Result<Vec<SavedAccount>, ButterfinError>;
    fn saved_servers(&self) -> Result<Vec<SavedServer>, ButterfinError>;
    fn saved_server(&self, server_id: &str) -> Result<Option<SavedServer>, ButterfinError>;
    fn account_session(&self, account_id: &str) -> Result<Option<ActiveSession>, ButterfinError>;
    fn account_pin(&self, account_id: &str) -> Result<Option<StoredAccountPin>, ButterfinError>;
    fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError>;
    fn set_active_account(&self, account_id: &str) -> Result<ActiveSession, ButterfinError>;
    fn update_server_endpoints(
        &self,
        server_id: &str,
        local_url: Option<&ServerUrl>,
        remote_url: Option<&ServerUrl>,
        active_url: &ServerUrl,
    ) -> Result<SavedServer, ButterfinError>;
    fn set_active_server_url(
        &self,
        server_id: &str,
        active_url: &ServerUrl,
    ) -> Result<Option<ActiveSession>, ButterfinError>;
    fn set_account_pin(
        &self,
        account_id: &str,
        pin: &StoredAccountPin,
    ) -> Result<(), ButterfinError>;
    fn clear_account_pin(&self, account_id: &str) -> Result<(), ButterfinError>;
    fn remove_account(&self, account_id: &str) -> Result<(), ButterfinError>;
    fn remove_server(&self, server_id: &str) -> Result<Vec<ActiveSession>, ButterfinError>;
    fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError>;
    fn save_home_cache_if_current(
        &self,
        session: &ActiveSession,
        expected_layout: &HomeLayoutPreferences,
        cache_key: &str,
        feed: &HomeFeed,
    ) -> Result<bool, ButterfinError>;
    fn settings(&self) -> Result<AppSettings, ButterfinError>;
    fn save_settings(&self, settings: &AppSettings) -> Result<(), ButterfinError>;
    fn library_view_preferences(
        &self,
        server_id: &str,
        user_id: &str,
    ) -> Result<HashMap<String, LibraryViewPreferences>, ButterfinError>;
    fn save_library_view_preferences(
        &self,
        server_id: &str,
        user_id: &str,
        library_id: &str,
        prefs: &LibraryViewPreferences,
    ) -> Result<(), ButterfinError>;
    fn has_any_series_track_preferences(&self, account_id: &str) -> Result<bool, ButterfinError>;
    fn series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Option<SeriesTrackPreference>, ButterfinError>;
    fn save_series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
        pref: &SeriesTrackPreference,
    ) -> Result<(), ButterfinError>;
    fn clear_series_track_preference(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<(), ButterfinError>;
    fn home_layout_preferences(
        &self,
        account_id: &str,
    ) -> Result<Option<HomeLayoutPreferences>, ButterfinError>;
    fn save_home_layout_preferences(
        &self,
        account_id: &str,
        prefs: &HomeLayoutPreferences,
    ) -> Result<(), ButterfinError>;
    fn clear_home_layout_preferences(&self, account_id: &str) -> Result<(), ButterfinError>;
    fn download_summaries_for_account(
        &self,
        account_id: &str,
    ) -> Result<Vec<DownloadSummaryRow>, ButterfinError>;
    fn downloads_for_account(
        &self,
        account_id: &str,
    ) -> Result<Vec<StoredDownload>, ButterfinError>;
    fn downloads_for_series(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<Vec<StoredDownload>, ButterfinError>;
    fn completed_reconcile_rows(&self) -> Result<Vec<ReconcileDownloadRow>, ButterfinError>;
    fn download_by_id(&self, download_id: &str) -> Result<Option<StoredDownload>, ButterfinError>;
    fn download_for_item(
        &self,
        account_id: &str,
        item_id: &str,
    ) -> Result<Option<StoredDownload>, ButterfinError>;
    fn next_queued_download_id(&self, account_id: &str) -> Result<Option<String>, ButterfinError>;
    fn all_download_ids(&self) -> Result<Vec<String>, ButterfinError>;
    fn download_ids_for_account(&self, account_id: &str) -> Result<Vec<String>, ButterfinError>;
    fn download_ids_for_server(&self, server_id: &str) -> Result<Vec<String>, ButterfinError>;
    fn upsert_downloads(&self, downloads: &[StoredDownload])
    -> Result<Vec<String>, ButterfinError>;
    fn update_download_status(
        &self,
        download_id: &str,
        expected_status: DownloadStatus,
        status: DownloadStatus,
        failure_reason: Option<DownloadFailureReason>,
    ) -> Result<bool, ButterfinError>;
    fn set_account_downloads_paused(
        &self,
        account_id: &str,
        paused: bool,
    ) -> Result<u32, ButterfinError>;
    fn update_download_transfer_progress(
        &self,
        download_id: &str,
        progress: &DownloadTransferProgress,
    ) -> Result<bool, ButterfinError>;
    fn mark_download_completed(
        &self,
        download_id: &str,
        media_source_id: &str,
        bytes_downloaded: u64,
        media_rel_path: &str,
        has_poster: bool,
        snapshot: &OfflineItemSnapshot,
    ) -> Result<bool, ButterfinError>;
    fn clear_download_poster(&self, download_id: &str) -> Result<(), ButterfinError>;
    fn update_download_playback_state(
        &self,
        account_id: &str,
        item_id: &str,
        resume_position_ms: u64,
        is_played: bool,
        clear_pending_report: bool,
    ) -> Result<(), ButterfinError>;
    fn record_offline_playback(&self, report: &PendingPlaybackReport)
    -> Result<(), ButterfinError>;
    fn apply_server_playback_state_if_unchanged(
        &self,
        account_id: &str,
        item_id: &str,
        expected_revision: i64,
        resume_position_ms: u64,
        is_played: bool,
    ) -> Result<bool, ButterfinError>;
    fn reset_stale_downloading_to_queued(
        &self,
        exclude_download_ids: &[String],
    ) -> Result<u32, ButterfinError>;
    fn reorder_downloads(
        &self,
        account_id: &str,
        ordered_download_ids: &[String],
    ) -> Result<(), ButterfinError>;
    fn delete_downloads(
        &self,
        query: DownloadDeleteQuery<'_>,
    ) -> Result<Vec<String>, ButterfinError>;
    fn pending_playback_reports(&self) -> Result<Vec<PendingPlaybackReport>, ButterfinError>;
    fn delete_pending_playback_report(
        &self,
        account_id: &str,
        item_id: &str,
        expected_revision: Option<i64>,
    ) -> Result<(), ButterfinError>;

    fn require_session(&self) -> Result<ActiveSession, ButterfinError> {
        self.session()?.ok_or(ButterfinError::NotSignedIn)
    }
}
