//! A point in time supplied by the platform.
//!
//! `std::time::Instant` does not work on `wasm32-unknown-unknown`, and input events carry their own
//! timestamps anyway. The engine therefore never reads a clock: every caller passes the time in.

use std::time::Duration;

/// A monotonic point in time, measured from an arbitrary origin chosen by the platform.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Instant(Duration);

impl Instant {
    /// Create from milliseconds, the unit used by browser and Android input events.
    ///
    /// Values that are negative or not finite are treated as zero.
    pub fn from_millis_f64(millis: f64) -> Self {
        Self(Duration::try_from_secs_f64(millis / 1000.0).unwrap_or(Duration::ZERO))
    }

    /// The time elapsed since an earlier point, or zero if `earlier` is later than `self`.
    pub fn duration_since(&self, earlier: Self) -> Duration {
        self.0.saturating_sub(earlier.0)
    }
}

impl std::ops::Add<Duration> for Instant {
    type Output = Self;

    fn add(self, rhs: Duration) -> Self::Output {
        Self(self.0.saturating_add(rhs))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn converts_and_subtracts() {
        let a = Instant::from_millis_f64(1000.5);
        let b = Instant::from_millis_f64(1004.75);
        assert_eq!(b.duration_since(a), Duration::from_micros(4250));
        assert_eq!(a.duration_since(b), Duration::ZERO);
    }

    #[test]
    fn invalid_input_is_zero() {
        for millis in [-1.0, f64::NAN, f64::INFINITY] {
            assert_eq!(Instant::from_millis_f64(millis), Instant::default());
        }
    }
}
