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

fn remaining_minutes(
    points: &[[i64; 2]],
    last_received: i64,
    age: i64,
    level: i32,
    min_span: i64,
) -> Option<i32> {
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
    if !remaining_ms.is_finite() || remaining_ms > f64::from(MAX_REMAINING_MINUTES) * MS_PER_MINUTE
    {
        return None;
    }
    let minutes = ((remaining_ms / MS_PER_MINUTE) as i32).min(MAX_REMAINING_MINUTES);
    Some(minutes / 5 * 5)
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
    let outcome = if points.len() < 4 || duration < min_span {
        COLLECTING
    } else {
        remaining_minutes(points, last_received, age, level, min_span).unwrap_or(INSUFFICIENT_DRAIN)
    };
    (i64::from(outcome) << 33)
        | (i64::from(append_endpoint) << 32)
        | i64::from(observed_minutes as u32)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySession_projectDischarge(
    env: JNIEnv,
    _: JObject,
    observations: JLongArray,
    last_received: jlong,
    age: jlong,
    level: jint,
    min_span: jlong,
    limit: jint,
) -> jlong {
    let fallback = i64::from(COLLECTING) << 33;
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn allows_exactly_twelve_hours_and_rejects_longer_projections() {
        let mut points = [[0, 84], [900_000, 83], [1_800_000, 82], [2_700_000, 81]];
        assert_eq!(
            remaining_minutes(&points, 2_700_000, 0, 81, 900_000),
            Some(720)
        );
        points[3][0] += 1;
        assert_eq!(remaining_minutes(&points, 2_700_001, 0, 81, 900_000), None);
    }
}
