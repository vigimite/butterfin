use std::collections::{BTreeMap, HashMap, HashSet};
use std::fs::{self, OpenOptions};
use std::future::Future;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};

use tokio::sync::watch;
use uuid::Uuid;

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::presentation::{
    download_quality_options, estimate_download_bytes, recommended_download_quality,
    transcoded_preset_useful,
};
use crate::domain::{
    ActiveDownloadProgress, ActiveSession, AudioCodecPreference, BACKDROP_FILENAME, ButterfinError,
    DeviceIdentity, DisplayProfile, DownloadBatchEpisode, DownloadDeleteQuery, DownloadDeleteScope,
    DownloadFailureReason, DownloadItem, DownloadPlanRequest, DownloadPrepareResult,
    DownloadQuality, DownloadQualityOption, DownloadStatus, DownloadStepOutcome,
    DownloadSummaryRow, DownloadTarget, DownloadTransferProgress, EnqueueDownloadRequest,
    HdrCapabilities, ItemId, LocalStore, MediaKind, MediaServer, OfflineItemSnapshot,
    OfflineSyncOutcome, POSTER_FILENAME, PendingPlaybackReport, PlaybackReportOutcome,
    SeriesDownloadCandidate, ServerDownloadPlan, ServerItemUserData, ServerUrl, StorageBudget,
    StoredDownload, StreamFileRequest, SubtitleDelivery, TransferError, VideoCodecPreference,
    path_to_file_uri, subtitle_file_extension, unix_timestamp_millis, wait_cancelled,
};

const MAX_SERIES_BATCH_EPISODES: u32 = 50;
const SYNC_USER_DATA_BATCH_SIZE: usize = 50;
const STOP_ENCODING_TIMEOUT: Duration = Duration::from_secs(1);
const HLS_SEGMENT_MAX_ATTEMPTS: usize = 3;
const HLS_SEGMENT_RETRY_BACKOFF: Duration = Duration::from_millis(250);
const PROGRESSIVE_CHECKPOINT_INTERVAL: Duration = Duration::from_secs(5);
const PROGRESSIVE_CHECKPOINT_BYTES: u64 = 4 * 1024 * 1024;

struct ActiveTransferEntry {
    account_id: String,
    cancel: watch::Sender<bool>,
    progress: Option<ActiveDownloadProgress>,
    delete_dir_on_exit: bool,
}

pub(crate) struct DownloadService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    hdr: HdrCapabilities,
    downloads_root: Option<PathBuf>,
    active_transfers: Mutex<HashMap<String, ActiveTransferEntry>>,
    sync_lock: tokio::sync::Mutex<()>,
}

