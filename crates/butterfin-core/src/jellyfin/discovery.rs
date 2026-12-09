use std::collections::HashSet;
use std::io;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, UdpSocket};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

use serde::Deserialize;

use crate::domain::{DiscoveredServer, ServerUrl};

const DISCOVERY_PORT: u16 = 7359;
const DISCOVERY_MESSAGE: &[u8] = b"Who is JellyfinServer?";
const DISCOVERY_WINDOW: Duration = Duration::from_millis(2_000);
const RETRY_PROBE_INTERVAL: Duration = Duration::from_millis(650);
const READ_TIMEOUT: Duration = Duration::from_millis(200);
const RECV_BUFFER_SIZE: usize = 2048;

#[derive(Debug, Deserialize)]
#[serde(rename_all = "PascalCase")]
struct RawDiscoveryResponse {
    #[serde(default)]
    address: Option<String>,
    #[serde(default)]
    id: Option<String>,
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    endpoint_address: Option<String>,
}

struct CancelOnDrop(Arc<AtomicBool>);

impl Drop for CancelOnDrop {
    fn drop(&mut self) {
        self.0.store(true, Ordering::Relaxed);
    }
}

pub(super) async fn discover_servers(broadcast_targets: &[Ipv4Addr]) -> Vec<DiscoveredServer> {
    let targets = if broadcast_targets.is_empty() {
        vec![Ipv4Addr::BROADCAST]
    } else {
        broadcast_targets.to_vec()
    };
    let cancelled = Arc::new(AtomicBool::new(false));
    let _cancel_guard = CancelOnDrop(Arc::clone(&cancelled));
    tokio::task::spawn_blocking(move || discover_servers_blocking(&cancelled, &targets))
        .await
        .unwrap_or_default()
}

fn send_discovery_probes(socket: &UdpSocket, targets: &[Ipv4Addr]) -> bool {
    let mut sent_any = false;
    for &target in targets {
        if socket
            .send_to(DISCOVERY_MESSAGE, (target, DISCOVERY_PORT))
            .is_ok()
        {
            sent_any = true;
        }
    }
    sent_any
}

