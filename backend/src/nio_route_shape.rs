//! Optional route details from one NIO energymap-multi plan. Do not deserialize
//! this as a required part of planning: bad geometry may only degrade forecasts.
//! No encoded-polyline guessing, map matching, provider calls or coordinate logs.

use std::fmt;

use serde_json::Value;

// Limits apply per upstream plan, including markers. The parser borrows the
// decoded JSON; it never clones a raw steps array, traffic data or polyline.
const MAX_STEPS: usize = 4096;
const MAX_POINTS: usize = 65_536;
const MAX_POINTS_PER_STEP: usize = 8192;
const MAX_POLYLINE_BYTES: usize = 2 * 1024 * 1024;
const MAX_STEP_BYTES: usize = 256 * 1024;
const MAX_DISTANCE_M: f64 = 10_000_000.0;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum SourceDatum {
    /// Parsing NIO's longitude/latitude order does not establish the datum.
    /// Never forward these points directly to a WGS84 provider.
    NioUnverified,
}

#[derive(Clone, Copy, PartialEq)]
pub(crate) struct RoadPoint {
    pub lat: f64,
    pub lon: f64,
}

impl fmt::Debug for RoadPoint {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("RoadPoint(<redacted>)")
    }
}

#[derive(Clone, Debug, PartialEq)]
pub(crate) struct RoadStep {
    pub distance_m: f64,
    pub is_highway: Option<bool>,
    pub points: Vec<RoadPoint>,
}

#[derive(Clone, Debug, PartialEq)]
pub(crate) struct RouteShape {
    pub steps: Vec<RoadStep>,
    pub datum: SourceDatum,
}

impl RouteShape {
    /// Structural validity, not permission to use the coordinates or a CRS claim.
    pub fn has_geometry(&self) -> bool {
        !self.steps.is_empty() && self.steps.iter().all(|s| s.points.len() >= 2)
    }
}

/// Input is the selected raw plan (or its steps array), never all alternatives.
/// Return None on invalid distances so the caller can retain its official
/// summary. Keep validated lengths and highway flags if geometry alone fails.
/// Traffic children subdivide their parent; never add their distances again.
pub(crate) fn parse_plan_steps(raw_plan: &Value, official_distance_m: f64) -> Option<RouteShape> {
    let raw = raw_plan.get("steps").unwrap_or(raw_plan).as_array()?;
    if !(1..=MAX_STEPS).contains(&raw.len())
        || !(1.0..=MAX_DISTANCE_M).contains(&official_distance_m)
    {
        return None;
    }
    let mut steps = Vec::with_capacity(raw.len());
    let mut total = 0.0;
    let mut geometry = Some(GeometryBudget::default());
    for row in raw {
        let distance_m = row.get("distance")?.as_f64()?;
        if !(0.0..=MAX_DISTANCE_M).contains(&distance_m) {
            return None;
        }
        if distance_m == 0.0 {
            // No duration/distance to assign to a marker. Continuity is still
            // checked directly between the positive-length steps on its sides.
            continue;
        }
        total += distance_m;
        let points = geometry
            .as_mut()
            .and_then(|budget| budget.read_step(row.get("polyline")?.as_str()?, distance_m));
        if points.is_none() {
            geometry = None;
        }
        steps.push(RoadStep {
            distance_m,
            is_highway: row.get("is_highway").and_then(Value::as_bool),
            points: points.unwrap_or_default(),
        });
    }
    if steps.is_empty()
        || (total - official_distance_m).abs() > (official_distance_m * 0.001).max(1.0)
    {
        return None;
    }
    if !geometry.is_some_and(|g| g.consistent_total(total)) {
        // Never route around a gap by drawing a line between points or POIs.
        for step in &mut steps {
            step.points = Vec::new();
        }
    }
    Some(RouteShape {
        steps,
        datum: SourceDatum::NioUnverified,
    })
}

// Only the observed syntax: decimal longitude,latitude pairs separated by ';'.
// Accommodate omitted trailing fractional zeros; no exponent, suffix or delta.
fn decimal(text: &str) -> Option<f64> {
    let (whole, fraction) = text.strip_prefix('-').unwrap_or(text).split_once('.')?;
    if !(1..=3).contains(&whole.len())
        || !(1..=6).contains(&fraction.len())
        || !whole
            .bytes()
            .chain(fraction.bytes())
            .all(|b| b.is_ascii_digit())
    {
        return None;
    }
    text.parse().ok()
}

