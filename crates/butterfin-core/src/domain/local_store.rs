use crate::domain::{ActiveSession, AppSettings, ButterfinError, HomeFeed};

pub(crate) trait LocalStore: Send + Sync {
    fn device_id(&self) -> Result<String, ButterfinError>;
    fn session(&self) -> Result<Option<ActiveSession>, ButterfinError>;
    fn save_session(&self, session: &ActiveSession) -> Result<(), ButterfinError>;
    fn delete_session(&self) -> Result<(), ButterfinError>;
    fn home_cache(&self, cache_key: &str) -> Result<Option<HomeFeed>, ButterfinError>;
    fn save_home_cache(&self, cache_key: &str, feed: &HomeFeed) -> Result<(), ButterfinError>;
    fn settings(&self) -> Result<AppSettings, ButterfinError>;
    fn save_settings(&self, settings: &AppSettings) -> Result<(), ButterfinError>;

    fn require_session(&self) -> Result<ActiveSession, ButterfinError> {
        self.session()?.ok_or(ButterfinError::NotSignedIn)
    }
}