fn discover_servers_blocking(
    cancelled: &AtomicBool,
    targets: &[Ipv4Addr],
) -> Vec<DiscoveredServer> {
    if cancelled.load(Ordering::Relaxed) {
        return Vec::new();
    }
    let Ok(socket) = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)) else {
        return Vec::new();
    };
    if socket.set_broadcast(true).is_err() {
        return Vec::new();
    }
    if !send_discovery_probes(&socket, targets) {
        return Vec::new();
    }

    let start = Instant::now();
    let deadline = start + DISCOVERY_WINDOW;
    let retry_at = start + RETRY_PROBE_INTERVAL;
    let mut retried = false;
    let mut buf = [0u8; RECV_BUFFER_SIZE];
    let mut discovered = Vec::new();

    while let Some(remaining) = deadline.checked_duration_since(Instant::now()) {
        if cancelled.load(Ordering::Relaxed) || remaining.is_zero() {
            break;
        }
        if !retried && Instant::now() >= retry_at {
            retried = true;
            send_discovery_probes(&socket, targets);
        }
        let timeout = remaining.min(READ_TIMEOUT);
        if socket.set_read_timeout(Some(timeout)).is_err() {
            break;
        }
        match socket.recv_from(&mut buf) {
            Ok((len, addr)) => {
                if let Some(server) = parse_discovery_payload(&buf[..len], addr.ip()) {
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

fn parse_discovery_payload(bytes: &[u8], source_ip: IpAddr) -> Option<DiscoveredServer> {
    let trimmed = trim_datagram_bytes(bytes);
    let raw: RawDiscoveryResponse = serde_json::from_slice(trimmed).ok()?;
    let id = raw.id.as_deref().unwrap_or("").trim();
    if id.is_empty() {
        return None;
    }
    let url = resolve_discovered_url(
        raw.address.as_deref(),
        raw.endpoint_address.as_deref(),
        source_ip,
    )?;
    let name = raw.name.as_deref().unwrap_or("").trim();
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

fn trim_datagram_bytes(mut bytes: &[u8]) -> &[u8] {
    while let Some(&first) = bytes.first() {
        if first == 0 || first.is_ascii_whitespace() {
            bytes = &bytes[1..];
        } else {
            break;
        }
    }
    while let Some(&last) = bytes.last() {
        if last == 0 || last.is_ascii_whitespace() {
            bytes = &bytes[..bytes.len() - 1];
        } else {
            break;
        }
    }
    bytes
}

fn resolve_discovered_url(
    address: Option<&str>,
    endpoint_address: Option<&str>,
    source_ip: IpAddr,
) -> Option<String> {
    let mut saw_non_empty = false;
    for raw in [address, endpoint_address]
        .into_iter()
        .flatten()
        .map(str::trim)
        .filter(|value| !value.is_empty())
    {
        saw_non_empty = true;
        let normalized = if raw.contains("://") {
            raw.to_string()
        } else {
            format!("http://{raw}")
        };
        if let Ok(parsed) = ServerUrl::parse(&normalized) {
            return Some(replace_unroutable_host(parsed.as_str(), source_ip));
        }
    }

    if saw_non_empty || source_ip.is_unspecified() || source_ip.is_loopback() {
        return None;
    }
    let host = match source_ip {
        IpAddr::V4(v4) => v4.to_string(),
        IpAddr::V6(v6) => format!("[{v6}]"),
    };
    let parsed = ServerUrl::parse(&format!("http://{host}:8096")).ok()?;
    Some(replace_unroutable_host(parsed.as_str(), source_ip))
}

fn replace_unroutable_host(url: &str, source_ip: IpAddr) -> String {
    if source_ip.is_unspecified() || source_ip.is_loopback() {
        return url.to_string();
    }
    let Some((scheme, rest)) = url.split_once("://") else {
        return url.to_string();
    };
    let split_idx = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let (authority, suffix) = rest.split_at(split_idx);
    let (userinfo, host_port) = match authority.rsplit_once('@') {
        Some((userinfo, host_port)) => (Some(userinfo), host_port),
        None => (None, authority),
    };
    let (host, port_suffix) = if let Some(bracketed) = host_port.strip_prefix('[') {
        let Some((inner, after_bracket)) = bracketed.split_once(']') else {
            return url.to_string();
        };
        (inner.split('%').next().unwrap_or(""), after_bracket)
    } else if let Some((host, _)) = host_port.split_once(':') {
        (host, &host_port[host.len()..])
    } else {
        (host_port, "")
    };

    let unroutable = host.eq_ignore_ascii_case("localhost")
        || host
            .parse::<Ipv4Addr>()
            .is_ok_and(|ip| ip.is_unspecified() || ip.is_loopback())
        || host
            .parse::<Ipv6Addr>()
            .is_ok_and(|ip| ip.is_unspecified() || ip.is_loopback());
    if !unroutable {
        return url.to_string();
    }

    let replacement_host = match source_ip {
        IpAddr::V4(v4) => v4.to_string(),
        IpAddr::V6(v6) => format!("[{v6}]"),
    };
    let mut rewritten = String::with_capacity(url.len() + 16);
    rewritten.push_str(scheme);
    rewritten.push_str("://");
    if let Some(userinfo) = userinfo {
        rewritten.push_str(userinfo);
        rewritten.push('@');
    }
    rewritten.push_str(&replacement_host);
    rewritten.push_str(port_suffix);
    rewritten.push_str(suffix);
    rewritten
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
        super::cmp_ascii_case_insensitive(&a.name, &b.name)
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
        let sender = IpAddr::V4(Ipv4Addr::new(192, 168, 1, 50));
        let payload = json!({
            "Address": "http://192.168.1.50:8096/",
            "Id": "srv-1",
            "Name": " Living Room Jellyfin ",
            "EndpointAddress": null
        })
        .to_string();

        assert_eq!(
            parse_discovery_payload(payload.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-1".into(),
                name: "Living Room Jellyfin".into(),
                url: "http://192.168.1.50:8096".into(),
            })
        );

        let fallback_name = json!({
            "Address": "https://jellyfin.lan",
            "Id": "srv-2",
            "Name": null
        })
        .to_string();
        assert_eq!(
            parse_discovery_payload(fallback_name.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-2".into(),
                name: "https://jellyfin.lan".into(),
                url: "https://jellyfin.lan".into(),
            })
        );

        let no_scheme = format!(
            "{}\0\0",
            json!({ "Address": "192.168.1.50:8096", "Id": "srv-3", "Name": "No Scheme" })
        );
        assert_eq!(
            parse_discovery_payload(no_scheme.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-3".into(),
                name: "No Scheme".into(),
                url: "http://192.168.1.50:8096".into(),
            })
        );

        let docker_wildcard = json!({
            "Address": "http://0.0.0.0:8096/jellyfin/",
            "Id": "srv-4",
            "Name": "Docker"
        })
        .to_string();
        assert_eq!(
            parse_discovery_payload(docker_wildcard.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-4".into(),
                name: "Docker".into(),
                url: "http://192.168.1.50:8096/jellyfin".into(),
            })
        );

        let endpoint_fallback = json!({
            "Address": "bad host name",
            "EndpointAddress": "192.168.1.60:8096",
            "Id": "srv-5",
            "Name": "Endpoint"
        })
        .to_string();
        assert_eq!(
            parse_discovery_payload(endpoint_fallback.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-5".into(),
                name: "Endpoint".into(),
                url: "http://192.168.1.60:8096".into(),
            })
        );

        let sender_fallback = json!({
            "Address": "",
            "EndpointAddress": null,
            "Id": "srv-7",
            "Name": "Sender Only"
        })
        .to_string();
        assert_eq!(
            parse_discovery_payload(sender_fallback.as_bytes(), sender),
            Some(DiscoveredServer {
                id: "srv-7".into(),
                name: "Sender Only".into(),
                url: "http://192.168.1.50:8096".into(),
            })
        );

        assert_eq!(parse_discovery_payload(b"not-json", sender), None);
        assert_eq!(
            parse_discovery_payload(
                json!({ "Address": "http://192.168.1.50:8096", "Id": "  ", "Name": "Missing Id" })
                    .to_string()
                    .as_bytes(),
                sender
            ),
            None
        );
        assert_eq!(
            parse_discovery_payload(
                json!({ "Address": "bad host name", "Id": "srv-6", "Name": "Malformed" })
                    .to_string()
                    .as_bytes(),
                sender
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
