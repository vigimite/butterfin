use std::collections::{HashMap, HashSet};
use std::net::Ipv4Addr;
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};

use crate::application::{
    LOCAL_PROBE_TIMEOUT, REMOTE_FAILOVER_PROBE_TIMEOUT, execute_with_failover,
};
use crate::domain::pin::{self, StoredAccountPin};
use crate::domain::{
    ActiveSession, ButterfinError, DeviceIdentity, DiscoveredServer, LocalStore, MediaServer,
    QuickConnectAuthorizeOutcome, QuickConnectSession, QuickConnectStatus, SavedAccount,
    SavedServer, ServerConnectionInfo, ServerInfo, ServerUrl, SessionSummary,
    normalize_quick_connect_code,
};

const DEFAULT_PIN_BACKOFF_BASE: Duration = Duration::from_secs(1);
const DEFAULT_LOGOUT_TIMEOUT: Duration = Duration::from_millis(1_500);
const CONNECT_CANDIDATE_PROBE_TIMEOUT: Duration = Duration::from_secs(5);
const MAX_PIN_BACKOFF_SHIFT: u32 = 2;
const MAX_BROADCAST_TARGETS: usize = 16;

#[derive(Debug, Clone, Copy)]
struct PinAttemptState {
    failed_attempts: u32,
    next_allowed_at: Option<Instant>,
}

pub(crate) struct AuthService<M, S> {
    media_server: Arc<M>,
    store: Arc<S>,
    identity: DeviceIdentity,
    pin_attempts: Mutex<HashMap<String, PinAttemptState>>,
    pin_backoff_base: Duration,
    logout_timeout: Duration,
    local_probe_timeout: Duration,
}

