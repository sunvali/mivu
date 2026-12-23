# Android quick prompts, reply tip and model memory

Recorded 2026-12-23. Milestone M5 of the [catch-up plan](../superpowers/plans/2026-12-16-android-ios-1.11-catchup.md),
matched to iOS 1.12.0 (`84543375`; iOS #153, #184, #187). Synthetic data and scripted replies only.

- Source SHA tested: `73ad6cba279e2e53bf4af93aff536a4ed3183881` (branch `feat/android-coach-prompts`, on `72d9737e`), and after
  the rebase on `0648b5a6` as `7226b7f5e79594df8633e29ca546b0c4f43f015d`
  (unit tests and lint ran on `2cbd937c`, which differs only in three emulator test files); a docs-only commit follows.
- Environment: macOS 27.0, Android Studio JBR, Gradle 9.8.2; emulator `Mivu_LaneA` (emulator-5580, API 37).
- Commands: `./gradlew :app:testDebugUnitTest :app:lintDebug`; `am instrument -e class` per class below.

## Results

| Check | Result |
|---|---|
| `:app:testDebugUnitTest` | 591 passed, 0 failed; 613 after the rebase; includes `QuickPromptsTest`, `PipLineTest`, `ModelChoiceTest`, `ChatGPTConnectionTest` |
| `:app:lintDebug` | no errors, on both SHAs |
| `CoachComposerTest`, `CoachScreenTest`, `CoachReplyActionsTest`, `CoachModelMenuTest`, `DiaryQueriesTest` | 36, 26, 15, 4 and 6 passed, 0 failed, on the first SHA |
| `needsRetryBubbleOffersTryAgain` (`CoachComposerTest`) | timed out in two runs on the loaded Mac, `modelNoticeOffersUndoAndLeavesWithTheNextMessage` in one of them. The trace shows the keyboard moving Send after the text is typed, so the touch most likely missed it; the tests now press Send by its action |
| `CoachComposerTest` | 36 of 36, twice under added CPU load, after the rebase |
| `ConnectionScreenTest`, `SupportRowsTest`, `ProfilesScreenTest`, `PipStickerSheetTest`, `OnDeviceSettingsTest`, `CoachModelMenuTest` | 40 passed, 0 failed after the rebase; three tests now scroll to rows the new Settings switch moved down |

- UX review: ship, nothing blocking. Its two fixes are in: a model name no longer breaks across lines in the notice, and
  TalkBack announces the notice. Left: chips are 13 sp, and a chip may show as a sliver at the row's end.
- QA by hand on the emulator without a ChatGPT connection: pass, nothing blocking. Known: at the largest text on its side,
  a disconnected Coach cuts off the bubble's Connect button; collapsing the chips does not bring it back, and whether
  main has the same was not compared. Settings also offers Connect.
- `What to order?` is hidden with Gemini Nano, which cannot suggest options, as iOS hides it with Apple Intelligence.

Screenshots: [android-coach-prompts](android-coach-prompts/).

## Different from iOS on purpose

- The open Duo's kitchen row is iOS only.
- The default model family iOS reads from its update config is not ported: a new account starts on the first listed model.
- The reply tip and the hidden chips are kept on the phone, as on iOS; signing out forgets neither.

## Blocked (owner)

- A live ChatGPT account: a re-log copied exactly, a model switched in chat, and a real newer model appearing in the list.
- TalkBack by ear, and a physical phone.