fn point(text: &str) -> Option<RoadPoint> {
    let (lon, lat) = text.split_once(',')?;
    let lon = decimal(lon)?;
    let lat = decimal(lat)?;
    ((-180.0..=180.0).contains(&lon) && (-90.0..=90.0).contains(&lat))
        .then_some(RoadPoint { lat, lon })
}

// This chord-distance sanity check uses a spherical approximation on the
// unconverted source grid. It never substitutes for the official road length.
fn separation_m(a: RoadPoint, b: RoadPoint) -> f64 {
    let h = ((a.lat - b.lat).to_radians() * 0.5).sin().powi(2)
        + a.lat.to_radians().cos()
            * b.lat.to_radians().cos()
            * ((a.lon - b.lon).to_radians() * 0.5).sin().powi(2);
    2.0 * 6_371_008.8 * h.clamp(0.0, 1.0).sqrt().asin()
}

#[derive(Default)]
struct GeometryBudget {
    bytes: usize,
    point_count: usize,
    last: Option<RoadPoint>,
    gaps_m: f64,
    length_m: f64,
}

impl GeometryBudget {
    fn read_step(&mut self, text: &str, distance_m: f64) -> Option<Vec<RoadPoint>> {
        if text.len() > MAX_STEP_BYTES || text.len() > MAX_POLYLINE_BYTES - self.bytes {
            return None;
        }
        self.bytes += text.len();
        let mut points = Vec::new();
        let mut length_m = 0.0;
        for token in text.split(';') {
            if token.len() > 24
                || points.len() >= MAX_POINTS_PER_STEP
                || self.point_count >= MAX_POINTS
            {
                return None;
            }
            let p = point(token)?;
            if let Some(prev) = self.last {
                let gap_m = separation_m(prev, p);
                if points.is_empty() {
                    if gap_m > 3.0 {
                        return None;
                    }
                    self.gaps_m += gap_m;
                } else {
                    length_m += gap_m;
                }
            }
            self.last = Some(p);
            self.point_count += 1;
            points.push(p);
        }
        // Conservative structural checks, not surveyed accuracy guarantees.
        // Short steps may round to whole metres; coarse traces may be shorter.
        if length_m <= 0.0 || (length_m - distance_m).abs() > (0.35 * distance_m).max(3.0) {
            return None;
        }
        self.length_m += length_m;
        Some(points)
    }

