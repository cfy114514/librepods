//! Startup status depends on sensor evidence. Android owns request identity and timers.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::jint;

const BEGIN: jint = 0;
const RECEIVED: jint = 1;
const FAILED: jint = 2;
const TIMEOUT: jint = 3;
const CLEAR: jint = 4;

// Status ordinals match HeadTrackingStatus.
const INACTIVE: jint = 0;
const STARTING: jint = 1;
const RECEIVING: jint = 2;
const UNAVAILABLE: jint = 3;
const STATUS_MASK: jint = 0b0011;
const PHASE_MASK: jint = 0b1100;
const IDLE: jint = 0;
const WAITING: jint = 0b0100;
const WATCHING: jint = 0b1000;
const RETRY: jint = 0b10000;

fn transition(state: jint, event: jint, argument: jint) -> jint {
    let phase = state & PHASE_MASK;
    match event {
        BEGIN if argument != 0 => WAITING | STARTING,
        BEGIN => IDLE | INACTIVE,
        RECEIVED if phase != IDLE => WATCHING | RECEIVING,
        FAILED if phase == WAITING => WATCHING | UNAVAILABLE,
        FAILED => phase | UNAVAILABLE,
        TIMEOUT if phase == WAITING && argument != 0 => WATCHING | (state & STATUS_MASK) | RETRY,
        TIMEOUT if phase == WAITING => WATCHING | UNAVAILABLE,
        CLEAR => IDLE | (argument & STATUS_MASK),
        _ => state,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeHeadTrackingStartup_transition(
    _: JNIEnv,
    _: JObject,
    state: jint,
    event: jint,
    argument: jint,
) -> jint {
    transition(state, event, argument)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn timeout_claims_once_and_allows_late_motion() {
        let waiting = transition(IDLE, BEGIN, 1);
        assert_eq!(waiting, WAITING | STARTING);
        let retry = transition(waiting, TIMEOUT, 1);
        assert_eq!(retry, WATCHING | STARTING | RETRY);
        let watching = retry & !RETRY;
        assert_eq!(transition(watching, TIMEOUT, 1), watching);
        assert_eq!(transition(watching, RECEIVED, 0), WATCHING | RECEIVING);
        assert_eq!(transition(waiting, TIMEOUT, 0), WATCHING | UNAVAILABLE);
    }

    #[test]
    fn status_and_sample_gate_are_independent_after_a_clear() {
        let stopped = transition(WATCHING | RECEIVING, CLEAR, RECEIVING);
        assert_eq!(stopped, IDLE | RECEIVING);
        let failed = transition(stopped, FAILED, 0);
        assert_eq!(failed, IDLE | UNAVAILABLE);
        assert_eq!(transition(failed, RECEIVED, 0), failed);
        assert_eq!(transition(failed, BEGIN, 0), IDLE | INACTIVE);
    }
}
