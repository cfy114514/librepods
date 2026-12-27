---
opcode: 0x001D
title: Device Information
description: Information about AirPods, such as model, firmware version, and serial number. This can not be requested from the accessory; it is only sent by the accessory to the host upon connection.
---

## Device information

The device information packet is sent by the accessory to the host upon connection. It contains various details about the AirPods, including model number, software version, and serial number.

The client sends [host capabilities](host-capabilities.md) during setup. Reports can include a binary prefix, a repeated service header or extra zero padding. Android treats the name as UTF-8 and locates the model in the following NUL-delimited field. The manufacturer helps distinguish a name such as `A3049` from a model number. The app displays the reported identifier, which cannot establish the markings on the physical hardware.

The data is in this order:
- Name
- Model number
- Manufacturer (always "Apple Inc.")
- Serial number
- Version 1
- Version 2
- Hardware revision (?) (I have `1.0.0`)
- Updater app version (?) (I have `com.apple.accessory.updater.app.71`)
- Serial number (Left Bud)
- Serial number (Right Bud)
- Version 3 (for example, `8454371`)
- A few more bytes, I don't know what they are

## Interpreting the last version field

The last version can arrive as a build name or as a decimal string. For example, [issue 782](https://github.com/librepods-org/librepods/issues/782) reports `9442752` and `9A348` together. The observed 24-bit layout for these decimal values is as follows.

| Bits | Meaning | Example for `9442752` (`0x9015C0`) |
| --- | --- | --- |
| 23–20 | Major version | 9 |
| 19–16 | Branch, starting at A | 0 → A |
| 15–4 | Build number | 348 |
| 3–0 | Optional suffix, starting at a for 1 | 0 → no suffix |

Other examples include `6619472` → `6F21` and `9441861` → `9A292e`. Compare the names with [Apple's firmware notes](https://support.apple.com/106340) and the [9A292e beta announcement](https://developer.apple.com/news/releases/?id=06092026a). This interpretation is inferred from reports. A decoded label alone cannot establish authenticity, availability of an update or compatibility with a particular pair.

Android preserves the reported strings for storage and device matching. It uses the decoded major for version checks, including the initial sensor service and custom EQ. Unrecognized or incomplete values keep their original text. The packed decoder accepts major versions 1 to 15 and build numbers 1 to 999. Version 1 and Version 2 are independent fields and never supply a missing Version 3.

