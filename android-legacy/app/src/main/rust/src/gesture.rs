//! Fixed-size state owned by one GestureDetector. Its monitor serializes updates and scoring.
use jni::{
    JNIEnv,
    objects::{JByteBuffer, JClass, JDoubleArray},
    sys::{jint, jlong},
};
use std::mem::{align_of, size_of};

const IMMEDIATE_FEEDBACK_THRESHOLD: i64 = 600;

#[repr(C)]
#[derive(Default)]
struct Axis {
    smoothing: [f64; 3],
    samples: [f64; 8], // At most four extrema need the eight most recent opposite-axis samples.
    extremes: [f64; 4],
    extreme_count: usize,
    direction: i32, // -1 decreasing, 0 unknown, 1 increasing
}

#[repr(C)]
#[derive(Default)]
struct Gesture {
    axes: [Axis; 2],
    last_raw: [i32; 2],
    intervals: [f64; 5],
    interval_count: usize,
    sample_count: usize,
    last_peak: i64,
}

fn push<T: Copy>(window: &mut [T], value: T) {
    window.rotate_left(1);
    *window.last_mut().unwrap() = value;
}

fn mean(values: &[f64], transform: impl Fn(f64) -> f64) -> f64 {
    values.iter().fold(0.0, |sum, &v| sum + transform(v)) / values.len() as f64
}

impl Axis {
    fn sample(&mut self, value: f64, count: usize) -> bool {
        push(&mut self.smoothing, value);
        let current = mean(&self.smoothing, |v| v);
        let previous = self.samples[7];
        push(&mut self.samples, current);
        if count < 4 {
            return false;
        }

        let window = &self.samples[4..];
        let avg = mean(window, |v| v);
        let threshold = (mean(window, |v| (v - avg).powi(2)) / 3.0).clamp(50.0, 150.0);
        if self.direction == 0 {
            self.direction = if current > previous { 1 } else { -1 };
        }
        let changed = if self.direction > 0 {
            current < previous - threshold
        } else {
            current > previous + threshold
        };
        if changed {
            self.direction = -self.direction;
            if previous.abs() > 400.0 {
                push(&mut self.extremes, previous);
                self.extreme_count = (self.extreme_count + 1).min(4);
                return true;
            }
        }
        false
    }

    fn confidence(&self, required: usize, other: &[f64], rhythm: f64) -> f64 {
        if self.extreme_count < required {
            return f64::NAN;
        }
        let recent = &self.extremes[4 - required..];
        let amplitude = mean(recent, f64::abs);
        let alternating = recent.windows(2).all(|w| (w[0] > 0.0) != (w[1] > 0.0));
        let isolation = amplitude / (mean(other, f64::abs) + 0.1) * 1.2;
        (amplitude / 600.0).min(1.0) * 0.4
            + rhythm * 0.2
            + (if alternating { 1.0 } else { 0.5 }) * 0.2
            + isolation.min(1.0) * 0.2
    }
}

impl Gesture {
    fn directional_feedback(&mut self, horizontal: i32, vertical: i32) -> i64 {
        let current = [horizontal, vertical];
        let [previous_horizontal, previous_vertical] =
            std::mem::replace(&mut self.last_raw, current);
        let horizontal_delta = i64::from(horizontal) - i64::from(previous_horizontal);
        let vertical_delta = i64::from(vertical) - i64::from(previous_vertical);
        let dominant_vertical = vertical_delta.abs() >= horizontal_delta.abs();
        let delta = if dominant_vertical {
            vertical_delta
        } else {
            horizontal_delta
        };

        if delta.abs() > IMMEDIATE_FEEDBACK_THRESHOLD {
            (delta << 1) | i64::from(dominant_vertical)
        } else {
            0
        }
    }

    fn sample(&mut self, horizontal: i32, vertical: i32, times: [i64; 2]) {
        self.sample_count = (self.sample_count + 1).min(8);
        for (index, value) in [horizontal, vertical].into_iter().enumerate() {
            if self.axes[index].sample(f64::from(value), self.sample_count) {
                if self.last_peak > 0 {
                    push(&mut self.intervals, (times[index] - self.last_peak) as f64);
                    self.interval_count = (self.interval_count + 1).min(5);
                }
                self.last_peak = times[index];
            }
        }
    }

    fn detect(&self) -> (i32, [f64; 4]) {
        let intervals = &self.intervals[5 - self.interval_count..];
        let average = mean(intervals, |v| v);
        let required = if average < 300.0 { 4 } else { 3 };
        // The reference computes rhythm from seconds and motion speed from milliseconds.
        let seconds = mean(intervals, |v| v / 1000.0);
        let rhythm = if intervals.len() < 2 || seconds == 0.0 {
            0.0
        } else {
            let variance = mean(intervals, |v| ((v / 1000.0) / seconds - 1.0).powi(2));
            1.0 - (variance / 0.5).min(1.0)
        };
        let mut scores = [average, required as f64, f64::NAN, f64::NAN];
        for (axis, slot) in [(1, 2), (0, 3)] {
            let n = self.sample_count.min(required * 2);
            let other = &self.axes[1 - axis].samples[8 - n..];
            scores[slot] = self.axes[axis].confidence(required, other, rhythm);
            if scores[slot] >= 0.7 {
                return (axis as i32, scores);
            }
        }
        (-1, scores)
    }
}

// The private buffer is allocated once, never sliced or exposed, and reset on each start.
// Only C-layout numeric fields are stored in its zero-initialized memory. No Rust allocation
// or pointer survives a JNI call, and the Kotlin owner holds its monitor for every access.
fn with_state<R: Default>(
    env: &mut JNIEnv,
    buffer: &JByteBuffer,
    action: impl FnOnce(&mut Gesture) -> R,
) -> R {
    let state = env.get_direct_buffer_address(buffer).and_then(|address| {
        if env.get_direct_buffer_capacity(buffer)? != size_of::<Gesture>()
            || !(address as usize).is_multiple_of(align_of::<Gesture>())
        {
            return Err(jni::errors::Error::NullPtr("invalid gesture state buffer"));
        }
        Ok(address.cast::<Gesture>())
    });
    match state {
        Ok(ptr) => action(unsafe { &mut *ptr }),
        Err(error) => {
            super::report_jni(env, error);
            R::default()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeGesture_stateBytes(
    _: JNIEnv,
    _: JClass,
) -> jint {
    size_of::<Gesture>() as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeGesture_readDirectionalFeedback(
    mut env: JNIEnv,
    _: JClass,
    buffer: JByteBuffer,
    h: jint,
    v: jint,
) -> jlong {
    with_state(&mut env, &buffer, |state| state.directional_feedback(h, v))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeGesture_sample(
    mut env: JNIEnv,
    _: JClass,
    buffer: JByteBuffer,
    h: jint,
    v: jint,
    h_time: jlong,
    v_time: jlong,
) {
    with_state(&mut env, &buffer, |state| {
        state.sample(h, v, [h_time, v_time])
    });
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeGesture_detect(
    mut env: JNIEnv,
    _: JClass,
    buffer: JByteBuffer,
    output: JDoubleArray,
) -> jint {
    let (gesture, scores) = with_state(&mut env, &buffer, |state| state.detect());
    if let Err(error) = env.set_double_array_region(output, 0, &scores) {
        super::report_jni(&mut env, error);
    }
    gesture
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeGesture_reset(
    mut env: JNIEnv,
    _: JClass,
    buffer: JByteBuffer,
) {
    with_state(&mut env, &buffer, |state| *state = Gesture::default());
}
