//! Walks proximity-response metadata without reading any key values.
use super::{PROXIMITY_KEYS_RESPONSE, has_header};

#[cfg_attr(test, derive(Debug, PartialEq, Eq))]
pub(super) enum Error<E> {
    Read(E),
    Malformed(&'static str),
}

// The JNI adapter reads only the ranges requested by this walker.
#[inline(always)]
pub(super) fn key_offsets<E>(
    size: usize,
    mut read_region: impl FnMut(usize, &mut [i8]) -> Result<(), E>,
) -> Result<i64, Error<E>> {
    let mut frame = [0; 7];
    if size < frame.len() {
        return Err(Error::Malformed("Invalid proximity keys header"));
    }
    read_region(0, &mut frame).map_err(Error::Read)?;
    if !has_header(&frame) || frame[4] as u8 != PROXIMITY_KEYS_RESPONSE {
        return Err(Error::Malformed("Invalid proximity keys header"));
    }

    let mut keys = [0i32; 2];
    let mut offset = frame.len();
    let mut entry = [0; 4];
    for _ in 0..frame[6] as u8 {
        // Firmware 9A348 may overstate the count but ends at a complete key.
        if offset == size && keys[0] != 0 {
            break;
        }
        if size - offset < entry.len() {
            return Err(Error::Malformed("Truncated proximity key header"));
        }
        // Read metadata only. The key bytes stay in the caller's array.
        read_region(offset, &mut entry).map_err(Error::Read)?;
        let key_type = entry[0];
        let length = usize::from(entry[2] as u8);
        offset += entry.len();
        if length > size - offset {
            return Err(Error::Malformed("Truncated proximity key value"));
        }
        if matches!(key_type, 1 | 4) {
            if length != 16 {
                return Err(Error::Malformed("Invalid proximity key length"));
            }
            // The sign identifies the key type. A replacement keeps its first slot.
            let start = offset as i32;
            let key = if key_type == 1 { start } else { -start };
            let slot = usize::from(keys[0] != 0 && keys[0].signum() != key.signum());
            keys[slot] = key;
        }
        offset += length;
    }
    Ok(i64::from(keys[0] as u32) | (i64::from(keys[1]) << 32))
}

#[cfg(test)]
mod tests {
    use super::*;

    type Read = (usize, usize);

    fn frame(count: u8) -> [i8; 7] {
        [4, 0, 4, 0, PROXIMITY_KEYS_RESPONSE as i8, 0, count as i8]
    }

    fn probe(
        size: usize,
        frame: [i8; 7],
        entries: &[(usize, [i8; 4])],
        fail_offset: Option<usize>,
    ) -> (Result<i64, Error<usize>>, Vec<Read>) {
        let mut reads = Vec::new();
        let result = key_offsets(size, |offset, bytes| {
            reads.push((offset, bytes.len()));
            if fail_offset == Some(offset) {
                return Err(offset);
            }
            let allowed = if offset == 0 {
                frame.as_slice()
            } else {
                &entries
                    .iter()
                    .find(|(position, _)| *position == offset)
                    .expect("walker requested bytes outside metadata")
                    .1
            };
            bytes.copy_from_slice(allowed);
            Ok(())
        });
        (result, reads)
    }

    fn slots(result: Result<i64, Error<usize>>) -> [i32; 2] {
        let packed = result.unwrap();
        [packed as i32, (packed >> 32) as i32]
    }

    #[test]
    fn checks_header_size_before_reading_and_propagates_read_failure() {
        let invalid = "Invalid proximity keys header";
        for size in 0..7 {
            assert_eq!(
                probe(size, frame(2), &[], Some(0)),
                (Err(Error::Malformed(invalid)), vec![])
            );
        }
        let mut bad = frame(2);
        bad[4] = 0;
        assert_eq!(
            probe(500, bad, &[], None),
            (Err(Error::Malformed(invalid)), vec![(0, 7)])
        );
        assert_eq!(
            probe(500, bad, &[], Some(0)),
            (Err(Error::Read(0)), vec![(0, 7)])
        );
        assert_eq!(probe(500, frame(0), &[], None), (Ok(0), vec![(0, 7)]));
    }

    #[test]
    fn skips_values_and_keeps_first_type_order_and_latest_offsets() {
        let entries = [
            (7, [2, -1, 3, -1]),
            (14, [4, 0, 16, 0]),
            (34, [1, 0, 16, 0]),
            (54, [4, 0, 16, 0]),
            (74, [-1, 0, 0, 0]),
            (78, [1, 0, 16, 0]),
        ];
        let (result, reads) = probe(106, frame(6), &entries, None);
        assert_eq!(slots(result), [-58, 82]);
        assert_eq!(
            reads,
            [(0, 7), (7, 4), (14, 4), (34, 4), (54, 4), (74, 4), (78, 4)]
        );
        assert_eq!(
            probe(106, frame(6), &entries, Some(34)),
            (Err(Error::Read(34)), vec![(0, 7), (7, 4), (14, 4), (34, 4)])
        );
    }

    #[test]
    fn checks_truncation_before_length_and_accepts_exact_firmware_eof_only_after_known_type() {
        let recognized = [(7, [4, 0, 16, 0])];
        let unknown = [(7, [63, 0, 16, 0])];
        let reads = vec![(0, 7), (7, 4)];
        let (result, exact_reads) = probe(27, frame(255), &recognized, None);
        assert_eq!(slots(result), [-11, 0]);
        assert_eq!(exact_reads, reads);
        let truncated_entry = "Truncated proximity key header";
        assert_eq!(
            probe(27, frame(255), &unknown, None),
            (Err(Error::Malformed(truncated_entry)), reads.clone())
        );
        assert_eq!(
            probe(28, frame(255), &recognized, None),
            (Err(Error::Malformed(truncated_entry)), reads.clone())
        );
        let oversized = [(7, [1, 0, -1, 0])];
        assert_eq!(
            probe(265, frame(1), &oversized, None),
            (
                Err(Error::Malformed("Truncated proximity key value")),
                reads.clone()
            )
        );
        assert_eq!(
            probe(266, frame(1), &oversized, None),
            (Err(Error::Malformed("Invalid proximity key length")), reads)
        );
    }

    #[test]
    fn reads_255_headers_with_unsigned_lengths_and_an_offset_above_u16() {
        let mut entries: Vec<_> = (0..254)
            .map(|entry| (7 + entry * 259, [2, 0, -1, 0]))
            .collect();
        let last = 7 + 254 * 259;
        entries.push((last, [4, 0, 16, 0]));
        let (result, reads) = probe(last + 20, frame(255), &entries, None);
        assert!(last > u16::MAX as usize);
        assert_eq!(slots(result), [-((last + 4) as i32), 0]);
        let expected: Vec<_> = std::iter::once((0, 7))
            .chain(entries.iter().map(|&(offset, _)| (offset, 4)))
            .collect();
        assert_eq!(reads, expected);
    }
}
