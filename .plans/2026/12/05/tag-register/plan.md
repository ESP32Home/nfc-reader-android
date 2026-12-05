# Persistent tag register

Record every valid reader arrival in a private SQLite database. Show previously scanned tags even when the reader is unplugged, with their current local playback assignment when available. Export a versioned JSON snapshot through Android's document picker so it can be saved into the device's Drive sync folder.

## Milestones

1. Upsert a tag by UID, retain the first and most recent observation, and preserve leading zeros. Show it in the Tags screen and keep existing local playback behavior.
2. Export a full observation snapshot under a stable installation ID. Verify an empty list and an observed tag, including after database reopen. Check that the selected Drive destination can store the snapshot.
3. In a follow-up, connect the exported observations to label and assignment editing in Audio Context and add validated playback package import. Evaluate automatic Drive pairing after the file exchange works.

[Tag register specification](../../../../../specification/tag-register.md)
