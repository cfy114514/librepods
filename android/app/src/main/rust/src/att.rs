use jni::JNIEnv;
use jni::errors::Result as JniResult;
use jni::objects::{JByteArray, JObject};
use jni::sys::{jbyteArray, jint};
use std::ptr;

const ERROR_RESPONSE: u8 = 0x01;
const READ_REQUEST: u8 = 0x0a;
const READ_RESPONSE: u8 = 0x0b;
const WRITE_REQUEST: u8 = 0x12;
const WRITE_RESPONSE: u8 = 0x13;
const NOTIFICATION: u8 = 0x1b;
const IGNORED: jint = -1;
const TRUNCATED_NOTIFICATION: jint = -2;
const REPLY_BASE: jint = 0x100;

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAtt_encodeRequest(
    env: JNIEnv,
    _: JObject,
    handle: jint,
    value: JByteArray,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let Ok(handle) = u16::try_from(handle) else {
            env.throw_new("java/lang/IllegalArgumentException", "Invalid ATT handle")?;
            return Ok(ptr::null_mut());
        };
        let read = value.is_null();
        let size = if read {
            0
        } else {
            env.get_array_length(&value)?
        };
        let Some(length) = size.checked_add(3) else {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "ATT request is too large",
            )?;
            return Ok(ptr::null_mut());
        };
        let mut local = [0i8; 512];
        let mut large;
        let packet = if let Some(bytes) = local.get_mut(..length as usize) {
            bytes
        } else {
            large = vec![0; length as usize];
            &mut large[..]
        };
        let [low, high] = handle.to_le_bytes();
        let opcode = if read { READ_REQUEST } else { WRITE_REQUEST };
        packet[..3].copy_from_slice(&[opcode as i8, low as i8, high as i8]);
        if size > 0 {
            env.get_byte_array_region(value, 0, &mut packet[3..])?;
        }
        let output = env.new_byte_array(length)?;
        env.set_byte_array_region(&output, 0, packet)?;
        Ok(output.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAtt_inspectFrame(
    env: JNIEnv,
    _: JObject,
    frame: JByteArray,
    size: jint,
) -> jint {
    crate::jni_or(env, -1, |env| inspect_frame(env, frame, size))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_AttReaderFrame_inspect(
    env: JNIEnv,
    _: JObject,
    frame: JByteArray,
    size: jint,
) -> jint {
    crate::jni_or(env, IGNORED, |env| {
        Ok(reader_route(inspect_frame(env, frame, size)?))
    })
}

fn inspect_frame(env: &JNIEnv, frame: JByteArray, size: jint) -> JniResult<jint> {
    if size <= 0 || size > env.get_array_length(&frame)? {
        return Ok(-1);
    }
    let mut head = [0i8; 3];
    env.get_byte_array_region(frame, 0, &mut head[..size.min(3) as usize])?;
    let [opcode, low, high] = head.map(|byte| byte as u8);
    // The third byte is part of the little-endian attribute handle for notifications.
    let kind = match opcode {
        ERROR_RESPONSE if size == 5 => 1,
        NOTIFICATION if size >= 3 => 2,
        NOTIFICATION => 3,
        _ => 0,
    };
    Ok(jint::from_le_bytes([opcode, low, high, kind]))
}

fn reader_route(frame: jint) -> jint {
    let [opcode, low, high, kind] = frame.to_le_bytes();
    match (opcode, kind) {
        (READ_RESPONSE | WRITE_RESPONSE, _) | (ERROR_RESPONSE, 1) => REPLY_BASE + frame,
        (NOTIFICATION, 2) if high == 0 => jint::from(low),
        (NOTIFICATION, 3) => TRUNCATED_NOTIFICATION,
        _ => IGNORED,
    }
}
