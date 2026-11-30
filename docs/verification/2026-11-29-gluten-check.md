# Gluten check

Plan: [2026-11-29-gluten-check.md](../superpowers/plans/2026-11-29-gluten-check.md).
Spec: [2026-11-29-gluten-check-design.md](../superpowers/specs/2026-11-29-gluten-check-design.md).
Branch `feat/gluten-check`, from `main` at `e0ff2c89`.

## What changed

- People with the **Celiac** (new) or **Gluten-free** chip get a saved mark on
  every food Pip logs: **Contains gluten**, **May contain gluten** (Celiac
  only) or **No gluten expected**, each with a one-sentence reason.
- The marks show on the Coach card and the meal screen. Tapping one on the
  meal screen shows the reason, lets the person set the level by hand, or
  opens Coach on that food.
- Diet chips are editable in Settings > Diary preferences and through Pip.
- One table (`FoodWatch.all`) maps a chip to what is checked, so another
  allergy is a new row plus its wording.
- The notes and the OpenAI consent text now name diet and health conditions
  and say the mark is an estimate, not medical advice.

## Evidence

Source `d0e3e2ddc2fc1af62856787b38fb505862685116`. Xcode 27.2 (27B52), iOS 27.0 simulator "Mivu gluten-check 2"
(iPhone 17 Pro), plain `xcodebuild test -testPlan Mivu -only-testing:...
SWIFT_VERSION=6.0` with `TEST_RUNNER_TZ=Asia/Jerusalem`. XcodeBuildMCP was not
offered in this session.

| Run | Result |
| --- | --- |
| FoodChecksTests, CoachManualEngineTests, CoachToolsFixtureTests, CoachReceiptPresentationTests, DiaryPreferencesDraftTests, OnboardingSetupSaveTests, CoachEditParityTests, CoachEngineTests, LanguageTextTests, HebrewSurfaceTextTests | 151 tests in 10 suites passed |
| FoodCheckUITests (light and dark) | 2 of 2 passed |
| `python3 scripts/ci/languages.py check` | passed |

Named tests for the behaviour:

- Old foods, profiles and backups load; checks round-trip:
  `foodSavedBeforeChecksStillDecodes`, `checkRoundTripsAndUncheckedFoodEncodesNoKey`,
  `tellingPipSwitchesTheChipThenFoodsCarryChecks` (archive round trip).
- A bad check never blocks logging: `badCheckNeverBlocksLoggingTheFood`.
- Only a watched profile gets the rules and the `checks` field; the shared
  tool contract is unchanged: `toolsCarryChecksOnlyForAWatchedProfile`,
  `onlyAWatchedProfileGetsFoodCheckRules`, `fixturesMatchCurrentDeclarationsAndFingerprints`.
- Both chips on, the strict one decides: `strictWatchWinsWhenBothChipsAreOn`.
- Chips without onboarding answers: `chipsLiveBesideMissingOnboardingAnswers`,
  `chipsChosenBeforeSetupMoveIntoTheAnswers`.
- Renames drop a mark, amounts and hand marking keep the food as it is:
  `renamingAFoodDropsItsCheckButAnAmountChangeKeepsIt`, `correctingOnlyTheCheckIsAValidEdit`.
- A corrected mark shows on the card: `cardShowsTheMarkAsItIsNowAfterACorrection`.
- Settings draft: `dietChipsAreDraftedSavedAndKeptBesideOtherTags`.
- The journey on screen: `testCeliacChipMarksLoggedFoodsAndExplainsWhy`.

An earlier whole `MivuTests` run on this branch (1698 tests, before the last
fixes) failed only in tests that do not touch this change: the known
time-zone cases on this Mac (CoachStoreTests, DiaryReportTests,
DiaryProjectionMutationTests, CompanionRootIntegrationTests) and
timing-sensitive suites that passed when run alone (CoachTimelineTests,
CoachCameraTests, DiaryDatabaseLockTests, LoopbackCallbackTests, 36 of 36).

Reviews: a design reviewer on light and dark screenshots, a QA pass on the
simulator through the UI-test fixture (no bugs), an independent code review,
and the App Store review skill 1.5.0 (ready with changes; see below).

## Not verified

- A live ChatGPT account. Every run used the UI-test inference fixture, so
  what the real model marks, Pip's gluten sentence, switching a chip by
  telling Pip, and the careful-person rule are covered by prompt tests only.
- The full UI suite, a device, VoiceOver, and the largest text sizes.
- Spanish, Russian and Hebrew wording by a native reader.

## Open for the owner

- App Store review skill, guideline 1.4.1: with the Celiac chip, a typed
  "pizza" is taken as the person's gluten-free version and marked "No gluten
  expected". This is the approved careful-person rule, and it is the highest
  review and safety risk in the feature. It no longer applies to photos.
- The privacy policy on mivuapp.com should name diet and health conditions
  and the gluten marks in the stored-data and OpenAI sections.
