use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};
use jni::sys::{jint, jintArray};
use std::ptr;

const ROUTING_DEVICE_TYPES: &[&[u8]] = &[b"iPad", b"Mac", b"iPhone", b"Linux", b"Android"];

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
