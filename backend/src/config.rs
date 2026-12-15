use std::{
    collections::HashMap,
    env,
    net::SocketAddr,
    sync::{Arc, RwLock},
    time::Duration,
};

use thiserror::Error;

use crate::brand::BrandProfile;

/// Shared, thread-safe NIO Bearer Token holder so a successful SMS login can
/// hot-update all running clients and background tasks without restarting.
#[derive(Clone)]
pub struct SharedBearerToken(Arc<RwLock<String>>);

impl SharedBearerToken {
    pub fn normalize(token: &str) -> String {
        let trimmed = token.trim();
        trimmed
            .strip_prefix("Bearer ")
            .or_else(|| trimmed.strip_prefix("bearer "))
            .unwrap_or(trimmed)
            .trim()
            .to_owned()
    }

    pub fn new(token: impl Into<String>) -> Self {
        let raw = token.into();
        Self(Arc::new(RwLock::new(Self::normalize(&raw))))
    }

    pub fn current(&self) -> String {
        self.0
            .read()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
            .clone()
    }

    pub fn replace(&self, token: impl Into<String>) {
        let raw = token.into();
        *self
            .0
            .write()
            .unwrap_or_else(|poisoned| poisoned.into_inner()) = Self::normalize(&raw);
    }
}

impl From<String> for SharedBearerToken {
    fn from(value: String) -> Self {
        Self::new(value)
    }
}

impl From<&str> for SharedBearerToken {
    fn from(value: &str) -> Self {
        Self::new(value)
    }
}

impl std::fmt::Debug for SharedBearerToken {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("SharedBearerToken(<redacted>)")
    }
}

#[derive(Clone)]
pub struct Config {
    pub bind_addr: SocketAddr,
    pub database_url: String,
    pub poll_interval: Duration,
    pub vehicle_unlocked_poll_interval: Duration,
    pub vehicle_locked_poll_interval: Duration,
    pub post_swap_poll_count: u32,
    pub service_order_poll_interval: Duration,
    pub match_window: Duration,
    pub api_key: Option<String>,
    pub daily_checkin_enabled: bool,
    pub mcp_oauth_issuer: Option<String>,
    pub mcp_oauth_login_secret: Option<String>,
    pub station: Option<StationConfig>,
    pub station_template: Option<StationTemplateConfig>,
    pub vehicle: Option<VehicleConfig>,
    pub vehicle_login_seed: Option<VehicleLoginSeed>,
    pub login_profile: Option<crate::nio_login::LoginProfile>,
    pub service_orders: Option<ServiceOrderConfig>,
    pub apns: Option<ApnsConfig>,
    pub brand: BrandProfile,
}

#[derive(Clone)]
pub struct ApnsConfig {
    pub team_id: String,
    pub key_id: String,
    pub private_key_pem: String,
    pub bundle_id: String,
    pub default_environment: crate::live_activity_push::ApnsEnvironment,
}

#[derive(Clone, Debug)]
pub struct StationConfig {
    pub key: String,
    pub name: String,
    pub url: String,
    pub headers: HashMap<String, String>,
    pub brand: BrandProfile,
}

#[derive(Clone)]
pub struct VehicleConfig {
    pub bearer_token: SharedBearerToken,
    pub account_id: Option<String>,
    pub vehicle_id: String,
    pub device_id: String,
    pub app_id: String,
    pub app_version: String,
    pub region: String,
    pub language: String,
    pub vin_code: Option<String>,
    pub brand: BrandProfile,
}

impl VehicleConfig {
    pub fn current_bearer_token(&self) -> String {
        self.bearer_token.current()
    }

    pub fn update_bearer_token(&self, token: impl Into<String>) {
        self.bearer_token.replace(token);
    }
}

#[derive(Clone)]
pub struct VehicleLoginSeed {
    pub account_id: Option<String>,
    pub vehicle_id: String,
    pub device_id: String,
    pub app_id: String,
    pub app_version: String,
    pub region: String,
    pub language: String,
    pub vin_code: Option<String>,
    pub brand: BrandProfile,
}

impl VehicleLoginSeed {
    pub fn to_vehicle_config(&self, bearer_token: impl Into<SharedBearerToken>) -> VehicleConfig {
        VehicleConfig {
            bearer_token: bearer_token.into(),
            account_id: self.account_id.clone(),
            vehicle_id: self.vehicle_id.clone(),
            device_id: self.device_id.clone(),
            app_id: self.app_id.clone(),
            app_version: self.app_version.clone(),
            region: self.region.clone(),
            language: self.language.clone(),
            vin_code: self.vin_code.clone(),
            brand: self.brand.clone(),
        }
    }
}

