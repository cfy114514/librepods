use jni::{
    JNIEnv,
    objects::{JByteArray, JObject, JString},
    sys::{JNI_FALSE, jboolean, jint},
};

const MARKER: &[u8] = b"LibrePodsCameraReady";
const MAX_LINE_UNITS: jint = 256;
const LENGTH_MASK: jint = 0x1ff;
const MATCH_SHIFT: u32 = 9;
const MATCH_MASK: jint = 0x1f;
const INVALID: jint = 1 << 14;
const READY: jint = 1 << 15;

#[derive(Default)]
struct ReadinessLine {
    length: jint,
    matched: usize,
    invalid: bool,
}

impl ReadinessLine {
    fn from_state(state: jint) -> Self {
        Self {
            length: state & LENGTH_MASK,
            matched: ((state >> MATCH_SHIFT) & MATCH_MASK) as usize,
            invalid: state & INVALID != 0,
        }
    }

    fn include(&mut self, byte: u8) {
        if self.length == MAX_LINE_UNITS {
            *self = Self::default();
        }
        self.length += 1;
        if self.invalid {
            return;
        }
        // Kotlin trims ASCII whitespace on both sides of the marker. Signed high bytes became
        // UTF-16 units in U+FF80..U+FFFF, none of which are whitespace.
        let whitespace = matches!(byte, b'\t'..=b'\r' | 0x1c..=0x1f | b' ');
        if whitespace && (self.matched == 0 || self.matched == MARKER.len()) {
            return;
        }
        if MARKER.get(self.matched) == Some(&byte) {
            self.matched += 1;
        } else {
            self.invalid = true;
        }
    }

    fn scan(mut self, bytes: &[i8]) -> jint {
        let mut ready = false;
        for &byte in bytes {
            if byte as u8 == b'\n' {
                ready |= !self.invalid && self.matched == MARKER.len();
                self = Self::default();
            } else {
                self.include(byte as u8);
            }
        }
        self.length
            | ((self.matched as jint) << MATCH_SHIFT)
            | if self.invalid { INVALID } else { 0 }
            | if ready { READY } else { 0 }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeCameraShortcut_scanReadiness(
    env: JNIEnv,
    _: JObject,
    previous: jint,
    buffer: JByteArray,
    count: jint,
) -> jint {
    crate::jni_or(env, previous, |env| {
        let mut storage = [0; MAX_LINE_UNITS as usize];
        let Some(bytes) = storage.get_mut(..count as usize) else {
            env.throw_new(
                "java/lang/ArrayIndexOutOfBoundsException",
                "Invalid camera output length",
            )?;
            return Ok(previous);
        };
        env.get_byte_array_region(&buffer, 0, bytes)?;
        Ok(ReadinessLine::from_state(previous).scan(bytes))
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_utils_NativeCameraShortcut_validPackage(
    env: JNIEnv,
    _: JObject,
    name: JString,
) -> jboolean {
    crate::jni_or(env, JNI_FALSE, |env| {
        let name = env.get_string(&name)?;
        let valid =
            std::str::from_utf8(name.to_bytes()).is_ok_and(|name| super::valid_package(name, true));
        Ok(jboolean::from(valid))
    })
}
