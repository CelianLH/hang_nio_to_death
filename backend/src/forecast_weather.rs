//! Optional coarse temperature samples for a pre-departure estimate. No account,
//! vehicle, route, departure time, or application headers are sent to Open-Meteo.
//! https://open-meteo.com/en/docs (v1 forecast, UTC hourly temperature_2m).

use std::time::Duration;

use chrono::{DateTime, Utc};
use reqwest::{Client, StatusCode, header, redirect::Policy};
use serde::Deserialize;
use url::Url;

use crate::{
    power_forecast::{ForecastRequest, WeatherEstimate, WeatherRequest, valid_temperature},
    route_estimate::valid_coordinate,
};

const MAX_BYTES: usize = 64 * 1024;
const HOUR: i64 = 3600;
const DAY: i64 = 24 * HOUR;

/// The authenticated forecast handler validates the request first. All provider
/// failures are soft failures: never surface a URL or log a provider error.
pub async fn fetch_weather(request: &ForecastRequest) -> Option<WeatherEstimate> {
    let enabled = std::env::var("NIO_DEPARTURE_WEATHER_ENABLED")
        .is_ok_and(|v| v == "1" || v.eq_ignore_ascii_case("true"));
    let samples = prepare(
        &request.weather,
        enabled && request.vehicle.climate_mode != "off",
        request.departure_at.timestamp(),
        Utc::now().timestamp(),
    )?;
    let temperature_c = sample_temperature(&samples, download).await?;
    Some(WeatherEstimate {
        temperature_c,
        fetched_at: Utc::now(),
    })
}

/// Reuse the exact same transport and policy as the scenario API, but
/// preserve each sample's time/position instead of averaging along the route.
pub(crate) async fn route_temperatures(
    weather: &WeatherRequest,
    departure: i64,
) -> Option<Vec<(DateTime<Utc>, f64)>> {
    let enabled = std::env::var("NIO_DEPARTURE_WEATHER_ENABLED")
        .is_ok_and(|v| v == "1" || v.eq_ignore_ascii_case("true"));
    let samples = prepare(weather, enabled, departure, Utc::now().timestamp())?;
    nearest_hourly(samples, download).await
}

async fn nearest_hourly<F: Future<Output = Option<Vec<u8>>>>(
    mut samples: Vec<Sample>,
    get: impl FnOnce(Url) -> F,
) -> Option<Vec<(DateTime<Utc>, f64)>> {
    // V2 exposes the provider's actual hourly validity, not our estimated
    // passage time. A missing checkpoint fails closed in temperature_at's
    // exact time lookup. V1 still interpolates at the unrounded instant.
    for sample in &mut samples {
        let hour = sample.at.checked_add(HOUR / 2)?.div_euclid(HOUR);
        sample.at = hour.checked_mul(HOUR)?;
    }
    let temps = grid_temperatures(&samples, get).await?;
    samples
        .iter()
        .zip(temps)
        .map(|(sample, temp)| Some((DateTime::from_timestamp(sample.at, 0)?, temp)))
        .collect()
}

struct Sample {
    latitude: f64,
    longitude: f64,
    at: i64,
}

fn prepare(
    weather: &WeatherRequest,
    enabled: bool,
    departure: i64,
    now: i64,
) -> Option<Vec<Sample>> {
    if !enabled
        || !weather.fetch_weather
        || weather.temperature_c.is_some()
        || !(1..=3).contains(&weather.points.len())
        || departure < now - HOUR
    {
        return None;
    }
    let today = now.div_euclid(DAY) * DAY;
    weather
        .points
        .iter()
        .map(|point| {
            let at = departure.checked_add(i64::from(point.offset_s))?;
            if !valid_coordinate(point.latitude, point.longitude)
                || !(today..today + 7 * DAY).contains(&at)
            {
                return None;
            }
            Some(Sample {
                latitude: (point.latitude * 10.0).round() / 10.0,
                longitude: (point.longitude * 10.0).round() / 10.0,
                at,
            })
        })
        .collect()
}

async fn sample_temperature<F: Future<Output = Option<Vec<u8>>>>(
    samples: &[Sample],
    get: impl FnOnce(Url) -> F,
) -> Option<f64> {
    let temperatures = grid_temperatures(samples, get).await?;
    Some(temperatures.iter().sum::<f64>() / temperatures.len() as f64)
}

async fn grid_temperatures<F: Future<Output = Option<Vec<u8>>>>(
    samples: &[Sample],
    get: impl FnOnce(Url) -> F,
) -> Option<Vec<f64>> {
    // A single batched request; the last day provides the next hour for
    // interpolation at the very end of the supported seven UTC calendar days.
    let mut url = Url::parse("https://api.open-meteo.com/v1/forecast").ok()?;
    let lat = samples
        .iter()
        .map(|p| format!("{:.1}", p.latitude))
        .collect::<Vec<_>>();
    let lon = samples
        .iter()
        .map(|p| format!("{:.1}", p.longitude))
        .collect::<Vec<_>>();
    url.query_pairs_mut()
        .append_pair("latitude", &lat.join(","))
        .append_pair("longitude", &lon.join(","))
        .append_pair("hourly", "temperature_2m")
        .append_pair("temperature_unit", "celsius")
        .append_pair("timezone", "GMT")
        .append_pair("timeformat", "unixtime")
        .append_pair("forecast_days", "8");
    let bytes = get(url).await?;
    let forecasts: Vec<Forecast> = if samples.len() == 1 {
        vec![serde_json::from_slice(&bytes).ok()?]
    } else {
        serde_json::from_slice(&bytes).ok()?
    };
    if forecasts.len() != samples.len() || samples.is_empty() {
        return None;
    }
    forecasts
        .iter()
        .zip(samples)
        .map(|(forecast, sample)| forecast.temperature_at(sample))
        .collect()
}