impl<M, S> DownloadService<M, S>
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
        downloads_root: Option<PathBuf>,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            profile,
            hdr,
            downloads_root,
            active_transfers: Mutex::new(HashMap::new()),
            sync_lock: tokio::sync::Mutex::new(()),
        }
    }

    pub(crate) fn downloads_root(&self) -> Option<&Path> {
        self.downloads_root.as_deref()
    }

    fn register_active_transfer(
        &self,
        download_id: &str,
        account_id: &str,
    ) -> Result<Option<watch::Receiver<bool>>, ButterfinError> {
        let mut active = self.lock_active()?;
        if active.contains_key(download_id) {
            return Ok(None);
        }
        let (tx, rx) = watch::channel(false);
        active.insert(
            download_id.to_string(),
            ActiveTransferEntry {
                account_id: account_id.to_string(),
                cancel: tx,
                progress: None,
                delete_dir_on_exit: false,
            },
        );
        Ok(Some(rx))
    }

    fn update_in_memory_progress(&self, download_id: &str, progress: ActiveDownloadProgress) {
        if let Ok(mut active) = self.active_transfers.lock()
            && let Some(entry) = active.get_mut(download_id)
        {
            entry.progress = Some(progress);
        }
    }

    fn mark_delete_dir_on_exit(&self, download_id: &str) {
        if let Ok(mut active) = self.active_transfers.lock()
            && let Some(entry) = active.get_mut(download_id)
        {
            entry.delete_dir_on_exit = true;
            entry.cancel.send_replace(true);
        }
    }

    pub(crate) fn interrupt_active(&self, download_id: &str) -> Result<bool, ButterfinError> {
        Ok(self.lock_active()?.get(download_id).is_some_and(|e| {
            e.cancel.send_replace(true);
            true
        }))
    }

    pub(crate) fn interrupt_account_active(&self, account_id: &str) -> Result<(), ButterfinError> {
        for entry in self.lock_active()?.values() {
            if entry.account_id == account_id {
                entry.cancel.send_replace(true);
            }
        }
        Ok(())
    }

    fn interrupt_dirs_for_deletion<'a>(
        &self,
        ids: &'a [String],
    ) -> Result<Vec<&'a str>, ButterfinError> {
        let mut active = self.lock_active()?;
        Ok(ids
            .iter()
            .filter_map(|id| match active.get_mut(id.as_str()) {
                Some(entry) => {
                    entry.delete_dir_on_exit = true;
                    entry.cancel.send_replace(true);
                    None
                }
                None => Some(id.as_str()),
            })
            .collect())
    }

    fn non_failed_series_item_ids(
        &self,
        account_id: &str,
        series_id: &str,
    ) -> Result<HashSet<String>, ButterfinError> {
        Ok(self
            .store
            .downloads_for_series(account_id, series_id)?
            .into_iter()
            .filter(|d| d.status != DownloadStatus::Failed)
            .map(|d| d.item_id)
            .collect())
    }

    fn plan_request(
        &self,
        item_id: ItemId,
        media_source_id: Option<String>,
        quality: DownloadQuality,
        codecs: (AudioCodecPreference, VideoCodecPreference),
        tracks: (Option<u32>, Option<u32>),
    ) -> DownloadPlanRequest {
        DownloadPlanRequest {
            item_id,
            media_source_id,
            quality,
            hdr: self.hdr,
            audio_codecs: codecs.0,
            video_codecs: codecs.1,
            audio_stream_index: tracks.0,
            burn_in_subtitle_index: tracks.1,
        }
    }

    pub(crate) async fn prepare_download(
        &self,
        target: DownloadTarget,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
    ) -> Result<DownloadPrepareResult, ButterfinError> {
        let session = self.store.require_session()?;
        let preferred_quality = self.store.settings()?.download_quality;
        match target {
            DownloadTarget::SingleItem {
                item_id,
                media_source_id,
            } => {
                let req = self.plan_request(
                    ItemId::parse(item_id)?,
                    normalize_optional_id(media_source_id),
                    DownloadQuality::Original,
                    (audio_codecs, video_codecs),
                    (None, None),
                );
                let (plan, _) = self.fetch_download_plan(session, &req).await?;
                let text_subtitle_count = u32::try_from(
                    plan.snapshot
                        .subtitle_tracks
                        .iter()
                        .filter(|t| t.is_text)
                        .count(),
                )
                .unwrap_or(u32::MAX);
                let image_subtitle_tracks = plan
                    .snapshot
                    .subtitle_tracks
                    .into_iter()
                    .filter(|t| !t.is_text)
                    .collect();
                let quality_options = download_quality_options(
                    plan.source_size_bytes,
                    plan.source_bitrate_bps,
                    plan.duration_ms,
                    plan.original_compatibility_warning,
                );
                let recommended_quality =
                    recommended_download_quality(preferred_quality, &quality_options);
                Ok(DownloadPrepareResult::Single {
                    item_id: plan.item_id,
                    title: plan.title,
                    selected_media_source_id: plan.media_source_id,
                    audio_tracks: plan.snapshot.audio_tracks,
                    default_audio_stream_index: plan.snapshot.selected_audio_index,
                    text_subtitle_count,
                    image_subtitle_tracks,
                    quality_options,
                    recommended_quality,
                })
            }
            DownloadTarget::SeriesBatch {
                series_id,
                season_id,
            } => {
                let series_id = ItemId::parse(series_id)?;
                let requested_season = parse_optional_item_id(season_id)?;
                let (mut candidates, used_session) = self
                    .fetch_series_candidates(
                        session,
                        &series_id,
                        requested_season.as_ref(),
                        &audio_codecs,
                        &video_codecs,
                    )
                    .await?;
                let fallback_title = candidates
                    .first()
                    .and_then(|ep| ep.series_name.clone())
                    .unwrap_or_else(|| series_id.as_str().to_string());
                let existing =
                    self.non_failed_series_item_ids(&used_session.account_id, series_id.as_str())?;
                sort_series_candidates(&mut candidates);
                let has_regular = candidates.iter().any(|ep| ep.season_number != Some(0));
                candidates.retain(|ep| !existing.contains(&ep.item_id));
                if requested_season.is_none() {
                    if has_regular {
                        candidates.retain(|ep| ep.season_number != Some(0));
                    }
                    if let Some((num, sid)) = candidates
                        .iter()
                        .find(|ep| !ep.is_played)
                        .or_else(|| candidates.first())
                        .map(|ep| (ep.season_number, ep.season_id.clone()))
                    {
                        candidates.retain(|ep| {
                            if num.is_some() {
                                ep.season_number == num
                            } else {
                                ep.season_id == sid
                            }
                        });
                    }
                }
                let resolved_season_id = requested_season
                    .as_ref()
                    .map(|id| id.as_str().to_string())
                    .or_else(|| candidates.first().and_then(|ep| ep.season_id.clone()));
                let title = candidates
                    .first()
                    .and_then(|ep| ep.series_name.clone())
                    .unwrap_or(fallback_title);
                let recommended_quality = if candidates.is_empty() {
                    preferred_quality
                } else {
                    recommended_download_quality(
                        preferred_quality,
                        &aggregate_series_quality_options(&candidates),
                    )
                };
                let episodes = candidates
                    .into_iter()
                    .map(|ep| DownloadBatchEpisode {
                        item_id: ep.item_id,
                        is_played: ep.is_played,
                        quality_options: download_quality_options(
                            ep.source_size_bytes,
                            ep.source_bitrate_bps,
                            ep.duration_ms,
                            ep.original_compatibility_warning,
                        ),
                    })
                    .collect();
                Ok(DownloadPrepareResult::SeriesBatch {
                    series_id: series_id.as_str().to_string(),
                    season_id: resolved_season_id,
                    title,
                    episodes,
                    max_batch_episodes: MAX_SERIES_BATCH_EPISODES,
                    recommended_quality,
                })
            }
        }
    }

    pub(crate) async fn enqueue_download(
        &self,
        request: EnqueueDownloadRequest,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
    ) -> Result<Vec<DownloadItem>, ButterfinError> {
        self.require_downloads_root()?;
        let session = self.store.require_session()?;
        let rows = match request {
            EnqueueDownloadRequest::Single {
                item_id,
                media_source_id,
                quality,
                audio_stream_index,
                burn_in_subtitle_index,
            } => {
                let (audio, burn_in) = if quality == DownloadQuality::Original {
                    (None, None)
                } else {
                    (audio_stream_index, burn_in_subtitle_index)
                };
                let plan_req = self.plan_request(
                    ItemId::parse(item_id)?,
                    normalize_optional_id(media_source_id),
                    DownloadQuality::Original,
                    (audio_codecs, video_codecs),
                    (None, None),
                );
                let (plan, used_session) = self.fetch_download_plan(session, &plan_req).await?;
                let (est, _) = estimate_download_bytes(
                    quality,
                    plan.source_size_bytes,
                    plan.source_bitrate_bps,
                    plan.duration_ms,
                );
                vec![StoredDownload {
                    item_id: plan.item_id,
                    media_source_id: plan.media_source_id,
                    media_kind: plan.media_kind,
                    series_id: plan.series_id,
                    series_name: plan.series_name,
                    season_id: plan.season_id,
                    season_number: plan.season_number,
                    episode_number: plan.episode_number,
                    title: plan.title,
                    audio_stream_index: audio,
                    burn_in_subtitle_index: burn_in,
                    snapshot: plan.snapshot,
                    resume_position_ms: plan.resume_position_ms,
                    is_played: plan.is_played,
                    ..queued_base(
                        &used_session.account_id,
                        quality,
                        est,
                        unix_timestamp_millis(),
                    )
                }]
            }
            EnqueueDownloadRequest::SeriesBatch {
                series_id,
                season_id,
                item_ids,
                quality,
            } => {
                let series_id = ItemId::parse(series_id)?;
                let requested_season = parse_optional_item_id(season_id)?;
                let mut seen = HashSet::new();
                let ordered: Vec<String> = item_ids
                    .into_iter()
                    .filter_map(|raw| {
                        let t = raw.trim();
                        (!t.is_empty() && seen.insert(t.to_string())).then(|| t.to_string())
                    })
                    .take(MAX_SERIES_BATCH_EPISODES as usize)
                    .collect();
                if ordered.is_empty() {
                    return Ok(Vec::new());
                }
                let (candidates, used_session) = self
                    .fetch_series_candidates(
                        session,
                        &series_id,
                        requested_season.as_ref(),
                        &audio_codecs,
                        &video_codecs,
                    )
                    .await?;
                let active =
                    self.non_failed_series_item_ids(&used_session.account_id, series_id.as_str())?;
                let by_id: HashMap<&str, &SeriesDownloadCandidate> = candidates
                    .iter()
                    .map(|ep| (ep.item_id.as_str(), ep))
                    .collect();
                let now_ms = unix_timestamp_millis();
                ordered
                    .iter()
                    .enumerate()
                    .filter_map(|(offset, id)| {
                        let &ep = (!active.contains(id))
                            .then(|| by_id.get(id.as_str()))
                            .flatten()?;
                        let (est, _) = estimate_download_bytes(
                            quality,
                            ep.source_size_bytes,
                            ep.source_bitrate_bps,
                            ep.duration_ms,
                        );
                        let ts = now_ms.saturating_add(i64::try_from(offset).unwrap_or(0));
                        Some(StoredDownload {
                            item_id: ep.item_id.clone(),
                            media_source_id: ep.media_source_id.clone(),
                            series_id: Some(ep.series_id.clone()),
                            series_name: ep.series_name.clone(),
                            season_id: ep.season_id.clone(),
                            season_number: ep.season_number,
                            episode_number: ep.episode_number,
                            title: ep.title.clone(),
                            snapshot: OfflineItemSnapshot {
                                subtitle: ep.subtitle.clone(),
                                duration_ms: ep.duration_ms,
                                ..OfflineItemSnapshot::default()
                            },
                            resume_position_ms: ep.resume_position_ms,
                            is_played: ep.is_played,
                            ..queued_base(&used_session.account_id, quality, est, ts)
                        })
                    })
                    .collect()
            }
        };
        if rows.is_empty() {
            return Ok(Vec::new());
        }
        let replaced_ids = self.store.upsert_downloads(&rows)?;
        self.remove_dirs(&replaced_ids);
        Ok(rows
            .iter()
            .map(|row| self.to_download_item(row.to_summary(), None))
            .collect())
    }

    pub(crate) fn list(&self) -> Result<Vec<DownloadItem>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(Vec::new());
        };
        let rows = self
            .store
            .download_summaries_for_account(&session.account_id)?;
        let active_progress: HashMap<String, ActiveDownloadProgress> = self
            .lock_active()?
            .iter()
            .filter_map(|(id, e)| e.progress.map(|p| (id.clone(), p)))
            .collect();
        Ok(rows
            .into_iter()
            .map(|row| {
                let overlay = active_progress.get(&row.download_id).copied();
                self.to_download_item(row, overlay)
            })
            .collect())
    }

    pub(crate) fn next_queued_download_id(&self) -> Result<Option<String>, ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(None);
        };
        self.store.next_queued_download_id(&session.account_id)
    }

    pub(crate) async fn run_download(
        &self,
        download_id: &str,
        audio_codecs: AudioCodecPreference,
        video_codecs: VideoCodecPreference,
        available_bytes_at_start: Option<u64>,
        min_free_bytes: u64,
    ) -> Result<DownloadStepOutcome, ButterfinError> {
        let download_id = require_non_empty_id(download_id, "download ID")?;
        let root = self.require_downloads_root()?;
        let Some(initial) = self.store.download_by_id(download_id)? else {
            return Ok(DownloadStepOutcome::Cancelled);
        };
        let Some(mut cancel_rx) =
            self.register_active_transfer(download_id, &initial.account_id)?
        else {
            return Ok(DownloadStepOutcome::Paused);
        };
        let active_guard = ActiveTransferGuard {
            transfers: &self.active_transfers,
            downloads_root: self.downloads_root.as_deref(),
            download_id: download_id.to_string(),
        };

        if !self.store.update_download_status(
            download_id,
            DownloadStatus::Queued,
            DownloadStatus::Downloading,
            None,
        )? {
            return Ok(match self.store.download_by_id(download_id)? {
                None => DownloadStepOutcome::Cancelled,
                Some(row) => match row.status {
                    DownloadStatus::Completed => DownloadStepOutcome::Completed,
                    DownloadStatus::Paused
                    | DownloadStatus::Queued
                    | DownloadStatus::Downloading => DownloadStepOutcome::Paused,
                    DownloadStatus::Failed => DownloadStepOutcome::FatalFailure {
                        reason: row
                            .failure_reason
                            .unwrap_or(DownloadFailureReason::ServerError),
                    },
                },
            });
        }

        let stored = if initial.status == DownloadStatus::Queued {
            initial
        } else {
            let Some(fresh) = self.store.download_by_id(download_id)? else {
                self.mark_delete_dir_on_exit(download_id);
                return Ok(DownloadStepOutcome::Cancelled);
            };
            fresh
        };
        self.update_in_memory_progress(
            download_id,
            ActiveDownloadProgress {
                bytes_downloaded: stored.bytes_downloaded,
                estimated_total_bytes: stored.estimated_total_bytes,
                completed_segments: 0,
                total_segments: None,
            },
        );
        if *cancel_rx.borrow() {
            return self.handle_transfer_error(download_id, TransferError::Cancelled);
        }

        let Some(session) = self.store.account_session(&stored.account_id)? else {
            self.store
                .delete_downloads(DownloadDeleteQuery::Item(download_id))?;
            self.mark_delete_dir_on_exit(download_id);
            return Ok(DownloadStepOutcome::Cancelled);
        };
        if let Err(err) = ensure_downloads_root_and_dir(root, &stored.download_id) {
            return self.handle_transfer_error(download_id, err);
        }
        let item_dir = root.join(&stored.download_id);
        let item_id = match ItemId::parse(stored.item_id.clone()) {
            Ok(id) => id,
            Err(err) => {
                return self.handle_transfer_error(download_id, plan_error_to_transfer_error(err));
            }
        };
        let plan_req = self.plan_request(
            item_id,
            Some(stored.media_source_id.clone()),
            stored.quality,
            (audio_codecs, video_codecs),
            (stored.audio_stream_index, stored.burn_in_subtitle_index),
        );
        let (plan, used_session) = tokio::select! {
            biased;
            () = wait_cancelled(&mut cancel_rx) => {
                return self.handle_transfer_error(download_id, TransferError::Cancelled);
            }
            res = self.fetch_download_plan(session, &plan_req) => match res {
                Ok(result) => result,
                Err(err) => {
                    return self.handle_transfer_error(download_id, plan_error_to_transfer_error(err));
                }
            }
        };

        let mut snapshot = plan.snapshot.clone();
        snapshot
            .subtitle_rel_paths
            .extend(stored.snapshot.subtitle_rel_paths.clone());
        let mut budget = StorageBudget::from_available(available_bytes_at_start, min_free_bytes);
        let server_url = &used_session.server_url;
        let transfer_result: Result<(String, bool, u64), TransferError> = async {
            let (has_poster, poster_bytes) = self
                .download_optional_image(
                    plan.poster_url.as_deref(),
                    &plan,
                    server_url,
                    &item_dir.join(POSTER_FILENAME),
                    &mut budget,
                    &mut cancel_rx,
                )
                .await?;
            let (_, backdrop_bytes) = self
                .download_optional_image(
                    plan.backdrop_url.as_deref(),
                    &plan,
                    server_url,
                    &item_dir.join(BACKDROP_FILENAME),
                    &mut budget,
                    &mut cancel_rx,
                )
                .await?;
            let sub_bytes = self
                .download_text_subtitles(
                    &plan,
                    server_url,
                    &item_dir,
                    &mut snapshot,
                    &mut budget,
                    &mut cancel_rx,
                )
                .await?;
            let (media_rel, media_bytes) = if stored.quality.is_transcoded() {
                self.run_hls_transfer(
                    &stored,
                    &plan,
                    server_url,
                    &item_dir,
                    &mut budget,
                    &mut cancel_rx,
                )
                .await?
            } else {
                self.run_progressive_transfer(
                    &stored,
                    &plan,
                    server_url,
                    &item_dir,
                    &mut budget,
                    &mut cancel_rx,
                )
                .await?
            };
            Ok((
                media_rel,
                has_poster,
                poster_bytes
                    .saturating_add(backdrop_bytes)
                    .saturating_add(sub_bytes)
                    .saturating_add(media_bytes),
            ))
        }
        .await;

        let outcome = match transfer_result {
            Ok((media_rel_path, has_poster, total_bytes)) => {
                if self.store.mark_download_completed(
                    download_id,
                    &plan.media_source_id,
                    total_bytes,
                    &media_rel_path,
                    has_poster,
                    &snapshot,
                )? {
                    DownloadStepOutcome::Completed
                } else {
                    self.reconcile_external_status(download_id)?
                        .unwrap_or(DownloadStepOutcome::Cancelled)
                }
            }
            Err(err) => self.handle_transfer_error(download_id, err)?,
        };
        drop(active_guard);

        if let Some(ref play_session_id) = plan.play_session_id {
            match tokio::time::timeout(
                STOP_ENCODING_TIMEOUT,
                self.media_server.stop_active_encoding(
                    &used_session,
                    &self.identity,
                    play_session_id,
                ),
            )
            .await
            {
                Ok(Ok(())) | Ok(Err(_)) | Err(_) => {}
            }
        }
        Ok(outcome)
    }

    async fn download_optional_image(
        &self,
        url: Option<&str>,
        plan: &ServerDownloadPlan,
        server_url: &ServerUrl,
        final_path: &Path,
        budget: &mut StorageBudget,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<(bool, u64), TransferError> {
        if final_path.is_file() {
            return Ok((true, file_len_or_zero(final_path)));
        }
        let Some(url) = url else {
            return Ok((false, 0));
        };
        match self
            .media_server
            .fetch_download_bytes(
                url,
                opt_auth_for_url(url, server_url, &plan.auth_header),
                cancel_rx,
            )
            .await
        {
            Ok(bytes) => {
                let len = bytes.len() as u64;
                budget.consume(len)?;
                write_file_atomic(final_path, &bytes)?;
                Ok((true, len))
            }
            Err(err @ (TransferError::Cancelled | TransferError::InsufficientStorage)) => Err(err),
            Err(
                TransferError::Auth { .. }
                | TransferError::NotFound { .. }
                | TransferError::Retryable { .. }
                | TransferError::ServerError { .. }
                | TransferError::Storage { .. },
            ) => Ok((false, 0)),
        }
    }

    async fn download_text_subtitles(
        &self,
        plan: &ServerDownloadPlan,
        server_url: &ServerUrl,
        item_dir: &Path,
        snapshot: &mut OfflineItemSnapshot,
        budget: &mut StorageBudget,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<u64, TransferError> {
        let external_subs: Vec<(u32, String, &'static str)> = snapshot
            .subtitle_tracks
            .iter()
            .filter_map(|track| {
                let url = (track.is_text && track.delivery == SubtitleDelivery::External)
                    .then(|| track.url.as_deref().map(str::trim))
                    .flatten()
                    .filter(|u| !u.is_empty())?;
                let ext = subtitle_file_extension(
                    track.codec_kind,
                    track.codec.as_deref(),
                    track.mime_type.as_deref(),
                );
                Some((track.index, url.to_string(), ext))
            })
            .collect();
        if external_subs.is_empty() {
            return Ok(0);
        }

        fs::create_dir_all(item_dir.join("subs")).map_err(TransferError::from_io)?;
        let mut total_bytes = 0_u64;
        for (index, url, ext) in external_subs {
            let rel_path = format!("subs/sub_{index}.{ext}");
            let final_path = item_dir.join(&rel_path);
            if final_path.is_file() {
                total_bytes = total_bytes.saturating_add(file_len_or_zero(&final_path));
                snapshot.subtitle_rel_paths.insert(index, rel_path);
                continue;
            }
            match self
                .media_server
                .fetch_download_bytes(
                    &url,
                    opt_auth_for_url(&url, server_url, &plan.auth_header),
                    cancel_rx,
                )
                .await
            {
                Ok(bytes) => {
                    let len = bytes.len() as u64;
                    budget.consume(len)?;
                    write_file_atomic(&final_path, &bytes)?;
                    total_bytes = total_bytes.saturating_add(len);
                    snapshot.subtitle_rel_paths.insert(index, rel_path);
                }
                Err(TransferError::NotFound { .. } | TransferError::ServerError { .. }) => {}
                Err(err) => return Err(err),
            }
        }
        Ok(total_bytes)
    }

    async fn run_progressive_transfer(
        &self,
        stored: &StoredDownload,
        plan: &ServerDownloadPlan,
        server_url: &ServerUrl,
        item_dir: &Path,
        budget: &mut StorageBudget,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<(String, u64), TransferError> {
        let ext = sanitize_container_extension(plan.container.as_deref());
        let media_rel_path = format!("media.{ext}");
        let final_path = item_dir.join(&media_rel_path);
        if final_path.is_file() {
            return Ok((media_rel_path, file_len_or_zero(&final_path)));
        }
        let part_path = item_dir.join(format!("media.{ext}.part"));

        let download_id = stored.download_id.as_str();
        let initial_estimate = stored.estimated_total_bytes;
        let mut latest_total = initial_estimate;
        let mut latest_etag = stored.etag.clone();
        let mut last_persisted_etag = stored.etag.clone();
        let mut last_persisted_bytes = stored.bytes_downloaded;
        let mut last_persisted_at = Instant::now();

        let outcome_result = {
            let mut on_progress =
                |bytes_written: u64, total_bytes: Option<u64>, etag: Option<&str>| {
                    let restarted = bytes_written == 0 && last_persisted_bytes > 0;
                    if bytes_written == 0 {
                        latest_etag = None;
                    }
                    if let Some(e) = etag {
                        latest_etag = Some(e.to_string());
                    }
                    let effective_total = total_bytes.or(initial_estimate);
                    latest_total = effective_total;
                    self.update_in_memory_progress(
                        download_id,
                        ActiveDownloadProgress {
                            bytes_downloaded: bytes_written,
                            estimated_total_bytes: effective_total,
                            completed_segments: 0,
                            total_segments: None,
                        },
                    );
                    if (restarted
                        || latest_etag != last_persisted_etag
                        || bytes_written.saturating_sub(last_persisted_bytes)
                            >= PROGRESSIVE_CHECKPOINT_BYTES
                        || last_persisted_at.elapsed() >= PROGRESSIVE_CHECKPOINT_INTERVAL)
                        && let Ok(true) = self.store.update_download_transfer_progress(
                            download_id,
                            &DownloadTransferProgress {
                                bytes_downloaded: bytes_written,
                                estimated_total_bytes: effective_total,
                                etag: latest_etag.clone(),
                            },
                        )
                    {
                        last_persisted_etag = latest_etag.clone();
                        last_persisted_bytes = bytes_written;
                        last_persisted_at = Instant::now();
                    }
                };

            self.media_server
                .stream_download_file(
                    StreamFileRequest {
                        url: &plan.media_url,
                        auth_header: auth_header_for_url(
                            &plan.media_url,
                            server_url,
                            &plan.auth_header,
                        ),
                        part_path: &part_path,
                        resumable: true,
                        sync_file: true,
                        expected_etag: stored.etag.as_deref(),
                        max_write_bytes: budget.max_write_bytes,
                    },
                    cancel_rx,
                    &mut on_progress,
                )
                .await
        };

        let outcome = match outcome_result {
            Ok(outcome) => outcome,
            Err(err) => {
                let disk_bytes = file_len_or_zero(&part_path);
                if matches!(
                    err,
                    TransferError::Cancelled | TransferError::Retryable { .. }
                ) && (disk_bytes != last_persisted_bytes || latest_etag != last_persisted_etag)
                {
                    match self.store.update_download_transfer_progress(
                        download_id,
                        &DownloadTransferProgress {
                            bytes_downloaded: disk_bytes,
                            estimated_total_bytes: latest_total,
                            etag: latest_etag,
                        },
                    ) {
                        Ok(_) | Err(_) => {}
                    }
                }
                return Err(err);
            }
        };

        fs::rename(&part_path, &final_path).map_err(TransferError::from_io)?;
        self.update_in_memory_progress(
            download_id,
            ActiveDownloadProgress {
                bytes_downloaded: outcome.bytes_written,
                estimated_total_bytes: outcome.total_bytes.or(initial_estimate),
                completed_segments: 0,
                total_segments: None,
            },
        );
        Ok((media_rel_path, outcome.bytes_written))
    }

    async fn run_hls_transfer(
        &self,
        stored: &StoredDownload,
        plan: &ServerDownloadPlan,
        server_url: &ServerUrl,
        item_dir: &Path,
        budget: &mut StorageBudget,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<(String, u64), TransferError> {
        let hls_dir = item_dir.join("hls");
        budget.credit(dir_file_bytes(&hls_dir));
        remove_dir_best_effort(&hls_dir);
        fs::create_dir_all(&hls_dir).map_err(TransferError::from_io)?;

        let result = self
            .execute_hls_transfer(stored, plan, server_url, &hls_dir, budget, cancel_rx)
            .await;
        if result.is_err() {
            remove_dir_best_effort(&hls_dir);
        }
        result
    }

    async fn execute_hls_transfer(
        &self,
        stored: &StoredDownload,
        plan: &ServerDownloadPlan,
        server_url: &ServerUrl,
        hls_dir: &Path,
        budget: &mut StorageBudget,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<(String, u64), TransferError> {
        let playlist = self
            .fetch_hls_media_playlist(&plan.media_url, server_url, &plan.auth_header, cancel_rx)
            .await?;
        let total_segments = u32::try_from(playlist.segments.len()).unwrap_or(u32::MAX);
        if total_segments == 0 {
            return Err(TransferError::ServerError {
                reason: "HLS media playlist contained no segments".into(),
            });
        }

        let seg_ext = if playlist.init_maps.is_empty() {
            "ts"
        } else {
            "m4s"
        };
        let mut bytes_downloaded = 0_u64;

        for (idx, segment) in playlist.segments.iter().enumerate() {
            if *cancel_rx.borrow() {
                return Err(TransferError::Cancelled);
            }
            let seg_idx = u32::try_from(idx).unwrap_or(u32::MAX);
            if let Some(init_uri) = playlist.init_maps.get(&seg_idx) {
                let auth = opt_auth_for_url(init_uri, server_url, &plan.auth_header);
                let init_bytes = self
                    .media_server
                    .fetch_download_bytes(init_uri, auth, cancel_rx)
                    .await?;
                let len = init_bytes.len() as u64;
                budget.consume(len)?;
                write_file_atomic(&hls_dir.join(hls_init_filename(seg_idx)), &init_bytes)?;
                bytes_downloaded = bytes_downloaded.saturating_add(len);
            }

            let seg_name = format!("{idx:05}.{seg_ext}");
            let seg_bytes = self
                .download_single_hls_segment(
                    &segment.uri,
                    auth_header_for_url(&segment.uri, server_url, &plan.auth_header),
                    &hls_dir.join(format!("{seg_name}.part")),
                    &hls_dir.join(&seg_name),
                    budget.max_write_bytes,
                    cancel_rx,
                )
                .await?;
            budget.consume(seg_bytes)?;
            bytes_downloaded = bytes_downloaded.saturating_add(seg_bytes);
            let completed = seg_idx.saturating_add(1);
            self.update_in_memory_progress(
                &stored.download_id,
                ActiveDownloadProgress {
                    bytes_downloaded,
                    estimated_total_bytes: estimate_hls_total_bytes(
                        bytes_downloaded,
                        completed,
                        total_segments,
                        stored.estimated_total_bytes,
                    ),
                    completed_segments: completed,
                    total_segments: Some(total_segments),
                },
            );
        }

        let local_manifest = render_local_hls_playlist(&playlist, seg_ext);
        let manifest_bytes = local_manifest.len() as u64;
        budget.consume(manifest_bytes)?;
        write_file_atomic(&hls_dir.join("playlist.m3u8"), local_manifest.as_bytes())?;
        Ok((
            "hls/playlist.m3u8".into(),
            bytes_downloaded.saturating_add(manifest_bytes),
        ))
    }

    async fn download_single_hls_segment(
        &self,
        url: &str,
        auth_header: &str,
        part_path: &Path,
        final_path: &Path,
        max_write_bytes: Option<u64>,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<u64, TransferError> {
        let mut last_err = TransferError::Retryable {
            reason: "HLS segment download failed".into(),
        };
        for attempt in 0..HLS_SEGMENT_MAX_ATTEMPTS {
            let mut noop = |_: u64, _: Option<u64>, _: Option<&str>| {};
            match self
                .media_server
                .stream_download_file(
                    StreamFileRequest {
                        url,
                        auth_header,
                        part_path,
                        resumable: false,
                        sync_file: false,
                        expected_etag: None,
                        max_write_bytes,
                    },
                    cancel_rx,
                    &mut noop,
                )
                .await
            {
                Ok(outcome) => {
                    fs::rename(part_path, final_path).map_err(TransferError::from_io)?;
                    return Ok(outcome.bytes_written);
                }
                Err(err @ TransferError::Retryable { .. }) => {
                    last_err = err;
                    if attempt + 1 < HLS_SEGMENT_MAX_ATTEMPTS {
                        tokio::select! {
                            biased;
                            () = wait_cancelled(cancel_rx) => return Err(TransferError::Cancelled),
                            () = tokio::time::sleep(HLS_SEGMENT_RETRY_BACKOFF) => {}
                        }
                    }
                }
                Err(err) => return Err(err),
            }
        }
        Err(last_err)
    }

    async fn fetch_and_parse_hls(
        &self,
        url: &str,
        server_url: &ServerUrl,
        auth_header: &str,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<ParsedHlsPlaylist, TransferError> {
        let bytes = self
            .media_server
            .fetch_download_bytes(
                url,
                opt_auth_for_url(url, server_url, auth_header),
                cancel_rx,
            )
            .await?;
        let text = String::from_utf8(bytes).map_err(|e| TransferError::ServerError {
            reason: format!("invalid UTF-8 in HLS playlist: {e}"),
        })?;
        parse_hls_playlist(url, &text)
    }

    async fn fetch_hls_media_playlist(
        &self,
        url: &str,
        server_url: &ServerUrl,
        auth_header: &str,
        cancel_rx: &mut watch::Receiver<bool>,
    ) -> Result<HlsMediaPlaylist, TransferError> {
        match self
            .fetch_and_parse_hls(url, server_url, auth_header, cancel_rx)
            .await?
        {
            ParsedHlsPlaylist::Media(media) => Ok(media),
            ParsedHlsPlaylist::Master { variant_url } => match self
                .fetch_and_parse_hls(&variant_url, server_url, auth_header, cancel_rx)
                .await?
            {
                ParsedHlsPlaylist::Media(media) => Ok(media),
                ParsedHlsPlaylist::Master { .. } => Err(TransferError::ServerError {
                    reason: "nested master HLS playlists are not supported".into(),
                }),
            },
        }
    }

    fn reconcile_external_status(
        &self,
        download_id: &str,
    ) -> Result<Option<DownloadStepOutcome>, ButterfinError> {
        match self.store.download_by_id(download_id)? {
            None => {
                self.mark_delete_dir_on_exit(download_id);
                Ok(Some(DownloadStepOutcome::Cancelled))
            }
            Some(row) => match row.status {
                DownloadStatus::Paused => Ok(Some(DownloadStepOutcome::Paused)),
                DownloadStatus::Completed => Ok(Some(DownloadStepOutcome::Completed)),
                DownloadStatus::Queued | DownloadStatus::Downloading | DownloadStatus::Failed => {
                    Ok(None)
                }
            },
        }
    }

    fn handle_transfer_error(
        &self,
        download_id: &str,
        err: TransferError,
    ) -> Result<DownloadStepOutcome, ButterfinError> {
        if let Some(outcome) = self.reconcile_external_status(download_id)? {
            return Ok(outcome);
        }
        let fatal = |reason| {
            (
                DownloadStatus::Failed,
                Some(reason),
                DownloadStepOutcome::FatalFailure { reason },
            )
        };
        let (next_status, reason, outcome) = match err {
            TransferError::Cancelled => (DownloadStatus::Queued, None, DownloadStepOutcome::Paused),
            TransferError::Retryable { .. } => (
                DownloadStatus::Queued,
                None,
                DownloadStepOutcome::RetryableFailure,
            ),
            TransferError::InsufficientStorage => fatal(DownloadFailureReason::InsufficientStorage),
            TransferError::Auth { .. } => fatal(DownloadFailureReason::Auth),
            TransferError::NotFound { .. }
            | TransferError::ServerError { .. }
            | TransferError::Storage { .. } => fatal(DownloadFailureReason::ServerError),
        };
        if !self.store.update_download_status(
            download_id,
            DownloadStatus::Downloading,
            next_status,
            reason,
        )? && let Some(external) = self.reconcile_external_status(download_id)?
        {
            return Ok(external);
        }
        Ok(outcome)
    }

    pub(crate) fn set_paused(
        &self,
        download_id: Option<&str>,
        paused: bool,
    ) -> Result<(), ButterfinError> {
        let Some(raw_id) = download_id else {
            let Some(session) = self.store.session()? else {
                return Ok(());
            };
            self.store
                .set_account_downloads_paused(&session.account_id, paused)?;
            if paused {
                self.interrupt_account_active(&session.account_id)?;
            }
            return Ok(());
        };
        let download_id = require_non_empty_id(raw_id, "download ID")?;
        if paused {
            if self.store.update_download_status(
                download_id,
                DownloadStatus::Queued,
                DownloadStatus::Paused,
                None,
            )? || self.store.update_download_status(
                download_id,
                DownloadStatus::Downloading,
                DownloadStatus::Paused,
                None,
            )? {
                self.interrupt_active(download_id)?;
            }
        } else if !self.store.update_download_status(
            download_id,
            DownloadStatus::Paused,
            DownloadStatus::Queued,
            None,
        )? {
            self.store.update_download_status(
                download_id,
                DownloadStatus::Failed,
                DownloadStatus::Queued,
                None,
            )?;
        }
        Ok(())
    }

    pub(crate) fn reorder_queue(
        &self,
        ordered_download_ids: &[String],
    ) -> Result<(), ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(());
        };
        let trimmed: Vec<String> = ordered_download_ids
            .iter()
            .map(|id| id.trim())
            .filter(|id| !id.is_empty())
            .map(str::to_owned)
            .collect();
        self.store.reorder_downloads(&session.account_id, &trimmed)
    }

    pub(crate) fn delete(&self, scope: DownloadDeleteScope) -> Result<(), ButterfinError> {
        let deleted_ids = match scope {
            DownloadDeleteScope::Item { download_id } => {
                let id = require_non_empty_id(&download_id, "download ID")?;
                self.store.delete_downloads(DownloadDeleteQuery::Item(id))?
            }
            DownloadDeleteScope::Series {
                series_id,
                completed_only,
            } => {
                let session = self.store.require_session()?;
                let series_id = ItemId::parse(series_id)?;
                self.store.delete_downloads(DownloadDeleteQuery::Series {
                    account_id: &session.account_id,
                    series_id: series_id.as_str(),
                    completed_only,
                })?
            }
            DownloadDeleteScope::All => {
                let Some(session) = self.store.session()? else {
                    return Ok(());
                };
                self.store
                    .delete_downloads(DownloadDeleteQuery::Account(&session.account_id))?
            }
        };
        self.remove_dirs(&deleted_ids);
        Ok(())
    }

    pub(crate) fn interrupt_and_collect_account_dirs(
        &self,
        account_id: &str,
    ) -> Result<Vec<String>, ButterfinError> {
        let dirs = self.store.download_ids_for_account(account_id)?;
        drop(self.interrupt_dirs_for_deletion(&dirs)?);
        Ok(dirs)
    }

    pub(crate) fn interrupt_and_collect_server_dirs(
        &self,
        server_id: &str,
    ) -> Result<Vec<String>, ButterfinError> {
        let dirs = self.store.download_ids_for_server(server_id)?;
        drop(self.interrupt_dirs_for_deletion(&dirs)?);
        Ok(dirs)
    }

    pub(crate) fn remove_dirs(&self, download_ids: &[String]) {
        if download_ids.is_empty() {
            return;
        }
        let immediate: Vec<&str> = self
            .interrupt_dirs_for_deletion(download_ids)
            .unwrap_or_else(|_| download_ids.iter().map(String::as_str).collect());
        for download_id in immediate {
            remove_download_dir_at(self.downloads_root.as_deref(), download_id);
        }
    }

    pub(crate) fn reconcile(&self) -> Result<(), ButterfinError> {
        {
            let active = self.lock_active()?;
            let active_ids: Vec<String> = active.keys().cloned().collect();
            self.store.reset_stale_downloading_to_queued(&active_ids)?;
        }
        let Some(root) = self.downloads_root.as_deref().filter(|r| r.exists()) else {
            return Ok(());
        };
        let known_dirs: HashSet<String> = self.store.all_download_ids()?.into_iter().collect();
        if let Ok(entries) = fs::read_dir(root) {
            for entry in entries.flatten() {
                let file_name = entry.file_name();
                let name = file_name.to_string_lossy();
                if name == ".nomedia"
                    || known_dirs.contains(name.as_ref())
                    || self.lock_active()?.contains_key(name.as_ref())
                    || self.store.download_by_id(name.as_ref())?.is_some()
                {
                    continue;
                }
                let path = entry.path();
                if path.is_dir() {
                    remove_dir_best_effort(&path);
                } else {
                    remove_file_best_effort(&path);
                }
            }
        }
        for row in self.store.completed_reconcile_rows()? {
            let media_ok = row
                .media_rel_path
                .as_deref()
                .is_some_and(|rel| root.join(&row.download_id).join(rel).is_file());
            if !media_ok {
                self.store.update_download_status(
                    &row.download_id,
                    DownloadStatus::Completed,
                    DownloadStatus::Failed,
                    Some(DownloadFailureReason::MissingFiles),
                )?;
            } else if row.has_poster && !root.join(&row.download_id).join(POSTER_FILENAME).is_file()
            {
                self.store.clear_download_poster(&row.download_id)?;
            }
        }
        Ok(())
    }

    pub(crate) fn sync_playback_state(
        &self,
        account_id: &str,
        item_id: &str,
        position_ms: u64,
        is_stop: bool,
        is_offline: bool,
        duration_ms_override: Option<u64>,
    ) -> Result<PlaybackReportOutcome, ButterfinError> {
        let item_id = ItemId::parse(item_id)?;
        let existing = self.store.download_for_item(account_id, item_id.as_str())?;
        let duration_ms =
            duration_ms_override.or_else(|| existing.as_ref().and_then(|r| r.snapshot.duration_ms));
        let reached_played = is_stop && is_played_position(position_ms, duration_ms);
        let next_is_played = existing.as_ref().is_some_and(|row| row.is_played) || reached_played;
        let effective_position_ms = if reached_played { 0 } else { position_ms };

        if is_offline {
            if is_stop || position_ms > 0 {
                self.store.record_offline_playback(&PendingPlaybackReport {
                    account_id: account_id.to_string(),
                    item_id: item_id.as_str().to_string(),
                    position_ms: effective_position_ms,
                    is_played: reached_played,
                    recorded_at_ms: unix_timestamp_millis(),
                    revision: 0,
                })?;
            }
        } else {
            self.store.update_download_playback_state(
                account_id,
                item_id.as_str(),
                effective_position_ms,
                next_is_played,
                true,
            )?;
        }

        let mut auto_deleted_download = false;
        if reached_played
            && self.store.settings()?.delete_download_after_watching
            && let Some(download) = existing.filter(|d| d.status == DownloadStatus::Completed)
        {
            self.delete(DownloadDeleteScope::Item {
                download_id: download.download_id,
            })?;
            auto_deleted_download = true;
        }
        Ok(PlaybackReportOutcome {
            auto_deleted_download,
            needs_offline_sync: is_offline && is_stop,
        })
    }

    fn delete_report(&self, report: &PendingPlaybackReport) -> Result<(), ButterfinError> {
        self.store.delete_pending_playback_report(
            &report.account_id,
            &report.item_id,
            Some(report.revision),
        )
    }

    fn handle_sync_error(
        &self,
        report: &PendingPlaybackReport,
        err: ButterfinError,
        count_not_found: bool,
        synced_count: &mut u32,
        has_retryable_failures: &mut bool,
    ) -> Result<bool, ButterfinError> {
        match classify_sync_error(&err) {
            SyncErrorKind::NotFound => {
                self.delete_report(report)?;
                if count_not_found {
                    *synced_count = synced_count.saturating_add(1);
                }
                Ok(false)
            }
            SyncErrorKind::PoisonClientError => {
                self.delete_report(report)?;
                Ok(false)
            }
            SyncErrorKind::RetryableAccount => {
                *has_retryable_failures = true;
                Ok(true)
            }
            SyncErrorKind::RetryableItem => {
                *has_retryable_failures = true;
                Ok(false)
            }
            SyncErrorKind::Fatal => Err(err),
        }
    }

    pub(crate) async fn flush_pending_playback_reports(
        &self,
    ) -> Result<OfflineSyncOutcome, ButterfinError> {
        let _sync_guard = self.sync_lock.lock().await;
        let reports = self.store.pending_playback_reports()?;
        if reports.is_empty() {
            return Ok(OfflineSyncOutcome {
                synced_count: 0,
                has_retryable_failures: false,
            });
        }

        let mut by_account: BTreeMap<String, Vec<PendingPlaybackReport>> = BTreeMap::new();
        for report in reports {
            by_account
                .entry(report.account_id.clone())
                .or_default()
                .push(report);
        }

        let (mut synced_count, mut has_retryable_failures) = (0_u32, false);

        'accounts: for (account_id, account_reports) in by_account {
            let Some(mut active_session) = self.store.account_session(&account_id)? else {
                for report in &account_reports {
                    self.delete_report(report)?;
                }
                continue;
            };

            for chunk in account_reports.chunks(SYNC_USER_DATA_BATCH_SIZE) {
                let item_ids: Vec<String> = chunk.iter().map(|r| r.item_id.clone()).collect();
                let mut server_map = HashMap::new();
                let mut ready: Vec<&PendingPlaybackReport> = Vec::with_capacity(chunk.len());
                match self.fetch_items_user_data(&active_session, &item_ids).await {
                    Ok((map, used)) => {
                        active_session = used;
                        server_map = map;
                        ready.extend(chunk.iter());
                    }
                    Err(err) => match classify_sync_error(&err) {
                        SyncErrorKind::RetryableAccount | SyncErrorKind::RetryableItem => {
                            has_retryable_failures = true;
                            continue 'accounts;
                        }
                        SyncErrorKind::NotFound => {
                            for r in chunk {
                                self.delete_report(r)?;
                            }
                            continue;
                        }
                        SyncErrorKind::PoisonClientError if chunk.len() == 1 => {
                            self.delete_report(&chunk[0])?;
                            continue;
                        }
                        SyncErrorKind::PoisonClientError => {
                            for report in chunk {
                                match self
                                    .fetch_items_user_data(
                                        &active_session,
                                        std::slice::from_ref(&report.item_id),
                                    )
                                    .await
                                {
                                    Ok((single, used)) => {
                                        active_session = used;
                                        server_map.extend(single);
                                        ready.push(report);
                                    }
                                    Err(e) => {
                                        if self.handle_sync_error(
                                            report,
                                            e,
                                            false,
                                            &mut synced_count,
                                            &mut has_retryable_failures,
                                        )? {
                                            continue 'accounts;
                                        }
                                    }
                                }
                            }
                        }
                        SyncErrorKind::Fatal => return Err(err),
                    },
                }

                for report in ready {
                    let Some(server_state) = server_map.get(&report.item_id).copied() else {
                        self.delete_report(report)?;
                        continue;
                    };
                    match resolve_sync_action(report, server_state) {
                        SyncAction::KeepServerState => {
                            if self.store.apply_server_playback_state_if_unchanged(
                                &report.account_id,
                                &report.item_id,
                                report.revision,
                                server_state.playback_position_ms,
                                server_state.played,
                            )? {
                                synced_count = synced_count.saturating_add(1);
                            }
                        }
                        action @ (SyncAction::MarkPlayed
                        | SyncAction::UpdateResumePosition { .. }) => {
                            let Ok(parsed_id) = ItemId::parse(report.item_id.clone()) else {
                                self.delete_report(report)?;
                                continue;
                            };
                            let (server, identity, pid) =
                                (self.media_server.as_ref(), &self.identity, &parsed_id);
                            let res = self
                                .with_failover(active_session.clone(), |active| async move {
                                    match action {
                                        SyncAction::MarkPlayed => {
                                            server.set_played(&active, identity, pid, true).await
                                        }
                                        SyncAction::UpdateResumePosition { position_ms } => {
                                            server
                                                .update_item_resume_position(
                                                    &active,
                                                    identity,
                                                    pid,
                                                    position_ms,
                                                )
                                                .await
                                        }
                                        SyncAction::KeepServerState => Ok(()),
                                    }
                                })
                                .await;
                            match res {
                                Ok(((), used)) => {
                                    active_session = used;
                                    self.delete_report(report)?;
                                    synced_count = synced_count.saturating_add(1);
                                }
                                Err(e) => {
                                    if self.handle_sync_error(
                                        report,
                                        e,
                                        true,
                                        &mut synced_count,
                                        &mut has_retryable_failures,
                                    )? {
                                        continue 'accounts;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Ok(OfflineSyncOutcome {
            synced_count,
            has_retryable_failures,
        })
    }

    async fn with_failover<T, F, Fut>(
        &self,
        session: ActiveSession,
        operation: F,
    ) -> Result<(T, ActiveSession), ButterfinError>
    where
        F: FnMut(ActiveSession) -> Fut,
        Fut: Future<Output = Result<T, ButterfinError>>,
    {
        execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            LOCAL_PROBE_TIMEOUT,
            operation,
        )
        .await
    }

    async fn fetch_items_user_data(
        &self,
        session: &ActiveSession,
        item_ids: &[String],
    ) -> Result<(HashMap<String, ServerItemUserData>, ActiveSession), ButterfinError> {
        let (server, identity) = (self.media_server.as_ref(), &self.identity);
        self.with_failover(session.clone(), |active| async move {
            server.items_user_data(&active, identity, item_ids).await
        })
        .await
    }

    async fn fetch_download_plan(
        &self,
        session: ActiveSession,
        request: &DownloadPlanRequest,
    ) -> Result<(ServerDownloadPlan, ActiveSession), ButterfinError> {
        let (server, identity, widths) = (
            self.media_server.as_ref(),
            &self.identity,
            self.profile.image_widths(),
        );
        self.with_failover(session, |active| async move {
            server
                .download_plan(&active, identity, request, widths)
                .await
        })
        .await
    }

    async fn fetch_series_candidates(
        &self,
        session: ActiveSession,
        series_id: &ItemId,
        season_id: Option<&ItemId>,
        audio_codecs: &AudioCodecPreference,
        video_codecs: &VideoCodecPreference,
    ) -> Result<(Vec<SeriesDownloadCandidate>, ActiveSession), ButterfinError> {
        let (server, identity, hdr) = (self.media_server.as_ref(), &self.identity, self.hdr);
        self.with_failover(session, |active| async move {
            server
                .series_download_candidates(
                    &active,
                    identity,
                    series_id,
                    season_id,
                    hdr,
                    audio_codecs,
                    video_codecs,
                )
                .await
        })
        .await
    }

    fn require_downloads_root(&self) -> Result<&Path, ButterfinError> {
        self.downloads_root
            .as_deref()
            .ok_or_else(|| ButterfinError::Storage {
                reason: "downloads directory is not configured".into(),
            })
    }

    fn to_download_item(
        &self,
        row: DownloadSummaryRow,
        live_progress: Option<ActiveDownloadProgress>,
    ) -> DownloadItem {
        let (bytes_downloaded, estimated_total_bytes, completed_segments, total_segments) =
            if row.status == DownloadStatus::Downloading
                && let Some(live) = live_progress
            {
                (
                    live.bytes_downloaded,
                    live.estimated_total_bytes.or(row.estimated_total_bytes),
                    live.completed_segments,
                    live.total_segments,
                )
            } else {
                (row.bytes_downloaded, row.estimated_total_bytes, 0, None)
            };
        let progress_fraction = match row.status {
            DownloadStatus::Completed => 1.0,
            DownloadStatus::Queued
            | DownloadStatus::Downloading
            | DownloadStatus::Paused
            | DownloadStatus::Failed => {
                if row.quality.is_transcoded() {
                    total_segments.filter(|&t| t > 0).map_or(0.0, |t| {
                        (completed_segments as f32 / t as f32).clamp(0.0, 0.999)
                    })
                } else {
                    estimated_total_bytes.filter(|&t| t > 0).map_or(0.0, |t| {
                        (bytes_downloaded as f64 / t as f64).clamp(0.0, 0.999) as f32
                    })
                }
            }
        };
        let poster_path = row
            .has_poster
            .then_some(self.downloads_root.as_deref())
            .flatten()
            .map(|root| path_to_file_uri(&root.join(&row.download_id).join(POSTER_FILENAME)));

        DownloadItem {
            download_id: row.download_id,
            item_id: row.item_id,
            media_kind: row.media_kind,
            title: row.title,
            subtitle: row.subtitle,
            series_id: row.series_id,
            series_name: row.series_name,
            season_number: row.season_number,
            episode_number: row.episode_number,
            quality: row.quality,
            status: row.status,
            failure_reason: row.failure_reason,
            progress_fraction,
            bytes_downloaded,
            estimated_total_bytes,
            poster_path,
            resume_position_ms: row.resume_position_ms,
        }
    }

    fn lock_active(
        &self,
    ) -> Result<MutexGuard<'_, HashMap<String, ActiveTransferEntry>>, ButterfinError> {
        self.active_transfers
            .lock()
            .map_err(|_| ButterfinError::Storage {
                reason: "active transfers lock poisoned".into(),
            })
    }
}

fn file_len_or_zero(path: &Path) -> u64 {
    fs::metadata(path).map(|m| m.len()).unwrap_or(0)
}

fn is_played_position(position_ms: u64, duration_ms: Option<u64>) -> bool {
    duration_ms.filter(|&dur| dur > 0).is_some_and(|dur| {
        u128::from(position_ms).saturating_mul(10) >= u128::from(dur).saturating_mul(9)
    })
}

fn opt_auth_for_url<'a>(
    target_url: &str,
    server_url: &ServerUrl,
    auth_header: &'a str,
) -> Option<&'a str> {
    let target = reqwest::Url::parse(target_url).ok()?;
    let server = reqwest::Url::parse(server_url.as_str()).ok()?;
    (target.origin() == server.origin() && !auth_header.trim().is_empty()).then_some(auth_header)
}

fn auth_header_for_url<'a>(
    target_url: &str,
    server_url: &ServerUrl,
    auth_header: &'a str,
) -> &'a str {
    opt_auth_for_url(target_url, server_url, auth_header).unwrap_or("")
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SyncAction {
    KeepServerState,
    MarkPlayed,
    UpdateResumePosition { position_ms: u64 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum SyncErrorKind {
    RetryableAccount,
    RetryableItem,
    NotFound,
    PoisonClientError,
    Fatal,
}

fn classify_sync_error(err: &ButterfinError) -> SyncErrorKind {
    match err {
        ButterfinError::Auth { .. }
        | ButterfinError::PermissionDenied { .. }
        | ButterfinError::Network { .. }
        | ButterfinError::Decode { .. } => SyncErrorKind::RetryableAccount,
        ButterfinError::Http { status, .. } => match *status {
            404 => SyncErrorKind::NotFound,
            401 | 403 | 408 | 429 => SyncErrorKind::RetryableAccount,
            500.. => SyncErrorKind::RetryableItem,
            400..=499 => SyncErrorKind::PoisonClientError,
            0..=399 => SyncErrorKind::Fatal,
        },
        ButterfinError::InvalidUrl { .. }
        | ButterfinError::InvalidInput { .. }
        | ButterfinError::NotSignedIn
        | ButterfinError::Storage { .. }
        | ButterfinError::ServerMismatch { .. } => SyncErrorKind::Fatal,
    }
}

fn plan_error_to_transfer_error(err: ButterfinError) -> TransferError {
    match err {
        ButterfinError::Auth { reason } | ButterfinError::PermissionDenied { reason } => {
            TransferError::Auth { reason }
        }
        ButterfinError::NotSignedIn => TransferError::Auth {
            reason: "not signed in".into(),
        },
        ButterfinError::Network { reason } => TransferError::Retryable { reason },
        ButterfinError::Http { status, reason }
            if status >= 500 || status == 408 || status == 429 =>
        {
            TransferError::Retryable { reason }
        }
        ButterfinError::Http {
            status: 404,
            reason,
        } => TransferError::NotFound { reason },
        ButterfinError::Http { reason, .. }
        | ButterfinError::Decode { reason }
        | ButterfinError::InvalidUrl { reason }
        | ButterfinError::InvalidInput { reason } => TransferError::ServerError { reason },
        ButterfinError::ServerMismatch {
            actual_server_name, ..
        } => TransferError::ServerError {
            reason: format!("server identity mismatch: {actual_server_name}"),
        },
        ButterfinError::Storage { reason } => TransferError::Storage { reason },
    }
}

fn resolve_sync_action(report: &PendingPlaybackReport, server: ServerItemUserData) -> SyncAction {
    let server_is_newer = server
        .last_played_epoch_ms
        .is_some_and(|server_ts| server_ts > report.recorded_at_ms);
    if report.is_played {
        if server.played {
            SyncAction::KeepServerState
        } else {
            SyncAction::MarkPlayed
        }
    } else if server_is_newer
        || (server.played && (server.last_played_epoch_ms.is_none() || report.position_ms == 0))
        || report.position_ms == server.playback_position_ms
    {
        SyncAction::KeepServerState
    } else {
        SyncAction::UpdateResumePosition {
            position_ms: report.position_ms,
        }
    }
}

fn dir_file_bytes(dir: &Path) -> u64 {
    fs::read_dir(dir)
        .ok()
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|entry| entry.metadata().ok())
        .filter(fs::Metadata::is_file)
        .fold(0_u64, |acc, meta| acc.saturating_add(meta.len()))
}

fn sort_series_candidates(candidates: &mut [SeriesDownloadCandidate]) {
    fn key(c: &SeriesDownloadCandidate) -> (u32, u32, &str) {
        (
            c.season_number.unwrap_or(u32::MAX),
            c.episode_number.unwrap_or(u32::MAX),
            c.item_id.as_str(),
        )
    }
    candidates.sort_by(|a, b| key(a).cmp(&key(b)));
}

fn aggregate_series_quality_options(
    candidates: &[SeriesDownloadCandidate],
) -> Vec<DownloadQualityOption> {
    let original_warning = candidates
        .iter()
        .find_map(|c| c.original_compatibility_warning);
    DownloadQuality::ALL
        .into_iter()
        .filter(|&q| {
            q == DownloadQuality::Original
                || candidates.iter().any(|ep| {
                    transcoded_preset_useful(
                        q,
                        ep.source_size_bytes,
                        ep.source_bitrate_bps,
                        ep.duration_ms,
                        ep.original_compatibility_warning.is_some(),
                    )
                })
        })
        .map(|quality| {
            let (mut total, mut any, mut exact) =
                (0_u64, false, quality == DownloadQuality::Original);
            for ep in candidates {
                let (bytes, ep_exact) = estimate_download_bytes(
                    quality,
                    ep.source_size_bytes,
                    ep.source_bitrate_bps,
                    ep.duration_ms,
                );
                if let Some(b) = bytes {
                    total = total.saturating_add(b);
                    any = true;
                } else {
                    exact = false;
                }
                exact &= ep_exact;
            }
            DownloadQualityOption {
                quality,
                estimated_bytes: any.then_some(total),
                is_exact_size: any && exact,
                compatibility_warning: (quality == DownloadQuality::Original)
                    .then_some(original_warning)
                    .flatten(),
            }
        })
        .collect()
}

fn queued_base(
    account_id: &str,
    quality: DownloadQuality,
    estimated_total_bytes: Option<u64>,
    now_ms: i64,
) -> StoredDownload {
    StoredDownload {
        download_id: Uuid::new_v4().to_string(),
        account_id: account_id.to_string(),
        item_id: String::new(),
        media_source_id: String::new(),
        media_kind: MediaKind::Episode,
        series_id: None,
        series_name: None,
        season_id: None,
        season_number: None,
        episode_number: None,
        title: String::new(),
        quality,
        audio_stream_index: None,
        burn_in_subtitle_index: None,
        status: DownloadStatus::Queued,
        failure_reason: None,
        bytes_downloaded: 0,
        estimated_total_bytes,
        etag: None,
        media_rel_path: None,
        has_poster: false,
        snapshot: OfflineItemSnapshot::default(),
        resume_position_ms: 0,
        is_played: false,
        created_at_ms: now_ms,
        updated_at_ms: now_ms,
    }
}

fn normalize_optional_id(raw: Option<String>) -> Option<String> {
    raw.as_deref()
        .map(str::trim)
        .filter(|id| !id.is_empty())
        .map(str::to_owned)
}

fn parse_optional_item_id(raw: Option<String>) -> Result<Option<ItemId>, ButterfinError> {
    normalize_optional_id(raw).map(ItemId::parse).transpose()
}

fn require_non_empty_id<'a>(raw: &'a str, label: &str) -> Result<&'a str, ButterfinError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err(ButterfinError::InvalidInput {
            reason: format!("{label} cannot be empty"),
        });
    }
    Ok(trimmed)
}

fn remove_download_dir_at(downloads_root: Option<&Path>, download_id: &str) {
    let Some(root) = downloads_root else {
        return;
    };
    if download_id.is_empty()
        || download_id.contains('/')
        || download_id.contains('\\')
        || matches!(download_id, "." | "..")
    {
        return;
    }
    let target = root.join(download_id);
    if target.exists() {
        remove_dir_best_effort(&target);
    }
}

fn remove_dir_best_effort(path: &Path) {
    match fs::remove_dir_all(path) {
        Ok(()) | Err(_) => {}
    }
}

fn remove_file_best_effort(path: &Path) {
    match fs::remove_file(path) {
        Ok(()) | Err(_) => {}
    }
}

struct ActiveTransferGuard<'a> {
    transfers: &'a Mutex<HashMap<String, ActiveTransferEntry>>,
    downloads_root: Option<&'a Path>,
    download_id: String,
}

