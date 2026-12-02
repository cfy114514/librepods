//! Local authentication of a Bluetooth resolvable private address.
use crate::battery_history::canonical_address;
use aes::cipher::{Block, BlockEncrypt, BlockSizeUser, KeyInit, consts::U16};
use aes::{Aes128, Aes192, Aes256};
use jni::JNIEnv;
use jni::errors::Result;
use jni::objects::{JByteArray, JObject, JString};
use jni::sys::{JNI_FALSE, jboolean, jint};
use zeroize::Zeroizing;

const ADDRESS_LENGTH: usize = 6;
const MAX_KEY_LENGTH: usize = 32;

fn encrypt<C: BlockEncrypt + KeyInit + BlockSizeUser<BlockSize = U16>>(
    key: &[u8],
    block: &mut Block<C>,
) -> bool {
    let Ok(cipher) = C::new_from_slice(key) else {
        return false;
    };
    cipher.encrypt_block(block);
    true
}

fn matches_rpa(address: [u8; ADDRESS_LENGTH], irk: &[i8]) -> bool {
    let mut key = Zeroizing::new([0u8; MAX_KEY_LENGTH]);
    let Some(key) = key.get_mut(..irk.len()) else {
        return false;
    };
    for (dest, &source) in key.iter_mut().zip(irk.iter().rev()) {
        *dest = source as u8;
    }

    let [hash_lo, hash_mid, hash_hi, random_lo, random_mid, random_hi] = address;
    let mut block = Block::<Aes128>::default();
    // The address and key arrive in Bluetooth byte order; the AES block is big endian.
    block[13..].copy_from_slice(&[random_hi, random_mid, random_lo]);
    let encrypted = match key.len() {
        16 => encrypt::<Aes128>(key, &mut block),
        24 => encrypt::<Aes192>(key, &mut block),
        32 => encrypt::<Aes256>(key, &mut block),
        _ => false,
    };
    let difference = (block[15] ^ hash_lo) | (block[14] ^ hash_mid) | (block[13] ^ hash_hi);
    encrypted && difference == 0
}

fn address_in_bluetooth_order(address: &[u8]) -> Option<[u8; ADDRESS_LENGTH]> {
    let address = canonical_address(address)?;
    let nibble = |digit: u8| {
        if digit <= b'9' {
            digit - b'0'
        } else {
            digit - b'A' + 10
        }
    };
    let mut bytes = [0; ADDRESS_LENGTH];
    for (octet, target) in bytes.iter_mut().rev().enumerate() {
        let offset = octet * 3;
        *target = nibble(address[offset]) << 4 | nibble(address[offset + 1]);
    }
    Some(bytes)
}

fn key_length(env: &JNIEnv, irk: &JByteArray) -> Result<Option<usize>> {
    let length = env.get_array_length(irk)? as usize;
    Ok(matches!(length, 16 | 24 | 32).then_some(length))
}

fn matches_java_key(
    env: &JNIEnv,
    address: [u8; ADDRESS_LENGTH],
    irk: &JByteArray,
    length: usize,
) -> Result<jboolean> {
    let mut irk_bytes = Zeroizing::new([0; MAX_KEY_LENGTH]);
    env.get_byte_array_region(irk, 0, &mut irk_bytes[..length])?;
    Ok(matches_rpa(address, &irk_bytes[..length]).into())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeBluetoothRpa_matches(
    env: JNIEnv,
    _: JObject,
    address: JByteArray,
    irk: JByteArray,
) -> jboolean {
    crate::jni_or(env, JNI_FALSE, |env| {
        if env.get_array_length(&address)? as usize != ADDRESS_LENGTH {
            return Ok(JNI_FALSE);
        }
        let Some(length) = key_length(env, &irk)? else {
            return Ok(JNI_FALSE);
        };
        let mut rpa = [0; ADDRESS_LENGTH];
        env.get_byte_array_region(&address, 0, &mut rpa)?;
        matches_java_key(env, rpa.map(|byte| byte as u8), &irk, length)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeBluetoothRpa_matchesAddress(
    env: JNIEnv,
    _: JObject,
    address: JString,
    irk: JByteArray,
) -> jint {
    const NON_CANONICAL_ADDRESS: jint = -1;
    crate::jni_or(env, NON_CANONICAL_ADDRESS, |env| {
        // SAFETY: The JVM checks the native method's java.lang.String argument type.
        let text = unsafe { env.get_string_unchecked(&address)? };
        let Some(rpa) = address_in_bluetooth_order(text.to_bytes()) else {
            return Ok(NON_CANONICAL_ADDRESS);
        };
        drop(text);
        let Some(length) = key_length(env, &irk)? else {
            return Ok(0);
        };
        Ok(jint::from(matches_java_key(env, rpa, &irk, length)?))
    })
}

#[cfg(test)]
mod tests {
    use super::{address_in_bluetooth_order, matches_rpa};

    #[test]
    fn platform_address_keeps_bluetooth_byte_order() {
        assert_eq!(
            address_in_bluetooth_order(b"70:81:94:0d:FB:aA"),
            Some([0xaa, 0xfb, 0x0d, 0x94, 0x81, 0x70])
        );
        assert_eq!(address_in_bluetooth_order(b"70:81:94:0d:FB:AG"), None);
        assert_eq!(address_in_bluetooth_order(b"70:81:94:0d:FB:AA "), None);
    }

    #[test]
    fn bluetooth_ah_vector_matches_and_rejects_every_changed_hash_bit() {
        let key = [
            0x9b, 0x7d, 0x39, 0x0a, 0xa6, 0x10, 0x10, 0x34, 0x05, 0xad, 0xc8, 0x57, 0xa3, 0x34,
            0x02, 0xec,
        ]
        .map(|byte| byte as i8);
        let address = [0xaa, 0xfb, 0x0d, 0x94, 0x81, 0x70];
        assert!(matches_rpa(address, &key));
        for bit in 0..24 {
            let mut changed = address;
            changed[bit / 8] ^= 1 << (bit % 8);
            assert!(!matches_rpa(changed, &key));
        }
    }
}
