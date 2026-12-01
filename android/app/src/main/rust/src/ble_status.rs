use jni::JNIEnv;
use jni::objects::{JByteArray, JObject};

// Each battery byte follows the decrypted format: high bit charging, low seven
// bits percentage (101..127 unavailable). The top byte holds the four flags.
fn decode(data: &[u8; 11], decrypted: Option<&[u8; 4]>) -> i32 {
    fn coarse(nibble: u8, charging: bool) -> u8 {
        let level = if nibble == 15 {
            127
        } else {
            (10 * nibble).min(100)
        };
        level | (u8::from(charging) << 7)
    }
    let status = data[5];
    let primary_left = status & 0x20 != 0;
    let primary_in_case = status & 0x40 != 0;
    let (primary, secondary, case) = match decrypted {
        Some(block) => (block[1], block[2], block[3]),
        None => (
            coarse(data[6] & 15, data[7] & 0x10 != 0),
            coarse(data[6] >> 4, data[7] & 0x20 != 0),
            coarse(data[7] & 15, data[7] & 0x40 != 0),
        ),
    };
    let (left, right) = if primary_left {
        (primary, secondary)
    } else {
        (secondary, primary)
    };
    let (left_bit, right_bit) = if primary_left ^ primary_in_case {
        (8, 2)
    } else {
        (2, 8)
    };
    let flags = u8::from(data[2] == 1)
        | (u8::from(status & left_bit != 0) << 1)
        | (u8::from(status & right_bit != 0) << 2)
        | (u8::from(data[8] & 8 == 0) << 3);
    i32::from_le_bytes([left, right, case, flags])
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeBleStatus_read(
    env: JNIEnv,
    _object: JObject,
    data: JByteArray,
    decrypted: JByteArray,
) -> i32 {
    crate::jni_or(env, 0, |env| {
        let mut clear = [0_i8; 11];
        env.get_byte_array_region(&data, 0, &mut clear)?;
        let precise = if !decrypted.is_null() && env.get_array_length(&decrypted)? == 16 {
            let mut block = [0_i8; 4];
            env.get_byte_array_region(&decrypted, 0, &mut block)?;
            Some(block.map(|b| b as u8))
        } else {
            None
        };
        Ok(decode(&clear.map(|b| b as u8), precise.as_ref()))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn swaps_buds_without_moving_case_or_ear_flags() {
        let mut data = [0; 11];
        data[2] = 1;
        data[5] = 0x28;
        data[6] = 0xF9;
        data[7] = 0x3A;
        assert_eq!(
            decode(&data, None).to_le_bytes(),
            [90 | 128, 127 | 128, 100, 0b1011]
        );
        data[5] ^= 0x20;
        data[8] = 8;
        assert_eq!(
            decode(&data, None).to_le_bytes(),
            [127 | 128, 90 | 128, 100, 0b0101]
        );
        let precise = [0, 22, 77 | 128, 123 | 128];
        assert_eq!(
            decode(&data, Some(&precise)).to_le_bytes(),
            [77 | 128, 22, 123 | 128, 0b0101]
        );
    }
}
