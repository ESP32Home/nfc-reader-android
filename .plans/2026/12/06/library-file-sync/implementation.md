# Implementation and verification

The Android app preserves its existing SQLite tag register. Named observation snapshots upload through the Media Library API, and a network-constrained job retries unacknowledged snapshots. Playback stages separate library files, verifies their hashes, reuses unchanged content, and commits the active pointer after successful validation. The last verified legacy cache remains available during the upgrade.

The Android Studio bundled JDK and Gradle wrapper 9.6.0 completed `:app:testDebugUnitTest`, `:app:assembleDebug` and `:app:assembleDebugAndroidTest` offline on Windows. The instrumentation APK includes an unchanged-file reuse and failed-transfer fixture. On-device installation, restart, and physical NFC playback are integration checks owned by the deployment agent.
