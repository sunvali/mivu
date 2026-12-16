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

## Review round (2026-11-30)

Source `7a14c02a7732937922155209031ab8cc9ff47264`, emulator `Mivu_Parity_2` (Android 17, API 37).

- Unit: `./gradlew :app:testDebugUnitTest`: 421 tests, 1 failed (`CoachToolsTest.declarationsMatchIosGolden`, failing on main, fixed by the Coach contract change). Lint: 0 errors. `ConnectionScreenTest` 19/19.
- Senior QA: pass with issues, none blocking. The focused suites passed (`ChatGPTConnectionTest` 37, `ResponsesClientTest` 15, `ConnectionScreenTest` 19). The not-eligible and permission-missing screens were rendered through Compose tests in light, dark and font scale 2.0, because the debug build cannot force those states; onboarding, Settings, consent, Coach and meal detail were walked through on the emulator while disconnected.
- UX/UI review of those screenshots: ship after fixes. Fixed here: "Check again" is a filled tonal button, Coach shows "Learn more" once, and Settings no longer shows the OpenAI sharing footnote or the by-hand line where they contradict the state. Kept as on iOS: the wording, the "Requires ChatGPT Go or higher." line while plan permission is missing, and the red Disconnect button.
- Code review: no blocking findings. Fixed here: the one-time notice waits until the phone has said whether on-device AI is available (`notEligibleFallsBackToNano`); a stale check no longer clears a newer check's progress; a check that failed on the way does not start the 15-minute wait; the notice can show again after a plan became usable and was refused again. Kept by design (plan Task 3): a second consent that still returns no plan scope marks the plan not eligible.

## Rerun after rebase (2026-12-16)

Rebased on main `e4d037cbc93b3170dc224403bf9f9a82502bd285` (the Coach contract commits it was stacked on
merged as #201); source `1fe424575207c10f23398ae445dd81fb80d88e0b`. macOS arm64, Android Studio JBR,
emulator 37.2.12, AVD `Mivu_API37` (Pixel 8, API 37.0 Google Play arm64).
- `./gradlew :app:testDebugUnitTest`: 449 tests, 0 failed.
- `ConnectionScreenTest` (instrumented): 19 passed, 0 failed, 0 skipped.
- `CoachEngineTest` (instrumented): 26 passed, 0 failed, 0 skipped.
