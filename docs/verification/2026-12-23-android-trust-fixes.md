# Android trust fixes

The Android side of [the iOS trust fixes](2026-12-23-ios-trust-fixes.md). Each of the six reports was checked here too.

| Report | On Android |
|---|---|
| A deleted food keeps its gluten mark on the Coach card | The mark was already gone, but its portions stayed; now neither shows and the row says "Removed" |
| (found on the way) A correction nobody accepted changed a saved food on the card | Real for foods in review; a saved food now keeps its own marks and portions. An estimate never saved keeps them too |
| A bad number in a hidden Goals field blocks Save | Already fixed earlier. One gap closed: without a saved budget the suggested number returns, not a blank |
| "8 of 1½, 7 over" | Real, and in Pip's `dayLeft`; counted from the budget shown now |
| Picks from before the Celiac chip | Not a bug here: the ask-the-kitchen line appears at once. A test now holds that |
| Delete-profile message, "Saved" above a conflict | Already right |

## Evidence

Source `123ba37b`. Emulator `Mivu_Parity` (Pixel 9, Android 17, API 37), Android Studio JBR, synthetic data only.

- Unit: `CoachReceiptPresentationTest`, `GoalEditorValuesTest`, `PortionsTest`: 34 passed. The portions, removed-food,
  unaccepted-correction and suggested-budget tests failed first.
- Emulator: `CoachScreenTest`, `PortionsFlowTest`, `ProgressScreenTest`: 42 passed, 0 failed.
- Seen by hand: a deleted food on the Coach card, Goals with 101 carb portions then grams, and "1 of ½, ½ over" on Today.

## Not verified

A physical phone, a release build, a real ChatGPT account, TalkBack by ear, the largest text size and dark mode.
