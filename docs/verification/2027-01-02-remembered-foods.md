# Remembered foods

Rules: [Remembered foods](../development/coach-chat-behavior.md#remembered-foods).

## Source and environment

- **Source:** `8fe1be87201cd880cf5a92ce4354dd09485ca87c`, on `main` at `16385971`. The commits after it change only docs.
- **Simulators:** iPhone 17 Pro, iOS 27.0 (`C98F70C0`), and iPhone Duo, iOS 27.1 (`4F952A71`). Synthetic diary only.
  `--coach-inference-fixture` answers in place of ChatGPT; the on-device path ran with the real Apple model on the iPhone.

## Checks

| Check | Result |
| --- | --- |
| 30 related unit suites on the Duo (`TZ=Asia/Jerusalem`), before the last rebase, which changed no iOS file | 472 tests, 0 failed |
| `RememberedFoodUITests` on the iPhone | 1 test, 0 failed |
| `RememberedFoodUITests` on the closed Duo | 1 test, 0 failed |
| `scripts/ci/smoke.py` on the iPhone | passed on the second run; on the first the simulator started the app without the test arguments |
| `scripts/ci/languages.py check` | passed |

The unit suites cover food matching in four languages on both sides, units, stated numbers, both Coach paths, edit, undo,
opening a diary and archives without the list, and export, import, backup and profile deletion with it.

By hand, with the iPhone's own model:

| Step | Result |
| --- | --- |
| "Remember bread is 80 kcal per slice", then two slices | 160 kcal, "Your value: 80 kcal per slice" |
| "this bread was 120" | 120 kcal, no "Your value" |
| 3% milk with a value per 100 ml, "at 1 pm" in the message | The value, by volume |
| Plain "milk" after that | Its own estimate |
| "What did I eat yesterday? I can't remember" | Not taken for the list of remembered foods |
| Forget bread, log it again | Back to an estimate |

By hand, with the fixture:

| Step | Result |
| --- | --- |
| Correct, Remember, log again; add, change and delete in Settings; log again (open Duo) | 270, then 240 with no "Your value" after the delete |
| Food editor: type calories, turn on "Remember for next time", save, log again (iPhone) | 270 with "Your value: 90 kcal per slice" |
| English, Hebrew, Russian, Spanish, dark, largest text; Duo closed and open | Read on screenshots |

## A freeze found on the way

Coach could stop responding when a card above the saved reading position became shorter than the part already scrolled past.
The timeline then scrolled back to a place that did not exist, without end. It was there before this change, and the offer that
disappears from older cards made it likelier. `CoachChatLayoutTests/aRowShorterThanItsSavedPlaceStaysInView` failed before
the fix and passes after it.

## Reviews

- **UX/UI:** ship after fixes. Taken: the editor's footer no longer says "this meal only" with the switch on, button colour, a
  haptic and a spoken confirmation, food pictures and alignment at the largest text, Russian and Hebrew wording.
  Left: the keyboard's Done button covers the editor switch until the keyboard closes.
- **Senior QA:** ship after fixes, all taken: calories stated in the message could be lost, a time or percentage could switch
  the value off, "3% milk" and "1% milk" were one food, and ordinary requests with "remember" or "forget" were taken as commands.

## Known limits

- "2 slices of bread, this bread was 240 kcal" logs 480 kcal on the iPhone's own model, which reads the number per slice.
- `CoachHistoryUITests/testHistorySendKeepsViewportAndUsesCurrentDay` (iPhone) and
  `CoachUITests/testThinkingFollowsLatestThenReplyPreservesHistoryAndJumpResumesFollowing` (closed Duo) fail the same way on
  `main` built without this change.
- `RememberedFoodUITests` cannot run on the open Duo: synthesized drags do not reach the app there. That screen was walked by hand.

## Not checked

- ChatGPT itself: no live account. What it receives and how its calls are applied is unit tested.
- VoiceOver by ear, and a physical phone.
