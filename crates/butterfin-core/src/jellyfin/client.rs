use std::collections::HashSet;
use std::error::Error;
use std::fs::{self, OpenOptions};
use std::io::{BufWriter, Write};
use std::time::{Duration, Instant};

use reqwest::header::{ACCEPT, AUTHORIZATION, CONTENT_RANGE, ETAG, HeaderValue, RANGE};
use serde::Serialize;
use tokio::sync::watch;

use crate::domain::{
    ButterfinError, DeviceIdentity, StorageBudget, StreamFileOutcome, StreamFileRequest,
    TransferError, TransferProgressCallback, wait_cancelled,
};

const CLIENT_NAME: &str = "Butterfin";
const CLIENT_VERSION: &str = env!("CARGO_PKG_VERSION");
const WEBSOCKET_UPGRADE_TIMEOUT: Duration = Duration::from_secs(10);
const DOWNLOAD_CONNECT_TIMEOUT: Duration = Duration::from_secs(15);
const DOWNLOAD_READ_TIMEOUT: Duration = Duration::from_secs(60);
const MAX_DOWNLOAD_BYTES_BODY: usize = 16 * 1024 * 1024;
const PROGRESS_REPORT_MIN_BYTES: u64 = 512 * 1024;
const PROGRESS_REPORT_MIN_INTERVAL: Duration = Duration::from_millis(500);

#[derive(Clone)]
pub(super) struct HttpClient {
    http: reqwest::Client,
    ws_http: reqwest::Client,
    download_http: reqwest::Client,
}

impl HttpClient {
    pub(super) fn new(extra_root_certs_der: &[Vec<u8>]) -> Result<Self, ButterfinError> {
        Self::new_with_proxy_mode(extra_root_certs_der, false)
    }

    #[cfg(test)]
    pub(super) fn new_direct() -> Result<Self, ButterfinError> {
        Self::new_with_proxy_mode(&[], true)
    }

    fn new_with_proxy_mode(
        extra_root_certs_der: &[Vec<u8>],
        no_proxy: bool,
    ) -> Result<Self, ButterfinError> {
        let extra_ders = collect_unique_extra_root_certs_der(extra_root_certs_der);
        let (http, ws_http, download_http) =
            match build_reqwest_clients_with_extra_ders(&extra_ders, no_proxy) {
                Ok(clients) => clients,
                Err(err) if extra_ders.is_empty() => return Err(err),
                Err(_) => {
                    let mut valid_extra = Vec::with_capacity(extra_ders.len());
                    filter_usable_root_certs(&extra_ders, &mut valid_extra);
                    build_reqwest_clients_with_extra_ders(&valid_extra, no_proxy)?
                }
            };
        Ok(Self {
            http,
            ws_http,
            download_http,
        })
    }

    pub(super) async fn get_text(
        &self,
        url: &str,
        auth_header: Option<&str>,
    ) -> Result<String, ButterfinError> {
        let mut req = self.http.get(url).header(ACCEPT, "application/json");
        if let Some(auth) = auth_header {
            req = req.header(AUTHORIZATION, parse_auth_header(auth)?);
        }
        send_and_read(req).await
    }

    pub(super) async fn get_text_with_timeout(
        &self,
        url: &str,
        auth_header: Option<&str>,
        timeout: Duration,
    ) -> Result<String, ButterfinError> {
        let mut req = self
            .http
            .get(url)
            .header(ACCEPT, "application/json")
            .timeout(timeout);
        if let Some(auth) = auth_header {
            req = req.header(AUTHORIZATION, parse_auth_header(auth)?);
        }
        match tokio::time::timeout(timeout, send_and_read(req)).await {
            Ok(result) => result,
            Err(_) => Err(ButterfinError::Network {
                reason: format!("request timed out after {}ms", timeout.as_millis()),
            }),
        }
    }

    pub(super) async fn get_text_with_query<V: AsRef<str>>(
        &self,
        url: &str,
        query: &[(&str, V)],
        auth_header: Option<&str>,
    ) -> Result<String, ButterfinError> {
        let full_url = append_query(url, query);
        self.get_text(&full_url, auth_header).await
    }

    pub(super) async fn post_json_text<T: Serialize>(
        &self,
        url: &str,
        auth_header: &str,
        payload: &T,
    ) -> Result<String, ButterfinError> {
        let req = self
            .http
            .post(url)
            .header(ACCEPT, "application/json")
            .header(AUTHORIZATION, parse_auth_header(auth_header)?)
            .json(payload);
        send_and_read(req).await
    }

    pub(super) async fn post_json_empty<T: Serialize>(
        &self,
        url: &str,
        auth_header: &str,
        payload: &T,
    ) -> Result<(), ButterfinError> {
        self.post_json_text(url, auth_header, payload)
            .await
            .map(|_| ())
    }

    pub(super) async fn post_text(
        &self,
        url: &str,
        auth_header: &str,
    ) -> Result<String, ButterfinError> {
        let req = self
            .http
            .post(url)
            .header(ACCEPT, "application/json")
            .header(AUTHORIZATION, parse_auth_header(auth_header)?);
        send_and_read(req).await
    }

    pub(super) async fn post_empty(
        &self,
        url: &str,
        auth_header: &str,
    ) -> Result<(), ButterfinError> {
        self.post_text(url, auth_header).await.map(|_| ())
    }

    pub(super) async fn delete_empty(
        &self,
        url: &str,
        auth_header: &str,
    ) -> Result<(), ButterfinError> {
        let req = self
            .http
            .delete(url)
            .header(ACCEPT, "application/json")
            .header(AUTHORIZATION, parse_auth_header(auth_header)?);
        send_and_read(req).await.map(|_| ())
    }

    pub(super) async fn open_websocket(
        &self,
        url: &str,
        auth_header: &str,
    ) -> Result<reqwest_websocket::WebSocket, ButterfinError> {
        use reqwest_websocket::Upgrade;

        let auth = parse_auth_header(auth_header)?;
        let upgrade = async {
            let response = self
                .ws_http
                .get(url)
                .version(reqwest::Version::HTTP_11)
                .header(AUTHORIZATION, auth)
                .upgrade()
                .send()
                .await
                .map_err(classify_websocket_error)?;
            if response.status() == reqwest::StatusCode::UNAUTHORIZED {
                return Err(classify_websocket_status(
                    response.status(),
                    "websocket authentication failed (HTTP 401)".into(),
                ));
            }
            response
                .into_websocket()
                .await
                .map_err(classify_websocket_error)
        };
        tokio::time::timeout(WEBSOCKET_UPGRADE_TIMEOUT, upgrade)
            .await
            .map_err(|_| ButterfinError::Network {
                reason: "websocket upgrade timed out".into(),
            })?
    }

