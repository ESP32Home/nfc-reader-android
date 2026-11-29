# Specification-driven development

1. Describe the observable app behavior in `specification/`. Mark proposals and hardware assumptions explicitly. Reference the shared interface when a change affects the reader.
2. For a substantial change, create `.plans/YYYY/MM/DD/<topic>/plan.md`. Link the spec, name the scope and open decisions, and give each milestone an observable exit check.
3. Implement in `android/app/src/main/`. Put pure Kotlin checks in `android/app/src/test/` and Android instrumentation checks in `android/app/src/androidTest/`. Use the Gradle wrapper generated in `android/`.
4. Record changes and actual verification in the packet's `implementation.md`. From `android/`, run `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`. Record versions and results. Track real-phone checks separately with model, API, reader firmware and outcome.
5. Update the spec as decisions settle. Close the packet when its exit checks pass and return cross-component findings to the Electro USB audio plan.
