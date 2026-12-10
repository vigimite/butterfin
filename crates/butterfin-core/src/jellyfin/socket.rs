use std::collections::HashMap;
use std::future::Future;
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use futures_util::{SinkExt, StreamExt};
use reqwest_websocket::{Bytes, Message, WebSocket};
use serde::Deserialize;
use tokio::sync::{Notify, mpsc, watch};
use tokio::task::JoinHandle;
use tokio::time::{Instant, sleep, sleep_until, timeout};

use crate::domain::presentation::ticks_to_ms;
use crate::domain::{
    ButterfinError, DeviceIdentity, LocalStore, MediaServer, RemoteGeneralCommand,
    RemotePlaystateCommand, ServerPushEvent, SubtitleSelection,
};

use super::JellyfinServer;
use super::client::{append_query, build_auth_header};

const KEEP_ALIVE_JSON: &str = "{\"MessageType\":\"KeepAlive\"}";

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum SocketDirective {
    ForceKeepAlive { timeout_seconds: u64 },
    KeepAlive,
    Push(ServerPushEvent),
    Ignore,
}

#[derive(Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawEnvelope {
    message_type: String,
    data: Option<serde_json::Value>,
}

#[derive(Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawPlayData {
    play_command: Option<String>,
    item_ids: Option<Vec<String>>,
    start_index: Option<i64>,
    start_position_ticks: Option<i64>,
    audio_stream_index: Option<i32>,
    subtitle_stream_index: Option<i32>,
    media_source_id: Option<String>,
}

#[derive(Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawPlaystateData {
    command: String,
    seek_position_ticks: Option<i64>,
}

#[derive(Default, Deserialize)]
#[serde(default, rename_all = "PascalCase")]
struct RawGeneralCommandData {
    name: String,
    arguments: HashMap<String, serde_json::Value>,
}

fn parse_general_command_index(arguments: &HashMap<String, serde_json::Value>) -> Option<i32> {
    let raw = arguments
        .iter()
        .find(|(k, _)| k.trim().eq_ignore_ascii_case("index"))
        .map(|(_, v)| v)?;
    raw.as_i64()
        .and_then(|v| i32::try_from(v).ok())
        .or_else(|| raw.as_str().and_then(|s| s.trim().parse::<i32>().ok()))
}

pub(crate) fn build_socket_url(
    base_url: &str,
    access_token: &str,
    device_id: &str,
) -> Result<String, ButterfinError> {
    let trimmed = base_url.trim().trim_end_matches('/');
    let (scheme, rest) = match trimmed.split_once("://") {
        Some((s, r)) if s.eq_ignore_ascii_case("https") => ("wss://", r),
        Some((s, r)) if s.eq_ignore_ascii_case("http") => ("ws://", r),
        _ => {
            return Err(ButterfinError::InvalidUrl {
                reason: "server URL must start with http:// or https://".into(),
            });
        }
    };
    let host = rest.split(['/', '?', '#']).next().unwrap_or("");
    if host.is_empty() || host.starts_with(':') {
        return Err(ButterfinError::InvalidUrl {
            reason: "server URL is missing a host".into(),
        });
    }
    let (token, device) = (access_token.trim(), device_id.trim());
    if token.is_empty() || device.is_empty() {
        return Err(ButterfinError::InvalidInput {
            reason: "access token and device ID cannot be empty".into(),
        });
    }
    let path = rest
        .split(['?', '#'])
        .next()
        .unwrap_or(rest)
        .trim_end_matches('/');
    Ok(append_query(
        &format!("{scheme}{path}/socket"),
        &[("api_key", token), ("deviceId", device)],
    ))
}

