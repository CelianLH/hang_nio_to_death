//! Optional, tenant-local inputs for a route already planned by NIO. No database,
//! vehicle client or route dispatch. Coordinates never cross the HTTP boundary.
use std::{
    collections::VecDeque,
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};

use chrono::{DateTime, Datelike, FixedOffset};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sha2::{Digest, Sha256};
use uuid::Uuid;

use crate::{
    departure_terrain, departure_terrain_profiles, forecast_weather,
    nio_departure_datum::{NioDatum, to_wgs84},
    nio_route_shape::{RoadPoint, RoadStep, parse_plan_steps},
    power_forecast::{WeatherPoint, WeatherRequest, valid_route_totals},
    send_route::PlannedRouteEnergyInput,
};

const PLAN_TTL: Duration = Duration::from_secs(600);
const MAX_PLANS: usize = 12;
const MAX_PLAN_BYTES: usize = 1024 * 1024;
const MAX_OPTIONS: usize = 8;
const MAX_SEGMENTS: usize = 256;
const MAX_TERRAIN_SEGMENTS: usize = 80;

fn identifier(value: &str, max: usize) -> bool {
    !value.trim().is_empty() && value.chars().count() <= max && !value.chars().any(char::is_control)
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct InputsRequest {
    pub request_id: String,
    pub plan_token: String,
    pub route_id: String,
    pub departure_at: String,
    pub fetch_weather: bool,
    #[serde(default)]
    pub fetch_terrain: bool,
}

#[derive(Serialize)]
pub(crate) struct ForecastInputs {
    pub request_id: String,
    pub route_id: String,
    pub departure_at: DateTime<FixedOffset>,
    pub distance_m: f64,
    pub duration_s: u32,
    pub segments: Vec<InputSegment>,
    pub missing_inputs: Vec<&'static str>,
    pub geometry_source: &'static str,
    pub terrain_source: &'static str,
    pub weather_source: &'static str,
    pub coordinate_basis: &'static str,
}

#[derive(Serialize)]
pub(crate) struct InputSegment {
    pub distance_m: f64,
    pub duration_s: f64,
    pub timing: &'static str,
    pub is_highway: Option<bool>,
    pub elevation_delta_m: Option<f64>,
    pub speed_limit_kph: Option<f64>,
    pub signal_count: Option<u32>,
    pub weather: Option<InputWeather>,
}

#[derive(Serialize)]
pub(crate) struct InputWeather {
    pub valid_at: DateTime<FixedOffset>,
    pub temperature_c: f64,
    pub headwind_kph: Option<f64>,
}

#[derive(Debug, PartialEq)]
pub(crate) enum InputError {
    Invalid,
    Unavailable,
}

type Point = (f64, f64); // WGS84, latitude first
struct Samples {
    middle: Point,
    terrain: Option<[Point; 6]>,
}

struct Segment {
    distance_m: f64,
    highway: Option<bool>,
    samples: Option<Samples>,
}

struct Snapshot {
    id: Box<str>,
    distance_m: f64,
    duration_s: u32,
    segments: Box<[Segment]>,
}

struct Plan {
    token: Uuid,
    expires: Instant,
    options: Box<[Arc<Snapshot>]>,
    bytes: usize,
}

// One instance per tenant, shared between workers. No global key/vehicle map;
// no raw polylines, POIs, access tokens or addresses retained. Types containing
// either a correlation token or coordinates intentionally do not implement Debug.
pub(crate) struct PlanCache {
    plans: Mutex<VecDeque<Plan>>,
    basis: NioDatum,
    terrain_enabled: bool,
    terrain_scope: Uuid,
}

fn enabled(name: &str) -> bool {
    std::env::var(name).is_ok_and(|s| s == "1" || s.eq_ignore_ascii_case("true"))
}

impl PlanCache {
    pub(crate) fn from_env() -> Option<Arc<Self>> {
        if !enabled("NIO_DEPARTURE_ENERGY_ENABLED")
            || !enabled("NIO_DEPARTURE_FORECAST_INPUTS_ENABLED")
        {
            return None;
        }
        let cache = Arc::new(Self::new(
            NioDatum::from_env(),
            enabled("NIO_DEPARTURE_TERRAIN_ENABLED"),
        ));
        let weak = Arc::downgrade(&cache);
        // Lazy expiration on every lookup/insert is authoritative. Also reclaim
        // idle tenants' expired samples without waiting for the next request.
        tokio::spawn(async move {
            loop {
                tokio::time::sleep(Duration::from_secs(30)).await;
                let Some(cache) = weak.upgrade() else { break };
                if let Ok(mut plans) = cache.plans.lock() {
                    plans.retain(|p| p.expires > Instant::now());
                }
                departure_terrain_profiles::prune_profiles();
            }
        });
        Some(cache)
    }

    pub(crate) fn new(basis: NioDatum, terrain_enabled: bool) -> Self {
        Self {
            plans: Mutex::new(VecDeque::new()),
            basis,
            terrain_enabled,
            terrain_scope: Uuid::new_v4(),
        }
    }

    pub(crate) fn remember<'a>(
        &self,
        plans: impl ExactSizeIterator<
            Item = (
                Option<&'a str>,
                Option<&'a PlannedRouteEnergyInput>,
                &'a Value,
            ),
        >,
    ) -> Option<String> {
        if plans.len() > MAX_OPTIONS {
            return None;
        }
        let mut options = Vec::new();
        let mut seen = Vec::new();
        let mut bytes = size_of::<Plan>();
        for (id, energy, steps) in plans {
            let Some(id) = id.filter(|s| identifier(s, 512)) else {
                continue;
            };
            if seen.contains(&id) {
                return None;
            }
            seen.push(id);
            let Some(energy) = energy else { continue };
            let distance_m = energy.distance_m;
            if !valid_route_totals(distance_m, energy.duration_s as f64) {
                continue;
            }
            let duration_s = energy.duration_s as u32;
            let segments = compress(steps, distance_m, duration_s, self.basis);
            bytes += size_of::<Arc<Snapshot>>()
                + size_of::<Snapshot>()
                + 2 * size_of::<usize>()
                + id.len()
                + std::mem::size_of_val(segments.as_ref());
            if bytes > MAX_PLAN_BYTES {
                return None;
            }
            options.push(Arc::new(Snapshot {
                id: id.into(),
                distance_m,
                duration_s,
                segments,
            }));
        }
        if options.is_empty() {
            return None;
        }
        let token = Uuid::new_v4();
        let mut queue = self.plans.lock().ok()?;
        let now = Instant::now();
        queue.retain(|p| p.expires > now);
        let mut total: usize = queue.iter().map(|p| p.bytes).sum();
        while queue.len() >= MAX_PLANS || total + bytes > MAX_PLAN_BYTES {
            total -= queue.pop_front()?.bytes;
        }
        queue.push_back(Plan {
            token,
            expires: now + PLAN_TTL,
            options: options.into_boxed_slice(),
            bytes,
        });
        Some(token.to_string())
    }

    fn lookup(&self, token: Uuid, route: &str, now: Instant) -> Option<Arc<Snapshot>> {
        let mut queue = self.plans.lock().ok()?;
        queue.retain(|p| p.expires > now);
        let plan = queue.iter().find(|p| p.token == token)?;
        plan.options
            .iter()
            .find(|s| s.id.as_ref() == route)
            .cloned()
    }

    fn terrain_key(&self, snap: &Snapshot, samples: &[(usize, [Point; 6])]) -> Option<[u8; 32]> {
        if samples.is_empty() {
            return None;
        }
        let mut hash = Sha256::new();
        hash.update(b"copernicus-aws-glo30/six-point-median/v1");
        hash.update(self.terrain_scope.as_bytes());
        hash.update(self.basis.label().as_bytes());
        for (idx, group) in samples {
            hash.update((*idx as u64).to_le_bytes());
            hash.update(snap.segments[*idx].distance_m.to_bits().to_le_bytes());
            for (lat, lon) in group {
                hash.update(lat.to_bits().to_le_bytes());
                hash.update(lon.to_bits().to_le_bytes());
            }
        }
        Some(hash.finalize().into())
    }

    pub(crate) async fn inputs(&self, input: InputsRequest) -> Result<ForecastInputs, InputError> {
        let departure_at =
            DateTime::parse_from_rfc3339(&input.departure_at).map_err(|_| InputError::Invalid)?;
        if !identifier(&input.request_id, 96)
            || !identifier(&input.route_id, 512)
            || !(2000..=2100).contains(&departure_at.year())
            || input.plan_token.len() != 36
        {
            return Err(InputError::Invalid);
        }
        let token = Uuid::parse_str(&input.plan_token).map_err(|_| InputError::Invalid)?;
        let snap = self
            .lookup(token, &input.route_id, Instant::now())
            .ok_or(InputError::Unavailable)?;
        let mut result = snap.summary(input.request_id, departure_at, self.basis);
        let terrain = if input.fetch_terrain && self.terrain_enabled {
            snap.terrain_points()
        } else {
            Vec::new()
        };
        let terrain_key = self.terrain_key(&snap, &terrain);
        let cached_terrain = terrain_key
            .and_then(|key| departure_terrain_profiles::cached_profile(key, terrain.len()));
        let weather = if input.fetch_weather {
            snap.weather_points()
        } else {
            Vec::new()
        };
        let (heights, temperatures) = tokio::join!(
            async {
                if terrain.is_empty() || cached_terrain.is_some() {
                    return Vec::new();
                }
                let coords: Vec<_> = terrain.iter().flat_map(|(_, points)| *points).collect();
                departure_terrain::elevations(&coords).await
            },
            async {
                if weather.is_empty() {
                    return None;
                }
                let request = WeatherRequest {
                    fetch_weather: true,
                    temperature_c: None,
                    points: weather.iter().map(|(_, point)| point.clone()).collect(),
                };
                forecast_weather::route_temperatures(&request, departure_at.timestamp()).await
            }
        );
        if let Some(cached) = cached_terrain {
            for ((index, _), v) in terrain.iter().zip(cached.iter().copied()) {
                result.segments[*index].elevation_delta_m = v.is_finite().then_some(f64::from(v));
            }
        } else if !terrain.is_empty() && heights.len() == terrain.len() * 6 {
            let mut profile = Vec::with_capacity(terrain.len());
            for ((index, _), samples) in terrain.iter().zip(heights.chunks_exact(6)) {
                let segment = &mut result.segments[*index];
                let elevation = terrain_delta(samples, segment.distance_m);
                segment.elevation_delta_m = elevation;
                profile.push(elevation);
            }
            // Do not cache transient proxy/timeouts or partial downloads. The
            // profile cache keeps only derived deltas, never provider pixels.
            if let Some(key) = terrain_key
                && heights.iter().all(Option::is_some)
            {
                departure_terrain_profiles::cache_profile(key, &profile);
            }
        }
        if let Some(values) = temperatures.filter(|v| v.len() == weather.len()) {
            for ((index, _), (valid_at, temperature_c)) in weather.into_iter().zip(values) {
                result.segments[index].weather = Some(InputWeather {
                    valid_at: valid_at.fixed_offset(),
                    temperature_c,
                    headwind_kph: None,
                });
            }
        }
        // Provider requests must not outlive an expired or evicted plan.
        self.lookup(token, &input.route_id, Instant::now())
            .ok_or(InputError::Unavailable)?;
        result.mark_coverage();
        Ok(result)
    }
}

