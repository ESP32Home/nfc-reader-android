# Automatic tag snapshot sync

The phone currently exports an observation snapshot through the document picker. The desktop read the first complete manual export with five UIDs. Keep the existing snapshot format and let the phone update one document selected through the Android picker.

## Decisions

- Use the existing Drive document provider and retain write permission to one newly selected JSON document. The file stays in the user-selected Drive folder. Confirm that the installed provider grants durable writes; document creation alone is insufficient.
- Schedule persistent, network-constrained work through Android JobScheduler after committing each arrival. Store the last successfully written snapshot hash so queued jobs can skip repeated copies.
- Keep audio and assignment downloads outside this packet.

## Exit checks

- The app offers one-time connection and reports queued, saved, and error states.
- The same URI is written after a later scan; repeated jobs with unchanged data do not rewrite it.
- A lost network connection or deferred job leaves the local register intact.
- A Drive-backed file is visible to the desktop workbench, and a subsequent different UID appears without repeating the picker workflow.