pub(crate) fn parse_socket_message(text: &str) -> SocketDirective {
    let Ok(env) = serde_json::from_str::<RawEnvelope>(text) else {
        return SocketDirective::Ignore;
    };
    let trim = |s: &str| (!s.trim().is_empty()).then(|| s.trim().to_owned());
    let ticks_ms = |t: Option<i64>| t.and_then(|v| u64::try_from(v).ok()).map(ticks_to_ms);
    match env.message_type.trim().to_ascii_lowercase().as_str() {
        "forcekeepalive" => env
            .data
            .as_ref()
            .and_then(|v| {
                v.as_u64()
                    .or_else(|| {
                        v.as_f64()
                            .filter(|n| n.is_finite() && *n >= 0.0)
                            .map(|n| n.round() as u64)
                    })
                    .or_else(|| v.as_str().and_then(|s| s.trim().parse().ok()))
            })
            .map_or(SocketDirective::Ignore, |timeout_seconds| {
                SocketDirective::ForceKeepAlive { timeout_seconds }
            }),
        "keepalive" => SocketDirective::KeepAlive,
        "play" => {
            let Some(play) = env
                .data
                .and_then(|v| serde_json::from_value::<RawPlayData>(v).ok())
            else {
                return SocketDirective::Ignore;
            };
            if let Some(cmd) = play.play_command.as_deref().map(str::trim)
                && !cmd.is_empty()
                && !cmd.eq_ignore_ascii_case("playnow")
            {
                return SocketDirective::Ignore;
            }
            let item_ids = play.item_ids.unwrap_or_default();
            let start_idx = play
                .start_index
                .and_then(|i| usize::try_from(i).ok())
                .unwrap_or(0);
            let Some(item_id) = item_ids
                .get(start_idx)
                .and_then(|s| trim(s))
                .or_else(|| item_ids.iter().find_map(|s| trim(s)))
            else {
                return SocketDirective::Ignore;
            };
            SocketDirective::Push(ServerPushEvent::RemotePlay {
                item_id,
                start_position_ms: ticks_ms(play.start_position_ticks),
                audio_stream_index: play.audio_stream_index,
                subtitle_stream_index: play.subtitle_stream_index,
                media_source_id: play.media_source_id.as_deref().and_then(trim),
            })
        }
        "playstate" => {
            let Some(ps) = env
                .data
                .and_then(|v| serde_json::from_value::<RawPlaystateData>(v).ok())
            else {
                return SocketDirective::Ignore;
            };
            let Some(command) = RemotePlaystateCommand::from_jellyfin_str(&ps.command) else {
                return SocketDirective::Ignore;
            };
            SocketDirective::Push(ServerPushEvent::RemotePlaystate {
                command,
                seek_position_ms: ticks_ms(ps.seek_position_ticks),
            })
        }
        "generalcommand" => {
            let Some(cmd) = env
                .data
                .and_then(|v| serde_json::from_value::<RawGeneralCommandData>(v).ok())
            else {
                return SocketDirective::Ignore;
            };
            let Some(index) = parse_general_command_index(&cmd.arguments) else {
                return SocketDirective::Ignore;
            };
            match cmd.name.trim().to_ascii_lowercase().as_str() {
                "setaudiostreamindex" => {
                    u32::try_from(index)
                        .ok()
                        .map_or(SocketDirective::Ignore, |index| {
                            SocketDirective::Push(ServerPushEvent::RemoteCommand {
                                command: RemoteGeneralCommand::SetAudioStreamIndex { index },
                            })
                        })
                }
                "setsubtitlestreamindex" => {
                    let selection = u32::try_from(index)
                        .ok()
                        .map_or(SubtitleSelection::Off, |index| SubtitleSelection::Track {
                            index,
                        });
                    SocketDirective::Push(ServerPushEvent::RemoteCommand {
                        command: RemoteGeneralCommand::SetSubtitleStreamIndex { selection },
                    })
                }
                _ => SocketDirective::Ignore,
            }
        }
        _ => SocketDirective::Ignore,
    }
}

pub(crate) fn backoff_delay_ms(attempt: u32, jitter_seed: u64) -> u64 {
    let base = 1_000u64.saturating_mul(1u64 << attempt.min(5)).min(30_000);
    let span = base / 5;
    base.saturating_sub(span / 2)
        .saturating_add(jitter_seed % span.saturating_add(1))
        .clamp(1_000, 30_000)
}

type SocketEventItem = Result<ServerPushEvent, ButterfinError>;

struct ActiveSocket {
    shutdown_tx: watch::Sender<bool>,
    reconnect: Arc<Notify>,
    task: JoinHandle<()>,
    receiver: Arc<tokio::sync::Mutex<mpsc::Receiver<SocketEventItem>>>,
}

