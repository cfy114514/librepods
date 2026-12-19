use crate::aacp::{CUSTOM_EQ, HEADER};
use jni::JNIEnv;
use jni::objects::{JByteArray, JFloatArray, JObject};
use jni::sys::{jboolean, jbyte, jbyteArray, jfloat, jint, jlong};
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

const CUSTOM_EQ_FRAME_SIZE: usize = HEADER.len() + 9;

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
    state: jint,
    low: jint,
    mid: jint,
    high: jint,
    framed: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut packet = [0; CUSTOM_EQ_FRAME_SIZE];
        packet[..HEADER.len()].copy_from_slice(&HEADER);
        packet[HEADER.len()..].copy_from_slice(&[
            CUSTOM_EQ,
            0,
            5,
            0,
            1,
            state as u8,
            low as u8,
            mid as u8,
            high as u8,
        ]);
        let start = if framed != 0 { 0 } else { HEADER.len() };
        Ok(env.byte_array_from_slice(&packet[start..])?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_decode(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        if (env.get_array_length(&packet)? as usize) < CUSTOM_EQ_FRAME_SIZE {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Truncated custom EQ packet",
            )?;
            return Ok(0);
        }
        let mut payload = [0; 7];
        // The AACP prefix has six bytes. Extra payload bytes are ignored.
        env.get_byte_array_region(&packet, 6, &mut payload)?;
        let [len_lo, len_hi, _, state, low, mid, high] = payload.map(|byte| byte as u8);
        Ok(i64::from_le_bytes([
            len_lo, len_hi, state, low, mid, high, 0, 0,
        ]))
    })
}

const HEADPHONE_HEADER: [u8; 10] = [4, 0, 4, 0, 0x53, 0, 0x84, 0, 2, 2];
const HEADPHONE_DATA_START: usize = HEADPHONE_HEADER.len() + 2;
const BAND_BLOCK_SIZE: usize = 8 * size_of::<f32>();
pub(crate) const HEADPHONE_FRAME_SIZE: usize = HEADPHONE_DATA_START + 4 * BAND_BLOCK_SIZE;

#[derive(PartialEq, Eq)]
#[repr(u8)]
pub(crate) enum HeadphoneFrameAdmission {
    Valid = 0,
    WrongSize = 1,
    WrongIdentifier = 2,
}

pub(crate) fn headphone_frame_admission(size: usize, identifier: u8) -> HeadphoneFrameAdmission {
    if size != HEADPHONE_FRAME_SIZE {
        HeadphoneFrameAdmission::WrongSize
    } else if identifier != HEADPHONE_HEADER[6] {
        HeadphoneFrameAdmission::WrongIdentifier
    } else {
        HeadphoneFrameAdmission::Valid
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_encodeHeadphone(
    env: JNIEnv,
    _: JObject,
    bands: JFloatArray,
    phone: jbyte,
    media: jbyte,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut gains = [0.0; 8];
        env.get_float_array_region(bands, 0, &mut gains)?;
        let mut packet = [0; HEADPHONE_FRAME_SIZE];
        packet[..HEADPHONE_HEADER.len()].copy_from_slice(&HEADPHONE_HEADER);
        packet[HEADPHONE_HEADER.len()..HEADPHONE_DATA_START]
            .copy_from_slice(&[phone as u8, media as u8]);
        let mut block = [0; BAND_BLOCK_SIZE];
        for (bytes, gain) in block.as_chunks_mut::<4>().0.iter_mut().zip(gains) {
            bytes.copy_from_slice(&gain.to_le_bytes());
        }
        for destination in packet[HEADPHONE_DATA_START..]
            .as_chunks_mut::<BAND_BLOCK_SIZE>()
            .0
        {
            destination.copy_from_slice(&block);
        }
        Ok(env.byte_array_from_slice(&packet)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeEqualizer_decodeHeadphone(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
    bands: JFloatArray,
) -> jint {
    crate::jni_or(env, 0, |env| {
        let mut prefix = [0; HEADPHONE_DATA_START + BAND_BLOCK_SIZE];
        let size = env.get_array_length(&packet)? as usize;
        if size == HEADPHONE_FRAME_SIZE {
            // The first block is the readback; the remaining three have unknown roles.
            env.get_byte_array_region(packet, 0, &mut prefix)?;
        }
        if headphone_frame_admission(size, prefix[6] as u8) != HeadphoneFrameAdmission::Valid {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Invalid headphone accommodation packet",
            )?;
            return Ok(0);
        }
        let mut gains = [0.0; 8];
        for (gain, bytes) in gains
            .iter_mut()
            .zip(prefix[HEADPHONE_DATA_START..].as_chunks::<4>().0)
        {
            *gain = f32::from_le_bytes(bytes.map(|byte| byte as u8));
        }
        env.set_float_array_region(bands, 0, &gains)?;
        Ok(i32::from(prefix[10] == 1) | (i32::from(prefix[11] == 1) << 1))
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
}
