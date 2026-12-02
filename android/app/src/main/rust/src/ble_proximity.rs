//! The AES key schedule belongs to one Android proximity decoder cache entry.
use aes::cipher::{Block, BlockDecrypt, InvalidLength, KeyInit};
use aes::{Aes128Dec, Aes192Dec, Aes256Dec};
use jni::JNIEnv;
use jni::errors::Error;
use jni::objects::{JByteArray, JObject};
use jni::sys::{jbyteArray, jlong};
use std::ptr;
use zeroize::Zeroizing;

const BLOCK_SIZE: usize = 16;
const MAX_KEY_SIZE: usize = 32;

enum ProximityCipher {
    Aes128(Aes128Dec),
    Aes192(Aes192Dec),
    Aes256(Aes256Dec),
}

impl ProximityCipher {
    fn new(key: &[u8]) -> Result<Self, InvalidLength> {
        match key.len() {
            16 => Aes128Dec::new_from_slice(key).map(Self::Aes128),
            24 => Aes192Dec::new_from_slice(key).map(Self::Aes192),
            32 => Aes256Dec::new_from_slice(key).map(Self::Aes256),
            _ => Err(InvalidLength),
        }
    }

    fn decrypt(&self, block: &mut Block<Aes128Dec>) {
        match self {
            Self::Aes128(cipher) => cipher.decrypt_block(block),
            Self::Aes192(cipher) => cipher.decrypt_block(block),
            Self::Aes256(cipher) => cipher.decrypt_block(block),
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeProximityDecryptor_create(
    env: JNIEnv,
    _: JObject,
    input: JByteArray,
) -> jlong {
    crate::jni_or(env, 0, |env| {
        let length = env.get_array_length(&input)? as usize;
        let mut encoded = Zeroizing::new([0i8; MAX_KEY_SIZE]);
        let mut key = Zeroizing::new([0u8; MAX_KEY_SIZE]);
        if let Some(encoded) = encoded.get_mut(..length) {
            env.get_byte_array_region(&input, 0, encoded)?;
            for (output, &value) in key.iter_mut().zip(encoded.iter()) {
                *output = value as u8;
            }
            if let Ok(cipher) = ProximityCipher::new(&key[..length]) {
                return Ok(Box::into_raw(Box::new(cipher)) as jlong);
            }
        }
        env.throw_new(
            "java/security/InvalidKeyException",
            "Invalid AES key length",
        )?;
        Err(Error::JavaException)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeProximityDecryptor_decrypt(
    env: JNIEnv,
    _: JObject,
    handle: jlong,
    data: JByteArray,
) -> jbyteArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let address = handle as usize as *const ProximityCipher;
        // SAFETY: The Kotlin cache serializes close with decrypt and keeps the cleaner's owner
        // reachable until this call exits. Its private handle was returned by `create` above.
        let cipher = unsafe { address.as_ref() }.ok_or(Error::NullPtr("proximity cipher"))?;
        let size = env.get_array_length(&data)?;
        if size < BLOCK_SIZE as i32 {
            env.throw_new(
                "java/lang/IllegalArgumentException",
                "Incomplete proximity block",
            )?;
            return Err(Error::JavaException);
        }
        let mut input = [0i8; BLOCK_SIZE];
        env.get_byte_array_region(&data, size - BLOCK_SIZE as i32, &mut input)?;
        let mut block = Block::<Aes128Dec>::from(input.map(|value| value as u8));
        cipher.decrypt(&mut block);
        Ok(env.byte_array_from_slice(&block)?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_bluetooth_NativeProximityDecryptor_release(
    _: JNIEnv,
    _: JObject,
    handle: jlong,
) {
    if handle != 0 {
        // SAFETY: The Kotlin cleanup action takes the pointer exactly once and all decrypts
        // on this entry have returned. Dropping the cipher zeroizes the expanded round keys.
        unsafe { drop(Box::from_raw(handle as usize as *mut ProximityCipher)) };
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decrypts_aes128_known_answer_repeatedly_with_one_key_schedule() {
        let key: [u8; 16] = std::array::from_fn(|index| index as u8);
        let ciphertext = [
            0x69, 0xc4, 0xe0, 0xd8, 0x6a, 0x7b, 0x04, 0x30, 0xd8, 0xcd, 0xb7, 0x80, 0x70, 0xb4,
            0xc5, 0x5a,
        ];
        let cipher = ProximityCipher::new(&key).expect("valid AES-128 key length");
        for _ in 0..10 {
            let mut block = ciphertext.into();
            cipher.decrypt(&mut block);
            assert_eq!(
                <[u8; 16]>::from(block),
                std::array::from_fn(|index| index as u8 * 17)
            );
        }
    }
}
