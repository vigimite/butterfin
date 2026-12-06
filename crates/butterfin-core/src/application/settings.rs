use std::sync::Arc;

use crate::domain::{AccentPalette, AppSettings, ButterfinError, LocalStore};

pub(crate) struct SettingsService<S> {
    store: Arc<S>,
}

impl<S> SettingsService<S>
where
    S: LocalStore,
{
    pub(crate) fn new(store: Arc<S>) -> Self {
        Self { store }
    }

    pub(crate) fn get(&self) -> Result<AppSettings, ButterfinError> {
        self.store.settings()
    }

    pub(crate) fn set_accent(&self, accent: AccentPalette) -> Result<AppSettings, ButterfinError> {
        let mut current = self.store.settings()?;
        current.accent = accent;
        self.store.save_settings(&current)?;
        Ok(current)
    }

    pub(crate) fn set_max_bitrate(
        &self,
        max_bitrate_bps: Option<u32>,
    ) -> Result<AppSettings, ButterfinError> {
        if max_bitrate_bps == Some(0) {
            return Err(ButterfinError::InvalidInput {
                reason: "max bitrate must be greater than zero".into(),
            });
        }
        let mut current = self.store.settings()?;
        current.max_bitrate_bps = max_bitrate_bps;
        self.store.save_settings(&current)?;
        Ok(current)
    }
}
