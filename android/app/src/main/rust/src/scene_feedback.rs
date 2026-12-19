//! Per-setting decisions for AACP preset writes and observed device reports.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

#[repr(i32)]
enum Feedback {
    Ignored = -1,
    Waiting = -2,
    WriteWithoutDispatch = -3,
    // Completed decisions use SceneResultDetail ordinals.
    DeviceReported = 2,
    NotSent = 3,
    WriteFailed = 4,
    NoDeviceReport = 5,
    DifferentValue = 6,
    EarlierRequestUnresolved = 10,
}

fn confirmation(written: bool, report_matches: bool, ambiguous: bool) -> Feedback {
    if !written || !report_matches {
        Feedback::Waiting
    } else if ambiguous {
        Feedback::EarlierRequestUnresolved
    } else {
        Feedback::DeviceReported
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeSceneFeedback_receive(
    _: JNIEnv,
    _: JObject,
    boundary: jlong,
    latest: jlong,
    sequence: jlong,
    written: jboolean,
    report_matches: jboolean,
    ambiguous: jboolean,
) -> jint {
    if sequence <= boundary || sequence <= latest {
        return Feedback::Ignored as jint;
    }
    confirmation(
        written != JNI_FALSE,
        report_matches != JNI_FALSE,
        ambiguous != JNI_FALSE,
    ) as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeSceneFeedback_writeFinished(
    _: JNIEnv,
    _: JObject,
    success: jboolean,
    dispatched: jboolean,
    report_matches: jboolean,
    ambiguous: jboolean,
) -> jint {
    if success == JNI_FALSE {
        // A write or flush error may have reached the device after dispatch.
        return Feedback::WriteFailed as jint;
    }
    if dispatched == JNI_FALSE {
        // A successful write with a missing observer still makes a retry ambiguous.
        return Feedback::WriteWithoutDispatch as jint;
    }
    confirmation(true, report_matches != JNI_FALSE, ambiguous != JNI_FALSE) as jint
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeSceneFeedback_finishReason(
    _: JNIEnv,
    _: JObject,
    expired: jboolean,
    written: jboolean,
    dispatched: jboolean,
    reported: jboolean,
    ambiguous: jboolean,
) -> jint {
    let feedback = if expired == JNI_FALSE && written != JNI_FALSE {
        Feedback::Ignored
    } else if dispatched == JNI_FALSE {
        Feedback::NotSent
    } else if expired == JNI_FALSE {
        Feedback::NoDeviceReport
    } else if ambiguous != JNI_FALSE {
        Feedback::EarlierRequestUnresolved
    } else if reported != JNI_FALSE {
        Feedback::DifferentValue
    } else {
        Feedback::NoDeviceReport
    };
    feedback as jint
}
