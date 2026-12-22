//! Battery projections for widget views and system headset reporting.
use jni::{
    JNIEnv,
    objects::{JIntArray, JObject},
    sys::jint,
};

const OUTPUTS: usize = 4;
const RECORD: usize = 3;

fn available(level: i32, status: i32) -> bool {
    (0..=100).contains(&level) && matches!(status, 1 | 2 | 5)
}

#[derive(Clone, Copy)]
struct Reading {
    index: i32,
    level: i32,
    status: i32,
}

#[derive(Default)]
struct Selection {
    readings: [Option<Reading>; 3], // Left, right, case.
}

impl Selection {
    fn accept(&mut self, index: i32, [component, level, status]: [i32; RECORD]) {
        // Only connected readings are eligible. A second report for the same component
        // must not replace an earlier valid report.
        if !available(level, status) {
            return;
        }
        let slot = match component {
            4 => 0,
            2 => 1,
            8 => 2,
            _ => return,
        };
        self.readings[slot].get_or_insert(Reading {
            index,
            level,
            status,
        });
    }

    fn indices(self) -> [i32; OUTPUTS] {
        let [left, right, case] = self.readings;
        let combined = match (left, right) {
            (Some(l), Some(r)) if l.status == r.status && l.level.abs_diff(r.level) <= 3 => {
                Some(if l.level <= r.level { l } else { r })
            }
            _ => None,
        };
        [left, right, case, combined].map(|reading| reading.map_or(-1, |r| r.index))
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_presentation_components_NativeBatteryView_selectIndices(
    env: JNIEnv,
    _this: JObject,
    buffer: JIntArray,
) {
    // The scratch array starts with four indices, followed by the (component, level, status)
    // triples. Indexing the original list keeps its Battery objects on the Kotlin side.
    crate::jni_or(env, (), |env| {
        let len = env.get_array_length(&buffer)? as usize;
        if len < OUTPUTS || !(len - OUTPUTS).is_multiple_of(RECORD) {
            return env.throw_new(
                "java/lang/IllegalArgumentException",
                "Invalid battery view buffer",
            );
        }
        let mut selected = Selection::default();
        let mut batch = [0; RECORD * 16];
        for start in (OUTPUTS..len).step_by(batch.len()) {
            let count = (len - start).min(batch.len());
            env.get_int_array_region(&buffer, start as i32, &mut batch[..count])?;
            for (i, &record) in batch[..count].as_chunks::<RECORD>().0.iter().enumerate() {
                let index = (start - OUTPUTS) / RECORD + i;
                selected.accept(index as i32, record);
            }
            if selected.readings.iter().all(Option::is_some) {
                break;
            }
        }
        env.set_int_array_region(&buffer, 0, &selected.indices())
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_me_kavishdevar_librepods_data_NativeSystemBatteryLevel_report(
    env: JNIEnv,
    _: JObject,
    readings: JIntArray,
) -> jint {
    crate::jni_or(env, -1, |env| {
        let len = env.get_array_length(&readings)? as usize;
        let mut lowest = None;
        let mut batch = [0; RECORD * 16];
        for start in (0..len).step_by(batch.len()) {
            let count = (len - start).min(batch.len());
            env.get_int_array_region(&readings, start as i32, &mut batch[..count])?;
            for &[component, level, status] in batch[..count].as_chunks::<RECORD>().0 {
                if matches!(component, 2 | 4) && available(level, status) {
                    lowest = Some(lowest.map_or(level, |prior: i32| prior.min(level)));
                }
            }
        }
        Ok(match lowest {
            None => -1,
            Some(0) => 0,
            Some(level) => level | (((level - 1) / 10) << 8),
        })
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn picks_first_valid_reading_and_combines_only_matching_buds() {
        for right in 43..=57 {
            for right_status in [1, 2, 4, 5] {
                let records = [
                    [4, -1, 1],
                    [4, 90, 4],
                    [4, 50, 1],
                    [4, 88, 2],
                    [8, 101, 1],
                    [8, 0, 5],
                    [2, right, right_status],
                ];
                let mut selected = Selection::default();
                for (i, record) in records.into_iter().enumerate() {
                    selected.accept(i as i32, record);
                }
                let right_index = if right_status == 4 { -1 } else { 6 };
                let combined = match right {
                    47..=49 if right_status == 1 => 6,
                    50..=53 if right_status == 1 => 2,
                    _ => -1,
                };
                assert_eq!(selected.indices(), [2, right_index, 5, combined]);
            }
        }
        assert_eq!(Selection::default().indices(), [-1; 4]);
    }
}
