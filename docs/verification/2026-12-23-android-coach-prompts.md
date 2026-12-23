# Android quick prompts, reply tip and model memory

Recorded 2026-12-23. Milestone M5 of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md),
matched to iOS 1.12.0 (`84543375`; iOS #153, #184, #187). Synthetic data and scripted replies only.

- Source SHA tested: `@SHA@` (branch `feat/android-coach-prompts`, on `72d9737e`); a docs-only commit follows.
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_LaneA` (emulator-5580, API 37).
- Commands: `./gradlew :app:testDebugUnitTest :app:lintDebug`; `am instrument -e class` per class below.

## Results

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | @UNIT@; includes `QuickPromptsTest`, `PipLineTest`, `ModelChoiceTest`, `ChatGPTConnectionTest` |
| `:app:lintDebug` | @LINT@ |
@TESTS@

@REVIEWS@

Screenshots: [android-coach-prompts](android-coach-prompts/).

## Different from iOS on purpose

- The open Duo's kitchen row is iOS only.
- The default model family iOS reads from its update config is not ported: a new account starts on the first listed model.
- The reply tip and the hidden chips are kept on the phone, as on iOS; signing out forgets neither.

## Blocked (owner)

- A live ChatGPT account: a re-log copied exactly, a model switched in chat, and a real newer model appearing in the list.
- TalkBack by ear, and a physical phone.
