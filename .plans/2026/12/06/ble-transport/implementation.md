# Android dual transport implementation

**Validation** Partial, JVM tests and APK assembly passed. No Android device was present in ADB for runtime validation.

From `android/`, run `gradlew.bat :app:testDebugUnitTest :app:assembleDebug` with Android Studio's bundled Java. The app builds with compile and target API 37 and min API 34. The APK is `app/build/outputs/apk/debug/app-debug.apk`.

A foreground reader service owns USB, BLE, tag recording and audio. The phone must still be checked in both connection modes on the A13 (SM-A137F, Android 14), including screen lock, failover while holding a tag, and a range disconnect.