impl Drop for ActiveTransferGuard<'_> {
    fn drop(&mut self) {
        let should_delete = self
            .transfers
            .lock()
            .ok()
            .and_then(|mut active| active.remove(&self.download_id))
            .is_some_and(|entry| entry.delete_dir_on_exit);
        if should_delete {
            remove_download_dir_at(self.downloads_root, &self.download_id);
        }
    }
}

fn hls_init_filename(segment_index: u32) -> String {
    format!("init_{segment_index:05}.mp4")
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct HlsSegment {
    duration_raw: String,
    uri: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct HlsMediaPlaylist {
    version: u32,
    target_duration: u32,
    init_maps: BTreeMap<u32, String>,
    discontinuity_segments: HashSet<u32>,
    segments: Vec<HlsSegment>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
enum ParsedHlsPlaylist {
    Master { variant_url: String },
    Media(HlsMediaPlaylist),
}

fn parse_hls_playlist(base_url: &str, content: &str) -> Result<ParsedHlsPlaylist, TransferError> {
    let (mut version, mut target_duration) = (3_u32, 6_u32);
    let mut init_maps = BTreeMap::new();
    let mut discontinuity_segments = HashSet::new();
    let mut segments = Vec::new();
    let mut pending_variant_bw: Option<u64> = None;
    let mut best_variant: Option<(u64, String)> = None;
    let mut pending_init_map: Option<String> = None;
    let mut pending_duration: Option<String> = None;
    let mut pending_discontinuity = false;
    let err = |reason: &str| TransferError::ServerError {
        reason: reason.into(),
    };

    for line in content.lines().map(str::trim).filter(|l| !l.is_empty()) {
        if line.starts_with("#EXT-X-BYTERANGE:") || line == "#EXT-X-BYTERANGE" {
            return Err(err("HLS byte-range playlists are not supported"));
        }
        if let Some(rest) = line.strip_prefix("#EXT-X-KEY:") {
            if !extract_hls_attribute(rest, "METHOD")
                .is_some_and(|m| m.eq_ignore_ascii_case("NONE"))
            {
                return Err(err("encrypted HLS playlists are not supported"));
            }
        } else if let Some(rest) = line.strip_prefix("#EXT-X-MEDIA:") {
            if extract_hls_attribute(rest, "TYPE").is_some_and(|t| t.eq_ignore_ascii_case("AUDIO"))
                && extract_hls_attribute(rest, "URI").is_some()
            {
                return Err(err("separate HLS audio renditions are not supported"));
            }
        } else if let Some(rest) = line.strip_prefix("#EXT-X-VERSION:") {
            if let Ok(parsed) = rest.trim().parse::<u32>() {
                version = parsed;
            }
        } else if let Some(rest) = line.strip_prefix("#EXT-X-TARGETDURATION:") {
            if let Ok(parsed) = rest.trim().parse::<u32>() {
                target_duration = parsed.max(1);
            }
        } else if let Some(rest) = line.strip_prefix("#EXT-X-MAP:") {
            if extract_hls_attribute(rest, "BYTERANGE").is_some() {
                return Err(err("HLS byte-range init maps are not supported"));
            }
            let raw_uri = extract_hls_attribute(rest, "URI")
                .ok_or_else(|| err("HLS #EXT-X-MAP missing URI"))?;
            pending_init_map = Some(resolve_hls_uri(base_url, raw_uri)?);
        } else if line == "#EXT-X-DISCONTINUITY" {
            pending_discontinuity = true;
        } else if let Some(rest) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            pending_variant_bw = Some(
                extract_hls_attribute(rest, "BANDWIDTH")
                    .and_then(|v| v.parse::<u64>().ok())
                    .unwrap_or(0),
            );
        } else if let Some(rest) = line.strip_prefix("#EXTINF:") {
            pending_duration = Some(
                rest.split(',')
                    .next()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("6.0")
                    .to_string(),
            );
        } else if !line.starts_with('#') {
            if let Some(bw) = pending_variant_bw.take() {
                let uri = resolve_hls_uri(base_url, line)?;
                if best_variant.as_ref().is_none_or(|(best, _)| bw > *best) {
                    best_variant = Some((bw, uri));
                }
            } else if let Some(duration_raw) = pending_duration.take() {
                let seg_idx = u32::try_from(segments.len()).unwrap_or(u32::MAX);
                if pending_discontinuity {
                    pending_discontinuity = false;
                    if seg_idx > 0 {
                        discontinuity_segments.insert(seg_idx);
                    }
                }
                if let Some(map_uri) = pending_init_map.take() {
                    init_maps.insert(seg_idx, map_uri);
                }
                segments.push(HlsSegment {
                    duration_raw,
                    uri: resolve_hls_uri(base_url, line)?,
                });
            }
        }
    }

    if let Some((_, variant_url)) = best_variant {
        return Ok(ParsedHlsPlaylist::Master { variant_url });
    }
    if segments.is_empty() {
        return Err(err("HLS playlist contained no variants or segments"));
    }
    Ok(ParsedHlsPlaylist::Media(HlsMediaPlaylist {
        version,
        target_duration,
        init_maps,
        discontinuity_segments,
        segments,
    }))
}

fn render_local_hls_playlist(playlist: &HlsMediaPlaylist, seg_ext: &str) -> String {
    let mut out = format!(
        "#EXTM3U\n#EXT-X-VERSION:{}\n#EXT-X-TARGETDURATION:{}\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-PLAYLIST-TYPE:VOD\n",
        playlist.version, playlist.target_duration
    );
    let mut active_map: Option<String> = None;
    for (idx, segment) in playlist.segments.iter().enumerate() {
        let seg_idx = u32::try_from(idx).unwrap_or(u32::MAX);
        let is_disc = seg_idx > 0 && playlist.discontinuity_segments.contains(&seg_idx);
        if is_disc {
            out.push_str("#EXT-X-DISCONTINUITY\n");
        }
        if playlist.init_maps.contains_key(&seg_idx) {
            let name = hls_init_filename(seg_idx);
            out.push_str(&format!("#EXT-X-MAP:URI=\"{name}\"\n"));
            active_map = Some(name);
        } else if is_disc && let Some(ref name) = active_map {
            out.push_str(&format!("#EXT-X-MAP:URI=\"{name}\"\n"));
        }
        out.push_str(&format!(
            "#EXTINF:{},\n{idx:05}.{seg_ext}\n",
            segment.duration_raw
        ));
    }
    out.push_str("#EXT-X-ENDLIST\n");
    out
}

fn resolve_hls_uri(base_url: &str, uri: &str) -> Result<String, TransferError> {
    let trimmed = uri.trim();
    if trimmed.is_empty() {
        return Err(TransferError::ServerError {
            reason: "HLS playlist contained an empty URI".into(),
        });
    }
    let parsed = reqwest::Url::parse(base_url)
        .and_then(|base| base.join(trimmed))
        .map_err(|err| TransferError::ServerError {
            reason: format!("invalid HLS URI '{trimmed}': {err}"),
        })?;
    if !matches!(parsed.scheme(), "http" | "https") {
        return Err(TransferError::ServerError {
            reason: format!("unsupported HLS URI scheme '{}'", parsed.scheme()),
        });
    }
    Ok(String::from(parsed))
}

fn extract_hls_attribute<'a>(raw: &'a str, key: &str) -> Option<&'a str> {
    let mut rest = raw.trim();
    while !rest.is_empty() {
        let eq = rest.find('=')?;
        let attr_name = rest[..eq].trim();
        let after_eq = rest[eq + 1..].trim_start();
        let (value, next) = if let Some(quoted) = after_eq.strip_prefix('"') {
            let end = quoted.find('"')?;
            let tail = quoted[end + 1..].trim_start();
            (&quoted[..end], tail.strip_prefix(',').unwrap_or(tail))
        } else if let Some(comma) = after_eq.find(',') {
            (after_eq[..comma].trim(), &after_eq[comma + 1..])
        } else {
            (after_eq.trim(), "")
        };
        if attr_name.eq_ignore_ascii_case(key) {
            let trimmed = value.trim();
            return (!trimmed.is_empty()).then_some(trimmed);
        }
        rest = next.trim_start();
    }
    None
}

