# File-by-file Media Library sync

Follow the Electro library file migration and the [Android playback specification](../../../../../specification/usb-audio.md). Use one configurable Media Library server and phone name for observation upload and playback downloads. Preserve the existing tag register and last verified playback during an in-place app upgrade.

- Persist local scans before scheduling upload. Retry an unacknowledged snapshot when connectivity returns.
- Stage a manifest's exact files, verify size and hash, then switch the active revision. An interrupted or inconsistent transfer leaves the prior revision available.
- Verify with the Gradle wrapper, then check in-place install and offline playback on the A13 with the integration owner.
