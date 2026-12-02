//! Per-profile reconnect decisions. Android retains the Binder queue and request identity.
use jni::JNIEnv;
use jni::objects::{JLongArray, JObject};
use jni::sys::{JNI_FALSE, jboolean, jint, jintArray, jlong};
use std::ptr;

// The ABI uses AudioProfileOwnership.Operation ordinals.
const RELEASE: jint = 0;
const RESTORE: jint = 1;
const EXPLICIT_CONNECT: jint = 2;
const RESTORABLE: i64 = 1 << 32;

fn pending_profiles(candidates: &[[i64; 2]], current_grant: i64) -> Vec<i32> {
    candidates
        .iter()
        .filter(|&&[profile, grant]| profile & RESTORABLE != 0 && grant == current_grant)
        .map(|&[profile, _]| profile as i32)
        .collect()
}

fn allow_profile(operation: i32, still_pending: bool, released: bool, claimed: bool) -> bool {
    match operation {
        RELEASE => true,
        RESTORE => released || claimed,
        EXPLICIT_CONNECT => still_pending,
        _ => false,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeAudioProfileOwnership_pendingForRestore(
    env: JNIEnv,
    _: JObject,
    candidates: JLongArray,
    grant_epoch: jlong,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let length = env.get_array_length(&candidates)? as usize;
        if !length.is_multiple_of(2) {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Expected profile and grant pairs",
            )?;
            return Ok(ptr::null_mut());
        }
        let mut values = vec![[0; 2]; length / 2];
        env.get_long_array_region(&candidates, 0, values.as_flattened_mut())?;
        let pending = pending_profiles(&values, grant_epoch);
        let output = env.new_int_array(pending.len() as jint)?;
        env.set_int_array_region(&output, 0, &pending)?;
        Ok(output.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeAudioProfileOwnership_allowProfile(
    _: JNIEnv,
    _: JObject,
    operation: jint,
    still_pending: jboolean,
    released: jboolean,
    claimed: jboolean,
) -> jboolean {
    allow_profile(
        operation,
        still_pending != JNI_FALSE,
        released != JNI_FALSE,
        claimed != JNI_FALSE,
    )
    .into()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_services_NativeAudioProfileOwnership_grantRelease(
    _: JNIEnv,
    _: JObject,
    current: jboolean,
    in_flight_for_peer: jboolean,
    ticket_grant: jlong,
    grant_epoch: jlong,
    restorable: jboolean,
    ownership_lost: jboolean,
    requested: jboolean,
    accepted: jboolean,
) -> jboolean {
    let belongs_to_grant = in_flight_for_peer != JNI_FALSE && ticket_grant == grant_epoch;
    (accepted != JNI_FALSE
        && restorable != JNI_FALSE
        && ownership_lost == JNI_FALSE
        && requested != JNI_FALSE
        && (current != JNI_FALSE || belongs_to_grant))
        .into()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pending_profile_order_and_signed_ids_follow_the_policy_calls() {
        let entries = [
            [RESTORABLE | i64::from(u32::MAX), i64::MIN],
            [RESTORABLE | 20, i64::MAX],
            [30, i64::MIN],
            [RESTORABLE | i64::from(i32::MAX), i64::MIN],
        ];
        assert_eq!(pending_profiles(&entries, i64::MIN), [-1, i32::MAX]);
        assert_eq!(pending_profiles(&entries, i64::MAX), [20]);
    }

    #[test]
    fn pending_releases_cannot_authorize_execution_before_their_result() {
        assert!(!allow_profile(RESTORE, true, false, false));
        assert!(allow_profile(RESTORE, false, true, false));
        assert!(allow_profile(RESTORE, false, false, true));
        assert!(!allow_profile(EXPLICIT_CONNECT, false, true, true));
    }
}
