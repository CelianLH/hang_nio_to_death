//! Brand / platform profile configuration for NIO and ONVO (Alps).
//!
//! Centralizes upstream API origins, paths, signing salt, protocol AES keys,
//! and default User-Agent strings so all NIO defaults remain unchanged while
//! ONVO (`NIO_BRAND=onvo`) or custom overrides can be supplied via environment
//! or per-tenant encrypted config.

use md5::{Digest as _, Md5};
use sha2::Sha256;
use url::Url;

use crate::config::ConfigError;

pub(crate) const NIO_APP_ORIGIN: &str = "https://app.nio.com";
pub(crate) const NIO_STATUS_ORIGIN: &str = "https://icar.nio.com";
pub(crate) const NIO_GATEWAY_ORIGIN: &str = "https://gateway-front-external.nio.com";
pub(crate) const NIO_SIGNING_SALT: &str = "2bc9b00fdcf8f7ded6d77afdd7077e79";
// Protocol constants used by the upstream encrypted payloads, not account credentials.
pub(crate) const NIO_MOBILE_AES_KEY: [u8; 32] = *b"13579bdf02468ace13579bdf02468ace";
pub(crate) const NIO_MOBILE_AES_IV: [u8; 16] = *b"2468ace13579bdf0";
pub(crate) const NIO_RESPONSE_AES_KEY: [u8; 16] = *b"kc1$[41_fpqxeg70";
pub(crate) const NIO_RESPONSE_AES_IV: [u8; 16] = *b"g3QNdti5qCEoFVCj";

pub(crate) const NIO_STATION_PATH_PREFIX: &str = "/nio/app/bff/map/resources/v1/swap/";
pub(crate) const NIO_NEARBY_AROUND_PATH: &str = "/app/api/pe/map/resources/v1/scene/around/recall";
pub(crate) const NIO_STATION_SEARCH_PATH: &str = "/app/api/pe/map/resources/v1/scene/search";
pub(crate) const NIO_COUPON_PATH: &str = "/moat/10086/n/c/uds/api/coupon/list";
pub(crate) const NIO_CHECKIN_PATH: &str = "/c/award_cn/checkin";
pub(crate) const NIO_VEHICLE_USER_AGENT: &str =
    "VehicleWidgetExtension/6.9.0 (com.do1.WeiLaiApp.NIOVehicleWidget; build:2672) Alamofire/5.9.1";

pub(crate) const ONVO_APP_ORIGIN: &str = "https://app-alps.nio.com";
pub(crate) const ONVO_STATUS_ORIGIN: &str = "https://icar.onvo.cn";
pub(crate) const ONVO_SWITCH_CARS_PATH: &str = "/api/1/poseidon/switch/cars";
pub(crate) const ONVO_STATION_PATH_PREFIX: &str = "/alps/app/bff/map/resources/v1/swap/";
pub(crate) const ONVO_NEARBY_AROUND_PATH: &str =
    "/alps/app/bff/map/resources/v1/scene/around/recall";
pub(crate) const ONVO_STATION_SEARCH_PATH: &str = "/alps/app/bff/map/resources/v1/scene/search";
pub(crate) const ONVO_COUPON_PATH: &str = "/app/api/coupon/v2/coupon/list";
// Protocol constants used by ONVO (`app-alps.nio.com`) encrypted map/station payloads,
// not account credentials.
pub(crate) const ONVO_RESPONSE_AES_KEY: [u8; 16] = *b"dx5$[q2_g89m$]x6";
pub(crate) const ONVO_RESPONSE_AES_IV: [u8; 16] = *b"pdldqkq0squnOcvb";

const DEFAULT_SMS_PATH: &str = "/n/a/user/encryption/access/verification_code";
const DEFAULT_LOGIN_PATH: &str = "/n/a/user/encryption/access/app/login";
const DEFAULT_WIDGET_INFO_PATH: &str = "/app/api/icar/v2/widget/info";
const DEFAULT_SWITCH_CARS_PATH: &str = "/app/api/icar/v2/switch/cars";
const DEFAULT_ORDER_DETAIL_PATH_PREFIX: &str = "/app/api/pe/v1/swap/order/";
const MAX_PARAM_LEN: usize = 256;

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Brand {
    #[default]
    Nio,
    Onvo,
}

