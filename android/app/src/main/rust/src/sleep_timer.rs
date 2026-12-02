//! Sleep-timer clock policy. Android owns persistence and alarm delivery.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

const DISCARD_RESTORE: jlong = -1;
const KEEP_DELIVERY: jlong = -2;

#[derive(Clone, Copy)]
struct TimePair {
    wall: i64,
    elapsed: i64,
    boot: i32,
}

impl TimePair {
    const fn new(wall: i64, elapsed: i64, boot: i32) -> Self {
        Self {
            wall,
            elapsed,
            boot,
        }
    }
}

#[repr(i32)]
enum DeliveryAction {
    Clear = 0,
    UsePending = 1,
    Early = 2,
    Begin = 3,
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

fn stale_after_reboot(end: TimePair, now: TimePair, delivering: bool, confirmed: bool) -> bool {
    (confirmed || rebooted(end.boot, now.boot)) && (delivering || end.wall <= now.wall)
}

fn restore_remaining(end: TimePair, delivery: TimePair, now: TimePair, confirmed: bool) -> i64 {
    let pending = delivery.wall > 0;
    if stale_after_reboot(end, now, pending, confirmed) {
        return DISCARD_RESTORE;
    }
    if pending {
        return if remaining(delivery, now, false, true) > 0 {
            KEEP_DELIVERY
        } else {
            DISCARD_RESTORE
        };
    }
    remaining(end, now, confirmed, false)
}

fn plan_delivery(end: TimePair, delivery: TimePair, now: TimePair) -> DeliveryAction {
    let pending = delivery.wall > 0;
    if stale_after_reboot(end, now, pending, false) {
        return DeliveryAction::Clear;
    }
    if pending {
        return if remaining(delivery, now, false, true) > 0 {
            DeliveryAction::UsePending
        } else {
            DeliveryAction::Clear
        };
    }
    if remaining(end, now, false, false) > 0 {
        DeliveryAction::Early
    } else {
        DeliveryAction::Begin
    }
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
        TimePair::new(deadline_wall, deadline_elapsed, boot),
        TimePair::new(wall, elapsed, current_boot),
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
    jboolean::from(stale_after_reboot(
        TimePair::new(deadline_wall, 0, boot),
        TimePair::new(wall, 0, current_boot),
        delivering != JNI_FALSE,
        confirmed_reboot != JNI_FALSE,
    ))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeSleepTimer_restoreRemaining(
    _: JNIEnv,
    _: JObject,
    deadline_wall: jlong,
    deadline_elapsed: jlong,
    delivery_wall: jlong,
    delivery_elapsed: jlong,
    boot: jint,
    wall: jlong,
    elapsed: jlong,
    current_boot: jint,
    confirmed_reboot: jboolean,
) -> jlong {
    restore_remaining(
        TimePair::new(deadline_wall, deadline_elapsed, boot),
        TimePair::new(delivery_wall, delivery_elapsed, boot),
        TimePair::new(wall, elapsed, current_boot),
        confirmed_reboot != JNI_FALSE,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeSleepTimer_planDelivery(
    _: JNIEnv,
    _: JObject,
    deadline_wall: jlong,
    deadline_elapsed: jlong,
    delivery_wall: jlong,
    delivery_elapsed: jlong,
    boot: jint,
    wall: jlong,
    elapsed: jlong,
    current_boot: jint,
) -> jint {
    plan_delivery(
        TimePair::new(deadline_wall, deadline_elapsed, boot),
        TimePair::new(delivery_wall, delivery_elapsed, boot),
        TimePair::new(wall, elapsed, current_boot),
    ) as jint
}
