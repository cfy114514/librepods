use jni::{
    JNIEnv,
    objects::JObject,
    sys::{JNI_FALSE, jboolean, jint, jlong},
};

const SLOT_MASK: jint = 3;
const SLOT_BITS: u32 = 2;
const REGISTER: jint = 0;
const DISCARD: jint = 1;
const CONSUME: jint = 2;

const HANDLED: jint = 1;
const RESUMED: jint = 2;
const FOCUSED: jint = 4;
const DISPATCH: jint = 8;
const RESUME: jint = 0;
const CHANGE_FOCUS: jint = 1;
const PAUSE: jint = 2;

// A slot digit is its one-hot side bit. The oldest occupied side is the low digit.
fn reduce_inbox(order: jint, operation: jint, operand: jint) -> jint {
    let first = order & SLOT_MASK;
    let second = order >> SLOT_BITS;
    let (remaining, removed) = match operation {
        REGISTER => {
            let after = if operand == first || operand == second {
                order
            } else if first == 0 {
                operand
            } else {
                order | (operand << SLOT_BITS)
            };
            (after, 0)
        }
        DISCARD | CONSUME => {
            let removed = if operation == DISCARD {
                operand
            } else if first & operand != 0 {
                first
            } else {
                second & operand
            };
            let retained_first = first & !removed;
            let retained_second = second & !removed;
            let next = if retained_first == 0 {
                retained_second
            } else {
                retained_first | (retained_second << SLOT_BITS)
            };
            (next, removed)
        }
        _ => (order, 0),
    };
    (remaining << SLOT_BITS) | removed
}

fn advance_window(previous: jint, event: jint, focused: bool) -> jint {
    let previous = previous & (HANDLED | FOCUSED | RESUMED);
    let focus = if focused { FOCUSED } else { 0 };
    let state = match event {
        RESUME => (previous & HANDLED) | RESUMED | focus,
        CHANGE_FOCUS => (previous & (HANDLED | RESUMED)) | focus,
        PAUSE => previous & !RESUMED,
        _ => previous,
    };
    if state == RESUMED | FOCUSED {
        state | HANDLED | DISPATCH
    } else {
        state
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeStemShortcutCodec_reduceInbox(
    _: JNIEnv,
    _: JObject,
    order: jint,
    operation: jint,
    operand: jint,
) -> jint {
    reduce_inbox(order, operation, operand)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeStemShortcutCodec_advanceWindow(
    _: JNIEnv,
    _: JObject,
    state: jint,
    event: jint,
    focused: jboolean,
) -> jint {
    advance_window(state, event, focused != JNI_FALSE)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeStemShortcutCodec_requestIsFresh(
    _: JNIEnv,
    _: JObject,
    created_at: jlong,
    now: jlong,
    lifetime: jlong,
) -> jboolean {
    jboolean::from(created_at >= 0 && now >= created_at && now - created_at <= lifetime)
}
