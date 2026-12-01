use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};
use jni::sys::{jbyte, jbyteArray, jfloat, jint, jintArray};
use std::ptr;

fn offset(level: i32, limit: f32) -> f32 {
    // Compose lerp performs two multiplications followed by one addition.
    let fraction = level as f32 / 100.0;
    (1.0 - fraction) * limit + fraction * -limit
}

fn level(offset: f32, limit: f32) -> Option<i32> {
    let position = (offset / (2.0 * limit) + 0.5) * 100.0;
    if position.is_nan() {
        return None;
    }
    // Kotlin's roundToInt (Math.round) rounds ties toward positive infinity.
    let rounded = (f64::from(position) + 0.5).floor() as i32;
    Some(100_i32.wrapping_sub(rounded))
}

fn packet(opcode: i8, state: i32, low: i32, mid: i32, high: i32) -> [u8; 9] {
    [i32::from(opcode), 0, 5, 0, 1, state, low, mid, high].map(|value| value as u8)
}

fn fields(payload: [i8; 7]) -> [i32; 5] {
    // The length is unsigned little-endian. State and band values historically
    // used Kotlin Byte.toInt(); keep that signed conversion for invalid packets.
    let [lo, hi, _, state, low, mid, high] = payload;
    [
        i32::from(u16::from_le_bytes([lo as u8, hi as u8])),
        state.into(),
        low.into(),
        mid.into(),
        high.into(),
    ]
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_offset(
    _: JNIEnv,
    _: JObject,
    value: jint,
    limit: jfloat,
) -> jfloat {
    offset(value, limit)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_level(
    mut env: JNIEnv,
    _: JObject,
    value: jfloat,
    limit: jfloat,
) -> jint {
    level(value, limit).unwrap_or_else(|| {
        let _ = env.throw_new(
            "java/lang/IllegalArgumentException",
            "Cannot round NaN value.",
        );
        0
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_drag(
    mut env: JNIEnv,
    _: JObject,
    offset: jfloat,
    delta: jfloat,
    limit: jfloat,
) -> jfloat {
    if limit < 0.0 {
        let _ = env.throw_new(
            "java/lang/IllegalArgumentException",
            "Cannot drag in an empty range",
        );
        return 0.0;
    }
    let value = offset + delta;
    // Comparison-based clipping preserves NaN and negative zero like coerceIn.
    if value < -limit {
        -limit
    } else if value > limit {
        limit
    } else {
        value
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_encode(
    env: JNIEnv,
    _: JObject,
    opcode: jbyte,
    state: jint,
    low: jint,
    mid: jint,
    high: jint,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        Ok(env
            .byte_array_from_slice(&packet(opcode, state, low, mid, high))?
            .into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_decode(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        if env.get_array_length(&packet)? < 13 {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Truncated custom EQ packet",
            )?;
            return Ok(ptr::null_mut());
        }
        let mut payload = [0; 7];
        // The AACP prefix has six bytes. Extra payload bytes are ignored.
        env.get_byte_array_region(&packet, 6, &mut payload)?;
        let values = fields(payload);
        let array = env.new_int_array(values.len() as i32)?;
        env.set_int_array_region(&array, 0, &values)?;
        Ok(array.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn handle_positions_round_trip_all_supported_levels() {
        for limit in [37.5, 100.0, 127.125, 250.0, 337.5] {
            for gain in 0..=100 {
                assert_eq!(level(offset(gain, limit), limit), Some(gain));
            }
        }
        assert_eq!(level(-0.25, 25.0), Some(50)); // 49.5 rounds up, then the axis is inverted.
        assert_eq!(level(0.25, 25.0), Some(49));
        assert_eq!(level(0.0, 0.0), None);
    }

    #[test]
    fn packet_retains_signed_fields_and_little_endian_length() {
        assert_eq!(
            packet(0x63, 258, 0, 50, 100),
            [0x63, 0, 5, 0, 1, 2, 0, 50, 100]
        );
        assert_eq!(
            fields([-1, 1, 1, -128, 0, 100, -1]),
            [511, -128, 0, 100, -1]
        );
    }
}
