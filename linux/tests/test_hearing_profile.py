"""Synthetic profiles and in-memory ATT replies only."""

from pathlib import Path
import math
import random
import struct
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from hearing_profile import (
    BOOST, CHANNEL_SIZE, GAIN, REDUCTION, TONE, Change, Profile, ProfileChanged,
    UnverifiedWrite, device_address, display_number, exchange, parse_band,
)

ADDRESS = "02:00:00:12:34:56"
READ = b"\x0a\x2a\x00"
WRITE = b"\x12\x2a\x00"
ACK = b"\x13"


def sample():
    left = [13.123, 20, 31, 40, 17, 7, 0, 70, -0.51, 0.125, 0, 0.5]
    right = [27.755, 15, 22, 35, 51, 2, 13, 29, 0.82, 0.7, 1, 0.75]
    return Profile(b"\x02\x02\x60\0" + struct.pack("<25f", *left, *right, 0.653) + b"\x13\x14")


def response(profile):
    return b"\x0b" + profile.raw


class Peer:
    def __init__(self, *replies):
        self.replies = iter(replies)
        self.sent = []
        self.timeouts = []
        self.closed = False

    def __enter__(self):
        return self

    def __exit__(self, *args):
        self.closed = True

    def settimeout(self, timeout):
        self.timeouts.append(timeout)

    def connect(self, destination):
        self.destination = destination

    def send(self, packet):
        self.sent.append(bytes(packet))
        return len(packet)

    def recv(self, limit):
        result = next(self.replies, b"")
        if isinstance(result, BaseException):
            raise result
        return result[:limit]


class ProfileTest(unittest.TestCase):
    def test_display_distinguishes_every_representable_step_in_the_sample(self):
        rng = random.Random(358)
        for _ in range(10_000):
            raw = struct.pack("<f", rng.uniform(-1, 1))
            value, = struct.unpack("<f", raw)
            for multiplier in (1, 100):
                shown = display_number(value, multiplier)
                self.assertEqual(struct.pack("<f", float(shown) / multiplier), raw)

    def test_input_handles_local_decimal_separator_and_incomplete_edits(self):
        self.assertEqual(parse_band(" 12,25 "), 12.25)
        self.assertEqual(parse_band("0"), 0)
        self.assertEqual(parse_band("100.00"), 100)
        for text in ("", " ", "1.", "0,", "NaN", "+3", "-1", "1e1", "101", "1.2,3", "∞"):
            with self.subTest(text=text), self.assertRaises(ValueError):
                parse_band(text)
        self.assertEqual(device_address("02-11-aa-cc-55-dd"), "02:11:AA:CC:55:DD")
        for value in ("", "01:02", ADDRESS + "\n", "00:00:00:00:00:zz"):
            with self.assertRaises(ValueError):
                device_address(value)

    def test_all_24_fields_are_independent_and_opaque_bytes_survive(self):
        for size in (104, 105, 106, 512):
            raw = bytearray(sample().raw[:size].ljust(size, b"\x5a"))
            baseline = Profile(raw)
            for index, current in enumerate(baseline.values):
                with self.subTest(size=size, index=index):
                    self.assertIs(baseline, baseline.edit({index: current}))
                    value = 0.0 if current else 1.0
                    proposed = baseline.edit({index: value})
                    expected = bytearray(raw)
                    expected[2] = 100
                    struct.pack_into("<f", expected, 4 + index * 4, value)
                    self.assertEqual(proposed.raw, bytes(expected))
                    self.assertEqual(Change(baseline, proposed).fields, (index,))
            raw[7] ^= 1
            self.assertNotEqual(baseline.raw, raw)

    def test_never_accept_short_overlong_wrong_type_or_nonfinite_reports(self):
        data = sample().raw
        for offset in range(104):
            with self.assertRaises(ValueError):
                Profile(data[:offset])
        for wrong in (data.ljust(513, b"\0"), bytes(104), b"\x02\x02\x62\0" + data[4:]):
            with self.assertRaises(ValueError):
                Profile(wrong)
        for index in range(25):
            for bad in (math.nan, math.inf, -math.inf):
                frame = bytearray(data)
                struct.pack_into("<f", frame, 4 + 4 * index, bad)
                with self.assertRaises(ValueError):
                    Profile(frame)
        for index, bad in ((GAIN, -1.1), (TONE, 2), (BOOST, 0.25), (CHANNEL_SIZE + REDUCTION, -1)):
            frame = bytearray(data)
            struct.pack_into("<f", frame, 4 + 4 * index, bad)
            with self.assertRaises(ValueError):
                Profile(frame)

    def test_cannot_submit_unknown_fields_unreviewed_bytes_or_out_of_range_values(self):
        original = sample()
        for index, bad in ((-1, 1), (25, 1), (0, 101), (0, -1), (GAIN, -2), (TONE, math.inf),
                           (BOOST, 0.2), (REDUCTION, math.nan), (24, 0)):
            with self.assertRaises(ValueError):
                original.edit({index: bad})
        with self.assertRaises(ValueError):
            Change(original, original)
        proposed = original.edit({TONE: 0.75})
        for offset in (100, 105):
            data = bytearray(proposed.raw)
            data[offset] ^= 1
            with self.assertRaises(ValueError):
                Change(original, Profile(data))


