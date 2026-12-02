use jni::{
    JNIEnv,
    objects::{JObject, JString},
    sys::{JNI_FALSE, jboolean, jint, jstring},
};
use std::{ptr, str};

mod camera;
mod dispatch;

const APP_PREFIX: &str = "1|app|";
const ACTION_PREFIX: &str = "1|action|";
const CAMERA: jint = -1;
const ALARMS: jint = -2;

enum Target {
    App,
    Camera,
    Alarms,
}

fn valid_package(name: &str, require_multiple_parts: bool) -> bool {
    (1..=255).contains(&name.len())
        && (!require_multiple_parts || name.contains('.'))
        && name.as_bytes().split(|&byte| byte == b'.').all(|part| {
            part.split_first().is_some_and(|(first, rest)| {
                first.is_ascii_alphabetic()
                    && rest
                        .iter()
                        .all(|byte| byte.is_ascii_alphanumeric() || *byte == b'_')
            })
        })
}

fn parse_package(name: &str) -> Option<Target> {
    valid_package(name, false).then_some(Target::App)
}

fn parse_action(action: &str) -> Option<Target> {
    match action {
        "camera" => Some(Target::Camera),
        "alarms" => Some(Target::Alarms),
        _ => None,
    }
}

fn parse_record(record: &str) -> Option<Target> {
    if let Some(package) = record.strip_prefix(APP_PREFIX) {
        parse_package(package)
    } else {
        parse_action(record.strip_prefix(ACTION_PREFIX)?)
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeStemShortcutCodec_encode(
    env: JNIEnv,
    _: JObject,
    value: JString,
    app: jboolean,
) -> jstring {
    crate::jni_or(env, ptr::null_mut(), |env| {
        let input = env.get_string(&value)?;
        // Java's modified UTF-8 uses the same bytes for the non-NUL ASCII grammar.
        let Ok(input) = str::from_utf8(input.to_bytes()) else {
            return Ok(ptr::null_mut());
        };
        let target = if app != JNI_FALSE {
            parse_package(input)
        } else {
            parse_action(input)
        };
        let prefix = match target {
            Some(Target::App) => APP_PREFIX,
            Some(Target::Camera | Target::Alarms) => ACTION_PREFIX,
            None => return Ok(ptr::null_mut()),
        };
        Ok(env.new_string(format!("{prefix}{input}"))?.into_raw())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeStemShortcutCodec_classify(
    env: JNIEnv,
    _: JObject,
    value: JString,
) -> jint {
    crate::jni_or(env, 0, |env| {
        let input = env.get_string(&value)?;
        let target = str::from_utf8(input.to_bytes()).ok().and_then(parse_record);
        Ok(match target {
            Some(Target::App) => APP_PREFIX.len() as jint,
            Some(Target::Camera) => CAMERA,
            Some(Target::Alarms) => ALARMS,
            None => 0,
        })
    })
}