#[derive(Clone, Debug)]
pub struct ServiceOrderConfig {
    pub url: String,
    pub headers: HashMap<String, String>,
    pub vehicle_id: Option<String>,
    pub vin_code: Option<String>,
    pub station_template: Option<StationTemplateConfig>,
}

#[derive(Clone, Debug)]
pub struct StationTemplateConfig {
    pub url_template: String,
    pub headers: HashMap<String, String>,
    pub bearer_token: Option<SharedBearerToken>,
    pub brand: BrandProfile,
}

#[derive(Debug, Error)]
pub enum ConfigError {
    #[error("{name} is invalid: {message}")]
    Invalid { name: &'static str, message: String },
    #[error("STATION_URL and STATION_HEADERS_JSON must be configured together")]
    PartialStation,
    #[error("NIO_BEARER_TOKEN, NIO_VEHICLE_ID and NIO_DEVICE_ID must be configured together")]
    PartialVehicle,
    #[error(
        "SERVICE_ORDER_URL is required when service-order headers or credentials are configured"
    )]
    PartialServiceOrders,
    #[error("API_KEY is required when BIND_ADDR is not loopback")]
    MissingExternalApiKey,
    #[error("MCP_OAUTH_ISSUER and MCP_OAUTH_LOGIN_SECRET must be configured together")]
    PartialMcpOAuth,
    #[error(
        "APNS_TEAM_ID, APNS_KEY_ID and APNS_PRIVATE_KEY_P8 (or APNS_PRIVATE_KEY_PATH) must be configured together; missing: {missing} (in .env, wrap PEM values in double quotes or pass single-line base64)"
    )]
    PartialApns { missing: String },
}

impl Config {
    pub fn from_env() -> Result<Self, ConfigError> {
        Self::from_overrides(&HashMap::new(), true)
    }