// Compact contiguous official steps. A group with mixed/unknown highway flags
// remains unknown. Distances are normalized solely for upstream metre rounding;
// allocation is explicitly not a measured or provider-supplied segment ETA.
fn compress(steps: &Value, distance_m: f64, duration_s: u32, basis: NioDatum) -> Box<[Segment]> {
    let Some(shape) = parse_plan_steps(steps, distance_m) else {
        return Box::default();
    };
    let total: f64 = shape.steps.iter().map(|s| s.distance_m).sum();
    let mut use_geo = shape.has_geometry() && basis != NioDatum::Unverified;
    let mut output = Vec::new();
    let group_size = shape.steps.len().div_ceil(MAX_SEGMENTS);
    for group in shape.steps.chunks(group_size) {
        let raw: f64 = group.iter().map(|r| r.distance_m).sum();
        let distance = raw / total * distance_m;
        if distance < 0.01 || distance / distance_m * f64::from(duration_s) < 0.01 {
            return Box::default();
        }
        let highway = group[0]
            .is_highway
            .filter(|flag| group.iter().all(|s| s.is_highway == Some(*flag)));
        let samples = if use_geo {
            sample_path(group, raw, basis)
        } else {
            None
        };
        use_geo &= samples.is_some();
        output.push(Segment {
            distance_m: distance,
            highway,
            samples,
        });
    }
    if !use_geo {
        for row in &mut output {
            row.samples = None;
        }
    }
    output.into_boxed_slice()
}

