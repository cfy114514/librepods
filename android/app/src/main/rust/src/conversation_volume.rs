//! Volume bounds and ramp decisions. Android owns the lease, timer and audio backend.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

fn ramp_plan(start: i32, target: i32, begin_phrase: bool) -> i64 {
    i64::from(start)
        | (i64::from(begin_phrase) << 31)
        | (i64::from(target) << 32)
        | (i64::from(start != target) << 63)
}

fn lower_plan(
    current: i32,
    maximum: i32,
    previous_base: Option<i32>,
    percent: i32,
    relative: bool,
    restoring: bool,
) -> i64 {
    let maximum = maximum.max(0);
    let start = current.clamp(0, maximum);
    let base = previous_base.unwrap_or(start);
    // Audio settings use signed JVM Int arithmetic before clamping the result.
    let target = if relative {
        base.wrapping_mul(percent) / 100
    } else {
        base.min(maximum.wrapping_mul(percent) / 100)
    };
    ramp_plan(
        start,
        target.clamp(0, maximum),
        previous_base.is_none() || restoring,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeConversationVolume_lower(
    _: JNIEnv,
    _: JObject,
    current: jint,
    maximum: jint,
    previous_base: jint,
    percent: jint,
    relative: jboolean,
    restoring: jboolean,
) -> jlong {
    lower_plan(
        current,
        maximum,
        (previous_base >= 0).then_some(previous_base),
        percent,
        relative != JNI_FALSE,
        restoring != JNI_FALSE,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeConversationVolume_restore(
    _: JNIEnv,
    _: JObject,
    current: jint,
    maximum: jint,
    base: jint,
) -> jlong {
    let maximum = maximum.max(0);
    ramp_plan(current.clamp(0, maximum), base.clamp(0, maximum), false)
}

#[cfg(test)]
mod tests {
    use super::{lower_plan, ramp_plan};

    #[test]
    fn keeps_the_captured_base_when_a_phrase_interrupts_restoration() {
        assert_eq!(
            lower_plan(3, 12, Some(10), 50, true, true),
            ramp_plan(3, 5, true)
        );
        assert_eq!(
            lower_plan(20, 12, None, 110, false, false),
            ramp_plan(12, 12, true)
        );
        assert_eq!(
            lower_plan(3, 12, Some(10), 50, true, false),
            ramp_plan(3, 5, false)
        );
    }

    #[test]
    fn preserves_wrapping_products_and_signed_volume_limits() {
        assert_eq!(
            lower_plan(i32::MAX, i32::MAX, None, 100, true, false),
            ramp_plan(i32::MAX, 0, true)
        );
        assert_eq!(
            lower_plan(i32::MAX, i32::MIN, None, i32::MIN, false, false),
            ramp_plan(0, 0, true)
        );
    }
}
