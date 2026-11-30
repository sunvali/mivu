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
- Progress > More has a **Possible gluten** row for people with a chip or
  with marked foods. It counts the days in the range with a food marked
  "Contains gluten" or "May contain gluten" and opens a day-by-day list.
  Pip reads the same list through `get_progress`.
- While a person has never answered for a plainly named food such as pizza,
  Pip marks it "Contains gluten" and its reply invites them to say it was
  gluten-free, which Pip then remembers.

## Evidence

Source `b7d32b2b8662aa52037ac3d772c22ed81e724332` (the branch merged with `main` at `f5e481fb`). Xcode 27.2 (27B52), iOS 27.0 simulator "Mivu gluten-check 2"
(iPhone 17 Pro), plain `xcodebuild test -testPlan Mivu -only-testing:...
SWIFT_VERSION=6.0` with `TEST_RUNNER_TZ=Asia/Jerusalem`. XcodeBuildMCP was not
offered in this session.

| Run | Result |
| --- | --- |
| FoodChecksTests, CoachManualEngineTests, CoachToolsFixtureTests, CoachReceiptPresentationTests, DiaryPreferencesDraftTests, OnboardingSetupSaveTests, CoachEditParityTests, CoachEngineTests, CoachBatchTransactionTests, ProgressStoreTests, ProgressAnalyticsTests, LanguageTextTests, HebrewSurfaceTextTests, CoachRecoveryTests, CoachConnectionTests | 234 tests in 15 suites passed |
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
- Exposure list and its row: `tellingPipSwitchesTheChipThenFoodsCarryChecks`
  (the `get_progress` window), `testCeliacChipMarksLoggedFoodsAndExplainsWhy`.
- The journey on screen: `testCeliacChipMarksLoggedFoodsAndExplainsWhy`
  (chips, card, meal screen, marking by hand, Progress row and list, Tell Pip).

An earlier whole `MivuTests` run on this branch (1698 tests, before the last
fixes) failed only in tests that do not touch this change: the known
time-zone cases on this Mac (CoachStoreTests, DiaryReportTests,
DiaryProjectionMutationTests, CompanionRootIntegrationTests) and
timing-sensitive suites that passed when run alone (CoachTimelineTests,
CoachCameraTests, DiaryDatabaseLockTests, LoopbackCallbackTests, 36 of 36).

Reviews: a design reviewer on light and dark screenshots, a QA pass on the
simulator through the UI-test fixture (no bugs), an independent code review,
and the App Store review skill 1.5.0 (ready with changes; see below). All
four ran before marking by hand's level choices were restyled, before the
learn-first rule, and before the Progress row and Pip's first-times line
were added; those later parts have tests and screenshots but no second
review.

A second code review then covered those later commits (`4893ef6c..d4c2dc69`)
and found nothing blocking. Three fixes followed in `75f7abab`: Pip records
which version of a food the person eats when they answer, so "I'll remember"
holds beyond one meal; the instruction states once that a rule may leave a
food unmarked; and the empty Progress row reads "No marked foods", not "None
yet". Rerun on `75f7abab`: FoodChecksTests, CoachManualEngineTests,
ProgressStoreTests and LanguageTextTests (59 tests in 4 suites passed) and
FoodCheckUITests (2 of 2). Not done from that review: a test of the Progress
query's edge cases (deleted meals, days outside the range, the row limit).

## Not verified

- A live ChatGPT account. Every run used the UI-test inference fixture, so
  what the real model marks, Pip's gluten sentence, switching a chip by
  telling Pip, and the careful-person rule are covered by prompt tests only.
- The full UI suite, a device, VoiceOver, and the largest text sizes.
- Spanish, Russian and Hebrew wording by a native reader.

## Open for the owner

- Settled on 2026-11-29: the App Store review skill flagged assuming a
  Celiac person's typed "pizza" to be gluten-free (guideline 1.4.1). The
  owner chose "learn first" for both chips, and the prompt was changed.
- The privacy policy text is updated in sunvali/mivu-site#11 (merged
  2026-11-30). It still has to be deployed to mivuapp.com.
