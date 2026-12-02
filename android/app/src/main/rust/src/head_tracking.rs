//! SensorDataWX contains nested, length-delimited protobuf fields. Borrow payloads
//! from the frame so decoding a motion report never copies individual fields.
use crate::aacp::HEADER;
use jni::JNIEnv;
use jni::objects::{JByteArray, JIntArray, JObject};
use jni::sys::{jboolean, jbyteArray, jint};
use std::ptr;

const DESCRIPTOR: &[u8] = b"\x10\0\0\x09AccessoryService\x0a\0\0\x09devmotion6";
const MOTION_BYTES: u8 = 58;
const MOTION_COMMAND_BYTES: u8 = MOTION_BYTES + 4;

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
    motion_sample(id, data)
}

fn motion_sample(id: i32, data: &[u8]) -> Option<[i32; 6]> {
    if data.len() != usize::from(MOTION_BYTES) || data[0] != 1 || data[9] != 3 {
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

fn motion_only(data: &[u8]) -> Option<[i32; 6]> {
    // The capture layout varies only by the width of its 1–5-byte sequence.
    const MIN_REPORT_BYTES: usize = MOTION_BYTES as usize + 10;
    if !(MIN_REPORT_BYTES..=MIN_REPORT_BYTES + 4).contains(&data.len()) {
        return None;
    }
    let mut fields = data.strip_prefix(&[8])?;
    varint(&mut fields)?;
    // A3441 capture: sequence, report flag, then one complete command with a one-byte service ID.
    let command = fields.strip_prefix(&[0x10, 1, 0x3a, MOTION_COMMAND_BYTES, 8])?;
    let [id @ 0..=127, 0x1a, MOTION_BYTES, sample @ ..] = command else {
        return None;
    };
    motion_sample(i32::from(*id), sample)
}

fn decode(data: &[u8]) -> Option<(i32, Option<[i32; 6]>)> {
    if let Some(sample) = motion_only(data) {
        return Some((0, Some(sample)));
    }
    decode_fields(data)
}

fn decode_fields(data: &[u8]) -> Option<(i32, Option<[i32; 6]>)> {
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fast_motion_matches_full_field_parsing() {
        let mut sample = [0; MOTION_BYTES as usize];
        sample[0] = 1;
        sample[9] = 3;
        sample[20..22].copy_from_slice(&i16::MIN.to_le_bytes());
        sample[22..24].copy_from_slice(&i16::MAX.to_le_bytes());
        sample[30..32].copy_from_slice(&(-2i16).to_le_bytes());
        for sequence in [
            &[0x7f][..],
            &[0x80, 1],
            &[0x80, 0x80, 1],
            &[0x80, 0x80, 0x80, 1],
            &[0xff, 0xff, 0xff, 0xff, 7],
        ] {
            let mut report = vec![8];
            report.extend_from_slice(sequence);
            report.extend_from_slice(&[0x10, 1, 0x3a, 62, 8, 15, 0x1a, 58]);
            report.extend_from_slice(&sample);
            let expected = [15, -32768, 32767, 0, 0, -2];
            assert_eq!(motion_only(&report), Some(expected));
            assert_eq!(decode(&report), Some((0, Some(expected))));

            for end in 0..report.len() {
                assert_eq!(decode(&report[..end]), decode_fields(&report[..end]));
            }
            for offset in 0..report.len() {
                let original = report[offset];
                for byte in u8::MIN..=u8::MAX {
                    report[offset] = byte;
                    assert_eq!(decode(&report), decode_fields(&report), "{offset}: {byte}");
                }
                report[offset] = original;
            }
            let command_start = sequence.len() + 3;
            let command = report[command_start..].to_vec();
            report.extend_from_slice(&command);
            assert_eq!(motion_only(&report), None);
            assert_eq!(decode(&report), Some((0, None)));
        }
    }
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
        const ENVELOPE: [i8; 4] = [0, 0, 0x10, 0];
        const PAYLOAD_OFFSET: usize = ENVELOPE.len() + 2;
        let size = usize::from(size) + PAYLOAD_OFFSET;
        let mut storage = [0i8; 128 + PAYLOAD_OFFSET];
        let mut large;
        let message = if let Some(bytes) = storage.get_mut(..size) {
            bytes
        } else {
            large = vec![0; size];
            &mut large[..]
        };
        // The socket buffer can contain bytes from an earlier frame after this payload.
        env.get_byte_array_region(frame, 6, message)?;
        if !message.starts_with(&ENVELOPE) {
            return Ok(-1);
        }
        let payload = &message[PAYLOAD_OFFSET..];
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

fn setting(
    env: &JNIEnv,
    service: u8,
    enabled: bool,
    request: &[u8],
    framed: bool,
) -> jni::errors::Result<jbyteArray> {
    let service_bytes = if service >= 128 { 2 } else { 1 };
    let setting_size = 10 + service_bytes;
    let payload_size = request.len() + 2 + setting_size;
    let mut frame = [0; HEADER.len() + 8 + 4 + 2 + 12];
    let (header, body) = frame.split_at_mut(HEADER.len());
    header.copy_from_slice(&HEADER);
    let (envelope, payload) = body.split_at_mut(8);
    envelope.copy_from_slice(&[0x17, 0, 0, 0, 0x10, 0, payload_size as u8, 0]);
    let (prefix, setting) = payload[..payload_size].split_at_mut(request.len());
    prefix.copy_from_slice(request);
    setting[..4].copy_from_slice(&[0x42, setting_size as u8, 8, service]);
    if service_bytes == 2 {
        setting[4] = 1;
    }
    let (fields, rate) = setting[3 + service_bytes..].split_at_mut(5);
    fields.copy_from_slice(&[0x10, 2, 0x1a, 5, 1]);
    if enabled {
        rate.copy_from_slice(&[0x40, 0x9c, 0, 0]);
    }
    let start = if framed { 0 } else { HEADER.len() };
    let end = HEADER.len() + 8 + payload_size;
    Ok(env.byte_array_from_slice(&frame[start..end])?.into_raw())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_RtBuddyHeadTracking_encodeSettingPacket(
    env: JNIEnv,
    _: JObject,
    service: jint,
    enabled: jboolean,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        setting(env, service as u8, enabled != 0, &[8, 1], true)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_RtBuddyHeadTracking_legacySettingPacket(
    env: JNIEnv,
    _: JObject,
    enabled: jboolean,
    alternate: jboolean,
    framed: jboolean,
) -> jbyteArray {
    let enabled = enabled != 0;
    let (service, request): (u8, &[u8]) = if alternate != 0 {
        (16, if enabled { &[8, 0x73] } else { &[8, 0x75] })
    } else if enabled {
        (14, &[8, 0xa1, 2])
    } else {
        (78, &[8, 0x7e, 0x10, 2])
    };
    crate::jni_or(env, ptr::null_mut(), |env| {
        setting(env, service, enabled, request, framed != 0)
    })
}
