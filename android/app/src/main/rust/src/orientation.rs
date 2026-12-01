//! Calibrate the two usable orientation axes, then publish motion from the next sample on.
use jni::{
    JNIEnv,
    objects::{JFloatArray, JObject},
    sys::{JNI_FALSE, JNI_TRUE, jboolean},
};
use std::sync::Mutex;

const SAMPLES: u8 = 10;
const OFFSET: i32 = 5500;

enum Calibration {
    Collecting { count: u8, sums: [i64; 2] },
    Ready([i32; 2]),
}

impl Calibration {
    const EMPTY: Self = Self::Collecting {
        count: 0,
        sums: [0, 0],
    };

    fn sample(&mut self, o2: i32, o3: i32, vertical: i32, horizontal: i32) -> Option<[f32; 4]> {
        let o2 = o2.wrapping_add(OFFSET);
        let o3 = o3.wrapping_add(OFFSET);
        match self {
            Self::Collecting { count, sums } => {
                sums[0] += i64::from(o2);
                sums[1] += i64::from(o3);
                *count += 1;
                if *count == SAMPLES {
                    // JVM roundToInt chooses the larger integer at a tie, including negative ties.
                    let n = i64::from(SAMPLES);
                    *self = Self::Ready(sums.map(|sum| (sum + n / 2).div_euclid(n) as i32));
                }
                None
            }
            Self::Ready([neutral2, neutral3]) => {
                let delta2 = o2.wrapping_sub(*neutral2);
                let delta3 = o3.wrapping_sub(*neutral3);
                let degrees = |value: i32| value as f32 / 2.0 / 32000.0 * 180.0;
                Some([
                    degrees(delta2.wrapping_add(delta3)),
                    degrees(delta2.wrapping_sub(delta3)),
                    vertical as f32,
                    horizontal as f32,
                ])
            }
        }
    }
}

static CALIBRATION: Mutex<Calibration> = Mutex::new(Calibration::EMPTY);

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeHeadOrientation_reset(
    _env: JNIEnv,
    _this: JObject,
) {
    *CALIBRATION.lock().unwrap_or_else(|e| e.into_inner()) = Calibration::EMPTY;
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeHeadOrientation_sample(
    mut env: JNIEnv,
    _this: JObject,
    o2: i32,
    o3: i32,
    vertical: i32,
    horizontal: i32,
    output: JFloatArray,
) -> jboolean {
    let motion = CALIBRATION
        .lock()
        .unwrap_or_else(|e| e.into_inner())
        .sample(o2, o3, vertical, horizontal);
    let Some(values) = motion else {
        return JNI_FALSE;
    };
    if let Err(error) = env.set_float_array_region(&output, 0, &values) {
        crate::report_jni(&mut env, error);
        return JNI_FALSE;
    }
    JNI_TRUE
}

#[cfg(test)]
mod tests {
    use super::Calibration;

    #[test]
    fn calibration_rounds_both_signs_half_up_and_publishes_on_sample_eleven() {
        let mut calibration = Calibration::EMPTY;
        for i in 0..10 {
            let (o2, o3) = if i < 5 {
                (-5501, -5499)
            } else {
                (-5500, -5500)
            };
            assert_eq!(calibration.sample(o2, o3, 10, -10), None);
        }
        assert_eq!(
            calibration.sample(-5500, -5499, 10, -10),
            Some([0.0, 0.0, 10.0, -10.0])
        );
    }

    #[test]
    fn overflowing_axes_wrap_before_conversion_to_degrees() {
        let mut calibration = Calibration::EMPTY;
        for _ in 0..10 {
            calibration.sample(0, 0, 0, 0);
        }
        let [pitch, yaw, ..] = calibration.sample(i32::MAX, 1, 0, 0).unwrap();
        assert_eq!(pitch, i32::MIN as f32 / 2.0 / 32000.0 * 180.0);
        assert_eq!(yaw, (i32::MAX - 1) as f32 / 2.0 / 32000.0 * 180.0);
    }
}
