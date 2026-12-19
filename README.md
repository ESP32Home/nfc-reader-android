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

## Scan and play a Media Library sound

Open NFC Reader and connect the Manta over USB, or enable Bluetooth in the app on the `esp32c3_ble` firmware. Assign clips in the Audio Context workbench. In NFC Reader tap **Set up sync** and enter the Media Library base URL and a short phone name such as `a13`. The current LAN deployment uses `http://10.0.0.91:4322`. HTTPS and private IPv4 HTTP are supported. Compare the displayed revision and UTC publication time to the workbench's Tags page.

Sync checks while the screen is open and the reader uses the last fully checked revision for offline playback. Lift and re-tap a tag to start its assigned clip.

### Scanned tags

Tap **Tags** to view recorded UIDs and their current sound assignments. The phone writes scans to its local register and uploads a snapshot for its configured phone name through the Media Library server. While offline, scans remain in the register for the next upload. The optional **Export tag list** action saves a separate diagnostic snapshot through the system picker.

## Development

Begin with the [USB audio specification](specification/usb-audio.md) and [first prototype plan](.plans/2026/11/29/usb-audio/plan.md). The [workflow](WORKFLOW.md) describes how to record changes and verification.
