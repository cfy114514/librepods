//! Head-tracking lease decisions. Kotlin owns consumer identity and volatile ticket publication.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint};

const KEEP: jint = 0;
const ENABLE: jint = 1;
const DISABLE: jint = 2;
const REPLACE: jint = 3;

fn acquire(peer_changed: bool, enabled: bool) -> jint {
    if peer_changed {
        REPLACE
    } else if enabled {
        KEEP
    } else {
        ENABLE
    }
}

fn release(enabled: bool, remaining_consumers: bool) -> jint {
    match (enabled, remaining_consumers) {
        (false, true) => ENABLE,
        (true, false) => DISABLE,
        _ => KEEP,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeHeadTrackingSession_acquirePlan(
    _: JNIEnv,
    _: JObject,
    peer_changed: jboolean,
    enabled: jboolean,
) -> jint {
    acquire(peer_changed != JNI_FALSE, enabled != JNI_FALSE)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeHeadTrackingSession_releasePlan(
    _: JNIEnv,
    _: JObject,
    enabled: jboolean,
    remaining_consumers: jboolean,
) -> jint {
    release(enabled != JNI_FALSE, remaining_consumers != JNI_FALSE)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn first_and_last_consumers_change_the_stream_and_a_new_peer_replaces_it() {
        assert_eq!(acquire(false, false), ENABLE);
        assert_eq!(acquire(false, true), KEEP);
        assert_eq!(release(true, true), KEEP);
        assert_eq!(release(true, false), DISABLE);
        assert_eq!(acquire(true, false), REPLACE);
        assert_eq!(acquire(true, true), REPLACE);
    }
}
