# USB tag playback

Implemented foreground prototype. Android acts as USB host for the ESP32-C3 CDC-ACM serial interface. The cross-component plan describes the implemented esp32c3_phone framing, including example bytes, UID formatting and handling damaged or incomplete lines. [Shared protocol](https://github.com/VectorMind/electro-context/blob/HEAD/plans/2026-11/29/nfc-reader-usb-audio/plan.md#proposed-serial-contract)

- Show connection and permission state on launch, attach and detach. Open a reader that was plugged in before launch as well as one attached later. Discard partial serial input when it disconnects.
- Display the complete UID of each valid arrival, including leading zeros. Accept eight, fourteen, or twenty uppercase hexadecimal digits. Preserve the last arrival in the UI when a tag is removed or the USB connection is reopened. A known tag starts its assigned clip from the beginning and replaces active playback. An unknown tag can be assigned a sound and leaves current playback alone.
- List audio files from the app's NFC-Reader external media folder in the assignment menu. Seed it once with the five starter clips and refresh on each open. Also support the reader chime and the system document picker. Retain the assignment and read grant across restarts. Let the user replace an unavailable file.
- A TAG event shows Present and its UID. A REMOVED event shows Removed and its UID when it matches the active tag or when no tag was known. Preserve a newer active UID on a stale removal. Only TAG starts audio. Removal lets the clip finish.

The Samsung SM-A137F reports Android 14, API 34 and USB host support. The app selects the Espressif native Serial/JTAG VID:PID 303A:1001. Observing the attached reader descriptors, reliable bus power and both protocol events on the phone remains a bench check.

See [the tag register specification](tag-register.md) for persistent scan observations and JSON export.