    pub fn from_overrides(
        overrides: &HashMap<String, String>,
        inherit_tenant_env: bool,
    ) -> Result<Self, ConfigError> {
        let get = |name: &str| -> Option<String> {
            overrides.get(name).cloned().or_else(|| {
                if inherit_tenant_env || !is_tenant_specific(name) {
                    env::var(name).ok()
                } else {
                    None
                }
            })
        };
        let non_empty = |name: &str| {
            get(name)
                .map(|s| s.trim().to_owned())
                .filter(|s| !s.is_empty())
        };
        let brand = BrandProfile::from_lookup(&non_empty)?;
        let bind_addr = get("BIND_ADDR")
            .unwrap_or_else(|| "127.0.0.1:8080".to_owned())
            .parse::<SocketAddr>()
            .map_err(|error| ConfigError::Invalid {
                name: "BIND_ADDR",
                message: error.to_string(),
            })?;

        let database_url = get("DATABASE_URL")
            .unwrap_or_else(|| "postgres://localhost/nio_swap_history".to_owned());
        if !database_url.starts_with("postgres://") && !database_url.starts_with("postgresql://") {
            return Err(ConfigError::Invalid {
                name: "DATABASE_URL",
                message: "a PostgreSQL URL is required".to_owned(),
            });
        }
        let poll_interval = duration_from_env("POLL_INTERVAL_SECONDS", 60)?;
        let vehicle_unlocked_poll_interval =
            if env::var_os("VEHICLE_UNLOCKED_POLL_INTERVAL_SECONDS").is_some() {
                duration_from_env("VEHICLE_UNLOCKED_POLL_INTERVAL_SECONDS", 3)?
            } else {
                duration_from_env("VEHICLE_POLL_INTERVAL_SECONDS", 3)?
            };
        let vehicle_locked_poll_interval =
            duration_from_env("VEHICLE_LOCKED_POLL_INTERVAL_SECONDS", 20)?;
        let post_swap_poll_count = get("POST_SWAP_POLL_COUNT")
            .unwrap_or_else(|| "60".to_owned())
            .parse::<u32>()
            .map_err(|error| ConfigError::Invalid {
                name: "POST_SWAP_POLL_COUNT",
                message: error.to_string(),
            })?;
        let service_order_poll_interval =
            duration_from_env("SERVICE_ORDER_POLL_INTERVAL_SECONDS", 15)?;
        let match_window = duration_from_env("MATCH_WINDOW_SECONDS", 1_800)?;
        let api_key = non_empty("API_KEY");
        let daily_checkin_enabled = flag_from_env(
            "NIO_DAILY_CHECKIN_ENABLED",
            get("NIO_DAILY_CHECKIN_ENABLED"),
            true,
        )?;
        let (mcp_oauth_issuer, mcp_oauth_login_secret) = match (
            non_empty("MCP_OAUTH_ISSUER"),
            non_empty("MCP_OAUTH_LOGIN_SECRET"),
        ) {
            (None, None) => (None, None),
            (Some(issuer), Some(secret)) => {
                let url = url::Url::parse(&issuer).map_err(|error| ConfigError::Invalid {
                    name: "MCP_OAUTH_ISSUER",
                    message: error.to_string(),
                })?;
                if url.scheme() != "https"
                    || url.host_str().is_none()
                    || url.path() != "/"
                    || url.query().is_some()
                    || url.fragment().is_some()
                    || !url.username().is_empty()
                    || url.password().is_some()
                    || secret.len() < 32
                {
                    return Err(ConfigError::Invalid {
                        name: "MCP_OAUTH_ISSUER",
                        message: "use an HTTPS origin without a path and a login secret of at least 32 bytes".to_owned(),
                    });
                }
                (Some(url.origin().ascii_serialization()), Some(secret))
            }
            _ => return Err(ConfigError::PartialMcpOAuth),
        };

        if !bind_addr.ip().is_loopback() && api_key.is_none() {
            return Err(ConfigError::MissingExternalApiKey);
        }
        if mcp_oauth_issuer.is_some() && api_key.is_none() {
            return Err(ConfigError::Invalid {
                name: "MCP_OAUTH_ISSUER",
                message: "API_KEY is required when MCP OAuth is enabled".to_owned(),
            });
        }
        if mcp_oauth_login_secret.as_deref() == api_key.as_deref()
            && mcp_oauth_login_secret.is_some()
        {
            return Err(ConfigError::Invalid {
                name: "MCP_OAUTH_LOGIN_SECRET",
                message: "must differ from API_KEY".to_owned(),
            });
        }

        let station_url = non_empty("STATION_URL");
        let station_headers = non_empty("STATION_HEADERS_JSON");
        let station = match (station_url, station_headers) {
            (None, None) => None,
            (Some(url), Some(raw_headers)) => {
                if !url.starts_with("https://") {
                    return Err(ConfigError::Invalid {
                        name: "STATION_URL",
                        message: "only HTTPS endpoints are accepted".to_owned(),
                    });
                }
                let headers = serde_json::from_str::<HashMap<String, String>>(&raw_headers)
                    .map_err(|error| ConfigError::Invalid {
                        name: "STATION_HEADERS_JSON",
                        message: error.to_string(),
                    })?;
                Some(StationConfig {
                    key: non_empty("STATION_KEY").unwrap_or_else(|| "default".to_owned()),
                    name: non_empty("STATION_NAME")
                        .unwrap_or_else(|| "Configured station".to_owned()),
                    url,
                    headers,
                    brand: brand.clone(),
                })
            }
            _ => return Err(ConfigError::PartialStation),
        };

        let resolved_app_id = if non_empty("NIO_DEVICE_ID").is_some() {
            Some(resolve_app_id(&brand, &non_empty)?)
        } else {
            None
        };
        let login_profile =
            non_empty("NIO_DEVICE_ID").map(|device_id| crate::nio_login::LoginProfile {
                app_id: resolved_app_id.clone().expect("resolved app_id"),
                region: non_empty("NIO_REGION").unwrap_or_else(|| "cn".to_owned()),
                lang: non_empty("NIO_LANGUAGE").unwrap_or_else(|| "zh-CN".to_owned()),
                app_ver: non_empty("NIO_APP_VERSION")
                    .unwrap_or_else(|| brand.default_app_version().to_owned()),
                device_id: device_id.to_ascii_lowercase(),
                brand: brand.clone(),
            });
        if let Some(profile) = &login_profile
            && (profile.device_id.len() != 32
                || !profile
                    .device_id
                    .bytes()
                    .all(|byte| byte.is_ascii_hexdigit()))
        {
            return Err(ConfigError::Invalid {
                name: "NIO_DEVICE_ID",
                message: "login device ID must contain 32 hexadecimal characters".to_owned(),
            });
        }
        let (vehicle, vehicle_login_seed) = match (
            non_empty("NIO_BEARER_TOKEN"),
            non_empty("NIO_VEHICLE_ID"),
            non_empty("NIO_DEVICE_ID"),
        ) {
            (None, None, None) | (None, None, Some(_)) => (None, None),
            (None, Some(vehicle_id), Some(device_id)) => {
                validate_identifier("NIO_VEHICLE_ID", &vehicle_id)?;
                validate_identifier("NIO_DEVICE_ID", &device_id)?;
                (
                    None,
                    Some(VehicleLoginSeed {
                        account_id: non_empty("NIO_ACCOUNT_ID"),
                        vehicle_id,
                        device_id,
                        app_id: resolved_app_id.clone().expect("resolved app_id"),
                        app_version: non_empty("NIO_APP_VERSION")
                            .unwrap_or_else(|| brand.default_app_version().to_owned()),
                        region: non_empty("NIO_REGION").unwrap_or_else(|| "cn".to_owned()),
                        language: non_empty("NIO_LANGUAGE").unwrap_or_else(|| "zh-CN".to_owned()),
                        vin_code: non_empty("NIO_VEHICLE_VIN"),
                        brand: brand.clone(),
                    }),
                )
            }
            (Some(bearer_token), Some(vehicle_id), Some(device_id)) => {
                validate_identifier("NIO_VEHICLE_ID", &vehicle_id)?;
                validate_identifier("NIO_DEVICE_ID", &device_id)?;
                (
                    Some(VehicleConfig {
                        bearer_token: SharedBearerToken::new(bearer_token),
                        account_id: non_empty("NIO_ACCOUNT_ID"),
                        vehicle_id,
                        device_id,
                        app_id: resolved_app_id.expect("resolved app_id"),
                        app_version: non_empty("NIO_APP_VERSION")
                            .unwrap_or_else(|| brand.default_app_version().to_owned()),
                        region: non_empty("NIO_REGION").unwrap_or_else(|| "cn".to_owned()),
                        language: non_empty("NIO_LANGUAGE").unwrap_or_else(|| "zh-CN".to_owned()),
                        vin_code: non_empty("NIO_VEHICLE_VIN"),
                        brand: brand.clone(),
                    }),
                    None,
                )
            }
            _ => return Err(ConfigError::PartialVehicle),
        };

        let service_order_url =
            non_empty("SERVICE_ORDER_URL").or_else(|| non_empty("NIO_CHANGE_API_URL"));
        let explicit_service_order_token = non_empty("SERVICE_ORDER_ACCESS_TOKEN")
            .or_else(|| non_empty("NIO_CHANGE_ACCESS_TOKEN"));
        let service_order_token = explicit_service_order_token.clone().or_else(|| {
            service_order_url
                .as_ref()
                .and_then(|_| non_empty("NIO_BEARER_TOKEN"))
        });
        let service_order_headers =
            non_empty("SERVICE_ORDER_HEADERS_JSON").or_else(|| non_empty("NIO_CHANGE_API_HEADERS"));
        let service_order_cookie =
            non_empty("SERVICE_ORDER_COOKIE").or_else(|| non_empty("NIO_CHANGE_COOKIE"));
        let station_template = station_template_from_env(
            vehicle.as_ref(),
            vehicle_login_seed.as_ref(),
            &brand,
            &non_empty,
        )?;
        let service_orders = match service_order_url {
            Some(url) => {
                if !url.starts_with("https://") {
                    return Err(ConfigError::Invalid {
                        name: "SERVICE_ORDER_URL",
                        message: "only HTTPS endpoints are accepted".to_owned(),
                    });
                }
                let mut headers = match service_order_headers {
                    Some(raw_headers) => serde_json::from_str::<HashMap<String, String>>(
                        &raw_headers,
                    )
                    .map_err(|error| ConfigError::Invalid {
                        name: "SERVICE_ORDER_HEADERS_JSON",
                        message: error.to_string(),
                    })?,
                    None => HashMap::new(),
                };
                if let Some(token) = service_order_token
                    && !headers
                        .keys()
                        .any(|name| name.eq_ignore_ascii_case("authorization"))
                {
                    let token = token
                        .strip_prefix("Bearer ")
                        .or_else(|| token.strip_prefix("bearer "))
                        .unwrap_or(&token)
                        .trim();
                    headers.insert("Authorization".to_owned(), format!("Bearer {token}"));
                }
                if let Some(cookie) = service_order_cookie
                    && !headers
                        .keys()
                        .any(|name| name.eq_ignore_ascii_case("cookie"))
                {
                    headers.insert("Cookie".to_owned(), cookie);
                }
                Some(ServiceOrderConfig {
                    url,
                    headers,
                    vehicle_id: vehicle.as_ref().map(|config| config.vehicle_id.clone()),
                    vin_code: vehicle.as_ref().and_then(|config| config.vin_code.clone()),
                    station_template: station_template.clone(),
                })
            }
            None if explicit_service_order_token.is_some()
                || service_order_headers.is_some()
                || service_order_cookie.is_some() =>
            {
                return Err(ConfigError::PartialServiceOrders);
            }
            None => None,
        };

        let apns = apns_from_env(&non_empty)?;

        Ok(Self {
            bind_addr,
            database_url,
            poll_interval,
            vehicle_unlocked_poll_interval,
            vehicle_locked_poll_interval,
            post_swap_poll_count,
            service_order_poll_interval,
            match_window,
            api_key,
            daily_checkin_enabled,
            mcp_oauth_issuer,
            mcp_oauth_login_secret,
            station,
            station_template,
            vehicle,
            vehicle_login_seed,
            login_profile,
            service_orders,
            apns,
            brand,
        })
    }
}