    pub(super) async fn fetch_download_bytes(
        &self,
        url: &str,
        auth_header: Option<&str>,
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<Vec<u8>, TransferError> {
        if *cancel.borrow() {
            return Err(TransferError::Cancelled);
        }
        let mut req = self.download_http.get(url);
        if let Some(auth) = auth_header {
            let parsed = parse_auth_header(auth).map_err(|e| TransferError::Auth {
                reason: e.to_string(),
            })?;
            req = req.header(AUTHORIZATION, parsed);
        }
        let mut response = tokio::select! {
            biased;
            () = wait_cancelled(cancel) => return Err(TransferError::Cancelled),
            res = req.send() => res.map_err(classify_transfer_reqwest_error)?,
        };
        if !response.status().is_success() {
            return Err(transfer_status_error(response.status()));
        }
        if response
            .content_length()
            .is_some_and(|len| len > MAX_DOWNLOAD_BYTES_BODY as u64)
        {
            return Err(TransferError::ServerError {
                reason: format!("download payload exceeded {MAX_DOWNLOAD_BYTES_BODY} byte limit"),
            });
        }

        let mut bytes = Vec::new();
        loop {
            let chunk = tokio::select! {
                biased;
                () = wait_cancelled(cancel) => return Err(TransferError::Cancelled),
                res = response.chunk() => res.map_err(classify_transfer_reqwest_error)?,
            };
            match chunk {
                Some(data) => {
                    if bytes.len().saturating_add(data.len()) > MAX_DOWNLOAD_BYTES_BODY {
                        return Err(TransferError::ServerError {
                            reason: format!(
                                "download payload exceeded {MAX_DOWNLOAD_BYTES_BODY} byte limit"
                            ),
                        });
                    }
                    bytes.extend_from_slice(&data);
                }
                None => return Ok(bytes),
            }
        }
    }

    pub(super) async fn stream_download_file(
        &self,
        request: StreamFileRequest<'_>,
        cancel: &mut watch::Receiver<bool>,
        on_progress: TransferProgressCallback<'_>,
    ) -> Result<StreamFileOutcome, TransferError> {
        if *cancel.borrow() {
            return Err(TransferError::Cancelled);
        }

        let mut budget = StorageBudget {
            max_write_bytes: request.max_write_bytes,
        };
        let mut allow_resume = request.resumable;
        for attempt in 0..2 {
            let existing_offset = if allow_resume {
                fs::metadata(request.part_path)
                    .map(|meta| meta.len())
                    .unwrap_or(0)
            } else {
                0
            };

            let mut http_req = self.download_http.get(request.url);
            if !request.auth_header.trim().is_empty() {
                let parsed =
                    parse_auth_header(request.auth_header).map_err(|e| TransferError::Auth {
                        reason: e.to_string(),
                    })?;
                http_req = http_req.header(AUTHORIZATION, parsed);
            }
            if existing_offset > 0 {
                http_req = http_req.header(RANGE, format!("bytes={existing_offset}-"));
            }

            let mut response = tokio::select! {
                biased;
                () = wait_cancelled(cancel) => return Err(TransferError::Cancelled),
                res = http_req.send() => res.map_err(classify_transfer_reqwest_error)?,
            };

            let status = response.status();
            let response_etag = response
                .headers()
                .get(ETAG)
                .and_then(|v| v.to_str().ok())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_owned);
            let content_range = response
                .headers()
                .get(CONTENT_RANGE)
                .and_then(|v| v.to_str().ok())
                .and_then(parse_content_range);

            if status == reqwest::StatusCode::RANGE_NOT_SATISFIABLE {
                let etag_changed = request
                    .expected_etag
                    .zip(response_etag.as_deref())
                    .is_some_and(|(expected, actual)| expected != actual);
                if existing_offset > 0
                    && !etag_changed
                    && matches!(
                        content_range,
                        Some(ContentRange::Unsatisfied {
                            total: Some(total),
                        }) if total == existing_offset
                    )
                {
                    if request.sync_file {
                        let path = request.part_path.to_path_buf();
                        run_blocking_io(move || {
                            OpenOptions::new().write(true).open(path)?.sync_all()
                        })
                        .await?;
                    }
                    on_progress(
                        existing_offset,
                        Some(existing_offset),
                        response_etag.as_deref(),
                    );
                    return Ok(StreamFileOutcome {
                        bytes_written: existing_offset,
                        total_bytes: Some(existing_offset),
                        etag: response_etag.or_else(|| request.expected_etag.map(str::to_owned)),
                    });
                }
                if attempt == 0 {
                    remove_part_best_effort(request.part_path);
                    budget.credit(existing_offset);
                    allow_resume = false;
                    continue;
                }
                return Err(TransferError::ServerError {
                    reason: "range request rejected (HTTP 416)".into(),
                });
            }

            let (append, initial_written, total_bytes) =
                if status == reqwest::StatusCode::PARTIAL_CONTENT && existing_offset > 0 {
                    let etag_changed = request
                        .expected_etag
                        .zip(response_etag.as_deref())
                        .is_some_and(|(expected, actual)| expected != actual);
                    let range_total = match content_range {
                        Some(ContentRange::Range { start, total, .. })
                            if start == existing_offset =>
                        {
                            Some(total)
                        }
                        Some(ContentRange::Range { .. } | ContentRange::Unsatisfied { .. })
                        | None => None,
                    };
                    if etag_changed || range_total.is_none() {
                        if attempt == 0 {
                            remove_part_best_effort(request.part_path);
                            budget.credit(existing_offset);
                            allow_resume = false;
                            continue;
                        }
                        return Err(TransferError::Retryable {
                            reason: "partial content range or ETag mismatch".into(),
                        });
                    }
                    let total = range_total.flatten().or_else(|| {
                        response
                            .content_length()
                            .map(|len| existing_offset.saturating_add(len))
                    });
                    (true, existing_offset, total)
                } else if status == reqwest::StatusCode::OK {
                    (false, 0_u64, response.content_length())
                } else {
                    return Err(transfer_status_error(status));
                };

            if !append && existing_offset > 0 {
                budget.credit(existing_offset);
            }
            if let Some(bytes_to_write) = response.content_length()
                && !budget.can_write(bytes_to_write)
            {
                return Err(TransferError::InsufficientStorage);
            }

            let file = open_part_file(request.part_path, append)?;
            let mut writer = BufWriter::with_capacity(64 * 1024, file);
            let mut bytes_written = initial_written;
            let mut bytes_since_report: u64 = 0;
            let mut last_report = Instant::now();

            on_progress(bytes_written, total_bytes, response_etag.as_deref());

            loop {
                let next = tokio::select! {
                    biased;
                    () = wait_cancelled(cancel) => {
                        cleanup_partial_writer(writer, request.part_path, request.resumable);
                        return Err(TransferError::Cancelled);
                    }
                    res = response.chunk() => match res {
                        Ok(chunk) => chunk,
                        Err(req_err) => {
                            cleanup_partial_writer(writer, request.part_path, request.resumable);
                            return Err(classify_transfer_reqwest_error(req_err));
                        }
                    },
                };

                match next {
                    Some(chunk) => {
                        let chunk_len = chunk.len() as u64;
                        if let Err(err) = budget.consume(chunk_len) {
                            cleanup_partial_writer(writer, request.part_path, request.resumable);
                            return Err(err);
                        }
                        if let Err(io_err) = writer.write_all(&chunk) {
                            drop(writer);
                            if !request.resumable {
                                remove_part_best_effort(request.part_path);
                            }
                            return Err(TransferError::from_io(io_err));
                        }
                        bytes_written = bytes_written.saturating_add(chunk_len);
                        bytes_since_report = bytes_since_report.saturating_add(chunk_len);
                        if bytes_since_report >= PROGRESS_REPORT_MIN_BYTES
                            || last_report.elapsed() >= PROGRESS_REPORT_MIN_INTERVAL
                        {
                            on_progress(bytes_written, total_bytes, response_etag.as_deref());
                            bytes_since_report = 0;
                            last_report = Instant::now();
                        }
                    }
                    None => break,
                }
            }

            let file = match writer.into_inner() {
                Ok(file) => file,
                Err(err) => {
                    let io_err = err.into_error();
                    if !request.resumable {
                        remove_part_best_effort(request.part_path);
                    }
                    return Err(TransferError::from_io(io_err));
                }
            };
            if bytes_written == 0 {
                drop(file);
                remove_part_best_effort(request.part_path);
                return Err(TransferError::Retryable {
                    reason: "empty transfer response".into(),
                });
            }
            if let Some(expected_total) = total_bytes
                && bytes_written != expected_total
            {
                drop(file);
                if bytes_written > expected_total || !request.resumable {
                    remove_part_best_effort(request.part_path);
                }
                return Err(TransferError::Retryable {
                    reason: format!(
                        "transfer size mismatch: got {bytes_written} of {expected_total} bytes"
                    ),
                });
            }
            if request.sync_file
                && let Err(err) = run_blocking_io(move || file.sync_all()).await
            {
                if !request.resumable {
                    remove_part_best_effort(request.part_path);
                }
                return Err(err);
            }

            on_progress(
                bytes_written,
                total_bytes.or(Some(bytes_written)),
                response_etag.as_deref(),
            );
            return Ok(StreamFileOutcome {
                bytes_written,
                total_bytes: total_bytes.or(Some(bytes_written)),
                etag: response_etag,
            });
        }

        Err(TransferError::Retryable {
            reason: "transfer retry limit exhausted".into(),
        })
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ContentRange {
    Range {
        start: u64,
        end: u64,
        total: Option<u64>,
    },
    Unsatisfied {
        total: Option<u64>,
    },
}

fn parse_content_range(raw: &str) -> Option<ContentRange> {
    let trimmed = raw.trim();
    if trimmed.len() < 6 || !trimmed.as_bytes()[..6].eq_ignore_ascii_case(b"bytes ") {
        return None;
    }
    let rest = trimmed[6..].trim();
    let (range_part, total_part) = rest.split_once('/')?;
    let total = if total_part.trim() == "*" {
        None
    } else {
        Some(total_part.trim().parse::<u64>().ok()?)
    };
    if range_part.trim() == "*" {
        return Some(ContentRange::Unsatisfied { total });
    }
    let (start_str, end_str) = range_part.split_once('-')?;
    let start = start_str.trim().parse::<u64>().ok()?;
    let end = end_str.trim().parse::<u64>().ok()?;
    if end < start || !total.is_none_or(|t| end < t) {
        return None;
    }
    Some(ContentRange::Range { start, end, total })
}

async fn run_blocking_io<F>(op: F) -> Result<(), TransferError>
where
    F: FnOnce() -> std::io::Result<()> + Send + 'static,
{
    tokio::task::spawn_blocking(op)
        .await
        .map_err(|err| TransferError::Storage {
            reason: format!("file sync task failed: {err}"),
        })?
        .map_err(TransferError::from_io)
}

fn open_part_file(path: &std::path::Path, append: bool) -> Result<fs::File, TransferError> {
    let mut opts = OpenOptions::new();
    opts.create(true).write(true);
    if append {
        opts.append(true);
    } else {
        opts.truncate(true);
    }
    opts.open(path).map_err(TransferError::from_io)
}

fn classify_transfer_reqwest_error(err: reqwest::Error) -> TransferError {
    TransferError::Retryable {
        reason: format_error_chain(&err),
    }
}

fn transfer_status_error(status: reqwest::StatusCode) -> TransferError {
    let code = status.as_u16();
    match code {
        401 | 403 => TransferError::Auth {
            reason: format!("HTTP {code}"),
        },
        404 | 410 => TransferError::NotFound {
            reason: format!("HTTP {code}"),
        },
        408 | 429 | 500..=599 => TransferError::Retryable {
            reason: format!("HTTP {code}"),
        },
        _ => TransferError::ServerError {
            reason: format!("HTTP {code}"),
        },
    }
}

fn cleanup_partial_writer(
    mut writer: BufWriter<fs::File>,
    path: &std::path::Path,
    resumable: bool,
) {
    if resumable {
        match writer.flush() {
            Ok(()) | Err(_) => {}
        }
    } else {
        drop(writer);
        remove_part_best_effort(path);
    }
}

fn remove_part_best_effort(path: &std::path::Path) {
    match fs::remove_file(path) {
        Ok(()) | Err(_) => {}
    }
}

fn collect_unique_extra_root_certs_der(extra_root_certs_der: &[Vec<u8>]) -> Vec<&[u8]> {
    let mut seen: HashSet<&[u8]> = HashSet::with_capacity(
        webpki_root_certs::TLS_SERVER_ROOT_CERTS.len() + extra_root_certs_der.len(),
    );
    for der in webpki_root_certs::TLS_SERVER_ROOT_CERTS {
        seen.insert(der.as_ref());
    }

    let mut extra = Vec::new();
    for der in extra_root_certs_der {
        if der.is_empty() || !seen.insert(der.as_slice()) {
            continue;
        }
        extra.push(der.as_slice());
    }
    extra
}

fn build_reqwest_clients_with_extra_ders(
    extra_ders: &[&[u8]],
    no_proxy: bool,
) -> Result<(reqwest::Client, reqwest::Client, reqwest::Client), ButterfinError> {
    let mut roots =
        Vec::with_capacity(webpki_root_certs::TLS_SERVER_ROOT_CERTS.len() + extra_ders.len());
    for der in webpki_root_certs::TLS_SERVER_ROOT_CERTS {
        roots.push(
            reqwest::tls::Certificate::from_der(der.as_ref()).map_err(|e| {
                ButterfinError::Network {
                    reason: format_error_chain(&e),
                }
            })?,
        );
    }
    for der in extra_ders {
        if let Ok(cert) = reqwest::tls::Certificate::from_der(der) {
            roots.push(cert);
        }
    }

    let ws_roots = roots.clone();
    let download_roots = roots.clone();
    let mut http_builder = reqwest::Client::builder()
        .tls_certs_only(roots)
        .gzip(true)
        .connect_timeout(Duration::from_secs(5))
        .timeout(Duration::from_secs(15))
        .user_agent(concat!("Butterfin/", env!("CARGO_PKG_VERSION")));
    let mut ws_builder = reqwest::Client::builder()
        .tls_certs_only(ws_roots)
        .http1_only()
        .connect_timeout(WEBSOCKET_UPGRADE_TIMEOUT)
        .user_agent(concat!("Butterfin/", env!("CARGO_PKG_VERSION")));
    let mut download_builder = reqwest::Client::builder()
        .tls_certs_only(download_roots)
        .connect_timeout(DOWNLOAD_CONNECT_TIMEOUT)
        .read_timeout(DOWNLOAD_READ_TIMEOUT)
        .user_agent(concat!("Butterfin/", env!("CARGO_PKG_VERSION")));
    if no_proxy {
        http_builder = http_builder.no_proxy();
        ws_builder = ws_builder.no_proxy();
        download_builder = download_builder.no_proxy();
    }
    let http = http_builder.build().map_err(|e| ButterfinError::Network {
        reason: format_error_chain(&e),
    })?;
    let ws_http = ws_builder.build().map_err(|e| ButterfinError::Network {
        reason: format_error_chain(&e),
    })?;
    let download_http = download_builder
        .build()
        .map_err(|e| ButterfinError::Network {
            reason: format_error_chain(&e),
        })?;
    Ok((http, ws_http, download_http))
}

fn are_usable_root_certs(certs_der: &[&[u8]]) -> bool {
    let Ok(roots) = certs_der
        .iter()
        .map(|der| reqwest::tls::Certificate::from_der(der))
        .collect::<reqwest::Result<Vec<_>>>()
    else {
        return false;
    };
    reqwest::Client::builder()
        .no_proxy()
        .tls_certs_only(roots)
        .build()
        .is_ok()
}

fn filter_usable_root_certs<'a>(certs_der: &[&'a [u8]], out: &mut Vec<&'a [u8]>) {
    if certs_der.is_empty() {
        return;
    }
    if are_usable_root_certs(certs_der) {
        out.extend_from_slice(certs_der);
        return;
    }
    if certs_der.len() == 1 {
        return;
    }
    let mid = certs_der.len() / 2;
    let (left, right) = certs_der.split_at(mid);
    filter_usable_root_certs(left, out);
    filter_usable_root_certs(right, out);
}