impl<M, S> AuthService<M, S>
where
    M: MediaServer + 'static,
    S: LocalStore,
{
    pub(crate) fn new(media_server: Arc<M>, store: Arc<S>, identity: DeviceIdentity) -> Self {
        Self::with_pin_backoff_base(media_server, store, identity, DEFAULT_PIN_BACKOFF_BASE)
    }

    pub(crate) fn with_pin_backoff_base(
        media_server: Arc<M>,
        store: Arc<S>,
        identity: DeviceIdentity,
        pin_backoff_base: Duration,
    ) -> Self {
        Self {
            media_server,
            store,
            identity,
            pin_attempts: Mutex::new(HashMap::new()),
            pin_backoff_base,
            logout_timeout: DEFAULT_LOGOUT_TIMEOUT,
            local_probe_timeout: LOCAL_PROBE_TIMEOUT,
        }
    }

    #[cfg(test)]
    pub(crate) fn with_logout_timeout(mut self, logout_timeout: Duration) -> Self {
        self.logout_timeout = logout_timeout;
        self
    }

    #[cfg(test)]
    pub(crate) fn with_local_probe_timeout(mut self, local_probe_timeout: Duration) -> Self {
        self.local_probe_timeout = local_probe_timeout;
        self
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

    pub(crate) fn set_account_pin(
        &self,
        account_id: &str,
        pin: &str,
    ) -> Result<(), ButterfinError> {
        let account_id = require_account_id(account_id)?;
        let stored_pin = pin::hash_pin(pin)?;
        self.store.set_account_pin(account_id, &stored_pin)?;
        self.clear_pin_attempts(account_id)?;
        Ok(())
    }

    pub(crate) fn clear_account_pin(
        &self,
        account_id: &str,
        current_pin: &str,
    ) -> Result<(), ButterfinError> {
        let account_id = require_account_id(account_id)?;
        let Some(stored) = self.store.account_pin(account_id)? else {
            self.clear_pin_attempts(account_id)?;
            return Ok(());
        };
        if !self.verify_stored_pin(account_id, current_pin, &stored)? {
            return Err(ButterfinError::Auth {
                reason: "incorrect PIN".into(),
            });
        }
        self.store.clear_account_pin(account_id)?;
        self.clear_pin_attempts(account_id)?;
        Ok(())
    }

    pub(crate) fn verify_account_pin(
        &self,
        account_id: &str,
        pin: &str,
    ) -> Result<bool, ButterfinError> {
        let account_id = require_account_id(account_id)?;
        let Some(stored) = self.store.account_pin(account_id)? else {
            return Ok(false);
        };
        self.verify_stored_pin(account_id, pin, &stored)
    }

    #[cfg(test)]
    pub(crate) fn switch_account(
        &self,
        account_id: &str,
    ) -> Result<SessionSummary, ButterfinError> {
        self.switch_account_with_pin(account_id, None)
    }

    pub(crate) fn switch_account_with_pin(
        &self,
        account_id: &str,
        pin: Option<&str>,
    ) -> Result<SessionSummary, ButterfinError> {
        let account_id = require_account_id(account_id)?;
        if let Some(stored) = self.store.account_pin(account_id)? {
            let Some(candidate) = pin else {
                return Err(ButterfinError::Auth {
                    reason: "PIN required".into(),
                });
            };
            if !self.verify_stored_pin(account_id, candidate, &stored)? {
                return Err(ButterfinError::Auth {
                    reason: "incorrect PIN".into(),
                });
            }
        }
        let session = self.store.set_active_account(account_id)?;
        Ok(session.summary())
    }

    pub(crate) async fn discover_servers(
        &self,
        broadcast_addresses: &[String],
    ) -> Vec<DiscoveredServer> {
        let targets = resolve_broadcast_targets(broadcast_addresses);
        self.media_server.discover_servers(&targets).await
    }

    pub(crate) async fn ping(&self, server_url: &str) -> Result<ServerInfo, ButterfinError> {
        let server_url = ServerUrl::parse(server_url)?;
        self.media_server.ping(&server_url).await
    }

    pub(crate) async fn server_info(&self) -> Result<ServerInfo, ButterfinError> {
        let session = self.store.require_session()?;
        let (info, _) = execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            self.local_probe_timeout,
            |active_session| {
                let media_server = self.media_server.as_ref();
                async move { media_server.ping(&active_session.server_url).await }
            },
        )
        .await?;
        Ok(info)
    }

    pub(crate) async fn recheck_server_endpoint(
        &self,
    ) -> Result<(Option<SessionSummary>, bool), ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok((None, false));
        };
        if !session.has_dual_endpoints() {
            return Ok((Some(session.summary()), false));
        }
        let (Some(local_url), Some(remote_url)) = (&session.local_url, &session.remote_url) else {
            return Ok((Some(session.summary()), false));
        };

        let target_url = match self
            .media_server
            .probe(local_url, self.local_probe_timeout)
            .await
        {
            Ok(info) if info.id == session.server_id => local_url,
            Ok(_) | Err(_) => remote_url,
        };

        if target_url == &session.server_url {
            let current = self.store.session()?.map(|active| active.summary());
            return Ok((current, false));
        }

        let updated = self
            .store
            .set_active_server_url(&session.server_id, target_url)?;
        let changed = updated.as_ref().is_some_and(|active| {
            active.server_id == session.server_id && active.server_url != session.server_url
        });
        Ok((updated.map(|active| active.summary()), changed))
    }

    pub(crate) async fn update_server_endpoints(
        &self,
        server_id: &str,
        local_url: Option<&str>,
        remote_url: Option<&str>,
        verify_connectivity: bool,
    ) -> Result<SavedServer, ButterfinError> {
        let server_id = server_id.trim();
        if server_id.is_empty() {
            return Err(ButterfinError::InvalidInput {
                reason: "server ID cannot be empty".into(),
            });
        }
        let Some(existing) = self.store.saved_server(server_id)? else {
            return Err(ButterfinError::InvalidInput {
                reason: format!("unknown server: {server_id}"),
            });
        };

        let local = parse_optional_server_url(local_url)?;
        let remote = parse_optional_server_url(remote_url)?;
        if local.is_none() && remote.is_none() {
            return Err(ButterfinError::InvalidInput {
                reason: "at least one server URL is required".into(),
            });
        }
        if local.is_some() && local == remote {
            return Err(ButterfinError::InvalidInput {
                reason: "local and remote server URLs must be different".into(),
            });
        }

        let active_url = if verify_connectivity {
            self.verify_and_select_endpoint(server_id, local.as_ref(), remote.as_ref())
                .await?
        } else {
            select_unverified_active_endpoint(&existing, local.as_ref(), remote.as_ref())?
        };

        self.store
            .update_server_endpoints(server_id, local.as_ref(), remote.as_ref(), &active_url)
    }

    async fn verify_and_select_endpoint(
        &self,
        expected_server_id: &str,
        local: Option<&ServerUrl>,
        remote: Option<&ServerUrl>,
    ) -> Result<ServerUrl, ButterfinError> {
        match (local, remote) {
            (Some(local_url), Some(remote_url)) => {
                let (local_res, remote_res) = tokio::join!(
                    self.probe_matching_server(
                        expected_server_id,
                        local_url,
                        Some(self.local_probe_timeout),
                    ),
                    self.probe_matching_server(
                        expected_server_id,
                        remote_url,
                        Some(REMOTE_FAILOVER_PROBE_TIMEOUT),
                    ),
                );
                match (local_res, remote_res) {
                    (Ok(()), Ok(())) => Ok(local_url.clone()),
                    (Ok(()), Err(ButterfinError::Network { .. })) => Ok(local_url.clone()),
                    (Err(ButterfinError::Network { .. }), Ok(())) => Ok(remote_url.clone()),
                    (Ok(()), Err(err)) | (Err(err), Ok(())) => Err(err),
                    (Err(local_err), Err(remote_err)) => {
                        if matches!(local_err, ButterfinError::ServerMismatch { .. }) {
                            Err(local_err)
                        } else if matches!(remote_err, ButterfinError::ServerMismatch { .. }) {
                            Err(remote_err)
                        } else if !matches!(local_err, ButterfinError::Network { .. }) {
                            Err(local_err)
                        } else {
                            Err(remote_err)
                        }
                    }
                }
            }
            (Some(local_url), None) => {
                self.probe_matching_server(expected_server_id, local_url, None)
                    .await?;
                Ok(local_url.clone())
            }
            (None, Some(remote_url)) => {
                self.probe_matching_server(expected_server_id, remote_url, None)
                    .await?;
                Ok(remote_url.clone())
            }
            (None, None) => Err(ButterfinError::InvalidInput {
                reason: "at least one server URL is required".into(),
            }),
        }
    }

    async fn probe_matching_server(
        &self,
        expected_server_id: &str,
        server_url: &ServerUrl,
        timeout: Option<Duration>,
    ) -> Result<(), ButterfinError> {
        let info = match timeout {
            Some(limit) => self.media_server.probe(server_url, limit).await?,
            None => self.media_server.ping(server_url).await?,
        };
        if info.id != expected_server_id {
            return Err(ButterfinError::ServerMismatch {
                expected_server_id: expected_server_id.to_string(),
                actual_server_id: info.id,
                actual_server_name: info.server_name,
            });
        }
        Ok(())
    }

    pub(crate) async fn connect_server(
        &self,
        server_url: &str,
    ) -> Result<ServerConnectionInfo, ButterfinError> {
        let candidates = ServerUrl::connect_candidates(server_url)?;
        let mut iter = candidates.into_iter();
        let (resolved_url, info, quick_connect_enabled, public_users) =
            match (iter.next(), iter.next()) {
                (Some(single_url), None) => {
                    let (info_res, qc_res, users_res) = tokio::join!(
                        self.media_server.ping(&single_url),
                        self.media_server.quick_connect_enabled(&single_url),
                        self.media_server.public_users(&single_url),
                    );
                    let info = info_res?;
                    (
                        single_url,
                        info,
                        qc_res.unwrap_or(false),
                        users_res.unwrap_or_default(),
                    )
                }
                (Some(first), Some(second)) => {
                    let mut all_candidates = vec![first, second];
                    all_candidates.extend(iter);
                    let (resolved_url, info) =
                        self.resolve_connect_candidate(all_candidates).await?;
                    let (qc_res, users_res) = tokio::join!(
                        self.media_server.quick_connect_enabled(&resolved_url),
                        self.media_server.public_users(&resolved_url),
                    );
                    (
                        resolved_url,
                        info,
                        qc_res.unwrap_or(false),
                        users_res.unwrap_or_default(),
                    )
                }
                (None, _) => {
                    return Err(ButterfinError::InvalidUrl {
                        reason: "server URL cannot be empty".into(),
                    });
                }
            };
        Ok(ServerConnectionInfo {
            info,
            server_url: resolved_url.as_str().to_string(),
            quick_connect_enabled,
            public_users,
        })
    }

    async fn resolve_connect_candidate(
        &self,
        candidates: Vec<ServerUrl>,
    ) -> Result<(ServerUrl, ServerInfo), ButterfinError> {
        let total = candidates.len();
        let mut join_set = tokio::task::JoinSet::new();
        for (index, candidate) in candidates.iter().cloned().enumerate() {
            let media_server = Arc::clone(&self.media_server);
            join_set.spawn(async move {
                let result = media_server
                    .probe(&candidate, CONNECT_CANDIDATE_PROBE_TIMEOUT)
                    .await;
                (index, result)
            });
        }

        let mut outcomes: Vec<Option<Result<ServerInfo, ButterfinError>>> = vec![None; total];
        while let Some(joined) = join_set.join_next().await {
            if let Ok((index, result)) = joined {
                outcomes[index] = Some(result);
                for (candidate_index, slot) in outcomes.iter_mut().enumerate() {
                    match slot {
                        Some(Ok(_)) => {
                            join_set.abort_all();
                            if let Some(Ok(info)) = slot.take()
                                && let Some(resolved_url) = candidates.get(candidate_index).cloned()
                            {
                                return Ok((resolved_url, info));
                            }
                        }
                        Some(Err(_)) => continue,
                        None => break,
                    }
                }
            }
        }

        let mut first_error = None;
        for (candidate_index, slot) in outcomes.into_iter().enumerate() {
            match slot {
                Some(Ok(info)) => {
                    if let Some(resolved_url) = candidates.get(candidate_index).cloned() {
                        return Ok((resolved_url, info));
                    }
                }
                Some(Err(err)) => {
                    first_error.get_or_insert(err);
                }
                None => {}
            }
        }
        Err(first_error.unwrap_or_else(|| ButterfinError::Network {
            reason: "unable to reach server".into(),
        }))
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
        self.clear_pin_attempts(&session.account_id)?;
        let saved = self.store.session()?.unwrap_or(session);
        Ok(saved.summary())
    }

    pub(crate) async fn authorize_quick_connect(
        &self,
        code: &str,
    ) -> Result<QuickConnectAuthorizeOutcome, ButterfinError> {
        let session = self.store.require_session()?;
        let Some(normalized) = normalize_quick_connect_code(code) else {
            return Ok(QuickConnectAuthorizeOutcome::InvalidOrExpiredCode);
        };
        let fallback_url = session.server_url.clone();
        match execute_with_failover(
            self.media_server.as_ref(),
            self.store.as_ref(),
            session,
            self.local_probe_timeout,
            |active_session| {
                let media_server = self.media_server.as_ref();
                let identity = &self.identity;
                let normalized_code = normalized.as_str();
                async move {
                    media_server
                        .authorize_quick_connect(&active_session, identity, normalized_code)
                        .await
                }
            },
        )
        .await
        {
            Ok((outcome, _)) => Ok(outcome),
            Err(auth_err @ ButterfinError::Auth { .. }) => {
                let active_url = self
                    .store
                    .session()?
                    .map(|current| current.server_url)
                    .unwrap_or(fallback_url);
                if matches!(
                    self.media_server.quick_connect_enabled(&active_url).await,
                    Ok(false)
                ) {
                    Ok(QuickConnectAuthorizeOutcome::DisabledOnServer)
                } else {
                    Err(auth_err)
                }
            }
            Err(
                err @ (ButterfinError::Http { .. }
                | ButterfinError::InvalidUrl { .. }
                | ButterfinError::InvalidInput { .. }
                | ButterfinError::PermissionDenied { .. }
                | ButterfinError::NotSignedIn
                | ButterfinError::Network { .. }
                | ButterfinError::Decode { .. }
                | ButterfinError::Storage { .. }
                | ButterfinError::ServerMismatch { .. }),
            ) => Err(err),
        }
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
        self.clear_pin_attempts(&session.account_id)?;
        let saved = self.store.session()?.unwrap_or(session);
        Ok(saved.summary())
    }

    pub(crate) async fn remove_account(&self, account_id: &str) -> Result<(), ButterfinError> {
        let account_id = require_account_id(account_id)?;
        let session = self.store.account_session(account_id)?;
        self.store.remove_account(account_id)?;
        self.clear_pin_attempts(account_id)?;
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
        let sessions = self.store.remove_server(server_id)?;
        {
            let mut attempts = self.lock_pin_attempts()?;
            for session in &sessions {
                attempts.remove(&session.account_id);
            }
        }
        self.logout_sessions_best_effort(sessions).await;
        Ok(())
    }

    pub(crate) async fn sign_out(&self) -> Result<(), ButterfinError> {
        let Some(session) = self.store.session()? else {
            return Ok(());
        };
        self.store.remove_account(&session.account_id)?;
        self.clear_pin_attempts(&session.account_id)?;
        match self.logout_best_effort(&session).await {
            LogoutOutcome::Done | LogoutOutcome::Unreachable => {}
        }
        Ok(())
    }

    fn verify_stored_pin(
        &self,
        account_id: &str,
        candidate: &str,
        stored: &StoredAccountPin,
    ) -> Result<bool, ButterfinError> {
        let pending_wait = {
            let attempts = self.lock_pin_attempts()?;
            attempts
                .get(account_id)
                .and_then(|state| state.next_allowed_at)
                .map(|deadline| deadline.saturating_duration_since(Instant::now()))
                .unwrap_or(Duration::ZERO)
        };
        if !pending_wait.is_zero() {
            std::thread::sleep(pending_wait);
        }

        if pin::verify_pin(candidate, stored) {
            self.clear_pin_attempts(account_id)?;
            return Ok(true);
        }

        let mut attempts = self.lock_pin_attempts()?;
        let entry = attempts
            .entry(account_id.to_string())
            .or_insert(PinAttemptState {
                failed_attempts: 0,
                next_allowed_at: None,
            });
        entry.failed_attempts = entry.failed_attempts.saturating_add(1);
        let delay = pin_backoff_delay(self.pin_backoff_base, entry.failed_attempts);
        entry.next_allowed_at = (!delay.is_zero()).then(|| Instant::now() + delay);
        Ok(false)
    }

    fn clear_pin_attempts(&self, account_id: &str) -> Result<(), ButterfinError> {
        let mut attempts = self.lock_pin_attempts()?;
        attempts.remove(account_id);
        Ok(())
    }

    fn lock_pin_attempts(
        &self,
    ) -> Result<MutexGuard<'_, HashMap<String, PinAttemptState>>, ButterfinError> {
        self.pin_attempts
            .lock()
            .map_err(|_| ButterfinError::Storage {
                reason: "PIN attempt state lock poisoned".into(),
            })
    }

    async fn logout_best_effort(&self, session: &ActiveSession) -> LogoutOutcome {
        match tokio::time::timeout(
            self.logout_timeout,
            self.media_server.logout(session, &self.identity),
        )
        .await
        {
            Ok(result) => classify_logout_result(result),
            Err(_) => LogoutOutcome::Unreachable,
        }
    }

    async fn logout_sessions_best_effort(&self, sessions: Vec<ActiveSession>) {
        if sessions.is_empty() {
            return;
        }
        if sessions.len() == 1 {
            if let Some(session) = sessions.first() {
                match self.logout_best_effort(session).await {
                    LogoutOutcome::Done | LogoutOutcome::Unreachable => {}
                }
            }
            return;
        }

        let mut tasks = tokio::task::JoinSet::new();
        for session in sessions {
            let media_server = Arc::clone(&self.media_server);
            let identity = self.identity.clone();
            tasks.spawn(async move {
                classify_logout_result(media_server.logout(&session, &identity).await)
            });
        }

        match tokio::time::timeout(self.logout_timeout, async {
            while let Some(joined) = tasks.join_next().await {
                if matches!(joined, Ok(LogoutOutcome::Unreachable)) {
                    break;
                }
            }
        })
        .await
        {
            Ok(()) | Err(_) => {}
        }
    }
}

