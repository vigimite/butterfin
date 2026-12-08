use std::cmp::Reverse;
use std::sync::Arc;

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::{
    ActiveSession, AudioTrack, ButterfinError, DeviceIdentity, DisplayProfile, HdrCapabilities,
    ItemId, LocalStore, MediaServer, PlayMethod, PlaybackEvent, PlaybackOptions, PlaybackPlan,
    PlaybackReport, PlaybackRequest, RemoteSubtitleQuery, RemoteSubtitleResult,
    SeriesSubtitlePreference, SeriesTrackPreference, SubtitleDelivery, SubtitleSelection,
    SubtitleTrack, normalize_language_code, parse_remote_subtitle_id,
};

pub(crate) struct PlaybackService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    hdr: HdrCapabilities,
}

impl<M, S> PlaybackService<M, S>
where
    M: MediaServer,
    S: LocalStore,
{
    pub(crate) fn new(
        media_server: Arc<M>,
        store: Arc<S>,
        identity: DeviceIdentity,
        profile: DisplayProfile,
        hdr: HdrCapabilities,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            profile,
            hdr,
        }
    }

    pub(crate) async fn resolve(
        &self,
        item_id: String,
        options: PlaybackOptions,
    ) -> Result<PlaybackPlan, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let max_bitrate_bps = match options.max_bitrate_bps {
            Some(bps) => Some(bps),
            None => self.store.settings()?.max_bitrate_bps,
        };
        if max_bitrate_bps == Some(0) {
            return Err(ButterfinError::InvalidInput {
                reason: "max bitrate must be greater than zero".into(),
            });
        }

        let media_source_id = options
            .media_source_id
            .as_deref()
            .map(str::trim)
            .filter(|id| !id.is_empty())
            .map(str::to_owned);

        let request = PlaybackRequest {
            item_id,
            hdr: self.hdr,
            audio_codecs: options.audio_codecs,
            video_codecs: options.video_codecs,
            max_bitrate_bps,
            media_source_id,
            audio_stream_index: options.audio_stream_index,
            subtitle_selection: options.subtitle_selection,
            force_burn_in_subtitles: options.force_burn_in_subtitles,
            force_transcode: options.force_transcode,
        };
        let widths = self.profile.image_widths();
        let can_override_tracks =
            options.audio_stream_index.is_none() || options.subtitle_selection.is_none();
        let prefetch_remember_flags = can_override_tracks
            && self
                .store
                .has_any_series_track_preferences(&session.account_id)?;
        let playback_fut = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session.clone(),
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let request = &request;
                async move {
                    media_server
                        .playback(&active_session, identity, request, widths)
                        .await
                }
            },
        );
        let flags_fut = async {
            if prefetch_remember_flags {
                Some(self.remember_track_flags(&session).await)
            } else {
                None
            }
        };
        let (playback_result, prefetched_flags) = tokio::join!(playback_fut, flags_fut);
        let (mut plan, used_session) = playback_result?;

        if can_override_tracks
            && let Some(ref series_id) = plan.series_id
            && let Some(saved_pref) = self
                .store
                .series_track_preference(&used_session.account_id, series_id)?
        {
            let need_audio =
                options.audio_stream_index.is_none() && saved_pref.audio_language.is_some();
            let need_subtitle = options.subtitle_selection.is_none()
                && has_subtitle_preference(&saved_pref.subtitle);
            if need_audio || need_subtitle {
                let (remember_audio, remember_subtitle) = match prefetched_flags {
                    Some(flags) => flags,
                    None => self.remember_track_flags(&used_session).await,
                };
                let matched_audio = if need_audio && remember_audio {
                    saved_pref
                        .audio_language
                        .as_deref()
                        .and_then(|lang| match_series_audio_track(&plan.audio_tracks, lang))
                } else {
                    None
                };
                let matched_subtitle = if need_subtitle && remember_subtitle {
                    match_series_subtitle_track(&plan.subtitle_tracks, &saved_pref.subtitle)
                } else {
                    None
                };

                let audio_changed =
                    matched_audio.is_some() && matched_audio != plan.selected_audio_index;
                let subtitle_changed =
                    matched_subtitle.is_some() && matched_subtitle != Some(plan.selected_subtitle);

                if audio_changed || subtitle_changed {
                    let target_audio = matched_audio.or(plan.selected_audio_index);
                    let target_subtitle = matched_subtitle.unwrap_or(plan.selected_subtitle);
                    let matched_audio_track = target_audio
                        .and_then(|idx| plan.audio_tracks.iter().find(|track| track.index == idx));
                    let matched_subtitle_track = match target_subtitle {
                        SubtitleSelection::Off => None,
                        SubtitleSelection::Track { index } => plan
                            .subtitle_tracks
                            .iter()
                            .find(|track| track.index == index),
                    };
                    let subtitle_requires_burn_in = subtitle_changed
                        && matched_subtitle_track.is_some_and(|track| {
                            track.delivery == SubtitleDelivery::BurnedIn
                                || !track.direct_play_supported
                        });
                    let audio_requires_remux = audio_changed
                        && plan.play_method == PlayMethod::DirectPlay
                        && !matched_audio_track.is_some_and(|track| {
                            request.audio_codecs.supports_direct_play(
                                track.codec_kind,
                                plan.media_info.container.as_deref(),
                            )
                        });

                    if plan.play_method == PlayMethod::Transcode
                        || subtitle_requires_burn_in
                        || audio_requires_remux
                    {
                        let force_burn_in =
                            request.force_burn_in_subtitles || subtitle_requires_burn_in;
                        let retry_request = PlaybackRequest {
                            item_id: ItemId::parse(plan.item_id.clone())?,
                            hdr: request.hdr,
                            audio_codecs: request.audio_codecs,
                            video_codecs: request.video_codecs,
                            max_bitrate_bps: request.max_bitrate_bps,
                            media_source_id: request
                                .media_source_id
                                .or_else(|| Some(plan.media_source_id.clone())),
                            audio_stream_index: options.audio_stream_index.or(target_audio),
                            subtitle_selection: options
                                .subtitle_selection
                                .or(Some(target_subtitle)),
                            force_burn_in_subtitles: force_burn_in,
                            force_transcode: request.force_transcode,
                        };
                        let (re_resolved, _) = execute_with_failover(
                            self.media_server.as_ref(),
                            self.store.as_ref(),
                            used_session,
                            LOCAL_PROBE_TIMEOUT,
                            |active_session| {
                                let media_server = self.media_server.as_ref();
                                let identity = &self.identity;
                                let retry_request = &retry_request;
                                async move {
                                    media_server
                                        .playback(&active_session, identity, retry_request, widths)
                                        .await
                                }
                            },
                        )
                        .await?;
                        plan = re_resolved;
                    } else {
                        if audio_changed {
                            plan.selected_audio_index = target_audio;
                            if let Some(track) = matched_audio_track {
                                plan.media_info.audio_codec = track.codec.clone();
                                plan.media_info.audio_channels = track.channels;
                                plan.media_info.audio_language = track.language.clone();
                            }
                        }
                        if subtitle_changed {
                            plan.selected_subtitle = target_subtitle;
                        }
                    }
                }
            }
        }

        plan.resume_position_ms = if let Some(pos) = options.start_position_ms {
            pos
        } else if !options.resume {
            0
        } else {
            plan.resume_position_ms
        };
        Ok(plan)
    }

    pub(crate) async fn save_series_track_preference(
        &self,
        series_id: String,
        audio_language: Option<String>,
        subtitle: Option<SeriesSubtitlePreference>,
    ) -> Result<Option<SeriesTrackPreference>, ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        let next_audio = audio_language.and_then(|raw| normalize_language_code(Some(&raw)));
        let next_subtitle = subtitle.and_then(|sub| match sub {
            SeriesSubtitlePreference::Unset => Some(SeriesSubtitlePreference::Unset),
            SeriesSubtitlePreference::Off => Some(SeriesSubtitlePreference::Off),
            SeriesSubtitlePreference::Track { language, forced } => {
                normalize_language_code(Some(&language)).map(|normalized| {
                    SeriesSubtitlePreference::Track {
                        language: normalized,
                        forced,
                    }
                })
            }
        });

        let mut pref = self
            .store
            .series_track_preference(&session.account_id, series_id.as_str())?
            .unwrap_or_default();
        let audio_would_change = next_audio
            .as_deref()
            .is_some_and(|lang| pref.audio_language.as_deref() != Some(lang));
        let subtitle_would_change = next_subtitle
            .as_ref()
            .is_some_and(|sub| &pref.subtitle != sub);
        if !audio_would_change && !subtitle_would_change {
            return Ok((!pref.is_empty()).then_some(pref));
        }

        let (remember_audio, remember_subtitle) = self.remember_track_flags(&session).await;
        let mut changed = false;

        if remember_audio && audio_would_change {
            pref.audio_language = next_audio;
            changed = true;
        }

        if remember_subtitle
            && subtitle_would_change
            && let Some(sub) = next_subtitle
        {
            pref.subtitle = sub;
            changed = true;
        }

        if changed {
            self.store.save_series_track_preference(
                &session.account_id,
                series_id.as_str(),
                &pref,
            )?;
        }
        Ok((!pref.is_empty()).then_some(pref))
    }

    pub(crate) fn clear_series_track_preference(
        &self,
        series_id: String,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let series_id = ItemId::parse(series_id)?;
        self.store
            .clear_series_track_preference(&session.account_id, series_id.as_str())
    }

    #[allow(clippy::too_many_arguments)]
    pub(crate) async fn report(
        &self,
        item_id: String,
        media_source_id: String,
        play_session_id: String,
        play_method: PlayMethod,
        position_ms: u64,
        audio_stream_index: Option<u32>,
        subtitle_selection: SubtitleSelection,
        event: PlaybackEvent,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let report = PlaybackReport {
            item_id: ItemId::parse(item_id)?,
            media_source_id,
            play_session_id,
            play_method,
            position_ms,
            audio_stream_index,
            subtitle_selection,
            event,
        };
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let report = &report;
                async move {
                    media_server
                        .report_playback(&active_session, identity, report)
                        .await
                }
            },
        )
        .await?;
        Ok(())
    }

    pub(crate) async fn search_remote_subtitles(
        &self,
        item_id: String,
        language_code: String,
    ) -> Result<Vec<RemoteSubtitleResult>, ButterfinError> {
        let session = self.store.require_session()?;
        let query = RemoteSubtitleQuery::new(item_id, language_code)?;
        let (results, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let query = &query;
                async move {
                    media_server
                        .search_remote_subtitles(&active_session, identity, query)
                        .await
                }
            },
        )
        .await?;
        Ok(results)
    }

    pub(crate) async fn download_remote_subtitle(
        &self,
        item_id: String,
        subtitle_id: String,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let subtitle_id = parse_remote_subtitle_id(subtitle_id)?;
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let item_id = &item_id;
                let subtitle_id = subtitle_id.as_str();
                async move {
                    media_server
                        .download_remote_subtitle(&active_session, identity, item_id, subtitle_id)
                        .await
                }
            },
        )
        .await?;
        Ok(())
    }

    async fn remember_track_flags(&self, session: &ActiveSession) -> (bool, bool) {
        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session.clone(),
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
        .await
        {
            Ok((prefs, _)) => (
                prefs.remember_audio_selections,
                prefs.remember_subtitle_selections,
            ),
            Err(_) => (true, true),
        }
    }
}

