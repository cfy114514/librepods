use jni::{
    JNIEnv,
    objects::JObject,
    sys::{JNI_FALSE, jboolean, jint, jlong},
};

const ACCEPT_READ: jint = 0;
const FAIL_READ: jint = 1;
const REQUEST_UNLOCK: jint = 2;
const COMPLETE_UNLOCK: jint = 3;
const FAIL_UNLOCK: jint = 4;

const READY: jint = 1;
const PREMIUM: jint = 2;
const FAILED: jint = 4;
const PENDING_UNLOCK: jint = 8;
const ADVANCE_REVISION: jint = 16;
const PUBLISH: jint = 32;

fn transition(state: jint, event: jint, revision: jlong, ticket: jlong, premium: bool) -> jint {
    let pending = state & PENDING_UNLOCK != 0;
    let current = ticket == revision;
    match event {
        ACCEPT_READ if !pending && current => READY | (if premium { PREMIUM } else { 0 }) | PUBLISH,
        FAIL_READ if !pending && current => state | FAILED | PUBLISH,
        REQUEST_UNLOCK => READY | PREMIUM | PENDING_UNLOCK | ADVANCE_REVISION | PUBLISH,
        COMPLETE_UNLOCK if pending && current => {
            (state & !(PENDING_UNLOCK | FAILED)) | ADVANCE_REVISION | PUBLISH
        }
        FAIL_UNLOCK if pending && current => state | FAILED | PUBLISH,
        _ => state,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_billing_NativeFossEntitlement_transition(
    _: JNIEnv,
    _: JObject,
    state: jint,
    event: jint,
    revision: jlong,
    ticket: jlong,
    premium: jboolean,
) -> jint {
    transition(state, event, revision, ticket, premium != JNI_FALSE)
}
