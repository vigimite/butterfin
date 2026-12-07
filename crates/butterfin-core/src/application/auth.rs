use std::sync::Arc;

use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DiscoveredServer, LocalStore, MediaServer,
    QuickConnectSession, QuickConnectStatus, SavedAccount, SavedServer, ServerConnectionInfo,
    ServerInfo, ServerUrl, SessionSummary,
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

    pub(crate) fn saved_accounts(&self) -> Result<Vec<SavedAccount>, ButterfinError> {
        self.store.saved_accounts()
    }

    pub(crate) fn saved_servers(&self) -> Result<Vec<SavedServer>, ButterfinError> {
        self.store.saved_servers()
    }

    pub(crate) fn switch_account(
        &self,
        account_id: &str,
    ) -> Result<SessionSummary, ButterfinError> {
        let account_id = account_id.trim();
        if account_id.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "account ID cannot be empty".into(),
            });
        }
        let session = self.store.set_active_account(account_id)?;
        Ok(session.summary())
    }

    pub(crate) async fn discover_servers(&self) -> Vec<DiscoveredServer> {
        self.media_server.discover_servers().await
    }

    pub(crate) async fn ping(&self, server_url: &str) -> Result<ServerInfo, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        self.media_server.ping(&server_url).await
    }

    pub(crate) async fn server_info(&self) -> Result<ServerInfo, ButterfinError> {
        let session = self.store.session()?.ok_or(ButterfinError::NotSignedIn)?;
        self.media_server.ping(&session.server_url).await
    }

    pub(crate) async fn connect_server(
        &self,
        server_url: &str,
    ) -> Result<ServerConnectionInfo, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        let (info_res, qc_res, users_res) = tokio::join!(
            self.media_server.ping(&server_url),
            self.media_server.quick_connect_enabled(&server_url),
            self.media_server.public_users(&server_url),
        );
        let info = info_res?;
        Ok(ServerConnectionInfo {
            info,
            server_url: server_url.as_str().to_string(),
            quick_connect_enabled: qc_res.unwrap_or(false),
            public_users: users_res.unwrap_or_default(),
        })
    }

    pub(crate) async fn initiate_quick_connect(
        &self,
        server_url: &str,
    ) -> Result<QuickConnectSession, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        self.media_server
            .initiate_quick_connect(&server_url, &self.identity)
            .await
    }

    pub(crate) async fn poll_quick_connect(
        &self,
        server_url: &str,
        secret: &str,
    ) -> Result<QuickConnectStatus, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        let secret = secret.trim();
        if secret.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "quick connect secret cannot be empty".into(),
            });
        }
        self.media_server
            .poll_quick_connect(&server_url, secret)
            .await
    }

    pub(crate) async fn complete_quick_connect(
        &self,
        server_url: &str,
        secret: &str,
    ) -> Result<SessionSummary, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        let secret = secret.trim();
        if secret.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "quick connect secret cannot be empty".into(),
            });
        }
        let session = self
            .media_server
            .authenticate_quick_connect(&server_url, &self.identity, secret)
            .await?;
        self.store.save_session(&session)?;
        Ok(session.summary())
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

    pub(crate) async fn remove_account(&self, account_id: &str) -> Result<(), ButterfinError> {
        let account_id = account_id.trim();
        if account_id.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "account ID cannot be empty".into(),
            });
        }
        let session = self.store.account_session(account_id)?;
        self.store.remove_account(account_id)?;
        if let Some(session) = session {
            match self.logout_best_effort(&session).await {
                LogoutOutcome::Done | LogoutOutcome::Unreachable => {}
            }
        }
        Ok(())
    }

    pub(crate) async fn remove_server(&self, server_id: &str) -> Result<(), ButterfinError> {
        let server_id = server_id.trim();
        if server_id.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "server ID cannot be empty".into(),
            });
        }
        let sessions: Vec<ActiveSession> = self
            .store
            .saved_accounts()?
            .into_iter()
            .filter(|account| account.server_id == server_id)
            .filter_map(|account| self.store.account_session(&account.account_id).transpose())
            .collect::<Result<_, _>>()?;
        self.store.remove_server(server_id)?;
        for session in &sessions {
            match self.logout_best_effort(session).await {
                LogoutOutcome::Done => {}
                LogoutOutcome::Unreachable => break,
            }
        }
        Ok(())
    }

    pub(crate) async fn sign_out(&self) -> Result<(), ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(());
        };
        self.store.remove_account(&session.account_id)?;
        match self.logout_best_effort(&session).await {
            LogoutOutcome::Done | LogoutOutcome::Unreachable => {}
        }
        Ok(())
    }

    async fn logout_best_effort(&self, session: &ActiveSession) -> LogoutOutcome {
        match self.media_server.logout(session, &self.identity).await {
            Ok(())
            | Err(
                ButterfinError::Auth { .. }
                | ButterfinError::Http { .. }
                | ButterfinError::Decode { .. }
                | ButterfinError::InvalidUrl { .. }
                | ButterfinError::InvalidInput { .. }
                | ButterfinError::NotSignedIn
                | ButterfinError::Storage { .. },
            ) => LogoutOutcome::Done,
            Err(ButterfinError::Network { .. }) => LogoutOutcome::Unreachable,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum LogoutOutcome {
    Done,
    Unreachable,
}
