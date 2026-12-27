"""Read and verify a paired device's hearing profile. No GUI or persistent storage."""

import math
import re
import socket
import struct
from dataclasses import dataclass, field
from time import monotonic
from typing import Mapping, Optional


FREQUENCIES = (250, 500, 1000, 2000, 3000, 4000, 6000, 8000)
# Eight bands followed by four controls per ear. The voice field after both
# channels and any firmware-specific suffix are read-only in this editor.
GAIN, TONE, BOOST, REDUCTION = range(8, 12)
CHANNEL_SIZE = 12
_PSM = 31
_HANDLE = b"\x2a\x00"
_READ = b"\x0a" + _HANDLE
_WRITE = b"\x12" + _HANDLE
_FLOATS = struct.Struct("<25f")
_MAX_VALUE = 512


class ProfileChanged(Exception):
    """A fresh read no longer matches the profile used to prepare the edits."""


class UnverifiedWrite(Exception):
    """The device may have changed. Do not repeat the write automatically."""


def device_address(text: str) -> str:
    address = text.replace("-", ":").upper()
    if not re.fullmatch(r"(?:[0-9A-F]{2}:){5}[0-9A-F]{2}", address):
        raise ValueError("Invalid Bluetooth address")
    return address


def parse_band(text: str) -> float:
    text = text.strip()
    if re.fullmatch(r"[0-9]+(?:[.,][0-9]+)?", text):
        value = float(text.replace(",", "."))
        if 0 <= value <= 100:
            return value
    raise ValueError("Enter a number between 0 and 100 dB HL.")


def display_number(value: float, multiplier: int = 1) -> str:
    """Show enough digits to distinguish any two stored float32 values."""
    for precision in range(1, 10):
        text = format(value * multiplier, f".{precision}g")
        if "e" not in text and struct.unpack("<f", struct.pack("<f", float(text) / multiplier))[0] == value:
            return text
    return format(value * multiplier, ".9g")


def _valid(index: int, value: float) -> bool:
    kind = index % CHANNEL_SIZE
    if kind < GAIN:
        return 0 <= value <= 100
    if kind == BOOST:
        return value in (0, 1)
    if kind == REDUCTION:
        return 0 <= value <= 1
    return -1 <= value <= 1


@dataclass(frozen=True, repr=False)
class Profile:
    raw: bytes
    values: tuple = field(init=False, compare=False)

    def __post_init__(self):
        data = bytes(self.raw)
        if not 104 <= len(data) <= _MAX_VALUE or data[:4] not in (
            b"\x02\x02\x60\x00", b"\x02\x02\x64\x00"
        ):
            raise ValueError("Unsupported hearing profile")
        values = _FLOATS.unpack_from(data, 4)
        if not all(math.isfinite(value) for value in values):
            raise ValueError("Incomplete hearing profile")
        for i, value in enumerate(values[:24]):
            # Preserve existing audiograms outside the editor's input range.
            if i % CHANNEL_SIZE >= GAIN and not _valid(i, value):
                raise ValueError("Unsupported control value")
        object.__setattr__(self, "raw", data)
        object.__setattr__(self, "values", values[:24])

    def edit(self, changes: Mapping[int, float]) -> "Profile":
        """Patch only the fields the user edited, at the device's float precision."""
        data = bytearray(self.raw)
        for index, value in changes.items():
            if not 0 <= index < len(self.values) or not _valid(index, value):
                raise ValueError("Invalid adjustment")
            if self.values[index] != value:
                struct.pack_into("<f", data, 4 + 4 * index, value)
        if data == self.raw:
            return self
        # The write format declares 100 bytes including the original voice word.
        data[2] = 0x64
        return Profile(bytes(data))


@dataclass(frozen=True, repr=False)
class Change:
    original: Profile
    proposed: Profile

    @property
    def fields(self):
        return tuple(i for i, value in enumerate(self.original.values) if value != self.proposed.values[i])

    def __post_init__(self):
        # A worker may only write the exact change presented for review. In
        # particular, no other bytes can hitch a ride on a valid profile edit.
        patch = {i: self.proposed.values[i] for i in self.fields}
        if not patch or self.original.edit(patch) != self.proposed:
            raise ValueError("Invalid profile change")


def _request(link, deadline: float, packet: bytes) -> bytes:
    def arm():
        remaining = deadline - monotonic()
        if remaining <= 0:
            raise TimeoutError("Profile request timed out")
        link.settimeout(remaining)

    arm()
    if link.send(packet) != len(packet):
        raise OSError("Incomplete request")
    for _ in range(8):
        arm()
        # Reserve one extra byte to detect an oversized sequenced packet.
        reply = link.recv(_MAX_VALUE + 4)
        if not reply:
            raise OSError("Connection closed")
        if reply[0] == 0x1B and 3 <= len(reply) <= _MAX_VALUE + 3:
            # Notifications are not replies. A change while loading or
            # verifying the profile must be resolved by a fresh read.
            if reply[1:3] == _HANDLE:
                raise ProfileChanged()
            continue
        if packet == _READ and reply[0] == 0x0B:
            return reply[1:]
        if packet.startswith(_WRITE) and reply == b"\x13":
            return b""
        raise OSError("Unexpected reply")
    raise OSError("No matching reply")


def exchange(address: str, change: Optional[Change] = None) -> Profile:
    """Use one short-lived sequenced channel. Never retry an uncertain write."""
    peer = device_address(address)
    with socket.socket(socket.AF_BLUETOOTH, socket.SOCK_SEQPACKET, socket.BTPROTO_L2CAP) as link:
        link.settimeout(4.0)
        link.connect((peer, _PSM))
        deadline = monotonic() + 6.0
        current = Profile(_request(link, deadline, _READ))
        if change is None:
            return current
        if change.original != current:
            raise ProfileChanged()
        try:
            _request(link, deadline, _WRITE + change.proposed.raw)
            saved = Profile(_request(link, deadline, _READ))
            if saved != change.proposed:
                raise UnverifiedWrite()
            return saved
        except (OSError, ValueError, ProfileChanged) as error:
            raise UnverifiedWrite() from error
