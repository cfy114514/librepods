use super::{HEADER, framed_control_command, invalid_packet};
use jni::JNIEnv;
use jni::errors::Result as JniResult;
use jni::objects::{JObject, JObjectArray, JString};
use jni::sys::{JNI_FALSE, jboolean, jbyteArray, jint, jobjectArray};
use std::borrow::Cow;
use std::collections::HashSet;
use std::ptr;

const SMART_ROUTING: u8 = 0x10;
const MAX_DICTIONARY_SIZE: usize = 138;
const MAX_PACKET_SIZE: usize = HEADER.len() + 2 + MAX_DICTIONARY_SIZE;
const NEW_DEVICE_MEDIA: jint = 0;
const MEDIA_STOPPED: jint = 1;
const MEDIA_PLAYING: jint = 2;
const TAKEOVER: jint = 3;
const SHOW_NEARBY_UI: jint = 4;
const REVERSE_TAKEOVER: jint = 5;
const ADD_DEVICE: jint = 6;
const OWNS_CONNECTION: u8 = 0x06;

fn target_address(target: &str) -> Option<[u8; 6]> {
    let mut octets = target.rsplit(':');
    let mut wire = [0; 6];
    for byte in &mut wire {
        let octet = octets.next()?;
        if octet.len() != 2 || !octet.bytes().all(|digit| digit.is_ascii_hexdigit()) {
            return None;
        }
        *byte = u8::from_str_radix(octet, 16).ok()?;
    }
    octets.next().is_none().then_some(wire)
}

fn encode(
    request: jint,
    address: [u8; 6],
    source: &[u8],
) -> Result<([u8; MAX_PACKET_SIZE], usize), &'static str> {
    let (size, dictionary, parts): (usize, u8, &[&[u8]]) = match request {
        NEW_DEVICE_MEDIA => (
            116,
            0xe5,
            &[
                b"\x4aplayingApp\x42NA\x52hostStreamingState\x42NO\x49btAddress\x51",
                source,
                b"\x46btName\x47Android\x58otherDeviceAudioCategory\x30\x64",
            ],
        ),
        MEDIA_STOPPED | MEDIA_PLAYING => (
            138,
            0xe5,
            &[
                b"\x4aPlayingApp\x56com.google.ios.youtube\x52HostStreamingState\x42",
                if request == MEDIA_PLAYING {
                    b"YES"
                } else {
                    b"NO"
                },
                b"\x49btAddress\x51",
                source,
                b"btName\x47Android\x58otherDeviceAudioCategory\x31\x2d\x01",
            ],
        ),
        TAKEOVER => (
            106,
            0xe5,
            &[
                b"\x4alocalscore\x30\x64\x46reason\x48Hijackv2\x51audioRoutingScore\x31\x2d\x01\
              \x5faudioRoutingSetOwnershipToFalse\x01\x4bremotescore\xa5",
            ],
        ),
        SHOW_NEARBY_UI => (
            134,
            0xe6,
            &[
                b"\x5bSmartRoutingKeyShowNearbyUI\x01\x4alocalscore\x01\x46reasonHhijackv2\
              \x51audioRoutingScore\xa2\x5faudioRoutingSetOwnershipToFalse\x01\x4bremotescore\xa2",
            ],
        ),
        REVERSE_TAKEOVER => (
            97,
            0xe3,
            &[
                b"\x5faudioRoutingSetOwnershipToFalse\x01\x59audioRoutingShowReverseUI\x01\
              \x46reason\x53ReverseBannerTapped",
            ],
        ),
        ADD_DEVICE => (
            90,
            0xe5,
            &[
                b"\x48idleTime\x08\x47newTipi\x01\x49btAddress\x51",
                source,
                b"\x46btName\x47Android\x50nearbyAudioScore\x0e",
            ],
        ),
        _ => return Err("Unsupported TiPi routing request"),
    };

    let mut packet = [0; MAX_PACKET_SIZE];
    let opcode_offset = HEADER.len();
    packet[..opcode_offset].copy_from_slice(&HEADER);
    packet[opcode_offset] = SMART_ROUTING;
    let body_offset = opcode_offset + 2;
    let end = body_offset + size;
    let body = &mut packet[body_offset..end];
    body[..6].copy_from_slice(&address);
    body[6..10].copy_from_slice(&[(size - 8) as u8, 0, 1, dictionary]);
    let mut fields = &mut body[10..];
    for part in parts {
        let Some((field, rest)) = fields.split_at_mut_checked(part.len()) else {
            return Err("TiPi routing dictionary is too large");
        };
        field.copy_from_slice(part);
        fields = rest;
    }
    if request == SHOW_NEARBY_UI {
        // The legacy nearby-UI dictionary overwrites this absolute body byte.
        body[0x31] = 0x2d;
    }
    Ok((packet, end))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeRoutingRequest(
    env: JNIEnv,
    _: JObject,
    request: jint,
    target: JString,
    source: JString,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let target_java = env.get_string(&target)?;
        let target: Cow<'_, str> = (&target_java).into();
        let source_java = (!source.is_null())
            .then(|| env.get_string(&source))
            .transpose()?;
        let source: Cow<'_, str> = source_java.as_ref().map_or(Cow::Borrowed(""), Cow::from);
        let Some(address) = target_address(&target) else {
            return invalid_packet(env, "Invalid TiPi target address");
        };
        let (packet, end) = encode(request, address, source.as_bytes())
            .or_else(|message| invalid_packet(env, message))?;
        Ok(env.byte_array_from_slice(&packet[..end])?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeNewRoutingDevice(
    env: JNIEnv,
    _: JObject,
    source: JString,
    target: JString,
) -> jobjectArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let source_java = env.get_string(&source)?;
        let source: Cow<'_, str> = (&source_java).into();
        let target_java = env.get_string(&target)?;
        let target: Cow<'_, str> = (&target_java).into();
        let Some(address) = target_address(&target) else {
            return Ok(ptr::null_mut());
        };
        if target_address(&source).is_none() {
            return Ok(ptr::null_mut());
        }

        let frames = env.new_object_array(2, "[B", JObject::null())?;
        for (index, request) in [NEW_DEVICE_MEDIA, ADD_DEVICE].into_iter().enumerate() {
            let (packet, end) = encode(request, address, source.as_bytes())
                .or_else(|message| invalid_packet(env, message))?;
            let frame = env.byte_array_from_slice(&packet[..end])?;
            env.set_object_array_element(&frames, index as jint, frame)?;
        }
        Ok(frames.into_raw())
    })
}

