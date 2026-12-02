use crate::equalizer::{HEADPHONE_FRAME_SIZE, headphone_frame_admission};
use jni::JNIEnv;
use jni::errors::{Error, Result as JniResult};
use jni::objects::{JByteArray, JIntArray, JObject, JString, JValue};
use jni::sys::{
    JNI_FALSE, JNI_TRUE, jboolean, jbyte, jbyteArray, jint, jlong, jlongArray, jobjectArray,
};
use std::ptr;

mod diagnostics;
mod proximity;
mod routing;

pub(crate) const HEADER: [u8; 4] = [4, 0, 4, 0];
const BATTERY_INFO: u8 = 4;
const EAR_DETECTION: u8 = 6;
const CONTROL_COMMAND: u8 = 9;
const AUDIO_SOURCE: u8 = 0x0e;
const REQUEST_NOTIFICATIONS: u8 = 0x0f;
const SMART_ROUTING_RESPONSE: u8 = 0x11;
const HEAD_TRACKING: u8 = 0x17;
const STEM_PRESS: u8 = 0x19;
const RENAME: u8 = 0x1a;
const MAX_RENAME_BYTES: usize = u8::MAX as usize;
const INFORMATION: u8 = 0x1d;
const ENABLE_HEADPHONE_EQ: u8 = 0x29;
const CONNECTED_DEVICES: u8 = 0x2e;
const REQUEST_PROXIMITY_KEYS: u8 = 0x30;
const PROXIMITY_KEYS_RESPONSE: u8 = 0x31;
const CONVERSATION_AWARENESS: u8 = 0x4b;
const SET_FEATURE_FLAGS: u8 = 0x4d;
const HEADPHONE_ACCOMMODATION: u8 = 0x53;
pub(crate) const CUSTOM_EQ: u8 = 0x63;
const BATTERY_INFO_SIZE: usize = 22;
const CONNECTED_DEVICES_HEADER_SIZE: usize = 9;
const CONNECTED_DEVICE_SIZE: usize = 8;
const MAX_CONNECTED_DEVICES: usize = u8::MAX as usize;
const MAX_CONNECTED_DEVICES_FRAME_SIZE: usize =
    CONNECTED_DEVICES_HEADER_SIZE + CONNECTED_DEVICE_SIZE * MAX_CONNECTED_DEVICES;

const INVALID_HEADER: jlong = -1;
const SHORT_HEADER: jlong = -2;
const TRUNCATED_PAYLOAD: jlong = -3;
const INVALID_STEM_PRESS_SIZE: jlong = 1 << 16;

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_inspectFrame(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, INVALID_HEADER, |env| {
        let size = env.get_array_length(&packet)? as usize;
        inspect_frame(
            size,
            |offset, bytes| env.get_byte_array_region(&packet, offset as jint, bytes),
            || env.convert_byte_array(&packet),
        )
    })
}

