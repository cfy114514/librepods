//! Connection health classification for evidence already attributed to the selected peer.
use jni::JNIEnv;
use jni::objects::JObject;
use jni::sys::{JNI_FALSE, jboolean, jint, jlong};

const MAX_SAMPLE_AGE_MS: i64 = 15_000;
const MAX_EVIDENCE_AGE_MS: i64 = 120_000;
const SERVICE_STARTING: jint = 0;
const SERVICE_STOPPED: jint = 2;

// The discriminants follow the Kotlin enums in ConnectionHealth.kt.
#[repr(i32)]
#[derive(Clone, Copy)]
enum Status {
    NoDevice,
    PermissionRequired,
    BluetoothOff,
    Unknown,
    Stale,
    Disconnected,
    Connecting,
    Connected,
    Disconnecting,
    WaitingForData,
    ReceivingData,
    ServiceResponding,
    ServiceStarting,
    ServiceStopped,
}

#[repr(i32)]
enum BackgroundPolicy {
    Unknown,
    Restricted,
    Optimized,
    Unrestricted,
}

fn boolean_evidence(code: jint) -> Option<bool> {
    match code & 3 {
        1 => Some(false),
        2 => Some(true),
        _ => None,
    }
}

fn fresh(observed: i64, now: i64, max_age: i64) -> bool {
    observed >= 0 && now >= observed && now - observed <= max_age
}

fn device_prerequisite(
    has_peer: bool,
    permission: Option<bool>,
    enabled: Option<bool>,
) -> Option<Status> {
    if !has_peer {
        return Some(Status::NoDevice);
    }
    match (permission, enabled) {
        (Some(false), _) => Some(Status::PermissionRequired),
        (_, Some(false)) => Some(Status::BluetoothOff),
        (Some(true), Some(true)) => None,
        _ => Some(Status::Unknown),
    }
}

fn profile_status(state: jint, evidence_fresh: bool) -> Status {
    let status = match state {
        0 => Status::Disconnected,
        1 => Status::Connecting,
        2 => Status::Connected,
        3 => Status::Disconnecting,
        _ => return Status::Unknown,
    };
    if evidence_fresh {
        status
    } else {
        Status::Stale
    }
}

fn control_status(
    connected: Option<bool>,
    changed_at: i64,
    packet_at: Option<i64>,
    evidence_fresh: impl Fn(i64) -> bool,
) -> Status {
    let Some(connected) = connected else {
        return Status::Unknown;
    };
    let observed_at = if connected {
        packet_at.unwrap_or(changed_at)
    } else {
        changed_at
    };
    if !evidence_fresh(observed_at) {
        Status::Stale
    } else if !connected {
        Status::Disconnected
    } else if packet_at.is_some() {
        Status::ReceivingData
    } else {
        Status::WaitingForData
    }
}

fn service_status(state: jint, sample_fresh: bool) -> Status {
    match state {
        -1 => Status::Unknown,
        _ if !sample_fresh => Status::Stale,
        SERVICE_STARTING => Status::ServiceStarting,
        SERVICE_STOPPED => Status::ServiceStopped,
        _ => Status::ServiceResponding,
    }
}

fn background_policy(exempt: Option<bool>, restricted: Option<bool>) -> BackgroundPolicy {
    match (exempt, restricted) {
        (_, Some(true)) => BackgroundPolicy::Restricted,
        (Some(false), _) => BackgroundPolicy::Optimized,
        (Some(true), Some(false)) => BackgroundPolicy::Unrestricted,
        _ => BackgroundPolicy::Unknown,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeConnectionHealth_summarize(
    _: JNIEnv,
    _: JObject,
    now: jlong,
    has_peer: jboolean,
    service_state: jint,
    service_at: jlong,
    platform_flags: jint,
    platform_at: jlong,
    media_state: jint,
    media_at: jlong,
    calls_state: jint,
    calls_at: jlong,
    control_connected: jint,
    control_at: jlong,
    has_packet: jboolean,
    packet_at: jlong,
) -> jint {
    let platform_fresh = fresh(platform_at, now, MAX_SAMPLE_AGE_MS);
    let platform = if platform_fresh { platform_flags } else { 0 };
    let permission = boolean_evidence(platform);
    let enabled = boolean_evidence(platform >> 2);
    let exempt = boolean_evidence(platform >> 4);
    let restricted = boolean_evidence(platform >> 6);
    let service_fresh = fresh(service_at, now, MAX_SAMPLE_AGE_MS);
    let evidence_fresh = |observed_at| {
        service_fresh
            && service_state != SERVICE_STOPPED
            && fresh(observed_at, now, MAX_EVIDENCE_AGE_MS)
    };

    let prerequisite = device_prerequisite(has_peer != JNI_FALSE, permission, enabled);
    let [media, calls, control] = match prerequisite {
        Some(blocked) => [blocked; 3],
        None => [
            profile_status(media_state, evidence_fresh(media_at)),
            profile_status(calls_state, evidence_fresh(calls_at)),
            control_status(
                boolean_evidence(control_connected),
                control_at,
                (has_packet != JNI_FALSE).then_some(packet_at),
                evidence_fresh,
            ),
        ],
    };

    media as jint
        | (calls as jint) << 4
        | (control as jint) << 8
        | (service_status(service_state, service_fresh) as jint) << 12
        | (background_policy(exempt, restricted) as jint) << 16
        | (jint::from(platform_fresh)) << 18
        | (jint::from(prerequisite.is_none())) << 19
        | (jint::from(permission == Some(false))) << 20
}
