# USB tag audio implementation

The foreground app implements CDC-ACM attach, permission, reconnect, TAG and REMOVED status, per-UID sound assignment and playback. Users can assign a bundled chime or a document-picker audio URI. A matching removal updates the screen while playback continues. USB sessions have independent bounded line parsers.

## Verification on 2026-11-29

- Windows, Android Studio Rabbit 2 2026.2.2 Patch 3, Gradle wrapper 9.6.0, Android Gradle Plugin 9.5.3, compile/target SDK 37, minimum SDK 34, usb-serial-for-android 3.12.0.
- From `android/`, `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:installDebug` succeeded. All four protocol and presence tests and the generated example unit test passed.
- The debug APK installed and cold-launched on the Samsung SM-A137F running Android 14 (API 34). The observed screen showed NFC Reader, Connect the reader with a USB data cable, Reconnect and Waiting for a tag.
- The phone was connected to the development PC for this run. USB permission, physical reattachment, actual tag events, audible playback and durable picked-file access on this handset await the reader bench session. Use the phone-profile firmware and the scan/assign steps in the README. Record the actual firmware revision and USB descriptors with the result.

The owner subsequently confirmed tag detection, removal and sound assignment on the phone. Five starter WAV files were copied into Music/NFC-Reader and verified against the repository copies by SHA-256.
