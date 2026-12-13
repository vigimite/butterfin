use std::collections::HashMap;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::presentation::{
    AUDIO_OFFSET_MAX_MS, AUDIO_OFFSET_MIN_MS, MAX_IDLE_TIMEOUT_MINUTES, MAX_SEEK_INTERVAL_SECONDS,
    MIN_IDLE_TIMEOUT_MINUTES, MIN_SEEK_INTERVAL_SECONDS, is_valid_audio_offset_ms,
    is_valid_idle_timeout_minutes, is_valid_seek_interval,
};
use crate::domain::{
    AccentPalette, AppSettings, AudioNormalizationMode, ButterfinError, DateFormatPreference,
    DeviceIdentity, DownloadQuality, LanguageOption, LanguagePreferences, LocalStore,
    MatchFrameRateMode, MediaServer, SegmentSkipPreferences, StartupBehavior, SubtitleStyle,
    TimeFormatPreference,
};

type LanguagesCacheKey = (String, String);

#[derive(Default)]
struct LanguagesCache {
    generation: u64,
    entries: HashMap<LanguagesCacheKey, Vec<LanguageOption>>,
}

pub(crate) struct SettingsService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    languages_cache: Mutex<LanguagesCache>,
}

impl<M, S> SettingsService<M, S>
where
    M: MediaServer,
    S: LocalStore,
{
    pub(crate) fn new(media_server: Arc<M>, store: Arc<S>, identity: DeviceIdentity) -> Self {
        Self {
            media_server,
            store,
            identity,
            languages_cache: Mutex::new(LanguagesCache::default()),
        }
    }

    pub(crate) fn clear_caches(&self) -> Result<(), ButterfinError> {
        let mut cache = self.lock_languages_cache()?;
        cache.generation = cache.generation.wrapping_add(1);
        cache.entries.clear();
        Ok(())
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

    pub(crate) fn set_seek_back_seconds(
        &self,
        seconds: u32,
    ) -> Result<AppSettings, ButterfinError> {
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

    pub(crate) async fn user_language_preferences(
        &self,
    ) -> Result<LanguagePreferences, ButterfinError> {
        let session = self.store.require_session()?;
        let (prefs, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .user_language_preferences(&active_session, identity)
                        .await
                }
            },
        )
        .await?;
        Ok(prefs)
    }

    pub(crate) async fn update_user_language_preferences(
        &self,
        preferences: LanguagePreferences,
    ) -> Result<LanguagePreferences, ButterfinError> {
        let session = self.store.require_session()?;
        let normalized = preferences.normalized();
        let (updated, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let normalized = &normalized;
                async move {
                    media_server
                        .update_user_language_preferences(&active_session, identity, normalized)
                        .await
                }
            },
        )
        .await?;
        Ok(updated)
    }

    pub(crate) async fn available_languages(&self) -> Result<Vec<LanguageOption>, ButterfinError> {
        let session = self.store.require_session()?;
        let cache_key = (session.server_id.clone(), session.user_id.clone());
        let generation = {
            let cache = self.lock_languages_cache()?;
            if let Some(cached) = cache.entries.get(&cache_key) {
                return Ok(cached.clone());
            }
            cache.generation
        };
        let (languages, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move { media_server.languages(&active_session, identity).await }
            },
        )
        .await?;
        {
            let mut cache = self.lock_languages_cache()?;
            if cache.generation == generation {
                cache.entries.insert(cache_key, languages.clone());
            }
        }
        Ok(languages)
    }

    fn lock_languages_cache(&self) -> Result<MutexGuard<'_, LanguagesCache>, ButterfinError> {
        self.languages_cache
            .lock()
            .map_err(|_| ButterfinError::Storage {
                reason: "languages cache lock poisoned".into(),
            })
    }

    pub(crate) fn set_auto_play_next_episode(
        &self,
        enabled: bool,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.auto_play_next_episode = enabled)
    }

    pub(crate) fn set_idle_timeout_minutes(
        &self,
        minutes: Option<u32>,
    ) -> Result<AppSettings, ButterfinError> {
        if let Some(m) = minutes
            && !is_valid_idle_timeout_minutes(m)
        {
            return Err(ButterfinError::InvalidInput {
                reason: format!(
                    "idle timeout must be between {MIN_IDLE_TIMEOUT_MINUTES} and {MAX_IDLE_TIMEOUT_MINUTES} minutes"
                ),
            });
        }
        self.update(|settings| settings.idle_timeout_minutes = minutes)
    }

    pub(crate) fn set_startup_behavior(
        &self,
        behavior: StartupBehavior,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.startup_behavior = behavior)
    }

    pub(crate) fn set_match_frame_rate_mode(
        &self,
        mode: MatchFrameRateMode,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.match_frame_rate_mode = mode)
    }

    pub(crate) fn set_audio_offset_ms(
        &self,
        offset_ms: i32,
    ) -> Result<AppSettings, ButterfinError> {
        if !is_valid_audio_offset_ms(offset_ms) {
            return Err(ButterfinError::InvalidInput {
                reason: format!(
                    "audio offset must be between {AUDIO_OFFSET_MIN_MS} and {AUDIO_OFFSET_MAX_MS} ms"
                ),
            });
        }
        self.update(|settings| settings.audio_offset_ms = offset_ms)
    }

    pub(crate) fn set_audio_normalization_mode(
        &self,
        mode: AudioNormalizationMode,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.audio_normalization_mode = mode)
    }

    pub(crate) fn set_time_format(
        &self,
        format: TimeFormatPreference,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.time_format = format)
    }

    pub(crate) fn set_date_format(
        &self,
        format: DateFormatPreference,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.date_format = format)
    }

    pub(crate) fn set_download_quality(
        &self,
        quality: DownloadQuality,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.download_quality = quality)
    }

    pub(crate) fn set_download_wifi_only(
        &self,
        enabled: bool,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.download_wifi_only = enabled)
    }

    pub(crate) fn set_delete_download_after_watching(
        &self,
        enabled: bool,
    ) -> Result<AppSettings, ButterfinError> {
        self.update(|settings| settings.delete_download_after_watching = enabled)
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
