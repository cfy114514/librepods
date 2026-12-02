//! Listening-mode wire flags for the long-press setting and legacy ANC cycling.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint};

const OFF_MASK: jint = 0x01;
const MODE_MASK: jint = 0x0f;
// Mask values and status values are distinct and cycle in this order.
const CYCLE: [(jint, jint); 4] = [(OFF_MASK, 1), (0x04, 3), (0x08, 4), (0x02, 2)];

fn toggle_mask(mask: jint, mode_bit: jint) -> jint {
    if mask & mode_bit == 0 {
        return mask | mode_bit;
    }
    let without_mode = mask & !mode_bit;
    if (without_mode & MODE_MASK).count_ones() >= 2 {
        without_mode
    } else {
        mask
    }
}

fn next_mode(current: jint, mask: jint, off_enabled: bool) -> jint {
    let enabled_mask = if off_enabled { mask } else { mask & !OFF_MASK };
    let enabled = CYCLE
        .into_iter()
        .filter_map(|(bit, mode)| (enabled_mask & bit != 0).then_some(mode));
    let first = enabled.clone().next().unwrap_or(current);
    enabled
        .skip_while(|&mode| mode != current)
        .nth(1)
        .unwrap_or(first)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeListeningModes_toggleMask(
    _: JNIEnv,
    _: JObject,
    mask: jint,
    mode_bit: jint,
) -> jint {
    toggle_mask(mask, mode_bit)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeListeningModes_nextMode(
    _: JNIEnv,
    _: JObject,
    current: jint,
    mask: jint,
    off_enabled: jboolean,
) -> jint {
    next_mode(current, mask, off_enabled != JNI_FALSE)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn toggle_preserves_signed_high_bits_and_the_minimum_mode_count() {
        let high_bits = !0x7f;
        assert_eq!(toggle_mask(high_bits | 0x07, 0x01), high_bits | 0x06);
        assert_eq!(toggle_mask(high_bits | 0x03, 0x01), high_bits | 0x03);
        assert_eq!(toggle_mask(high_bits | 0x03, 0x08), high_bits | 0x0b);
        assert_eq!(toggle_mask(0x77, 0x71), 0x06);
        assert_eq!(toggle_mask(0x73, 0x71), 0x73);
    }

    #[test]
    fn cycles_in_display_order_and_skips_off_independently() {
        assert_eq!(next_mode(1, 0x0f, true), 3);
        assert_eq!(next_mode(3, 0x0f, true), 4);
        assert_eq!(next_mode(4, 0x0f, true), 2);
        assert_eq!(next_mode(2, 0x0f, true), 1);
        assert_eq!(next_mode(2, 0x0f, false), 3);
        assert_eq!(next_mode(0, 0x06, true), 3);
        assert_eq!(next_mode(jint::MIN, jint::MIN | 0x01, false), jint::MIN);
    }
}
