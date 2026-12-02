//! Parses RIFF chunks up to the start of a bounded PCM stream.

pub(super) trait Input {
    type Error;

    fn read_int(&mut self) -> Result<i32, Self::Error>;
    fn read<const N: usize>(&mut self) -> Result<[u8; N], Self::Error>;
    fn try_skip(&mut self, count: i64) -> Result<i64, Self::Error>;
    fn read_byte(&mut self) -> Result<i32, Self::Error>;
}

#[cfg_attr(test, derive(Debug, PartialEq, Eq))]
pub(super) enum Error<E> {
    Read(E),
    Malformed(&'static str),
    SkipEof,
}

fn require<E>(condition: bool, message: &'static str) -> Result<(), Error<E>> {
    if condition {
        Ok(())
    } else {
        Err(Error::Malformed(message))
    }
}

fn skip<I: Input>(input: &mut I, mut count: i64) -> Result<(), Error<I::Error>> {
    while count > 0 {
        let skipped = input.try_skip(count).map_err(Error::Read)?;
        if skipped > 0 {
            count -= skipped;
        } else if input.read_byte().map_err(Error::Read)? >= 0 {
            count -= 1;
        } else {
            return Err(Error::SkipEof);
        }
    }
    Ok(())
}

pub(super) fn parse<I: Input>(input: &mut I, limit: i64) -> Result<i64, Error<I::Error>> {
    let tag = input.read_int().map_err(Error::Read)?.to_be_bytes();
    require(&tag == b"RIFF", "Not RIFF")?;
    let size = i64::from((input.read_int().map_err(Error::Read)? as u32).swap_bytes());
    require(
        (36..=limit.saturating_add(65536)).contains(&size),
        "WAV too large",
    )?;
    let tag = input.read_int().map_err(Error::Read)?.to_be_bytes();
    require(&tag == b"WAVE", "Not WAV")?;

    let mut header_bytes = 12_i64;
    let mut format = None;
    loop {
        let [a, b, c, d, e, f, g, h] = input.read::<8>().map_err(Error::Read)?;
        let tag = [a, b, c, d];
        let size = i64::from(u32::from_le_bytes([e, f, g, h]));
        header_bytes += 8;
        require(header_bytes <= 65536, "WAV header too large")?;
        if &tag == b"data" {
            let Some((channels, rate, bits)) = format else {
                return Err(Error::Malformed("Invalid WAV data"));
            };
            require((1..=limit).contains(&size), "Invalid WAV data")?;
            require(size % (channels * bits / 8) == 0, "Truncated WAV frame")?;
            // The RIFF length is unsigned. Pack it above the rate and two small fields.
            return Ok((size << 32) | (rate << 16) | (channels << 8) | bits);
        }
        require(size <= 65536 - header_bytes, "WAV header chunk too large")?;
        if &tag == b"fmt " {
            require(format.is_none() && size >= 16, "Invalid WAV format")?;
            let fields = input.read::<16>().map_err(Error::Read)?;
            let word = |i| u16::from_le_bytes([fields[i], fields[i + 1]]);
            let dword = |i| i64::from(word(i)) | (i64::from(word(i + 2)) << 16);
            let encoding = word(0);
            let channels = i64::from(word(2));
            let rate = dword(4);
            let byte_rate = dword(8);
            let alignment = i64::from(word(12));
            let bits = i64::from(word(14));
            require(
                (1..=2).contains(&channels) && (8000..=48000).contains(&rate),
                "Unsupported WAV layout",
            )?;
            require(
                matches!((encoding, bits), (1, 8 | 16) | (3, 32)),
                "Unsupported WAV encoding",
            )?;
            require(
                alignment == channels * (bits / 8) && byte_rate == rate * alignment,
                "Invalid WAV alignment",
            )?;
            format = Some((channels, rate, bits));
            skip(input, size - 16)?;
        } else {
            skip(input, size)?;
        }
        skip(input, size % 2)?;
        header_bytes += size + size % 2;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::VecDeque;

    #[derive(Debug)]
    enum Call {
        Int(i32),
        Block(Vec<u8>),
        BlockError(usize, &'static str),
        Skip(i64, Result<i64, &'static str>),
        Byte(Result<i32, &'static str>),
    }

    struct Script(VecDeque<Call>);

    impl Script {
        fn next(&mut self) -> Call {
            self.0.pop_front().expect("unexpected read past the header")
        }
    }

    impl Input for Script {
        type Error = &'static str;

        fn read_int(&mut self) -> Result<i32, Self::Error> {
            match self.next() {
                Call::Int(value) => Ok(value),
                call => panic!("expected readInt, found {call:?}"),
            }
        }

        fn read<const N: usize>(&mut self) -> Result<[u8; N], Self::Error> {
            match self.next() {
                Call::Block(bytes) => Ok(bytes.try_into().expect("readFully length changed")),
                Call::BlockError(requested, message) => {
                    assert_eq!(N, requested);
                    Err(message)
                }
                call => panic!("expected readFully, found {call:?}"),
            }
        }

        fn try_skip(&mut self, count: i64) -> Result<i64, Self::Error> {
            match self.next() {
                Call::Skip(requested, result) => {
                    assert_eq!(count, requested);
                    result
                }
                call => panic!("expected skip, found {call:?}"),
            }
        }

        fn read_byte(&mut self) -> Result<i32, Self::Error> {
            match self.next() {
                Call::Byte(result) => result,
                call => panic!("expected read, found {call:?}"),
            }
        }
    }

    fn riff(size: u32) -> Vec<Call> {
        vec![
            Call::Int(i32::from_be_bytes(*b"RIFF")),
            Call::Int(i32::from_be_bytes(size.to_le_bytes())),
            Call::Int(i32::from_be_bytes(*b"WAVE")),
        ]
    }

    fn chunk(tag: &[u8; 4], size: u32) -> Call {
        Call::Block([tag.as_slice(), &size.to_le_bytes()].concat())
    }

    fn pcm(channels: u16, rate: u32, bits: u16, encoding: u16) -> Call {
        let alignment = channels * (bits / 8);
        let byte_rate = rate * u32::from(alignment);
        Call::Block(
            [
                encoding.to_le_bytes().as_slice(),
                &channels.to_le_bytes(),
                &rate.to_le_bytes(),
                &byte_rate.to_le_bytes(),
                &alignment.to_le_bytes(),
                &bits.to_le_bytes(),
            ]
            .concat(),
        )
    }

    fn replay(limit: i64, calls: Vec<Call>) -> Result<i64, Error<&'static str>> {
        let mut input = Script(calls.into());
        let result = parse(&mut input, limit);
        assert!(input.0.is_empty(), "unused calls: {:?}", input.0);
        result
    }

    #[test]
    fn skips_extensions_and_odd_padding_before_stopping_at_pcm() {
        let mut calls = riff(60);
        calls.extend([
            chunk(b"fmt ", 17),
            pcm(2, 48000, 16, 1),
            Call::Skip(1, Ok(1)),
            Call::Skip(1, Ok(1)),
            chunk(b"JUNK", 3),
            Call::Skip(3, Ok(1)),
            Call::Skip(2, Ok(0)),
            Call::Byte(Ok(5)),
            Call::Skip(1, Ok(-1)),
            Call::Byte(Ok(6)),
            Call::Skip(1, Ok(1)),
            chunk(b"data", 8),
        ]);
        assert_eq!(
            replay(8, calls),
            Ok((8 << 32) | (48000 << 16) | (2 << 8) | 16)
        );
    }

    #[test]
    fn accepts_the_exact_header_limit_without_reading_data() {
        for (filler, expected) in [
            (65484, Ok((1 << 32) | (8000 << 16) | (1 << 8) | 8)),
            (65486, Err(Error::Malformed("WAV header too large"))),
        ] {
            let mut calls = riff(65538);
            calls.extend([
                chunk(b"fmt ", 16),
                pcm(1, 8000, 8, 1),
                chunk(b"JUNK", filler),
                Call::Skip(i64::from(filler), Ok(i64::from(filler))),
                chunk(b"data", 1),
            ]);
            assert_eq!(replay(2, calls), expected);
        }
        let mut calls = riff(65538);
        calls.extend([
            chunk(b"fmt ", 16),
            pcm(1, 8000, 8, 1),
            chunk(b"JUNK", 65493),
        ]);
        assert_eq!(
            replay(2, calls),
            Err(Error::Malformed("WAV header chunk too large"))
        );
    }

    #[test]
    fn keeps_unsigned_pcm_lengths_and_validation_order() {
        let mut calls = riff(0x8000_0026);
        calls.extend([
            chunk(b"fmt ", 16),
            pcm(1, 8000, 8, 1),
            chunk(b"data", 0x8000_0001),
        ]);
        assert_eq!(
            replay(i64::MAX, calls).map(|packed| (packed as u64) >> 32),
            Ok(0x8000_0001)
        );

        let mut missing_format = riff(64);
        missing_format.push(chunk(b"data", 0));
        assert_eq!(
            replay(64, missing_format),
            Err(Error::Malformed("Invalid WAV data"))
        );

        let mut bad_format = riff(64);
        bad_format.extend([chunk(b"fmt ", 16), pcm(3, 100, 12, 2)]);
        assert_eq!(
            replay(64, bad_format),
            Err(Error::Malformed("Unsupported WAV layout"))
        );

        let mut partial_frame = riff(64);
        partial_frame.extend([chunk(b"fmt ", 16), pcm(2, 8000, 16, 1), chunk(b"data", 5)]);
        assert_eq!(
            replay(64, partial_frame),
            Err(Error::Malformed("Truncated WAV frame"))
        );
    }

    #[test]
    fn differentiates_skip_eof_from_adapter_failures() {
        for (value, expected) in [
            (Ok(-1), Err(Error::SkipEof)),
            (Err("byte"), Err(Error::Read("byte"))),
        ] {
            let mut calls = riff(60);
            calls.extend([chunk(b"JUNK", 3), Call::Skip(3, Ok(0)), Call::Byte(value)]);
            assert_eq!(replay(64, calls), expected);
        }
        let mut skip_failed = riff(60);
        skip_failed.extend([chunk(b"JUNK", 9), Call::Skip(9, Err("skip"))]);
        assert_eq!(replay(64, skip_failed), Err(Error::Read("skip")));

        let mut read_failed = riff(60);
        read_failed.extend([chunk(b"fmt ", 16), Call::BlockError(16, "format")]);
        assert_eq!(replay(64, read_failed), Err(Error::Read("format")));
    }
}
