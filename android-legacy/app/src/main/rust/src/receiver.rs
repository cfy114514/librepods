//! Android instantiates BootReceiver by its manifest name. Rust owns action
//! dispatch and keeps restoring the timer ahead of any service startup.
use jni::JNIEnv;
use jni::errors::{Error, Result};
use jni::objects::{JObject, JString, JValue};

#[derive(Clone, Copy, Debug, PartialEq)]
enum Restore {
    Boot,
    Updated,
    ClockChanged,
}

fn requested(action: &str) -> Option<Restore> {
    match action {
        "android.intent.action.BOOT_COMPLETED" => Some(Restore::Boot),
        "android.intent.action.MY_PACKAGE_REPLACED" => Some(Restore::Updated),
        "android.intent.action.TIME_SET" => Some(Restore::ClockChanged),
        _ => None,
    }
}

fn start_service(env: &mut JNIEnv, context: &JObject) -> Result<()> {
    let class = env.find_class("me/kavishdevar/librepods/services/AirPodsService")?;
    let intent = env.new_object(
        "android/content/Intent",
        "(Landroid/content/Context;Ljava/lang/Class;)V",
        &[context.into(), (&class).into()],
    )?;
    env.call_method(
        context,
        "startForegroundService",
        "(Landroid/content/Intent;)Landroid/content/ComponentName;",
        &[(&intent).into()],
    )?;
    Ok(())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_receivers_BootReceiver_dispatch(
    env: JNIEnv,
    _: JObject,
    context: JObject,
    action: JString,
) {
    crate::jni_or(env, (), |env| {
        if action.is_null() {
            return Ok(());
        }
        let value: String = env.get_string(&action)?.into();
        let Some(event) = requested(&value) else {
            return Ok(());
        };
        let timers = env
            .get_static_field(
                "me/kavishdevar/librepods/utils/SleepTimerManager",
                "INSTANCE",
                "Lme/kavishdevar/librepods/utils/SleepTimerManager;",
            )?
            .l()?;
        env.call_method(
            timers,
            "restore",
            "(Landroid/content/Context;Z)V",
            &[
                (&context).into(),
                JValue::Bool((event == Restore::Boot).into()),
            ],
        )?;
        if event == Restore::ClockChanged {
            return Ok(());
        }
        // Match the original receiver's catch (Exception): log a service launch
        // rejection, while allowing JVM Errors and timer failures to reach Android.
        match start_service(env, &context) {
            Err(Error::JavaException) => {
                let exception = env.exception_occurred()?;
                env.exception_clear()?;
                if env.is_instance_of(&exception, "java/lang/Exception")? {
                    env.call_method(exception, "printStackTrace", "()V", &[])?;
                } else {
                    env.throw(exception)?;
                }
                Ok(())
            }
            result => result,
        }
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn android_actions_distinguish_reboot_from_clock_corrections() {
        assert_eq!(
            requested("android.intent.action.BOOT_COMPLETED"),
            Some(Restore::Boot)
        );
        assert_eq!(
            requested("android.intent.action.MY_PACKAGE_REPLACED"),
            Some(Restore::Updated)
        );
        assert_eq!(
            requested("android.intent.action.TIME_SET"),
            Some(Restore::ClockChanged)
        );
        assert_eq!(requested("android.intent.action.PACKAGE_REPLACED"), None);
        assert_eq!(requested(""), None);
    }
}