pub(crate) struct RemoteSocketManager {
    active: Mutex<Option<ActiveSocket>>,
}

impl Drop for RemoteSocketManager {
    fn drop(&mut self) {
        self.disconnect();
    }
}

impl RemoteSocketManager {
    pub(crate) fn new() -> Self {
        Self {
            active: Mutex::new(None),
        }
    }

    pub(crate) async fn connect<S: LocalStore + 'static>(
        &self,
        server: Arc<JellyfinServer>,
        store: Arc<S>,
        identity: DeviceIdentity,
    ) -> Result<(), ButterfinError> {
        let prev = self.active.lock().unwrap_or_else(|p| p.into_inner()).take();
        if let Some(prev) = prev {
            stop_active_gracefully(prev).await;
        }
        let (event_tx, event_rx) = mpsc::channel(32);
        let (shutdown_tx, shutdown_rx) = watch::channel(false);
        let reconnect = Arc::new(Notify::new());
        let task = tokio::runtime::Handle::current().spawn(run_supervisor(
            server,
            store,
            identity,
            event_tx,
            shutdown_rx,
            Arc::clone(&reconnect),
        ));
        let next = ActiveSocket {
            shutdown_tx,
            reconnect,
            task,
            receiver: Arc::new(tokio::sync::Mutex::new(event_rx)),
        };
        if let Some(raced) = self
            .active
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .replace(next)
        {
            raced.shutdown_tx.send_modify(|f| *f = true);
            raced.task.abort();
        }
        Ok(())
    }

    pub(crate) fn disconnect(&self) {
        if let Some(prev) = self.active.lock().unwrap_or_else(|p| p.into_inner()).take() {
            prev.shutdown_tx.send_modify(|f| *f = true);
            prev.task.abort();
        }
    }

    pub(crate) async fn disconnect_gracefully(&self) {
        let prev = self.active.lock().unwrap_or_else(|p| p.into_inner()).take();
        if let Some(prev) = prev {
            stop_active_gracefully(prev).await;
        }
    }

    pub(crate) fn reconnect(&self) {
        let notify = self
            .active
            .lock()
            .unwrap_or_else(|p| p.into_inner())
            .as_ref()
            .map(|a| Arc::clone(&a.reconnect));
        if let Some(notify) = notify {
            notify.notify_one();
        }
    }

    pub(crate) async fn next_event(&self) -> Result<Option<ServerPushEvent>, ButterfinError> {
        let (receiver, mut shutdown_rx) = {
            let guard = self.active.lock().unwrap_or_else(|p| p.into_inner());
            let Some(active) = guard.as_ref() else {
                return Ok(None);
            };
            (Arc::clone(&active.receiver), active.shutdown_tx.subscribe())
        };
        if *shutdown_rx.borrow() {
            return Ok(None);
        }
        let mut rx = receiver.lock().await;
        tokio::select! {
            biased;
            () = wait_shutdown(&mut shutdown_rx) => Ok(None),
            item = rx.recv() => item.transpose(),
        }
    }
}

async fn stop_active_gracefully(mut active: ActiveSocket) {
    active.shutdown_tx.send_modify(|f| *f = true);
    if timeout(Duration::from_millis(600), &mut active.task)
        .await
        .is_err()
    {
        active.task.abort();
    }
}

async fn close_quietly(ws: &mut WebSocket) {
    match timeout(
        Duration::from_millis(400),
        ws.send(Message::Close {
            code: reqwest_websocket::CloseCode::Normal,
            reason: String::new(),
        }),
    )
    .await
    {
        Ok(Ok(())) | Ok(Err(_)) | Err(_) => {}
    }
}

fn send_auth_error(event_tx: &mpsc::Sender<SocketEventItem>, err: ButterfinError) {
    match event_tx.try_send(Err(err)) {
        Ok(()) | Err(_) => {}
    }
}

async fn wait_shutdown(rx: &mut watch::Receiver<bool>) {
    if !*rx.borrow() {
        match rx.changed().await {
            Ok(()) | Err(_) => {}
        }
    }
}

enum LoopExit {
    Stop,
    Reconnect,
    Backoff,
}

