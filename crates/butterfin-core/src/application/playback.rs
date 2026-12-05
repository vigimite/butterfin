use std::sync::Arc;

use crate::domain::{
    ButterfinError, DeviceIdentity, HdrCapabilities, ItemId, LocalStore, MediaServer, PlayMethod,
    PlaybackEvent, PlaybackPlan, PlaybackReport,
};

pub(crate) struct PlaybackService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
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
        hdr: HdrCapabilities,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            hdr,
        }
    }

    pub(crate) async fn resolve(
        &self,
        item_id: String,
        resume: bool,
    ) -> Result<PlaybackPlan, ButterfinError> {
        let session = self.store.require_session()?;
        let item_id = ItemId::parse(item_id)?;
        let mut plan = self
            .media_server
            .playback(&session, &self.identity, &item_id, self.hdr)
            .await?;
        if !resume {
            plan.resume_position_ms = 0;
        }
        Ok(plan)
    }

    pub(crate) async fn report(
        &self,
        item_id: String,
        media_source_id: String,
        play_session_id: String,
        play_method: PlayMethod,
        position_ms: u64,
        event: PlaybackEvent,
    ) -> Result<(), ButterfinError> {
        let session = self.store.require_session()?;
        let report = PlaybackReport {
            item_id: ItemId::parse(item_id)?,
            media_source_id,
            play_session_id,
            play_method,
            position_ms,
            event,
        };
        self.media_server
            .report_playback(&session, &self.identity, &report)
            .await
    }
}