fn classify_logout_result(result: Result<(), ButterfinError>) -> LogoutOutcome {
    match result {
        Ok(())
        | Err(
            ButterfinError::Auth { .. }
            | ButterfinError::PermissionDenied { .. }
            | ButterfinError::Http { .. }
            | ButterfinError::Decode { .. }
            | ButterfinError::InvalidUrl { .. }
            | ButterfinError::InvalidInput { .. }
            | ButterfinError::NotSignedIn
            | ButterfinError::Storage { .. }
            | ButterfinError::ServerMismatch { .. },
        ) => LogoutOutcome::Done,
        Err(ButterfinError::Network { .. }) => LogoutOutcome::Unreachable,
    }
}

fn parse_optional_server_url(raw: Option<&str>) -> Result<Option<ServerUrl>, ButterfinError> {
    let Some(raw) = raw else {
        return Ok(None);
    };
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Ok(None);
    }
    ServerUrl::parse(trimmed).map(Some)
}

fn select_unverified_active_endpoint(
    existing: &SavedServer,
    local: Option<&ServerUrl>,
    remote: Option<&ServerUrl>,
) -> Result<ServerUrl, ButterfinError> {
    if let Some(local_url) = local
        && local_url.as_str() == existing.server_url
    {
        return Ok(local_url.clone());
    }
    if let Some(remote_url) = remote
        && remote_url.as_str() == existing.server_url
    {
        return Ok(remote_url.clone());
    }
    local
        .or(remote)
        .cloned()
        .ok_or_else(|| ButterfinError::InvalidInput {
            reason: "at least one server URL is required".into(),
        })
}

