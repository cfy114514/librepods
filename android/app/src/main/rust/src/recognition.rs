//! Recognition callback ownership and retry decisions. Android owns recognizer and timers.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{jint, jlong};

// The ABI uses RecognitionTurns state and event codes.
const IDLE: jint = 0;
const ACTIVE: jint = 1;
const PAUSED: jint = 2;
const COMPLETE: jint = 0;
const PAUSE: jint = 1;
const RESUME: jint = 2;

// The ABI uses RecognitionFailureKind ordinals.
const SILENCE: jint = 0;
const BUSY: jint = 1;
const LANGUAGE_MODEL: jint = 2;
const PERMISSION: jint = 3;
const AUDIO: jint = 4;

// Stop reasons are outside the full signed range of a busy retry delay.
const STOP_SERVICE: jlong = jlong::MIN;
const STOP_LANGUAGE_MODEL: jlong = jlong::MIN + 1;
const STOP_PERMISSION: jlong = jlong::MIN + 2;
const STOP_AUDIO: jlong = jlong::MIN + 3;

fn next_turn(state: jint, last_issued: jlong) -> jlong {
    if state == IDLE {
        last_issued.wrapping_add(1)
    } else {
        last_issued
    }
}

fn transition(state: jint, event: jint, last_issued: jlong, callback_id: jlong) -> jint {
    match event {
        COMPLETE if state == ACTIVE && last_issued == callback_id => IDLE,
        PAUSE => PAUSED,
        RESUME if state == PAUSED => IDLE,
        _ => state,
    }
}

fn failure_plan(kind: jint, busy_count: jint) -> jlong {
    match kind {
        SILENCE => 1000,
        BUSY if busy_count <= 2 => jlong::from(busy_count) * 1500,
        LANGUAGE_MODEL => STOP_LANGUAGE_MODEL,
        PERMISSION => STOP_PERMISSION,
        AUDIO => STOP_AUDIO,
        _ => STOP_SERVICE,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_translation_NativeRecognition_nextTurn(
    _: JNIEnv,
    _: JObject,
    state: jint,
    last_issued: jlong,
) -> jlong {
    next_turn(state, last_issued)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_translation_NativeRecognition_transition(
    _: JNIEnv,
    _: JObject,
    state: jint,
    event: jint,
    last_issued: jlong,
    callback_id: jlong,
) -> jint {
    transition(state, event, last_issued, callback_id)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_translation_NativeRecognition_failurePlan(
    _: JNIEnv,
    _: JObject,
    kind: jint,
    busy_count: jint,
) -> jlong {
    failure_plan(kind, busy_count)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_idle_turns_issue_ids_including_after_signed_wrap() {
        assert_eq!(next_turn(IDLE, 0), 1);
        assert_eq!(next_turn(IDLE, jlong::MAX), jlong::MIN);
        assert_eq!(next_turn(IDLE, -1), 0);
        assert_eq!(next_turn(ACTIVE, jlong::MIN), jlong::MIN);
        assert_eq!(next_turn(PAUSED, -1), -1);
    }

    #[test]
    fn only_the_active_turn_completes_and_pause_invalidates_it() {
        assert_eq!(transition(ACTIVE, COMPLETE, 9, 8), ACTIVE);
        assert_eq!(transition(ACTIVE, RESUME, 9, 9), ACTIVE);
        assert_eq!(transition(ACTIVE, COMPLETE, 9, 9), IDLE);
        assert_eq!(transition(IDLE, COMPLETE, 9, 9), IDLE);
        assert_eq!(transition(ACTIVE, PAUSE, 9, 9), PAUSED);
        assert_eq!(transition(PAUSED, COMPLETE, 9, 9), PAUSED);
        assert_eq!(transition(PAUSED, RESUME, 9, 9), IDLE);
    }

    #[test]
    fn retry_budget_and_terminal_errors_keep_the_signed_delay_contract() {
        assert_eq!(failure_plan(SILENCE, 2), 1000);
        assert_eq!(failure_plan(BUSY, 1), 1500);
        assert_eq!(failure_plan(BUSY, 2), 3000);
        assert_eq!(failure_plan(BUSY, 3), STOP_SERVICE);
        assert_eq!(failure_plan(BUSY, i32::MIN), i64::from(i32::MIN) * 1500);
        assert_eq!(failure_plan(LANGUAGE_MODEL, 0), STOP_LANGUAGE_MODEL);
        assert_eq!(failure_plan(PERMISSION, 0), STOP_PERMISSION);
        assert_eq!(failure_plan(AUDIO, 0), STOP_AUDIO);
        assert_eq!(failure_plan(5, 0), STOP_SERVICE);
    }
}