impl Brand {
    pub fn parse(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "nio" => Some(Self::Nio),
            "onvo" | "alps" => Some(Self::Onvo),
            _ => None,
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Nio => "nio",
            Self::Onvo => "onvo",
        }
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum SignHashType {
    #[default]
    Md5,
    Sha256,
}

pub type LoginHashType = SignHashType;

impl SignHashType {
    pub fn parse(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "md5" => Some(Self::Md5),
            "sha256" => Some(Self::Sha256),
            _ => None,
        }
    }

    pub fn query_param(self) -> Option<(&'static str, &'static str)> {
        match self {
            Self::Md5 => None,
            Self::Sha256 => Some(("hash_type", "sha256")),
        }
    }

    pub fn digest_hex(self, material: &str) -> String {
        match self {
            Self::Md5 => format!("{:x}", Md5::digest(material.as_bytes())),
            Self::Sha256 => format!("{:x}", Sha256::digest(material.as_bytes())),
        }
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct BrandProfile {
    pub brand: Brand,
    pub app_origin: String,
    pub status_origin: String,
    pub switch_cars_origin: Option<String>,
    pub gateway_origin: String,
    pub signing_salt: String,
    pub sign_hash_type: SignHashType,
    pub login_hash_type: SignHashType,
    pub mobile_aes_key: [u8; 32],
    pub mobile_aes_iv: [u8; 16],
    pub response_aes_key: [u8; 16],
    pub response_aes_iv: [u8; 16],
    pub user_agent: Option<String>,
    pub login_user_agent: Option<String>,
    pub vehicle_user_agent: Option<String>,
    pub sms_path: String,
    pub login_path: String,
    pub widget_info_path: String,
    pub switch_cars_path: String,
    pub station_path_prefix: String,
    pub nearby_around_path: String,
    pub station_search_path: String,
    pub coupon_path: String,
    pub checkin_path: String,
    pub order_detail_path_prefix: String,
    pub default_model_type: String,
}

impl Default for BrandProfile {
    fn default() -> Self {
        Self::nio()
    }
}

impl BrandProfile {
    pub fn nio() -> Self {
        Self {
            brand: Brand::Nio,
            app_origin: NIO_APP_ORIGIN.to_owned(),
            status_origin: NIO_STATUS_ORIGIN.to_owned(),
            switch_cars_origin: None,
            gateway_origin: NIO_GATEWAY_ORIGIN.to_owned(),
            signing_salt: NIO_SIGNING_SALT.to_owned(),
            sign_hash_type: SignHashType::Md5,
            login_hash_type: SignHashType::Md5,
            mobile_aes_key: NIO_MOBILE_AES_KEY,
            mobile_aes_iv: NIO_MOBILE_AES_IV,
            response_aes_key: NIO_RESPONSE_AES_KEY,
            response_aes_iv: NIO_RESPONSE_AES_IV,
            user_agent: None,
            login_user_agent: None,
            vehicle_user_agent: None,
            sms_path: DEFAULT_SMS_PATH.to_owned(),
            login_path: DEFAULT_LOGIN_PATH.to_owned(),
            widget_info_path: DEFAULT_WIDGET_INFO_PATH.to_owned(),
            switch_cars_path: DEFAULT_SWITCH_CARS_PATH.to_owned(),
            station_path_prefix: NIO_STATION_PATH_PREFIX.to_owned(),
            nearby_around_path: NIO_NEARBY_AROUND_PATH.to_owned(),
            station_search_path: NIO_STATION_SEARCH_PATH.to_owned(),
            coupon_path: NIO_COUPON_PATH.to_owned(),
            checkin_path: NIO_CHECKIN_PATH.to_owned(),
            order_detail_path_prefix: DEFAULT_ORDER_DETAIL_PATH_PREFIX.to_owned(),
            default_model_type: "ET5T".to_owned(),
        }
    }

    pub fn onvo_base(signing_salt: impl Into<String>) -> Self {
        Self {
            brand: Brand::Onvo,
            app_origin: ONVO_APP_ORIGIN.to_owned(),
            status_origin: ONVO_STATUS_ORIGIN.to_owned(),
            switch_cars_origin: None,
            gateway_origin: NIO_GATEWAY_ORIGIN.to_owned(),
            signing_salt: signing_salt.into(),
            sign_hash_type: SignHashType::Sha256,
            login_hash_type: SignHashType::Sha256,
            mobile_aes_key: NIO_MOBILE_AES_KEY,
            mobile_aes_iv: NIO_MOBILE_AES_IV,
            response_aes_key: ONVO_RESPONSE_AES_KEY,
            response_aes_iv: ONVO_RESPONSE_AES_IV,
            user_agent: None,
            login_user_agent: None,
            vehicle_user_agent: None,
            sms_path: DEFAULT_SMS_PATH.to_owned(),
            login_path: DEFAULT_LOGIN_PATH.to_owned(),
            widget_info_path: DEFAULT_WIDGET_INFO_PATH.to_owned(),
            switch_cars_path: ONVO_SWITCH_CARS_PATH.to_owned(),
            station_path_prefix: ONVO_STATION_PATH_PREFIX.to_owned(),
            nearby_around_path: ONVO_NEARBY_AROUND_PATH.to_owned(),
            station_search_path: ONVO_STATION_SEARCH_PATH.to_owned(),
            coupon_path: ONVO_COUPON_PATH.to_owned(),
            checkin_path: NIO_CHECKIN_PATH.to_owned(),
            order_detail_path_prefix: DEFAULT_ORDER_DETAIL_PATH_PREFIX.to_owned(),
            default_model_type: "L60".to_owned(),
        }
    }

    pub fn from_lookup(non_empty: &impl Fn(&str) -> Option<String>) -> Result<Self, ConfigError> {
        let brand = match non_empty("NIO_BRAND") {
            Some(raw) => Brand::parse(&raw).ok_or_else(|| ConfigError::Invalid {
                name: "NIO_BRAND",
                message: "use nio or onvo".to_owned(),
            })?,
            None => Brand::Nio,
        };

        let signing_salt = match non_empty("NIO_SIGNING_SALT") {
            Some(raw) => validate_signing_salt(raw)?,
            None => match brand {
                Brand::Nio => NIO_SIGNING_SALT.to_owned(),
                Brand::Onvo => {
                    return Err(ConfigError::Invalid {
                        name: "NIO_SIGNING_SALT",
                        message: format!(
                            "NIO_SIGNING_SALT is required when NIO_BRAND={}",
                            brand.as_str()
                        ),
                    });
                }
            },
        };

        let mut profile = match brand {
            Brand::Nio => {
                let mut nio = Self::nio();
                nio.signing_salt = signing_salt;
                nio
            }
            Brand::Onvo => Self::onvo_base(signing_salt),
        };

        if let Some(raw) = non_empty("NIO_APP_ORIGIN") {
            profile.app_origin = parse_https_origin("NIO_APP_ORIGIN", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_STATUS_ORIGIN") {
            profile.status_origin = parse_https_origin("NIO_STATUS_ORIGIN", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_SWITCH_CARS_ORIGIN") {
            profile.switch_cars_origin = Some(parse_https_origin("NIO_SWITCH_CARS_ORIGIN", &raw)?);
        }
        if let Some(raw) = non_empty("NIO_GATEWAY_ORIGIN") {
            profile.gateway_origin = parse_https_origin("NIO_GATEWAY_ORIGIN", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_SIGN_HASH_TYPE") {
            let parsed = SignHashType::parse(&raw).ok_or_else(|| ConfigError::Invalid {
                name: "NIO_SIGN_HASH_TYPE",
                message: "use md5 or sha256".to_owned(),
            })?;
            profile.sign_hash_type = parsed;
            profile.login_hash_type = parsed;
        }
        if let Some(raw) = non_empty("NIO_LOGIN_HASH_TYPE") {
            profile.login_hash_type =
                SignHashType::parse(&raw).ok_or_else(|| ConfigError::Invalid {
                    name: "NIO_LOGIN_HASH_TYPE",
                    message: "use md5 or sha256".to_owned(),
                })?;
        }

        if let Some(raw) = non_empty("NIO_SMS_PATH") {
            profile.sms_path = parse_api_path("NIO_SMS_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_LOGIN_PATH") {
            profile.login_path = parse_api_path("NIO_LOGIN_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_WIDGET_INFO_PATH") {
            profile.widget_info_path = parse_api_path("NIO_WIDGET_INFO_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_SWITCH_CARS_PATH") {
            profile.switch_cars_path = parse_api_path("NIO_SWITCH_CARS_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_STATION_PATH_PREFIX") {
            profile.station_path_prefix = parse_api_path("NIO_STATION_PATH_PREFIX", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_NEARBY_AROUND_PATH") {
            profile.nearby_around_path = parse_api_path("NIO_NEARBY_AROUND_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_STATION_SEARCH_PATH") {
            profile.station_search_path = parse_api_path("NIO_STATION_SEARCH_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_COUPON_PATH") {
            profile.coupon_path = parse_api_path("NIO_COUPON_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_CHECKIN_PATH") {
            profile.checkin_path = parse_api_path("NIO_CHECKIN_PATH", &raw)?;
        }
        if let Some(raw) = non_empty("NIO_ORDER_DETAIL_PATH_PREFIX") {
            profile.order_detail_path_prefix =
                parse_api_path("NIO_ORDER_DETAIL_PATH_PREFIX", &raw)?;
        }

        match (
            non_empty("NIO_MOBILE_AES_KEY"),
            non_empty("NIO_MOBILE_AES_IV"),
        ) {
            (None, None) => {}
            (Some(key), Some(iv)) => {
                profile.mobile_aes_key = parse_fixed_bytes("NIO_MOBILE_AES_KEY", &key)?;
                profile.mobile_aes_iv = parse_fixed_bytes("NIO_MOBILE_AES_IV", &iv)?;
            }
            (None, Some(_)) => {
                return Err(ConfigError::Invalid {
                    name: "NIO_MOBILE_AES_KEY",
                    message: "must be configured together with NIO_MOBILE_AES_IV".to_owned(),
                });
            }
            (Some(_), None) => {
                return Err(ConfigError::Invalid {
                    name: "NIO_MOBILE_AES_IV",
                    message: "must be configured together with NIO_MOBILE_AES_KEY".to_owned(),
                });
            }
        }

        match (
            non_empty("NIO_RESPONSE_AES_KEY"),
            non_empty("NIO_RESPONSE_AES_IV"),
        ) {
            (None, None) => {}
            (Some(key), Some(iv)) => {
                profile.response_aes_key = parse_fixed_bytes("NIO_RESPONSE_AES_KEY", &key)?;
                profile.response_aes_iv = parse_fixed_bytes("NIO_RESPONSE_AES_IV", &iv)?;
            }
            (None, Some(_)) => {
                return Err(ConfigError::Invalid {
                    name: "NIO_RESPONSE_AES_KEY",
                    message: "must be configured together with NIO_RESPONSE_AES_IV".to_owned(),
                });
            }
            (Some(_), None) => {
                return Err(ConfigError::Invalid {
                    name: "NIO_RESPONSE_AES_IV",
                    message: "must be configured together with NIO_RESPONSE_AES_KEY".to_owned(),
                });
            }
        }

        if let Some(raw) = non_empty("NIO_USER_AGENT") {
            profile.user_agent = Some(parse_user_agent("NIO_USER_AGENT", raw)?);
        }
        if let Some(raw) = non_empty("NIO_LOGIN_USER_AGENT") {
            profile.login_user_agent = Some(parse_user_agent("NIO_LOGIN_USER_AGENT", raw)?);
        }
        if let Some(raw) = non_empty("NIO_VEHICLE_USER_AGENT") {
            profile.vehicle_user_agent = Some(parse_user_agent("NIO_VEHICLE_USER_AGENT", raw)?);
        }

        Ok(profile)
    }

    pub fn default_app_id(&self) -> Option<&'static str> {
        match self.brand {
            Brand::Nio => Some("10002"),
            Brand::Onvo => None,
        }
    }

    pub fn default_app_version(&self) -> &'static str {
        match self.brand {
            Brand::Nio => "6.9.0",
            Brand::Onvo => "2.10.0",
        }
    }

    pub fn app_host(&self) -> Option<String> {
        Url::parse(&self.app_origin)
            .ok()
            .and_then(|url| url.host_str().map(str::to_ascii_lowercase))
    }

    pub fn widget_info_url(&self) -> String {
        format!("{}{}", self.app_origin, self.widget_info_path)
    }

    pub fn switch_cars_origin(&self) -> &str {
        self.switch_cars_origin
            .as_deref()
            .unwrap_or(match self.brand {
                Brand::Nio => &self.app_origin,
                Brand::Onvo => &self.status_origin,
            })
    }

    pub fn switch_cars_url(&self) -> String {
        format!("{}{}", self.switch_cars_origin(), self.switch_cars_path)
    }

    pub fn login_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.login_user_agent {
            return ua.clone();
        }
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NextevCar/{app_ver} (iPad; iOS)"),
            Brand::Onvo => format!("Onvo/{app_ver} (Android)"),
        }
    }

    pub fn vehicle_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.vehicle_user_agent {
            return ua.clone();
        }
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => NIO_VEHICLE_USER_AGENT.to_owned(),
            Brand::Onvo => format!("Onvo/{app_ver}"),
        }
    }

    pub fn app_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NextevCar/{app_ver}"),
            Brand::Onvo => format!("Onvo/{app_ver}"),
        }
    }

    pub fn station_search_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => {
                format!("NextevCar/{app_ver} (independent Rust station-search client)")
            }
            Brand::Onvo => format!("Onvo/{app_ver} (independent Rust station-search client)"),
        }
    }

    pub fn swap_order_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NextevCar/{app_ver} (independent Rust swap-order client)"),
            Brand::Onvo => format!("Onvo/{app_ver} (independent Rust swap-order client)"),
        }
    }

    pub fn rewards_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NIO/{app_ver}"),
            Brand::Onvo => format!("Onvo/{app_ver}"),
        }
    }

    pub fn control_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NextevCar/{app_ver} (independent Rust client)"),
            Brand::Onvo => format!("Onvo/{app_ver} (independent Rust client)"),
        }
    }

    pub fn issuer_user_agent(&self, app_ver: &str) -> String {
        if let Some(ua) = &self.user_agent {
            return ua.clone();
        }
        match self.brand {
            Brand::Nio => format!("NextevCar/{app_ver} (independent Rust issuer)"),
            Brand::Onvo => format!("Onvo/{app_ver} (independent Rust issuer)"),
        }
    }
}

