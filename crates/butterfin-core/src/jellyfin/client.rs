use std::error::Error;
use std::time::Duration;

use reqwest::header::{ACCEPT, AUTHORIZATION, HeaderValue};
use serde::Serialize;

use crate::domain::{ButterfinError, DeviceIdentity};

const CLIENT_NAME: &str = "Butterfin";
const CLIENT_VERSION: &str = env!("CARGO_PKG_VERSION");

#[derive(Clone)]
pub(super) struct HttpClient {
    http: reqwest::Client,
}

impl HttpClient {
    pub(super) fn new() -> Result<Self, ButterfinError> {
        let roots = webpki_root_certs::TLS_SERVER_ROOT_CERTS
            .iter()
            .map(|der| reqwest::tls::Certificate::from_der(der.as_ref()))
            .collect::<reqwest::Result<Vec<_>>>()
            .map_err(|e| ButterfinError::Network {
                reason: format_error_chain(&e),
            })?;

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

        Ok(Self { http })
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
}