fn has_subtitle_preference(subtitle: &SeriesSubtitlePreference) -> bool {
    match subtitle {
        SeriesSubtitlePreference::Unset => false,
        SeriesSubtitlePreference::Off | SeriesSubtitlePreference::Track { .. } => true,
    }
}

fn track_normalized_language(
    normalized_language: Option<&str>,
    language: Option<&str>,
) -> Option<String> {
    normalized_language
        .and_then(|raw| normalize_language_code(Some(raw)))
        .or_else(|| normalize_language_code(language))
}

fn match_series_audio_track(audio_tracks: &[AudioTrack], language: &str) -> Option<u32> {
    let target = normalize_language_code(Some(language))?;
    audio_tracks
        .iter()
        .enumerate()
        .filter(|(_, track)| {
            track_normalized_language(
                track.normalized_language.as_deref(),
                track.language.as_deref(),
            )
            .as_deref()
                == Some(target.as_str())
        })
        .min_by_key(|(pos, track)| {
            (
                Reverse(track.is_default),
                Reverse(track.channels.unwrap_or(0)),
                *pos,
            )
        })
        .map(|(_, track)| track.index)
}

fn match_series_subtitle_track(
    subtitle_tracks: &[SubtitleTrack],
    preference: &SeriesSubtitlePreference,
) -> Option<SubtitleSelection> {
    match preference {
        SeriesSubtitlePreference::Unset => None,
        SeriesSubtitlePreference::Off => Some(SubtitleSelection::Off),
        SeriesSubtitlePreference::Track { language, forced } => {
            let target = normalize_language_code(Some(language))?;
            subtitle_tracks
                .iter()
                .enumerate()
                .filter(|(_, track)| {
                    track.is_forced == *forced
                        && track_normalized_language(
                            track.normalized_language.as_deref(),
                            track.language.as_deref(),
                        )
                        .as_deref()
                            == Some(target.as_str())
                })
                .min_by_key(|(pos, track)| {
                    (
                        Reverse(track.is_text && track.direct_play_supported),
                        Reverse(track.direct_play_supported),
                        Reverse(track.is_default),
                        *pos,
                    )
                })
                .map(|(_, track)| SubtitleSelection::Track { index: track.index })
        }
    }
}
