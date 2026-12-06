use std::collections::HashSet;
use std::io;
use std::net::{Ipv4Addr, UdpSocket};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use serde::Deserialize;

use crate::domain::{DiscoveredServer, ServerUrl};

const DISCOVERY_PORT: u16 = 7359;
const DISCOVERY_MESSAGE: &[u8] = b"who is JellyfinServer?";
const DISCOVERY_WINDOW: Duration = Duration::from_millis(1500);
const READ_TIMEOUT: Duration = Duration::from_millis(200);
const RECV_BUFFER_SIZE: usize = 2048;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
struct RawDiscoveryResponse {
    #[serde(default)]
    address: String,
    #[serde(default)]
    id: String,
    #[serde(default)]
    name: String,
}

struct CancelOnDrop(Arc<AtomicBool>);

impl Drop for CancelOnDrop {
    fn drop(&mut self) {
        self.0.store(true, Ordering::Relaxed);
    }
}

pub(super) async fn discover_servers() -> Vec<DiscoveredServer> {
    let cancelled = Arc::new(AtomicBool::new(false));
    let _cancel_guard = CancelOnDrop(Arc::clone(&cancelled));
    tokio::task::spawn_blocking(move || discover_servers_blocking(&cancelled))
        .await
        .unwrap_or_default()
}

fn discover_servers_blocking(cancelled: &AtomicBool) -> Vec<DiscoveredServer> {
    if cancelled.load(Ordering::Relaxed) {
        return Vec::new();
    }
    let Ok(socket) = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)) else {
        return Vec::new();
    };
    if socket.set_broadcast(true).is_err() {
        return Vec::new();
    }
    if socket
        .send_to(DISCOVERY_MESSAGE, (Ipv4Addr::BROADCAST, DISCOVERY_PORT))
        .is_err()
    {
        return Vec::new();
    }

    let deadline = Instant::now() + DISCOVERY_WINDOW;
    let mut buf = [0u8; RECV_BUFFER_SIZE];
    let mut discovered = Vec::new();

    while let Some(remaining) = deadline.checked_duration_since(Instant::now()) {
        if cancelled.load(Ordering::Relaxed) || remaining.is_zero() {
            break;
        }
        let timeout = remaining.min(READ_TIMEOUT);
        if socket.set_read_timeout(Some(timeout)).is_err() {
            break;
        }
        match socket.recv_from(&mut buf) {
            Ok((len, _addr)) => {
                if let Some(server) = parse_discovery_payload(&buf[..len]) {
                    discovered.push(server);
                }
            }
            Err(err)
                if matches!(
                    err.kind(),
                    io::ErrorKind::WouldBlock
                        | io::ErrorKind::TimedOut
                        | io::ErrorKind::Interrupted
                ) => {}
            Err(_) => break,
        }
    }

    deduplicate_servers(discovered)
}

fn parse_discovery_payload(bytes: &[u8]) -> Option<DiscoveredServer> {
    let raw: RawDiscoveryResponse = serde_json::from_slice(bytes).ok()?;
    let url = ServerUrl::parse(&raw.address).ok()?.as_str().to_string();
    let id = raw.id.trim();
    if id.is_empty() {
        return None;
    }
    let name = raw.name.trim();
    let name = if name.is_empty() {
        url.clone()
    } else {
        name.to_string()
    };
    Some(DiscoveredServer {
        id: id.to_string(),
        name,
        url,
    })
}

fn deduplicate_servers(
    servers: impl IntoIterator<Item = DiscoveredServer>,
) -> Vec<DiscoveredServer> {
    let mut seen_ids = HashSet::new();
    let mut seen_urls = HashSet::new();
    let mut unique = Vec::new();

    for server in servers {
        let normalized_url = server.url.to_ascii_lowercase();
        if seen_ids.contains(&server.id) || seen_urls.contains(&normalized_url) {
            continue;
        }
        seen_ids.insert(server.id.clone());
        seen_urls.insert(normalized_url);
        unique.push(server);
    }

    unique.sort_by(|a, b| {
        a.name
            .to_ascii_lowercase()
            .cmp(&b.name.to_ascii_lowercase())
            .then_with(|| a.name.cmp(&b.name))
            .then_with(|| a.url.cmp(&b.url))
    });
    unique
}

#[cfg(test)]
mod tests {
    use serde_json::json;

    use super::*;

    #[test]
    fn parses_valid_discovery_payload_and_rejects_malformed() {
        let payload = json!({
            "Address": "http://192.168.1.50:8096/",
            "Id": "srv-1",
            "Name": " Living Room Jellyfin "
        })
        .to_string();

        assert_eq!(
            parse_discovery_payload(payload.as_bytes()),
            Some(DiscoveredServer {
                id: "srv-1".into(),
                name: "Living Room Jellyfin".into(),
                url: "http://192.168.1.50:8096".into(),
            })
        );

        let fallback_name = json!({
            "Address": "https://jellyfin.lan",
            "Id": "srv-2",
            "Name": "   "
        })
        .to_string();
        assert_eq!(
            parse_discovery_payload(fallback_name.as_bytes()),
            Some(DiscoveredServer {
                id: "srv-2".into(),
                name: "https://jellyfin.lan".into(),
                url: "https://jellyfin.lan".into(),
            })
        );

        assert_eq!(parse_discovery_payload(b"not-json"), None);
        assert_eq!(
            parse_discovery_payload(
                json!({ "Address": "192.168.1.50:8096", "Id": "srv-3", "Name": "No Scheme" })
                    .to_string()
                    .as_bytes()
            ),
            None
        );
        assert_eq!(
            parse_discovery_payload(
                json!({ "Address": "http://192.168.1.50:8096", "Id": "  ", "Name": "Missing Id" })
                    .to_string()
                    .as_bytes()
            ),
            None
        );
    }

    #[test]
    fn deduplicates_servers_by_id_and_url_and_sorts_by_name() {
        let deduped = deduplicate_servers(vec![
            DiscoveredServer {
                id: "srv-b".into(),
                name: "Zeta Media".into(),
                url: "http://192.168.1.20:8096".into(),
            },
            DiscoveredServer {
                id: "srv-a".into(),
                name: "Alpha Server".into(),
                url: "http://192.168.1.10:8096".into(),
            },
            DiscoveredServer {
                id: "srv-a".into(),
                name: "Alpha Duplicate ID".into(),
                url: "http://192.168.1.11:8096".into(),
            },
            DiscoveredServer {
                id: "srv-c".into(),
                name: "Duplicate URL".into(),
                url: "HTTP://192.168.1.20:8096".into(),
            },
        ]);

        assert_eq!(
            deduped,
            vec![
                DiscoveredServer {
                    id: "srv-a".into(),
                    name: "Alpha Server".into(),
                    url: "http://192.168.1.10:8096".into(),
                },
                DiscoveredServer {
                    id: "srv-b".into(),
                    name: "Zeta Media".into(),
                    url: "http://192.168.1.20:8096".into(),
                },
            ]
        );
    }
}
