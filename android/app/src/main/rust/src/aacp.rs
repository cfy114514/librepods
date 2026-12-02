use jni::JNIEnv;
use jni::errors::{Error, Result as JniResult};
use jni::objects::{JByteArray, JIntArray, JObject, JString};
use jni::sys::{
    JNI_FALSE, JNI_TRUE, jboolean, jbyte, jbyteArray, jint, jintArray, jlong, jlongArray,
};
use std::borrow::Cow;
use std::ptr;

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
const INFORMATION: u8 = 0x1d;
const ENABLE_HEADPHONE_EQ: u8 = 0x29;
const CONNECTED_DEVICES: u8 = 0x2e;
const REQUEST_PROXIMITY_KEYS: u8 = 0x30;
const PROXIMITY_KEYS_RESPONSE: u8 = 0x31;
const CONVERSATION_AWARENESS: u8 = 0x4b;
const SET_FEATURE_FLAGS: u8 = 0x4d;
const HEADPHONE_ACCOMMODATION: u8 = 0x53;
pub(crate) const CUSTOM_EQ: u8 = 0x63;
const CONNECTED_DEVICES_HEADER_SIZE: usize = 9;
const CONNECTED_DEVICE_SIZE: usize = 8;
const MAX_CONNECTED_DEVICES: usize = u8::MAX as usize;
const MAX_CONNECTED_DEVICES_FRAME_SIZE: usize =
    CONNECTED_DEVICES_HEADER_SIZE + CONNECTED_DEVICE_SIZE * MAX_CONNECTED_DEVICES;

