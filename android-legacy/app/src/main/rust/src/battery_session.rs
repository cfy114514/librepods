use jni::{
    JNIEnv,
    objects::{JLongArray, JObject},
    sys::{JNI_FALSE, jboolean, jint, jlong},
};

const MAX_REMAINING_MINUTES: i32 = 12 * 60;
const MS_PER_MINUTE: f64 = 60_000.0;
const COLLECTING: i32 = -1;
const INSUFFICIENT_DRAIN: i32 = -2;

const READING_UNCHANGED: jint = 0;
const READING_DISCHARGING: jint = 1;
const READING_CHARGING: jint = 2;
const READING_UNAVAILABLE: jint = 3;
const RESET_HISTORY: jint = 1 << 2;
const APPEND_SAMPLE: jint = 1 << 3;
const SIDE_DECISION_BITS: u32 = 4;

struct SideHistory {
    received_at: i64,
    level: i32,
    observation_at: i64,
    observation_level: i32,
}

impl SideHistory {
    fn reduce(
        self,
        received: i64,
        level: i32,
        status: i32,
        duplicate: bool,
        max_gap: i64,
        sample_interval: i64,
    ) -> jint {
        if self.received_at >= 0 && received <= self.received_at {
            return READING_UNCHANGED;
        }
        if duplicate || !(0..=100).contains(&level) {
            return READING_UNAVAILABLE | RESET_HISTORY;
        }
        match status {
            1 | 5 => return READING_CHARGING | RESET_HISTORY, // Charging or optimized charging.
            2 => {}
            _ => return READING_UNAVAILABLE | RESET_HISTORY,
        }
        let reset = self.received_at >= 0 && received.wrapping_sub(self.received_at) > max_gap
            || self.level >= 0 && !(self.level - 10..=self.level).contains(&level);
        let append = reset
            || self.observation_at < 0
            || self.observation_level != level
            || received.wrapping_sub(self.observation_at) >= sample_interval;
        let reset_flag = if reset { RESET_HISTORY } else { 0 };
        let append_flag = if append { APPEND_SAMPLE } else { 0 };
        READING_DISCHARGING | reset_flag | append_flag
    }