async fn download(url: Url) -> Option<Vec<u8>> {
    let mut response = Client::builder()
        .https_only(true)
        .no_proxy()
        .redirect(Policy::none())
        .retry(reqwest::retry::never())
        .connect_timeout(Duration::from_secs(2))
        .timeout(Duration::from_secs(4))
        .build()
        .ok()?
        .get(url)
        .header(header::CACHE_CONTROL, "no-cache")
        .send()
        .await
        .ok()?;
    if !usable(
        response.status(),
        response.headers(),
        Utc::now().timestamp(),
    ) || response
        .content_length()
        .is_some_and(|size| size > MAX_BYTES as u64)
    {
        return None;
    }
    let mut bytes = Vec::new();
    while let Some(chunk) = response.chunk().await.ok()? {
        if chunk.len() > MAX_BYTES - bytes.len() {
            return None;
        }
        bytes.extend_from_slice(&chunk);
    }
    Some(bytes)
}

fn usable(status: StatusCode, headers: &header::HeaderMap, now: i64) -> bool {
    if status != StatusCode::OK {
        return false;
    }
    if let Some(age) = headers.get(header::AGE)
        && !age
            .to_str()
            .ok()
            .and_then(|v| v.parse::<u64>().ok())
            .is_some_and(|s| s <= HOUR as u64)
    {
        return false;
    }
    // This is HTTP response freshness, not the provider model's run timestamp.
    headers.get(header::DATE).is_none_or(|date| {
        date.to_str()
            .ok()
            .and_then(|d| DateTime::parse_from_rfc2822(d).ok())
            .is_some_and(|d| (now - HOUR..=now + 300).contains(&d.timestamp()))
    })
}

#[derive(Deserialize)]
struct Forecast {
    latitude: f64,
    longitude: f64,
    utc_offset_seconds: i32,
    hourly_units: Hourly<String, String>,
    hourly: Hourly<Vec<i64>, Vec<Option<f64>>>,
}

#[derive(Deserialize)]
struct Hourly<T, V> {
    time: T,
    temperature_2m: V,
}