fn validate_signing_salt(raw: String) -> Result<String, ConfigError> {
    if raw.is_empty()
        || raw.len() > MAX_PARAM_LEN
        || raw.chars().any(|ch| ch.is_whitespace() || ch.is_control())
    {
        return Err(ConfigError::Invalid {
            name: "NIO_SIGNING_SALT",
            message: "must be 1..=256 non-whitespace characters".to_owned(),
        });
    }
    Ok(raw)
}

fn parse_https_origin(name: &'static str, raw: &str) -> Result<String, ConfigError> {
    let url = Url::parse(raw).map_err(|error| ConfigError::Invalid {
        name,
        message: error.to_string(),
    })?;
    if url.scheme() != "https"
        || url.host_str().is_none()
        || !matches!(url.path(), "" | "/")
        || url.query().is_some()
        || url.fragment().is_some()
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return Err(ConfigError::Invalid {
            name,
            message: "must be an HTTPS origin without path, query, or userinfo".to_owned(),
        });
    }
    Ok(url.origin().ascii_serialization())
}

fn parse_api_path(name: &'static str, raw: &str) -> Result<String, ConfigError> {
    if !raw.starts_with('/')
        || raw.len() > MAX_PARAM_LEN
        || raw.contains(['?', '#'])
        || raw.chars().any(|ch| ch.is_whitespace() || ch.is_control())
    {
        return Err(ConfigError::Invalid {
            name,
            message: "must start with '/' and contain no whitespace, '?', or '#'".to_owned(),
        });
    }
    Ok(raw.to_owned())
}