// Sample along the validated polyline, never along a chord between POIs.
// Distances within a step are rescaled to the official step distance.
fn sample_path(steps: &[RoadStep], distance: f64, basis: NioDatum) -> Option<Samples> {
    fn span(a: RoadPoint, b: RoadPoint) -> f64 {
        let dx = (b.lon - a.lon) * ((a.lat + b.lat) * 0.5).to_radians().cos();
        dx.hypot(b.lat - a.lat)
    }
    let mut path = Vec::new();
    let mut base = 0.0;
    for step in steps {
        let length: f64 = step.points.windows(2).map(|p| span(p[0], p[1])).sum();
        if length <= 0.0 {
            return None;
        }
        let mut cumulative = 0.0;
        for (index, point) in step.points.iter().enumerate() {
            if index > 0 {
                let prev = step.points[index - 1];
                if (point.lon - prev.lon).abs() > 180.0 {
                    return None;
                }
                cumulative += span(prev, *point);
            }
            path.push((base + cumulative / length * step.distance_m, *point));
        }
        base += step.distance_m;
    }
    let at = |d: f64| -> Option<Point> {
        let idx = path.partition_point(|(m, _)| *m < d).min(path.len() - 1);
        let (a, p) = path[idx.saturating_sub(1)];
        let (b, q) = path[idx];
        let fraction = if b > a {
            ((d - a) / (b - a)).clamp(0.0, 1.0)
        } else {
            0.0
        };
        to_wgs84(
            p.lat + (q.lat - p.lat) * fraction,
            p.lon + (q.lon - p.lon) * fraction,
            basis,
        )
    };
    let middle = at(distance * 0.5)?;
    let terrain = if distance >= 600.0 {
        Some([
            at(0.0)?,
            at(60.0)?,
            at(120.0)?,
            at(distance - 120.0)?,
            at(distance - 60.0)?,
            at(distance)?,
        ])
    } else {
        None
    };
    Some(Samples { middle, terrain })
}