fn ensure_downloads_root_and_dir(root: &Path, relative_dir: &str) -> Result<(), TransferError> {
    fs::create_dir_all(root).map_err(TransferError::from_io)?;
    let nomedia = root.join(".nomedia");
    if !nomedia.exists() {
        fs::write(&nomedia, b"").map_err(TransferError::from_io)?;
    }
    fs::create_dir_all(root.join(relative_dir)).map_err(TransferError::from_io)
}

fn write_file_atomic(final_path: &Path, bytes: &[u8]) -> Result<(), TransferError> {
    let mut part_os = final_path.as_os_str().to_os_string();
    part_os.push(".part");
    let part_path = PathBuf::from(part_os);
    let write_res = OpenOptions::new()
        .create(true)
        .write(true)
        .truncate(true)
        .open(&part_path)
        .and_then(|mut file| {
            file.write_all(bytes)?;
            file.sync_all()
        });
    if let Err(err) = write_res {
        remove_file_best_effort(&part_path);
        return Err(TransferError::from_io(err));
    }
    fs::rename(&part_path, final_path).map_err(|e| {
        remove_file_best_effort(&part_path);
        TransferError::from_io(e)
    })
}

fn sanitize_container_extension(container: Option<&str>) -> String {
    let candidate = container
        .map(str::trim)
        .unwrap_or("")
        .split(',')
        .next()
        .unwrap_or("")
        .trim_start_matches('.')
        .to_ascii_lowercase();
    if !candidate.is_empty()
        && candidate.len() <= 8
        && candidate.bytes().all(|b| b.is_ascii_alphanumeric())
    {
        candidate
    } else {
        "mkv".into()
    }
}