fn parse_user_agent(name: &'static str, raw: String) -> Result<String, ConfigError> {
    if raw.is_empty() || raw.len() > MAX_PARAM_LEN || raw.chars().any(char::is_control) {
        return Err(ConfigError::Invalid {
            name,
            message: "must be 1..=256 characters without control characters".to_owned(),
        });
    }
    Ok(raw)
}

fn parse_fixed_bytes<const N: usize>(
    name: &'static str,
    raw: &str,
) -> Result<[u8; N], ConfigError> {
    if let Some(hex) = raw
        .strip_prefix("hex:")
        .or_else(|| raw.strip_prefix("HEX:"))
    {
        if hex.len() != N * 2 {
            return Err(ConfigError::Invalid {
                name,
                message: format!("hex value must contain {} hexadecimal characters", N * 2),
            });
        }
        let mut out = [0u8; N];
        let (pairs, _) = hex.as_bytes().as_chunks::<2>();
        for (index, &[hi_byte, lo_byte]) in pairs.iter().enumerate() {
            let hi = hex_nibble(hi_byte).ok_or_else(|| ConfigError::Invalid {
                name,
                message: "invalid hexadecimal character".to_owned(),
            })?;
            let lo = hex_nibble(lo_byte).ok_or_else(|| ConfigError::Invalid {
                name,
                message: "invalid hexadecimal character".to_owned(),
            })?;
            out[index] = (hi << 4) | lo;
        }
        return Ok(out);
    }
    raw.as_bytes().try_into().map_err(|_| ConfigError::Invalid {
        name,
        message: format!("must be {N} raw bytes or hex:<{} hex chars>", N * 2),
    })
}