impl Forecast {
    fn temperature_at(&self, sample: &Sample) -> Option<f64> {
        let times = &self.hourly.time;
        let temps = &self.hourly.temperature_2m;
        let lon_delta = (self.longitude - sample.longitude).abs();
        if !valid_coordinate(self.latitude, self.longitude)
            || (self.latitude - sample.latitude).abs() > 0.5
            || lon_delta.min(360.0 - lon_delta) > 0.5
            || self.utc_offset_seconds != 0
            || self.hourly_units.time != "unixtime"
            || self.hourly_units.temperature_2m != "°C"
            || times.len() != temps.len()
            || times.len() > 8 * 24
            || times
                .windows(2)
                .any(|p| p[1].checked_sub(p[0]) != Some(HOUR))
        {
            return None;
        }
        let seconds = sample.at.rem_euclid(HOUR);
        let index = times.binary_search(&(sample.at - seconds)).ok()?;
        let temp = |i: usize| {
            temps
                .get(i)
                .copied()
                .flatten()
                .filter(|t| valid_temperature(*t))
        };
        let current = temp(index)?;
        if seconds == 0 {
            return Some(current);
        }
        Some(current + (temp(index + 1)? - current) * (seconds as f64 / HOUR as f64))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::power_forecast::WeatherPoint;
    use serde_json::{Value, json};

    fn weather() -> WeatherRequest {
        WeatherRequest {
            temperature_c: None,
            fetch_weather: true,
            points: vec![WeatherPoint {
                latitude: 10.12345,
                longitude: -20.16789,
                offset_s: 0,
            }],
        }
    }

    fn forecast(latitude: f64) -> Value {
        json!({
            "latitude": latitude, "longitude": -20.20, "utc_offset_seconds": 0,
            "hourly_units": {"time": "unixtime", "temperature_2m": "°C"},
            "hourly": {"time": [0, 3600, 7200], "temperature_2m": [-6.0, 0.0, 10.0]}
        })
    }

    #[test]
    fn skips_network_without_both_opt_ins_or_for_manual_or_invalid_samples() {
        let mut w = weather();
        assert!(prepare(&w, false, 0, 0).is_none());
        w.fetch_weather = false;
        assert!(prepare(&w, true, 0, 0).is_none());
        w.fetch_weather = true;
        w.temperature_c = Some(0.0);
        assert!(prepare(&w, true, 0, 0).is_none());
        w.temperature_c = None;
        assert!(prepare(&w, true, HOUR, 2 * HOUR + 1).is_none());
        assert!(prepare(&w, true, 7 * DAY, 0).is_none());
        w.points[0].offset_s = 1;
        assert!(prepare(&w, true, 7 * DAY - 1, 0).is_none());
        w.points[0].latitude = f64::NAN;
        assert!(prepare(&w, true, 0, 0).is_none());
        w.points = vec![weather().points[0].clone(); 4];
        assert!(prepare(&w, true, 0, 0).is_none());
        w.points.clear();
        assert!(prepare(&w, true, 0, 0).is_none());
    }

    #[tokio::test]
    async fn batches_rounded_grid_only_and_samples_arrival_hours_not_just_departure() {
        let mut w = weather();
        w.points.push(WeatherPoint {
            latitude: 12.001,
            longitude: -20.2,
            offset_s: 5400,
        });
        let samples = prepare(&w, true, 1800, 0).unwrap();
        let value = sample_temperature(&samples, |url| async move {
            assert_eq!(
                url.origin().ascii_serialization(),
                "https://api.open-meteo.com"
            );
            assert_eq!(url.path(), "/v1/forecast");
            let query = url
                .query_pairs()
                .into_owned()
                .collect::<std::collections::HashMap<_, _>>();
            assert_eq!(query.len(), 7);
            assert_eq!(query["latitude"], "10.1,12.0");
            assert_eq!(query["longitude"], "-20.2,-20.2");
            assert_eq!(query["timeformat"], "unixtime");
            Some(
                json!([forecast(10.1), forecast(12.0)])
                    .to_string()
                    .into_bytes(),
            )
        })
        .await;
        assert_eq!(value, Some(3.5)); // mean of interpolated -3 °C and 10 °C
        let missing = sample_temperature(&samples, |_| async {
            Some(json!([forecast(10.1)]).to_string().into_bytes())
        })
        .await;
        assert!(missing.is_none());
    }

    #[tokio::test]
    async fn route_validity_is_a_matching_provider_hour_not_the_interpolated_eta() {
        let fixture = forecast(10.1);
        for (eta, hour, expected) in [(1799, 0, -6.0), (1800, 3600, 0.0), (6001, 7200, 10.0)] {
            let samples = prepare(&weather(), true, eta, 0).unwrap();
            let values = nearest_hourly(samples, |_| async {
                Some(fixture.to_string().into_bytes())
            })
            .await
            .unwrap();
            assert_eq!(values.len(), 1);
            assert_eq!(values[0].0.timestamp(), hour);
            assert_eq!(values[0].1, expected);
        }
        let samples = prepare(&weather(), true, 9500, 0).unwrap();
        assert!(
            nearest_hourly(samples, |_| async {
                Some(fixture.to_string().into_bytes())
            })
            .await
            .is_none()
        );
    }

    #[tokio::test]
    async fn zero_celsius_is_real_but_failures_wrong_units_or_stale_data_are_not() {
        let samples = prepare(&weather(), true, HOUR, 0).unwrap();
        let get = |body: Value| async move { Some(body.to_string().into_bytes()) };
        let fixture = forecast(10.1);
        assert_eq!(
            sample_temperature(&samples, |_| get(fixture.clone())).await,
            Some(0.0)
        );
        assert!(
            sample_temperature(&samples, |_| async { None })
                .await
                .is_none()
        );
        assert!(
            sample_temperature(&samples, |_| get(json!({"error": true})))
                .await
                .is_none()
        );
        for (path, replacement) in [
            ("/latitude", json!(30.0)),
            ("/utc_offset_seconds", json!(3600)),
            ("/hourly_units/temperature_2m", json!("°F")),
            ("/hourly/time", json!([-10800, -7200, -3600])),
            ("/hourly/time", json!([0, 3600, 3600])),
            ("/hourly/temperature_2m", json!([])),
            ("/hourly/temperature_2m/1", Value::Null),
            ("/hourly/temperature_2m/1", json!(1000.0)),
        ] {
            let mut body = fixture.clone();
            *body.pointer_mut(path).unwrap() = replacement;
            assert!(
                sample_temperature(&samples, |_| get(body)).await.is_none(),
                "{path}"
            );
        }
    }

    #[test]
    fn rejects_redirects_rate_limits_server_errors_and_stale_cache() {
        let mut headers = header::HeaderMap::new();
        headers.insert(
            header::DATE,
            "Thu, 01 Jan 1970 00:00:00 GMT".parse().unwrap(),
        );
        assert!(usable(StatusCode::OK, &headers, 1));
        for status in [
            StatusCode::FOUND,
            StatusCode::TOO_MANY_REQUESTS,
            StatusCode::BAD_GATEWAY,
        ] {
            assert!(!usable(status, &headers, 1));
        }
        assert!(!usable(StatusCode::OK, &headers, HOUR + 1));
        headers.insert(header::AGE, "7200".parse().unwrap());
        assert!(!usable(StatusCode::OK, &headers, 1));
    }
}
