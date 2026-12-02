//! Streaming RIFF decoding and PCM gain. The Java caller owns the stream and
//! reusable buffers. Native code never retains them between calls.
use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{JByteArray, JObject, JShortArray, JThrowable, JValue};
use jni::sys::{jfloat, jint, jlong};
use std::slice;

mod wave_header;

const PCM_BLOCK_BYTES: usize = 4096;

struct JavaWaveInput<'env, 'local> {
    env: &'env mut JNIEnv<'local>,
    stream: JObject<'local>,
    scratch: JByteArray<'local>,
}

impl JavaWaveInput<'_, '_> {
    fn read_java_int(&mut self, method: &str) -> Result<i32> {
        self.env.call_method(&self.stream, method, "()I", &[])?.i()
    }
}

impl wave_header::Input for JavaWaveInput<'_, '_> {
    type Error = Error;

    fn read_int(&mut self) -> Result<i32> {
        self.read_java_int("readInt")
    }

    fn read<const N: usize>(&mut self) -> Result<[u8; N]> {
        // Reuse the Kotlin reader's PCM buffer while reading the header.
        self.env.call_method(
            &self.stream,
            "readFully",
            "([BII)V",
            &[JValue::Object(&self.scratch), 0.into(), (N as i32).into()],
        )?;
        let mut bytes = [0_i8; N];
        self.env
            .get_byte_array_region(&self.scratch, 0, &mut bytes)?;
        Ok(bytes.map(|byte| byte as u8))
    }

    fn try_skip(&mut self, count: i64) -> Result<i64> {
        self.env
            .call_method(&self.stream, "skip", "(J)J", &[count.into()])?
            .j()
    }

    fn read_byte(&mut self) -> Result<i32> {
        self.read_java_int("read")
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_audio_NativeWave_readHeader<'local>(
    env: JNIEnv<'local>,
    _: JObject<'local>,
    input: JObject<'local>,
    scratch: JByteArray<'local>,
    limit: jlong,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        let result = wave_header::parse(
            &mut JavaWaveInput {
                env,
                stream: input,
                scratch,
            },
            limit,
        );
        match result {
            Ok(header) => Ok(header),
            Err(wave_header::Error::Read(error)) => Err(error),
            Err(wave_header::Error::Malformed(message)) => {
                env.throw_new("java/lang/IllegalArgumentException", message)?;
                Err(Error::JavaException)
            }
            Err(wave_header::Error::SkipEof) => {
                let eof = env.new_object("java/io/EOFException", "()V", &[])?;
                env.throw(JThrowable::from(eof))?;
                Err(Error::JavaException)
            }
        }
    })
}

fn convert(bytes: &[i8], dest: &mut [i16], width: usize) {
    match width {
        1 => {
            for (sample, &byte) in dest.iter_mut().zip(bytes) {
                *sample = (i16::from(byte as u8) - 128) << 8;
            }
        }
        4 => {
            for (sample, bytes) in dest.iter_mut().zip(bytes.as_chunks::<4>().0) {
                let value = f32::from_le_bytes(bytes.map(|byte| byte as u8));
                *sample = if value.is_finite() {
                    round_pcm16(value.clamp(-1., 1.) * 32768.)
                } else {
                    0
                };
            }
        }
        _ => unreachable!("validated sample width"),
    }
}

fn round_pcm16(value: f32) -> i16 {
    // Kotlin roundToInt rounds ties toward +infinity. Widen before adding the bias.
    (f64::from(value) + 0.5).floor() as i16
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_audio_NativeWave_decode(
    env: JNIEnv,
    _: JObject,
    bytes: JByteArray,
    dest: JShortArray,
    samples: jint,
    bits: jint,
) {
    crate::jni_or(env, (), |env| {
        let width = (bits / 8) as usize;
        if !matches!(bits, 8 | 16 | 32)
            || !(0..=PCM_BLOCK_BYTES as jint).contains(&samples)
            || samples as usize * width > PCM_BLOCK_BYTES
        {
            return env.throw_new("java/lang/IllegalArgumentException", "Invalid PCM buffer");
        }
        let len = samples as usize;
        if bits == 16 {
            let mut output = [0_i16; PCM_BLOCK_BYTES / 2];
            let output = &mut output[..len];
            // SAFETY: The exclusive sample slice has no padding and every bit pattern is valid.
            let pcm = unsafe { slice::from_raw_parts_mut(output.as_mut_ptr().cast(), len * width) };
            env.get_byte_array_region(bytes, 0, pcm)?;
            #[cfg(target_endian = "big")]
            for sample in output.iter_mut() {
                *sample = i16::from_le(*sample);
            }
            return env.set_short_array_region(dest, 0, output);
        }

        let mut source = [0_i8; PCM_BLOCK_BYTES];
        let mut output = [0_i16; PCM_BLOCK_BYTES];
        let source = &mut source[..len * width];
        let output = &mut output[..len];
        env.get_byte_array_region(bytes, 0, source)?;
        convert(source, output, width);
        env.set_short_array_region(dest, 0, output)
    })
}

fn scale_pcm16(samples: &mut [i16], gain: f32) {
    let half_steps = (gain * 2.) as i32;
    if gain == half_steps as f32 * 0.5 {
        for sample in samples {
            let scaled = (i32::from(*sample) * half_steps + 1) >> 1;
            *sample = scaled.clamp(i32::from(i16::MIN), i32::from(i16::MAX)) as i16;
        }
    } else {
        for sample in samples {
            let value = f32::from(*sample) * gain;
            let integral = value as i32;
            let fraction = value - integral as f32;
            // Testing the remainder preserves ties and cannot round an adjacent f32
            // to a tie before the integer conversion.
            let rounded = integral + i32::from(fraction >= 0.5) - i32::from(fraction < -0.5);
            *sample = rounded.clamp(i32::from(i16::MIN), i32::from(i16::MAX)) as i16;
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_audio_NativePcmGain_apply(
    env: JNIEnv,
    _: JObject,
    pcm: JShortArray,
    samples: jint,
    gain: jfloat,
) {
    crate::jni_or(env, (), |env| {
        if !(0. ..=2.).contains(&gain) || !(0..=env.get_array_length(&pcm)?).contains(&samples) {
            return env.throw_new(
                "java/lang/IllegalArgumentException",
                "Invalid PCM gain parameters",
            );
        }
        // Process the relay's reusable array in fixed-size blocks without a heap buffer.
        let mut scratch = [0_i16; 512];
        let mut offset = 0;
        while offset < samples {
            let len = ((samples - offset) as usize).min(scratch.len());
            let block = &mut scratch[..len];
            env.get_short_array_region(&pcm, offset, block)?;
            scale_pcm16(block, gain);
            env.set_short_array_region(&pcm, offset, block)?;
            offset += len as jint;
        }
        Ok(())
    })
}