fn resolve_app_id(
    brand: &BrandProfile,
    non_empty: &impl Fn(&str) -> Option<String>,
) -> Result<String, ConfigError> {
    if let Some(app_id) = non_empty("NIO_APP_ID") {
        return Ok(app_id);
    }
    if let Some(default) = brand.default_app_id() {
        return Ok(default.to_owned());
    }
    Err(ConfigError::Invalid {
        name: "NIO_APP_ID",
        message: format!(
            "NIO_APP_ID is required when NIO_BRAND={}",
            brand.brand.as_str()
        ),
    })
}

fn apns_from_env(
    non_empty: &impl Fn(&str) -> Option<String>,
) -> Result<Option<ApnsConfig>, ConfigError> {
    let team_id = non_empty("APNS_TEAM_ID");
    let key_id = non_empty("APNS_KEY_ID");
    let key_inline = non_empty("APNS_PRIVATE_KEY_P8");
    let key_path = non_empty("APNS_PRIVATE_KEY_PATH");
    if team_id.is_none() && key_id.is_none() && key_inline.is_none() && key_path.is_none() {
        return Ok(None);
    }
    let (Some(team_id), Some(key_id), Some(private_key_source)) = (
        team_id,
        key_id,
        key_inline.map(Ok).or_else(|| key_path.map(Err)),
    ) else {
        let mut missing = Vec::new();
        if non_empty("APNS_TEAM_ID").is_none() {
            missing.push("APNS_TEAM_ID");
        }
        if non_empty("APNS_KEY_ID").is_none() {
            missing.push("APNS_KEY_ID");
        }
        if non_empty("APNS_PRIVATE_KEY_P8").is_none()
            && non_empty("APNS_PRIVATE_KEY_PATH").is_none()
        {
            missing.push("APNS_PRIVATE_KEY_P8/APNS_PRIVATE_KEY_PATH");
        }
        return Err(ConfigError::PartialApns {
            missing: missing.join(", "),
        });
    };
    let private_key_pem = match private_key_source {
        Ok(inline) => inline,
        Err(path) => std::fs::read_to_string(&path).map_err(|error| ConfigError::Invalid {
            name: "APNS_PRIVATE_KEY_PATH",
            message: format!("failed to read APNs key file: {error}"),
        })?,
    };
    validate_identifier("APNS_TEAM_ID", &team_id)?;
    validate_identifier("APNS_KEY_ID", &key_id)?;
    let bundle_id =
        non_empty("APNS_BUNDLE_ID").unwrap_or_else(|| "com.shuto.happyvalley".to_owned());
    let default_environment = match non_empty("APNS_ENVIRONMENT") {
        Some(raw) => crate::live_activity_push::ApnsEnvironment::parse(&raw).ok_or_else(|| {
            ConfigError::Invalid {
                name: "APNS_ENVIRONMENT",
                message: "use production or sandbox".to_owned(),
            }
        })?,
        None => crate::live_activity_push::ApnsEnvironment::Production,
    };
    // Validate the PKCS#8 P-256 key at config load time so broken keys fail fast.
    crate::live_activity_push::decode_p8_pkcs8_der(&private_key_pem).map_err(|error| {
        ConfigError::Invalid {
            name: "APNS_PRIVATE_KEY_P8",
            message: error.to_string(),
        }
    })?;
    Ok(Some(ApnsConfig {
        team_id,
        key_id,
        private_key_pem,
        bundle_id,
        default_environment,
    }))
}

