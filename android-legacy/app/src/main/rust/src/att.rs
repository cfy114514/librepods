use jni::JNIEnv;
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
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeAtt_routeFrame(
    env: JNIEnv,
    _: JObject,
    frame: JByteArray,
    size: jint,
) -> jint {
    crate::jni_or(env, IGNORED, |env| {
        route_frame(
            size,
            || env.get_array_length(&frame),
            |head| env.get_byte_array_region(&frame, 0, head),
        )
    })
}

// Keep the bounded byte reader in the optimized JNI receive path.
#[inline(always)]
fn route_frame<E>(
    size: jint,
    buffer_size: impl FnOnce() -> Result<jint, E>,
    read_prefix: impl FnOnce(&mut [i8]) -> Result<(), E>,
) -> Result<jint, E> {
    if size <= 0 || size > buffer_size()? {
        return Ok(IGNORED);
    }
    let mut head = [0i8; 3];
    read_prefix(&mut head[..size.min(3) as usize])?;
    let [opcode, low, high] = head.map(|byte| byte as u8);
    let reply = |kind| REPLY_BASE + jint::from_le_bytes([opcode, low, high, kind]);
    Ok(match opcode {
        READ_RESPONSE | WRITE_RESPONSE => reply(0),
        ERROR_RESPONSE if size == 5 => reply(1),
        NOTIFICATION if size < 3 => TRUNCATED_NOTIFICATION,
        NOTIFICATION if high == 0 => jint::from(low),
        _ => IGNORED,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::RefCell;

    #[derive(Clone, Copy, Debug, Eq, PartialEq)]
    enum Read {
        BufferSize,
        Prefix(usize),
    }

    fn probe(
        size: jint,
        buffer_size: jint,
        bytes: &[i8],
        fail: Option<Read>,
    ) -> (Result<jint, Read>, Vec<Read>) {
        let reads = RefCell::new(Vec::new());
        let record = |event| {
            reads.borrow_mut().push(event);
            if fail == Some(event) {
                Err(event)
            } else {
                Ok(())
            }
        };
        let result = route_frame(
            size,
            || {
                record(Read::BufferSize)?;
                Ok(buffer_size)
            },
            |head| {
                record(Read::Prefix(head.len()))?;
                head.copy_from_slice(&bytes[..head.len()]);
                Ok(())
            },
        );
        (result, reads.into_inner())
    }

    #[test]
    fn route_checks_size_before_reading_a_bounded_prefix() {
        for size in [jint::MIN, -1, 0] {
            assert_eq!(
                probe(size, 0, &[], Some(Read::BufferSize)),
                (Ok(IGNORED), vec![])
            );
        }
        assert_eq!(
            probe(1, 0, &[], None),
            (Ok(IGNORED), vec![Read::BufferSize])
        );
        assert_eq!(
            probe(jint::MAX, jint::MAX - 1, &[], None),
            (Ok(IGNORED), vec![Read::BufferSize])
        );
        for size in [1, 2, 3, 4, 5, jint::MAX] {
            assert_eq!(
                probe(size, jint::MAX, &[0, -1, -128], None),
                (
                    Ok(IGNORED),
                    vec![Read::BufferSize, Read::Prefix(size.min(3) as usize)]
                )
            );
        }
        assert_eq!(
            probe(4, 4, &[], Some(Read::BufferSize)),
            (Err(Read::BufferSize), vec![Read::BufferSize])
        );
        assert_eq!(
            probe(4, 4, &[], Some(Read::Prefix(3))),
            (
                Err(Read::Prefix(3)),
                vec![Read::BufferSize, Read::Prefix(3)]
            )
        );
    }

    #[test]
    fn routing_distinguishes_short_replies_and_rejects_aliasing_notifications() {
        let read = [READ_RESPONSE as i8, -1, -128];
        assert_eq!(
            probe(1, 3, &read, None).0,
            Ok(REPLY_BASE + i32::from(READ_RESPONSE))
        );
        assert_eq!(probe(2, 3, &read, None).0, Ok(REPLY_BASE + 0xff0b));
        let write = [WRITE_RESPONSE as i8, -1, -128];
        assert_eq!(probe(3, 3, &write, None).0, Ok(REPLY_BASE + 0x80ff13));
        let error_reply = [ERROR_RESPONSE as i8, READ_REQUEST as i8, -1];
        assert_eq!(probe(4, 6, &error_reply, None).0, Ok(IGNORED));
        assert_eq!(
            probe(5, 6, &error_reply, None).0,
            Ok(REPLY_BASE + 0x1ff0a01)
        );
        assert_eq!(probe(6, 6, &error_reply, None).0, Ok(IGNORED));
        let notification = [NOTIFICATION as i8, -1, 0];
        assert_eq!(
            probe(1, 3, &notification, None).0,
            Ok(TRUNCATED_NOTIFICATION)
        );
        assert_eq!(
            probe(2, 3, &notification, None).0,
            Ok(TRUNCATED_NOTIFICATION)
        );
        assert_eq!(probe(3, 3, &notification, None).0, Ok(255));
        assert_eq!(
            probe(3, 3, &[NOTIFICATION as i8, -1, 1], None).0,
            Ok(IGNORED)
        );
    }
}
