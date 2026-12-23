# Android gluten check

Port of iOS #199. Product source `2c5b3e75ece923227a384d010a61e067b037aeb3` (on `main` at `2b5d7859`; the
runs below at earlier commits are the same change before the rebase), emulator `Mivu_LaneB` (Pixel 8, API 37), debug build,
synthetic data only.

## What works

- With the Celiac or Gluten-free chip on, Pip gets the iOS food check rules and `checks` on `log_food`, `append_food` and `edit_item`.
  Without a chip the request carries neither. `diet_on` / `diet_off` switch chips through Pip.
- Marks on the Coach card and the meal screen; the reason sheet with "Mark it yourself" and "Not right? Tell Pip". A Coach card with marks
  always lists its foods, so a mark is never behind the disclosure.
- Renaming a food drops its marks unless fresh ones came with the rename; an amount change keeps them.
- Progress › More › Possible gluten, day by day. Its value stacks under the title at large text, so "No marked foods" is never cut.
- Settings › Diary preferences: the chips and the dietary notes. A setting changed elsewhere keeps the draft and says so.
- The OpenAI consent text names the diet and health conditions, as on iOS.

## Tests

- Unit, at the product source: `./gradlew :app:testDebugUnitTest`: 546 tests, 0 failed (14 in `FoodChecksTest`). `CoachToolsTest.declarationsMatchIosGolden` still passes. Lint: 0 errors (run
  at `85087735c01e3770ea2fa86889438bbce06f09cc`).
- Emulator, at `ffce8546bb6cba5189918cfe191478fc936383e8`: `CoachEngineTest`, `CoachReadsTest`, `CoachWritesTest`, `MealEditsTest`,
  `DiaryPreferencesScreenTest`, `ConnectionScreenTest`, `MealDetailScreenTest`, `MealEditorsTest`, `ProgressScreenTest`,
  `OnboardingScreenTest`, `CoachScreenTest`: 170 run, 169 passed. The failure was `consentShownBeforeFirstConnect` still expecting the old
  consent wording; with the expected text updated it passes (1 run, 1 passed).
- Emulator, at `5b9540cc0ae61c3b99066e1ce200a33765e8db03` (on `main` at `86072e23`): `MealDetailScreenTest`, `MealEditorsTest`: 24 run, 24 passed.
- Emulator, at `eed5a8aa8301892897298b9fa03bf690e149f356` (on `main` at `62fc1c1e`): `CoachEngineTest`, `CoachRecoveryTest`, `ProgressScreenTest`:
  57 run, 55 passed. The two failures, `weightLedgerPagesAndEdits` and `eachMoreRowOpensItsDetail`, are the Progress bug below.
- Emulator, at `c65ebc86ec8f6dabe496f0743161c3db766def7e` (on `main` at `62fc1c1e`), with that bug fixed: `ProgressScreenTest`: 11 run, 11 passed.
- Emulator, at the product source: `CoachEngineTest`, `CoachWritesTest` (the code `main` changed too): 52 run, 52 passed.
- Not run again after the last rebase: the other emulator classes above. No full emulator suite was run.
- Emulator, at `caead5400dcb9a230749c3e3dda9da8a8a895c7b`, after the deleted-food fix below: `CoachScreenTest`: 25 run, 24 passed.
  `newestReplyStaysAboveTheKeyboard` timed out because a test tool's keyboard was the emulator's default; with Gboard back it passes (1 run, 1 passed).
- `CoachEngineTest.tellingPipSwitchesTheChipThenFoodsCarryChecks` covers the whole path with scripted replies: "I have celiac", the chip, the
  marks, an archive round trip and the exposures.

## Progress pages that never finished loading

`weightLedgerPagesAndEdits` was known on `main` as an intermittent timeout with no known cause. The Progress detail page saved its data from a
background thread; when the data arrived while the page was still being opened, it was lost, and the page kept its spinner. The new Possible
gluten page uses the same code. Pages now publish on the main thread. `ProgressScreenTest.aLoadThatFinishesDuringCompositionIsKept` forces that
order: it timed out before the fix and passes after it.

## Reviews

- UX/UI review of the screenshots in `android-gluten-check/` (light, dark, font scale 2.0): ship after fixes. Blocking: the Possible gluten value
  could be cut at large text; fixed. Also fixed: spacing between foods, the mark on narrow phones, the sheet buttons at large text. Kept as on
  iOS: one tap saves a level, without undo. The dark screenshots predate the spacing fixes.
- Senior QA: pass with one non-blocking bug, at `cb17fb6472bcbbf7b62a8cbae7e64b8cbd056061`. A food whose mark was corrected and that was then
  deleted got its original mark back on the Coach card. Fixed here: a deleted food shows no mark
  (`CoachReceiptPresentationTest.cardShowsTheMarkAsItIsNowAfterACorrection`). iOS still has this bug. Not covered by QA: live replies, the
  Gluten-free chip alone, 2.0 font scale.

## Blocked (owner)

- Real marks from a live ChatGPT account.
- TalkBack by ear, and a physical phone.
