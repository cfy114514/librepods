//! Native implementations shared by the Android runtime and host JVM tests.
mod aacp;
mod att;
mod audio;
mod audio_profile_ownership;
mod battery_history;
mod battery_session;
mod battery_view;
mod ble_proximity;
mod ble_rpa;
mod ble_status;
mod card_shape;
mod connection_health;
mod conversation_volume;
mod equalizer;
mod foss_entitlement;
mod gesture;
mod head_tracking;
mod head_tracking_session;
mod head_tracking_startup;
mod hearing;
mod java_utf16;
mod listening_modes;
mod log_preview;
mod media_playback;
mod orientation;
mod receiver;
mod recognition;
mod scene_feedback;
mod scene_presets;
mod sleep_timer;
mod stem_shortcut;
mod takeover;
mod temporary_premium;

use jni::{JNIEnv, errors::Error};

/// Propagate exceptions raised by the JVM, including IO and allocation failures.
fn report_jni(env: &mut JNIEnv, error: Error) {
    if !matches!(error, Error::JavaException) {
        let _ = env.throw_new("java/lang/IllegalStateException", error.to_string());
    }
}

/// Return the ABI's failure value while leaving the Java exception pending.
fn jni_or<'local, T>(
    mut env: JNIEnv<'local>,
    fallback: T,
    call: impl FnOnce(&mut JNIEnv<'local>) -> jni::errors::Result<T>,
) -> T {
    call(&mut env).unwrap_or_else(|error| {
        report_jni(&mut env, error);
        fallback
    })
}
