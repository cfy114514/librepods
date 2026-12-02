use jni::JNIEnv;
use jni::errors::{Error, Result as JniResult};
use jni::objects::{JByteArray, JFloatArray, JObject, JThrowable};
use jni::sys::{jboolean, jbyteArray, jfloatArray};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;

// Both characteristics have a four-byte header and two twelve-float channel blocks.
// The last float was optional on earlier transparency firmware.
const BASE_BYTES: usize = 100;
const FULL_BYTES: usize = 104;
const BANDS: usize = 8;

#[derive(Debug, PartialEq)]
enum FrameError {
    Underflow,
    Overflow,
    MissingBand(usize),
}

fn decode<'a>(
    frame: &[u8],
    hearing_aid: bool,
    output: &'a mut [f32; FULL_BYTES / 4],
) -> Result<Option<&'a [f32]>, FrameError> {
    if frame.len() < if hearing_aid { FULL_BYTES } else { 50 } {
        return Ok(None);
    }
    if frame.len() < BASE_BYTES {
        return Err(FrameError::Underflow);
    }
    let words = frame[..frame.len().min(FULL_BYTES)].as_chunks::<4>().0;
    for (value, word) in output.iter_mut().zip(words) {
        *value = f32::from_le_bytes(*word);
    }
    Ok(Some(&output[..words.len()]))
}

fn band_counts(hearing_aid: bool, left: usize, right: usize) -> Result<(usize, usize), FrameError> {
    if hearing_aid {
        if left < BANDS {
            return Err(FrameError::MissingBand(left));
        }
        if right < BANDS {
            return Err(FrameError::MissingBand(right));
        }
        Ok((BANDS, BANDS))
    } else if left.saturating_add(right) > 2 * BANDS {
        Err(FrameError::Overflow)
    } else {
        Ok((left, right))
    }
}

fn write(
    frame: &mut [u8],
    hearing_aid: bool,
    enabled: bool,
    left: &[f32],
    right: &[f32],
    controls: &[f32; 8],
    voice: Option<f32>,
) -> Result<usize, FrameError> {
    let required = if hearing_aid || voice.is_some() {
        FULL_BYTES
    } else {
        BASE_BYTES
    };
    if frame.len() < required {
        return Err(FrameError::Overflow);
    }
    if hearing_aid {
        frame[2] = 0x64;
    } else {
        frame[..4].copy_from_slice(&(if enabled { 1f32 } else { 0f32 }).to_le_bytes());
    }
    let values = left
        .iter()
        .chain(&controls[..4])
        .chain(right)
        .chain(&controls[4..])
        .chain(voice.as_ref());
    let (words, _) = frame[4..required].as_chunks_mut::<4>();
    for (word, value) in words.iter_mut().zip(values) {
        *word = value.to_le_bytes();
    }
    Ok(required)
}

impl FrameError {
    fn throw(self, env: &mut JNIEnv) -> Error {
        let mut buffer_exception = |class| {
            let exception = env.new_object(class, "()V", &[])?;
            env.throw(JThrowable::from(exception))
        };
        let thrown = match self {
            Self::Underflow => buffer_exception("java/nio/BufferUnderflowException"),
            Self::Overflow => buffer_exception("java/nio/BufferOverflowException"),
            Self::MissingBand(n) => env.throw_new(
                "java/lang/ArrayIndexOutOfBoundsException",
                format!("Index {n} out of bounds for length {n}"),
            ),
        };
        thrown.err().unwrap_or(Error::JavaException)
    }
}

// Older frames omit the voice value. Firmware may also append unknown trailing bytes.
fn read_frame(env: &JNIEnv, frame: &JByteArray) -> JniResult<([u8; FULL_BYTES], usize)> {
    let length = (env.get_array_length(frame)? as usize).min(FULL_BYTES);
    let mut bytes = [0i8; FULL_BYTES];
    env.get_byte_array_region(frame, 0, &mut bytes[..length])?;
    Ok((bytes.map(|b| b as u8), length))
}

