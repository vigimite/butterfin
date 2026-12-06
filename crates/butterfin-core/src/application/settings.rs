use std::sync::Arc;

use crate::domain::presentation::{
    MAX_SEEK_INTERVAL_SECONDS, MIN_SEEK_INTERVAL_SECONDS, is_valid_seek_interval,
};
use crate::domain::{
    AccentPalette, AppSettings, ButterfinError, LocalStore, SegmentSkipPreferences, SubtitleStyle,
};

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
        self.update(|settings| settings.accent = accent)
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
        self.update(|settings| settings.max_bitrate_bps = max_bitrate_bps)
    }

    pub(crate) fn set_seek_back_seconds(&self, seconds: u32) -> Result<AppSettings, ButterfinError> {
        validate_seek_interval(seconds)?;
        self.update(|settings| settings.seek_back_seconds = seconds)
    }

    pub(crate) fn set_seek_forward_seconds(
        &self,
        seconds: u32,
    ) -> Result<AppSettings, ButterfinError> {
        validate_seek_interval(seconds)?;
        self.update(|settings| settings.seek_forward_seconds = seconds)
    }

    pub(crate) fn set_subtitle_style(
        &self,
        subtitle_style: SubtitleStyle,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.subtitle_style = subtitle_style)
    }

    pub(crate) fn set_segment_skip_preferences(
        &self,
        preferences: SegmentSkipPreferences,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.segment_skip_preferences = preferences)
    }
    fn update(&self, mutate: impl FnOnce(&mut AppSettings)) -> Result<AppSettings, ButterfinError> {
        let mut current = self.store.settings()?;
        mutate(&mut current);
        self.store.save_settings(&current)?;
        Ok(current)
    }
}

fn validate_seek_interval(seconds: u32) -> Result<(), ButterfinError> {
    if !is_valid_seek_interval(seconds) {
        return Err(ButterfinError::InvalidInput {
            reason: format!(
                "seek interval must be between {MIN_SEEK_INTERVAL_SECONDS} and {MAX_SEEK_INTERVAL_SECONDS} seconds"
            ),
        });
    }
    Ok(())
}