// Keep the generic byte reader in the same optimized path as the JNI adapter.
#[inline(always)]
fn inspect_frame<E>(
    size: usize,
    mut read_region: impl FnMut(usize, &mut [i8]) -> Result<(), E>,
    read_all: impl FnOnce() -> Result<Vec<u8>, E>,
) -> Result<i64, E> {
    // Read the fields needed for both admission and short event payloads.
    let mut prefix = [0; 13];
    let available = size.min(prefix.len());
    read_region(0, &mut prefix[..available])?;
    if !has_header(&prefix[..available]) {
        return Ok(INVALID_HEADER);
    }
    if size < 6 {
        return Ok(SHORT_HEADER);
    }
    let prefix = prefix.map(|byte| byte as u8);
    let opcode = prefix[4];
    let minimum = match opcode {
        BATTERY_INFO => BATTERY_INFO_SIZE,
        CONTROL_COMMAND => 11,
        EAR_DETECTION | STEM_PRESS => 8,
        CONVERSATION_AWARENESS => 10,
        INFORMATION | PROXIMITY_KEYS_RESPONSE => 7,
        AUDIO_SOURCE | CUSTOM_EQ => 13,
        CONNECTED_DEVICES => CONNECTED_DEVICES_HEADER_SIZE,
        SMART_ROUTING_RESPONSE | HEAD_TRACKING => 12,
        HEADPHONE_ACCOMMODATION => HEADPHONE_FRAME_SIZE,
        _ => 6,
    };
    if size < minimum {
        return Ok(TRUNCATED_PAYLOAD);
    }
    let payload = match opcode {
        BATTERY_INFO => battery_session_frame(size, prefix[5], prefix[6]),
        CONTROL_COMMAND => pack_control(prefix[6], [prefix[7], prefix[8], prefix[9], prefix[10]]),
        EAR_DETECTION => {
            // Report the original positions, but use the final pair for media policy.
            let policy = if size <= prefix.len() {
                [prefix[size - 2], prefix[size - 1]]
            } else {
                let mut tail = [0; 2];
                read_region(size - 2, &mut tail)?;
                tail.map(|byte| byte as u8)
            };
            let worn = i64::from(policy[0] == 0) + i64::from(policy[1] == 0);
            let reported = i64::from(u16::from_le_bytes([prefix[6], prefix[7]]));
            reported | (worn << 16) | (i64::from(size == 8) << 18) | ear_playback_plans(worn)
        }
        CONVERSATION_AWARENESS if size == 10 && prefix[5..8] == [0, 2, 0] => {
            let level = prefix[9];
            let phase = match level {
                1 | 2 => 1,
                3 | 6 | 8 | 9 => 2,
                _ => 0,
            };
            // The low nine bits hold level + 1, leaving zero for a malformed notification.
            (i64::from(level) + 1) | (phase << 9)
        }
        STEM_PRESS if size == 8 => i64::from(u16::from_le_bytes([prefix[6], prefix[7]])),
        STEM_PRESS => INVALID_STEM_PRESS_SIZE,
        AUDIO_SOURCE => pack_audio_source(&prefix[6..]),
        SMART_ROUTING_RESPONSE => routing_reply(size, read_region, read_all)?,
        HEADPHONE_ACCOMMODATION => headphone_frame_admission(size, prefix[6]) as jlong,
        HEAD_TRACKING => {
            let declared = u16::from_le_bytes([prefix[10], prefix[11]]);
            if prefix[5] != 0 || usize::from(declared) != size - minimum {
                return Ok(TRUNCATED_PAYLOAD);
            }
            0
        }
        _ => 0,
    };
    Ok((payload << 8) | i64::from(opcode))
}

/// The caller selects four effect flags using its preceding standard wear count (0, 1, or 2).
fn ear_playback_plans(current: i64) -> i64 {
    (0..=2).fold(0, |packed, previous| {
        let changed = previous != current;
        let restore = previous == 0 && current > 0;
        let force_pause = current == 0;
        let play = changed && (current == 2 || (previous == 0 && current == 1));
        let pause = changed && !play;
        let flags = i64::from(restore)
            | (i64::from(force_pause) << 1)
            | (i64::from(play) << 2)
            | (i64::from(pause) << 3);
        packed | (flags << (19 + 4 * previous))
    })
}

fn pack_control(identifier: u8, value: [u8; 4]) -> jlong {
    let count = value
        .iter()
        .rposition(|&byte| byte != 0)
        .map_or(1, |index| index as u8 + 1);
    let [a, b, c, d] = value;
    i64::from_le_bytes([identifier, a, b, c, d, count, 0, 0])
}

fn control_command(mut packet: &[u8]) -> Result<i64, &'static str> {
    while let Some(payload) = packet.strip_prefix(&HEADER) {
        packet = payload;
    }
    let &[opcode, _, identifier, a, b, c, d] = packet
        .first_chunk::<7>()
        .ok_or("Too short for ControlCommand")?;
    if opcode != CONTROL_COMMAND {
        return Err("Invalid opcode");
    }
    Ok(pack_control(identifier, [a, b, c, d]))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeControlCommand(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        let size = env.get_array_length(&packet)? as usize;
        let mut storage = [0; 16];
        let decoded = if let Some(bytes) = storage.get_mut(..size) {
            env.get_byte_array_region(packet, 0, bytes)?;
            control_command(&storage.map(|byte| byte as u8)[..size])
        } else {
            control_command(&env.convert_byte_array(packet)?)
        };
        decoded.or_else(|message| invalid_packet(env, message))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeControlCommand(
    env: JNIEnv,
    _: JObject,
    identifier: jbyte,
    value: JByteArray,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut data = [0; 4];
        let size = data.len().min(env.get_array_length(&value)? as usize);
        env.get_byte_array_region(value, 0, &mut data[..size])?;
        let packet = framed_control_command(identifier as u8, data.map(|byte| byte as u8));
        Ok(env.byte_array_from_slice(&packet)?.into_raw())
    })
}

