//! Explicit coordinate-basis handling for a read-only departure forecast.
//! A valid pair/range does not identify its datum. No implicit GCJ-to-WGS switch.
use std::f64::consts::PI;

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub enum NioDatum {
    #[default]
    Unverified,
    /// A caller or route provider explicitly identifies this coordinate basis.
    Wgs84,
    /// Approximate inverse, enabled only by explicit deployment configuration.
    Gcj02Cn,
}

#[derive(Clone, Copy, Debug)]
pub struct Wgs84Point {
    pub lat: f64,
    pub lon: f64,
}

impl NioDatum {
    pub fn from_config(raw: Option<&str>) -> Self {
        match raw.map(str::trim) {
            Some(s) if s.eq_ignore_ascii_case("wgs84") => Self::Wgs84,
            Some(s) if s.eq_ignore_ascii_case("gcj02_cn") => Self::Gcj02Cn,
            _ => Self::Unverified,
        }
    }

    pub fn from_env() -> Self {
        Self::from_config(std::env::var("NIO_DEPARTURE_NIO_CRS").ok().as_deref())
    }

    pub fn label(self) -> &'static str {
        match self {
            Self::Unverified => "unverified",
            Self::Wgs84 => "declared_wgs84",
            Self::Gcj02Cn => "configured_gcj02_inverse_approx",
        }
    }
}

fn sane(lat: f64, lon: f64) -> bool {
    (-90. ..=90.).contains(&lat) && (-180. ..=180.).contains(&lon)
}

pub fn to_wgs84(lat: f64, lon: f64, basis: NioDatum) -> Option<(f64, f64)> {
    normalize(lat, lon, basis).map(|point| (point.lat, point.lon))
}

pub fn normalize(lat: f64, lon: f64, basis: NioDatum) -> Option<Wgs84Point> {
    if !sane(lat, lon) {
        return None;
    }
    match basis {
        NioDatum::Unverified => None,
        NioDatum::Wgs84 => Some(Wgs84Point { lat, lon }),
        NioDatum::Gcj02Cn => {
            // This is a coarse screening box, not a jurisdiction polygon. The config
            // is intended only for a verified mainland route feed. Out-of-box values
            // do not silently pass through. No claiming verification outside tests.
            if !((18. ..=54.).contains(&lat) && (73. ..=135.).contains(&lon)) {
                return None;
            }
            let (mut a, mut o) = (lat, lon);
            for _ in 0..8 {
                let (predicted_lat, predicted_lon) = approximate_forward(a, o)?;
                let (de_lat, de_lon) = (predicted_lat - lat, predicted_lon - lon);
                a -= de_lat;
                o -= de_lon;
                if de_lat.abs().max(de_lon.abs()) < 1e-8 {
                    return sane(a, o).then_some(Wgs84Point { lat: a, lon: o });
                }
            }
            None
        }
    }
}

// Standard approximate forward displacement; used only to solve the inverse.
fn approximate_forward(lat: f64, lon: f64) -> Option<(f64, f64)> {
    let x = lon - 105.;
    let y = lat - 35.;
    let two_thirds = 2. / 3.;
    let shared = (20. * (6. * x * PI).sin() + 20. * (2. * x * PI).sin()) * two_thirds;
    let dlat = -100.
        + 2. * x
        + 3. * y
        + 0.2 * y * y
        + 0.1 * x * y
        + 0.2 * x.abs().sqrt()
        + shared
        + two_thirds * (20. * (y * PI).sin() + 40. * (y * PI / 3.).sin())
        + two_thirds * (160. * (y * PI / 12.).sin() + 320. * (y * PI / 30.).sin());
    let dlon = 300.
        + x
        + 2. * y
        + 0.1 * x * x
        + 0.1 * x * y
        + 0.1 * x.abs().sqrt()
        + shared
        + two_thirds * (20. * (x * PI).sin() + 40. * (x * PI / 3.).sin())
        + two_thirds * (150. * (x * PI / 12.).sin() + 300. * (x * PI / 30.).sin());
    let a = 6378245.;
    let ee = 0.006693421622965943;
    let lat_r = lat.to_radians();
    let base = 1. - ee * lat_r.sin().powi(2);
    let h = base.sqrt();
    let u = lat + dlat.to_degrees() / (a * (1. - ee) / (base * h));
    let v = lon + dlon.to_degrees() / (a * lat_r.cos() / h);
    (sane(u, v) && (u - lat).abs() < 0.05 && (v - lon).abs() < 0.05).then_some((u, v))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn default_and_unknown_configuration_cannot_go_to_weather_or_elevation() {
        assert_eq!(NioDatum::from_config(None), NioDatum::Unverified);
        assert_eq!(NioDatum::from_config(Some("tencent")), NioDatum::Unverified);
        assert!(to_wgs84(39.98, 116.30, NioDatum::Unverified).is_none());
    }
    #[test]
    fn explicit_wgs_is_identity_but_swapped_or_invalid_axes_fail() {
        assert_eq!(
            to_wgs84(39.98, 116.3, NioDatum::Wgs84),
            Some((39.98, 116.3))
        );
        assert!(to_wgs84(116.3, 39.98, NioDatum::Wgs84).is_none());
        assert!(to_wgs84(f64::NAN, 116.3, NioDatum::Wgs84).is_none());
    }
    #[test]
    fn configured_gcj_beijing_sample_and_inverse_round_trip() {
        let basis = NioDatum::from_config(Some("GCJ02_CN"));
        let (lat, lon) = to_wgs84(39.98411, 116.3079, basis).unwrap();
        assert!((lat - 39.9827).abs() < 0.001);
        assert!((lon - 116.3016).abs() < 0.001);
        let (back_a, back_o) = approximate_forward(lat, lon).unwrap();
        assert!((back_a - 39.98411).abs() < 1e-8 && (back_o - 116.3079).abs() < 1e-8);
    }
    #[test]
    fn configured_gcj_is_not_a_global_noop() {
        assert!(to_wgs84(48.86, 2.35, NioDatum::Gcj02Cn).is_none());
    }
}