pub(super) fn build_auth_header(identity: &DeviceIdentity, token: Option<&str>) -> String {
    let device = sanitize_header_param(&identity.device_name);
    let device_id = sanitize_header_param(&identity.device_id);
    let mut header = format!(
        "MediaBrowser Client=\"{CLIENT_NAME}\", Device=\"{device}\", DeviceId=\"{device_id}\", Version=\"{CLIENT_VERSION}\""
    );
    if let Some(tok) = token {
        let tok = sanitize_header_param(tok);
        header.push_str(&format!(", Token=\"{tok}\""));
    }
    header
}

fn sanitize_header_param(value: &str) -> String {
    value
        .chars()
        .filter(|c| !matches!(c, '"' | '\r' | '\n'))
        .collect::<String>()
        .trim()
        .to_string()
}

pub(super) fn append_query<V: AsRef<str>>(base_url: &str, query: &[(&str, V)]) -> String {
    if query.is_empty() {
        return base_url.to_string();
    }
    let mut out = String::from(base_url);
    let mut sep = if base_url.contains('?') { '&' } else { '?' };
    for (key, value) in query {
        out.push(sep);
        sep = '&';
        push_percent_encoded(&mut out, key);
        out.push('=');
        push_percent_encoded(&mut out, value.as_ref());
    }
    out
}

