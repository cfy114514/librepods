//! Sleep-timer clock policy. Android owns persistence and alarm delivery.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

struct TimePair {
    wall: i64,
    elapsed: i64,
    boot: i32,
}

fn rebooted(saved_boot: i32, current_boot: i32) -> bool {
    saved_boot >= 0 && current_boot >= 0 && saved_boot != current_boot
}

fn remaining(deadline: TimePair, now: TimePair, force_wall: bool, delivery: bool) -> i64 {
    if delivery && (deadline.wall <= 0 || rebooted(deadline.boot, now.boot)) {
        return 0;
    }
    let (end, current) = if !force_wall && deadline.boot >= 0 && deadline.boot == now.boot {
        (deadline.elapsed, now.elapsed)
    } else {
        (deadline.wall, now.wall)
    };
    end.wrapping_sub(current).max(0)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeSleepTimer_remaining(
    _: JNIEnv,
    _: JObject,
    deadline_wall: jlong,
    deadline_elapsed: jlong,
    boot: jint,
    wall: jlong,
    elapsed: jlong,
    current_boot: jint,
    force_wall: jboolean,
    delivery: jboolean,
) -> jlong {
    remaining(
        TimePair {
            wall: deadline_wall,
            elapsed: deadline_elapsed,
            boot,
        },
        TimePair {
            wall,
            elapsed,
            boot: current_boot,
        },
        force_wall != JNI_FALSE,
        delivery != JNI_FALSE,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeSleepTimer_staleAfterReboot(
    _: JNIEnv,
    _: JObject,
    deadline_wall: jlong,
    boot: jint,
    wall: jlong,
    current_boot: jint,
    delivering: jboolean,
    confirmed_reboot: jboolean,
) -> jboolean {
    jboolean::from(
        (confirmed_reboot != JNI_FALSE || rebooted(boot, current_boot))
            && (delivering != JNI_FALSE || deadline_wall <= wall),
    )
}