// Copernicus is a surface model, not the road deck. Reject short/noisy windows,
// missing cells and implausible slopes instead of turning them into zero grade.
fn terrain_delta(samples: &[Option<f64>], distance: f64) -> Option<f64> {
    fn median(v: &[Option<f64>]) -> Option<f64> {
        let mut heights = [v[0]?, v[1]?, v[2]?];
        if !heights.iter().all(|h| h.is_finite()) {
            return None;
        }
        heights.sort_by(f64::total_cmp);
        (heights[2] - heights[0] <= 10.0).then_some(heights[1])
    }
    if samples.len() != 6 || distance < 600.0 {
        return None;
    }
    let delta = median(&samples[3..])? - median(&samples[..3])?;
    (delta.abs() <= 0.08 * distance).then_some(delta)
}

impl Snapshot {
    fn summary(
        &self,
        request_id: String,
        departure_at: DateTime<FixedOffset>,
        basis: NioDatum,
    ) -> ForecastInputs {
        let has_geo = self.segments.first().is_some_and(|s| s.samples.is_some());
        ForecastInputs {
            request_id,
            route_id: self.id.to_string(),
            departure_at,
            distance_m: self.distance_m,
            duration_s: self.duration_s,
            segments: self
                .segments
                .iter()
                .map(|s| InputSegment {
                    distance_m: s.distance_m,
                    duration_s: s.distance_m / self.distance_m * f64::from(self.duration_s),
                    timing: "allocated",
                    is_highway: s.highway,
                    elevation_delta_m: None,
                    signal_count: None,
                    speed_limit_kph: None,
                    weather: None,
                })
                .collect(),
            geometry_source: if has_geo {
                "nio_steps_wgs84"
            } else if self.segments.is_empty() {
                "nio_summary"
            } else {
                "nio_steps"
            },
            coordinate_basis: if has_geo { basis.label() } else { "unverified" },
            terrain_source: "unavailable",
            weather_source: "unavailable",
            missing_inputs: Vec::new(),
        }
    }