pub(super) fn push_percent_encoded(out: &mut String, input: &str) {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    for &b in input.as_bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'.' | b'_' | b'~') {
            out.push(b as char);
        } else {
            out.push('%');
            out.push(HEX[(b >> 4) as usize] as char);
            out.push(HEX[(b & 0x0F) as usize] as char);
        }
    }
}

fn parse_auth_header(auth_header: &str) -> Result<HeaderValue, ButterfinError> {
    HeaderValue::from_str(auth_header).map_err(|e| ButterfinError::Auth {
        reason: format!("invalid auth header: {e}"),
    })
}

async fn send_and_read(req: reqwest::RequestBuilder) -> Result<String, ButterfinError> {
    let response = req.send().await.map_err(|e| ButterfinError::Network {
        reason: format_error_chain(&e),
    })?;

    let status = response.status();
    let body = response.text().await.map_err(|e| ButterfinError::Network {
        reason: format_error_chain(&e),
    })?;

    classify_http_response(status, body)
}

fn format_error_chain(err: &dyn Error) -> String {
    let mut message = err.to_string();
    let mut current = err.source();
    while let Some(source) = current {
        let part = source.to_string();
        if !part.is_empty() && !message.contains(&part) {
            if !message.is_empty() {
                message.push_str(": ");
            }
            message.push_str(&part);
        }
        current = source.source();
    }
    message
}

fn classify_http_response(
    status: reqwest::StatusCode,
    body: String,
) -> Result<String, ButterfinError> {
    if status == reqwest::StatusCode::UNAUTHORIZED {
        return Err(ButterfinError::Auth {
            reason: format!("authentication failed (HTTP {})", status.as_u16()),
        });
    }
    if !status.is_success() {
        return Err(ButterfinError::Http {
            status: status.as_u16(),
            reason: body.chars().take(200).collect(),
        });
    }

    Ok(body)
}

pub(super) fn classify_websocket_status(
    status: reqwest::StatusCode,
    detail: String,
) -> ButterfinError {
    if status == reqwest::StatusCode::UNAUTHORIZED {
        return ButterfinError::Auth {
            reason: format!("websocket authentication failed (HTTP {})", status.as_u16()),
        };
    }
    ButterfinError::Http {
        status: status.as_u16(),
        reason: detail,
    }
}