fn framed_control_command(identifier: u8, data: [u8; 4]) -> [u8; 11] {
    let mut packet = [0; 11];
    packet[..4].copy_from_slice(&HEADER);
    packet[4] = CONTROL_COMMAND;
    packet[6] = identifier;
    packet[7..].copy_from_slice(&data);
    packet
}

const INTERACTIVE_CONTROL_VALUES: [(u8, std::ops::RangeInclusive<u8>); 4] = [
    (0x0d, 1..=4),  // Listening mode
    (0x28, 1..=2),  // Conversation Awareness
    (0x26, 1..=2),  // Personalized Volume
    (0x39, 0..=15), // Stem configuration
];

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_interactiveControlIdentifiers(
    env: JNIEnv,
    _: JObject,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let identifiers = INTERACTIVE_CONTROL_VALUES.map(|(identifier, _)| identifier);
        Ok(env.byte_array_from_slice(&identifiers)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_isInteractiveControlValue(
    _: JNIEnv,
    _: JObject,
    identifier: jbyte,
    value: jbyte,
) -> jboolean {
    jboolean::from(
        INTERACTIVE_CONTROL_VALUES
            .iter()
            .any(|(id, range)| *id == identifier as u8 && range.contains(&(value as u8))),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeStartupRequest(
    env: JNIEnv,
    _: JObject,
    opcode: jbyte,
    key_mask: jbyte,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        // Selector zero is the complete handshake, with its own header.
        if opcode == 0 {
            let packet = [0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0];
            return Ok(env.byte_array_from_slice(&packet)?.into_raw());
        }
        let request_keys = [REQUEST_PROXIMITY_KEYS, 0, key_mask as u8, 0];
        let payload: &[u8] = match opcode as u8 {
            REQUEST_NOTIFICATIONS => &[REQUEST_NOTIFICATIONS, 0, 255, 255, 255, 255],
            SET_FEATURE_FLAGS => &[SET_FEATURE_FLAGS, 0, 0xd7, 0, 0, 0, 0, 0, 0, 0],
            REQUEST_PROXIMITY_KEYS => &request_keys,
            ENABLE_HEADPHONE_EQ => &[ENABLE_HEADPHONE_EQ, 0, 0, 255, 255, 255, 255, 255, 255, 255],
            HEAD_TRACKING => &[HEAD_TRACKING, 0, 0, 0, 0x10, 0, 4, 0, 8, 1, 0x22, 0],
            _ => return invalid_packet(env, "Unsupported AACP startup request"),
        };
        let mut packet = [0; HEADER.len() + 12];
        let length = HEADER.len() + payload.len();
        packet[..HEADER.len()].copy_from_slice(&HEADER);
        packet[HEADER.len()..length].copy_from_slice(payload);
        Ok(env.byte_array_from_slice(&packet[..length])?.into_raw())
    })
}

#[repr(i32)]
enum RenameError {
    TooLong = 1,
    Invalid = 2,
}

fn rename_name_bytes(
    env: &JNIEnv,
    name: &JString,
    mut bytes: Option<&mut [u8]>,
) -> JniResult<Result<u8, RenameError>> {
    if name.is_null() {
        return Err(Error::NullPtr("rename name"));
    }

    let raw = env.get_native_interface();
    // SAFETY: The current JNI invocation provides a valid interface and a non-null String.
    // The region copy writes exactly `length` code units into a buffer of at least that size.
    let mut units = [0; MAX_RENAME_BYTES];
    let length = unsafe {
        let interface = &**raw;
        let get_length = interface
            .GetStringLength
            .ok_or(Error::JNIEnvMethodNotFound("GetStringLength"))?;
        let length = get_length(raw, name.as_raw());
        if length as usize > units.len() {
            return Ok(Err(RenameError::TooLong));
        }
        let get_region = interface
            .GetStringRegion
            .ok_or(Error::JNIEnvMethodNotFound("GetStringRegion"))?;
        get_region(raw, name.as_raw(), 0, length, units.as_mut_ptr());
        length as usize
    };
    if env.exception_check()? {
        return Err(Error::JavaException);
    }

    let mut byte_count = 0;
    for character in char::decode_utf16(units[..length].iter().copied()) {
        let Ok(character) = character else {
            return Ok(Err(RenameError::Invalid));
        };
        if character == '\0' {
            return Ok(Err(RenameError::Invalid));
        }
        let end = byte_count + character.len_utf8();
        // Check every code unit before reporting byte overflow so malformed names keep priority.
        if let Some(output) = bytes
            .as_deref_mut()
            .and_then(|bytes| bytes.get_mut(byte_count..end))
        {
            character.encode_utf8(output);
        }
        byte_count = end;
    }
    Ok(u8::try_from(byte_count).map_err(|_| RenameError::TooLong))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_validateRename(
    env: JNIEnv,
    _: JObject,
    name: JString,
) -> jint {
    crate::jni_or(env, RenameError::Invalid as jint, |env| {
        Ok(rename_name_bytes(env, &name, None)?.map_or_else(|error| error as jint, |_| 0))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeRename(
    env: JNIEnv,
    _: JObject,
    name: JString,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let command_start = HEADER.len();
        let name_start = command_start + 5;
        let mut packet = [0; HEADER.len() + 5 + MAX_RENAME_BYTES];
        let Ok(byte_count) = rename_name_bytes(env, &name, Some(&mut packet[name_start..]))? else {
            return invalid_packet(env, "Invalid AirPods name");
        };
        packet[..command_start].copy_from_slice(&HEADER);
        packet[command_start..name_start].copy_from_slice(&[RENAME, 0, 1, byte_count, 0]);
        let end = name_start + usize::from(byte_count);
        Ok(env.byte_array_from_slice(&packet[..end])?.into_raw())
    })
}

fn pack_sender(address_le: [u8; 6], metadata: u8) -> jlong {
    let [a, b, c, d, e, f] = address_le;
    i64::from_le_bytes([a, b, c, d, e, f, metadata, 0])
}

fn pack_audio_source(fields: &[u8]) -> jlong {
    let &[a, b, c, d, e, f, kind] = fields.first_chunk().expect("checked audio source length");
    pack_sender([a, b, c, d, e, f], kind)
}

fn routing_flags(packet: &[u8]) -> u8 {
    const NO_DEVICE_TYPE: u8 = 6;
    let mut device_type = NO_DEVICE_TYPE;
    let mut events = 0;
    for (offset, &first) in packet.iter().enumerate() {
        // Type priority is independent of where its ASCII tag occurs in the binary reply.
        let tail = &packet[offset..];
        match first {
            b'i' if tail.starts_with(b"iPad") => device_type = 1,
            b'M' if device_type > 2 && tail.starts_with(b"Mac") => device_type = 2,
            b'i' if device_type > 3 && tail.starts_with(b"iPhone") => device_type = 3,
            b'L' if device_type > 4 && tail.starts_with(b"Linux") => device_type = 4,
            b'A' if device_type > 5 && tail.starts_with(b"Android") => device_type = 5,
            b'S' if tail.starts_with(b"SetOwnershipToFalse") => events |= 1,
            b'R' if tail.starts_with(b"ReverseBannerTapped") => events |= 2,
            b'S' if tail.starts_with(b"ShowNearbyUI") => events |= 4,
            _ => continue,
        }
        if device_type == 1 && events == 7 {
            break;
        }
    }
    let device_type = if device_type == NO_DEVICE_TYPE {
        0
    } else {
        device_type
    };
    (device_type << 3) | events
}

fn routing_reply<E>(
    size: usize,
    read_region: impl FnOnce(usize, &mut [i8]) -> Result<(), E>,
    read_all: impl FnOnce() -> Result<Vec<u8>, E>,
) -> Result<i64, E> {
    let mut stack = [0u8; 256];
    let oversized;
    let packet = if let Some(data) = stack.get_mut(..size) {
        // SAFETY: i8 and u8 have the same size and alignment, and all bit patterns are valid.
        let bytes = unsafe { std::slice::from_raw_parts_mut(data.as_mut_ptr().cast(), size) };
        read_region(0, bytes)?;
        &*data
    } else {
        oversized = read_all()?;
        &oversized[..]
    };
    let address = packet[6..].first_chunk().expect("checked reply length");
    Ok(pack_sender(*address, routing_flags(packet)))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeAudioSource(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        if env.get_array_length(&packet)? < 13 {
            return invalid_packet(env, "Data array too short to parse Audio Source Response");
        }
        let mut payload = [0; 9];
        env.get_byte_array_region(packet, 4, &mut payload)?;
        let payload = payload.map(|byte| byte as u8);
        if payload[0] != AUDIO_SOURCE {
            return invalid_packet(env, "Data array does not start with AUDIO_SOURCE opcode");
        }
        Ok(pack_audio_source(&payload[2..]))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeStemPress(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jint {
    crate::jni_or(env, 0, |env| {
        if env.get_array_length(&packet)? != 8 {
            return invalid_packet(env, "Expected an 8-byte Stem Press Response");
        }
        let mut payload = [0; 4];
        env.get_byte_array_region(packet, 4, &mut payload)?;
        let [opcode, _, kind, bud] = payload;
        if opcode as u8 != STEM_PRESS {
            return invalid_packet(env, "Data array does not start with STEM_PRESS opcode");
        }
        Ok(jint::from(u16::from_le_bytes([kind as u8, bud as u8])))
    })
}

fn has_header(frame: &[i8]) -> bool {
    frame.starts_with(&HEADER.map(|byte| byte as i8))
}

fn battery_session_frame(size: usize, subopcode: u8, count: u8) -> jlong {
    jlong::from(size == BATTERY_INFO_SIZE && subopcode == 0 && count == 3)
}

fn battery_readings(payload: &[i8]) -> [[jint; 3]; 3] {
    // Keep all three slots in wire order, including unknown or repeated components.
    let mut readings = [[0; 3]; 3];
    for (reading, &[component, _, level, status, _]) in
        readings.iter_mut().zip(payload.as_chunks::<5>().0)
    {
        *reading = [component, level, status].map(|byte| jint::from(byte as u8));
    }
    readings
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_inspectBatteryFrame(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
    output: JIntArray,
) -> jlong {
    crate::jni_or(env, INVALID_HEADER, |env| {
        if env.get_array_length(&packet)? as usize != BATTERY_INFO_SIZE {
            return Ok(TRUNCATED_PAYLOAD);
        }
        let mut frame = [0; BATTERY_INFO_SIZE];
        env.get_byte_array_region(packet, 0, &mut frame)?;
        if !has_header(&frame) || frame[4] as u8 != BATTERY_INFO {
            return Ok(INVALID_HEADER);
        }
        let readings = battery_readings(&frame[7..]);
        env.set_int_array_region(output, 0, readings.as_flattened())?;
        let session_frame =
            battery_session_frame(BATTERY_INFO_SIZE, frame[5] as u8, frame[6] as u8);
        Ok((session_frame << 8) | jlong::from(BATTERY_INFO))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeBatteryReadings(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
    output: JIntArray,
) -> jboolean {
    crate::jni_or(env, JNI_FALSE, |env| {
        if env.get_array_length(&packet)? as usize != BATTERY_INFO_SIZE {
            return Ok(JNI_FALSE);
        }
        let mut payload = [0; 15];
        env.get_byte_array_region(packet, 7, &mut payload)?;
        let readings = battery_readings(&payload);
        env.set_int_array_region(output, 0, readings.as_flattened())?;
        Ok(JNI_TRUE)
    })
}

const INFORMATION_FIELDS: usize = 11;
const INFORMATION_PAYLOAD_OFFSET: usize = 6;

fn information_fields(payload: &[u8]) -> Result<[&[u8]; INFORMATION_FIELDS], &'static str> {
    let mut fields = payload
        .split(|&byte| byte == 0)
        .skip(1)
        .filter(|field| !field.is_empty());
    // The first field after the binary prefix precedes the device name.
    fields.next().ok_or("Information packet has no fields")?;
    Ok(std::array::from_fn(|_| fields.next().unwrap_or_default()))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_informationFields(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jobjectArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let size = env.get_array_length(&packet)? as usize;
        if size <= INFORMATION_PAYLOAD_OFFSET {
            return invalid_packet(env, "Truncated information packet");
        }
        let payload_size = size - INFORMATION_PAYLOAD_OFFSET;
        let mut storage = [0u8; 256];
        let mut oversized;
        let payload = if let Some(bytes) = storage.get_mut(..payload_size) {
            bytes
        } else {
            oversized = vec![0; payload_size];
            &mut oversized[..]
        };
        // SAFETY: i8 and u8 have the same size and alignment, and all bit patterns are valid.
        let bytes =
            unsafe { std::slice::from_raw_parts_mut(payload.as_mut_ptr().cast(), payload_size) };
        env.get_byte_array_region(&packet, INFORMATION_PAYLOAD_OFFSET as jint, bytes)?;
        let fields = information_fields(payload).or_else(|message| invalid_packet(env, message))?;
        let string_class = env.find_class("java/lang/String")?;
        let string_class = env.auto_local(string_class);
        let output =
            env.new_object_array(INFORMATION_FIELDS as jint, &*string_class, JObject::null())?;
        let mut utf8 = None;
        for (index, field) in fields.into_iter().enumerate() {
            let value = match std::str::from_utf8(field) {
                Ok(text) => JObject::from(env.new_string(text)?),
                Err(_) => {
                    // Keep the platform's UTF-8 replacement grouping for malformed input.
                    let charset = if let Some(charset) = &utf8 {
                        charset
                    } else {
                        let charset = env
                            .get_static_field(
                                "java/nio/charset/StandardCharsets",
                                "UTF_8",
                                "Ljava/nio/charset/Charset;",
                            )?
                            .l()?;
                        utf8.insert(env.auto_local(charset))
                    };
                    let field = env.byte_array_from_slice(field)?;
                    let field = env.auto_local(field);
                    env.new_object(
                        &*string_class,
                        "([BLjava/nio/charset/Charset;)V",
                        &[JValue::Object(&field), JValue::Object(charset)],
                    )?
                }
            };
            env.set_object_array_element(&output, index as jint, &*env.auto_local(value))?;
        }
        Ok(output.into_raw())
    })
}

fn decode_connected_devices<'a>(
    frame: &[i8],
    devices: &'a mut [jlong; MAX_CONNECTED_DEVICES],
) -> Result<&'a [jlong], &'static str> {
    let (header, records) = frame
        .split_first_chunk::<CONNECTED_DEVICES_HEADER_SIZE>()
        .ok_or("Data array too short to parse Connected Devices Response")?;
    if header[4] as u8 != CONNECTED_DEVICES {
        return Err("Data array does not start with CONNECTED_DEVICES opcode");
    }
    let count = usize::from(header[8] as u8);
    let records = records
        .get(..count * CONNECTED_DEVICE_SIZE)
        .ok_or("Truncated connected devices list")?;
    for (device, record) in devices
        .iter_mut()
        .zip(records.as_chunks::<CONNECTED_DEVICE_SIZE>().0)
    {
        let [a, b, c, d, e, f, info1, info2] = record.map(|byte| byte as u8);
        // Connected-device addresses arrive in display order. Match the sender-address ABI.
        *device = i64::from_le_bytes([f, e, d, c, b, a, info1, info2]);
    }
    Ok(&devices[..count])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeConnectedDevices(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlongArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut frame = [0; MAX_CONNECTED_DEVICES_FRAME_SIZE];
        let size = (env.get_array_length(&packet)? as usize).min(frame.len());
        env.get_byte_array_region(packet, 0, &mut frame[..size])?;
        let mut devices = [0; MAX_CONNECTED_DEVICES];
        let decoded = decode_connected_devices(&frame[..size], &mut devices)
            .or_else(|message| invalid_packet(env, message))?;
        let output = env.new_long_array(decoded.len() as jint)?;
        env.set_long_array_region(&output, 0, decoded)?;
        Ok(output.into_raw())
    })
}

fn invalid_packet<T>(env: &mut JNIEnv, message: &str) -> JniResult<T> {
    env.throw_new("java/lang/IllegalArgumentException", message)?;
    Err(Error::JavaException)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_proximityKeyOffsets(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        let size = env.get_array_length(&packet)? as usize;
        match proximity::key_offsets(size, |offset, bytes| {
            env.get_byte_array_region(&packet, offset as jint, bytes)
        }) {
            Ok(offsets) => Ok(offsets),
            Err(proximity::Error::Read(error)) => Err(error),
            Err(proximity::Error::Malformed(message)) => invalid_packet(env, message),
        }
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    #[derive(Clone, Copy, Debug, PartialEq, Eq)]
    enum FrameRead {
        Region(usize, usize),
        All,
    }

    fn inspect_fixture(
        frame: &[u8],
        fail_at: Option<usize>,
    ) -> (Result<i64, FrameRead>, Vec<FrameRead>) {
        let reads = RefCell::new(Vec::new());
        let record = |read| {
            let mut reads = reads.borrow_mut();
            reads.push(read);
            if fail_at == Some(reads.len()) {
                Err(read)
            } else {
                Ok(())
            }
        };
        let result = inspect_frame(
            frame.len(),
            |offset, bytes| {
                record(FrameRead::Region(offset, bytes.len()))?;
                let source = &frame[offset..][..bytes.len()];
                for (dest, &source) in bytes.iter_mut().zip(source) {
                    *dest = source as i8;
                }
                Ok(())
            },
            || {
                record(FrameRead::All)?;
                Ok(frame.to_vec())
            },
        );
        (result, reads.into_inner())
    }

    #[test]
    fn rejects_frames_without_reading_past_the_prefix() {
        for (frame, result) in [
            ([].as_slice(), INVALID_HEADER),
            (&[4, 0, 4], INVALID_HEADER),
            (&[4, 0, 4, 0], SHORT_HEADER),
            (&[4, 0, 4, 0, SMART_ROUTING_RESPONSE], SHORT_HEADER),
            (&[4, 0, 4, 0, SMART_ROUTING_RESPONSE, 0], TRUNCATED_PAYLOAD),
            (&[4, 0, 4, 0, EAR_DETECTION, 0, 0], TRUNCATED_PAYLOAD),
            (&[0; 257], INVALID_HEADER),
        ] {
            assert_eq!(
                inspect_fixture(frame, None),
                (Ok(result), vec![FrameRead::Region(0, frame.len().min(13))])
            );
        }

        let packet = [4, 0, 4, 0, CONTROL_COMMAND, 0, 0x31, 0x80, 0, 0, 0];
        assert_eq!(
            inspect_fixture(&packet, None),
            (
                Ok(i64::from_le_bytes([9, 0x31, 0x80, 0, 0, 0, 1, 0])),
                vec![FrameRead::Region(0, 11)]
            )
        );
    }

    #[test]
    fn ear_reports_read_only_the_extended_policy_pair() {
        let mut packet = [4, 0, 4, 0, EAR_DETECTION, 0, 0x11, 0x22, 1, 1, 1, 0, 0, 0];
        assert_eq!(
            inspect_fixture(&packet[..8], None).1,
            [FrameRead::Region(0, 8)]
        );
        assert_eq!(
            inspect_fixture(&packet[..13], None).1,
            [FrameRead::Region(0, 13)]
        );
        packet[13] = 0xff;
        let payload = 0x2211 | (1 << 16) | (5 << 19) | (8 << 27);
        let expected = (payload << 8) | i64::from(EAR_DETECTION);
        let reads = [FrameRead::Region(0, 13), FrameRead::Region(12, 2)];
        assert_eq!(
            inspect_fixture(&packet, None),
            (Ok(expected), reads.to_vec())
        );
        assert_eq!(
            inspect_fixture(&packet, Some(2)),
            (Err(reads[1]), reads.to_vec())
        );

        // Large Java arrays still read only two bytes beyond the prefix.
        let size = jint::MAX as usize;
        let mut reads = Vec::new();
        let result = inspect_frame(
            size,
            |offset, bytes| {
                reads.push(FrameRead::Region(offset, bytes.len()));
                if offset == 0 {
                    for (byte, &source) in bytes.iter_mut().zip(&packet) {
                        *byte = source as i8;
                    }
                } else {
                    assert_eq!(offset, size - 2);
                    bytes.copy_from_slice(&[0, -1]);
                }
                Ok::<_, ()>(())
            },
            || panic!("ear frames cannot request a full read"),
        );
        assert_eq!(result, Ok(expected));
        assert_eq!(
            reads,
            [FrameRead::Region(0, 13), FrameRead::Region(size - 2, 2)]
        );
    }

    #[test]
    fn conversation_reports_carry_the_wire_level_and_speech_phase() {
        let mut packet = [4, 0, 4, 0, CONVERSATION_AWARENESS, 0, 2, 0, 0x81, 0];
        let beginnings = [1, 2];
        let endings = [3, 6, 8, 9];
        for level in 0..=u8::MAX {
            packet[9] = level;
            let (result, reads) = inspect_fixture(&packet, None);
            let result = result.unwrap();
            assert_eq!(result as u8, CONVERSATION_AWARENESS);
            assert_eq!((result >> 8) & 0x1ff, i64::from(level) + 1);
            let phase =
                i64::from(beginnings.contains(&level)) + 2 * i64::from(endings.contains(&level));
            assert_eq!(result >> 17, phase);
            assert_eq!(reads, [FrameRead::Region(0, 10)]);
        }
        packet[6] = 3;
        assert_eq!(
            inspect_fixture(&packet, None).0,
            Ok(i64::from(CONVERSATION_AWARENESS))
        );
        assert_eq!(inspect_fixture(&packet[..9], None).0, Ok(TRUNCATED_PAYLOAD));
    }

    #[test]
    fn routing_reply_reads_only_after_its_prefix_is_admitted() {
        let address = [0x81, 2, 3, 4, 5, 6];
        let tags = b"MacAndroidSetOwnershipToFalseReverseBannerTappedShowNearbyUIiPad";
        for (size, body_read) in [(256, FrameRead::Region(0, 256)), (257, FrameRead::All)] {
            let mut packet = vec![0; size];
            packet[..6].copy_from_slice(&[4, 0, 4, 0, SMART_ROUTING_RESPONSE, 0]);
            packet[6..12].copy_from_slice(&address);
            packet[size - tags.len()..].copy_from_slice(tags);
            let packed = i64::from_le_bytes([SMART_ROUTING_RESPONSE, 0x81, 2, 3, 4, 5, 6, 15]);
            let prefix_read = FrameRead::Region(0, 13);
            let reads = [prefix_read, body_read];
            assert_eq!(inspect_fixture(&packet, None), (Ok(packed), reads.to_vec()));
            assert_eq!(
                inspect_fixture(&packet, Some(2)),
                (Err(body_read), reads.to_vec())
            );
            assert_eq!(
                inspect_fixture(&packet, Some(1)),
                (Err(prefix_read), vec![prefix_read])
            );
            packet[0] = 0;
            assert_eq!(
                inspect_fixture(&packet, None),
                (Ok(INVALID_HEADER), vec![prefix_read])
            );
        }
    }

    #[test]
    fn connected_devices_preserve_wire_order_and_reject_partial_records() {
        let mut frame = [
            4, 0, 4, 0, 0x2e, 0, 0, 0, 2, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, -1, -128, -86, -69,
            -52, -35, -18, -1, 1, 2, 0x7f,
        ];
        let expected = [
            i64::from_le_bytes([0x66, 0x55, 0x44, 0x33, 0x22, 0x11, 0xff, 0x80]),
            i64::from_le_bytes([0xff, 0xee, 0xdd, 0xcc, 0xbb, 0xaa, 0x01, 0x02]),
        ];
        let mut decoded = [0; MAX_CONNECTED_DEVICES];
        for length in 0..frame.len() - 1 {
            assert!(decode_connected_devices(&frame[..length], &mut decoded).is_err());
        }
        assert_eq!(
            decode_connected_devices(&frame[..frame.len() - 1], &mut decoded),
            Ok(expected.as_slice())
        );
        assert_eq!(
            decode_connected_devices(&frame, &mut decoded),
            Ok(expected.as_slice())
        );
        frame[4] = 0x1d;
        assert!(decode_connected_devices(&frame, &mut decoded).is_err());
    }

    #[test]
    fn connected_devices_support_zero_and_the_full_unsigned_count() {
        let mut frame = [0; MAX_CONNECTED_DEVICES_FRAME_SIZE];
        frame[..CONNECTED_DEVICES_HEADER_SIZE].copy_from_slice(&[4, 0, 4, 0, 0x2e, 0, 0, 0, -1]);
        frame[frame.len() - 1] = -1;
        let mut decoded = [0; MAX_CONNECTED_DEVICES];
        let records = decode_connected_devices(&frame, &mut decoded).unwrap();
        assert_eq!(records.len(), 255);
        assert_eq!(records[254], -1i64 << 56);
        assert!(decode_connected_devices(&frame[..frame.len() - 1], &mut decoded).is_err());
        frame[8] = 0;
        assert!(
            decode_connected_devices(&frame, &mut decoded)
                .unwrap()
                .is_empty()
        );
    }
}
