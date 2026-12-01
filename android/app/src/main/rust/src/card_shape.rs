use jni::JNIEnv;
use jni::objects::{JObject, JValue};

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_presentation_screens_NativeCardShape_trace(
    env: JNIEnv,
    _receiver: JObject,
    path: JObject,
    width: f32,
    height: f32,
    radius: f32,
    amplitude: f32,
    wavelength: f32,
) {
    crate::jni_or(env, (), |env| {
        let mut draw = |name: &str, signature: &str, values: &[JValue]| {
            env.call_method(&path, name, signature, values).map(|_| ())
        };
        draw("moveTo", "(FF)V", &[radius.into(), 0.0_f32.into()])?;
        let mut x = radius;
        let end = width - radius - wavelength;
        while end.is_finite() && x < end && x + wavelength > x {
            let next = x + wavelength;
            for (control_x, control_y, end_x) in [
                (x + wavelength / 4.0, -amplitude, x + wavelength / 2.0),
                (x + wavelength * 3.0 / 4.0, amplitude, next),
            ] {
                draw(
                    "quadTo",
                    "(FFFF)V",
                    &[control_x, control_y, end_x, 0.0].map(JValue::Float),
                )?;
            }
            x = next;
        }

        let diameter = 2.0 * radius;
        let right = width - diameter;
        let bottom = height - diameter;
        // Android connects the end of the wave to the first arc. Each later
        // corner has an explicit straight edge before its clockwise quarter-turn.
        for (edge, bounds, start_angle) in [
            (None, [right, 0.0, width, diameter], -90.0_f32),
            (
                Some([width, height - radius]),
                [right, bottom, width, height],
                0.0,
            ),
            (
                Some([radius, height]),
                [0.0, bottom, diameter, height],
                90.0,
            ),
            (Some([0.0, radius]), [0.0, 0.0, diameter, diameter], 180.0),
        ] {
            if let Some([x, y]) = edge {
                draw("lineTo", "(FF)V", &[x.into(), y.into()])?;
            }
            let [left, top, right, bottom] = bounds;
            draw(
                "arcTo",
                "(FFFFFFZ)V",
                &[
                    left.into(),
                    top.into(),
                    right.into(),
                    bottom.into(),
                    start_angle.into(),
                    90.0_f32.into(),
                    false.into(),
                ],
            )?;
        }
        draw("close", "()V", &[])
    })
}
