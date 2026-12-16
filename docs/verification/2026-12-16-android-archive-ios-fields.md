# Android keeps iOS-only diary fields

Milestone M1 of the Android catch-up plan (2026-12-16). Before this change, an iOS diary restored on Android and exported again lost the fields Android does not show yet. `SwiftJson` ignores unknown keys, and the Android models did not have them.

| Field | Where | iOS feature | Android type |
|---|---|---|---|
| `checks` | food (`FoodItem`) | gluten marks (#199) | opaque `JsonElement` until M6 |
| `groups` | food | portions (#202) | `List<String>` |
| `plan` | goal (`GoalRecord`) | portions (#202) | opaque `JsonElement` until M7 |
| `picks` | Coach turn | Pip's picks (#204) | opaque `JsonElement` until M8 |
| `timeZoneID` | meal (`DiaryMeal`) | time zone travel (#149) | `String` |
| `looseDietTags` | profile | diet chips without setup answers | `List<String>` |

The change also brings these into line with iOS:
- **Import bounds.** At most 8 checks and 8 groups on a food, each group 1–40 characters. A picks card holds 2–4 options in at most 4096 bytes. A plan must be an object. Loose chips follow the diet-chip rules.
- **Renaming a food drops its checks** (iOS `FoodItem.droppingChecks`). This is done once in `diaryCorrectedItem`, so manual edits and Coach `edit_item` both follow it. Groups are kept.
- **Fingerprint.** The Coach write fingerprint leaves `checks` and `groups` out, as iOS `CoachWriteFingerprint` does.
- **Setup.** Android setup now fills its chips from `about` or the loose chips, and clears the loose chips when it saves `about`. It also keeps today's portion plan when it rewrites today's goal (iOS `OnboardingView`).

## Source and environment
- **Source:** `54de2aef773030d3702aa15a998b781dbc6da2b4` on branch `fix/android-archive-ios-fields` (base `90d597d7`). The commit after it adds only this record.
- **Android:** emulator `Mivu_API37` (Pixel 8 profile, Android 17, API 37, arm64-v8a), system animations on. Gradle with Android Studio's JBR.
- **iOS:** simulator "iPhone 17 Pro", iOS 27.0 (`09189629-5246-4027-A96C-91518185D1BB`), with `xcodebuild` and test plan `Mivu`.

## Golden archives
- **Synthetic diary.** `ios/MivuTests/ArchiveFixtureTests.swift` now adds these to the synthetic diary:
  - two food checks, one of them confirmed with level `none`
  - portion groups, including an empty "free" list
  - a meal time zone (`Europe/London`) and a portions plan
  - two picks, one carrying its own checks and groups
  - an Apple Health workout
- **Regeneration.** `ios-v1.json` to `ios-v4-full.json` were regenerated with `TEST_RUNNER_MIVU_WRITE_FIXTURES=1`, filtered to `-only-testing:'MivuTests/ArchiveFixtureTests/fixturesMatchSyntheticSnapshot()'`: 1/1 passed.
- **Android's copy.** `android-v4-full.json` was rewritten by `ArchiveRoundTripTest.writeAndroidFixture`, run with `am instrument … -e writeFixtures true` on the installed app (see `fixtures/archive/README.md`). `connectedDebugAndroidTest` uninstalls the app and its file, so the old one-step note did not work.
- **iOS reads Android's export back.** iOS `ArchiveFixtureTests`: 2/2 passed. `androidFixtureDecodesToSyntheticSnapshot` decodes Android's export to exactly the synthetic diary, so the full iOS → Android → iOS trip is lossless.

## Android checks
- **Unit tests** (`./gradlew :app:testDebugUnitTest`): 491 tests, 0 failed. New tests:
  - `DiaryArchiveTest.iosOnlyFieldsSurviveReexport`: before the model change it failed on the dropped fields.
  - `DiaryArchiveTest.editedFoodDropsStaleCheck` and `CoachToolsTest.checksAndGroupsNeverChangeTheCommandFingerprint`: both fail with their fixes taken out (checked).
  - `DiaryArchiveTest.oversizedIosOnlyFieldsAreInvalid`.
- **Lint** (`./gradlew :app:lintDebug`): 0 errors.
- **Instrumented tests**, one class per run:
  - `diary.ArchiveRoundTripTest`: 12/12. `androidExportStillMatchesFixture` imports the iOS archive into the database and exports it byte-equal to `android-v4-full.json`, so storage keeps the fields too.
  - `diary.DiaryDatabaseTest`: 23/23.
  - `release.ReleaseSmokeTest`: 6/6.
  - `ui.onboarding.OnboardingScreenTest`: 29/30. `saveWritesProfileWeightAndTodaysGoal` timed out waiting for the save, then passed alone (1/1). This is the intermittent onboarding timeout recorded in M0.
  - New: `OnboardingScreenTest.setupKeepsAnImportedPlanAndLooseDietChips`. Before the fix it failed with `expected:<[Celiac]> but was:<[]>`; it now passes.
- **Not run:** the full instrumented suite and a physical phone. No screen changed, so there are no UX or QA screenshots.

## Review
- **Ponytail review** of the first draft found three issues, all fixed here:
  - setup rebuilt today's goal without its plan
  - setup ignored the loose chips and left them stale
  - the new bounds had no rejection test

## Not covered
- **Duo simulator.** The iOS change is a test file plus regenerated fixtures, so the app itself did not change, and the app was not launched on the Duo simulator.
- **Opaque fields go stale on Android.** Android does not interpret `checks`, `plan` or `picks`. An Android edit that changes a food's amount keeps its checks, as iOS does. Portions that iOS computes from groups are recomputed on iOS from the stored grams.
