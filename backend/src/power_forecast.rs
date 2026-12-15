//! Departure-only energy scenarios. No trip records, future observations or network.
//! The scenarios explore explicit assumptions, not calibrated prediction intervals.

use chrono::{DateTime, Datelike, FixedOffset, Utc};
use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct ForecastRequest {
    pub request_id: String,
    #[serde(deserialize_with = "read_departure")]
    pub departure_at: DateTime<FixedOffset>,
    pub route: ForecastRoute,
    pub vehicle: VehicleSettings,
    pub weather: WeatherRequest,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct ForecastRoute {
    pub route_id: Option<String>,
    pub source: String,
    pub distance_m: f64,
    pub duration_s: f64,
    #[serde(default)]
    pub segments: Vec<RoadSegment>,
}

#[derive(Clone, Debug, Default, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct RoadSegment {
    pub distance_m: f64,
    /// Planned elapsed driving time, including expected traffic-light delays.
    pub duration_s: f64,
    pub speed_limit_kph: Option<f64>,
    pub elevation_delta_m: Option<f64>,
    pub heading_deg: Option<f64>,
    /// Already projected on the route heading; negative means a tailwind.
    pub headwind_kph: Option<f64>,
    pub temperature_c: Option<f64>,
    pub signal_count: Option<u32>,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct VehicleSettings {
    pub mass_kg: f64,
    pub payload_kg: f64,
    pub rolling_coefficient: f64,
    pub cd_area_m2: f64,
    pub accessory_cd_area_m2: f64,
    pub drive_efficiency: f64,
    pub regen_efficiency: f64,
    /// Pack-side power limit, not a claim about actual battery acceptance.
    pub max_accepted_regen_kw: f64,
    /// Excludes heating and cooling.
    pub base_aux_kw: f64,
    pub climate_mode: String,
    pub heat_below_c: f64,
    pub cool_above_c: f64,
    pub parked_minutes: Option<f64>,
    pub preconditioned: bool,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct WeatherRequest {
    pub temperature_c: Option<f64>,
    pub fetch_weather: bool,
    #[serde(default)]
    pub points: Vec<WeatherPoint>,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
pub struct WeatherPoint {
    pub latitude: f64,
    pub longitude: f64,
    pub offset_s: u32,
}

#[derive(Clone, Debug)]
pub struct WeatherEstimate {
    pub temperature_c: f64,
    pub fetched_at: DateTime<Utc>,
}

#[derive(Clone, Debug, Deserialize, Serialize)]
pub struct ForecastResponse {
    pub request_id: String,
    pub route_id: Option<String>,
    pub departure_at: DateTime<FixedOffset>,
    pub status: String,
    pub route_source: String,
    pub estimate_kwh: Option<f64>,
    pub low_kwh: Option<f64>,
    pub high_kwh: Option<f64>,
    pub breakdown: Option<EnergyBreakdown>,
    pub weather_source: String,
    pub temperature_c: Option<f64>,
    pub weather_fetched_at: Option<DateTime<Utc>>,
    pub missing_inputs: Vec<String>,
    pub calibrated: bool,
}

/// Pack-side contributions. Grade is the signed change from flat-road demand,
/// including descent recovery; other is the non-HVAC auxiliary budget.
#[derive(Clone, Debug, Deserialize, Serialize)]
pub struct EnergyBreakdown {
    pub rolling_kwh: f64,
    pub aero_kwh: f64,
    pub grade_kwh: Option<f64>,
    pub signals_kwh: Option<f64>,
    pub cabin_kwh: Option<f64>,
    pub other_kwh: f64,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ForecastError(&'static str);

impl std::fmt::Display for ForecastError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Invalid departure forecast: {}", self.0)
    }
}

impl std::error::Error for ForecastError {}

fn read_departure<'de, D: serde::Deserializer<'de>>(
    deserializer: D,
) -> Result<DateTime<FixedOffset>, D::Error> {
    let text = String::deserialize(deserializer)?;
    DateTime::parse_from_rfc3339(&text).map_err(serde::de::Error::custom)
}

fn within(value: f64, lower: f64, upper: f64) -> bool {
    (lower..=upper).contains(&value)
}

pub(crate) fn valid_route_totals(distance_m: f64, duration_s: f64) -> bool {
    within(distance_m, 1.0, 10_000_000.0)
        && within(duration_s, 1.0, 604_800.0)
        && distance_m / duration_s * 3.6 <= 250.0
}

pub(crate) fn valid_temperature(t: f64) -> bool {
    within(t, -65.0, 70.0)
}

fn valid_id(id: &str, limit: usize) -> bool {
    !id.trim().is_empty() && id.chars().count() <= limit && !id.chars().any(char::is_control)
}

pub fn validate(request: &ForecastRequest) -> Result<(), ForecastError> {
    if !(2000..=2100).contains(&request.departure_at.year()) {
        return Err(ForecastError("departure time"));
    }
    let route = &request.route;
    if !valid_id(&request.request_id, 96)
        || route.route_id.as_ref().is_some_and(|id| !valid_id(id, 512))
    {
        return Err(ForecastError("request or route identifier"));
    }

    let v = &request.vehicle;
    if !within(v.mass_kg, 300.0, 8000.0)
        || !within(v.payload_kg, 0.0, 3000.0)
        || v.mass_kg + v.payload_kg > 8000.0
        || !within(v.rolling_coefficient, 0.001, 0.06)
        || !within(v.cd_area_m2, 0.1, 5.0)
        || !within(v.accessory_cd_area_m2, 0.0, 3.0)
        || !within(v.drive_efficiency, 0.3, 1.0)
        || !within(v.regen_efficiency, 0.0, 1.0)
        || !within(v.max_accepted_regen_kw, 0.0, 400.0)
        || !within(v.base_aux_kw, 0.0, 20.0)
    {
        return Err(ForecastError("vehicle parameters"));
    }
    if !matches!(v.climate_mode.as_str(), "auto" | "off" | "heat" | "cool")
        || !within(v.heat_below_c, -30.0, 55.0)
        || !within(v.cool_above_c, -25.0, 60.0)
        || v.heat_below_c >= v.cool_above_c
        || v.parked_minutes
            .is_some_and(|t| !within(t, 0.0, 1_000_000.0))
    {
        return Err(ForecastError("climate settings"));
    }

    if !valid_route_totals(route.distance_m, route.duration_s) {
        return Err(ForecastError("route distance or duration"));
    }
    match route.source.as_str() {
        "nio_summary" if route.segments.is_empty() => {}
        "road_segments" if (1..=256).contains(&route.segments.len()) => {
            let mut distance = 0.0;
            let mut duration = 0.0;
            for s in &route.segments {
                if !within(s.distance_m, 0.01, 10_000_000.0)
                    || !within(s.duration_s, 0.01, 604_800.0)
                    || s.distance_m / s.duration_s * 3.6 > 250.0
                    || s.speed_limit_kph.is_some_and(|k| !within(k, 1.0, 250.0))
                    || s.elevation_delta_m
                        .is_some_and(|m| !within(m.abs(), 0.0, 0.25 * s.distance_m))
                    || s.heading_deg.is_some_and(|h| !within(h, 0.0, 360.0))
                    || s.headwind_kph.is_some_and(|k| !within(k, -220.0, 220.0))
                    || s.temperature_c.is_some_and(|t| !valid_temperature(t))
                    || s.signal_count.is_some_and(|n| n > 1000)
                {
                    return Err(ForecastError("planned segment"));
                }
                distance += s.distance_m;
                duration += s.duration_s;
            }
            if (distance - route.distance_m).abs() > (0.001 * route.distance_m).max(1.0)
                || (duration - route.duration_s).abs() > (0.001 * route.duration_s).max(1.0)
            {
                return Err(ForecastError("segment totals"));
            }
        }
        _ => return Err(ForecastError("route source or segment count")),
    }

    let weather = &request.weather;
    if weather.temperature_c.is_some_and(|t| !valid_temperature(t))
        || (!weather.fetch_weather && !weather.points.is_empty())
        || (weather.fetch_weather && weather.temperature_c.is_none() && weather.points.is_empty())
        || weather.points.len() > 3
        || weather.points.iter().any(|p| {
            !within(p.latitude, -90.0, 90.0)
                || !within(p.longitude, -180.0, 180.0)
                || f64::from(p.offset_s) > route.duration_s.ceil()
        })
        || weather
            .points
            .windows(2)
            .any(|p| p[0].offset_s > p[1].offset_s)
    {
        return Err(ForecastError("weather settings or sample points"));
    }
    Ok(())
}

const CABIN_CAP_KW: f64 = 5.0;

// Smooth onset over the first two degrees; no load at either threshold.
fn exposure(delta_c: f64) -> f64 {
    let x = delta_c.max(0.0);
    if x <= 2.0 { x * x * 0.25 } else { x - 1.0 }
}

// Integrate min(cap, steady + start*exp(-t/tau)) over the segment, in kWh.
// 'start' depends only on the departure weather, never on how the route was split.
fn climate_energy(steady_kw: f64, start_kw: f64, elapsed_s: f64, dt_s: f64) -> f64 {
    const TAU_S: f64 = 12.0 * 60.0;
    if steady_kw >= CABIN_CAP_KW {
        return CABIN_CAP_KW * dt_s / 3600.0;
    }
    let clipped_s = if start_kw > CABIN_CAP_KW - steady_kw {
        (TAU_S * (start_kw / (CABIN_CAP_KW - steady_kw)).ln() - elapsed_s).clamp(0.0, dt_s)
    } else {
        0.0
    };
    let rest_s = dt_s - clipped_s;
    let start_tail =
        start_kw * TAU_S * (-(elapsed_s + clipped_s) / TAU_S).exp() * -(-rest_s / TAU_S).exp_m1();
    (CABIN_CAP_KW * clipped_s + steady_kw * rest_s + start_tail) / 3600.0
}

// Under constant deceleration, pack power ramps from 2E/T to zero.
// Clip instantaneous power, not min(E, T*cap), which overstates recovery.
fn brake_recovery_j(available_j: f64, duration_s: f64, pack_cap_w: f64) -> f64 {
    if duration_s <= 0.0 || available_j <= 0.0 || pack_cap_w <= 0.0 {
        return 0.0;
    }
    let peak_w = 2.0 * available_j / duration_s;
    if peak_w <= pack_cap_w {
        return available_j;
    }
    duration_s * pack_cap_w * (1.0 - pack_cap_w / (2.0 * peak_w))
}

// Scenario assumptions, not fitted fleet/vehicle parameters. A larger speed
// spread raises effective aerodynamic speed, not route distance or ETA.
#[derive(Clone, Copy)]
struct Scenario {
    rolling_factor: f64,
    speed_factor: f64,
    missing_wind_kph: f64,
    stop_probability: f64,
    regen_power_factor: f64,
    climate_factor: f64,
    unknown_fraction: f64,
}

const FAVORABLE: Scenario = Scenario {
    rolling_factor: 0.93,
    speed_factor: 1.0,
    missing_wind_kph: -8.0,
    stop_probability: 0.25,
    regen_power_factor: 1.0,
    climate_factor: 0.8,
    unknown_fraction: 0.0,
};
const TYPICAL: Scenario = Scenario {
    rolling_factor: 1.0,
    speed_factor: 1.0,
    missing_wind_kph: 0.0,
    stop_probability: 0.5,
    regen_power_factor: 1.0,
    climate_factor: 1.0,
    unknown_fraction: 0.5,
};
const DEMANDING: Scenario = Scenario {
    rolling_factor: 1.12,
    speed_factor: 1.20,
    missing_wind_kph: 8.0,
    stop_probability: 0.75,
    regen_power_factor: 0.0,
    climate_factor: 1.2,
    unknown_fraction: 1.0,
};

fn climate_load(v: &VehicleSettings, temp_c: f64) -> (f64, f64) {
    let heat = exposure(v.heat_below_c - temp_c);
    let cool = exposure(temp_c - v.cool_above_c);
    match v.climate_mode.as_str() {
        "heat" => (heat, 0.0),
        "cool" => (0.0, cool),
        "auto" => (heat, cool),
        _ => (0.0, 0.0),
    }
}

fn simulate(
    v: &VehicleSettings,
    segments: &[RoadSegment],
    ambient: Option<f64>,
    case: Scenario,
) -> (f64, EnergyBreakdown) {
    const G: f64 = 9.80665;
    const J_PER_KWH: f64 = 3_600_000.0;
    const ACCEL_MPS2: f64 = 1.6;

    let mass = v.mass_kg + v.payload_kg;
    let area = v.cd_area_m2 + v.accessory_cd_area_m2;
    let cap_w = v.max_accepted_regen_kw * 1000.0 * case.regen_power_factor;
    let soak = if v.preconditioned {
        0.0
    } else {
        v.parked_minutes
            .map_or(case.unknown_fraction, |t| -(-t / 90.0).exp_m1())
    };
    // Maximum hinge at our valid thresholds is 119°C of heating exposure;
    // at 0.2 kW/degree × 1.2, a 30 kW envelope bounds an unknown transient.
    // The instantaneous load is always clipped to the 5 kW scenario cap.
    let start_kw = ambient.or(segments[0].temperature_c).map(|t| {
        let (heat, cool) = climate_load(v, t);
        (heat + cool) * 0.20 * soak * case.climate_factor
    });

    let initial_kw = start_kw.unwrap_or(30.0 * soak * case.unknown_fraction);
    let mut result = EnergyBreakdown {
        rolling_kwh: 0.0,
        aero_kwh: 0.0,
        grade_kwh: None,
        signals_kwh: None,
        cabin_kwh: None,
        other_kwh: 0.0,
    };
    let mut cabin = 0.0;
    let mut complete_climate = true;
    let mut elapsed = 0.0;
    for s in segments {
        let d = s.distance_m;
        let dt = s.duration_s;
        let stops = f64::from(s.signal_count.unwrap_or(0)) * case.stop_probability;
        let limit = s.speed_limit_kph.unwrap_or(250.0) / 3.6;
        // ETA already includes waiting. Subtract a bounded waiting budget only
        // for motion calculations, never add it to auxiliaries or climate.
        let moving_s = (dt - (stops * 15.0).min(0.35 * dt)).max(d / limit);
        let speed = (d / moving_s * case.speed_factor).min(limit);
        let air_speed = (speed + s.headwind_kph.unwrap_or(case.missing_wind_kph) / 3.6).max(0.0);
        let roll_j = mass * G * v.rolling_coefficient * case.rolling_factor * d;
        let drag_j = 0.5 * 1.225 * area * air_speed.powi(2) * d;
        let flat_j = roll_j + drag_j;
        result.rolling_kwh += roll_j / v.drive_efficiency / J_PER_KWH;
        result.aero_kwh += drag_j / v.drive_efficiency / J_PER_KWH;

        // Descent energy first offsets drag and rolling losses. Only remaining
        // braking work can reach the pack, subject to efficiency and power.
        let mut unused_cap_w = cap_w;
        if let Some(delta_m) = s.elevation_delta_m {
            let wheel_j = flat_j + mass * G * delta_m;
            let regen_w = ((-wheel_j).max(0.0) * v.regen_efficiency / moving_s).min(cap_w);
            unused_cap_w -= regen_w;
            let delta_j = (wheel_j.max(0.0) - flat_j) / v.drive_efficiency - regen_w * moving_s;
            *result.grade_kwh.get_or_insert(0.0) += delta_j / J_PER_KWH;
        }
        if let Some(n) = s.signal_count {
            // Bound stop/restart speed by both spacing and time available.
            let count = f64::from(n.max(1));
            let approach = speed
                .min((ACCEL_MPS2 * d / count).sqrt())
                .min(ACCEL_MPS2 * moving_s / (2.0 * count));
            let kinetic_j = 0.5 * mass * approach.powi(2);
            let recovered_j = brake_recovery_j(
                kinetic_j * v.regen_efficiency,
                approach / ACCEL_MPS2,
                unused_cap_w,
            );
            *result.signals_kwh.get_or_insert(0.0) +=
                stops * (kinetic_j / v.drive_efficiency - recovered_j) / J_PER_KWH;
        }

        if v.climate_mode != "off" {
            if let Some(t) = ambient.or(s.temperature_c) {
                let (heat, cool) = climate_load(v, t);
                let steady_kw = (0.13 * heat + 0.09 * cool) * case.climate_factor;
                cabin += climate_energy(steady_kw, initial_kw, elapsed, dt);
            } else {
                // Without a temperature, bound this slice by the assumed cabin
                // capacity. Never use a fabricated weather observation.
                complete_climate = false;
                cabin += CABIN_CAP_KW * case.unknown_fraction * dt / 3600.0;
            }
        }
        elapsed += dt;
    }
    result.cabin_kwh = complete_climate.then_some(cabin);
    result.other_kwh = v.base_aux_kw * elapsed / 3600.0;
    let net = result.rolling_kwh
        + result.aero_kwh
        + result.grade_kwh.unwrap_or(0.0)
        + result.signals_kwh.unwrap_or(0.0)
        + cabin
        + result.other_kwh;
    (net, result)
}

pub fn predict(
    request: &ForecastRequest,
    weather: Option<&WeatherEstimate>,
) -> Result<ForecastResponse, ForecastError> {
    validate(request)?;
    let route = &request.route;
    let summary = RoadSegment {
        distance_m: route.distance_m,
        duration_s: route.duration_s,
        ..Default::default()
    };
    let segments = if route.segments.is_empty() {
        std::slice::from_ref(&summary)
    } else {
        &route.segments[..]
    };
    let provider = weather.filter(|w| {
        request.weather.fetch_weather
            && request.weather.temperature_c.is_none()
            && request.vehicle.climate_mode != "off"
            && valid_temperature(w.temperature_c)
    });
    let ambient = request
        .weather
        .temperature_c
        .or(provider.map(|w| w.temperature_c));
    let complete_weather = ambient.is_some() || segments.iter().all(|s| s.temperature_c.is_some());
    let segment_weather = segments.iter().any(|s| s.temperature_c.is_some());
    let weather_source = if request.weather.temperature_c.is_some() {
        "manual"
    } else if provider.is_some() {
        "open_meteo"
    } else if segment_weather {
        "segment_input"
    } else {
        "unavailable"
    };
    let temperature_c = ambient.or_else(|| {
        let weighted_sum = segments
            .iter()
            .try_fold(0.0, |sum, s| Some(sum + s.temperature_c? * s.duration_s))?;
        Some(weighted_sum / segments.iter().map(|s| s.duration_s).sum::<f64>())
    });
    let mut missing_inputs = Vec::new();
    for (name, missing) in [
        ("road_geometry", route.segments.is_empty()),
        (
            "road_speed_limits",
            segments.iter().any(|s| s.speed_limit_kph.is_none()),
        ),
        (
            "elevation",
            segments.iter().any(|s| s.elevation_delta_m.is_none()),
        ),
        (
            "traffic_lights",
            segments.iter().any(|s| s.signal_count.is_none()),
        ),
        ("temperature", !complete_weather),
        ("wind", segments.iter().any(|s| s.headwind_kph.is_none())),
    ] {
        if missing {
            missing_inputs.push(name.to_string());
        }
    }
    let mut result = ForecastResponse {
        request_id: request.request_id.clone(),
        route_id: route.route_id.clone(),
        departure_at: request.departure_at,
        status: "insufficient_data".into(),
        route_source: route.source.clone(),
        estimate_kwh: None,
        low_kwh: None,
        high_kwh: None,
        breakdown: None,
        weather_source: weather_source.into(),
        temperature_c,
        weather_fetched_at: provider.map(|w| w.fetched_at),
        missing_inputs,
        calibrated: false,
    };

    if segments.iter().any(|s| {
        s.speed_limit_kph
            .is_some_and(|k| s.distance_m * 3.6 > k * (s.duration_s + 1.0))
    }) {
        // Even allowing ETA rounding, legal motion cannot satisfy this plan.
        result.missing_inputs.push("consistent_eta".into());
        return Ok(result);
    }
    let (middle, breakdown) = simulate(&request.vehicle, segments, ambient, TYPICAL);
    if middle <= 0.0 {
        // A net descent is not a promise of usable charge without pack data.
        result.missing_inputs.push("battery_acceptance".into());
        return Ok(result);
    }
    let (low, _) = simulate(&request.vehicle, segments, ambient, FAVORABLE);
    let (high, _) = simulate(&request.vehicle, segments, ambient, DEMANDING);
    result.status = "scenario_estimate".into();
    result.low_kwh = Some(low.min(middle).min(high).max(0.0));
    result.high_kwh = Some(high.max(middle).max(low));
    result.estimate_kwh = breakdown.cabin_kwh.map(|_| middle);
    result.breakdown = Some(breakdown);
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn sample() -> ForecastRequest {
        serde_json::from_value(json!({
            "request_id":"nonce-1", "departure_at":"2026-12-14T18:00:00+08:00",
            "route": { "route_id":"plan-1", "source":"road_segments",
                "distance_m":10_000, "duration_s":600,
                "segments":[{ "distance_m":10_000, "duration_s":600, "speed_limit_kph":90,
                    "elevation_delta_m":0, "heading_deg":180, "headwind_kph":0,
                    "temperature_c":15, "signal_count":0 }] },
            "vehicle": { "mass_kg":2200, "payload_kg":0, "rolling_coefficient":0.010,
                "cd_area_m2":0.65, "accessory_cd_area_m2":0, "drive_efficiency":0.9,
                "regen_efficiency":0.65, "max_accepted_regen_kw":35, "base_aux_kw":0.5,
                "climate_mode":"auto", "heat_below_c":10, "cool_above_c":20,
                "preconditioned":false },
            "weather": { "fetch_weather":false }
        }))
        .unwrap()
    }

    fn point(request: &ForecastRequest) -> f64 {
        let r = predict(request, None).unwrap();
        let middle = r.estimate_kwh.unwrap();
        assert!(r.low_kwh.unwrap() <= middle && middle <= r.high_kwh.unwrap());
        assert!(r.low_kwh.unwrap() >= 0.0 && r.high_kwh.unwrap().is_finite());
        assert!(!r.calibrated);
        middle
    }

    fn near(a: f64, b: f64) {
        assert!((a - b).abs() < 1e-10, "{a} vs {b}");
    }

    #[test]
    fn parts_sum_to_pack_energy_for_short_and_long_trips() {
        for length in [800.0, 15_000.0, 100_000.0, 520_000.0] {
            let mut r = sample();
            r.route.distance_m = length;
            r.route.duration_s = length / 20.0;
            let s = &mut r.route.segments[0];
            s.distance_m = length;
            s.duration_s = length / 20.0;
            s.signal_count = Some(3);
            s.elevation_delta_m = Some(10.0);
            s.temperature_c = Some(-7.0);
            let result = predict(&r, None).unwrap();
            assert!(result.missing_inputs.is_empty());
            let b = result.breakdown.unwrap();
            near(
                point(&r),
                b.rolling_kwh
                    + b.aero_kwh
                    + b.grade_kwh.unwrap()
                    + b.cabin_kwh.unwrap()
                    + b.other_kwh
                    + b.signals_kwh.unwrap(),
            );
        }
    }

    #[test]
    fn summary_marks_missing_inputs_without_faking_zero_or_cabin_point() {
        let mut r = sample();
        r.route.segments.clear();
        r.route.source = "nio_summary".into();
        let range = predict(&r, None).unwrap();
        assert_eq!(
            range.missing_inputs,
            [
                "road_geometry",
                "road_speed_limits",
                "elevation",
                "traffic_lights",
                "temperature",
                "wind"
            ]
        );
        assert_eq!(range.status, "scenario_estimate");
        assert_eq!(range.weather_source, "unavailable");
        assert_eq!(range.estimate_kwh, None);
        assert_eq!(range.temperature_c, None);
        let parts = range.breakdown.unwrap();
        assert_eq!(
            (parts.grade_kwh, parts.signals_kwh, parts.cabin_kwh),
            (None, None, None)
        );
        assert!(range.high_kwh.unwrap() - range.low_kwh.unwrap() >= 5.0 * 600.0 / 3600.0);
        r.vehicle.climate_mode = "off".into();
        assert!(point(&r) > 0.0);
        r.vehicle.climate_mode = "auto".into();
        r.weather.temperature_c = Some(0.0);
        assert!(point(&r) > parts.rolling_kwh + parts.aero_kwh + parts.other_kwh);
    }

    #[test]
    fn provider_needs_consent_and_never_overrides_manual_or_leaks_points() {
        let mut r = sample();
        let mut w = WeatherEstimate {
            temperature_c: -5.0,
            fetched_at: r.departure_at.to_utc(),
        };
        assert_eq!(
            predict(&r, Some(&w)).unwrap().weather_source,
            "segment_input"
        );
        r.weather.points.push(WeatherPoint {
            latitude: 1.25,
            longitude: 2.25,
            offset_s: 0,
        });
        assert!(validate(&r).is_err());
        r.weather.fetch_weather = true;
        let result = predict(&r, Some(&w)).unwrap();
        assert_eq!(result.weather_source, "open_meteo");
        assert_eq!(result.weather_fetched_at, Some(w.fetched_at));
        assert_eq!(result.temperature_c, Some(-5.0));
        let text = serde_json::to_string(&result).unwrap();
        assert!(!text.contains("latitude") && !text.contains("longitude"));
        r.weather.temperature_c = Some(32.0);
        let manual = predict(&r, Some(&w)).unwrap();
        assert_eq!(manual.weather_source, "manual");
        assert_eq!(manual.weather_fetched_at, None);
        assert_eq!(manual.temperature_c, Some(32.0));
        r.weather.temperature_c = None;
        w.temperature_c = f64::NAN;
        assert_eq!(
            predict(&r, Some(&w)).unwrap().weather_source,
            "segment_input"
        );
        assert_eq!(predict(&r, None).unwrap().weather_source, "segment_input");
    }

    #[test]
    fn opposite_wind_payload_and_roofbox_change_demand_in_expected_direction() {
        let mut r = sample();
        let base = point(&r);
        r.route.segments[0].headwind_kph = Some(-25.0);
        assert!(point(&r) < base);
        r.route.segments[0].headwind_kph = Some(25.0);
        assert!(point(&r) > base);
        r.route.segments[0].headwind_kph = Some(0.0);
        r.vehicle.payload_kg = 120.0;
        let loaded = point(&r);
        assert!(loaded > base);
        r.vehicle.accessory_cd_area_m2 = 0.12;
        assert!(point(&r) > loaded);
    }

    #[test]
    fn signals_burn_energy_without_duplicate_eta_and_do_not_exceed_speed_limit() {
        let mut r = sample();
        r.weather.temperature_c = Some(-3.0);
        r.route.segments[0].speed_limit_kph = Some(60.0);
        let flat = predict(&r, None).unwrap().breakdown.unwrap();
        r.route.segments[0].signal_count = Some(8);
        let lights = predict(&r, None).unwrap().breakdown.unwrap();
        near(lights.aero_kwh, flat.aero_kwh);
        assert_eq!(lights.cabin_kwh, flat.cabin_kwh);
        assert_eq!(lights.other_kwh, flat.other_kwh);
        assert!(lights.signals_kwh.unwrap() > 0.0);
        r.route.segments[0].speed_limit_kph = Some(40.0);
        let impossible = predict(&r, None).unwrap();
        assert_eq!(impossible.status, "insufficient_data");
        assert!(impossible.high_kwh.is_none() && impossible.breakdown.is_none());
    }

    #[test]
    fn brake_power_is_limited_during_deceleration_not_pooled_over_the_stop() {
        // Idealized 60 Wh potential, 10 s ramp, 21.6 kW cap => 45 Wh, not 60.
        let available = 60.0 * 3600.0;
        near(brake_recovery_j(available, 10.0, 21_600.0) / 3600.0, 45.0);
        near(brake_recovery_j(available, 10.0, 0.0), 0.0);
        near(brake_recovery_j(available, 10.0, 80_000.0), available);
    }

    #[test]
    fn descent_offsets_drag_then_respects_regen_cap_without_promising_net_charge() {
        let mut r = sample();
        let flat = point(&r);
        r.route.segments[0].elevation_delta_m = Some(50.0);
        near(
            point(&r) - flat,
            2200.0 * 9.80665 * 50.0 / 0.9 / 3_600_000.0,
        );
        r.route.segments[0].elevation_delta_m = Some(-500.0);
        assert_eq!(predict(&r, None).unwrap().status, "insufficient_data");
        r.vehicle.max_accepted_regen_kw = 0.0;
        near(point(&r), 0.5 * 600.0 / 3600.0);
        r.vehicle.max_accepted_regen_kw = 0.1;
        near(point(&r), (0.5 - 0.1) * 600.0 / 3600.0);
    }

    #[test]
    fn manual_modes_thresholds_startup_and_clipping() {
        let mut r = sample();
        let mild = point(&r);
        for t in [10.0, 15.0, 20.0] {
            r.weather.temperature_c = Some(t);
            near(point(&r), mild);
        }
        for (t, mode) in [(0.0, "cool"), (32.0, "heat")] {
            r.weather.temperature_c = Some(t);
            r.vehicle.climate_mode = "auto".into();
            r.vehicle.parked_minutes = Some(240.0);
            let soaked = point(&r);
            r.vehicle.parked_minutes = Some(10.0);
            assert!(point(&r) < soaked);
            r.vehicle.preconditioned = true;
            assert!(point(&r) > mild && point(&r) < soaked);
            r.vehicle.preconditioned = false;
            r.vehicle.climate_mode = mode.into();
            near(point(&r), mild);
        }
        let continuous = climate_energy(3.0, 5.0, 0.0, 1500.0);
        assert!(continuous <= 5.0 * 1500.0 / 3600.0);
        near(
            continuous,
            climate_energy(3.0, 5.0, 0.0, 600.0) + climate_energy(3.0, 5.0, 600.0, 900.0),
        );
    }

    #[test]
    fn splitting_preserves_startup_and_partial_weather_has_no_point() {
        let mut r = sample();
        r.route.segments[0].temperature_c = Some(-12.0);
        let unsplit = point(&r);
        let s = &mut r.route.segments[0];
        s.distance_m /= 2.0;
        s.duration_s /= 2.0;
        r.route.segments.push(r.route.segments[0].clone());
        near(point(&r), unsplit);
        r.route.segments[0].temperature_c = None;
        let partial = predict(&r, None).unwrap();
        assert!(partial.temperature_c.is_none() && partial.estimate_kwh.is_none());
        assert!(partial.low_kwh.unwrap() < partial.high_kwh.unwrap());
    }

    #[test]
    fn malformed_or_inconsistent_input_does_not_produce_an_estimate() {
        let bad: &[fn(&mut ForecastRequest)] = &[
            |r| r.route.distance_m = 0.0,
            |r| r.route.duration_s = f64::INFINITY,
            |r| r.vehicle.drive_efficiency = 0.0,
            |r| r.vehicle.regen_efficiency = f64::NAN,
            |r| r.vehicle.heat_below_c = r.vehicle.cool_above_c,
            |r| r.route.segments[0].distance_m *= 0.5,
            |r| r.route.segments[0].elevation_delta_m = Some(2510.0),
            |r| r.route.segments[0].signal_count = Some(1001),
            |r| r.route.source = "nio_summary".into(),
            |r| r.route.segments.clear(),
            |r| r.route.segments.resize(257, RoadSegment::default()),
            |r| r.weather.fetch_weather = true,
            |r| r.weather.temperature_c = Some(72.0),
            |r| r.request_id = "x".repeat(97),
        ];
        for change in bad {
            let mut r = sample();
            change(&mut r);
            assert!(predict(&r, None).is_err());
        }
        let mut value = serde_json::to_value(sample()).unwrap();
        value["departure_at"] = json!("2026-09-28T09:00:00");
        assert!(serde_json::from_value::<ForecastRequest>(value).is_err());
        let mut value = serde_json::to_value(sample()).unwrap();
        value["route"]["segments"][0]["actual_speed_kph"] = json!(80);
        assert!(serde_json::from_value::<ForecastRequest>(value).is_err());
    }
}