fn estimate_hls_total_bytes(
    bytes_downloaded: u64,
    completed_segments: u32,
    total_segments: u32,
    fallback_estimate: Option<u64>,
) -> Option<u64> {
    if completed_segments >= 3 && total_segments > 0 && bytes_downloaded > 0 {
        let est = u128::from(bytes_downloaded).saturating_mul(u128::from(total_segments))
            / u128::from(completed_segments);
        Some(u64::try_from(est).unwrap_or(u64::MAX).max(bytes_downloaded))
    } else {
        fallback_estimate
    }
}

#[cfg(test)]
mod tests {
    use std::io::Read;
    use std::net::{TcpListener, TcpStream};
    use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};

    use serde_json::{Value, json};

    use super::*;
    use crate::application::{CatalogService, PlaybackService, SettingsService};
    use crate::domain::presentation::DEFAULT_DOWNLOAD_MIN_FREE_BYTES;
    use crate::domain::{
        AudioCodec, CardClickAction, DownloadCompatibilityWarning, HomeLayoutPreferences,
        HomeSectionConfig, HomeSectionId, LibraryKind, PlaybackEvent, PlaybackMode,
        PlaybackOptions, PlaybackPlan, PlaybackPreference, RailKind, SeriesSubtitlePreference,
        ServerEndpoints, SubtitleSelection, VideoCodec,
    };
    use crate::jellyfin::JellyfinServer;
    use crate::sqlite::SqliteStore;

    struct Req {
        method: String,
        path: String,
        headers: HashMap<String, String>,
        body: Vec<u8>,
    }

    struct Resp {
        status: u16,
        headers: Vec<(String, String)>,
        body: Vec<u8>,
        truncate_at: Option<usize>,
    }

    impl Resp {
        fn json(v: Value) -> Self {
            Self::bytes(v.to_string().into_bytes(), "application/json")
        }
        fn bytes(body: Vec<u8>, ct: &str) -> Self {
            Self {
                status: 200,
                headers: vec![("Content-Type".into(), ct.into())],
                body,
                truncate_at: None,
            }
        }
        fn empty(status: u16) -> Self {
            Self {
                status,
                headers: Vec::new(),
                body: Vec::new(),
                truncate_at: None,
            }
        }
    }

    struct MockServer {
        base_url: String,
        stop: Arc<AtomicBool>,
        addr: std::net::SocketAddr,
        handle: Option<std::thread::JoinHandle<()>>,
    }

    impl MockServer {
        fn start<F: Fn(Req) -> Resp + Send + Sync + 'static>(handler: F) -> Self {
            let listener = TcpListener::bind("127.0.0.1:0").unwrap();
            let addr = listener.local_addr().unwrap();
            let stop = Arc::new(AtomicBool::new(false));
            let (stop_flag, handler) = (Arc::clone(&stop), Arc::new(handler));
            let handle = std::thread::spawn(move || {
                while !stop_flag.load(Ordering::SeqCst) {
                    let Ok((mut stream, _)) = listener.accept() else {
                        break;
                    };
                    if stop_flag.load(Ordering::SeqCst) {
                        break;
                    }
                    let h = Arc::clone(&handler);
                    std::thread::spawn(move || {
                        let Some(req) = read_req(&mut stream) else {
                            return;
                        };
                        let resp = h(req);
                        let mut head = format!("HTTP/1.1 {} X\r\n", resp.status);
                        let mut has_len = false;
                        for (k, v) in &resp.headers {
                            has_len |= k.eq_ignore_ascii_case("content-length");
                            head.push_str(&format!("{k}: {v}\r\n"));
                        }
                        if !has_len {
                            head.push_str(&format!("Content-Length: {}\r\n", resp.body.len()));
                        }
                        head.push_str("Connection: close\r\n\r\n");
                        if stream.write_all(head.as_bytes()).is_ok() {
                            let body = resp.truncate_at.map_or(resp.body.as_slice(), |n| {
                                &resp.body[..n.min(resp.body.len())]
                            });
                            match stream.write_all(body) {
                                Ok(()) | Err(_) => {}
                            }
                        }
                    });
                }
            });
            Self {
                base_url: format!("http://{addr}"),
                stop,
                addr,
                handle: Some(handle),
            }
        }

        fn stop_now(&mut self) {
            self.stop.store(true, Ordering::SeqCst);
            match TcpStream::connect(self.addr) {
                Ok(_) | Err(_) => {}
            }
            if let Some(h) = self.handle.take() {
                match h.join() {
                    Ok(()) | Err(_) => {}
                }
            }
        }
    }

    impl Drop for MockServer {
        fn drop(&mut self) {
            self.stop_now();
        }
    }

    fn read_req(stream: &mut TcpStream) -> Option<Req> {
        let (mut buf, mut chunk) = (Vec::new(), [0_u8; 2048]);
        let end = loop {
            let n = stream.read(&mut chunk).ok()?;
            if n == 0 {
                return None;
            }
            buf.extend_from_slice(&chunk[..n]);
            if let Some(p) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
                break p;
            }
        };
        let head = String::from_utf8_lossy(&buf[..end]);
        let mut lines = head.split("\r\n");
        let mut parts = lines.next()?.split_whitespace();
        let (method, path) = (parts.next()?.to_string(), parts.next()?.to_string());
        let headers: HashMap<String, String> = lines
            .filter_map(|l| l.split_once(':'))
            .map(|(k, v)| (k.trim().to_ascii_lowercase(), v.trim().to_string()))
            .collect();
        let cl = headers
            .get("content-length")
            .and_then(|v| v.parse().ok())
            .unwrap_or(0);
        let mut body = buf[end + 4..].to_vec();
        while body.len() < cl {
            let n = stream.read(&mut chunk).ok()?;
            if n == 0 {
                break;
            }
            body.extend_from_slice(&chunk[..n]);
        }
        body.truncate(cl);
        Some(Req {
            method,
            path,
            headers,
            body,
        })
    }

    fn make_session(base_url: &str, uid: &str) -> ActiveSession {
        let ep = ServerEndpoints::from_single(ServerUrl::parse(base_url).unwrap());
        ActiveSession {
            account_id: ActiveSession::account_id_for("srv-1", uid),
            server_url: ep.active_url,
            local_url: ep.local_url,
            remote_url: ep.remote_url,
            active_endpoint_kind: ep.active_kind,
            server_name: "Test".into(),
            server_id: "srv-1".into(),
            user_id: uid.into(),
            username: format!("u-{uid}"),
            avatar_url: None,
            access_token: format!("t-{uid}"),
            has_pin: false,
        }
    }

    fn id() -> DeviceIdentity {
        DeviceIdentity {
            device_id: "dev-1".into(),
            device_name: "Phone".into(),
        }
    }
    fn ac() -> AudioCodecPreference {
        AudioCodecPreference::DeviceSupported {
            codecs: vec![AudioCodec::Aac, AudioCodec::Ac3, AudioCodec::Eac3],
        }
    }
    fn vc() -> VideoCodecPreference {
        VideoCodecPreference::DeviceSupported {
            codecs: vec![VideoCodec::H264, VideoCodec::Hevc],
        }
    }
    fn off_opts() -> PlaybackOptions {
        PlaybackOptions {
            resume: true,
            preference: PlaybackPreference::PreferOffline,
            ..PlaybackOptions::default()
        }
    }

    struct Harness {
        _temp: tempfile::TempDir,
        root: PathBuf,
        store: Arc<SqliteStore>,
        jellyfin: Arc<JellyfinServer>,
        downloads: Arc<DownloadService<JellyfinServer, SqliteStore>>,
        playback: PlaybackService<JellyfinServer, SqliteStore>,
        catalog: CatalogService<JellyfinServer, SqliteStore>,
        session: ActiveSession,
    }

    impl Harness {
        fn new(base_url: &str) -> Self {
            let temp = tempfile::tempdir().unwrap();
            let root = temp.path().join("downloads");
            let store = Arc::new(SqliteStore::open(temp.path().to_str().unwrap()).unwrap());
            let session = make_session(base_url, "usr-1");
            store.save_session(&session).unwrap();
            let jf = Arc::new(JellyfinServer::new_direct().unwrap());
            let dl = Arc::new(DownloadService::new(
                Arc::clone(&jf),
                Arc::clone(&store),
                id(),
                DisplayProfile::Mobile,
                HdrCapabilities::SDR_ONLY,
                Some(root.clone()),
            ));
            let pb = PlaybackService::new(
                Arc::clone(&jf),
                Arc::clone(&store),
                id(),
                DisplayProfile::Mobile,
                HdrCapabilities::SDR_ONLY,
            )
            .with_downloads(Arc::clone(&dl));
            let cat = CatalogService::new(
                Arc::clone(&jf),
                Arc::clone(&store),
                id(),
                DisplayProfile::Mobile,
            )
            .with_downloads_root(Some(root.clone()));
            Self {
                _temp: temp,
                root,
                store,
                jellyfin: jf,
                downloads: dl,
                playback: pb,
                catalog: cat,
                session,
            }
        }

        fn row(&self, dl_id: &str) -> StoredDownload {
            self.store.download_by_id(dl_id).unwrap().unwrap()
        }

        fn sync_off(&self, item: &str, pos: u64, stop: bool) -> PlaybackReportOutcome {
            self.downloads
                .sync_playback_state(&self.session.account_id, item, pos, stop, true, None)
                .unwrap()
        }

        async fn prep_series(&self, sid: &str) -> (Option<String>, Vec<String>) {
            let t = DownloadTarget::SeriesBatch {
                series_id: sid.into(),
                season_id: None,
            };
            let DownloadPrepareResult::SeriesBatch {
                season_id,
                episodes,
                ..
            } = self
                .downloads
                .prepare_download(t, ac(), vc())
                .await
                .unwrap()
            else {
                panic!("expected SeriesBatch");
            };
            (season_id, episodes.into_iter().map(|e| e.item_id).collect())
        }

        async fn enqueue(&self, item: &str, q: DownloadQuality, burn: Option<u32>) -> DownloadItem {
            let req = EnqueueDownloadRequest::Single {
                item_id: item.into(),
                media_source_id: None,
                quality: q,
                audio_stream_index: None,
                burn_in_subtitle_index: burn,
            };
            self.downloads
                .enqueue_download(req, ac(), vc())
                .await
                .unwrap()
                .remove(0)
        }

        async fn run_one(&self, dl_id: &str) -> DownloadStepOutcome {
            self.downloads
                .run_download(dl_id, ac(), vc(), None, DEFAULT_DOWNLOAD_MIN_FREE_BYTES)
                .await
                .unwrap()
        }

        async fn resolve_with(&self, item: &str, opts: PlaybackOptions) -> PlaybackPlan {
            let full = PlaybackOptions {
                audio_codecs: ac(),
                video_codecs: vc(),
                ..opts
            };
            self.playback.resolve(item.into(), full).await.unwrap()
        }

        async fn resolve_off(&self, item: &str) -> PlaybackPlan {
            self.resolve_with(item, off_opts()).await
        }

        async fn has_dl_rail(cat: &CatalogService<JellyfinServer, SqliteStore>) -> bool {
            cat.refresh_home()
                .await
                .unwrap()
                .rails
                .iter()
                .any(|r| r.kind == RailKind::Downloads)
        }
    }

    fn movie_json(item: &str, name: &str, resume_ticks: u64) -> Value {
        json!({ "Id": item, "Name": name, "Type": "Movie", "ProductionYear": 2021, "RunTimeTicks": 93_000_000_000_u64, "Genres": ["Sci-Fi"], "ImageTags": { "Primary": "p1" }, "BackdropImageTags": ["b1"], "UserData": { "PlaybackPositionTicks": resume_ticks, "Played": false } })
    }

    fn pi_json(ms: &str, ps: &str, size: u64, url: &str, streams: Value) -> Value {
        json!({ "PlaySessionId": ps, "MediaSources": [{ "Id": ms, "Container": "mkv", "SupportsDirectPlay": true, "SupportsTranscoding": true, "Size": size, "Bitrate": 25_000_000u32, "RunTimeTicks": 93_000_000_000u64, "TranscodingUrl": url, "DefaultAudioStreamIndex": 1, "MediaStreams": streams }] })
    }

    fn ep_json(
        item: &str,
        name: &str,
        ser: &str,
        sea: (&str, Option<&str>, u32, u32),
        played: bool,
    ) -> Value {
        json!({ "Id": item, "Name": name, "Type": "Episode", "SeriesId": ser, "SeriesName": "Andor", "SeasonId": sea.0, "SeasonName": sea.1, "ParentIndexNumber": sea.2, "IndexNumber": sea.3, "RunTimeTicks": 24_000_000_000_u64, "ImageTags": { "Primary": "p1" }, "UserData": { "Played": played, "PlaybackPositionTicks": 0u64 }, "MediaSources": [{ "Id": format!("ms-{item}"), "Size": 4096u64, "Bitrate": 8_000_000u32, "MediaStreams": [] }] })
    }

    fn completed_row(acct: &str, dl: &str, item: &str, played: bool) -> StoredDownload {
        StoredDownload {
            download_id: dl.into(),
            item_id: item.into(),
            media_source_id: "ms-1".into(),
            media_kind: MediaKind::Movie,
            title: item.into(),
            status: DownloadStatus::Completed,
            bytes_downloaded: 1000,
            media_rel_path: Some("hls/playlist.m3u8".into()),
            snapshot: OfflineItemSnapshot {
                duration_ms: Some(100_000),
                ..OfflineItemSnapshot::default()
            },
            is_played: played,
            ..queued_base(acct, DownloadQuality::Balanced720p, Some(1000), 1)
        }
    }

    #[tokio::test]
    async fn original_download_resumes_restarts_plays_offline_and_feeds_catalog() {
        let payload: Vec<u8> = (0..98_304_u32).map(|i| (i % 239) as u8).collect();
        let (s_hits, pi_hits) = (Arc::new(AtomicUsize::new(0)), Arc::new(AtomicUsize::new(0)));
        let (p_srv, s_srv, pi_srv) = (payload.clone(), Arc::clone(&s_hits), Arc::clone(&pi_hits));

        let mut server = MockServer::start(move |req| {
            let path = req.path.split('?').next().unwrap_or(&req.path);
            match path {
                "/Users/usr-1/Items/mov-1" => {
                    Resp::json(movie_json("mov-1", "Dune", 1_200_000_000))
                }
                "/Items/mov-1/PlaybackInfo" => {
                    pi_srv.fetch_add(1, Ordering::SeqCst);
                    Resp::json(pi_json(
                        "ms-orig",
                        "ps-orig",
                        p_srv.len() as u64,
                        "/videos/mov-1/main.m3u8?PlaySessionId=ps-orig",
                        json!([
                            { "Index": 0, "Type": "Video", "Codec": "hevc", "Width": 3840, "Height": 2160, "IsDefault": true },
                            { "Index": 1, "Type": "Audio", "Codec": "truehd", "Language": "eng", "Channels": 8, "IsDefault": true },
                            { "Index": 2, "Type": "Subtitle", "Codec": "subrip", "Language": "eng", "DeliveryMethod": "Embed" }
                        ]),
                    ))
                }
                "/MediaSegments/mov-1"
                | "/Users/usr-1/Items/Resume"
                | "/Shows/NextUp"
                | "/Users/usr-1/Items" => Resp::json(json!({ "Items": [] })),
                "/Users/usr-1/Items/Latest" => Resp::json(json!([])),
                "/Users/usr-1/Views" => Resp::json(
                    json!({ "Items": [{ "Id": "lib-1", "Name": "Movies", "CollectionType": "movies" }] }),
                ),
                "/Items/mov-1/Images/Primary" | "/Items/mov-1/Images/Backdrop/0" => {
                    Resp::bytes(b"WEBP".to_vec(), "image/webp")
                }
                "/Videos/mov-1/stream" => match s_srv.fetch_add(1, Ordering::SeqCst) {
                    0 => {
                        let mut r = Resp::bytes(p_srv.clone(), "video/x-matroska");
                        r.headers.push(("ETag".into(), "\"v1\"".into()));
                        r.truncate_at = Some(32_000);
                        r
                    }
                    1 => {
                        assert_eq!(
                            req.headers.get("range").map(String::as_str),
                            Some("bytes=32000-")
                        );
                        let mut r = Resp::bytes(p_srv.clone(), "video/x-matroska");
                        r.truncate_at = Some(16_000);
                        r
                    }
                    _ => {
                        assert_eq!(
                            req.headers.get("range").map(String::as_str),
                            Some("bytes=16000-")
                        );
                        assert!(!req.headers.contains_key("if-range"));
                        Resp {
                            status: 206,
                            headers: vec![
                                ("Content-Type".into(), "video/x-matroska".into()),
                                (
                                    "Content-Range".into(),
                                    format!("bytes 16000-{}/{}", p_srv.len() - 1, p_srv.len()),
                                ),
                            ],
                            body: p_srv[16_000..].to_vec(),
                            truncate_at: None,
                        }
                    }
                },
                _ => Resp::empty(404),
            }
        });

        let h = Harness::new(&server.base_url);
        let (dl, cat) = (&h.downloads, &h.catalog);
        let t = DownloadTarget::SingleItem {
            item_id: "mov-1".into(),
            media_source_id: None,
        };
        let DownloadPrepareResult::Single {
            text_subtitle_count,
            quality_options,
            recommended_quality,
            ..
        } = dl.prepare_download(t, ac(), vc()).await.unwrap()
        else {
            panic!("expected Single");
        };
        assert_eq!(
            (text_subtitle_count, recommended_quality),
            (1, DownloadQuality::Balanced720p)
        );
        let orig = quality_options
            .iter()
            .find(|o| o.quality == DownloadQuality::Original)
            .unwrap();
        assert_eq!(
            orig.compatibility_warning,
            Some(DownloadCompatibilityWarning::UnsupportedAudio)
        );

        let dl_id = h
            .enqueue("mov-1", DownloadQuality::Original, None)
            .await
            .download_id;
        assert_eq!(
            h.run_one(&dl_id).await,
            DownloadStepOutcome::RetryableFailure
        );
        assert_eq!(h.row(&dl_id).etag.as_deref(), Some("\"v1\""));
        assert_eq!(
            h.run_one(&dl_id).await,
            DownloadStepOutcome::RetryableFailure
        );
        assert_eq!(
            (h.row(&dl_id).etag, h.row(&dl_id).bytes_downloaded),
            (None, 16_000)
        );
        assert_eq!(h.run_one(&dl_id).await, DownloadStepOutcome::Completed);
        assert!(h.root.join(".nomedia").is_file());
        assert_eq!(
            fs::read(h.root.join(&dl_id).join("media.mkv")).unwrap(),
            payload
        );

        let before = pi_hits.load(Ordering::SeqCst);
        let (p1, p2) = (h.resolve_off("mov-1").await, h.resolve_off("mov-1").await);
        assert_eq!(pi_hits.load(Ordering::SeqCst), before);
        assert_ne!(p1.play_session_id, p2.play_session_id);
        assert_eq!(
            (p1.mode, p1.resume_position_ms),
            (
                PlaybackMode::OfflineOriginal {
                    download_id: dl_id.clone()
                },
                120_000
            )
        );

        let burn_opts = PlaybackOptions {
            force_burn_in_subtitles: true,
            ..off_opts()
        };
        let burn = h.resolve_with("mov-1", burn_opts).await;
        assert!(!matches!(
            burn.mode,
            PlaybackMode::OfflineOriginal { .. } | PlaybackMode::OfflineTranscoded { .. }
        ));
        assert!(pi_hits.load(Ordering::SeqCst) > before);

        let tv_cat = CatalogService::new(
            Arc::clone(&h.jellyfin),
            Arc::clone(&h.store),
            id(),
            DisplayProfile::Tv,
        )
        .with_downloads_root(Some(h.root.clone()));
        assert!(Harness::has_dl_rail(cat).await && !Harness::has_dl_rail(&tv_cat).await);
        let hide_dl = HomeLayoutPreferences {
            sections: vec![HomeSectionConfig {
                id: HomeSectionId::Downloads,
                visible: false,
            }],
        };
        cat.save_home_layout_preferences(hide_dl).unwrap();
        assert!(!Harness::has_dl_rail(cat).await);
        let dl_lib_cards = cat.downloaded_library_cards(LibraryKind::Movies).unwrap();
        assert_eq!(dl_lib_cards[0].id, "mov-1");
        assert_eq!(dl_lib_cards[0].click_action, CardClickAction::OpenDetail);
        assert!(
            cat.downloaded_library_cards(LibraryKind::Collections)
                .unwrap()
                .is_empty()
        );

        server.stop_now();
        let off = cat.refresh_home().await.unwrap();
        assert!(
            off.is_offline
                && off.rails[0].kind == RailKind::Downloads
                && off.rails[0].items[0].click_action == CardClickAction::Play
        );
        let det = cat.item_detail("mov-1".into()).await.unwrap();
        assert!(det.poster_url.as_deref().unwrap().starts_with("file://"));
        dl.delete(DownloadDeleteScope::Item {
            download_id: dl_id.clone(),
        })
        .unwrap();
        assert!(dl.list().unwrap().is_empty() && !h.root.join(&dl_id).exists());
    }

    #[tokio::test]
    async fn transcoded_hls_clean_restart_multi_map_origin_auth_and_stop_encoding_order() {
        assert!(resolve_hls_uri("https://jf.local/m.m3u8", "file:///etc/passwd").is_err());
        for bad in [
            "#EXTM3U\n#EXT-X-BYTERANGE:100@0\n#EXTINF:6,\ns.m4s\n",
            "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"k\"\n#EXTINF:6,\ns.ts\n",
            "#EXTM3U\n#EXT-X-MAP:FOO=\"bar\"\n#EXTINF:6,\ns.m4s\n",
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nl.m3u8\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"a.m3u8\"\n",
        ] {
            assert!(matches!(
                parse_hls_playlist("https://jf.local/m.m3u8", bad),
                Err(TransferError::ServerError { .. })
            ));
        }
        let ParsedHlsPlaylist::Master { variant_url } = parse_hls_playlist(
            "https://jf.local/v/master.m3u8",
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1500000\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=6000000\nhigh.m3u8\n",
        )
        .unwrap() else {
            panic!("expected Master");
        };
        assert_eq!(variant_url, "https://jf.local/v/high.m3u8");
        let srv_url = ServerUrl::parse("https://jf.local:8920/jf").unwrap();
        assert_eq!(
            auth_header_for_url("https://jf.local:8920/sub.srt", &srv_url, "TOK"),
            "TOK"
        );
        assert_eq!(
            auth_header_for_url("https://cdn.other.test/seg.m4s", &srv_url, "TOK"),
            ""
        );

        #[derive(Default)]
        struct HlsSrv {
            cross_auth: AtomicBool,
            ps_cnt: AtomicUsize,
            seg1_hit: AtomicBool,
            pause_once: AtomicBool,
            stop_statuses: Mutex<Vec<Option<DownloadStatus>>>,
            ctx: Mutex<Option<(Arc<SqliteStore>, String)>>,
        }
        let st = Arc::new(HlsSrv {
            pause_once: AtomicBool::new(true),
            ..HlsSrv::default()
        });
        let (st_cdn, st_srv) = (Arc::clone(&st), Arc::clone(&st));
        let cdn = MockServer::start(move |req| {
            if req.headers.contains_key("authorization") {
                st_cdn.cross_auth.store(true, Ordering::SeqCst);
            }
            Resp::bytes(vec![0xBB; 1024], "video/iso.segment")
        });
        let cdn_url = cdn.base_url.clone();

        let server = MockServer::start(move |req| {
            let path = req.path.split('?').next().unwrap_or(&req.path);
            match path {
                "/Users/usr-1/Items/mov-hls" => Resp::json(movie_json("mov-hls", "Arrival", 0)),
                "/Items/mov-hls/PlaybackInfo" => {
                    let ps = format!("ps-{}", st_srv.ps_cnt.fetch_add(1, Ordering::SeqCst));
                    Resp::json(pi_json(
                        "ms-hls",
                        &ps,
                        0,
                        &format!("/videos/mov-hls/master.m3u8?PlaySessionId={ps}"),
                        json!([
                            { "Index": 0, "Type": "Video", "Codec": "hevc", "Width": 3840, "Height": 2160, "IsDefault": true },
                            { "Index": 1, "Type": "Audio", "Codec": "aac", "Language": "eng", "Channels": 2, "IsDefault": true },
                            { "Index": 2, "Type": "Subtitle", "Codec": "subrip", "Language": "eng", "DeliveryMethod": "External", "DeliveryUrl": "/Videos/mov-hls/ms-hls/Subtitles/2/0/Stream.srt" },
                            { "Index": 5, "Type": "Subtitle", "Codec": "pgssub", "Language": "jpn", "DeliveryMethod": "Encode" }
                        ]),
                    ))
                }
                "/MediaSegments/mov-hls" => Resp::json(json!({ "Items": [] })),
                "/Items/mov-hls/Images/Primary" | "/Items/mov-hls/Images/Backdrop/0" => Resp::bytes(b"IMG".to_vec(), "image/webp"),
                "/Videos/mov-hls/ms-hls/Subtitles/2/0/Stream.srt" => Resp::bytes(b"1\n00:00:01,000 --> 00:00:02,000\nHi\n".to_vec(), "application/x-subrip"),
                "/videos/mov-hls/master.m3u8" => Resp::bytes(b"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5000\nhigh.m3u8\n".to_vec(), "application/vnd.apple.mpegurl"),
                "/videos/mov-hls/high.m3u8" => Resp::bytes(format!("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:6\n#EXT-X-MAP:URI=\"initA.mp4\"\n#EXTINF:6.0,\nseg0.m4s\n#EXT-X-DISCONTINUITY\n#EXT-X-MAP:URI=\"initB.mp4\"\n#EXTINF:6.0,\nseg1.m4s\n#EXTINF:4.5,\n{cdn_url}/seg2.m4s\n#EXT-X-ENDLIST\n").into_bytes(), "application/vnd.apple.mpegurl"),
                "/videos/mov-hls/initA.mp4" => Resp::bytes(b"INIT-A".to_vec(), "video/mp4"),
                "/videos/mov-hls/initB.mp4" => Resp::bytes(b"INIT-B".to_vec(), "video/mp4"),
                "/videos/mov-hls/seg0.m4s" => Resp::bytes(vec![0xAA; 1024], "video/iso.segment"),
                "/videos/mov-hls/seg1.m4s" => {
                    if st_srv.pause_once.swap(false, Ordering::SeqCst) {
                        st_srv.seg1_hit.store(true, Ordering::SeqCst);
                        std::thread::sleep(Duration::from_millis(400));
                    }
                    Resp::bytes(vec![0xAA; 1024], "video/iso.segment")
                }
                "/Videos/ActiveEncodings" if req.method == "DELETE" => {
                    let s = st_srv.ctx.lock().unwrap().as_ref().and_then(|(db, id)| db.download_by_id(id).ok().flatten().map(|r| r.status));
                    st_srv.stop_statuses.lock().unwrap().push(s);
                    Resp::empty(204)
                }
                _ => Resp::empty(404),
            }
        });

        let h = Harness::new(&server.base_url);
        let dl_id = h
            .enqueue("mov-hls", DownloadQuality::Balanced720p, Some(5))
            .await
            .download_id;
        *st.ctx.lock().unwrap() = Some((Arc::clone(&h.store), dl_id.clone()));

        let (dl_bg, id_bg) = (Arc::clone(&h.downloads), dl_id.clone());
        let task = tokio::spawn(async move {
            dl_bg
                .run_download(&id_bg, ac(), vc(), None, DEFAULT_DOWNLOAD_MIN_FREE_BYTES)
                .await
        });
        let deadline = Instant::now() + Duration::from_secs(5);
        while !st.seg1_hit.load(Ordering::SeqCst) {
            assert!(Instant::now() < deadline);
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
        assert!(h.downloads.list().unwrap()[0].progress_fraction > 0.0);
        h.downloads.reconcile().unwrap();
        assert_eq!(h.row(&dl_id).status, DownloadStatus::Downloading);
        h.downloads.set_paused(Some(&dl_id), true).unwrap();
        assert_eq!(task.await.unwrap().unwrap(), DownloadStepOutcome::Paused);

        let hls_dir = h.root.join(&dl_id).join("hls");
        assert!(!hls_dir.exists());
        fs::create_dir_all(&hls_dir).unwrap();
        fs::write(hls_dir.join("stale.m4s"), b"stale").unwrap();
        h.downloads.set_paused(Some(&dl_id), false).unwrap();
        assert_eq!(h.run_one(&dl_id).await, DownloadStepOutcome::Completed);

        assert!(!hls_dir.join("stale.m4s").exists() && !st.cross_auth.load(Ordering::SeqCst));
        assert_eq!(
            (
                fs::read(hls_dir.join("init_00000.mp4")).unwrap(),
                fs::read(hls_dir.join("init_00001.mp4")).unwrap()
            ),
            (b"INIT-A".to_vec(), b"INIT-B".to_vec())
        );
        let manifest = fs::read_to_string(hls_dir.join("playlist.m3u8")).unwrap();
        assert!(manifest.contains("#EXT-X-MAP:URI=\"init_00000.mp4\"\n#EXTINF:6.0,\n00000.m4s\n#EXT-X-DISCONTINUITY\n#EXT-X-MAP:URI=\"init_00001.mp4\"\n#EXTINF:6.0,\n00001.m4s\n#EXTINF:4.5,\n00002.m4s\n#EXT-X-ENDLIST"));
        assert_eq!(
            *st.stop_statuses.lock().unwrap(),
            vec![
                Some(DownloadStatus::Paused),
                Some(DownloadStatus::Completed)
            ]
        );

        let opts = PlaybackOptions {
            subtitle_selection: Some(SubtitleSelection::Off),
            force_burn_in_subtitles: true,
            ..off_opts()
        };
        let plan = h.resolve_with("mov-hls", opts).await;
        assert!(matches!(
            plan.mode,
            PlaybackMode::OfflineTranscoded {
                quality: DownloadQuality::Balanced720p,
                ..
            }
        ));
        assert_eq!(
            plan.selected_subtitle,
            SubtitleSelection::Track { index: 5 }
        );
    }

    #[tokio::test]
    async fn series_batch_specials_filter_offline_playback_and_reconcile_recovery() {
        let ep_srv = vec![0x11_u8; 4096];
        let ep1 = ep_json("ep-1", "Kassa", "ser-1", ("sea-1", None, 1, 1), true);
        let ep2 = ep_json(
            "ep-2",
            "That Would Be Me",
            "ser-1",
            ("sea-1", Some("Season 1"), 1, 2),
            false,
        );
        let sp1 = ep_json(
            "sp-1",
            "Special",
            "ser-1",
            ("sea-0", Some("Specials"), 0, 1),
            false,
        );
        let ova = ep_json(
            "ova-1",
            "OVA",
            "ser-ova",
            ("sea-0", Some("Specials"), 0, 1),
            false,
        );
        let mut server = MockServer::start(move |req| {
            let path = req.path.split('?').next().unwrap_or(&req.path);
            match path {
                "/Shows/ser-1/Episodes" => Resp::json(json!({ "Items": [&sp1, &ep1, &ep2] })),
                "/Shows/ser-ova/Episodes" => Resp::json(json!({ "Items": [&ova] })),
                "/Users/usr-1/Items/ep-1" => Resp::json(ep1.clone()),
                "/Users/usr-1/Items/ep-2" => Resp::json(ep2.clone()),
                "/Items/ep-1/PlaybackInfo" | "/Items/ep-2/PlaybackInfo" => {
                    let ms = if path.contains("ep-1") {
                        "ms-ep-1"
                    } else {
                        "ms-ep-2"
                    };
                    Resp::json(pi_json(
                        ms,
                        "ps-ep",
                        ep_srv.len() as u64,
                        "",
                        json!([
                            { "Index": 0, "Type": "Video", "Codec": "h264", "Width": 1920, "Height": 1080, "IsDefault": true },
                            { "Index": 1, "Type": "Audio", "Codec": "aac", "Language": "eng", "Channels": 2, "IsDefault": true },
                            { "Index": 2, "Type": "Audio", "Codec": "aac", "Language": "jpn", "Channels": 2 }
                        ]),
                    ))
                }
                p if p.starts_with("/MediaSegments/") => Resp::json(json!({ "Items": [] })),
                p if p.ends_with("/Images/Primary") => Resp::bytes(b"IMG".to_vec(), "image/webp"),
                "/Videos/ep-1/stream" | "/Videos/ep-2/stream" => {
                    Resp::bytes(ep_srv.clone(), "video/x-matroska")
                }
                _ => Resp::empty(404),
            }
        });

        let h = Harness::new(&server.base_url);
        let dl = &h.downloads;
        assert_eq!(
            h.prep_series("ser-1").await,
            (Some("sea-1".into()), vec!["ep-1".into(), "ep-2".into()])
        );
        let req = EnqueueDownloadRequest::SeriesBatch {
            series_id: "ser-1".into(),
            season_id: None,
            item_ids: vec!["ep-1".into(), "ep-2".into()],
            quality: DownloadQuality::Original,
        };
        let batch = dl.enqueue_download(req, ac(), vc()).await.unwrap();
        let (b0, b1) = (&batch[0].download_id, &batch[1].download_id);
        assert!(h.prep_series("ser-1").await.1.is_empty());
        assert_eq!(h.prep_series("ser-ova").await.1, vec!["ova-1".to_string()]);

        dl.reorder_queue(&[b1.clone(), b0.clone()]).unwrap();
        assert_eq!(
            dl.next_queued_download_id().unwrap().as_deref(),
            Some(b1.as_str())
        );
        while let Some(next_id) = dl.next_queued_download_id().unwrap() {
            assert_eq!(h.run_one(&next_id).await, DownloadStepOutcome::Completed);
        }

        server.stop_now();
        assert_eq!(
            h.resolve_off("ep-1").await.next_episode.unwrap().title,
            "That Would Be Me"
        );
        h.playback
            .save_series_track_preference(
                "ser-1".into(),
                Some("jpn".into()),
                Some(SeriesSubtitlePreference::Off),
            )
            .await
            .unwrap();
        let p2 = h.resolve_off("ep-2").await;
        assert_eq!(
            (
                p2.selected_audio_index,
                p2.previous_episode.unwrap().title.as_str()
            ),
            (Some(2), "Kassa")
        );

        let ov = h.catalog.series_overview("ser-1".into()).await.unwrap();
        assert_eq!(ov.seasons[0].name, "Season 1");
        let titles: Vec<&str> = ov.episodes.iter().map(|e| e.title.as_str()).collect();
        assert_eq!(titles, vec!["Kassa", "That Would Be Me"]);
        assert_eq!(
            h.catalog
                .downloaded_library_cards(LibraryKind::TvShows)
                .unwrap()[0]
                .id,
            "ser-1"
        );

        let orphan = h.root.join("orphan-dir");
        fs::create_dir_all(&orphan).unwrap();
        fs::remove_file(h.root.join(b0).join("media.mkv")).unwrap();
        fs::remove_file(h.root.join(b1).join(POSTER_FILENAME)).unwrap();
        dl.reconcile().unwrap();
        assert!(!orphan.exists());
        assert_eq!(
            h.row(b0).failure_reason,
            Some(DownloadFailureReason::MissingFiles)
        );
        assert!(!h.row(b1).has_poster && h.row(b1).status == DownloadStatus::Completed);

        dl.set_paused(Some(b0), false).unwrap();
        let ret = h.row(b0);
        assert_eq!(
            (ret.status, ret.bytes_downloaded, ret.media_rel_path),
            (DownloadStatus::Queued, 0, None)
        );
        dl.delete(DownloadDeleteScope::Series {
            series_id: "ser-1".into(),
            completed_only: false,
        })
        .unwrap();
        assert!(dl.list().unwrap().is_empty());
        let svc = SettingsService::new(Arc::clone(&h.jellyfin), Arc::clone(&h.store), id());
        assert_eq!(
            svc.set_download_quality(DownloadQuality::Compact720p)
                .unwrap()
                .download_quality,
            DownloadQuality::Compact720p
        );
        assert!(
            !svc.set_download_wifi_only(false)
                .unwrap()
                .download_wifi_only
                && svc
                    .set_delete_download_after_watching(true)
                    .unwrap()
                    .delete_download_after_watching
        );
    }

    #[tokio::test]
    async fn outbox_revision_cas_batch400_fallback_decode_retry_and_rewatch() {
        #[derive(Default)]
        struct OutboxSrv {
            played: Mutex<Vec<String>>,
            resumed: Mutex<Vec<(String, u64)>>,
            captive: AtomicBool,
        }
        let st = Arc::new(OutboxSrv::default());
        let st_srv = Arc::clone(&st);

        let server = MockServer::start(move |req| {
            let path = req.path.split('?').next().unwrap_or(&req.path);
            if st_srv.captive.load(Ordering::SeqCst) && path.starts_with("/Users/usr-1/") {
                return Resp::bytes(b"<html>portal</html>".to_vec(), "text/html");
            }
            if req.method == "GET" && path == "/Users/usr-1/Items" {
                if req.path.contains("mov-batch-bad") {
                    return Resp::empty(400);
                }
                let items: Vec<Value> = [
                    ("mov-mark-played", false, 0_u64, None),
                    ("mov-server-newer", false, 500_000_000_u64, Some("2099-01-01T00:00:00Z")),
                    ("mov-push-resume", false, 100_000_000_u64, Some("2020-01-01T00:00:00Z")),
                    ("mov-server-500", false, 0_u64, Some("2020-01-01T00:00:00Z")),
                ]
                .into_iter()
                .filter(|(k, _, _, _)| req.path.contains(k))
                .map(|(k, p, t, l)| json!({ "Id": k, "Name": k, "Type": "Movie", "UserData": { "Played": p, "PlaybackPositionTicks": t, "LastPlayedDate": l } }))
                .collect();
                return Resp::json(json!({ "Items": items }));
            }
            if req.method == "GET" && path == "/Users/usr-2/Items" {
                return Resp::json(
                    json!({ "Items": [{ "Id": "mov-acct-2", "Name": "F", "Type": "Movie", "UserData": { "Played": false, "PlaybackPositionTicks": 0u64 } }] }),
                );
            }
            if req.method == "POST"
                && (path.starts_with("/Users/usr-1/PlayedItems/")
                    || path.starts_with("/Users/usr-2/PlayedItems/"))
            {
                st_srv
                    .played
                    .lock()
                    .unwrap()
                    .push(path.rsplit('/').next().unwrap().to_string());
                return Resp::empty(204);
            }
            if req.method == "POST"
                && path.starts_with("/UserItems/")
                && path.ends_with("/UserData")
            {
                let item = path
                    .trim_start_matches("/UserItems/")
                    .trim_end_matches("/UserData")
                    .to_string();
                if item == "mov-server-500" {
                    return Resp::empty(500);
                }
                let body: Value = serde_json::from_slice(&req.body).unwrap();
                st_srv
                    .resumed
                    .lock()
                    .unwrap()
                    .push((item, body["PlaybackPositionTicks"].as_u64().unwrap()));
                return Resp::empty(204);
            }
            Resp::empty(404)
        });

        let h = Harness::new(&server.base_url);
        let mut settings = h.store.settings().unwrap();
        settings.delete_download_after_watching = true;
        h.store.save_settings(&settings).unwrap();
        let acct = &h.session.account_id;
        h.store
            .upsert_downloads(&[
                completed_row(acct, "dl-1", "mov-mark-played", false),
                completed_row(acct, "dl-2", "mov-server-newer", false),
                completed_row(acct, "dl-3", "mov-rewatch", true),
            ])
            .unwrap();

        let rw = h.sync_off("mov-rewatch", 20_000, true);
        let rw_pending = h.store.pending_playback_reports().unwrap();
        assert!(
            !rw.auto_deleted_download
                && h.row("dl-3").is_played
                && h.row("dl-3").resume_position_ms == 20_000
                && rw_pending.len() == 1
                && !rw_pending[0].is_played
                && rw_pending[0].position_ms == 20_000
        );
        h.catalog
            .set_played("mov-rewatch".into(), true)
            .await
            .unwrap();
        assert!(h.store.pending_playback_reports().unwrap().is_empty());

        let mode = PlaybackMode::OfflineTranscoded {
            download_id: "dl-1".into(),
            quality: DownloadQuality::Balanced720p,
        };
        let fin = h
            .playback
            .report(
                "mov-mark-played".into(),
                "ms-1".into(),
                "off-1".into(),
                mode,
                95_000,
                None,
                SubtitleSelection::Off,
                PlaybackEvent::Stopped,
            )
            .await
            .unwrap();
        assert!(
            fin.auto_deleted_download
                && fin.needs_offline_sync
                && h.store.download_by_id("dl-1").unwrap().is_none()
        );

        for (item, pos) in [
            ("mov-batch-bad", 15_000),
            ("mov-server-newer", 45_000),
            ("mov-push-resume", 90_000),
            ("mov-server-500", 60_000),
        ] {
            h.sync_off(item, pos, false);
        }
        let out = h.downloads.flush_pending_playback_reports().await.unwrap();
        assert_eq!((out.synced_count, out.has_retryable_failures), (3, true));
        assert!(
            st.played
                .lock()
                .unwrap()
                .contains(&"mov-mark-played".to_string())
        );
        assert_eq!(
            *st.resumed.lock().unwrap(),
            vec![("mov-push-resume".to_string(), 900_000_000)]
        );
        assert_eq!(h.row("dl-2").resume_position_ms, 50_000);

        let rem = h.store.pending_playback_reports().unwrap();
        assert_eq!(rem.len(), 1);
        let old_rev = rem[0].revision;
        h.sync_off("mov-server-500", 70_000, false);
        assert!(
            !h.store
                .apply_server_playback_state_if_unchanged(acct, "mov-server-500", old_rev, 0, true)
                .unwrap()
        );
        h.store
            .delete_pending_playback_report(acct, "mov-server-500", Some(old_rev))
            .unwrap();
        assert_eq!(h.store.pending_playback_reports().unwrap().len(), 1);

        let s2 = make_session(&server.base_url, "usr-2");
        h.store.save_session(&s2).unwrap();
        h.downloads
            .sync_playback_state(
                &s2.account_id,
                "mov-acct-2",
                95_000,
                true,
                true,
                Some(100_000),
            )
            .unwrap();
        st.captive.store(true, Ordering::SeqCst);
        let out2 = h.downloads.flush_pending_playback_reports().await.unwrap();
        assert_eq!((out2.synced_count, out2.has_retryable_failures), (1, true));
        assert!(
            st.played
                .lock()
                .unwrap()
                .contains(&"mov-acct-2".to_string())
        );
    }
}
