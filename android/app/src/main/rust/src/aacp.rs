use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};
use jni::sys::{jboolean, jbyte, jbyteArray, jint, jintArray, jlong};
use std::ptr;

const HEADER: [u8; 4] = [4, 0, 4, 0];
const CONTROL_COMMAND: u8 = 9;
const ROUTING_DEVICE_TYPES: &[&[u8]] = &[b"iPad", b"Mac", b"iPhone", b"Linux", b"Android"];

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
    let count = [a, b, c, d]
        .iter()
        .rposition(|&byte| byte != 0)
        .map_or(1, |index| index as u8 + 1);
    Ok(i64::from_le_bytes([identifier, a, b, c, d, count, 0, 0]))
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
        match decoded {
            Ok(command) => Ok(command),
            Err(message) => {
                env.throw_new("java/lang/IllegalArgumentException", message)?;
                Ok(0)
            }
        }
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

fn routing_flags(packet: &[u8]) -> i32 {
    // These ASCII tags remain recognizable inside binary packets, including invalid UTF-8.
    let contains = |tag: &[u8]| packet.windows(tag.len()).any(|bytes| bytes == tag);
    let device_type = ROUTING_DEVICE_TYPES
        .iter()
        .position(|tag| contains(tag))
        .map_or(0, |index| index as i32 + 1);
    (device_type << 3)
        | i32::from(contains(b"SetOwnershipToFalse"))
        | (i32::from(contains(b"ReverseBannerTapped")) << 1)
        | (i32::from(contains(b"ShowNearbyUI")) << 2)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_routingFlags(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jint {
    crate::jni_or(env, 0, |env| {
        let packet = env.convert_byte_array(packet)?;
        Ok(routing_flags(&packet))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_batteryReadings(
    env: JNIEnv,
    _: JObject,
    packet: JByteArray,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        if env.get_array_length(&packet)? != 22 {
            return Ok(ptr::null_mut());
        }
        let mut payload = [0; 15];
        env.get_byte_array_region(packet, 7, &mut payload)?;
        // Keep all three slots in wire order, including unknown or repeated components.
        let encoded = payload.as_chunks::<5>().0;
        let mut readings = [0; 3];
        for (reading, &[component, _, level, status, _]) in readings.iter_mut().zip(encoded) {
            *reading = i32::from_le_bytes([component as u8, level as u8, status as u8, 0]);
        }
        let output = env.new_int_array(readings.len() as i32)?;
        env.set_int_array_region(&output, 0, &readings)?;
        Ok(output.into_raw())
    })
}
