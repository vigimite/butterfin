use std::sync::Arc;

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::{
    ButterfinError, DeviceIdentity, DisplayProfile, HdrCapabilities, ItemId, LocalStore,
    MediaServer, PlayMethod, PlaybackEvent, PlaybackOptions, PlaybackPlan, PlaybackReport,
    PlaybackRequest, RemoteSubtitleQuery, RemoteSubtitleResult, SubtitleSelection,
    parse_remote_subtitle_id,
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
            max_bitrate_bps,
            media_source_id,
            audio_stream_index: options.audio_stream_index,
            subtitle_selection: options.subtitle_selection,
            force_burn_in_subtitles: options.force_burn_in_subtitles,
            force_transcode: options.force_transcode,
        };
        let widths = self.profile.image_widths();
        let (mut plan, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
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
        )
        .await?;
        plan.resume_position_ms = if let Some(pos) = options.start_position_ms {
            pos
        } else if !options.resume {
            0
        } else {
            plan.resume_position_ms
        };
        Ok(plan)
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
}
