#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error, uniffi::Error)]
pub enum ButterfinError {
    #[error("invalid server URL: {reason}")]
    InvalidUrl { reason: String },
    #[error("invalid input: {reason}")]
    InvalidInput { reason: String },
    #[error("authentication error: {reason}")]
    Auth { reason: String },
    #[error("permission denied: {reason}")]
    PermissionDenied { reason: String },
    #[error("not signed in")]
    NotSignedIn,
    #[error("network error: {reason}")]
    Network { reason: String },
    #[error("HTTP {status}: {reason}")]
    Http { status: u16, reason: String },
    #[error("invalid server response: {reason}")]
    Decode { reason: String },
    #[error("storage error: {reason}")]
    Storage { reason: String },
    #[error("server identity mismatch: expected {expected_server_id}, got {actual_server_id}")]
    ServerMismatch {
        expected_server_id: String,
        actual_server_id: String,
        actual_server_name: String,
    },
}

impl ButterfinError {
    pub(crate) fn is_auth(&self) -> bool {
        match self {
            Self::Auth { .. } => true,
            Self::InvalidUrl { .. }
            | Self::InvalidInput { .. }
            | Self::PermissionDenied { .. }
            | Self::NotSignedIn
            | Self::Network { .. }
            | Self::Http { .. }
            | Self::Decode { .. }
            | Self::Storage { .. }
            | Self::ServerMismatch { .. } => false,
        }
    }
}
