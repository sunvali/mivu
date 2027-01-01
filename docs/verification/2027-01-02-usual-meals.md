# Usual meals

Rules: [Usual meals](../development/coach-chat-behavior.md#usual-meals).

## Source and environment

- **Source:** `8938f7d769e1b9944fdec379511fe044cb864f36`, on `main` at `38b84ad6`. The commits after it change only docs.
- **Simulators:** iPhone 17 Pro, iOS 27.0 (`C98F70C0`), and iPhone Duo, iOS 27.1 (`4F952A71`). Synthetic diary only:
  `--usual-meals-fixture` seeds three weeks, `--usual-meals-clock` pins the time of day.

## Checks

| Check | Result |
| --- | --- |
| 19 related unit suites on the Duo (`TZ=Asia/Jerusalem`) | 324 tests, 0 failed |
| `SmokeUITests`, `testRelogChipCopiesYesterdaysLunch`, `testQuickPromptFillDoesNotSendAndTrailingSlotSwapsMicForSend` on the iPhone | 3 tests, 0 failed |
| `scripts/ci/languages.py check` | passed |

By hand, on the iPhone and the closed Duo unless noted:

| Step | Result |
| --- | --- |
| 6:20, 6:40, 10:50, 11:20, 14:30, 19:30 | No offer, breakfast, breakfast, none, none, dinner (iPhone) |
| Tap the card | One meal, 410 kcal, Undo in the same place, finished exchange with a receipt in Coach |
| Undo from the toast, and from the Coach receipt | Meal gone, offer back |
| Two taps 0.15, 0.4 and 0.7 s apart on Log | One meal, still logged (iPhone) |
| Tap the Coach chip | One meal with receipt and Undo (iPhone; the closed Duo hides the chip row behind the morning check-in, as before) |
| Hide for today, then reopen | Still hidden (iPhone) |
| Pip's observations off | No card (iPhone) |
| Duo open, upright and sideways | Card above the capture buttons; logs (sideways) |
| Hebrew, Russian, Spanish, dark, largest text | Read on screenshots |

## Reviews

- **UX/UI:** fix first. "Hide for today" could outlast the day or hide another meal; fixed and tested. Also taken: a mark on
  the Coach chip that it logs at once, two lines of foods, "Tap Log" for Voice Control, and the card scrolls with the day at
  accessibility text sizes. The quiet Log button was confirmed as the right weight beside Snap It.
- **Senior QA:** pass, two minor bugs, both fixed: the second half of a slow double tap pressed Undo, and an outdated toast
  could come back after an undo in Coach.

## Not checked

- Asking ChatGPT for "my usual breakfast": no live account. The note it receives is unit tested.
- VoiceOver and Voice Control by ear, airplane mode (the tap makes no request), and a physical phone.
