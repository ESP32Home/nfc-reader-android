# NFC Reader for Android

A native Android companion for the ESP32Home NFC reader. A tap on the external reader selects a sound on the phone. The app reads tag arrival and removal events over USB and stores a sound assignment for each scanned UID.

## Start on Windows

1. Install stable Android Studio. In SDK Manager select Android SDK Platform-Tools for `adb`. For building, install the one SDK Platform matching the project's `compileSdk` and the Build-Tools requested by Gradle. A physical phone supplies the runtime. Omit emulator system images, the NDK and CMake for this Kotlin app. [Studio installer](https://developer.android.com/studio/install) · [SDK tools](https://developer.android.com/tools)
2. When the phone is available, enable Developer options and USB debugging, connect it to the PC with a data cable, unlock it and accept the debugging prompt. From PowerShell, run the commands below. If the SDK lives elsewhere, substitute the SDK location shown in Android Studio.
3. In Android Studio choose **Open** and select the checkout’s `android` directory, which contains the Gradle wrapper and app module. Let Gradle sync, select the connected phone, and click **Run**. This project uses minimum API 34 and compile/target API 37. The Samsung SM-A137F runs Android 14 (API 34) and reports USB host support.

~~~powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
& $adb shell getprop ro.product.model
& $adb shell getprop ro.build.version.sdk
& $adb shell pm list features | Select-String android.hardware.usb.host
~~~

For reader testing, the phone hosts and powers the reader over USB. On Android 11 or newer, pair Studio over Wi-Fi to keep debugging while the reader occupies the port. Otherwise deploy over USB first, then swap the cable. Verify host support by opening the actual reader and receiving a tag. [Wireless debugging](https://developer.android.com/tools/adb) · [USB host](https://developer.android.com/develop/connectivity/usb/host)

## Scan and assign a sound

Open NFC Reader and connect the C3 running the esp32c3_phone profile with a USB data cable. Grant USB access if prompted. Wait for the connected status, then present a Jewel tag. The screen shows its UID and whether it is present or removed. Tap **Assign sound** or **Change sound** and select a clip directly. Remove and re-tap the tag to play it. Assignments persist across app restarts.

### Sound folder

The first time the assignment menu opens, the app copies the five [starter sounds](samples/NFC-Reader/) into **Internal storage / Android / media / io.github.esp32home.nfcreader / NFC-Reader**. Drop more audio files directly into this folder using USB file transfer or a file manager. Reopen the menu to see the updated list. To use a file elsewhere, including the original copies in **Music / NFC-Reader**, tap **Choose audio file…**. Keep assigned files in place or reassign the tag after moving them.

### Scanned tags

Tap **Tags** to view all recorded UIDs and their current local sound assignments. Tap **Export tag list** and choose a destination in the system file picker. If the Google Drive provider is available in the picker, choose `audio-sounds-app/sync/manta/` or create the folders there. The filename identifies this installation. The export can also be saved locally and uploaded through the Drive app. To automate future exports, tap **Connect Drive file** from the Tags dialog, choose the Drive destination, and save the proposed filename once. The app updates that file after new scans. Refresh the workbench after Drive has synced it to the PC.

## Development

Begin with the [USB audio specification](specification/usb-audio.md) and [first prototype plan](.plans/2026/11/29/usb-audio/plan.md). The [workflow](WORKFLOW.md) describes how to record changes and verification.
