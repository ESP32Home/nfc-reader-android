# Implementation and checks

The debug build uses Android's SQLiteOpenHelper for a private scan register. The existing sound assignment and playback store is used when rendering the register. Android's system document picker provides the destination for each JSON snapshot.

- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest` passed using the Android Studio JBR.
- The debug update installed on the Samsung SM-A137F. The instrumented database test passed on that phone after inserting repeated arrivals, reopening SQLite, and validating the observation snapshot. The app launched after the test.
- A physical tag scan and save through the phone's Drive picker are still pending. The ZIP playback importer is outside this increment.
