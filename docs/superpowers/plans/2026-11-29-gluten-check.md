# Gluten Check Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** People with the Celiac or Gluten-free chip get a saved gluten mark on every food Pip logs, built as the first row of a general food check.

**Architecture:** One table (`FoodWatch.all`) maps a diet chip to a checked subject and a strictness. Pip writes per-food `FoodCheck` values through the existing food tools, and the views read them from the food. The watch table also builds the one extra developer message a watched profile gets.

**Tech Stack:** Swift, SwiftUI, Swift Testing, XCUITest, the existing Coach tool boundary. No new dependency.

**Spec:** `docs/superpowers/specs/2026-11-29-gluten-check-design.md`

## Global Constraints

- iOS only. Android, backfill, summaries and PDF marks are out of scope.
- Never the words "safe" or "gluten-free" as a result. The three labels are exactly "Contains gluten", "May contain gluten", "No gluten expected" (the first was "Gluten" until design review).
- No question, pop-up or confirmation about gluten after logging.
- Without a watched chip the request gains only the chip switch (`diet_on`/`diet_off` and one rule sentence). No `checks` field and no watch message.
- Older foods, backups and archives without checks must decode; a bad check never blocks logging the food.
- Strings in en, es, ru and he. Acceptance is English-only.
- Dynamic Type, VoiceOver, 44-point targets, never colour alone.

## Review Focus

- A model that sends a malformed, oversized or unknown-subject check: the food is still logged, the bad check is dropped.
- A profile that never ran onboarding (`about == nil`) turning a chip on in Settings or through Pip: it is saved and survives onboarding running later.
- Both chips on: the strict (Celiac) rule decides, with one check per food, not two.
- A food renamed by hand: its checks are gone; a quantity-only edit keeps them.
- A backup made before this change restored after it: no crash, no marks, chips intact.

---

### Task 1: Model and watch table

**Files:**
- Create: `ios/Mivu/Diary/FoodChecks.swift`
- Modify: `ios/Mivu/Diary/DiaryModels.swift` (`FoodItem`, `DiaryProfile`, `validateItems`, profile validation)
- Test: `ios/MivuTests/FoodChecksTests.swift`

**Interfaces (produces):**

```swift
struct FoodCheck: Codable, Equatable, Sendable {
    enum Level: String, Codable, CaseIterable, Sendable { case contains, may, none }
    var about: String   // a FoodWatch subject, "gluten" today
    var level: Level
    var reason: String  // one sentence, at most 200 characters
    var label: String?  // localized mark text; nil for a subject this build does not know
}
struct FoodWatch: Equatable, Sendable {
    var tag: String; var subject: String; var strict: Bool
    static let all: [FoodWatch]                      // Celiac (gluten, strict), Gluten-free (gluten, not strict)
    static func active(_ tags: [String]) -> [FoodWatch]  // one per subject, strict wins
}
extension FoodItem { var checks: [FoodCheck]? }
extension DiaryProfile {
    var looseDietTags: [String]?   // stored; chips of a profile without onboarding answers
    var dietTags: [String] { get set }  // about?.dietTags ?? looseDietTags ?? []
}
```

- [ ] Failing tests: a food JSON without `checks` decodes with `checks == nil`; a food with a check round-trips; `FoodWatch.active(["Gluten-free", "Celiac"])` is one strict gluten watch; `active(["Vegan"])` is empty; setting `dietTags` on a profile with `about == nil` stores them and reads them back, and with `about` set writes `about.dietTags`; `validateItems` throws for a 201-character reason or more than 8 checks.
- [ ] Run the tests, see them fail.
- [ ] Implement. `label` switches on `(about, level)`.
- [ ] Run the tests, see them pass. Commit.

### Task 2: Pip writes checks and switches chips

**Files:**
- Modify: `ios/Mivu/Coach/CoachTools.swift` (`declarations(checking:)`, `foodItems`), `ios/Mivu/Coach/CoachManualEdits.swift` (`edit_item`, `update_preferences`, `CoachManualEdit.preferences`), `ios/Mivu/Coach/CoachWriteFingerprint.swift`, `ios/Mivu/Diary/DiaryDatabaseCoachMutations.swift`, `ios/Mivu/Coach/CoachTimelineModels.swift` (`CoachCommittedItem.checks`), `ios/Mivu/Diary/DiaryDatabaseQueries.swift`
- Regenerate: `fixtures/coach/*.json`
- Test: `ios/MivuTests/FoodChecksTests.swift`, `ios/MivuTests/CoachManualEngineTests.swift`

**Interfaces (produces):**

```swift
static func declarations(checking subjects: [String] = []) throws -> Data
// food objects and edit_item gain "checks" only when subjects is non-empty:
// [{ "about": enum subjects, "level": "contains"|"may"|"none", "reason": string }]
// update_preferences always gains "diet_on" and "diet_off": arrays of OnboardingView.dietChoices values
case preferences(timezone: String?, text: String?, revision: Int, dietOn: [String] = [], dietOff: [String] = [])
```

