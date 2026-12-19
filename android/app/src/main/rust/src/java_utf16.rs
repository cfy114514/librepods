//! Read exact UTF-16 code units from JVM strings, including unmatched surrogates.
use jni::JNIEnv;
use jni::errors::{Error, JniError, Result};
use jni::objects::JString;
use jni::sys::jint;

pub(crate) fn length(env: &JNIEnv, text: &JString) -> Result<usize> {
    if text.is_null() {
        return Err(Error::NullPtr("UTF-16 string"));
    }
    let raw = env.get_native_interface();
    // SAFETY: `raw` belongs to this JNI invocation and `text` is a non-null Java string.
    let count = unsafe {
        let get_length = (&**raw)
            .GetStringLength
            .ok_or(Error::JNIEnvMethodNotFound("GetStringLength"))?;
        get_length(raw, text.as_raw())
    };
    if env.exception_check()? {
        return Err(Error::JavaException);
    }
    Ok(count as usize)
}

pub(crate) fn read_prefix(env: &JNIEnv, text: &JString, units: &mut [u16]) -> Result<()> {
    if units.is_empty() {
        return Ok(());
    }
    if text.is_null() {
        return Err(Error::NullPtr("UTF-16 string"));
    }
    let count =
        jint::try_from(units.len()).map_err(|_| Error::JniCall(JniError::InvalidArguments))?;
    let raw = env.get_native_interface();
    // SAFETY: JNI checks the source bounds. The destination slice holds `count` writable units.
    unsafe {
        let get_region = (&**raw)
            .GetStringRegion
            .ok_or(Error::JNIEnvMethodNotFound("GetStringRegion"))?;
        get_region(raw, text.as_raw(), 0, count, units.as_mut_ptr());
    }
    if env.exception_check()? {
        return Err(Error::JavaException);
    }
    Ok(())
}
