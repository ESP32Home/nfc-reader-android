# First USB audio prototype

**Status** Open. The app is implemented. The [implementation record](implementation.md) tracks the build, phone launch and pending reader bench checks. [App specification](../../../../../specification/usb-audio.md) · [Setup](../../../../../README.md)

1. Generate the Kotlin Empty Activity in `android/`. Record Studio, Gradle, Android Gradle Plugin, compile/target/min SDK and the build result. Verify the starter screen on the target phone.
2. Implement the stream parser against fixtures. Exercise split and coalesced lines, leading zeros, LF and CRLF, boot text, bad UID, unsupported version, oversized input, and disconnect mid-frame. Verify complete TAG and REMOVED frames produce the corresponding status, including removal as the first event and stale removal after a swap.
3. Add USB permission, CDC-ACM reads and on-screen present/removed status with UID. Verify denial/retry, cold launch with reader attached, unplug/replug and a fresh tap after reconnect. Record the phone, reader revision, descriptors and actual UID.
4. Map one UID to a bundled sound, then persist a selected file for a second UID. Verify hold, swap, removal/re-tap, unknown tag, missing file and app restart.

Choose the SDK floor and serial driver version against the actual handset and template. Keep build evidence separate from bench results. Return measured compatibility and tag-to-playback observations to the device owner.
