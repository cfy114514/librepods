//! Composes scene preset wire values from the current model and entitlement facts.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jintArray};
use std::ptr;

const FOCUS: jint = 0;
const TRAVEL: jint = 1;
const CONVERSATION: jint = 2;
const MODEL_UNSUPPORTED: jint = -1;
const PREMIUM_REQUIRED: jint = -2;

// ScenePresetId and SceneGroup ordinals followed by the three SceneSetting wire values.
const PRESETS: [[jint; 5]; 5] = [
    [0, FOCUS, 2, 2, 2],
    [1, FOCUS, 4, 2, 2],
    [2, TRAVEL, 2, 2, 1],
    [3, TRAVEL, 3, 1, 1],
    [4, CONVERSATION, 3, 1, 2],
];

fn optional_value(value: jint, supported: bool, premium: bool) -> jint {
    match (supported, premium) {
        (false, _) => MODEL_UNSUPPORTED,
        (true, false) => PREMIUM_REQUIRED,
        (true, true) => value,
    }
}

fn compose(
    mode_mask: jint,
    conversation_supported: bool,
    volume_supported: bool,
    premium: bool,
) -> Vec<jint> {
    let mut rows = Vec::with_capacity(PRESETS.len() * PRESETS[0].len());
    for [preset, group, mode, conversation, volume] in PRESETS {
        if mode_mask & (1 << mode) == 0 {
            continue;
        }
        rows.extend([
            preset,
            group,
            mode,
            optional_value(conversation, conversation_supported, premium),
            optional_value(volume, volume_supported, premium),
        ]);
    }
    rows
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeScenePresets_compose(
    env: JNIEnv,
    _: JObject,
    mode_mask: jint,
    conversation_supported: jboolean,
    volume_supported: jboolean,
    premium: jboolean,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let rows = compose(
            mode_mask,
            conversation_supported != JNI_FALSE,
            volume_supported != JNI_FALSE,
            premium != JNI_FALSE,
        );
        let output = env.new_int_array(rows.len() as jint)?;
        env.set_int_array_region(&output, 0, &rows)?;
        Ok(output.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mode_filter_keeps_preset_order_and_optional_omission_priority() {
        assert_eq!(
            compose((1 << 2) | (1 << 3), true, false, false),
            [
                0,
                FOCUS,
                2,
                -2,
                -1,
                2,
                TRAVEL,
                2,
                -2,
                -1,
                3,
                TRAVEL,
                3,
                -2,
                -1,
                4,
                CONVERSATION,
                3,
                -2,
                -1
            ]
        );
        assert_eq!(compose(1 << 4, false, true, true), [1, FOCUS, 4, -1, 2]);
        assert!(compose(1 << 1, true, true, true).is_empty());
    }
}
