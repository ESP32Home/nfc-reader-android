# Tag status and UID compatibility

The active reader supports 4-, 7- and 10-byte UIDs. The app discarded event frames whose UIDs were longer than four bytes. Accept the active reader's frame lengths in the stream parser and preserve the complete UID across status, playback and observation storage.

Show the last arrived UID and three counters for saved UIDs, session arrivals including re-taps, and unique UIDs in the session. Preserve session values when Android recreates the activity and when its USB port reconnects. A new task starts a new session. Removal changes presence and leaves the arrival counters and last arrival intact.

## Exit checks

- Parser tests pass for each supported arrival and removal UID length and reject unsupported lengths.
- A phone UI test shows an entire long UID and the counters after removal.
- On the bench, compare the OLED and phone using one Jewel tag and one Type A sticker. Check the counters after removing and re-tapping the sticker, and verify both full UIDs in a new export.