fn put_frame(env: &mut JNIEnv, output: &JObjectArray, index: jint, packet: &[u8]) -> JniResult<()> {
    let array = env.byte_array_from_slice(packet)?;
    let array = env.auto_local(array);
    env.set_object_array_element(output, index, &*array)
}

fn put_routing_frame(
    env: &mut JNIEnv,
    output: &JObjectArray,
    index: jint,
    request: jint,
    target: [u8; 6],
    source: &[u8],
) -> JniResult<()> {
    let (packet, end) =
        encode(request, target, source).or_else(|message| invalid_packet(env, message))?;
    put_frame(env, output, index, &packet[..end])
}

fn host_address(env: &mut JNIEnv, hosts: &JObjectArray, index: jint) -> JniResult<Option<[u8; 6]>> {
    let host = JString::from(env.get_object_array_element(hosts, index)?);
    let host = env.auto_local(host);
    let text = env.get_string(&host)?;
    let text: Cow<'_, str> = (&text).into();
    Ok(target_address(&text))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeMediaInformation(
    env: JNIEnv,
    _: JObject,
    source: JString,
    hosts: JObjectArray,
    streaming: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let source_java = env.get_string(&source)?;
        let source: Cow<'_, str> = (&source_java).into();
        let Some(own_address) = target_address(&source) else {
            return Ok(ptr::null_mut());
        };
        let request = if streaming != JNI_FALSE {
            MEDIA_PLAYING
        } else {
            MEDIA_STOPPED
        };
        for index in 0..env.get_array_length(&hosts)? {
            if let Some(target) = host_address(env, &hosts, index)?
                && target != own_address
            {
                let (packet, end) = encode(request, target, source.as_bytes())
                    .or_else(|message| invalid_packet(env, message))?;
                return Ok(env.byte_array_from_slice(&packet[..end])?.into_raw());
            }
        }
        Ok(ptr::null_mut())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAacp_encodeTakeoverBatch(
    env: JNIEnv,
    _: JObject,
    source: JString,
    hosts: JObjectArray,
    reverse: jboolean,
) -> jobjectArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let source_java = env.get_string(&source)?;
        let source: Cow<'_, str> = (&source_java).into();
        let Some(own_address) = target_address(&source) else {
            return Ok(ptr::null_mut());
        };
        let mut seen = HashSet::from([own_address]);
        let mut targets = Vec::new();
        let host_count = env.get_array_length(&hosts)?;
        for index in 0..host_count {
            if let Some(address) = host_address(env, &hosts, index)?
                && seen.insert(address)
            {
                targets.push(address);
            }
        }

        let reverse = reverse != JNI_FALSE;
        let setup_count = if targets.is_empty() {
            1
        } else if reverse {
            2
        } else {
            3
        };
        let Some(frame_count) = (targets.len() as jint).checked_add(setup_count) else {
            return invalid_packet(env, "Too many TiPi takeover frames");
        };
        let output = env.new_object_array(frame_count, "[B", JObject::null())?;
        let ownership = framed_control_command(OWNS_CONNECTION, [1, 0, 0, 0]);
        put_frame(env, &output, 0, &ownership)?;
        if let Some(&first) = targets.first() {
            put_routing_frame(env, &output, 1, MEDIA_STOPPED, first, source.as_bytes())?;
            if !reverse {
                put_routing_frame(env, &output, 2, SHOW_NEARBY_UI, first, b"")?;
            }
            let request = if reverse { REVERSE_TAKEOVER } else { TAKEOVER };
            for (offset, target) in targets.into_iter().enumerate() {
                put_routing_frame(
                    env,
                    &output,
                    setup_count + offset as jint,
                    request,
                    target,
                    b"",
                )?;
            }
        }
        Ok(output.into_raw())
    })
}
