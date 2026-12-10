use std::collections::HashMap;
use std::future::Future;
use std::sync::{Arc, Mutex, MutexGuard};

use crate::application::{LOCAL_PROBE_TIMEOUT, execute_with_failover};
use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DisplayProfile, ItemId, LocalStore, MediaServer,
    RemoteGeneralCommand, RemotePlaystateCommand, RemoteSession, ServerPushEvent,
};
use crate::jellyfin::JellyfinServer;
use crate::jellyfin::socket::RemoteSocketManager;

pub(crate) struct RemoteControlService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    profile: DisplayProfile,
    socket: RemoteSocketManager,
    session_ids_by_device: Mutex<HashMap<String, String>>,
}

impl<M: MediaServer, S: LocalStore> RemoteControlService<M, S> {
    pub(crate) fn new(
        media_server: Arc<M>,
        store: Arc<S>,
        identity: DeviceIdentity,
        profile: DisplayProfile,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            profile,
            socket: RemoteSocketManager::new(),
            session_ids_by_device: Mutex::new(HashMap::new()),
        }
    }

    fn cache(&self) -> MutexGuard<'_, HashMap<String, String>> {
        self.session_ids_by_device
            .lock()
            .unwrap_or_else(|p| p.into_inner())
    }

    pub(crate) fn disconnect(&self) {
        self.socket.disconnect();
        self.cache().clear();
    }

    pub(crate) async fn disconnect_gracefully(&self) {
        self.socket.disconnect_gracefully().await;
        self.cache().clear();
    }

    pub(crate) fn reconnect(&self) {
        self.socket.reconnect();
    }

    pub(crate) async fn next_event(&self) -> Result<Option<ServerPushEvent>, ButterfinError> {
        self.socket.next_event().await
    }

    pub(crate) async fn list_sessions(&self) -> Result<Vec<RemoteSession>, ButterfinError> {
        let widths = self.profile.image_widths();
        let sessions = self
            .with_failover(|active| async move {
                self.media_server
                    .list_remote_sessions(&active, &self.identity, widths)
                    .await
            })
            .await?;
        let mut cache = self.cache();
        cache.clear();
        for item in &sessions {
            cache.insert(item.device_id.clone(), item.session_id.clone());
        }
        Ok(sessions)
    }

    pub(crate) async fn send_play(
        &self,
        target_device_id: &str,
        item_id: String,
        start_position_ms: Option<u64>,
        media_source_id: Option<String>,
    ) -> Result<(), ButterfinError> {
        let item_id = ItemId::parse(item_id)?;
        let source_id = media_source_id
            .as_deref()
            .map(str::trim)
            .filter(|id| !id.is_empty())
            .map(str::to_owned);
        self.run_for_device(target_device_id, |active, sid| {
            let (item_id, source_id) = (item_id.clone(), source_id.clone());
            async move {
                self.media_server
                    .send_remote_play(
                        &active,
                        &self.identity,
                        &sid,
                        &item_id,
                        start_position_ms,
                        source_id.as_deref(),
                    )
                    .await
            }
        })
        .await
    }

    pub(crate) async fn send_playstate(
        &self,
        target_device_id: &str,
        command: RemotePlaystateCommand,
        seek_position_ms: Option<u64>,
    ) -> Result<(), ButterfinError> {
        if command == RemotePlaystateCommand::Seek && seek_position_ms.is_none() {
            return Err(ButterfinError::InvalidInput {
                reason: "seek command requires seek_position_ms".into(),
            });
        }
        self.run_for_device(target_device_id, |active, sid| async move {
            self.media_server
                .send_remote_playstate(&active, &self.identity, &sid, command, seek_position_ms)
                .await
        })
        .await
    }

    pub(crate) async fn send_command(
        &self,
        target_device_id: &str,
        command: RemoteGeneralCommand,
    ) -> Result<(), ButterfinError> {
        self.run_for_device(target_device_id, |active, sid| async move {
            self.media_server
                .send_remote_command(&active, &self.identity, &sid, command)
                .await
        })
        .await
    }

    async fn with_failover<'a, T, F, Fut>(&'a self, op: F) -> Result<T, ButterfinError>
    where
        F: Fn(ActiveSession) -> Fut,
        Fut: Future<Output = Result<T, ButterfinError>> + 'a,
    {
        let active = self.store.require_session()?;
        let original_url = active.server_url.clone();
        let (value, used) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            active,
            LOCAL_PROBE_TIMEOUT,
            op,
        )
        .await?;
        if used.server_url != original_url {
            self.socket.reconnect();
        }
        Ok(value)
    }

    async fn find_session_id(&self, device_id: &str) -> Result<Option<String>, ButterfinError> {
        Ok(self
            .list_sessions()
            .await?
            .into_iter()
            .find(|s| s.device_id == device_id)
            .map(|s| s.session_id))
    }

    async fn run_for_device<'a, F, Fut>(
        &'a self,
        raw_device_id: &str,
        op: F,
    ) -> Result<(), ButterfinError>
    where
        F: Fn(ActiveSession, String) -> Fut,
        Fut: Future<Output = Result<(), ButterfinError>> + 'a,
    {
        let device_id = raw_device_id.trim();
        if device_id.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "target device ID cannot be empty".into(),
            });
        }
        let cached = self.cache().get(device_id).cloned();
        let sid = match cached {
            Some(cached) => cached,
            None => self.find_session_id(device_id).await?.ok_or_else(|| {
                ButterfinError::InvalidInput {
                    reason: format!("remote device not found: {device_id}"),
                }
            })?,
        };
        match self.with_failover(|s| op(s, sid.clone())).await {
            Ok(()) => Ok(()),
            Err(err) if is_stale_session_error(&err) => {
                let Some(fresh) = self.find_session_id(device_id).await?.filter(|f| f != &sid)
                else {
                    return Err(err);
                };
                self.with_failover(|s| op(s, fresh.clone())).await
            }
            Err(err) => Err(err),
        }
    }
}

impl<S: LocalStore + 'static> RemoteControlService<JellyfinServer, S> {
    pub(crate) async fn connect(&self) -> Result<(), ButterfinError> {
        self.store.require_session()?;
        self.socket
            .connect(
                Arc::clone(&self.media_server),
                Arc::clone(&self.store),
                self.identity.clone(),
            )
            .await
    }
}

fn is_stale_session_error(err: &ButterfinError) -> bool {
    match err {
        ButterfinError::Http {
            status: 400 | 404, ..
        } => true,
        ButterfinError::InvalidUrl { .. }
        | ButterfinError::InvalidInput { .. }
        | ButterfinError::Auth { .. }
        | ButterfinError::PermissionDenied { .. }
        | ButterfinError::NotSignedIn
        | ButterfinError::Network { .. }
        | ButterfinError::Http { .. }
        | ButterfinError::Decode { .. }
        | ButterfinError::Storage { .. }
        | ButterfinError::ServerMismatch { .. } => false,
    }
}
