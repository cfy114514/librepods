//! SensorDataWX contains nested, length-delimited protobuf fields. Borrow payloads
//! from the frame so decoding a motion report never copies individual fields.
use jni::JNIEnv;
use jni::objects::{JByteArray, JIntArray, JObject};
use jni::sys::{jbyteArray, jint};
use std::ptr;

const DESCRIPTOR: &[u8] = b"\x10\0\0\x09AccessoryService\x0a\0\0\x09devmotion6";

#[derive(Clone, Copy)]
enum Field<'a> {
    Integer(i32),
    Bytes(&'a [u8]),
}

fn varint(data: &mut &[u8]) -> Option<u32> {
    let mut value = 0;
    for shift in (0..=28).step_by(7) {
        let (&byte, rest) = data.split_first()?;
        *data = rest;
        if shift == 28 && byte > 7 {
            return None;
        }
        value |= u32::from(byte & 127) << shift;
        if byte < 128 {
            return Some(value);
        }
    }
    None
}

fn fields<'a>(mut data: &'a [u8], mut visit: impl FnMut(u32, Field<'a>)) -> Option<()> {
    while !data.is_empty() {
        let key = varint(&mut data)?;
        let number = key >> 3;
        if number == 0 {
            return None;
        }
        match key & 7 {
            0 => visit(number, Field::Integer(varint(&mut data)? as i32)),
            2 => {
                let length = varint(&mut data)? as usize;
                let (value, rest) = data.split_at_checked(length)?;
                visit(number, Field::Bytes(value));
                data = rest;
            }
            1 => data = data.get(8..)?,
            5 => data = data.get(4..)?,
            _ => return None,
        }
    }
    Some(())
}

// A descriptor or command must have exactly one service and one payload.
fn service_payload(data: &[u8], payload_field: u32) -> Option<(i32, &[u8])> {
    let (mut service, mut payload) = (None, None);
    let mut duplicate = false;
    fields(data, |number, value| {
        if number == 1 {
            duplicate |= service.replace(value).is_some();
        } else if number == payload_field {
            duplicate |= payload.replace(value).is_some();
        }
    })?;
    match (duplicate, service?, payload?) {
        (false, Field::Integer(id), Field::Bytes(bytes)) => Some((id, bytes)),
        _ => None,
    }
}

fn motion(command: Field) -> Option<[i32; 6]> {
    let Field::Bytes(command) = command else {
        return None;
    };
    let (id, data) = service_payload(command, 3)?;
    if data.len() != 58 || data[0] != 1 || data[9] != 3 {
        return None;
    }
    let signed = |at: usize| i16::from_le_bytes([data[at], data[at + 1]]) as i32;
    Some([
        id,
        signed(20),
        signed(22),
        signed(24),
        signed(28),
        signed(30),
    ])
}

fn decode(data: &[u8]) -> Option<(i32, Option<[i32; 6]>)> {
    let mut service = 0;
    let mut command = None;
    let mut multiple_commands = false;
    fields(data, |number, value| match (number, value) {
        (5, Field::Bytes(descriptor)) if service == 0 => {
            if let Some((id @ 1..=255, bytes)) = service_payload(descriptor, 2)
                && bytes
                    .windows(DESCRIPTOR.len())
                    .any(|window| window == DESCRIPTOR)
            {
                service = id;
            }
        }
        (7, _) => multiple_commands |= command.replace(value).is_some(),
        _ => {}
    })?;
    Some((
        service,
        command.filter(|_| !multiple_commands).and_then(motion),
    ))
}

const MOTION_PRESENT: i32 = 1 << 8;

// The low byte carries the discovered service, bit 8 marks motion, and -1 rejects the envelope.
#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_RtBuddyHeadTracking_decodeEnvelope(
    env: JNIEnv,
    _: JObject,
    frame: JByteArray,
    payload_size: jint,
    output: JIntArray,
) -> jint {
    crate::jni_or(env, -1, |env| {
        let Ok(size) = u16::try_from(payload_size) else {
            return Ok(-1);
        };
        let size = usize::from(size);
        let mut storage = [0i8; 128];
        let mut large;
        let payload = if let Some(bytes) = storage.get_mut(..size) {
            bytes
        } else {
            large = vec![0; size];
            &mut large[..]
        };
        // The socket buffer can contain bytes from an earlier frame after this payload.
        env.get_byte_array_region(frame, 12, payload)?;
        // SAFETY: u8 and i8 have identical layout and every bit pattern is valid for both.
        let payload = unsafe { std::slice::from_raw_parts(payload.as_ptr().cast(), payload.len()) };
        let Some((service, motion)) = decode(payload) else {
            return Ok(-1);
        };
        if let Some(values) = motion {
            env.set_int_array_region(output, 0, &values)?;
            return Ok(service | MOTION_PRESENT);
        }
        Ok(service)
    })
}

fn setting(service: u8, enabled: bool, request: &[u8]) -> Vec<u8> {
    let wide = service >= 128;
    let size = if wide { 12 } else { 11 };
    let mut frame = Vec::with_capacity(request.len() + size + 10);
    frame.extend_from_slice(&[0x17, 0, 0, 0, 0x10, 0, (request.len() + size + 2) as u8, 0]);
    frame.extend_from_slice(request);
    frame.extend_from_slice(&[0x42, size as u8, 8, service]);
    if wide {
        frame.push(1);
    }
    frame.extend_from_slice(&[0x10, 2, 0x1a, 5, 1]);
    frame.extend_from_slice(if enabled {
        &[0x40, 0x9c, 0, 0]
    } else {
        &[0; 4]
    });
    frame
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_RtBuddyHeadTracking_encodeSetting(
    env: JNIEnv,
    _: JObject,
    service: i32,
    enabled: jni::sys::jboolean,
    request: JByteArray,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let request = env.convert_byte_array(request)?;
        Ok(env
            .byte_array_from_slice(&setting(service as u8, enabled != 0, &request))?
            .into_raw())
    })
}
