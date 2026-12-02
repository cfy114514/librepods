//! Media callback decisions. Android owns current sessions, state publication and media commands.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

const REPLAY_WINDOW_MS: i64 = 2_500;
const SELF_ACTION_IGNORE_MS: i64 = 800;
const HANDLE_CALLBACK: jint = 0;
const RETRY_REPLAY: jint = 1;
const SUPPRESS_SELF: jint = 2;
const NO_TAKEOVER: jint = 0;
const TAKE_OVER: jint = 1;
const BLOCKED_BY_LOSS: jint = 2;

fn callback_timing(
    now: i64,
    active: bool,
    replay_at: Option<i64>,
    last_self_action_at: i64,
) -> jint {
    if !active && replay_at.is_some_and(|replay| now.wrapping_sub(replay) < REPLAY_WINDOW_MS) {
        RETRY_REPLAY
    } else if now.wrapping_sub(last_self_action_at) < SELF_ACTION_IGNORE_MS {
        SUPPRESS_SELF
    } else {
        HANDLE_CALLBACK
    }
}

fn takeover_decision(
    active: bool,
    has_media: bool,
    taking_over: bool,
    previously_active: bool,
    recently_lost_ownership: bool,
) -> jint {
    if !active || !has_media || taking_over || previously_active {
        NO_TAKEOVER
    } else if recently_lost_ownership {
        BLOCKED_BY_LOSS
    } else {
        TAKE_OVER
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeMediaPlayback_callbackTiming(
    _: JNIEnv,
    _: JObject,
    now: jlong,
    active: jboolean,
    has_replay: jboolean,
    replay_at: jlong,
    last_self_action_at: jlong,
) -> jint {
    callback_timing(
        now,
        active != JNI_FALSE,
        (has_replay != JNI_FALSE).then_some(replay_at),
        last_self_action_at,
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeMediaPlayback_takeoverDecision(
    _: JNIEnv,
    _: JObject,
    active: jboolean,
    has_media: jboolean,
    taking_over: jboolean,
    previously_active: jboolean,
    recently_lost_ownership: jboolean,
) -> jint {
    takeover_decision(
        active != JNI_FALSE,
        has_media != JNI_FALSE,
        taking_over != JNI_FALSE,
        previously_active != JNI_FALSE,
        recently_lost_ownership != JNI_FALSE,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_pending_replay_has_priority_for_inactive_media_within_the_window() {
        assert_eq!(callback_timing(2499, false, Some(0), 1700), RETRY_REPLAY);
        assert_eq!(callback_timing(2500, false, Some(0), 1701), SUPPRESS_SELF);
        assert_eq!(callback_timing(2500, false, Some(0), 1700), HANDLE_CALLBACK);
        assert_eq!(callback_timing(2499, true, Some(0), 1700), SUPPRESS_SELF);
        assert_eq!(callback_timing(2499, false, None, 1699), HANDLE_CALLBACK);
    }

    #[test]
    fn timestamps_use_signed_wrapping_elapsed_time() {
        assert_eq!(
            callback_timing(i64::MIN, false, Some(i64::MAX), 0),
            RETRY_REPLAY
        );
        assert_eq!(
            callback_timing(i64::MAX, true, None, i64::MIN),
            SUPPRESS_SELF
        );
        assert_eq!(callback_timing(1000, true, None, 1001), SUPPRESS_SELF);
    }

    #[test]
    fn ownership_loss_is_distinct_from_an_ineligible_playback_transition() {
        assert_eq!(
            takeover_decision(true, true, false, false, false),
            TAKE_OVER
        );
        assert_eq!(
            takeover_decision(true, true, false, false, true),
            BLOCKED_BY_LOSS
        );
        assert_eq!(
            takeover_decision(false, true, false, false, true),
            NO_TAKEOVER
        );
        assert_eq!(
            takeover_decision(true, false, false, false, false),
            NO_TAKEOVER
        );
        assert_eq!(
            takeover_decision(true, true, true, false, false),
            NO_TAKEOVER
        );
        assert_eq!(
            takeover_decision(true, true, false, true, false),
            NO_TAKEOVER
        );
    }
}
