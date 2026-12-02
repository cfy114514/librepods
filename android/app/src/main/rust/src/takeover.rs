//! Immutable request policy; the service rechecks live state before each effect.
use jni::{
    JNIEnv,
    objects::JObject,
    sys::{JNI_FALSE, jboolean, jint},
};

fn resolve(reason: jint, manual: bool, head_tracking: bool) -> jint {
    // The selectors match TakeoverReason and the action matches TakeoverAction.
    let (music, call, reverse) = match reason {
        0 => (true, false, false),
        1 => (false, true, false),
        2 => (false, false, true),
        _ => return -1,
    };
    let action = if reverse {
        2
    } else if manual {
        3
    } else if head_tracking {
        4
    } else {
        reason
    };
    let clear_reversal = reverse || manual;
    let explicit = clear_reversal || head_tracking;
    let mark_incoming_call = call && !head_tracking;
    let resume_head_tracking = head_tracking && !music;
    action
        | (jint::from(explicit) << 3)
        | (jint::from(reverse) << 4)
        | (jint::from(manual) << 5)
        | (jint::from(clear_reversal) << 6)
        | (jint::from(music) << 7)
        | (jint::from(call) << 8)
        | (jint::from(mark_incoming_call) << 9)
        | (jint::from(head_tracking) << 10)
        | (jint::from(resume_head_tracking) << 11)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeTakeoverPlan_resolve(
    _: JNIEnv,
    _: JObject,
    reason: jint,
    manual: jboolean,
    head_tracking: jboolean,
) -> jint {
    resolve(reason, manual != JNI_FALSE, head_tracking != JNI_FALSE)
}

#[cfg(test)]
mod tests {
    use super::resolve;

    #[test]
    fn all_intent_combinations_keep_the_queue_and_effect_priorities() {
        let outcomes = [
            [0x080, 0x0eb, 0x48c, 0x4eb], // Music still plays after a head-tracking ticket is captured.
            [0x301, 0x36b, 0xd0c, 0xd6b], // Head tracking suppresses the incoming-call action.
            [0x05a, 0x07a, 0xc5a, 0xc7a], // Reverse always owns the same queue lane.
        ];
        for (reason, expected) in outcomes.into_iter().enumerate() {
            for (index, (manual, head_tracking)) in
                [(false, false), (true, false), (false, true), (true, true)]
                    .into_iter()
                    .enumerate()
            {
                assert_eq!(
                    resolve(reason as i32, manual, head_tracking),
                    expected[index]
                );
            }
        }
        for invalid in [i32::MIN, -1, 3, i32::MAX] {
            assert_eq!(resolve(invalid, true, true), -1);
        }
    }
}
