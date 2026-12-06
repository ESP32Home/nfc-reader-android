# Dual reader transport

Move USB and BLE ownership, scan recording and playback to a connected-device foreground service. The UI shows the active transport and exposes start/reconnect, stop and Bluetooth permission. Prefer USB with BLE on standby. Reconcile BLE presence on reconnect and prevent duplicate playback for a held UID in the handoff.

Verify unit tests and debug assembly, then check USB and BLE scans on the A13 with the screen locked, while switching apps, and after cable detach and Bluetooth range recovery.
