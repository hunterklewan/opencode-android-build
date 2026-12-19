// Adapted from jekooo/opencode-infinite 9b876904. Only WARP registration is paused.
use std::time::{Duration, Instant};

#[derive(Default)]
pub(crate) struct Backoff(Option<Instant>);
impl Backoff {
    pub(crate) fn remaining(&self, now: Instant) -> u64 {
        self.0.map_or(0, |until| until.saturating_duration_since(now).as_millis().div_ceil(1000) as u64)
    }
    pub(crate) fn observe(&mut self, status: u16, retry: Option<&str>, now: Instant) {
        if status == 429 {
            let seconds = retry.and_then(|v| v.trim().parse::<u32>().ok()).unwrap_or(0).max(900);
            self.0 = now.checked_add(Duration::from_secs(seconds.into()));
        }
    }
}
#[test]
fn respects_rate_limits() {
    let mut b = Backoff::default();
    let now = Instant::now();
    b.observe(500, None, now);
    assert_eq!(b.remaining(now), 0);
    b.observe(429, Some("bad"), now);
    assert_eq!(b.remaining(now), 900);
    assert_eq!(b.remaining(now + Duration::from_millis(899999)), 1);
    assert_eq!(b.remaining(now + Duration::from_secs(900)), 0);
    b.observe(429, Some("1800"), now);
    assert_eq!(b.remaining(now), 1800);
}
