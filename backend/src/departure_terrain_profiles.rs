//! Small derived-profile cache; no raw raster, precise points, query paths,
//! departure/weather data or public-facing keys. Bounds are process-wide.

use std::{
    collections::VecDeque,
    sync::{Arc, Mutex, OnceLock},
    time::{Duration, Instant},
};

const BYTE_LIMIT: usize = 8 * 1024 * 1024;
const MAX_ENTRIES: usize = 1024;
const MAX_SEGMENTS: usize = 256;
const TTL: Duration = Duration::from_secs(30 * 60);

type Key = [u8; 32];
type Values = Arc<[f32]>;

struct Entry {
    key: Key,
    expires: Instant,
    values: Values,
}
impl Entry {
    fn charge(&self) -> usize {
        size_of::<Self>() + 2 * size_of::<usize>() + size_of_val(self.values.as_ref())
    }
}

#[derive(Default)]
struct Profiles {
    entries: VecDeque<Entry>,
    bytes: usize,
}

impl Profiles {
    fn prune(&mut self, now: Instant) {
        self.entries.retain(|p| {
            if p.expires <= now {
                self.bytes -= p.charge();
                false
            } else {
                true
            }
        });
    }

    fn get(&mut self, key: Key, count: usize, now: Instant) -> Option<Values> {
        self.prune(now);
        let i = self
            .entries
            .iter()
            .position(|p| p.key == key && p.values.len() == count)?;
        let p = self.entries.remove(i)?;
        let values = p.values.clone();
        self.entries.push_back(p);
        Some(values)
    }

    fn remember(&mut self, key: Key, values: &[Option<f64>], now: Instant) {
        if values.is_empty()
            || values.len() > MAX_SEGMENTS
            || !values.iter().flatten().any(|v| v.is_finite())
            || values
                .iter()
                .flatten()
                .any(|v| !v.is_finite() || v.abs() > 100_000.0)
        {
            return;
        }
        let p = Entry {
            key,
            expires: now + TTL,
            values: values
                .iter()
                .map(|v| v.map_or(f32::NAN, |x| x as f32))
                .collect(),
        };
        let charge = p.charge();
        self.prune(now);
        if let Some(i) = self.entries.iter().position(|e| e.key == key)
            && let Some(old) = self.entries.remove(i)
        {
            self.bytes -= old.charge();
        }
        while self.entries.len() >= MAX_ENTRIES || self.bytes + charge > BYTE_LIMIT {
            let Some(old) = self.entries.pop_front() else {
                return;
            };
            self.bytes -= old.charge();
        }
        self.bytes += charge;
        self.entries.push_back(p);
    }
}

fn cache() -> &'static Mutex<Profiles> {
    static CACHE: OnceLock<Mutex<Profiles>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(Profiles::default()))
}

pub(crate) fn cached_profile(key: Key, count: usize) -> Option<Values> {
    cache().lock().ok()?.get(key, count, Instant::now())
}

pub(crate) fn cache_profile(key: Key, values: &[Option<f64>]) {
    if let Ok(mut guard) = cache().lock() {
        guard.remember(key, values, Instant::now());
    }
}

pub(crate) fn prune_profiles() {
    if let Ok(mut guard) = cache().lock() {
        guard.prune(Instant::now());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn compact_missing_deltas_are_not_zero() {
        let mut c = Profiles::default();
        let now = Instant::now();
        c.remember([1; 32], &[Some(3.25), None, Some(0.0)], now);
        let v = c.get([1; 32], 3, now).unwrap();
        assert_eq!(v[0], 3.25);
        assert!(v[1].is_nan());
        assert_eq!(v[2], 0.0);
        assert!(c.get([1; 32], 2, now).is_none());
        assert!(c.get([2; 32], 3, now).is_none());
    }

    #[test]
    fn expiration_does_not_extend_on_reads_and_limits_prevent_unbounded_growth() {
        let mut c = Profiles::default();
        let now = Instant::now();
        for i in 0..=MAX_ENTRIES {
            let mut key = [0; 32];
            key[..8].copy_from_slice(&(i as u64).to_be_bytes());
            c.remember(key, &[Some(1.0); MAX_SEGMENTS], now);
        }
        assert_eq!(c.entries.len(), MAX_ENTRIES);
        assert!(c.bytes <= BYTE_LIMIT);
        assert!(c.get([0; 32], MAX_SEGMENTS, now).is_none());
        c.prune(now + TTL);
        assert!(c.entries.is_empty());
        assert_eq!(c.bytes, 0);
    }

    #[test]
    fn does_not_cache_failed_provider_or_invalid_values() {
        let mut c = Profiles::default();
        let now = Instant::now();
        for bad in [&[None, None][..], &[Some(1.), Some(f64::NAN)][..]] {
            c.remember([0; 32], bad, now);
        }
        c.remember([0; 32], &[Some(1.); MAX_SEGMENTS + 1], now);
        assert!(c.entries.is_empty());
    }
}
