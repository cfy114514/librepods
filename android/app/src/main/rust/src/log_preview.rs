//! Bounded preview ranges for a log tail already decoded by the JVM.
use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{JObject, JString};
use jni::sys::{JNI_FALSE, jboolean, jint, jintArray};
use std::collections::VecDeque;
use std::ptr;

const MAX_LINES: usize = 2000;
const MAX_LINE_UNITS: usize = 4096;
const LF: u16 = b'\n' as u16;
const CR: u16 = b'\r' as u16;

fn select_ranges(units: &[u16], starts_at_boundary: bool, truncated_prefix: bool) -> Vec<jint> {
    let mut start = if starts_at_boundary {
        0
    } else {
        // Only LF marks the end of a partial first line at the physical tail boundary.
        units
            .iter()
            .position(|&unit| unit == LF)
            .map_or(0, |i| i + 1)
    };
    let mut truncated = truncated_prefix;
    let mut lines = VecDeque::new();
    loop {
        let end = units[start..]
            .iter()
            .position(|&unit| unit == LF || unit == CR)
            .map_or(units.len(), |index| start + index);
        let clipped = end - start > MAX_LINE_UNITS;
        if lines.len() == MAX_LINES {
            lines.pop_front();
            truncated = true;
        }
        truncated |= clipped;
        lines.push_back([
            start as jint,
            end.min(start + MAX_LINE_UNITS) as jint,
            jint::from(clipped),
        ]);

        let Some(&separator) = units.get(end) else {
            break;
        };
        start = end + 1;
        if separator == CR && units.get(start) == Some(&LF) {
            start += 1;
        }
    }

    let mut output = Vec::with_capacity(1 + 3 * lines.len());
    output.push(jint::from(truncated));
    output.extend(lines.into_iter().flatten());
    output
}

fn string_units(env: &JNIEnv, text: &JString) -> Result<Vec<u16>> {
    if text.is_null() {
        return Err(Error::NullPtr("preview text"));
    }
    let raw = env.get_native_interface();
    // SAFETY: `raw` and the Java string belong to the active JNI invocation.
    let interface = unsafe { &**raw };
    let get_length = interface
        .GetStringLength
        .ok_or(Error::JNIEnvMethodNotFound("GetStringLength"))?;
    let get_region = interface
        .GetStringRegion
        .ok_or(Error::JNIEnvMethodNotFound("GetStringRegion"))?;
    // SAFETY: `text` is non-null and the JVM returns its length in UTF-16 units.
    let length = unsafe { get_length(raw, text.as_raw()) };
    if env.exception_check()? {
        return Err(Error::JavaException);
    }
    let mut units = vec![0; length as usize];
    if !units.is_empty() {
        // SAFETY: the source and destination each have exactly `length` UTF-16 units.
        unsafe { get_region(raw, text.as_raw(), 0, length, units.as_mut_ptr()) };
        if env.exception_check()? {
            return Err(Error::JavaException);
        }
    }
    Ok(units)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_presentation_screens_NativeLogPreview_selectRanges(
    env: JNIEnv,
    _: JObject,
    text: JString,
    starts_at_boundary: jboolean,
    truncated_prefix: jboolean,
) -> jintArray {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let units = string_units(env, &text)?;
        let ranges = select_ranges(
            &units,
            starts_at_boundary != JNI_FALSE,
            truncated_prefix != JNI_FALSE,
        );
        let result = env.new_int_array(ranges.len() as jint)?;
        env.set_int_array_region(&result, 0, &ranges)?;
        Ok(result.into_raw())
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_partial_tail_discards_through_lf_and_retains_empty_final_lines() {
        let units: Vec<_> = "a\rb\r\nc\r\n\n".encode_utf16().collect();
        assert_eq!(
            select_ranges(&units, false, true),
            [1, 5, 6, 0, 8, 8, 0, 9, 9, 0]
        );
        assert_eq!(select_ranges(&[CR], false, true), [1, 0, 0, 0, 1, 1, 0]);
        assert_eq!(select_ranges(&[], true, false), [0, 0, 0, 0]);
    }

    #[test]
    fn clips_utf16_units_and_discards_only_excess_lines() {
        let mut units = vec![b'x' as u16; MAX_LINE_UNITS - 1];
        units.extend([0xd83d, 0xde00]);
        assert_eq!(select_ranges(&units, true, false), [1, 0, 4096, 1]);

        let mut units = vec![LF; MAX_LINES - 1];
        let exact = select_ranges(&units, true, false);
        assert_eq!(exact.len(), 1 + MAX_LINES * 3);
        assert_eq!(&exact[..4], &[0, 0, 0, 0]);
        units.push(LF);
        let excess = select_ranges(&units, true, false);
        assert_eq!(excess.len(), exact.len());
        assert_eq!(&excess[..4], &[1, 1, 1, 0]);
    }
}