fn station_template_from_env(
    vehicle: Option<&VehicleConfig>,
    vehicle_login_seed: Option<&VehicleLoginSeed>,
    brand: &BrandProfile,
    non_empty: &impl Fn(&str) -> Option<String>,
) -> Result<Option<StationTemplateConfig>, ConfigError> {
    let template = non_empty("STATION_URL_TEMPLATE");
    let raw_headers = non_empty("STATION_TEMPLATE_HEADERS_JSON");
    let Some(mut url_template) = template else {
        if raw_headers.is_some() {
            return Err(ConfigError::Invalid {
                name: "STATION_TEMPLATE_HEADERS_JSON",
                message: "STATION_URL_TEMPLATE is required".to_owned(),
            });
        }
        return Ok(None);
    };
    if !url_template.starts_with("https://") || !url_template.contains("{station_id}") {
        return Err(ConfigError::Invalid {
            name: "STATION_URL_TEMPLATE",
            message: "must be an HTTPS URL containing {station_id}".to_owned(),
        });
    }
    if let Some(vehicle) = vehicle {
        url_template = url_template
            .replace("{vehicle_id}", &vehicle.vehicle_id)
            .replace("{device_id}", &vehicle.device_id)
            .replace("{app_id}", &vehicle.app_id)
            .replace("{app_version}", &vehicle.app_version)
            .replace("{region}", &vehicle.region)
            .replace("{language}", &vehicle.language);
    } else if let Some(seed) = vehicle_login_seed {
        url_template = url_template
            .replace("{vehicle_id}", &seed.vehicle_id)
            .replace("{device_id}", &seed.device_id)
            .replace("{app_id}", &seed.app_id)
            .replace("{app_version}", &seed.app_version)
            .replace("{region}", &seed.region)
            .replace("{language}", &seed.language);
    }
    if url_template.contains("{vehicle_id}")
        || url_template.contains("{device_id}")
        || url_template.contains("{app_id}")
        || url_template.contains("{app_version}")
        || url_template.contains("{region}")
        || url_template.contains("{language}")
    {
        return Err(ConfigError::Invalid {
            name: "STATION_URL_TEMPLATE",
            message: "vehicle placeholders require NIO vehicle configuration".to_owned(),
        });
    }

    let headers = match raw_headers {
        Some(raw_headers) => serde_json::from_str::<HashMap<String, String>>(&raw_headers)
            .map_err(|error| ConfigError::Invalid {
                name: "STATION_TEMPLATE_HEADERS_JSON",
                message: error.to_string(),
            })?,
        None => HashMap::new(),
    };
    let has_explicit_auth = headers
        .keys()
        .any(|name| name.eq_ignore_ascii_case("authorization"));
    let bearer_token = if has_explicit_auth {
        None
    } else if let Some(vehicle) = vehicle {
        Some(vehicle.bearer_token.clone())
    } else {
        non_empty("NIO_BEARER_TOKEN").map(SharedBearerToken::new)
    };
    Ok(Some(StationTemplateConfig {
        url_template,
        headers,
        bearer_token,
        brand: brand.clone(),
    }))
}

