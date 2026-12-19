use jni::{
    JNIEnv,
    errors::Result as JniResult,
    objects::{JCharArray, JObject, JString},
    sys::{jint, jstring},
};
use std::ptr;

const DEVICE_LOG_PREFIX: &str = "AirPods: ";
const STORED_OPCODE_OFFSET: usize = DEVICE_LOG_PREFIX.len() + 4 * 3;
const STORED_PREFIX_UNITS: usize = STORED_OPCODE_OFFSET + 2;

fn key_summary(prefix: &str, bytes: jint) -> String {
    format!("{prefix}Proximity key response ({bytes} bytes, payload hidden)")
}

fn stored_entry_redaction(
    prefix: &[u16; STORED_PREFIX_UNITS],
    entry_length: jint,
) -> Option<String> {
    // Legacy logs compare the opcode at a fixed UTF-16 offset, even in a malformed entry.
    let opcode = [u16::from(b'3'), u16::from(b'1')];
    let is_device = DEVICE_LOG_PREFIX
        .bytes()
        .zip(prefix)
        .all(|(byte, &unit)| u16::from(byte) == unit);
    if !is_device || prefix[STORED_OPCODE_OFFSET..] != opcode {
        return None;
    }
    let bytes = (entry_length - DEVICE_LOG_PREFIX.len() as jint + 1) / 3;
    Some(key_summary(DEVICE_LOG_PREFIX, bytes))
}

fn redact_stored(
    env: &JNIEnv,
    units: &[u16; STORED_PREFIX_UNITS],
    length: jint,
) -> JniResult<jstring> {
    match stored_entry_redaction(units, length) {
        Some(redacted) => Ok(env.new_string(redacted)?.into_raw()),
        None => Ok(ptr::null_mut()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacpDiagnostics_keySummary(
    env: JNIEnv,
    _: JObject,
    byte_count: jint,
) -> jstring {
    crate::jni_or(env, ptr::null_mut(), |env| {
        Ok(env.new_string(key_summary("", byte_count))?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacpDiagnostics_redactStored(
    env: JNIEnv,
    _: JObject,
    prefix: JCharArray,
    entry_length: jint,
) -> jstring {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut units = [0; STORED_PREFIX_UNITS];
        env.get_char_array_region(&prefix, 0, &mut units)?;
        redact_stored(env, &units, entry_length)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacpDiagnostics_redactStoredEntry(
    env: JNIEnv,
    _: JObject,
    entry: JString,
    length: jint,
) -> jstring {
    crate::jni_or(env, ptr::null_mut(), |env| {
        if length < STORED_PREFIX_UNITS as jint {
            return Ok(ptr::null_mut());
        }
        let mut units = [0; STORED_PREFIX_UNITS];
        crate::java_utf16::read_prefix(env, &entry, &mut units)?;
        redact_stored(env, &units, length)
    })
}
