use jni::{
    JNIEnv,
    objects::JObject,
    sys::{JNI_FALSE, jboolean, jlong, jlongArray},
};
use std::ptr;

const PLAY_MIGRATION_MS: i64 = 28 * 24 * 60 * 60 * 1_000;
const CLEAR_EXPIRY: i64 = 1;
const CLEAR_UPGRADED: i64 = 2;
const SET_EXPIRY: i64 = 4;

#[derive(Default)]
struct Plan {
    remaining: i64,
    changes: i64,
    expiry: i64,
}

fn resolve(expiry: i64, now: i64, eligible: bool, paid: bool) -> Option<Plan> {
    if paid {
        let mut changes = 0;
        if expiry != 0 {
            changes |= CLEAR_EXPIRY;
        }
        if eligible {
            changes |= CLEAR_UPGRADED;
        }
        return Some(Plan {
            changes,
            ..Plan::default()
        });
    }
    if expiry > 0 {
        return Some(if expiry > now {
            Plan {
                remaining: expiry.wrapping_sub(now),
                ..Plan::default()
            }
        } else {
            Plan {
                changes: CLEAR_EXPIRY | CLEAR_UPGRADED,
                ..Plan::default()
            }
        });
    }
    eligible.then(|| Plan {
        remaining: PLAY_MIGRATION_MS,
        changes: SET_EXPIRY,
        expiry: now.wrapping_add(PLAY_MIGRATION_MS),
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeTemporaryPremium_resolve(
    env: JNIEnv,
    _: JObject,
    expiry: jlong,
    now: jlong,
    eligible: jboolean,
    paid: jboolean,
) -> jlongArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let Some(plan) = resolve(expiry, now, eligible != JNI_FALSE, paid != JNI_FALSE) else {
            return Ok(ptr::null_mut());
        };
        let result = env.new_long_array(3)?;
        env.set_long_array_region(&result, 0, &[plan.remaining, plan.changes, plan.expiry])?;
        Ok(result.into_raw())
    })
}