async fn race<T>(
    shutdown: &mut watch::Receiver<bool>,
    reconnect: &Notify,
    fut: impl Future<Output = T>,
) -> Result<T, LoopExit> {
    tokio::select! {
        biased;
        () = wait_shutdown(shutdown) => Err(LoopExit::Stop),
        () = reconnect.notified() => Err(LoopExit::Reconnect),
        val = fut => Ok(val),
    }
}

async fn send_frame(
    ws: &mut WebSocket,
    msg: Message,
    shutdown: &mut watch::Receiver<bool>,
    reconnect: &Notify,
) -> Result<(), LoopExit> {
    match race(
        shutdown,
        reconnect,
        timeout(Duration::from_secs(10), ws.send(msg)),
    )
    .await?
    {
        Ok(Ok(())) => Ok(()),
        Ok(Err(_)) | Err(_) => Err(LoopExit::Backoff),
    }
}

async fn run_supervisor<S: LocalStore + 'static>(
    server: Arc<JellyfinServer>,
    store: Arc<S>,
    identity: DeviceIdentity,
    event_tx: mpsc::Sender<SocketEventItem>,
    mut shutdown: watch::Receiver<bool>,
    reconnect: Arc<Notify>,
) {
    let (mut attempt, mut seed, mut failed_over) = (0u32, 0u64, false);
    let id_hash = identity
        .device_id
        .bytes()
        .fold(0xcbf29ce484222325u64, |h, b| {
            (h ^ u64::from(b)).wrapping_mul(0x100000001b3)
        });

    while !*shutdown.borrow() && !event_tx.is_closed() {
        let step: Result<(), LoopExit> = async {
            let session = match store.session() {
                Ok(Some(s)) => s,
                Ok(None) => return Err(LoopExit::Stop),
                Err(_) => return Err(LoopExit::Backoff),
            };
            let url = build_socket_url(
                session.server_url.as_str(),
                &session.access_token,
                &identity.device_id,
            )
            .map_err(|_| LoopExit::Stop)?;
            let auth = build_auth_header(&identity, Some(&session.access_token));
            let mut ws = match race(&mut shutdown, &reconnect, server.open_websocket(&url, &auth))
                .await?
            {
                Ok(ws) => ws,
                Err(err) if err.is_auth() => {
                    send_auth_error(&event_tx, err);
                    return Err(LoopExit::Stop);
                }
                Err(_) => {
                    if !failed_over
                        && let Some((alt_url, _)) = session.alternate_endpoint()
                        && let Ok(info) = race(
                            &mut shutdown,
                            &reconnect,
                            server.probe(&alt_url, Duration::from_secs(2)),
                        )
                        .await?
                        && info.id == session.server_id
                        && store
                            .set_active_server_url(&session.server_id, &alt_url)
                            .is_ok()
                    {
                        failed_over = true;
                        return Err(LoopExit::Reconnect);
                    }
                    return Err(LoopExit::Backoff);
                }
            };

            match race(
                &mut shutdown,
                &reconnect,
                timeout(
                    Duration::from_secs(5),
                    server.report_capabilities(&session, &identity),
                ),
            )
            .await
            {
                Ok(Ok(Ok(()))) => {
                    attempt = 0;
                    failed_over = false;
                }
                Ok(Ok(Err(err))) if err.is_auth() => {
                    close_quietly(&mut ws).await;
                    send_auth_error(&event_tx, err);
                    return Err(LoopExit::Stop);
                }
                Ok(Ok(Err(_)) | Err(_)) => {
                    close_quietly(&mut ws).await;
                    return Err(LoopExit::Backoff);
                }
                Err(exit) => {
                    close_quietly(&mut ws).await;
                    return Err(exit);
                }
            }

            let (mut keep_alive, mut last_rx) = (30u64, Instant::now());
            let mut next_ka = last_rx + Duration::from_secs(15);
            while !*shutdown.borrow() && !event_tx.is_closed() {
                let watchdog = last_rx + Duration::from_secs(keep_alive.saturating_mul(2));
                tokio::select! {
                    biased;
                    () = wait_shutdown(&mut shutdown) => {
                        close_quietly(&mut ws).await;
                        return Err(LoopExit::Stop);
                    }
                    () = reconnect.notified() => {
                        failed_over = false;
                        close_quietly(&mut ws).await;
                        return Err(LoopExit::Reconnect);
                    }
                    () = sleep_until(watchdog) => return Err(LoopExit::Backoff),
                    () = sleep_until(next_ka) => {
                        send_frame(&mut ws, Message::Text(KEEP_ALIVE_JSON.into()), &mut shutdown, &reconnect).await?;
                        send_frame(&mut ws, Message::Ping(Bytes::new()), &mut shutdown, &reconnect).await?;
                        next_ka = Instant::now() + Duration::from_secs((keep_alive / 2).max(1));
                    }
                    incoming = ws.next() => match incoming {
                        Some(Ok(msg)) => {
                            last_rx = Instant::now();
                            match msg {
                                Message::Text(text) => match parse_socket_message(&text) {
                                    SocketDirective::ForceKeepAlive { timeout_seconds } => {
                                        keep_alive = timeout_seconds.clamp(10, 120);
                                        send_frame(&mut ws, Message::Text(KEEP_ALIVE_JSON.into()), &mut shutdown, &reconnect).await?;
                                        next_ka = Instant::now() + Duration::from_secs((keep_alive / 2).max(1));
                                    }
                                    SocketDirective::KeepAlive | SocketDirective::Ignore => {}
                                    SocketDirective::Push(ev) => {
                                        if race(&mut shutdown, &reconnect, event_tx.send(Ok(ev))).await?.is_err() {
                                            close_quietly(&mut ws).await;
                                            return Err(LoopExit::Stop);
                                        }
                                    }
                                },
                                Message::Binary(_) | Message::Ping(_) | Message::Pong(_) => {}
                                Message::Close { .. } => return Err(LoopExit::Backoff),
                            }
                        }
                        Some(Err(_)) | None => return Err(LoopExit::Backoff),
                    },
                }
            }
            close_quietly(&mut ws).await;
            Err(LoopExit::Stop)
        }
        .await;

        match step {
            Ok(()) | Err(LoopExit::Stop) => break,
            Err(LoopExit::Reconnect) => attempt = 0,
            Err(LoopExit::Backoff) => {
                seed = seed.wrapping_add(1);
                let nanos = SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .map_or(0, |d| u64::from(d.subsec_nanos()));
                let delay = backoff_delay_ms(
                    attempt,
                    nanos ^ id_hash ^ seed.wrapping_mul(0x9e3779b97f4a7c15),
                );
                attempt = attempt.saturating_add(1);
                match race(
                    &mut shutdown,
                    &reconnect,
                    sleep(Duration::from_millis(delay)),
                )
                .await
                {
                    Ok(()) => failed_over = false,
                    Err(LoopExit::Reconnect) => {
                        attempt = 0;
                        failed_over = false;
                    }
                    Err(LoopExit::Stop | LoopExit::Backoff) => break,
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builds_url_parses_frames_and_clamps_backoff() {
        assert_eq!(
            build_socket_url("https://media.example.com/jf/", "tok+1/2=3", "dev id#4").unwrap(),
            "wss://media.example.com/jf/socket?api_key=tok%2B1%2F2%3D3&deviceId=dev%20id%234"
        );
        assert_eq!(
            build_socket_url("HTTP://192.168.1.50:8096", "abc", "dev-1").unwrap(),
            "ws://192.168.1.50:8096/socket?api_key=abc&deviceId=dev-1"
        );
        assert!(matches!(
            build_socket_url("ftp://jf.local", "a", "d"),
            Err(ButterfinError::InvalidUrl { .. })
        ));
        assert!(matches!(
            build_socket_url("https://", "a", "d"),
            Err(ButterfinError::InvalidUrl { .. })
        ));
        assert!(matches!(
            build_socket_url("https://jf.local", " ", "d"),
            Err(ButterfinError::InvalidInput { .. })
        ));

        assert_eq!(
            parse_socket_message(r#"{"MessageType":"ForceKeepAlive","Data":60}"#),
            SocketDirective::ForceKeepAlive {
                timeout_seconds: 60
            }
        );
        assert_eq!(
            parse_socket_message(r#"{"MessageType":"KeepAlive"}"#),
            SocketDirective::KeepAlive
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"Play","Data":{"ItemIds":["m0","m1"],"StartIndex":1,"StartPositionTicks":1250000000,"AudioStreamIndex":2,"SubtitleStreamIndex":-1,"MediaSourceId":" src-42 "}}"#
            ),
            SocketDirective::Push(ServerPushEvent::RemotePlay {
                item_id: "m1".into(),
                start_position_ms: Some(125_000),
                audio_stream_index: Some(2),
                subtitle_stream_index: Some(-1),
                media_source_id: Some("src-42".into()),
            })
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"Playstate","Data":{"Command":"seek","SeekPositionTicks":420000000}}"#
            ),
            SocketDirective::Push(ServerPushEvent::RemotePlaystate {
                command: RemotePlaystateCommand::Seek,
                seek_position_ms: Some(42_000),
            })
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"GeneralCommand","Data":{"Name":"SetAudioStreamIndex","Arguments":{"Index":"2"}}}"#
            ),
            SocketDirective::Push(ServerPushEvent::RemoteCommand {
                command: RemoteGeneralCommand::SetAudioStreamIndex { index: 2 },
            })
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"GeneralCommand","Data":{"Name":"SetSubtitleStreamIndex","Arguments":{"index":-1}}}"#
            ),
            SocketDirective::Push(ServerPushEvent::RemoteCommand {
                command: RemoteGeneralCommand::SetSubtitleStreamIndex {
                    selection: SubtitleSelection::Off,
                },
            })
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"GeneralCommand","Data":{"Name":"SetSubtitleStreamIndex","Arguments":{"Index":"4"}}}"#
            ),
            SocketDirective::Push(ServerPushEvent::RemoteCommand {
                command: RemoteGeneralCommand::SetSubtitleStreamIndex {
                    selection: SubtitleSelection::Track { index: 4 },
                },
            })
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"GeneralCommand","Data":{"Name":"SetAudioStreamIndex","Arguments":{"Index":"-1"}}}"#
            ),
            SocketDirective::Ignore
        );
        assert_eq!(
            parse_socket_message(r#"{"MessageType":"Play","Data":{"ItemIds":[" "]}}"#),
            SocketDirective::Ignore
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"Play","Data":{"PlayCommand":"PlayNext","ItemIds":["m2"]}}"#
            ),
            SocketDirective::Ignore
        );
        assert_eq!(
            parse_socket_message(
                r#"{"MessageType":"Play","Data":{"PlayCommand":"PlayNow","ItemIds":null,"StartIndex":-1}}"#
            ),
            SocketDirective::Ignore
        );
        assert_eq!(parse_socket_message("not-json"), SocketDirective::Ignore);

        for seed in [0, 13, u64::MAX] {
            assert!((1_000..=1_100).contains(&backoff_delay_ms(0, seed)));
            assert!((27_000..=30_000).contains(&backoff_delay_ms(5, seed)));
            assert!((27_000..=30_000).contains(&backoff_delay_ms(20, seed)));
        }
        assert_ne!(backoff_delay_ms(3, 0), backoff_delay_ms(3, 500));
        assert!(
            super::super::client::classify_websocket_status(
                reqwest::StatusCode::UNAUTHORIZED,
                "x".into()
            )
            .is_auth()
        );
        assert_eq!(
            super::super::client::classify_websocket_status(
                reqwest::StatusCode::FORBIDDEN,
                "no".into()
            ),
            ButterfinError::Http {
                status: 403,
                reason: "no".into()
            }
        );
    }

    #[tokio::test]
    async fn wait_shutdown_returns_immediately_or_on_signal() {
        let (_tx, mut rx) = watch::channel(true);
        timeout(Duration::from_millis(100), wait_shutdown(&mut rx))
            .await
            .unwrap();
        let (tx2, mut rx2) = watch::channel(false);
        let waiter = tokio::spawn(async move { wait_shutdown(&mut rx2).await });
        tx2.send_modify(|flag| *flag = true);
        timeout(Duration::from_millis(100), waiter)
            .await
            .unwrap()
            .unwrap();
    }
}
