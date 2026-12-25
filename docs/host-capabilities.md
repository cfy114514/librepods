# Host capabilities

The Android client sends source feature capabilities (message `0x004D`) when it opens the AACP control connection. This message describes host support. The accessory decides when to send its [device information](device-info.md) report.

The [Android connection sequence](../android/core/src/main/kotlin/me/kavishdevar/librepods/core/bluetooth/aacp/AACPManager.kt) opens service 4, advertises capabilities, subscribes to notifications and sends the remaining setup messages. Setup steps are spaced by 200 ms. The capabilities payload used by the client is eight bytes, `D7 00 00 00 00 00 00 00`. The client does not assume that the capability bits have the same meaning on every model.

Keep the reader active during startup. A short information report can arrive before the settings screen is open. The app retains valid firmware and serial fields when a second report for the same pair omits them. It ignores reports with a missing or ambiguous model. The local diagnostic trace records message type and length without recording the device name or serials.

## Another opcode

The [opcode table](opcodes.md) also mentions `0x0029`. Its relationship to source feature capabilities is unconfirmed. The current Android handshake uses `0x004D`.