class ExchangeTest(unittest.TestCase):
    def setUp(self):
        self.original = sample()
        self.changed = self.original.edit({TONE: 0.4})
        self.edit = Change(self.original, self.changed)
        self.original_reply = response(self.original)

    def run_with(self, peer, change=None):
        with patch("hearing_profile.socket.socket", return_value=peer):
            try:
                return exchange(ADDRESS, change)
            finally:
                self.assertTrue(peer.closed)

    def test_open_is_a_single_read_with_no_subscription_or_write(self):
        peer = Peer(b"\x1b\x18\0\x01", self.original_reply)
        self.assertEqual(self.run_with(peer), self.original)
        self.assertEqual(peer.sent, [READ])
        self.assertEqual(peer.destination, (ADDRESS, 31))
        self.assertTrue(all(0 < seconds <= 6 for seconds in peer.timeouts))

    def test_fresh_read_exact_ack_and_matching_second_read_are_all_required(self):
        peer = Peer(self.original_reply, b"\x1b\x18\0\x00", ACK, response(self.changed))
        self.assertEqual(self.run_with(peer, self.edit), self.changed)
        self.assertEqual(peer.sent, [READ, WRITE + self.changed.raw, READ])

    def test_concurrent_change_stops_before_write(self):
        for reply in (response(self.changed), b"\x1b\x2a\x00" + self.changed.raw):
            peer = Peer(reply)
            with self.assertRaises(ProfileChanged):
                self.run_with(peer, self.edit)
            self.assertEqual(peer.sent, [READ])

    def test_missing_or_invalid_baseline_never_writes(self):
        for reply in (b"", b"\x01\x0a\x2a\0\x05", ACK, b"\x1b", b"\x0b" + bytes(101),
                      self.original_reply.ljust(600, b"\0"), TimeoutError()):
            peer = Peer(reply)
            with self.assertRaises((OSError, ValueError)):
                self.run_with(peer, self.edit)
            self.assertEqual(peer.sent, [READ])

    def test_read_timeout_cannot_poison_a_later_operation(self):
        first = Peer(TimeoutError(), self.original_reply)
        with self.assertRaises(TimeoutError):
            self.run_with(first)
        new = Peer(response(self.changed))
        self.assertEqual(self.run_with(new), self.changed)
        self.assertEqual(new.sent, [READ])

    def test_never_retry_a_failed_write_or_report_it_as_confirmed(self):
        for replies in ((b"",), (ACK + b"\x01",), (b"\x01\x12\x2a\0\x05",),
                        (TimeoutError(),), (ACK, TimeoutError()), (ACK, self.original_reply),
                        (ACK, b"\x1b\x2a\x00"), (ACK, response(self.changed)[:-1])):
            peer = Peer(self.original_reply, *replies)
            with self.assertRaises(UnverifiedWrite):
                self.run_with(peer, self.edit)
            self.assertEqual(peer.sent.count(WRITE + self.changed.raw), 1)

    def test_unsolicited_frames_and_short_sends_are_bounded(self):
        peer = Peer(*([b"\x1b\x18\0\0"] * 10), self.original_reply)
        with self.assertRaises(OSError):
            self.run_with(peer, self.edit)
        self.assertEqual(peer.sent, [READ])
        peer = Peer(self.original_reply, ACK, response(self.changed))
        peer.send = lambda data: len(data) - 1
        with self.assertRaises(OSError):
            self.run_with(peer, self.edit)
        with patch("hearing_profile.monotonic", side_effect=[0, 7]):
            with self.assertRaises(TimeoutError):
                self.run_with(Peer(self.original_reply), self.edit)


if __name__ == "__main__":
    unittest.main()
