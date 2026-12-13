use std::cmp::Reverse;
use std::path::Path;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

use uuid::Uuid;

use crate::application::{DownloadService, LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::{
    ActiveSession, AdjacentEpisode, AudioTrack, ButterfinError, DeviceIdentity, DisplayProfile,
    DownloadFailureReason, DownloadStatus, HdrCapabilities, ItemId, LocalStore, MediaServer,
    POSTER_FILENAME, PlayMethod, PlaybackEvent, PlaybackMode, PlaybackOptions, PlaybackPlan,
    PlaybackPreference, PlaybackReport, PlaybackReportOutcome, PlaybackRequest,
    RemoteSubtitleQuery, RemoteSubtitleResult, SeriesSubtitlePreference, SeriesTrackPreference,
    StoredDownload, SubtitleDelivery, SubtitleSelection, SubtitleTrack, normalize_language_code,
    parse_remote_subtitle_id, path_to_file_uri,
};

const REMEMBER_FLAGS_SAVE_TIMEOUT: Duration = Duration::from_secs(1);
const NOOP_REPORT_OUTCOME: PlaybackReportOutcome = PlaybackReportOutcome {
    auto_deleted_download: false,
    needs_offline_sync: false,
};

pub(crate) struct PlaybackService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    hdr: HdrCapabilities,
    downloads: Option<Arc<DownloadService<M, S>>>,
    last_resolve_was_offline: AtomicBool,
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
            downloads: None,
            last_resolve_was_offline: AtomicBool::new(false),
        }
    }

    pub(crate) fn with_downloads(mut self, downloads: Arc<DownloadService<M, S>>) -> Self {
        self.downloads = Some(downloads);
        self
    }

    pub(crate) async fn resolve(
        &self,
        item_id: String,
        options: PlaybackOptions,
    ) -> Result<PlaybackPlan, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        if options.preference == PlaybackPreference::PreferOffline
            && let Some(plan) = self.try_resolve_offline(&session, &item_id, &options)?
        {
            self.last_resolve_was_offline.store(true, Ordering::Relaxed);
            return Ok(plan);
        }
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
        let can_override_tracks =
            options.audio_stream_index.is_none() || options.subtitle_selection.is_none();
        let prefetch_remember_flags = can_override_tracks
            && self
                .store
                .has_any_series_track_preferences(&session.account_id)?;
        let playback_fut = self.fetch_playback(session.clone(), &request);
        let flags_fut = async {
            if prefetch_remember_flags {
                Some(self.remember_track_flags(&session).await)
            } else {
                None
            }
        };
        let (playback_result, prefetched_flags) = tokio::join!(playback_fut, flags_fut);
        let (mut plan, used_session) = playback_result?;
        self.last_resolve_was_offline
            .store(false, Ordering::Relaxed);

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
                        && matches!(plan.mode, PlaybackMode::OnlineDirectPlay)
                        && !matched_audio_track.is_some_and(|track| {
                            request.audio_codecs.supports_direct_play(
                                track.codec_kind,
                                plan.media_info.container.as_deref(),
                            )
                        });

                    if matches!(plan.mode, PlaybackMode::OnlineTranscode { .. })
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
                        let (re_resolved, _) =
                            self.fetch_playback(used_session, &retry_request).await?;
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

        plan.resume_position_ms = resolve_resume_position(
            options.start_position_ms,
            options.resume,
            plan.resume_position_ms,
        );
        Ok(plan)
    }

    fn try_resolve_offline(
        &self,
        session: &ActiveSession,
        item_id: &ItemId,
        options: &PlaybackOptions,
    ) -> Result<Option<PlaybackPlan>, ButterfinError> {
        if options.force_transcode {
            return Ok(None);
        }
        let Some(root) = self.downloads.as_deref().and_then(|d| d.downloads_root()) else {
            return Ok(None);
        };
        let Some(download) = self
            .store
            .download_for_item(&session.account_id, item_id.as_str())?
        else {
            return Ok(None);
        };
        if download.status != DownloadStatus::Completed {
            return Ok(None);
        }
        if options.force_burn_in_subtitles {
            let Some(burn_idx) = download.burn_in_subtitle_index else {
                return Ok(None);
            };
            if let Some(SubtitleSelection::Track { index }) = options.subtitle_selection
                && index != burn_idx
            {
                return Ok(None);
            }
        }
        let requested_source = options
            .media_source_id
            .as_deref()
            .map(str::trim)
            .filter(|id| !id.is_empty());
        if requested_source.is_some_and(|id| id != download.media_source_id) {
            return Ok(None);
        }

        let dir = root.join(&download.download_id);
        let Some(media_path) = download
            .media_rel_path
            .as_deref()
            .map(|rel| dir.join(rel))
            .filter(|path| path.is_file())
        else {
            self.store.update_download_status(
                &download.download_id,
                DownloadStatus::Completed,
                DownloadStatus::Failed,
                Some(DownloadFailureReason::MissingFiles),
            )?;
            return Ok(None);
        };

        let is_transcoded = download.quality.is_transcoded();
        let audio_tracks = if is_transcoded {
            let target = download
                .audio_stream_index
                .or(download.snapshot.selected_audio_index);
            match target {
                Some(idx) => download
                    .snapshot
                    .audio_tracks
                    .iter()
                    .filter(|t| t.index == idx)
                    .cloned()
                    .collect(),
                None => download
                    .snapshot
                    .audio_tracks
                    .iter()
                    .take(1)
                    .cloned()
                    .collect(),
            }
        } else {
            download.snapshot.audio_tracks.clone()
        };

        let subtitle_tracks = build_offline_subtitle_tracks(&download, &dir, is_transcoded);
        let mut selected_audio_index = options
            .audio_stream_index
            .filter(|idx| audio_tracks.iter().any(|t| t.index == *idx))
            .or_else(|| {
                download
                    .snapshot
                    .selected_audio_index
                    .filter(|idx| audio_tracks.iter().any(|t| t.index == *idx))
            })
            .or_else(|| audio_tracks.first().map(|t| t.index));

        let mut selected_subtitle = match download.burn_in_subtitle_index {
            Some(idx) => SubtitleSelection::Track { index: idx },
            None => options
                .subtitle_selection
                .unwrap_or(download.snapshot.selected_subtitle),
        };

        if let Some(ref series_id) = download.series_id
            && let Some(saved_pref) = self
                .store
                .series_track_preference(&session.account_id, series_id)?
        {
            if options.audio_stream_index.is_none()
                && let Some(lang) = saved_pref.audio_language.as_deref()
                && let Some(matched) = match_series_audio_track(&audio_tracks, lang)
            {
                selected_audio_index = Some(matched);
            }
            if options.subtitle_selection.is_none()
                && download.burn_in_subtitle_index.is_none()
                && has_subtitle_preference(&saved_pref.subtitle)
                && let Some(matched) =
                    match_series_subtitle_track(&subtitle_tracks, &saved_pref.subtitle)
            {
                selected_subtitle = matched;
            }
        }

        if let SubtitleSelection::Track { index } = selected_subtitle
            && !subtitle_tracks.iter().any(|t| t.index == index)
        {
            selected_subtitle = SubtitleSelection::Off;
        }

        let (previous_episode, next_episode) =
            resolve_offline_adjacent_episodes(self.store.as_ref(), root, &download)?;

        let artwork_url = local_poster_uri(&dir, download.has_poster);

        let mut media_info = download.snapshot.media_info.clone();
        if let Some(track) =
            selected_audio_index.and_then(|idx| audio_tracks.iter().find(|t| t.index == idx))
        {
            media_info.audio_codec = track.codec.clone();
            media_info.audio_channels = track.channels;
            media_info.audio_language = track.language.clone();
        }

        let resume_position_ms = resolve_resume_position(
            options.start_position_ms,
            options.resume,
            download.resume_position_ms,
        );

        let mode = if is_transcoded {
            PlaybackMode::OfflineTranscoded {
                download_id: download.download_id.clone(),
                quality: download.quality,
            }
        } else {
            PlaybackMode::OfflineOriginal {
                download_id: download.download_id.clone(),
            }
        };

        Ok(Some(PlaybackPlan {
            item_id: download.item_id.clone(),
            media_source_id: download.media_source_id.clone(),
            play_session_id: format!("offline-{}-{}", download.download_id, Uuid::new_v4()),
            title: download.title,
            subtitle: download.snapshot.subtitle.clone(),
            stream_url: path_to_file_uri(&media_path),
            auth_header: String::new(),
            mode,
            resume_position_ms,
            duration_ms: download.snapshot.duration_ms,
            audio_tracks,
            subtitle_tracks,
            previous_episode,
            next_episode,
            selected_audio_index,
            selected_subtitle,
            max_bitrate_bps: None,
            bitrate_options: Vec::new(),
            media_versions: Vec::new(),
            media_info,
            trickplay: None,
            chapters: download.snapshot.chapters.clone(),
            segments: download.snapshot.segments.clone(),
            artwork_url,
            media_kind: Some(download.media_kind),
            series_id: download.series_id.clone(),
        }))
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

        let (remember_audio, remember_subtitle) =
            if self.last_resolve_was_offline.load(Ordering::Relaxed) {
                (true, true)
            } else {
                tokio::time::timeout(
                    REMEMBER_FLAGS_SAVE_TIMEOUT,
                    self.remember_track_flags(&session),
                )
                .await
                .unwrap_or((true, true))
            };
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
        mode: PlaybackMode,
        position_ms: u64,
        audio_stream_index: Option<u32>,
        subtitle_selection: SubtitleSelection,
        event: PlaybackEvent,
    ) -> Result<PlaybackReportOutcome, ButterfinError> {
        let session = self.store.require_session()?;
        let parsed_item_id = ItemId::parse(item_id)?;
        let play_method = match mode {
            PlaybackMode::OfflineOriginal { .. } | PlaybackMode::OfflineTranscoded { .. } => {
                if event == PlaybackEvent::Started {
                    return Ok(NOOP_REPORT_OUTCOME);
                }
                let Some(downloads) = self.downloads.as_deref() else {
                    return Err(ButterfinError::Storage {
                        reason: "downloads service is not configured".into(),
                    });
                };
                return downloads.sync_playback_state(
                    &session.account_id,
                    parsed_item_id.as_str(),
                    position_ms,
                    event == PlaybackEvent::Stopped,
                    true,
                    None,
                );
            }
            PlaybackMode::OnlineDirectPlay => PlayMethod::DirectPlay,
            PlaybackMode::OnlineTranscode { .. } => PlayMethod::Transcode,
        };

        let report = PlaybackReport {
            item_id: parsed_item_id.clone(),
            media_source_id,
            play_session_id,
            play_method,
            position_ms,
            audio_stream_index,
            subtitle_selection,
            event,
        };
        let (_, used_session) = execute_with_failover(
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

        match event {
            PlaybackEvent::Started => Ok(NOOP_REPORT_OUTCOME),
            PlaybackEvent::Progress
            | PlaybackEvent::Paused
            | PlaybackEvent::Unpaused
            | PlaybackEvent::Stopped => match self.downloads.as_deref() {
                Some(downloads) => downloads.sync_playback_state(
                    &used_session.account_id,
                    parsed_item_id.as_str(),
                    position_ms,
                    event == PlaybackEvent::Stopped,
                    false,
                    None,
                ),
                None => Ok(NOOP_REPORT_OUTCOME),
            },
        }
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

    async fn fetch_playback(
        &self,
        session: ActiveSession,
        request: &PlaybackRequest,
    ) -> Result<(PlaybackPlan, ActiveSession), ButterfinError> {
        let widths = self.profile.image_widths();
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                async move {
                    media_server
                        .playback(&active_session, identity, request, widths)
                        .await
                }
            },
        )
        .await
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

fn resolve_resume_position(
    start_position_ms: Option<u64>,
    resume: bool,
    default_position_ms: u64,
) -> u64 {
    start_position_ms.unwrap_or(if resume { default_position_ms } else { 0 })
}

fn local_poster_uri(dir: &Path, has_poster: bool) -> Option<String> {
    if !has_poster {
        return None;
    }
    let path = dir.join(POSTER_FILENAME);
    path.is_file().then(|| path_to_file_uri(&path))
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

fn build_offline_subtitle_tracks(
    download: &StoredDownload,
    download_dir: &Path,
    is_transcoded: bool,
) -> Vec<SubtitleTrack> {
    let mut tracks = Vec::new();
    for track in &download.snapshot.subtitle_tracks {
        if is_transcoded && download.burn_in_subtitle_index == Some(track.index) {
            tracks.push(SubtitleTrack {
                delivery: SubtitleDelivery::BurnedIn,
                url: None,
                ..track.clone()
            });
        } else if let Some(rel) = download.snapshot.subtitle_rel_paths.get(&track.index) {
            let full = download_dir.join(rel);
            if full.is_file() && track.mime_type.is_some() {
                tracks.push(SubtitleTrack {
                    url: Some(path_to_file_uri(&full)),
                    delivery: SubtitleDelivery::External,
                    direct_play_supported: true,
                    ..track.clone()
                });
            }
        } else if !is_transcoded
            && track.delivery == SubtitleDelivery::Embedded
            && track.direct_play_supported
        {
            tracks.push(track.clone());
        }
    }
    tracks
}

fn resolve_offline_adjacent_episodes<S: LocalStore>(
    store: &S,
    downloads_root: &Path,
    current: &StoredDownload,
) -> Result<(Option<AdjacentEpisode>, Option<AdjacentEpisode>), ButterfinError> {
    let Some(ref series_id) = current.series_id else {
        return Ok((None, None));
    };
    let mut siblings: Vec<StoredDownload> = store
        .downloads_for_series(&current.account_id, series_id)?
        .into_iter()
        .filter(|d| {
            d.status == DownloadStatus::Completed
                && d.media_rel_path
                    .as_deref()
                    .is_some_and(|rel| downloads_root.join(&d.download_id).join(rel).is_file())
        })
        .collect();
    siblings.sort_by(|a, b| a.episode_sort_key().cmp(&b.episode_sort_key()));

    let Some(pos) = siblings
        .iter()
        .position(|d| d.download_id == current.download_id)
    else {
        return Ok((None, None));
    };

    let to_adjacent = |ep: &StoredDownload| AdjacentEpisode {
        id: ep.item_id.clone(),
        season_number: ep.season_number,
        episode_number: ep.episode_number,
        title: ep.episode_title().to_string(),
        image_url: local_poster_uri(&downloads_root.join(&ep.download_id), ep.has_poster),
    };

    let previous = pos
        .checked_sub(1)
        .and_then(|idx| siblings.get(idx))
        .map(to_adjacent);
    let next = siblings.get(pos + 1).map(to_adjacent);
    Ok((previous, next))
}