fn is_tenant_specific(name: &str) -> bool {
    // The daily check-in switch is operational, not a per-tenant credential.
    name != "NIO_DAILY_CHECKIN_ENABLED"
        && (name == "API_KEY"
            || name.starts_with("NIO_")
            || name.starts_with("STATION_")
            || name.starts_with("SERVICE_ORDER_")
            || name.starts_with("MCP_OAUTH_"))
}

fn validate_identifier(name: &'static str, value: &str) -> Result<(), ConfigError> {
    if value.len() > 128
        || !value
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_'))
    {
        return Err(ConfigError::Invalid {
            name,
            message: "must contain only ASCII letters, digits, '-' or '_'".to_owned(),
        });
    }
    Ok(())
}

fn duration_from_env(name: &'static str, default: u64) -> Result<Duration, ConfigError> {
    let seconds = match env::var(name) {
        Ok(value) => value.parse::<u64>().map_err(|error| ConfigError::Invalid {
            name,
            message: error.to_string(),
        })?,
        Err(_) => default,
    };
    if seconds == 0 {
        return Err(ConfigError::Invalid {
            name,
            message: "must be greater than zero".to_owned(),
        });
    }
    Ok(Duration::from_secs(seconds))
}

fn flag_from_env(
    name: &'static str,
    value: Option<String>,
    default: bool,
) -> Result<bool, ConfigError> {
    let Some(value) = value else {
        return Ok(default);
    };
    match value.trim().to_ascii_lowercase().as_str() {
        "" => Ok(default),
        "1" | "true" | "yes" | "on" => Ok(true),
        "0" | "false" | "no" | "off" => Ok(false),
        _ => Err(ConfigError::Invalid {
            name,
            message: "use true or false".to_owned(),
        }),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loopback_addresses_are_detected_by_stdlib() {
        let address: SocketAddr = "127.0.0.1:8080".parse().unwrap();
        assert!(address.ip().is_loopback());
    }

    #[test]
    fn daily_checkin_switch_accepts_common_boolean_spellings() {
        let parse =
            |value: &str| flag_from_env("NIO_DAILY_CHECKIN_ENABLED", Some(value.to_owned()), true);
        for value in ["1", "true", "TRUE", "yes", "on"] {
            assert!(parse(value).unwrap(), "{value}");
        }
        for value in ["0", "false", "FALSE", "no", "off"] {
            assert!(!parse(value).unwrap(), "{value}");
        }
        assert!(parse("").unwrap());
        assert!(parse("sometimes").is_err());
        assert!(flag_from_env("NIO_DAILY_CHECKIN_ENABLED", None, true).unwrap());
        assert!(!flag_from_env("NIO_DAILY_CHECKIN_ENABLED", None, false).unwrap());
    }

    #[test]
    fn shared_bearer_token_updates_all_clones_and_strips_prefix() {
        let token = SharedBearerToken::new("Bearer initial-token");
        let clone = token.clone();
        assert_eq!(token.current(), "initial-token");
        assert_eq!(clone.current(), "initial-token");

        token.replace("bearer rotated-token");
        assert_eq!(token.current(), "rotated-token");
        assert_eq!(clone.current(), "rotated-token");
    }

    #[test]
    fn vehicle_login_seed_builds_vehicle_config_and_shares_hot_reloaded_token() {
        let device_id = "0123456789abcdef0123456789abcdef";
        let mut overrides = HashMap::new();
        overrides.insert("NIO_VEHICLE_ID".to_owned(), "veh-123".to_owned());
        overrides.insert("NIO_DEVICE_ID".to_owned(), device_id.to_owned());
        overrides.insert("NIO_VEHICLE_VIN".to_owned(), "VIN0001".to_owned());

        let config = Config::from_overrides(&overrides, false).unwrap();
        assert!(config.vehicle.is_none());
        let seed = config
            .vehicle_login_seed
            .expect("vehicle_login_seed should be present without NIO_BEARER_TOKEN");
        assert_eq!(seed.vehicle_id, "veh-123");
        assert_eq!(seed.device_id, device_id);

        let vehicle = seed.to_vehicle_config("Bearer fresh-login-token");
        let client_a = crate::vehicle::NioVehicleClient::new(vehicle.clone()).unwrap();
        let client_b = client_a.clone();
        assert_eq!(vehicle.vehicle_id, "veh-123");
        assert_eq!(vehicle.device_id, device_id);
        assert_eq!(vehicle.vin_code.as_deref(), Some("VIN0001"));
        assert_eq!(client_a.current_bearer_token(), "fresh-login-token");
        assert_eq!(client_b.current_bearer_token(), "fresh-login-token");

        client_a.update_bearer_token("rotated-after-login");
        assert_eq!(client_a.current_bearer_token(), "rotated-after-login");
        assert_eq!(client_b.current_bearer_token(), "rotated-after-login");
        assert_eq!(vehicle.current_bearer_token(), "rotated-after-login");
    }

    #[test]
    fn partial_apns_reports_which_required_variables_are_missing() {
        let mut overrides = HashMap::new();
        overrides.insert("APNS_TEAM_ID".to_owned(), "A8686RABF4".to_owned());
        overrides.insert("APNS_KEY_ID".to_owned(), "W6UG5S6A4S".to_owned());
        let err = apns_from_env(&|name| overrides.get(name).cloned())
            .err()
            .expect("missing private key should return PartialApns");
        let rendered = err.to_string();
        assert!(rendered.contains("APNS_PRIVATE_KEY_P8/APNS_PRIVATE_KEY_PATH"));
        assert!(!rendered.contains("A8686RABF4"));
        assert!(!rendered.contains("W6UG5S6A4S"));
    }

    #[test]
    fn default_config_preserves_nio_brand_and_app_id() {
        let device_id = "0123456789abcdef0123456789abcdef";
        let mut overrides = HashMap::new();
        overrides.insert("NIO_DEVICE_ID".to_owned(), device_id.to_owned());
        let config = Config::from_overrides(&overrides, false).unwrap();
        assert_eq!(config.brand.brand, crate::brand::Brand::Nio);
        assert_eq!(config.login_profile.as_ref().unwrap().app_id, "10002");
        assert_eq!(config.login_profile.unwrap().app_ver, "6.9.0");
    }

    #[test]
    fn onvo_config_requires_explicit_app_id_and_salt_and_populates_profile() {
        let device_id = "0123456789abcdef0123456789abcdef";
        let mut missing_app_id = HashMap::new();
        missing_app_id.insert("NIO_BRAND".to_owned(), "onvo".to_owned());
        missing_app_id.insert("NIO_SIGNING_SALT".to_owned(), "onvo-salt".to_owned());
        missing_app_id.insert("NIO_DEVICE_ID".to_owned(), device_id.to_owned());
        assert!(matches!(
            Config::from_overrides(&missing_app_id, false),
            Err(ConfigError::Invalid {
                name: "NIO_APP_ID",
                ..
            })
        ));

        let mut missing_salt = HashMap::new();
        missing_salt.insert("NIO_BRAND".to_owned(), "onvo".to_owned());
        missing_salt.insert("NIO_APP_ID".to_owned(), "20001".to_owned());
        missing_salt.insert("NIO_DEVICE_ID".to_owned(), device_id.to_owned());
        assert!(matches!(
            Config::from_overrides(&missing_salt, false),
            Err(ConfigError::Invalid {
                name: "NIO_SIGNING_SALT",
                ..
            })
        ));

        let mut valid = missing_app_id;
        valid.insert("NIO_APP_ID".to_owned(), "20001".to_owned());
        valid.insert("NIO_VEHICLE_ID".to_owned(), "veh-l90".to_owned());
        valid.insert("NIO_BEARER_TOKEN".to_owned(), "onvo-token".to_owned());
        let config = Config::from_overrides(&valid, false).unwrap();
        assert_eq!(config.brand.brand, crate::brand::Brand::Onvo);
        assert_eq!(config.brand.app_origin, "https://app-alps.nio.com");
        assert_eq!(config.brand.status_origin, "https://icar.onvo.cn");
        assert_eq!(config.login_profile.unwrap().app_ver, "2.10.0");
        let vehicle = config.vehicle.unwrap();
        assert_eq!(vehicle.app_id, "20001");
        assert_eq!(vehicle.app_version, "2.10.0");
        assert_eq!(vehicle.brand.signing_salt, "onvo-salt");
    }

    #[test]
    fn station_template_resolves_placeholders_from_login_seed_and_shares_vehicle_token() {
        let device_id = "0123456789abcdef0123456789abcdef";
        let template_url = "https://app-alps.nio.com/alps/app/bff/map/resources/v1/swap/{station_id}?region={region}&vehicle_id={vehicle_id}&device_id={device_id}&lang={language}&app_ver={app_version}&app_id={app_id}";

        let mut cold = HashMap::new();
        cold.insert("NIO_BRAND".to_owned(), "onvo".to_owned());
        cold.insert("NIO_APP_ID".to_owned(), "20001".to_owned());
        cold.insert("NIO_SIGNING_SALT".to_owned(), "onvo-salt".to_owned());
        cold.insert("NIO_VEHICLE_ID".to_owned(), "veh-l90".to_owned());
        cold.insert("NIO_DEVICE_ID".to_owned(), device_id.to_owned());
        cold.insert("STATION_URL_TEMPLATE".to_owned(), template_url.to_owned());
        let cold_config = Config::from_overrides(&cold, false).unwrap();
        let cold_template = cold_config.station_template.unwrap();
        assert!(cold_template.url_template.contains("vehicle_id=veh-l90"));
        assert!(cold_template.url_template.contains(device_id));
        assert!(cold_template.bearer_token.is_none());

        let mut warm = cold.clone();
        warm.insert("NIO_BEARER_TOKEN".to_owned(), "Bearer init-tok".to_owned());
        let warm_config = Config::from_overrides(&warm, false).unwrap();
        let warm_template = warm_config.station_template.unwrap();
        let warm_vehicle = warm_config.vehicle.unwrap();
        assert_eq!(
            warm_template.bearer_token.as_ref().unwrap().current(),
            "init-tok"
        );
        warm_vehicle.update_bearer_token("rotated-tok");
        assert_eq!(
            warm_template.bearer_token.as_ref().unwrap().current(),
            "rotated-tok"
        );

        let mut explicit = warm;
        explicit.insert(
            "STATION_TEMPLATE_HEADERS_JSON".to_owned(),
            r#"{"Authorization":"Bearer explicit"}"#.to_owned(),
        );
        let explicit_template = Config::from_overrides(&explicit, false)
            .unwrap()
            .station_template
            .unwrap();
        assert!(explicit_template.bearer_token.is_none());
        assert_eq!(
            explicit_template
                .headers
                .get("Authorization")
                .map(String::as_str),
            Some("Bearer explicit")
        );
    }
}