    fn terrain_points(&self) -> Vec<(usize, [Point; 6])> {
        let mut points: Vec<_> = self
            .segments
            .iter()
            .enumerate()
            .filter_map(|(i, s)| Some((i, s.samples.as_ref()?.terrain?)))
            .collect();
        points.sort_by(|a, b| {
            self.segments[b.0]
                .distance_m
                .total_cmp(&self.segments[a.0].distance_m)
        });
        points.truncate(MAX_TERRAIN_SEGMENTS);
        points
    }

    fn weather_points(&self) -> Vec<(usize, WeatherPoint)> {
        let mut passed = 0.0;
        let mut selected = Vec::new();
        // One weather request with at most three actual segment centres, not
        // a single start temperature silently spread over the full route.
        for (i, s) in self.segments.iter().enumerate() {
            let start = passed;
            let mid = passed + s.distance_m * 0.5;
            passed += s.distance_m;
            if i != 0
                && i + 1 != self.segments.len()
                && !(start <= self.distance_m * 0.5 && passed > self.distance_m * 0.5)
            {
                continue;
            }
            if let Some(samples) = &s.samples {
                let offset_s = (mid / self.distance_m * f64::from(self.duration_s)).round() as u32;
                selected.push((
                    i,
                    WeatherPoint {
                        latitude: samples.middle.0,
                        longitude: samples.middle.1,
                        offset_s,
                    },
                ));
            }
        }
        selected
    }
}

