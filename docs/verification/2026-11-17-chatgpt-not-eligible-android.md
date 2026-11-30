# ChatGPT plan not eligible, Android verification

- Spec: `docs/superpowers/specs/2026-11-17-chatgpt-free-tier-design.md`
- Plan: `docs/superpowers/plans/2026-11-17-chatgpt-free-tier-android.md` (issue #151)
- Also ports iOS #193 (`413b2ad9`): the Go minimum before connecting and the explanation after a sign-in without plan permission.
- Tested source: `473287ff9acbde72c0415181ddce3e230a2d5660` (later commits on the branch only change docs)
- Environment: macOS, Android Studio JBR, Gradle 9.8.2; instrumented tests on emulator `emulator-5558` (AVD `Mivu_Parity_2`, Android 17, API 37, arm64). Synthetic hosts and accounts only.

## Commands

```
cd android
./gradlew :app:testDebugUnitTest :app:lintDebug --continue
ANDROID_SERIAL=emulator-5558 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=<fully.qualified.TestClass>
```

## Results

| Run | Result |
| --- | --- |
| `:app:testDebugUnitTest` (full) | 421 tests, 1 failed: `CoachToolsTest.declarationsMatchIosGolden`, already failing on main and fixed on another branch |
| `ResponsesClientTest` | 15 passed (3 new: `notEligibleForbiddenIsClassified`, `plainForbiddenStaysForbidden`, `notEligibleStreamErrorIsClassified`) |
| `ChatGPTConnectionTest` | 37 passed (18 new, listed below) |
| `:app:lintDebug` | 0 errors, 57 warnings |
| `ui.settings.ConnectionScreenTest` | 19 passed (7 new, 12 existing) |
| `coach.CoachEngineTest` | 18 of 19 passed, incl. new `notEligibleTurnWaitsForConnection`; `textOnlyMealLogsAndCompletes` fails because its expected prompt prefix depends on the wall-clock hour (the run was at 10:07 New York time); not touched by this change |
| `ui.coach.CoachComposerTest` | 26 of 27 passed; `failedRetakeKeepsOldPhoto` (photo retake file handling) fails, not touched by this change and not re-run on main |
| `ui.meal.MealDetailScreenTest` 14, `ui.today.PlanWelcomeTest` 2, `ui.onboarding.OnboardingScreenTest` 22, `ui.coach.CoachScreenTest` 22 | all passed |

New `ChatGPTConnectionTest` tests: `notEligibleMarksStateNotPermission`, `notEligibleSurvivesRestore`, `notEligibleFallsBackToNano`, `noticeIsShownUntilAcknowledgedAndSurvivesRestore`, `paidSignInSendsOneEligibilityCheck`, `freeSignInIsMarkedNotEligible`, `transientEligibilityFailureLocksNothing`, `recheckSuccessRestoresChatGPT`, `recheckDoesNotRefetchTheCatalog`, `revokedTokenDuringRecheckIsRevoked`, `recheckFinishingAfterDisconnectChangesNothing`, `secondConsentWithoutScopeIsNotEligible`, `signInWithoutPlanPermissionExplainsWhyAnalysisIsUnavailable`, `disconnectClearsNotEligibleKeys`, `restoreRechecksNotEligibleAccount`, `startRecheckIsThrottled`, `connectedAccountIsNotRecheckedOnOpen`, plus the existing sign-in tests unchanged.

New `ConnectionScreenTest` tests: `notEligibleShowsExplanationAndCheckAgain`, `notEligibleWithoutScopeChecksAgainBySigningIn`, `notEligibleOnDeviceNote`, `notEligibleDialogShowsOnce`, `planRequirementShownBeforeConnecting`, `signedInWithoutPlanPermissionExplainsWhy`, `connectedHidesThePlanRequirement`.

## Not verified

- Live Free-account check: blocked, owner-only. Every result above uses synthetic servers and states.
- `MainActivity.onStart` re-check wiring is read from source; the throttle and the not-eligible-only guard are covered at the `ChatGPTConnection` level.
- No screenshot review or on-device walk-through of the new Settings, Coach and dialog surfaces yet.
