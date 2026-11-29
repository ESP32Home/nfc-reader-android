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

Open NFC Reader and connect the C3 running the esp32c3_phone profile with a USB data cable. Grant USB access if prompted. Wait for the connected status, then present a Jewel tag. The screen shows its UID and whether it is present or removed. Tap **Assign sound** and choose **Use reader chime** or **Choose audio file**. Remove and present the tag again to play it. The assignment persists across app restarts.

### Test sounds on the phone

The [starter sound folder](samples/NFC-Reader/) contains five original synthesized WAV clips, each 2–3 seconds long. Keep the files together under **Internal storage → Music → NFC-Reader**. After scanning a tag, tap **Assign sound** (or **Change sound**) → **Choose audio file**. In the picker, open the phone's internal storage from the side menu, browse to that folder, and select a clip. Lift and re-tap the tag to hear it. To expand the collection, copy more audio files into the same folder and assign them by scanning their tags. If a file is moved or deleted, use **Change sound** to select its replacement.

## Development

Begin with the [USB audio specification](specification/usb-audio.md) and [first prototype plan](.plans/2026/11/29/usb-audio/plan.md). The [workflow](WORKFLOW.md) describes how to record changes and verification.