impl ForecastInputs {
    fn mark_coverage(&mut self) {
        let n = self.segments.len();
        let terrain = self
            .segments
            .iter()
            .filter(|s| s.elevation_delta_m.is_some())
            .count();
        let weather = self.segments.iter().filter(|s| s.weather.is_some()).count();
        if terrain > 0 {
            self.terrain_source = "copernicus_dem";
        }
        if weather > 0 {
            self.weather_source = "open_meteo";
        }
        for (name, missing) in [
            ("road_geometry", self.geometry_source != "nio_steps_wgs84"),
            ("segment_eta", true),
            ("road_speed_limits", true),
            ("traffic_lights", true),
            ("elevation", terrain == 0 || terrain < n),
            ("temperature", weather == 0 || weather < n),
            ("wind", true),
        ] {
            if missing {
                self.missing_inputs.push(name);
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn sample() -> (PlannedRouteEnergyInput, Value) {
        (
            PlannedRouteEnergyInput {
                distance_m: 4448.3,
                duration_s: 400,
            },
            json!([
                {"distance":1112,"polyline":"10.00,0.00;10.01,0.00","is_highway":true},
                {"distance":1112,"polyline":"10.01,0.00;10.02,0.00","is_highway":false},
                {"distance":1112,"polyline":"10.02,0.00;10.03,0.00"},
                {"distance":1112,"polyline":"10.03,0.00;10.04,0.00"}
            ]),
        )
    }

    fn request(token: &str) -> InputsRequest {
        InputsRequest {
            request_id: "nonce".into(),
            route_id: "selected".into(),
            plan_token: token.into(),
            departure_at: "2026-12-14T12:00:00+08:00".into(),
            fetch_weather: false,
            fetch_terrain: false,
        }
    }

    #[tokio::test]
    async fn accepts_repeated_reads_but_binds_alternative_tenant_and_expiration() {
        let cache = PlanCache::new(NioDatum::Wgs84, true);
        let other = PlanCache::new(NioDatum::Wgs84, true);
        let (energy, steps) = sample();
        let alt = PlannedRouteEnergyInput {
            distance_m: 6500.0,
            duration_s: 440,
        };
        let token = cache
            .remember(
                [
                    (Some("selected"), Some(&energy), &steps),
                    (Some("other"), Some(&alt), &Value::Null),
                ]
                .into_iter(),
            )
            .unwrap();
        assert!(matches!(
            other.inputs(request(&token)).await,
            Err(InputError::Unavailable)
        ));
        let mut bad = request(&token);
        bad.route_id = "not-in-plan".into();
        assert!(matches!(
            cache.inputs(bad).await,
            Err(InputError::Unavailable)
        ));
        let selected = cache.inputs(request(&token)).await.unwrap();
        assert_eq!(selected.geometry_source, "nio_steps_wgs84");
        assert_eq!(selected.segments.len(), 4);
        assert_eq!(selected.segments[0].is_highway, Some(true));
        assert_eq!(selected.segments[2].is_highway, None);
        assert!(selected.segments.iter().all(|s| s.timing == "allocated"
            && s.speed_limit_kph.is_none()
            && s.signal_count.is_none()
            && s.weather.is_none()
            && s.elevation_delta_m.is_none()));
        assert!(
            (selected.segments.iter().map(|s| s.distance_m).sum::<f64>() - energy.distance_m).abs()
                < 0.01
        );
        assert!((selected.segments.iter().map(|s| s.duration_s).sum::<f64>() - 400.0).abs() < 0.01);
        let mut again = request(&token);
        again.request_id = "new-nonce".into();
        assert_eq!(cache.inputs(again).await.unwrap().request_id, "new-nonce");
        let mut different = request(&token);
        different.route_id = "other".into();
        let result = cache.inputs(different).await.unwrap();
        assert_eq!(result.geometry_source, "nio_summary");
        assert!(result.segments.is_empty());
        assert_eq!(result.distance_m, 6500.0);
        let uuid = Uuid::parse_str(&token).unwrap();
        let snap = cache.lookup(uuid, "selected", Instant::now()).unwrap();
        assert_eq!(snap.terrain_points().len(), 4);
        assert_eq!(
            snap.weather_points()
                .iter()
                .map(|(_, p)| p.offset_s)
                .collect::<Vec<_>>(),
            vec![50, 250, 350]
        );
        assert!(
            cache
                .lookup(uuid, "selected", Instant::now() + PLAN_TTL)
                .is_none()
        );
        assert!(matches!(
            cache.inputs(request(&token)).await,
            Err(InputError::Unavailable)
        ));
    }

    #[tokio::test]
    async fn repeated_departure_uses_scoped_cached_terrain_but_respects_refusal() {
        let cache = PlanCache::new(NioDatum::Wgs84, true);
        let another_tenant = PlanCache::new(NioDatum::Wgs84, true);
        let (energy, steps) = sample();
        let plan = [(Some("selected"), Some(&energy), &steps)];
        let token = cache.remember(plan.into_iter()).unwrap();
        let second_token = cache.remember(plan.into_iter()).unwrap();
        let scoped = cache
            .lookup(Uuid::parse_str(&token).unwrap(), "selected", Instant::now())
            .unwrap();
        let points = scoped.terrain_points();
        assert_eq!(points.len(), 4);
        let key = cache.terrain_key(&scoped, &points).unwrap();
        assert_ne!(another_tenant.terrain_key(&scoped, &points), Some(key));
        departure_terrain_profiles::cache_profile(key, &[Some(5.), None, Some(-2.), Some(0.)]);
        let mut req = request(&second_token);
        req.fetch_terrain = true;
        req.departure_at = "2026-12-14T14:00:00+08:00".into();
        let inputs = cache.inputs(req).await.unwrap(); // known cache hit: no provider
        assert_eq!(inputs.terrain_source, "copernicus_dem");
        assert_eq!(
            inputs
                .segments
                .iter()
                .map(|s| s.elevation_delta_m)
                .collect::<Vec<_>>(),
            vec![Some(5.), None, Some(-2.), Some(0.)]
        );
        let opted_out = cache.inputs(request(&second_token)).await.unwrap();
        assert_eq!(opted_out.terrain_source, "unavailable");
        assert!(
            opted_out
                .segments
                .iter()
                .all(|s| s.elevation_delta_m.is_none())
        );
    }

    #[tokio::test]
    async fn unverified_datum_refuses_both_providers_even_with_both_consents() {
        let cache = PlanCache::new(NioDatum::Unverified, true);
        let (e, steps) = sample();
        let token = cache
            .remember([(Some("selected"), Some(&e), &steps)].into_iter())
            .unwrap();
        let mut input = request(&token);
        input.fetch_weather = true;
        input.fetch_terrain = true;
        let response = cache.inputs(input).await.unwrap();
        assert_eq!(response.geometry_source, "nio_steps");
        assert_eq!(response.terrain_source, "unavailable");
        assert_eq!(response.weather_source, "unavailable");
        assert_eq!(response.segments.len(), 4);
        let raw = serde_json::to_string(&response).unwrap();
        for text in ["10.01", "latitude", "longitude", "polyline", &token] {
            assert!(!raw.contains(text));
        }
    }

    #[test]
    fn rejects_duplicate_ids_and_caps_plan_entries_bytes_and_segments() {
        let cache = PlanCache::new(NioDatum::Unverified, false);
        let (e, steps) = sample();
        let row = (Some("selected"), Some(&e), &steps);
        assert!(cache.remember([row, row].into_iter()).is_none());
        assert!(cache.remember([row; MAX_OPTIONS + 1].into_iter()).is_none());
        assert!(
            cache
                .remember([(None, Some(&e), &steps)].into_iter())
                .is_none()
        );
        assert!(
            cache
                .remember([(Some("s"), None, &steps)].into_iter())
                .is_none()
        );
        let first = cache.remember([row].into_iter()).unwrap();
        for _ in 0..MAX_PLANS {
            cache.remember([row].into_iter()).unwrap();
        }
        assert_eq!(cache.plans.lock().unwrap().len(), MAX_PLANS);
        assert!(
            cache
                .lookup(Uuid::parse_str(&first).unwrap(), "selected", Instant::now())
                .is_none()
        );

        let big = json!(vec![json!({"distance":10}); 1024]);
        let long = PlannedRouteEnergyInput {
            distance_m: 10240.0,
            duration_s: 1200,
        };
        for _ in 0..5 {
            cache
                .remember(
                    ["a", "b", "c", "d", "e", "f", "g", "h"]
                        .into_iter()
                        .map(|s| (Some(s), Some(&long), &big)),
                )
                .unwrap();
        }
        let queue = cache.plans.lock().unwrap();
        assert!(queue.iter().map(|p| p.bytes).sum::<usize>() <= MAX_PLAN_BYTES);
        assert!(queue.len() < 5);
        assert_eq!(
            queue.back().unwrap().options[0].segments.len(),
            MAX_SEGMENTS
        );
    }

    #[test]
    fn dsm_noise_nodata_short_or_steep_sections_are_not_assumed_flat() {
        let valid = [10., 12., 9., 16., 20., 18.].map(Some);
        assert_eq!(terrain_delta(&valid, 1000.), Some(8.0));
        assert!(terrain_delta(&valid, 240.).is_none());
        for bad in [None, Some(100.0), Some(f64::NAN)] {
            let mut invalid = valid;
            invalid[0] = bad;
            assert!(terrain_delta(&invalid, 1000.).is_none());
        }
        let steep = [0., 1., 2., 100., 101., 102.].map(Some);
        assert!(terrain_delta(&steep, 800.).is_none());
    }
}
