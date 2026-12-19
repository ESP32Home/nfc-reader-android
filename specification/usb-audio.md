# NFC reader tag playback

Android supports the ESP32-C3 over native USB CDC-ACM and Bluetooth LE. The [USB protocol](https://github.com/VectorMind/electro-context/blob/HEAD/plans/2026-11/29/nfc-reader-usb-audio/plan.md#proposed-serial-contract) describes the serial frames. The dual-transport firmware environment is `esp32c3_ble`.

- With the app open, tap **Enable Bluetooth** and grant Nearby devices access to discover the Manta service. This version assumes one nearby Manta. USB takes priority while open, with Bluetooth connected in standby.
- A connected-device foreground service owns the reader, tag register writes and playback. It stays active when the activity stops. Use **Stop reader** to end that session.
- The app reads current BLE presence after enabling indications and when switching from an open USB connection to BLE. Keep a held tag from triggering twice during handoff. BLE does not replay an offline tap that completed before the phone reconnected.

- Show connection and permission state on launch, attach and detach. Open a reader that was plugged in before launch as well as one attached later. Discard partial serial input when it disconnects.
- Display the complete UID of each valid arrival, including leading zeros. Accept eight, fourteen, or twenty uppercase hexadecimal digits. Preserve the last arrival in the UI when a tag is removed or the USB connection is reopened. A known tag starts its assigned clip from the beginning and replaces active playback. An unknown tag can be assigned a sound and leaves current playback alone.
- Play from the last verified Media Library revision. The user configures a server URL and a short phone name. Sync checks on foreground entry and every 15 seconds while the app is open. It downloads the individual files listed in the manifest and checks their sizes and hashes before activation. Preserve the previous complete revision during interrupted or invalid transfers. An unassigned tag has no clip.
- Retain the previous verified cache through application upgrades until a complete file-based revision is available. The file-based mirror uses persistent private storage and keeps each file's library path. It excludes media and phone settings from Android backup and device transfer.
- Show the active SHA-256 prefix, UTC publication time and last check. Details contain the full revision, tag metadata and per-clip file hashes.
- A TAG event shows Present and its UID. A REMOVED event shows Removed and its UID when it matches the active tag or when no tag was known. Preserve a newer active UID on a stale removal. Only TAG starts audio. Removal lets the clip finish.

The Samsung SM-A137F reports Android 14, API 34 and USB host support. The app selects the Espressif native Serial/JTAG VID:PID 303A:1001. Observing the attached reader descriptors, reliable bus power and both protocol events on the phone remains a bench check.

See [the tag register specification](tag-register.md) for persistent scan observations and JSON export.