fn resolve_broadcast_targets(raw: &[String]) -> Vec<Ipv4Addr> {
    let mut seen = HashSet::new();
    let mut targets = Vec::new();
    seen.insert(Ipv4Addr::BROADCAST);
    targets.push(Ipv4Addr::BROADCAST);

    for entry in raw {
        if targets.len() >= MAX_BROADCAST_TARGETS {
            break;
        }
        let Ok(ip) = entry.trim().parse::<Ipv4Addr>() else {
            continue;
        };
        if ip.is_unspecified() || ip.is_loopback() || ip.is_multicast() {
            continue;
        }
        if seen.insert(ip) {
            targets.push(ip);
        }
    }
    targets
}

fn require_account_id(account_id: &str) -> Result<&str, ButterfinError> {
    let trimmed = account_id.trim();
    if trimmed.is_empty() {
        return Err(ButterfinError::InvalidInput {
            reason: "account ID cannot be empty".into(),
        });
    }
    Ok(trimmed)
}

fn pin_backoff_delay(base: Duration, failed_attempts: u32) -> Duration {
    if base.is_zero() || failed_attempts == 0 {
        return Duration::ZERO;
    }
    let shift = failed_attempts.saturating_sub(1).min(MAX_PIN_BACKOFF_SHIFT);
    base.saturating_mul(1u32 << shift)
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum LogoutOutcome {
    Done,
    Unreachable,
}
