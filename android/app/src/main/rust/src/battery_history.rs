//! Bluetooth device identity and eligibility for left, right and case history.
use jni::JNIEnv;
use jni::objects::{JObject, JString};
use jni::sys::{jint, jlong, jstring};
use std::ptr;

const ADDRESS_LENGTH: usize = 17;
const SLOTS: usize = 3;

pub(crate) fn canonical_address(bytes: &[u8]) -> Option<[u8; ADDRESS_LENGTH]> {
    let mut address: [u8; ADDRESS_LENGTH] = bytes.try_into().ok()?;
    for (index, byte) in address.iter_mut().enumerate() {
        if index % 3 == 2 {
            if *byte != b':' {
                return None;
            }
        } else if byte.is_ascii_hexdigit() {
            byte.make_ascii_uppercase();
        } else {
            return None;
        }
    }
    Some(address)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatteryIdentity_canonicalAddress(
    env: JNIEnv,
    _: JObject,
    address: JString,
) -> jstring {
    crate::jni_or(env, ptr::null_mut(), |env| {
        // SAFETY: The JVM checks the native method's java.lang.String argument type.
        let text = unsafe { env.get_string_unchecked(&address)? };
        let original = text.to_bytes();
        let Some(canonical) = canonical_address(original) else {
            return Ok(ptr::null_mut());
        };
        if original == canonical {
            // Reuse the caller's string if no letter casing changed.
            drop(text);
            Ok(address.into_raw())
        } else {
            let canonical = std::str::from_utf8(&canonical).expect("validated ASCII address");
            Ok(env.new_string(canonical)?.into_raw())
        }
    })
}

fn valid_reading(level: jint, seen: jlong) -> bool {
    (0..=100).contains(&level) && seen > 0
}

fn persisted_reading_mask(readings: [(jint, jlong); SLOTS]) -> jint {
    let mut eligible = 0;
    for (index, (level, seen)) in readings.into_iter().enumerate() {
        if valid_reading(level, seen) {
            eligible |= 1 << index;
        }
    }
    eligible
}

fn selection(now: jlong, max_age: jlong, readings: [(jint, jlong); SLOTS]) -> jint {
    if max_age <= 0 {
        return 0;
    }
    let mut eligible = 0;
    let mut oldest = None;
    for (index, (level, seen)) in readings.into_iter().enumerate() {
        if !valid_reading(level, seen) || seen > now || now - seen > max_age {
            continue;
        }
        eligible |= 1 << index;
        if oldest.is_none_or(|(_, earliest)| seen < earliest) {
            oldest = Some((index, seen));
        }
    }
    eligible | oldest.map_or(0, |(index, _)| ((index + 1) as jint) << SLOTS)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatteryHistory_persistedReadingMask(
    _: JNIEnv,
    _: JObject,
    left_level: jint,
    left_at: jlong,
    right_level: jint,
    right_at: jlong,
    case_level: jint,
    case_at: jlong,
) -> jint {
    persisted_reading_mask([
        (left_level, left_at),
        (right_level, right_at),
        (case_level, case_at),
    ])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeBatteryHistory_select(
    _: JNIEnv,
    _: JObject,
    now: jlong,
    max_age: jlong,
    left_level: jint,
    left_at: jlong,
    right_level: jint,
    right_at: jlong,
    case_level: jint,
    case_at: jlong,
) -> jint {
    selection(
        now,
        max_age,
        [
            (left_level, left_at),
            (right_level, right_at),
            (case_level, case_at),
        ],
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn canonical_identity_requires_exact_ascii_octets_and_separators() {
        let base = *b"01:23:45:67:89:AB";
        assert_eq!(canonical_address(b"01:23:45:67:89:aB"), Some(base));
        assert_eq!(canonical_address(b"01:23:45:67:89:AB:"), None);
        assert_eq!(canonical_address(b"01:23:45:67:89:A"), None);
        for index in 0..base.len() {
            for byte in 0..=u8::MAX {
                let mut input = base;
                input[index] = byte;
                let mut expected = input;
                expected[index].make_ascii_uppercase();
                let accepted = if index % 3 == 2 {
                    byte == b':'
                } else {
                    matches!(byte, b'0'..=b'9' | b'A'..=b'F' | b'a'..=b'f')
                };
                assert_eq!(canonical_address(&input), accepted.then_some(expected));
            }
        }
    }

    #[test]
    fn saved_readings_accept_valid_future_timestamps() {
        let readings = [(0, 1), (100, jlong::MAX), (101, 42)];
        assert_eq!(persisted_reading_mask(readings), 0b011);
        assert_eq!(selection(42, 42, readings), 0b01_001);
        assert_eq!(
            persisted_reading_mask([(-1, 1), (50, 0), (100, jlong::MIN)]),
            0
        );
    }

    #[test]
    fn expiry_is_inclusive_and_only_eligible_history_can_be_oldest() {
        assert_eq!(selection(80, 10, [(0, 69), (100, 70), (25, 79)]), 0b10_110);
        assert_eq!(selection(80, 10, [(31, 81), (101, 72), (50, 0)]), 0);
        assert_eq!(selection(1, 0, [(50, 1), (50, 1), (50, 1)]), 0);
    }

    #[test]
    fn valid_max_timestamp_and_ties_keep_the_first_eligible_slot() {
        assert_eq!(
            selection(
                jlong::MAX,
                1,
                [(50, jlong::MIN), (50, jlong::MAX), (50, jlong::MAX)]
            ),
            0b10_110
        );
        assert_eq!(
            selection(jlong::MAX, jlong::MAX, [(50, 1), (50, 1), (50, 1)]),
            0b01_111
        );
    }
}