- [ ] Failing tests: `log_food` with a valid check stores it on the item; a check with an unknown subject, an unknown level, an empty reason or a 201-character reason is dropped and the food is still parsed; `declarations()` has no `checks` key and `declarations(checking: ["gluten"])` has it on the food object and on `edit_item`; `edit_item` with only `checks` is a valid edit and replaces the item's checks; `update_preferences` with `diet_on: ["Celiac"]` on a profile with `about == nil` saves the chip, and `diet_off` removes it; an unknown tag throws `invalidArguments`; the fingerprint of a food without checks and of a preferences edit without chips is unchanged (the existing fixture test).
- [ ] Run, see them fail.
- [ ] Implement. Fingerprints include `checks`, `dietOn`, `dietOff` only when present.
- [ ] Regenerate fixtures with `TEST_RUNNER_MIVU_WRITE_FIXTURES=1`, check the diff is only the new `diet_on`/`diet_off` fields.
- [ ] Run, see them pass. Commit.

### Task 3: Pip is told what to check

**Files:**
- Modify: `ios/Mivu/Diary/FoodChecks.swift` (`FoodWatch.instruction`), `ios/Mivu/Coach/CoachEngine.swift` (`stableRules`, input assembly, `declarations(checking:)` call)
- Test: `ios/MivuTests/FoodChecksTests.swift`, `ios/MivuTests/CoachEngineTests.swift`

**Interfaces (produces):** `static func instruction(_ tags: [String]) -> String?` on `FoodWatch`; nil without a watched chip.

The message must carry, built from the table: set `checks` with one entry per watched subject on every food in `log_food`, `append_food` and when correcting a mark with `edit_item`; the three levels; strict adds hidden sources and shared fryers as `may`, non-strict never uses `may`; the careful-person rule from the spec for each strictness; clear evidence of gluten wins; never say safe, and say gluten-free only when read on a package; the reason is one short sentence in the person's language; one short sentence in the reply only when a newly logged food is `contains`; never ask a gluten question; remember a stated gluten-free habit by merging one line into preferences after `get_preferences`.

`stableRules` gains one sentence: saying they have celiac disease or eat gluten-free, or asking to stop, is an explicit request to switch that chip with `update_preferences` `diet_on`/`diet_off` at once, confirmed in one short line.

- [ ] Failing tests: `instruction(["Vegan"]) == nil`; the Celiac message contains "may" and "Assumed your gluten-free version"; the Gluten-free message tells Pip not to use `may`; an engine turn for a Celiac profile sends the message and a tool list with `checks`; a turn for a profile without a chip sends neither.
- [ ] Run, fail, implement, pass. Commit.

### Task 4: The mark, its sheet and stale marks

**Files:**
- Create: `ios/Mivu/Diary/FoodCheckViews.swift` (`FoodCheckMark`, `FoodCheckSheet`)
- Modify: `ios/Mivu/Coach/CoachReceiptView.swift`, `ios/Mivu/Diary/MealDetailView.swift`, the hand-edit save path (drop checks when the name changes), a UI test fixture meal
- Test: `ios/MivuTests/CoachReceiptPresentationTests.swift`, `ios/MivuUITests/DiaryUITests.swift`

- The mark is a caption label with an SF Symbol and the `label` text: `exclamationmark.triangle.fill` (Gluten), `questionmark.circle` (May contain gluten), `checkmark.circle` (No gluten expected).
- On the Coach card the mark is part of the food row and of its VoiceOver label; the card's existing tap opens the meal. On meal details the mark is a 44-point button opening the sheet.
- The sheet shows the food name, the label, the reason, "Mivu estimates this from the name and photo. It cannot prove a food is gluten-free.", and a **Not right? Tell Pip** button calling the existing `askPip(about:in:)`.

- [ ] Failing tests: a receipt row for an item with a `contains` gluten check exposes the label "Gluten" and its VoiceOver text includes it; an item without checks has none; a hand edit that renames a food clears `checks` and a quantity-only edit keeps them; UI test: the fixture meal shows `foodCheckMark`, tapping it shows the reason and the Tell Pip button.
- [ ] Run, fail, implement, pass. Commit.

### Task 5: Chips in Settings and onboarding, strings

**Files:**
- Modify: `ios/Mivu/Onboarding/OnboardingView.swift` (`dietChoices` gains "Celiac" first; prefill from `profile.dietTags`; clear `looseDietTags` on save; `FlowLayout` internal), `ios/Mivu/Diary/SettingsView.swift` and `DiaryPreferencesDraft` (chips saved with the existing Save preferences button), `ios/Mivu/Localizable.xcstrings`
- Test: `ios/MivuTests/DiaryPreferencesDraftTests.swift`, `ios/MivuUITests/DiaryUITests.swift`

- [ ] Failing tests: the draft is dirty after a chip toggle and saves `dietTags`; a profile with loose chips that then completes onboarding keeps them in `about.dietTags` and has `looseDietTags == nil`; UI test: toggling Celiac in Settings and saving survives reopening Settings.
- [ ] Run, fail, implement, add the strings in four languages, pass. Commit.

### Task 6: Records and review

- [ ] Add the `gluten-check` row to `docs/parity.md` (iOS partial, Android pending) and `docs/verification/2026-11-29-gluten-check.md` with the source SHA, simulator and result counts.
- [ ] Run the focused suites, then the UX reviewer and senior QA on simulator screenshots, then Ponytail Review; fix blocking findings.
- [ ] Run the App Store review skill on the result.