    fn reduce_reported(
        self,
        received: jlong,
        level: jint,
        status: jint,
        count: jint,
        max_gap: jlong,
        sample_interval: jlong,
    ) -> jint {
        if count == 0 {
            return READING_UNCHANGED;
        }
        self.reduce(received, level, status, count > 1, max_gap, sample_interval)
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySessionReceipt_reduce(
    _: JNIEnv,
    _: JObject,
    last_received: jlong,
    previous_level: jint,
    observation_at: jlong,
    observation_level: jint,
    received: jlong,
    level: jint,
    status: jint,
    duplicate: jboolean,
    max_gap: jlong,
    sample_interval: jlong,
) -> jint {
    SideHistory {
        received_at: last_received,
        level: previous_level,
        observation_at,
        observation_level,
    }
    .reduce(
        received,
        level,
        status,
        duplicate != JNI_FALSE,
        max_gap,
        sample_interval,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySessionReceipt_reduceBoth(
    _: JNIEnv,
    _: JObject,
    received: jlong,
    max_gap: jlong,
    sample_interval: jlong,
    left_receipt: jlong,
    left_level: jint,
    left_sample_at: jlong,
    left_sample_level: jint,
    left_count: jint,
    left_received_level: jint,
    left_received_status: jint,
    right_receipt: jlong,
    right_level: jint,
    right_sample_at: jlong,
    right_sample_level: jint,
    right_count: jint,
    right_received_level: jint,
    right_received_status: jint,
) -> jint {
    let left = SideHistory {
        received_at: left_receipt,
        level: left_level,
        observation_at: left_sample_at,
        observation_level: left_sample_level,
    }
    .reduce_reported(
        received,
        left_received_level,
        left_received_status,
        left_count,
        max_gap,
        sample_interval,
    );
    let right = SideHistory {
        received_at: right_receipt,
        level: right_level,
        observation_at: right_sample_at,
        observation_level: right_sample_level,
    }
    .reduce_reported(
        received,
        right_received_level,
        right_received_status,
        right_count,
        max_gap,
        sample_interval,
    );
    left | (right << SIDE_DECISION_BITS)
}

fn remaining_ms(
    points: &[[i64; 2]],
    last_received: i64,
    age: i64,
    level: i32,
    min_span: i64,
) -> Option<f64> {
    // Integer percentages have quantization error. The +2 allowance on the fastest sufficiently
    // observed suffix makes this a cautious extrapolation.
    let mut fastest_percent_per_ms = 0.0_f64;
    let mut drops = 0;
    for (index, pair) in points.windows(2).enumerate().rev() {
        let [observed_at, observed_level] = pair[0];
        let observed_level = observed_level as i32;
        if observed_level > pair[1][1] as i32 {
            drops += 1;
        }
        let span = last_received.wrapping_sub(observed_at);
        let decline = observed_level.wrapping_sub(level);
        if points.len() - index >= 4 && span >= min_span && decline >= 3 && drops >= 3 {
            fastest_percent_per_ms =
                fastest_percent_per_ms.max(f64::from(decline.wrapping_add(2)) / span as f64);
        }
    }
    if fastest_percent_per_ms <= 0.0 {
        return None;
    }

    let remaining_ms =
        (f64::from(level.wrapping_sub(1).max(0)) / fastest_percent_per_ms - age as f64).max(0.0);
    remaining_ms.is_finite().then_some(remaining_ms)
}

// Both JVM clients use the same display bands. For the current app, carry
// the first whole millisecond that could change the label alongside it.
// Admission still expires each report after five minutes on the JVM.
const DISPLAY_SHIFT: u32 = 53;
const NEXT_SHIFT: u32 = 33;
const MAX_DELAY: u32 = (1 << (DISPLAY_SHIFT - NEXT_SHIFT)) - 1;
const COLLECTING_WORD: i64 = (COLLECTING as i64) << DISPLAY_SHIFT;

fn display_band(remaining: Option<f64>) -> (i32, u32) {
    let Some(ms) = remaining else {
        return (INSUFFICIENT_DRAIN, 0);
    };
    let cap = f64::from(MAX_REMAINING_MINUTES) * MS_PER_MINUTE;
    if ms > cap {
        let until_cap = (ms - cap).ceil() as u32;
        return (INSUFFICIENT_DRAIN, until_cap.min(MAX_DELAY));
    }
    let minutes = (ms / MS_PER_MINUTE) as i32 / 5 * 5;
    if minutes == 0 {
        return (0, 0);
    }
    // Exactly five minutes is still displayed as five minutes.
    let delay = (ms - f64::from(minutes) * MS_PER_MINUTE) as u32 + 1;
    (minutes, delay)
}

fn project_discharge(
    retained: &mut Vec<[i64; 2]>,
    last_received: i64,
    age: i64,
    level: i32,
    min_span: i64,
    limit: usize,
) -> i64 {
    // An unchanged report can be too recent to retain, while still ending a real trend.
    let append_endpoint = retained
        .last()
        .is_some_and(|point| point[0] < last_received);
    let points = if append_endpoint {
        retained.push([last_received, level.into()]);
        &retained[retained.len().saturating_sub(limit)..]
    } else {
        retained
    };
    let duration = points
        .first()
        .map_or(0, |point| last_received.wrapping_sub(point[0]));
    let observed_minutes = (duration / 60_000).min(i64::from(i32::MAX)) as i32;
    let (outcome, delay) = if points.len() < 4 || duration < min_span {
        (COLLECTING, 0)
    } else {
        display_band(remaining_ms(points, last_received, age, level, min_span))
    };
    (i64::from(outcome) << DISPLAY_SHIFT)
        | (i64::from(delay) << NEXT_SHIFT)
        | (i64::from(append_endpoint) << 32)
        | i64::from(observed_minutes as u32)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySession_projectDischarge(
    env: JNIEnv,
    receiver: JObject,
    observations: JLongArray,
    last_received: jlong,
    age: jlong,
    level: jint,
    min_span: jlong,
    limit: jint,
) -> jlong {
    let timed = timed_discharge(
        env, receiver, observations, last_received, age, level, min_span, limit,
    );
    legacy_projection(timed)
}

// Legacy consumers expect the signed minutes just above the endpoint bit.
fn legacy_projection(timed: i64) -> i64 {
    ((timed >> DISPLAY_SHIFT) << NEXT_SHIFT) | (timed & ((1 << NEXT_SHIFT) - 1))
}

#[unsafe(export_name = "Java_me_kavishdevar_librepods_data_NativeBatterySession_timedDischarge")]
pub extern "system" fn timed_discharge(
    env: JNIEnv,
    _: JObject,
    observations: JLongArray,
    last_received: jlong,
    age: jlong,
    level: jint,
    min_span: jlong,
    limit: jint,
) -> jlong {
    let fallback = COLLECTING_WORD;
    crate::jni_or(env, fallback, |env| {
        let len = env.get_array_length(&observations)? as usize;
        if !len.is_multiple_of(2) {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Expected battery observation timestamp/level pairs",
            )?;
            return Ok(fallback);
        }
        let count = len / 2;
        let mut points = Vec::with_capacity(count + 1);
        points.resize(count, [0; 2]);
        env.get_long_array_region(&observations, 0, points.as_flattened_mut())?;
        Ok(project_discharge(
            &mut points,
            last_received,
            age,
            level,
            min_span,
            limit as usize,
        ))
    })
}

// BatterySessionPartState ordinals from the JVM snapshot.
const PART_CHARGING: jint = 2;
const PART_UNAVAILABLE: jint = 3;
const PART_CLOCK_CHANGED: jint = 4;

// Nonzero values match BatterySessionEstimateState ordinals on the JVM.
#[cfg_attr(test, derive(Debug, PartialEq, Eq))]
#[repr(i32)]
enum DisplayAdmission {
    Project = 0,
    Waiting = 1,
    Charging = 2,
    Unavailable = 3,
    Stale = 4,
    ClockChanged = 5,
}

fn admit_side(
    now: i64,
    max_gap: i64,
    part_state: jint,
    received: Option<i64>,
    has_level: bool,
) -> DisplayAdmission {
    if now < 0 || received.is_some_and(|time| time < 0 || time > now) {
        return DisplayAdmission::ClockChanged;
    }
    let Some(received) = received else {
        return if part_state == PART_CLOCK_CHANGED {
            DisplayAdmission::ClockChanged
        } else {
            DisplayAdmission::Waiting
        };
    };
    if now - received > max_gap {
        DisplayAdmission::Stale
    } else if part_state == PART_UNAVAILABLE {
        DisplayAdmission::Unavailable
    } else if !has_level {
        DisplayAdmission::Waiting
    } else if part_state == PART_CHARGING {
        DisplayAdmission::Charging
    } else {
        DisplayAdmission::Project
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySession_admitSides(
    _: JNIEnv,
    _: JObject,
    now: jlong,
    max_gap: jlong,
    left_state: jint,
    left_received: jlong,
    left_has_receipt: jboolean,
    left_has_level: jboolean,
    right_state: jint,
    right_received: jlong,
    right_has_receipt: jboolean,
    right_has_level: jboolean,
) -> jint {
    let left = admit_side(
        now,
        max_gap,
        left_state,
        (left_has_receipt != JNI_FALSE).then_some(left_received),
        left_has_level != JNI_FALSE,
    );
    let right = admit_side(
        now,
        max_gap,
        right_state,
        (right_has_receipt != JNI_FALSE).then_some(right_received),
        right_has_level != JNI_FALSE,
    );
    left as jint | ((right as jint) << 4)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unknown_timestamps_never_alias_negative_or_future_timestamps() {
        use DisplayAdmission::*;
        let gap = 300_000;
        assert_eq!(
            admit_side(-1, gap, PART_CHARGING, None, false),
            ClockChanged
        );
        assert_eq!(admit_side(0, gap, PART_UNAVAILABLE, None, true), Waiting);
        assert_eq!(
            admit_side(0, gap, PART_CLOCK_CHANGED, None, true),
            ClockChanged
        );
        assert_eq!(
            admit_side(0, gap, PART_UNAVAILABLE, Some(i64::MIN), true),
            ClockChanged
        );
        assert_eq!(
            admit_side(0, gap, PART_UNAVAILABLE, Some(1), true),
            ClockChanged
        );
    }

    #[test]
    fn stale_readings_precede_part_status_and_age_at_the_limit_is_valid() {
        use DisplayAdmission::*;
        let gap = 300_000;
        let now = i64::MAX;
        let fresh = Some(now - gap);
        assert_eq!(
            admit_side(now, gap, PART_UNAVAILABLE, Some(0), false),
            Stale
        );
        assert_eq!(
            admit_side(now, gap, PART_UNAVAILABLE, fresh, false),
            Unavailable
        );
        assert_eq!(admit_side(now, gap, PART_CHARGING, fresh, false), Waiting);
        assert_eq!(admit_side(now, gap, PART_CHARGING, fresh, true), Charging);
        assert_eq!(
            admit_side(now, gap, PART_CLOCK_CHANGED, fresh, true),
            Project
        );
    }

    #[test]
    fn allows_exactly_twelve_hours_and_rejects_longer_projections() {
        let mut points = [[0, 84], [900_000, 83], [1_800_000, 82], [2_700_000, 81]];
        assert_eq!(
            display_band(remaining_ms(&points, 2_700_000, 0, 81, 900_000)),
            (720, 1)
        );
        points[3][0] += 1;
        assert_eq!(
            display_band(remaining_ms(&points, 2_700_001, 0, 81, 900_000)),
            (INSUFFICIENT_DRAIN, 16)
        );
    }

    #[test]
    fn reported_deadline_is_the_first_visible_change_at_every_five_minute_boundary() {
        let original = |ms: f64| {
            if ms > 43_200_000.0 {
                INSUFFICIENT_DRAIN
            } else {
                (ms.max(0.0) / MS_PER_MINUTE) as i32 / 5 * 5
            }
        };
        assert_eq!(display_band(None), (INSUFFICIENT_DRAIN, 0));
        for band in 0..=145 {
            for offset in [-1.0, -0.25, 0.0, 0.25, 1.0, 88_343.75, 299_999.99] {
                let ms = (f64::from(band) * 300_000.0 + offset).max(0.0);
                let (shown, delay) = display_band(Some(ms));
                assert_eq!(shown, original(ms));
                if delay == 0 {
                    assert!(ms < 300_000.0);
                } else {
                    let edge = ms - f64::from(delay);
                    assert_eq!(shown, original(edge + 1.0));
                    assert_ne!(shown, original(edge));
                }
            }
        }
    }

    #[test]
    fn legacy_projection_preserves_signed_results_and_endpoint_at_any_delay() {
        for result in [COLLECTING, INSUFFICIENT_DRAIN, 0, 5, 255, 720] {
            for delay in [0, 1, 300_000, MAX_DELAY] {
                for low in [0, 1, 1 << 32, (1 << 33) - 1] {
                    let timed = (i64::from(result) << DISPLAY_SHIFT)
                        | (i64::from(delay) << NEXT_SHIFT)
                        | low;
                    assert_eq!(legacy_projection(timed), (i64::from(result) << 33) | low);
                }
            }
        }
    }
}
