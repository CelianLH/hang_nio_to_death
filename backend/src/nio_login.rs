use std::{
    sync::Mutex,
    time::{Duration, Instant},
};

use aes::Aes256;
use base64::{Engine, engine::general_purpose::STANDARD};
use cbc::cipher::{BlockEncryptMut, KeyIvInit, block_padding::Pkcs7};
use chrono::Utc;
use rand::{Rng, distributions::Uniform};
use reqwest::{
    Client,
    header::{HeaderMap, SET_COOKIE},
};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use thiserror::Error;
use url::Url;
use uuid::Uuid;

use crate::brand::{BrandProfile, LoginHashType};

#[derive(Clone)]
pub struct LoginProfile {
    pub app_id: String,
    pub region: String,
    pub lang: String,
    pub app_ver: String,
    pub device_id: String,
    pub brand: BrandProfile,
}

pub struct NioLogin {
    client: Client,
    profile: LoginProfile,
    sms_gate: tokio::sync::Mutex<()>,
    pending: Mutex<Option<Pending>>,
}

struct Pending {
    id: Uuid,
    mobile: String,
    cookie: String,
    session_id: Uuid,
    created: Instant,
}

#[derive(Deserialize)]
pub struct SmsInput {
    pub mobile: String,
}

#[derive(Deserialize)]
pub struct LoginInput {
    pub challenge_id: Uuid,
    pub verification_code: String,
}

#[derive(Serialize)]
pub struct SmsOutcome {
    pub challenge_id: Uuid,
    pub expires_in_seconds: u64,
}

#[derive(Debug, Error)]
pub enum LoginError {
    #[error("invalid mobile number or verification code")]
    InvalidInput,
    #[error("no matching unexpired SMS challenge")]
    NoChallenge,
    #[error("NIO login request failed")]
    Transport(#[source] reqwest::Error),
    #[error("NIO login returned an invalid response")]
    InvalidResponse,
    #[error("NIO login returned HTTP {0}")]
    HttpStatus(reqwest::StatusCode),
    #[error("NIO login was rejected: {code}")]
    Rejected {
        code: String,
        message: Option<String>,
        display_msg: Option<String>,
    },
}

impl NioLogin {
    pub fn new(profile: LoginProfile) -> Result<Self, reqwest::Error> {
        Ok(Self {
            client: Client::builder()
                .timeout(Duration::from_secs(20))
                .redirect(reqwest::redirect::Policy::none())
                .build()?,
            profile,
            sms_gate: tokio::sync::Mutex::new(()),
            pending: Mutex::new(None),
        })
    }