fn hex_nibble(byte: u8) -> Option<u8> {
    match byte {
        b'0'..=b'9' => Some(byte - b'0'),
        b'a'..=b'f' => Some(byte - b'a' + 10),
        b'A'..=b'F' => Some(byte - b'A' + 10),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use std::collections::HashMap;

    use super::*;

    fn lookup_from(pairs: &[(&str, &str)]) -> impl Fn(&str) -> Option<String> {
        let map: HashMap<String, String> = pairs
            .iter()
            .map(|(k, v)| ((*k).to_owned(), (*v).to_owned()))
            .collect();
        move |name: &str| {
            map.get(name)
                .map(|s| s.trim().to_owned())
                .filter(|s| !s.is_empty())
        }
    }

    #[test]
    fn default_brand_is_nio_with_exact_protocol_constants() {
        let profile = BrandProfile::from_lookup(&lookup_from(&[])).unwrap();
        assert_eq!(profile, BrandProfile::nio());
        assert_eq!(profile.brand, Brand::Nio);
        assert_eq!(profile.app_origin, "https://app.nio.com");
        assert_eq!(profile.status_origin, "https://icar.nio.com");
        assert_eq!(
            profile.gateway_origin,
            "https://gateway-front-external.nio.com"
        );
        assert_eq!(profile.signing_salt, "2bc9b00fdcf8f7ded6d77afdd7077e79");
        assert_eq!(profile.sign_hash_type, SignHashType::Md5);
        assert_eq!(profile.login_hash_type, SignHashType::Md5);
        assert_eq!(profile.default_app_id(), Some("10002"));
        assert_eq!(profile.default_app_version(), "6.9.0");
        assert_eq!(profile.app_host().as_deref(), Some("app.nio.com"));
        assert_eq!(
            profile.switch_cars_url(),
            "https://app.nio.com/app/api/icar/v2/switch/cars"
        );
        assert_eq!(
            profile.station_path_prefix,
            "/nio/app/bff/map/resources/v1/swap/"
        );
        assert_eq!(profile.vehicle_user_agent("6.9.0"), NIO_VEHICLE_USER_AGENT);
    }

    #[test]
    fn onvo_preset_requires_explicit_salt_and_applies_alps_endpoints() {
        let missing_salt = BrandProfile::from_lookup(&lookup_from(&[("NIO_BRAND", "onvo")]));
        assert!(matches!(
            missing_salt,
            Err(ConfigError::Invalid {
                name: "NIO_SIGNING_SALT",
                ..
            })
        ));

        let onvo = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_BRAND", "ALPS"),
            ("NIO_SIGNING_SALT", "onvo-test-salt"),
        ]))
        .unwrap();
        assert_eq!(onvo.brand, Brand::Onvo);
        assert_eq!(onvo.app_origin, "https://app-alps.nio.com");
        assert_eq!(onvo.status_origin, "https://icar.onvo.cn");
        assert_eq!(onvo.sign_hash_type, SignHashType::Sha256);
        assert_eq!(onvo.login_hash_type, SignHashType::Sha256);
        assert_eq!(onvo.app_host().as_deref(), Some("app-alps.nio.com"));
        assert_eq!(onvo.default_app_id(), None);
        assert_eq!(onvo.default_app_version(), "2.10.0");
        assert_eq!(
            onvo.switch_cars_url(),
            "https://icar.onvo.cn/api/1/poseidon/switch/cars"
        );
        assert_eq!(
            onvo.station_path_prefix,
            "/alps/app/bff/map/resources/v1/swap/"
        );
        assert_eq!(
            onvo.nearby_around_path,
            "/alps/app/bff/map/resources/v1/scene/around/recall"
        );
        assert_eq!(
            onvo.station_search_path,
            "/alps/app/bff/map/resources/v1/scene/search"
        );
        assert_eq!(onvo.coupon_path, "/app/api/coupon/v2/coupon/list");

        let custom = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_BRAND", "onvo"),
            ("NIO_SIGNING_SALT", "onvo-test-salt"),
            ("NIO_SWITCH_CARS_ORIGIN", "https://app-alps.nio.com"),
            ("NIO_SIGN_HASH_TYPE", "md5"),
        ]))
        .unwrap();
        assert_eq!(custom.sign_hash_type, SignHashType::Md5);
        assert_eq!(custom.login_hash_type, SignHashType::Md5);
        assert_eq!(
            custom.switch_cars_url(),
            "https://app-alps.nio.com/api/1/poseidon/switch/cars"
        );

        let override_login = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_BRAND", "onvo"),
            ("NIO_SIGNING_SALT", "onvo-test-salt"),
            ("NIO_SIGN_HASH_TYPE", "md5"),
            ("NIO_LOGIN_HASH_TYPE", "sha256"),
        ]))
        .unwrap();
        assert_eq!(override_login.sign_hash_type, SignHashType::Md5);
        assert_eq!(override_login.login_hash_type, SignHashType::Sha256);

        let invalid_sign_hash =
            BrandProfile::from_lookup(&lookup_from(&[("NIO_SIGN_HASH_TYPE", "sha1")]));
        assert!(matches!(
            invalid_sign_hash,
            Err(ConfigError::Invalid {
                name: "NIO_SIGN_HASH_TYPE",
                ..
            })
        ));

        let invalid_hash =
            BrandProfile::from_lookup(&lookup_from(&[("NIO_LOGIN_HASH_TYPE", "sha1")]));
        assert!(matches!(
            invalid_hash,
            Err(ConfigError::Invalid {
                name: "NIO_LOGIN_HASH_TYPE",
                ..
            })
        ));
    }

    #[test]
    fn rejects_invalid_brand_and_insecure_or_non_origin_urls() {
        assert!(matches!(
            BrandProfile::from_lookup(&lookup_from(&[("NIO_BRAND", "firefly")])),
            Err(ConfigError::Invalid {
                name: "NIO_BRAND",
                ..
            })
        ));
        assert!(matches!(
            BrandProfile::from_lookup(&lookup_from(&[("NIO_APP_ORIGIN", "http://app.nio.com")])),
            Err(ConfigError::Invalid {
                name: "NIO_APP_ORIGIN",
                ..
            })
        ));
        assert!(matches!(
            BrandProfile::from_lookup(&lookup_from(&[(
                "NIO_APP_ORIGIN",
                "https://app.nio.com/extra/path"
            )])),
            Err(ConfigError::Invalid {
                name: "NIO_APP_ORIGIN",
                ..
            })
        ));
        assert!(matches!(
            BrandProfile::from_lookup(&lookup_from(&[(
                "NIO_STATUS_ORIGIN",
                "https://icar.onvo.cn?x=1"
            )])),
            Err(ConfigError::Invalid {
                name: "NIO_STATUS_ORIGIN",
                ..
            })
        ));
    }

    #[test]
    fn parses_paired_aes_keys_in_raw_or_hex_and_rejects_partial_pairs() {
        assert!(matches!(
            BrandProfile::from_lookup(&lookup_from(&[(
                "NIO_RESPONSE_AES_KEY",
                "0123456789abcdef"
            )])),
            Err(ConfigError::Invalid {
                name: "NIO_RESPONSE_AES_IV",
                ..
            })
        ));

        let raw = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_RESPONSE_AES_KEY", "0123456789abcdef"),
            ("NIO_RESPONSE_AES_IV", "fedcba9876543210"),
        ]))
        .unwrap();
        assert_eq!(&raw.response_aes_key, b"0123456789abcdef");
        assert_eq!(&raw.response_aes_iv, b"fedcba9876543210");

        let hex = BrandProfile::from_lookup(&lookup_from(&[
            (
                "NIO_MOBILE_AES_KEY",
                "hex:000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f",
            ),
            ("NIO_MOBILE_AES_IV", "HEX:a0a1a2a3a4a5a6a7a8a9aaabacadaeaf"),
        ]))
        .unwrap();
        assert_eq!(hex.mobile_aes_key[0], 0x00);
        assert_eq!(hex.mobile_aes_key[31], 0x1f);
        assert_eq!(hex.mobile_aes_iv[0], 0xa0);
        assert_eq!(hex.mobile_aes_iv[15], 0xaf);
    }

    #[test]
    fn user_agent_overrides_follow_precedence() {
        let global =
            BrandProfile::from_lookup(&lookup_from(&[("NIO_USER_AGENT", "CustomGlobal/1.0")]))
                .unwrap();
        assert_eq!(global.login_user_agent("1.0"), "CustomGlobal/1.0");
        assert_eq!(global.vehicle_user_agent("1.0"), "CustomGlobal/1.0");
        assert_eq!(global.app_user_agent("1.0"), "CustomGlobal/1.0");

        let specific = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_USER_AGENT", "CustomGlobal/1.0"),
            ("NIO_LOGIN_USER_AGENT", "LoginSpecific/2.0"),
            ("NIO_VEHICLE_USER_AGENT", "VehicleSpecific/3.0"),
        ]))
        .unwrap();
        assert_eq!(specific.login_user_agent("1.0"), "LoginSpecific/2.0");
        assert_eq!(specific.vehicle_user_agent("1.0"), "VehicleSpecific/3.0");
        assert_eq!(specific.app_user_agent("1.0"), "CustomGlobal/1.0");
    }

    #[test]
    fn onvo_profile_uses_onvo_response_aes_defaults_while_nio_unchanged() {
        let nio = BrandProfile::nio();
        assert_eq!(nio.response_aes_key, NIO_RESPONSE_AES_KEY);
        assert_eq!(nio.response_aes_iv, NIO_RESPONSE_AES_IV);

        let onvo = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_BRAND", "onvo"),
            ("NIO_SIGNING_SALT", "onvo-salt"),
        ]))
        .unwrap();
        assert_eq!(onvo.response_aes_key, ONVO_RESPONSE_AES_KEY);
        assert_eq!(onvo.response_aes_iv, ONVO_RESPONSE_AES_IV);

        let overridden = BrandProfile::from_lookup(&lookup_from(&[
            ("NIO_BRAND", "onvo"),
            ("NIO_SIGNING_SALT", "onvo-salt"),
            ("NIO_RESPONSE_AES_KEY", "0123456789abcdef"),
            ("NIO_RESPONSE_AES_IV", "fedcba9876543210"),
        ]))
        .unwrap();
        assert_eq!(&overridden.response_aes_key, b"0123456789abcdef");
        assert_eq!(&overridden.response_aes_iv, b"fedcba9876543210");
    }
}
