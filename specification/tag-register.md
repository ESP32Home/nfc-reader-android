# Tag register

On each valid reader arrival, upsert the UID in private SQLite storage. Preserve uppercase hexadecimal digits and leading zeros. Jewel UIDs use eight digits. Type A UIDs use eight, fourteen, or twenty digits. Retain the earliest and most recent observed timestamps. Removal events do not create or update entries. The register persists independently of the USB connection and existing playback assignments.

The scan screen shows the last observed UID, known tags saved in SQLite, total arrivals in the current app session, and unique UIDs in the session. The Tags screen lists scanned UIDs, current local sound labels, and when tags were last seen. The optional manual export saves a diagnostic JSON snapshot using Android's document picker.

## Observation snapshot v1

A snapshot has `schema_version: 1`, the configured short `phone` name, and a `tags` array. Each tag contains `uid`, `first_seen_at`, and `last_seen_at`. Times are ISO 8601 UTC strings. An empty register exports an empty array. The server produces the stable `seen-<phone>.json` library export. Labels and playback assignments are separate from observations.

## Automatic server sync

Use **Set up sync** to enter a Media Library URL and phone name. A network-constrained Android job uploads the latest snapshot to that server after local scans and retries failures. Repeated jobs skip a snapshot already acknowledged by that server. Receipt of HTTP 2xx advances the acknowledgement for the exact submitted snapshot. The server merges scan timestamps and writes its canonical named export. The last-saved time records successful acknowledgement.

The local register and manual export remain available when the server is unreachable.
