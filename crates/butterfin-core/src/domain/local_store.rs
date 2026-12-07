use std::collections::HashMap;

use crate::domain::{
    ActiveSession, AppSettings, ButterfinError, HomeFeed, HomeLayoutPreferences,
    LibraryViewPreferences, SavedAccount, SavedServer, SeriesTrackPreference, ServerUrl,
    StoredAccountPin,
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

    fn require_session(&self) -> Result<ActiveSession, ButterfinError> {
        self.session()?.ok_or(ButterfinError::NotSignedIn)
    }
}