    pub async fn send_sms(&self, input: SmsInput) -> Result<SmsOutcome, LoginError> {
        if input.mobile.len() != 11
            || !matches!(input.mobile.as_bytes().get(1), Some(b'3'..=b'9'))
            || !input.mobile.bytes().all(|b| b.is_ascii_digit())
        {
            return Err(LoginError::InvalidInput);
        }
        let _sms_guard = self.sms_gate.lock().await;
        let mobile = encrypt_mobile_with(
            &input.mobile,
            &self.profile.brand.mobile_aes_key,
            &self.profile.brand.mobile_aes_iv,
        )?;
        // A new SMS request supersedes the previous challenge, including when it fails.
        *self.pending.lock().unwrap() = None;
        let session_id = Uuid::new_v4();
        let nonce: String = rand::thread_rng()
            .sample_iter(Uniform::new_inclusive(b'A', b'Z'))
            .take(32)
            .map(char::from)
            .collect();
        let form = vec![
            ("classifier", "login".to_owned()),
            ("client_id", self.profile.device_id.clone()),
            ("country_code", "86".to_owned()),
            ("device_id", self.profile.device_id.clone()),
            ("mobile", mobile.clone()),
            ("nonce", nonce),
            ("terminal", r#"{"model":"iPad","name":"iPad"}"#.to_owned()),
        ];
        let sms_path = self.profile.brand.sms_path.clone();
        let (payload, headers) = self.post(&sms_path, &form, session_id, None).await?;
        check_business(&payload)?;
        let cookie = routing_cookie(&headers)?;
        let id = Uuid::new_v4();
        *self.pending.lock().unwrap() = Some(Pending {
            id,
            mobile,
            cookie,
            session_id,
            created: Instant::now(),
        });
        Ok(SmsOutcome {
            challenge_id: id,
            expires_in_seconds: 600,
        })
    }

    pub async fn login(&self, input: LoginInput) -> Result<Value, LoginError> {
        if input.verification_code.len() != 6
            || !input.verification_code.bytes().all(|b| b.is_ascii_digit())
        {
            return Err(LoginError::InvalidInput);
        }
        // Consume before sending: an ambiguous network result must not be replayed.
        let pending = {
            let mut guard = self.pending.lock().unwrap();
            if !guard.as_ref().is_some_and(|pending| {
                pending.id == input.challenge_id
                    && pending.created.elapsed() <= Duration::from_secs(600)
            }) {
                return Err(LoginError::NoChallenge);
            }
            guard.take().unwrap()
        };
        let form = vec![
            ("client_id", self.profile.device_id.clone()),
            ("country_code", "86".to_owned()),
            ("device_id", self.profile.device_id.clone()),
            ("mobile", pending.mobile),
            ("terminal", r#"{"name":"iPad","model":"iPad"}"#.to_owned()),
            ("verification_code", input.verification_code),
        ];
        let login_path = self.profile.brand.login_path.clone();
        let (payload, _) = self
            .post(
                &login_path,
                &form,
                pending.session_id,
                Some(&pending.cookie),
            )
            .await?;
        check_business(&payload)?;
        let data = payload
            .get("data")
            .and_then(Value::as_object)
            .ok_or(LoginError::InvalidResponse)?;
        for key in ["access_token", "refresh_token", "token_key", "token_type"] {
            let value = data
                .get(key)
                .and_then(Value::as_str)
                .ok_or(LoginError::InvalidResponse)?;
            if value.is_empty() || value.len() > 4096 || value.chars().any(char::is_whitespace) {
                return Err(LoginError::InvalidResponse);
            }
        }
        if !data["token_type"]
            .as_str()
            .unwrap()
            .eq_ignore_ascii_case("bearer")
        {
            return Err(LoginError::InvalidResponse);
        }
        Ok(json!({ "result_code": "success", "data": data }))
    }

    async fn post(
        &self,
        path: &str,
        form: &[(&str, String)],
        session_id: Uuid,
        cookie: Option<&str>,
    ) -> Result<(Value, HeaderMap), LoginError> {
        let query = vec![
            ("app_id", self.profile.app_id.clone()),
            ("region", self.profile.region.clone()),
            ("lang", self.profile.lang.clone()),
            ("app_ver", self.profile.app_ver.clone()),
            ("timestamp", Utc::now().timestamp().to_string()),
            ("device_id", self.profile.device_id.clone()),
        ];
        let url = signed_url_with(
            &self.profile.brand.app_origin,
            path,
            &self.profile.brand.signing_salt,
            &query,
            form,
            self.profile.brand.login_hash_type,
        )?;
        let mut request = self
            .client
            .post(url)
            .header("Accept", "application/json,text/json,text/plain")
            .header("Accept-Language", "zh-CN")
            .header(
                "User-Agent",
                self.profile.brand.login_user_agent(&self.profile.app_ver),
            )
            .header("x-request-session-id", session_id.to_string())
            .form(form);
        if let Some(cookie) = cookie {
            request = request.header("Cookie", cookie);
        }
        let response = request.send().await.map_err(LoginError::Transport)?;
        if !response.status().is_success() {
            return Err(LoginError::HttpStatus(response.status()));
        }
        let headers = response.headers().clone();
        let raw = response.bytes().await.map_err(LoginError::Transport)?;
        if raw.len() > 1024 * 1024 {
            return Err(LoginError::InvalidResponse);
        }
        let payload = serde_json::from_slice(&raw).map_err(|_| LoginError::InvalidResponse)?;
        Ok((payload, headers))
    }
}

fn encrypt_mobile_with(mobile: &str, key: &[u8; 32], iv: &[u8; 16]) -> Result<String, LoginError> {
    let cipher = cbc::Encryptor::<Aes256>::new(key.into(), iv.into());
    Ok(STANDARD.encode(cipher.encrypt_padded_vec_mut::<Pkcs7>(mobile.as_bytes())))
}

fn signed_url_with(
    origin: &str,
    path: &str,
    salt: &str,
    query: &[(&str, String)],
    form: &[(&str, String)],
    hash_type: LoginHashType,
) -> Result<Url, LoginError> {
    let mut effective_query = query.to_vec();
    if hash_type == LoginHashType::Sha256 && !effective_query.iter().any(|(k, _)| *k == "hash_type")
    {
        effective_query.push(("hash_type", "sha256".to_owned()));
    }
    let query_encoded: Vec<String> = effective_query
        .iter()
        .map(|(k, v)| {
            let mut serializer = url::form_urlencoded::Serializer::new(String::new());
            serializer.append_pair(k, v);
            serializer.finish()
        })
        .collect();
    let mut canonical = query_encoded;
    canonical.extend(form.iter().map(|(k, v)| format!("{k}={v}")));
    canonical.sort();
    let material = format!("POST{path}?{}{}", canonical.join("&"), salt);
    let sign = hash_type.digest_hex(&material);
    let mut url =
        Url::parse(&format!("{origin}{path}")).map_err(|_| LoginError::InvalidResponse)?;
    url.query_pairs_mut()
        .extend_pairs(effective_query.iter().map(|(k, v)| (*k, v.as_str())))
        .append_pair("sign", &sign);
    Ok(url)
}

fn routing_cookie(headers: &HeaderMap) -> Result<String, LoginError> {
    let routes = headers
        .get_all(SET_COOKIE)
        .iter()
        .filter_map(|value| value.to_str().ok())
        .filter_map(|value| value.split(';').next())
        .filter_map(|value| value.strip_prefix("tgw_l7_route="))
        .collect::<Vec<_>>();
    if routes.len() != 1
        || routes[0].is_empty()
        || routes[0].len() > 4096
        || routes[0]
            .chars()
            .any(|c| c.is_control() || c == ',' || c == ';' || c.is_whitespace())
    {
        return Err(LoginError::InvalidResponse);
    }
    Ok(format!("tgw_l7_route={}", routes[0]))
}

fn check_business(payload: &Value) -> Result<(), LoginError> {
    if payload.get("result_code").and_then(Value::as_str) == Some("success") {
        return Ok(());
    }
    let code = payload
        .get("result_code")
        .and_then(Value::as_str)
        .unwrap_or("unknown")
        .to_owned();
    let safe = |key| {
        payload
            .get(key)
            .and_then(Value::as_str)
            .filter(|s| s.len() <= 500)
            .map(str::to_owned)
    };
    Err(LoginError::Rejected {
        code,
        message: safe("message"),
        display_msg: safe("display_msg"),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::brand::{NIO_MOBILE_AES_IV, NIO_MOBILE_AES_KEY, NIO_SIGNING_SALT};

    #[test]
    fn mobile_encryption_matches_independent_openssl_vector() {
        assert_eq!(
            encrypt_mobile_with("13800138000", &NIO_MOBILE_AES_KEY, &NIO_MOBILE_AES_IV).unwrap(),
            "IPPex/GQGfxQsJle8zdUaQ=="
        );
    }

    #[test]
    fn sms_signature_matches_python_client_vector() {
        let brand = BrandProfile::nio();
        let device = "a".repeat(32);
        let query = vec![
            ("app_id", "10002".into()),
            ("region", "cn".into()),
            ("lang", "zh-CN".into()),
            ("app_ver", "6.9.0".into()),
            ("timestamp", "1700000000".into()),
            ("device_id", device.clone()),
        ];
        let form = vec![
            ("classifier", "login".into()),
            ("client_id", device.clone()),
            ("country_code", "86".into()),
            ("device_id", device),
            ("mobile", "IPPex/GQGfxQsJle8zdUaQ==".into()),
            ("nonce", "A".repeat(32)),
            ("terminal", r#"{"model":"iPad","name":"iPad"}"#.into()),
        ];
        let url = signed_url_with(
            &brand.app_origin,
            &brand.sms_path,
            NIO_SIGNING_SALT,
            &query,
            &form,
            brand.login_hash_type,
        )
        .unwrap();
        assert_eq!(
            url.query_pairs().find(|(key, _)| key == "sign").unwrap().1,
            "962bf54bd43c41ebc93bb6fbcbbcb93c"
        );
    }

    #[test]
    fn custom_brand_origin_and_salt_produce_distinct_login_url() {
        let onvo = BrandProfile::onvo_base("custom-onvo-salt");
        let query = vec![("timestamp", "1700000000".into())];
        let form = vec![("device_id", "a".repeat(32))];
        let url = signed_url_with(
            &onvo.app_origin,
            &onvo.sms_path,
            &onvo.signing_salt,
            &query,
            &form,
            onvo.login_hash_type,
        )
        .unwrap();
        assert_eq!(url.host_str(), Some("app-alps.nio.com"));
        assert_eq!(
            url.query_pairs()
                .find(|(k, _)| k == "hash_type")
                .map(|(_, v)| v.into_owned())
                .as_deref(),
            Some("sha256")
        );
        let onvo_sign = url
            .query_pairs()
            .find(|(k, _)| k == "sign")
            .unwrap()
            .1
            .into_owned();
        assert_eq!(onvo_sign.len(), 64);

        let nio = BrandProfile::nio();
        let nio_url = signed_url_with(
            &nio.app_origin,
            &nio.sms_path,
            NIO_SIGNING_SALT,
            &query,
            &form,
            nio.login_hash_type,
        )
        .unwrap();
        assert_ne!(
            onvo_sign,
            nio_url.query_pairs().find(|(k, _)| k == "sign").unwrap().1
        );
    }

    #[test]
    fn routing_cookie_must_be_unique() {
        let mut headers = HeaderMap::new();
        headers.append(SET_COOKIE, "tgw_l7_route=fresh; Path=/".parse().unwrap());
        assert_eq!(routing_cookie(&headers).unwrap(), "tgw_l7_route=fresh");
        headers.append(SET_COOKIE, "tgw_l7_route=other; Path=/".parse().unwrap());
        assert!(routing_cookie(&headers).is_err());
    }
}