const INVALID_HEADER: jlong = -1;
const SHORT_HEADER: jlong = -2;
const TRUNCATED_PAYLOAD: jlong = -3;

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_inspectFrame(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, INVALID_HEADER, |env| {
        let size = env.get_array_length(&packet)? as usize;
        let mut header = [0; 6];
        let available = size.min(header.len());
        env.get_byte_array_region(&packet, 0, &mut header[..available])?;
        if !has_header(&header[..available]) {
            return Ok(INVALID_HEADER);
        }
        if size < header.len() {
            return Ok(SHORT_HEADER);
        }
        let opcode = header[4] as u8;
        let minimum = match opcode {
            BATTERY_INFO => 22,
            CONTROL_COMMAND => 11,
            EAR_DETECTION | STEM_PRESS => 8,
            CONVERSATION_AWARENESS => 10,
            INFORMATION | PROXIMITY_KEYS_RESPONSE => 7,
            AUDIO_SOURCE | CUSTOM_EQ => 13,
            CONNECTED_DEVICES => CONNECTED_DEVICES_HEADER_SIZE,
            SMART_ROUTING_RESPONSE | HEAD_TRACKING => 12,
            HEADPHONE_ACCOMMODATION => 140,
            _ => 6,
        };
        if size < minimum {
            return Ok(TRUNCATED_PAYLOAD);
        }
        let payload = match opcode {
            CONTROL_COMMAND => {
                let mut command = [0; 5];
                env.get_byte_array_region(packet, 6, &mut command)?;
                let [identifier, a, b, c, d] = command.map(|byte| byte as u8);
                pack_control(identifier, [a, b, c, d])
            }
            HEAD_TRACKING => {
                let mut payload_size = [0; 2];
                env.get_byte_array_region(packet, 10, &mut payload_size)?;
                let declared = u16::from_le_bytes(payload_size.map(|byte| byte as u8));
                if header[5] != 0 || usize::from(declared) != size - minimum {
                    return Ok(TRUNCATED_PAYLOAD);
                }
                0
            }
            _ => 0,
        };
        Ok((payload << 8) | i64::from(opcode))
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
    framed: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let mut data = [0; 4];
        let size = data.len().min(env.get_array_length(&value)? as usize);
        env.get_byte_array_region(value, 0, &mut data[..size])?;
        let mut packet = [0; 11];
        packet[..4].copy_from_slice(&HEADER);
        packet[4] = CONTROL_COMMAND;
        packet[6] = identifier as u8;
        packet[7..].copy_from_slice(&data.map(|byte| byte as u8));
        let start = if framed != 0 { 0 } else { HEADER.len() };
        Ok(env.byte_array_from_slice(&packet[start..])?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_handshakePacket(
    env: JNIEnv,
    _: JObject,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        // The handshake is already complete and has a distinct header.
        let packet = [0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0];
        Ok(env.byte_array_from_slice(&packet)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeStartupRequest(
    env: JNIEnv,
    _: JObject,
    opcode: jbyte,
    key_mask: jbyte,
    framed: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let request_keys = [REQUEST_PROXIMITY_KEYS, 0, key_mask as u8, 0];
        let payload: &[u8] = match opcode as u8 {
            REQUEST_NOTIFICATIONS => &[REQUEST_NOTIFICATIONS, 0, 255, 255, 255, 255],
            SET_FEATURE_FLAGS => &[SET_FEATURE_FLAGS, 0, 0xd7, 0, 0, 0, 0, 0, 0, 0],
            REQUEST_PROXIMITY_KEYS => &request_keys,
            ENABLE_HEADPHONE_EQ => &[ENABLE_HEADPHONE_EQ, 0, 0, 255, 255, 255, 255, 255, 255, 255],
            _ => return invalid_packet(env, "Unsupported AACP startup request"),
        };
        if framed == 0 {
            return Ok(env.byte_array_from_slice(payload)?.into_raw());
        }
        let mut packet = [0; HEADER.len() + 10];
        let length = HEADER.len() + payload.len();
        packet[..HEADER.len()].copy_from_slice(&HEADER);
        packet[HEADER.len()..length].copy_from_slice(payload);
        Ok(env.byte_array_from_slice(&packet[..length])?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeRename(
    env: JNIEnv,
    _: JObject,
    name: JString,
    framed: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let java_name = env.get_string(&name)?;
        let utf8: Cow<'_, str> = (&java_name).into();
        let bytes = utf8.as_bytes();
        let Ok(byte_count) = u8::try_from(bytes.len()) else {
            return invalid_packet(env, "Invalid AirPods name");
        };
        let command_start = HEADER.len();
        let name_start = command_start + 5;
        let end = name_start + bytes.len();
        let mut packet = [0; HEADER.len() + 5 + u8::MAX as usize];
        packet[..command_start].copy_from_slice(&HEADER);
        packet[command_start..name_start].copy_from_slice(&[RENAME, 0, 1, byte_count, 0]);
        packet[name_start..end].copy_from_slice(bytes);
        let start = if framed != 0 { 0 } else { command_start };
        Ok(env.byte_array_from_slice(&packet[start..end])?.into_raw())
    })
}

fn pack_sender(address_le: [u8; 6], metadata: u8) -> jlong {
    let [a, b, c, d, e, f] = address_le;
    i64::from_le_bytes([a, b, c, d, e, f, metadata, 0])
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

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeRoutingReply(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        let size = env.get_array_length(&packet)? as usize;
        if size < 12 {
            return invalid_packet(env, "Truncated smart routing response");
        }
        let mut stack = [0u8; 256];
        let oversized;
        let packet = if let Some(data) = stack.get_mut(..size) {
            // SAFETY: i8 and u8 have the same size and alignment, and all bit patterns are valid.
            let bytes = unsafe { std::slice::from_raw_parts_mut(data.as_mut_ptr().cast(), size) };
            env.get_byte_array_region(packet, 0, bytes)?;
            &*data
        } else {
            oversized = env.convert_byte_array(packet)?;
            &oversized[..]
        };
        let address = packet[6..].first_chunk().expect("checked reply length");
        Ok(pack_sender(*address, routing_flags(packet)))
    })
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
        let [opcode, _, a, b, c, d, e, f, kind] = payload.map(|byte| byte as u8);
        if opcode != AUDIO_SOURCE {
            return invalid_packet(env, "Data array does not start with AUDIO_SOURCE opcode");
        }
        Ok(pack_sender([a, b, c, d, e, f], kind))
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

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeEarDetection(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jint {
    crate::jni_or(env, -1, |env| {
        let length = env.get_array_length(&packet)?;
        if length < 8 {
            return Ok(-1);
        }
        let mut frame = [0; 8];
        env.get_byte_array_region(&packet, 0, &mut frame)?;
        if !has_header(&frame) || frame[4] as u8 != EAR_DETECTION {
            return Ok(-1);
        }
        let standard = length == 8;
        let mut policy = [frame[6], frame[7]];
        // Extended frames broadcast the original positions but use their final pair for media policy.
        if !standard {
            env.get_byte_array_region(packet, length - 2, &mut policy)?;
        }
        let worn = i32::from(policy[0] == 0) + i32::from(policy[1] == 0);
        let reported = i32::from(u16::from_le_bytes([frame[6] as u8, frame[7] as u8]));
        Ok(reported | (worn << 16) | (i32::from(standard) << 18))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_decodeConversationAwareness(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jint {
    crate::jni_or(env, -1, |env| {
        if env.get_array_length(&packet)? != 10 {
            return Ok(-1);
        }
        let mut frame = [0; 10];
        env.get_byte_array_region(packet, 0, &mut frame)?;
        if !has_header(&frame) || frame[4..8] != [CONVERSATION_AWARENESS as i8, 0, 2, 0] {
            return Ok(-1);
        }
        Ok(i32::from(frame[9] as u8))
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
        if env.get_array_length(&packet)? != 22 {
            return Ok(JNI_FALSE);
        }
        let mut payload = [0; 15];
        env.get_byte_array_region(packet, 7, &mut payload)?;
        // Keep all three slots in wire order, including unknown or repeated components.
        let encoded = payload.as_chunks::<5>().0;
        let mut readings = [[0; 3]; 3];
        for (reading, &[component, _, level, status, _]) in readings.iter_mut().zip(encoded) {
            *reading = [component, level, status].map(|byte| jint::from(byte as u8));
        }
        env.set_int_array_region(output, 0, readings.as_flattened())?;
        Ok(JNI_TRUE)
    })
}

const INFORMATION_FIELDS: usize = 11;
const INFORMATION_PAYLOAD_OFFSET: usize = 6;

fn information_ranges(payload: &[i8]) -> Result<[jint; INFORMATION_FIELDS * 2], &'static str> {
    let mut cursor = payload.iter().take_while(|&&byte| byte != 0).count();
    let mut next_field = || {
        cursor += payload[cursor..]
            .iter()
            .take_while(|&&byte| byte == 0)
            .count();
        let start = cursor;
        cursor += payload[cursor..]
            .iter()
            .take_while(|&&byte| byte != 0)
            .count();
        [
            (INFORMATION_PAYLOAD_OFFSET + start) as jint,
            (INFORMATION_PAYLOAD_OFFSET + cursor) as jint,
        ]
    };
    // The first field after the binary prefix precedes the device name.
    let [start, end] = next_field();
    if start == end {
        return Err("Information packet has no fields");
    }
    let mut ranges = [0; INFORMATION_FIELDS * 2];
    for range in ranges.chunks_exact_mut(2) {
        range.copy_from_slice(&next_field());
    }
    Ok(ranges)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_informationRanges(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let size = env.get_array_length(&packet)? as usize;
        if size <= INFORMATION_PAYLOAD_OFFSET {
            return invalid_packet(env, "Truncated information packet");
        }
        let payload_size = size - INFORMATION_PAYLOAD_OFFSET;
        let mut storage = [0; 256];
        let mut oversized;
        let payload = if let Some(bytes) = storage.get_mut(..payload_size) {
            bytes
        } else {
            oversized = vec![0; payload_size];
            &mut oversized[..]
        };
        env.get_byte_array_region(packet, INFORMATION_PAYLOAD_OFFSET as jint, payload)?;
        let ranges = information_ranges(payload).or_else(|message| invalid_packet(env, message))?;
        let output = env.new_int_array(ranges.len() as jint)?;
        env.set_int_array_region(&output, 0, &ranges)?;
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
        let mut frame = [0; 7];
        if size < frame.len() {
            return invalid_packet(env, "Invalid proximity keys header");
        }
        env.get_byte_array_region(&packet, 0, &mut frame)?;
        if !has_header(&frame) || frame[4] as u8 != PROXIMITY_KEYS_RESPONSE {
            return invalid_packet(env, "Invalid proximity keys header");
        }

        let mut keys = [0i32; 2];
        let mut offset = frame.len();
        let mut entry = [0; 4];
        for _ in 0..frame[6] as u8 {
            // Firmware 9A348 may overstate the count but ends at a complete key.
            if offset == size && keys[0] != 0 {
                break;
            }
            if size - offset < entry.len() {
                return invalid_packet(env, "Truncated proximity key header");
            }
            // Read metadata only. The key bytes stay in the caller's array.
            env.get_byte_array_region(&packet, offset as jint, &mut entry)?;
            let key_type = entry[0];
            let length = usize::from(entry[2] as u8);
            offset += entry.len();
            if length > size - offset {
                return invalid_packet(env, "Truncated proximity key value");
            }
            if matches!(key_type, 1 | 4) {
                if length != 16 {
                    return invalid_packet(env, "Invalid proximity key length");
                }
                // The sign identifies the key type. A replacement keeps its first slot.
                let start = offset as i32;
                let key = if key_type == 1 { start } else { -start };
                let slot = usize::from(keys[0] != 0 && keys[0].signum() != key.signum());
                keys[slot] = key;
            }
            offset += length;
        }
        Ok(i64::from(keys[0] as u32) | (i64::from(keys[1]) << 32))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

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
