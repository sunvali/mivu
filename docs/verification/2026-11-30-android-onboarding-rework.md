# Android onboarding rework (port of iOS #163)

Source tested: `e1d25c6f7b2251080c769196585a2f0edce143d5` (branch `feat/android-onboarding-rework`, based on
`3e792dc4`). Later commits on the branch change only documentation.

Environment: macOS host, Android Studio JBR, emulator-5558 `sdk_gphone64_arm64` (Android 17, API 37, arm64-v8a).
Hosted CI does not build Android; everything below ran locally.

## Commands and results

From `android/` with `JAVA_HOME` set to Android Studio's JBR and `ANDROID_HOME=$HOME/Library/Android/sdk`.

| Command | Result |
| --- | --- |
| `./gradlew :app:testDebugUnitTest` | 408 tests, 1 failure: `CoachToolsTest.declarationsMatchIosGolden`, which already fails on `main` and is not part of this change |
| `./gradlew :app:lintDebug` | 0 errors (54 warnings); a first run found 2 `NonObservableLocale` errors in the setup copy, fixed |
| `ANDROID_SERIAL=emulator-5558 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.yakov103.mivu.ui.onboarding.OnboardingScreenTest` | 28 of 28 passed on the final run. One earlier run at the same source except for the locale lint fix had 1 failure that was not captured; the next run passed without changes |
| same, `...class=com.yakov103.mivu.ui.MeasureRulerTest` | 5 of 5 passed |
| same, `...class=com.yakov103.mivu.ui.progress.EditorsTest` (weight and goal editors now use the ruler) | 10 of 10 passed |
| same, `...class=com.yakov103.mivu.ui.onboarding.OnboardingScreenshotTest` with `shots=<prefix>` and `only=ruler` | screenshots below |

## Named tests

- `OnboardingTargetsTest` (12): the iOS `OnboardingTargetsTests` cases with the same synthetic numbers: activity
  factors and a missing activity staying light, sex floors (1,200 / 1,500 / 1,350), the 1%-a-week cap (1,790 kcal case),
  the pregnancy hold, goal date at the real energy gap, a reply under the floor rejected and the prompt stating
  `minimum_kcal`, plus the earlier estimate, healthy-target and reply cases.
- `DiaryModelsTest.activityRoundTripsAndAbsentActivityStaysAbsent`: `activity` survives an iOS archive round trip and an
  archive without it decodes to null and is written back without the key. The existing `ios-v4-full` re-encode test
  still passes.
- `OnboardingScreenTest` (28): new flow steps, under-18 refusal ("Mivu is for ages 18 and up"), unhealthy target,
  unit conversion, sex cards and Skip, activity and capped pace copy, calorie floor note, pregnancy hold, tuning offer
  and consent, Gemini Nano offered and chosen, connected tuning, floor-rejected reply, fresh request after changed
  answers, retry, save, waking-day goal, Redo prefill, resume after kill and recreation, Later, Back, 48 dp targets at
  font scale 2.0.
- `MeasureRulerTest` (5): value changes by swipe, by `SetProgress` (whole unit), stays inside the range, follows typing
  without rewriting it, works right to left at font scale 2.0.

## Screenshots (emulator-5558, real frames)

`docs/verification/android-onboarding/`: `light-01-hello` to `light-09-targets` (also `08b-diet-pregnancy`),
`dark-02-height`, `dark-03-weight`, `font2-02-height`, `font2-03-weight`. They are captured from the Compose root, so
they exclude the status bar. Dark used `cmd uimode night yes`; font scale 2.0 used `settings put system font_scale 2.0`;
both were reset afterwards.

## Blocked or not covered

- Live ChatGPT tuning and a live Gemini Nano turn: tests use scripted inference and a fake Nano status.
- TalkBack on a device: the ruler's semantics (range info, set progress, increase and decrease actions) are asserted,
  but no screen reader pass was run. Haptic ticks are not asserted; the emulator has no vibrator output to observe.
- Hardware keyboard arrow keys on the ruler: implemented, not exercised by a test.
- Right-to-left is tested on the ruler alone, not on every setup screen.
- One unexplained single failure in an earlier `OnboardingScreenTest` run (see above).
