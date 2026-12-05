use std::sync::Arc;

use crate::domain::{
    ButterfinError, DeviceIdentity, LocalStore, MediaServer, ServerInfo, ServerUrl, SessionSummary,
};

pub(crate) struct AuthService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
}

impl<M, S> AuthService<M, S>
where
    M: MediaServer,
    S: LocalStore,
{
    pub(crate) fn new(media_server: Arc<M>, store: Arc<S>, identity: DeviceIdentity) -> Self {
        Self {
            media_server,
            store,
            identity,
        }
    }

    pub(crate) fn session(&self) -> Result<Option<SessionSummary>, ButterfinError> {
        Ok(self.store.session()?.map(|s| s.summary()))
    }

    pub(crate) async fn ping(&self, server_url: &str) -> Result<ServerInfo, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        self.media_server.ping(&server_url).await
    }

    pub(crate) async fn sign_in(
        &self,
        server_url: &str,
        username: &str,
        password: &str,
    ) -> Result<SessionSummary, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        let username = username.trim();
        if username.is_empty() {
            return Err(ButterfinError::Auth {
                reason: "username cannot be empty".into(),
            });
        }

        let session = self
            .media_server
            .authenticate(&server_url, &self.identity, username, password)
            .await?;
        self.store.save_session(&session)?;
        Ok(session.summary())
    }

    pub(crate) fn sign_out(&self) -> Result<(), ButterfinError> {
        self.store.delete_session()
    }
}