fn classify_websocket_error(err: reqwest_websocket::Error) -> ButterfinError {
    if let reqwest_websocket::Error::Handshake(
        reqwest_websocket::HandshakeError::UnexpectedStatusCode(status),
    ) = &err
    {
        return classify_websocket_status(*status, format_error_chain(&err));
    }
    ButterfinError::Network {
        reason: format_error_chain(&err),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn builds_sanitized_mediabrowser_header() {
        let identity = DeviceIdentity::new("dev-123".into(), "Pixel \"8\"\n".into());
        let header = build_auth_header(&identity, Some("tok-abc"));
        assert!(header.starts_with(
            "MediaBrowser Client=\"Butterfin\", Device=\"Pixel 8\", DeviceId=\"dev-123\""
        ));
        assert!(header.ends_with(", Token=\"tok-abc\""));
    }

    #[test]
    fn percent_encodes_query_parameters_safely() {
        let url = append_query(
            "https://jf.local/Users/u1/Items",
            &[("SearchTerm", "Amélie & Friends #1+2"), ("Limit", "20")],
        );
        assert_eq!(
            url,
            "https://jf.local/Users/u1/Items?SearchTerm=Am%C3%A9lie%20%26%20Friends%20%231%2B2&Limit=20"
        );

        let appended = append_query("https://jf.local/Items?UserId=u1", &[("Limit", "5")]);
        assert_eq!(appended, "https://jf.local/Items?UserId=u1&Limit=5");
    }

    #[test]
    fn classifies_401_as_auth_and_403_as_http() {
        assert_eq!(
            classify_http_response(reqwest::StatusCode::OK, "ok".into()),
            Ok("ok".into())
        );
        assert!(matches!(
            classify_http_response(reqwest::StatusCode::UNAUTHORIZED, "expired".into()),
            Err(ButterfinError::Auth { .. })
        ));
        assert_eq!(
            classify_http_response(reqwest::StatusCode::FORBIDDEN, "restricted".into()),
            Err(ButterfinError::Http {
                status: 403,
                reason: "restricted".into(),
            })
        );
    }

    #[test]
    fn formats_nested_error_sources_without_duplication() {
        #[derive(Debug)]
        struct TestError {
            message: &'static str,
            source: Option<Box<TestError>>,
        }

        impl std::fmt::Display for TestError {
            fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
                f.write_str(self.message)
            }
        }

        impl Error for TestError {
            fn source(&self) -> Option<&(dyn Error + 'static)> {
                self.source.as_deref().map(|err| err as &dyn Error)
            }
        }

        let nested = TestError {
            message: "error sending request for url (http://192.168.1.66:8096/System/Info/Public)",
            source: Some(Box::new(TestError {
                message: "client error (Connect)",
                source: Some(Box::new(TestError {
                    message: "Operation not permitted (os error 1)",
                    source: Some(Box::new(TestError {
                        message: "Operation not permitted (os error 1)",
                        source: None,
                    })),
                })),
            })),
        };

        assert_eq!(
            format_error_chain(&nested),
            "error sending request for url (http://192.168.1.66:8096/System/Info/Public): client error (Connect): Operation not permitted (os error 1)"
        );
    }

    const TEST_PRIVATE_CA_DER: &[u8] = &[
        0x30, 0x82, 0x01, 0xaf, 0x30, 0x82, 0x01, 0x55, 0xa0, 0x03, 0x02, 0x01, 0x02, 0x02, 0x14,
        0x1c, 0x53, 0xb5, 0x65, 0xe1, 0x1c, 0x31, 0xe4, 0x00, 0xc3, 0xb3, 0x97, 0x13, 0x31, 0x62,
        0x5f, 0x01, 0x8a, 0x25, 0x97, 0x30, 0x0a, 0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x04,
        0x03, 0x02, 0x30, 0x24, 0x31, 0x22, 0x30, 0x20, 0x06, 0x03, 0x55, 0x04, 0x03, 0x0c, 0x19,
        0x42, 0x75, 0x74, 0x74, 0x65, 0x72, 0x66, 0x69, 0x6e, 0x20, 0x54, 0x65, 0x73, 0x74, 0x20,
        0x50, 0x72, 0x69, 0x76, 0x61, 0x74, 0x65, 0x20, 0x43, 0x41, 0x30, 0x20, 0x17, 0x0d, 0x32,
        0x36, 0x31, 0x32, 0x30, 0x39, 0x32, 0x31, 0x31, 0x37, 0x30, 0x35, 0x5a, 0x18, 0x0f, 0x32,
        0x31, 0x32, 0x36, 0x31, 0x31, 0x31, 0x35, 0x32, 0x31, 0x31, 0x37, 0x30, 0x35, 0x5a, 0x30,
        0x24, 0x31, 0x22, 0x30, 0x20, 0x06, 0x03, 0x55, 0x04, 0x03, 0x0c, 0x19, 0x42, 0x75, 0x74,
        0x74, 0x65, 0x72, 0x66, 0x69, 0x6e, 0x20, 0x54, 0x65, 0x73, 0x74, 0x20, 0x50, 0x72, 0x69,
        0x76, 0x61, 0x74, 0x65, 0x20, 0x43, 0x41, 0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86,
        0x48, 0xce, 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07,
        0x03, 0x42, 0x00, 0x04, 0xfd, 0x2a, 0xc4, 0xc8, 0x8d, 0x64, 0x57, 0x63, 0x8a, 0x61, 0x39,
        0x14, 0x6e, 0x06, 0xfa, 0x33, 0x36, 0x1d, 0xe3, 0xbd, 0xe7, 0x62, 0x87, 0x1f, 0x53, 0xda,
        0x40, 0x77, 0xac, 0xa5, 0x35, 0x5a, 0x6c, 0x00, 0x18, 0xae, 0xc7, 0x59, 0x58, 0xf8, 0x73,
        0x3d, 0x27, 0x8d, 0x6f, 0x2c, 0x6d, 0x4d, 0xa5, 0xe2, 0xa6, 0x90, 0xf7, 0xc2, 0x94, 0xfd,
        0x4a, 0x76, 0xfd, 0x2d, 0x02, 0x9c, 0xa0, 0x8d, 0xa3, 0x63, 0x30, 0x61, 0x30, 0x1d, 0x06,
        0x03, 0x55, 0x1d, 0x0e, 0x04, 0x16, 0x04, 0x14, 0x36, 0x01, 0x0d, 0x47, 0x40, 0x4c, 0x32,
        0xfc, 0x95, 0x51, 0x86, 0x80, 0x1b, 0xef, 0x11, 0x4f, 0xe2, 0x5f, 0x74, 0xa8, 0x30, 0x1f,
        0x06, 0x03, 0x55, 0x1d, 0x23, 0x04, 0x18, 0x30, 0x16, 0x80, 0x14, 0x36, 0x01, 0x0d, 0x47,
        0x40, 0x4c, 0x32, 0xfc, 0x95, 0x51, 0x86, 0x80, 0x1b, 0xef, 0x11, 0x4f, 0xe2, 0x5f, 0x74,
        0xa8, 0x30, 0x0f, 0x06, 0x03, 0x55, 0x1d, 0x13, 0x01, 0x01, 0xff, 0x04, 0x05, 0x30, 0x03,
        0x01, 0x01, 0xff, 0x30, 0x0e, 0x06, 0x03, 0x55, 0x1d, 0x0f, 0x01, 0x01, 0xff, 0x04, 0x04,
        0x03, 0x02, 0x01, 0x06, 0x30, 0x0a, 0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x04, 0x03,
        0x02, 0x03, 0x48, 0x00, 0x30, 0x45, 0x02, 0x20, 0x1b, 0x90, 0x0b, 0xb7, 0x9c, 0x59, 0xb5,
        0x4e, 0x40, 0xbe, 0x17, 0x56, 0x20, 0x7f, 0x06, 0x3d, 0xc9, 0x88, 0x74, 0x5f, 0x51, 0x55,
        0xf2, 0x43, 0x3b, 0x49, 0x09, 0x45, 0xe4, 0xd6, 0xdd, 0xcb, 0x02, 0x21, 0x00, 0xcd, 0xbd,
        0x0c, 0x43, 0xbb, 0xa3, 0x20, 0x72, 0x84, 0xb9, 0x55, 0xdc, 0xe2, 0xde, 0x37, 0x8f, 0xab,
        0x75, 0x2b, 0xeb, 0x0f, 0x4d, 0x4f, 0x32, 0x39, 0xe5, 0xb6, 0x35, 0x98, 0x9e, 0xfd, 0x03,
    ];

    const TEST_SECOND_PRIVATE_CA_DER: &[u8] = &[
        0x30, 0x82, 0x01, 0xaa, 0x30, 0x82, 0x01, 0x4f, 0xa0, 0x03, 0x02, 0x01, 0x02, 0x02, 0x14,
        0x50, 0x94, 0xaa, 0x60, 0x5f, 0xdb, 0x3e, 0x50, 0x8a, 0x4a, 0xa6, 0xb2, 0x97, 0x9c, 0xd8,
        0xf4, 0x16, 0x50, 0xa3, 0x05, 0x30, 0x0a, 0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x04,
        0x03, 0x02, 0x30, 0x21, 0x31, 0x1f, 0x30, 0x1d, 0x06, 0x03, 0x55, 0x04, 0x03, 0x0c, 0x16,
        0x42, 0x75, 0x74, 0x74, 0x65, 0x72, 0x66, 0x69, 0x6e, 0x20, 0x54, 0x65, 0x73, 0x74, 0x20,
        0x55, 0x73, 0x65, 0x72, 0x20, 0x43, 0x41, 0x30, 0x20, 0x17, 0x0d, 0x32, 0x36, 0x31, 0x32,
        0x30, 0x39, 0x32, 0x31, 0x31, 0x39, 0x33, 0x31, 0x5a, 0x18, 0x0f, 0x32, 0x31, 0x32, 0x36,
        0x31, 0x31, 0x31, 0x35, 0x32, 0x31, 0x31, 0x39, 0x33, 0x31, 0x5a, 0x30, 0x21, 0x31, 0x1f,
        0x30, 0x1d, 0x06, 0x03, 0x55, 0x04, 0x03, 0x0c, 0x16, 0x42, 0x75, 0x74, 0x74, 0x65, 0x72,
        0x66, 0x69, 0x6e, 0x20, 0x54, 0x65, 0x73, 0x74, 0x20, 0x55, 0x73, 0x65, 0x72, 0x20, 0x43,
        0x41, 0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x02, 0x01, 0x06,
        0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00, 0x04, 0xcf, 0xcf,
        0xc7, 0xdc, 0x5c, 0x11, 0x55, 0xd5, 0xe1, 0xaa, 0x42, 0x91, 0x1c, 0x11, 0x97, 0xdd, 0x28,
        0x35, 0xa3, 0xce, 0xd0, 0xe3, 0x70, 0x57, 0x82, 0xa2, 0x1e, 0x57, 0xe3, 0x60, 0xae, 0x3a,
        0xfc, 0x8b, 0x2c, 0x4e, 0x35, 0xc4, 0xea, 0x32, 0x0f, 0xc9, 0xfa, 0x6e, 0x47, 0x41, 0xbc,
        0xab, 0xfa, 0xd2, 0xd1, 0x30, 0xeb, 0x0e, 0x15, 0x6c, 0x85, 0xf2, 0xb1, 0x24, 0x1e, 0xb2,
        0x2a, 0x38, 0xa3, 0x63, 0x30, 0x61, 0x30, 0x1d, 0x06, 0x03, 0x55, 0x1d, 0x0e, 0x04, 0x16,
        0x04, 0x14, 0x88, 0x5a, 0xa6, 0x35, 0x62, 0xf4, 0x0d, 0x18, 0xff, 0x33, 0x2d, 0xf5, 0xf0,
        0xf6, 0x44, 0x8d, 0x15, 0x63, 0x30, 0xa9, 0x30, 0x1f, 0x06, 0x03, 0x55, 0x1d, 0x23, 0x04,
        0x18, 0x30, 0x16, 0x80, 0x14, 0x88, 0x5a, 0xa6, 0x35, 0x62, 0xf4, 0x0d, 0x18, 0xff, 0x33,
        0x2d, 0xf5, 0xf0, 0xf6, 0x44, 0x8d, 0x15, 0x63, 0x30, 0xa9, 0x30, 0x0f, 0x06, 0x03, 0x55,
        0x1d, 0x13, 0x01, 0x01, 0xff, 0x04, 0x05, 0x30, 0x03, 0x01, 0x01, 0xff, 0x30, 0x0e, 0x06,
        0x03, 0x55, 0x1d, 0x0f, 0x01, 0x01, 0xff, 0x04, 0x04, 0x03, 0x02, 0x01, 0x06, 0x30, 0x0a,
        0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x04, 0x03, 0x02, 0x03, 0x49, 0x00, 0x30, 0x46,
        0x02, 0x21, 0x00, 0xee, 0xfd, 0x61, 0x5c, 0x59, 0x1e, 0xfa, 0xfc, 0xea, 0x12, 0xb9, 0x6c,
        0x01, 0x33, 0x49, 0x79, 0x30, 0xf9, 0x44, 0xf0, 0x46, 0x69, 0xd8, 0x6c, 0xc3, 0x05, 0x61,
        0x8b, 0xf7, 0xfb, 0x5d, 0xdd, 0x02, 0x21, 0x00, 0xbb, 0xb4, 0xf7, 0xcb, 0xe4, 0x9b, 0x55,
        0x0c, 0x44, 0xe4, 0x88, 0xba, 0x73, 0x48, 0xac, 0xcd, 0xfe, 0xdb, 0x8f, 0xf3, 0xcb, 0x81,
        0xa0, 0xe4, 0xa3, 0x74, 0xac, 0x64, 0x01, 0xc2, 0x92, 0x53,
    ];

    #[test]
    fn builds_http_client_with_baseline_roots_only() {
        assert!(collect_unique_extra_root_certs_der(&[]).is_empty());
        assert!(HttpClient::new(&[]).is_ok());
    }

    #[test]
    fn deduplicates_baseline_and_repeated_extra_root_certs() {
        let baseline_dup = webpki_root_certs::TLS_SERVER_ROOT_CERTS[0]
            .as_ref()
            .to_vec();
        let first_ca = TEST_PRIVATE_CA_DER.to_vec();
        let second_ca = TEST_SECOND_PRIVATE_CA_DER.to_vec();

        assert!(
            !webpki_root_certs::TLS_SERVER_ROOT_CERTS
                .iter()
                .any(|cert| cert.as_ref() == TEST_PRIVATE_CA_DER
                    || cert.as_ref() == TEST_SECOND_PRIVATE_CA_DER)
        );

        let inputs = vec![
            Vec::new(),
            baseline_dup.clone(),
            first_ca.clone(),
            first_ca,
            second_ca.clone(),
            baseline_dup,
            second_ca,
        ];
        assert_eq!(
            collect_unique_extra_root_certs_der(&inputs),
            vec![TEST_PRIVATE_CA_DER, TEST_SECOND_PRIVATE_CA_DER]
        );
        assert!(HttpClient::new(&inputs).is_ok());
    }

    #[test]
    fn skips_malformed_and_unsupported_extra_certs_while_preserving_valid_cas() {
        let garbage = vec![0xde, 0xad, 0xbe, 0xef];
        let non_x509_der_sequence = vec![0x30, 0x03, 0x02, 0x01, 0x00];
        let truncated_ca = TEST_PRIVATE_CA_DER[..64].to_vec();
        let mut trailing_byte_ca = TEST_PRIVATE_CA_DER.to_vec();
        trailing_byte_ca.push(0x00);
        let mut x509_v2_ca = TEST_PRIVATE_CA_DER.to_vec();
        assert_eq!(x509_v2_ca[12], 0x02);
        x509_v2_ca[12] = 0x01;

        for bad in [
            &garbage,
            &non_x509_der_sequence,
            &truncated_ca,
            &trailing_byte_ca,
            &x509_v2_ca,
        ] {
            assert!(!are_usable_root_certs(&[bad.as_slice()]));
        }
        assert!(are_usable_root_certs(&[
            TEST_PRIVATE_CA_DER,
            TEST_SECOND_PRIVATE_CA_DER,
        ]));

        let mixed = vec![
            Vec::new(),
            TEST_PRIVATE_CA_DER.to_vec(),
            x509_v2_ca.clone(),
            garbage.clone(),
            TEST_SECOND_PRIVATE_CA_DER.to_vec(),
            trailing_byte_ca.clone(),
            non_x509_der_sequence.clone(),
            truncated_ca.clone(),
        ];
        let unique = collect_unique_extra_root_certs_der(&mixed);
        let mut surviving = Vec::new();
        filter_usable_root_certs(&unique, &mut surviving);
        assert_eq!(
            surviving,
            vec![TEST_PRIVATE_CA_DER, TEST_SECOND_PRIVATE_CA_DER]
        );
        assert!(HttpClient::new(&mixed).is_ok());

        let only_bad = vec![
            garbage,
            non_x509_der_sequence,
            truncated_ca,
            trailing_byte_ca,
            x509_v2_ca,
        ];
        let unique_bad = collect_unique_extra_root_certs_der(&only_bad);
        let mut surviving_bad = Vec::new();
        filter_usable_root_certs(&unique_bad, &mut surviving_bad);
        assert!(surviving_bad.is_empty());
        assert!(HttpClient::new(&only_bad).is_ok());
    }

    fn read_http_headers(
        stream: &mut std::net::TcpStream,
    ) -> Option<std::collections::HashMap<String, String>> {
        use std::io::Read;
        let mut buf = Vec::new();
        let mut chunk = [0_u8; 1024];
        loop {
            let n = stream.read(&mut chunk).ok()?;
            if n == 0 {
                return None;
            }
            buf.extend_from_slice(&chunk[..n]);
            if let Some(pos) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
                let head = String::from_utf8_lossy(&buf[..pos]);
                let mut headers = std::collections::HashMap::new();
                for line in head.split("\r\n").skip(1) {
                    if let Some((k, v)) = line.split_once(':') {
                        headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
                    }
                }
                return Some(headers);
            }
        }
    }

    fn spawn_single_shot_server<F>(
        expected_connections: usize,
        handler: F,
    ) -> (String, std::thread::JoinHandle<()>)
    where
        F: Fn(usize, std::collections::HashMap<String, String>, std::net::TcpStream)
            + Send
            + 'static,
    {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let addr = listener.local_addr().unwrap();
        let handle = std::thread::spawn(move || {
            for idx in 0..expected_connections {
                let Ok((mut stream, _)) = listener.accept() else {
                    break;
                };
                if let Some(headers) = read_http_headers(&mut stream) {
                    handler(idx, headers, stream);
                }
            }
        });
        (format!("http://{addr}"), handle)
    }

    async fn run_stream(
        client: &HttpClient,
        url: &str,
        part_path: &std::path::Path,
        expected_etag: Option<&str>,
        max_write_bytes: Option<u64>,
        cancel: &mut watch::Receiver<bool>,
    ) -> Result<StreamFileOutcome, TransferError> {
        client
            .stream_download_file(
                StreamFileRequest {
                    url,
                    auth_header: "MediaBrowser Token=\"tok\"",
                    part_path,
                    resumable: true,
                    sync_file: true,
                    expected_etag,
                    max_write_bytes,
                },
                cancel,
                &mut |_, _, _| {},
            )
            .await
    }

    #[tokio::test]
    async fn stream_download_file_resumes_restarts_credits_budget_and_handles_416() {
        use std::io::Write;

        assert_eq!(
            parse_content_range("Bytes 0-9/10"),
            Some(ContentRange::Range {
                start: 0,
                end: 9,
                total: Some(10)
            })
        );
        assert_eq!(
            parse_content_range("BYTES */10"),
            Some(ContentRange::Unsatisfied { total: Some(10) })
        );
        for bad in [
            "bytes 0-10/10",
            "bytes 5-4/10",
            "bytes 0-0/0",
            "items 0-9/10",
        ] {
            assert_eq!(parse_content_range(bad), None);
        }

        let payload: Vec<u8> = (0..131_072_u32).map(|i| (i % 251) as u8).collect();
        let p = payload.clone();
        let (base_url, handle) = spawn_single_shot_server(4, move |idx, headers, mut stream| {
            let range = headers.get("range").map(String::as_str);
            match idx {
                0 | 3 => {
                    assert!(range.is_none());
                    let (tag, body) = if idx == 0 {
                        ("v1", &p[..40_000])
                    } else {
                        ("v2", &p[..])
                    };
                    stream
                        .write_all(format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"{tag}\"\r\nConnection: close\r\n\r\n", p.len()).as_bytes())
                        .unwrap();
                    stream.write_all(body).unwrap();
                }
                1 | 2 => {
                    assert_eq!(range, Some("bytes=40000-"));
                    let rest = &p[40_000..];
                    let (unit, tag) = if idx == 1 {
                        ("Bytes", "v1")
                    } else {
                        ("bytes", "v2")
                    };
                    stream
                        .write_all(format!("HTTP/1.1 206 Partial Content\r\nContent-Length: {}\r\nContent-Range: {unit} 40000-{}/{}\r\nETag: \"{tag}\"\r\nConnection: close\r\n\r\n", rest.len(), p.len() - 1, p.len()).as_bytes())
                        .unwrap();
                    stream.write_all(rest).unwrap();
                }
                _ => unreachable!(),
            }
        });

        let client = HttpClient::new_direct().unwrap();
        let temp = tempfile::tempdir().unwrap();
        let part = temp.path().join("media.mkv.part");
        let (_, mut cancel) = watch::channel(false);
        let url = format!("{base_url}/video.mkv");

        assert!(matches!(
            run_stream(&client, &url, &part, None, None, &mut cancel).await,
            Err(TransferError::Retryable { .. })
        ));
        assert_eq!(fs::metadata(&part).unwrap().len(), 40_000);
        let resumed = run_stream(&client, &url, &part, Some("\"v1\""), None, &mut cancel)
            .await
            .unwrap();
        assert_eq!(resumed.bytes_written, payload.len() as u64);
        assert_eq!(fs::read(&part).unwrap(), payload);

        let etag_part = temp.path().join("etag.mkv.part");
        fs::write(&etag_part, &payload[..40_000]).unwrap();
        let tight = Some((payload.len() - 40_000) as u64);
        let restarted = run_stream(
            &client,
            &url,
            &etag_part,
            Some("\"v1\""),
            tight,
            &mut cancel,
        )
        .await
        .unwrap();
        assert_eq!(restarted.etag.as_deref(), Some("\"v2\""));
        assert_eq!(fs::read(&etag_part).unwrap(), payload);
        handle.join().unwrap();

        let total_len = payload.len();
        let updated: Vec<u8> = payload.iter().map(|b| b.wrapping_add(1)).collect();
        let u = updated.clone();
        let (url_416, handle_416) = spawn_single_shot_server(3, move |idx, headers, mut stream| {
            let range = headers.get("range").map(String::as_str);
            match idx {
                0 | 1 => {
                    let (unit, tag) = if idx == 0 {
                        ("Bytes", "v2")
                    } else {
                        ("bytes", "v3")
                    };
                    stream
                        .write_all(format!("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: {unit} */{total_len}\r\nETag: \"{tag}\"\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").as_bytes())
                        .unwrap();
                }
                2 => {
                    assert!(range.is_none());
                    stream
                        .write_all(format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nETag: \"v3\"\r\nConnection: close\r\n\r\n", u.len()).as_bytes())
                        .unwrap();
                    stream.write_all(&u).unwrap();
                }
                _ => unreachable!(),
            }
        });
        let u416 = format!("{url_416}/video.mkv");
        let done = run_stream(
            &client,
            &u416,
            &etag_part,
            Some("\"v2\""),
            Some(0),
            &mut cancel,
        )
        .await
        .unwrap();
        assert_eq!(done.bytes_written, total_len as u64);
        let r416 = run_stream(
            &client,
            &u416,
            &etag_part,
            Some("\"v2\""),
            Some(0),
            &mut cancel,
        )
        .await
        .unwrap();
        assert_eq!(r416.etag.as_deref(), Some("\"v3\""));
        assert_eq!(fs::read(&etag_part).unwrap(), updated);
        handle_416.join().unwrap();
    }

    #[tokio::test]
    async fn stream_download_file_rejects_bad_status_empty_oversized_headroom_and_cancellation() {
        use std::io::Write;

        let (base_url, handle) = spawn_single_shot_server(5, move |idx, _, mut stream| {
            let resp: &[u8] = match idx {
                0 => b"HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/10\r\nContent-Length: 4\r\nConnection: close\r\n\r\nabcd",
                1 => b"HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n",
                2 => b"HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n",
                3 => b"HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 4-7/8\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n6\r\n123456\r\n0\r\n\r\n",
                4 => {
                    let payload = vec![0x5a_u8; 64 * 1024];
                    let hdr = format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", payload.len());
                    stream.write_all(hdr.as_bytes()).unwrap();
                    match stream.write_all(&payload) {
                        Ok(()) | Err(_) => {}
                    }
                    return;
                }
                _ => unreachable!(),
            };
            stream.write_all(resp).unwrap();
        });

        let client = HttpClient::new_direct().unwrap();
        let temp = tempfile::tempdir().unwrap();
        let part = temp.path().join("bad.mkv.part");
        let (cancel_tx, mut rx) = watch::channel(false);
        let url = format!("{base_url}/file");

        assert!(matches!(
            run_stream(&client, &url, &part, None, None, &mut rx).await,
            Err(TransferError::ServerError { .. })
        ));
        assert!(matches!(
            run_stream(&client, &url, &part, None, None, &mut rx).await,
            Err(TransferError::ServerError { .. })
        ));
        assert!(matches!(
            run_stream(&client, &url, &part, None, None, &mut rx).await,
            Err(TransferError::Retryable { .. })
        ));
        fs::write(&part, b"0123").unwrap();
        assert!(matches!(
            run_stream(&client, &url, &part, None, None, &mut rx).await,
            Err(TransferError::Retryable { .. })
        ));
        assert!(!part.exists());
        assert_eq!(
            run_stream(&client, &url, &part, None, Some(8_192), &mut rx).await,
            Err(TransferError::InsufficientStorage)
        );
        handle.join().unwrap();

        cancel_tx.send_replace(true);
        assert_eq!(
            run_stream(&client, &url, &part, None, None, &mut rx).await,
            Err(TransferError::Cancelled)
        );
    }
}