fn jni_call<T>(
    env: &mut JNIEnv,
    fallback: T,
    action: impl FnOnce(&mut JNIEnv) -> JniResult<T>,
) -> T {
    let error = match catch_unwind(AssertUnwindSafe(|| action(env))) {
        Ok(Ok(value)) => return value,
        _ if env.exception_check().unwrap_or(true) => return fallback,
        Ok(Err(error)) => error.to_string(),
        Err(_) => String::from("Unexpected error in hearing settings codec"),
    };
    let _ = env.throw_new("java/lang/IllegalStateException", error);
    fallback
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeHearing_decode(
    mut env: JNIEnv,
    _object: JObject,
    frame: JByteArray,
    hearing_aid: jboolean,
) -> jfloatArray {
    jni_call(&mut env, ptr::null_mut(), |env| {
        let (frame, length) = read_frame(env, &frame)?;
        let mut output = [0f32; FULL_BYTES / 4];
        let Some(values) =
            decode(&frame[..length], hearing_aid != 0, &mut output).map_err(|e| e.throw(env))?
        else {
            return Ok(ptr::null_mut());
        };
        let result = env.new_float_array(values.len() as i32)?;
        env.set_float_array_region(&result, 0, values)?;
        Ok(result.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeHearing_encodeFrame(
    mut env: JNIEnv,
    _object: JObject,
    frame: JByteArray,
    enabled: jboolean,
    left: JFloatArray,
    right: JFloatArray,
    left_amplification: f32,
    left_tone: f32,
    left_boost: jboolean,
    left_noise: f32,
    right_amplification: f32,
    right_tone: f32,
    right_boost: jboolean,
    right_noise: f32,
    has_voice: jboolean,
    voice: f32,
) -> jbyteArray {
    jni_call(&mut env, ptr::null_mut(), |env| {
        let hearing_aid = !frame.is_null();
        let (left_len, right_len) = band_counts(
            hearing_aid,
            env.get_array_length(&left)? as usize,
            env.get_array_length(&right)? as usize,
        )
        .map_err(|e| e.throw(env))?;
        let mut left_values = [0f32; 2 * BANDS];
        let mut right_values = [0f32; 2 * BANDS];
        env.get_float_array_region(&left, 0, &mut left_values[..left_len])?;
        env.get_float_array_region(&right, 0, &mut right_values[..right_len])?;

        let (mut bytes, length) = if hearing_aid {
            read_frame(env, &frame)?
        } else {
            ([0; FULL_BYTES], FULL_BYTES)
        };
        let encoded = write(
            &mut bytes[..length],
            hearing_aid,
            enabled != 0,
            &left_values[..left_len],
            &right_values[..right_len],
            &[
                left_amplification,
                left_tone,
                f32::from(left_boost != 0),
                left_noise,
                right_amplification,
                right_tone,
                f32::from(right_boost != 0),
                right_noise,
            ],
            (has_voice != 0).then_some(voice),
        )
        .map_err(|e| e.throw(env))?;
        if !hearing_aid {
            return Ok(env.byte_array_from_slice(&bytes[..encoded])?.into_raw());
        }
        env.set_byte_array_region(&frame, 0, &bytes.map(|b| b as i8)[..encoded])
            .map(|()| frame.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn legacy_lengths_and_exceptions() {
        let mut output = [0.; FULL_BYTES / 4];
        for length in 0..=110 {
            let frame = vec![0; length];
            assert_eq!(
                decode(&frame, true, &mut output).unwrap().is_some(),
                length >= FULL_BYTES
            );
            match length {
                0..50 => assert_eq!(decode(&frame, false, &mut output), Ok(None)),
                50..100 => assert_eq!(
                    decode(&frame, false, &mut output),
                    Err(FrameError::Underflow)
                ),
                _ => assert_eq!(
                    decode(&frame, false, &mut output).unwrap().unwrap().len(),
                    length.min(FULL_BYTES) / 4
                ),
            }
        }
        assert_eq!(band_counts(true, 0, 7), Err(FrameError::MissingBand(0)));
        assert_eq!(band_counts(true, 9, 7), Err(FrameError::MissingBand(7)));
        assert_eq!(band_counts(false, 10, 7), Err(FrameError::Overflow));
        assert_eq!(band_counts(false, 16, 0), Ok((16, 0)));
    }

    #[test]
    fn preserves_device_header_tail_and_channel_order() {
        let left = [1f32; 9];
        let mut output = [0.; FULL_BYTES / 4];
        let right = [2f32; 8];
        let controls = [3., 4., 1., 6., 7., 8., 0., 10.];
        let mut frame = [0xAB; FULL_BYTES + 5];
        let (l, r) = band_counts(true, left.len(), right.len()).unwrap();
        write(
            &mut frame,
            true,
            false,
            &left[..l],
            &right[..r],
            &controls,
            Some(-0.0),
        )
        .unwrap();
        assert_eq!(&frame[..4], &[0xAB, 0xAB, 0x64, 0xAB]);
        assert_eq!(&frame[FULL_BYTES..], &[0xAB; 5]);
        let fields = decode(&frame, true, &mut output).unwrap().unwrap();
        assert_eq!(fields[1..9], left[..8]);
        assert_eq!(fields[9..13], controls[..4]);
        assert_eq!(fields[13..21], right);
        assert_eq!(fields[21..25], controls[4..]);
        assert_eq!(fields[25].to_bits(), (-0f32).to_bits());
    }
}
