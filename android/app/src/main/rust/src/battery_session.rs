use jni::{
    JNIEnv,
    objects::{JLongArray, JObject},
    sys::{jint, jlong},
};

const MAX_REMAINING_MINUTES: i32 = 12 * 60;
const MS_PER_MINUTE: f64 = 60_000.0;
const INSUFFICIENT_DRAIN: jint = -1;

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

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatterySession_remainingMinutes(
    env: JNIEnv,
    _: JObject,
    observations: JLongArray,
    last_received: jlong,
    age: jlong,
    level: jint,
    min_span: jlong,
) -> jint {
    crate::jni_or(env, INSUFFICIENT_DRAIN, |env| {
        let len = env.get_array_length(&observations)? as usize;
        if !len.is_multiple_of(2) {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Expected battery observation timestamp/level pairs",
            )?;
            return Ok(INSUFFICIENT_DRAIN);
        }
        let mut packed = vec![0; len];
        env.get_long_array_region(&observations, 0, &mut packed)?;
        let (points, _) = packed.as_chunks::<2>();
        Ok(
            remaining_minutes(points, last_received, age, level, min_span)
                .unwrap_or(INSUFFICIENT_DRAIN),
        )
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
