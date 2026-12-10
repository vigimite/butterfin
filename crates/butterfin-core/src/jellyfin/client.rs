use std::collections::HashSet;
use std::error::Error;
use std::time::Duration;

use reqwest::header::{ACCEPT, AUTHORIZATION, HeaderValue};
use serde::Serialize;

use crate::domain::{ButterfinError, DeviceIdentity};

const CLIENT_NAME: &str = "Butterfin";
const CLIENT_VERSION: &str = env!("CARGO_PKG_VERSION");
const WEBSOCKET_UPGRADE_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone)]
pub(super) struct HttpClient {
    http: reqwest::Client,
    ws_http: reqwest::Client,
}

impl HttpClient {
    pub(super) fn new(extra_root_certs_der: &[Vec<u8>]) -> Result<Self, ButterfinError> {
        let extra_ders = collect_unique_extra_root_certs_der(extra_root_certs_der);
        let (http, ws_http) = match build_reqwest_clients_with_extra_ders(&extra_ders) {
            Ok(clients) => clients,
            Err(err) if extra_ders.is_empty() => return Err(err),
            Err(_) => {
                let mut valid_extra = Vec::with_capacity(extra_ders.len());
                filter_usable_root_certs(&extra_ders, &mut valid_extra);
                build_reqwest_clients_with_extra_ders(&valid_extra)?
            }
        };
        Ok(Self { http, ws_http })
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
) -> Result<(reqwest::Client, reqwest::Client), ButterfinError> {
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
    let http = reqwest::Client::builder()
        .tls_certs_only(roots)
        .gzip(true)
        .connect_timeout(Duration::from_secs(5))
        .timeout(Duration::from_secs(15))
        .user_agent(concat!("Butterfin/", env!("CARGO_PKG_VERSION")))
        .build()
        .map_err(|e| ButterfinError::Network {
            reason: format_error_chain(&e),
        })?;
    let ws_http = reqwest::Client::builder()
        .tls_certs_only(ws_roots)
        .http1_only()
        .connect_timeout(WEBSOCKET_UPGRADE_TIMEOUT)
        .user_agent(concat!("Butterfin/", env!("CARGO_PKG_VERSION")))
        .build()
        .map_err(|e| ButterfinError::Network {
            reason: format_error_chain(&e),
        })?;
    Ok((http, ws_http))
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
}
