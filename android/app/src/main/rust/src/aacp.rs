use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};
use jni::sys::jint;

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