    fn consistent_total(&self, total: f64) -> bool {
        self.gaps_m <= (0.01 * total).max(3.0)
            && (self.length_m - total).abs() <= (0.15 * total).max(3.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn steps() -> Value {
        json!([
            {"distance":111, "is_highway":true, "road_type":0, "status":2,
             "traffic_condition":[{"distance":111,"status":9,"geo_cnt":4}],
             "polyline":"123.000000,0.000000;123.000500,0.000000;123.001000,0.000000"},
            {"distance":111, "is_highway":false, "polyline":"123.001,0.0;123.0020,0.0"},
            {"distance":111, "road_type":1,"status":1,"polyline":"123.002,0.0;123.003,0.0"}
        ])
    }

    #[test]
    fn parses_one_plan_at_a_time_with_unverified_datum_and_tristate_flags() {
        let plan = json!({"route_id":"test", "steps":steps(), "card_steps":[{}]});
        let shape = parse_plan_steps(&plan, 333.0).unwrap();
        assert_eq!(shape, parse_plan_steps(&plan["steps"], 333.0).unwrap());
        assert_eq!(shape.datum, SourceDatum::NioUnverified);
        assert!(shape.has_geometry());
        assert_eq!(shape.steps.iter().map(|s| s.distance_m).sum::<f64>(), 333.0);
        assert_eq!(
            shape.steps.iter().map(|s| s.is_highway).collect::<Vec<_>>(),
            [Some(true), Some(false), None]
        );
        assert_eq!(
            shape.steps[0].points[1],
            RoadPoint {
                lat: 0.0,
                lon: 123.0005
            }
        );
        assert_eq!(shape.steps[0].points.last(), shape.steps[1].points.first());
        assert!(!format!("{shape:?}").contains("123.0005"));
        assert!(parse_plan_steps(&json!({"plans":[plan]}), 333.0).is_none());
    }

    #[test]
    fn omits_zero_markers_but_keeps_short_movements_and_checks_seams() {
        let mut raw = json!([
            {"distance":1,"polyline":"123.000000,0.000000;123.000009,0.000000"},
            {"distance":0,"polyline":"123.000009,0.000000"},
            {"distance":111,"polyline":"123.000009,0.000000;123.001009,0.000000"}
        ]);
        let shape = parse_plan_steps(&raw, 112.0).unwrap();
        assert_eq!(shape.steps.len(), 2);
        assert!(shape.has_geometry());
        raw[2]["polyline"] = json!("123.000999,0.000000;123.001999,0.000000");
        let shape = parse_plan_steps(&raw, 112.0).unwrap();
        assert!(!shape.has_geometry());
        assert!(shape.steps.iter().all(|s| s.points.is_empty()));
    }

    #[test]
    fn malformed_or_ambiguous_geometry_never_produces_a_partial_trace() {
        for poly in [
            json!(null),
            json!([[123, 0]]),
            json!("encoded"),
            json!("0.0,123.001;0.0,123.002"),
            json!("123.001,0.0"),
            json!("123.001,0.0;123.001,0.0"),
            json!("123.001,0.0;123.800,0.0"),
            json!("123.001,0.0;123.002,0.0;"),
            json!("123.001,0.0;NaN,0.0"),
            json!("123.001,0.0;123.002e0,0.0"),
            json!("123.001,0.0;123.002,91.0"),
            json!("123.001,0.0;181.0,0.0"),
            json!("123.001,0.0;123.002,0.0,0.0"),
        ] {
            let mut raw = steps();
            raw[1]["polyline"] = poly;
            raw[1]["is_highway"] = json!(1);
            let shape = parse_plan_steps(&raw, 333.0).unwrap();
            assert_eq!(shape.steps[1].is_highway, None);
            assert!(shape.steps.iter().all(|s| s.points.is_empty()));
        }
    }

    #[test]
    fn rejects_bad_totals_or_rows_without_rejecting_other_alternatives() {
        let plans = json!([{"steps":[{"distance":111},{"distance":-1}]}, {"steps":steps()}]);
        assert!(parse_plan_steps(&plans[0], 110.0).is_none());
        assert!(parse_plan_steps(&plans[1], 333.0).is_some());
        for raw in [
            json!([]),
            json!([{}]),
            json!([{"distance":"333"}]),
            json!([{"distance":0}]),
            json!([{"distance":10000001}]),
        ] {
            assert!(parse_plan_steps(&raw, 333.0).is_none());
        }
        for distance in [0.0, f64::NAN, f64::INFINITY, 335.0] {
            assert!(parse_plan_steps(&steps(), distance).is_none());
        }
        assert!(parse_plan_steps(&steps(), 333.5).is_some());
    }

    #[test]
    fn caps_steps_bytes_and_points_before_forwarding_any_geometry() {
        let mut raw = steps();
        raw[0]["polyline"] = json!("x".repeat(MAX_STEP_BYTES + 1));
        assert!(!parse_plan_steps(&raw, 333.0).unwrap().has_geometry());
        let too_many = Value::Array(vec![json!({"distance":1}); MAX_STEPS + 1]);
        assert!(parse_plan_steps(&too_many, (MAX_STEPS + 1) as f64).is_none());

        let line = "123.000000,0.000000;123.001000,0.000000";
        let mut budget = GeometryBudget {
            bytes: MAX_POLYLINE_BYTES - 1,
            ..Default::default()
        };
        assert!(budget.read_step(line, 111.0).is_none());
        let mut budget = GeometryBudget {
            point_count: MAX_POINTS - 1,
            ..Default::default()
        };
        assert!(budget.read_step(line, 111.0).is_none());
        let huge = "123.000000,0.000000;".repeat(MAX_POINTS_PER_STEP) + "123.001000,0.000000";
        assert!(GeometryBudget::default().read_step(&huge, 111.0).is_none());
    }
}
