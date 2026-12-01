# Portions Tracking Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A person can track carb, protein and fat in dietitian-style portions instead of grams, turned on in onboarding, Settings > Goals or by telling Pip, built as the first entry of a general tracking plan.

**Architecture:** The dated `GoalRecord` gains an optional `TrackingPlan` (kind, daily budget, portion sizes). Pip tags each logged food with the groups it counts in (`FoodItem.groups`), and one pure calculation (`Portions.used`) divides the food's grams by the plan's sizes. Views, the Coach tools and Pip's instructions all read that one calculation; a food without groups falls back to grams.

**Tech Stack:** Swift, SwiftUI, Swift Testing, XCUITest, the existing Coach tool boundary. No new dependency.

**Spec:** `docs/superpowers/specs/2026-11-30-portions-tracking-design.md` (mockups beside it)

## Global Constraints

- iOS only. Android, per-meal budgets, extra groups, a typed portion count, an AI re-count of old foods, an onboarding camera and every other plan are out of scope.
- Groups are exactly `carb`, `protein`, `fat`. Default sizes: 15 g carbs, 13 g protein, 5 g fat. Portions show rounded to the nearest half with the half sign (1½); totals are added before rounding.
- A person not in portions mode sees no change except the food editor header "Portion" becoming "Amount eaten". Their requests gain only the `plan` field on `set_goals` and one rule sentence.
- Everything new in stored data is optional: older goals, foods, backups and archives decode, and no schema or archive version changes. Unknown kinds and group names from a newer build are kept and read as calories / ignored.
- Switching off keeps the budget and sizes; gram targets are never rewritten by the plan, and a plan is never altered by a gram-target edit. A new dated goal carries the plan in effect forward.
- A bad `groups` value never blocks logging the food. A bad `plan` on `set_goals` is rejected like other bad arguments.
- Pip never saves a read plan before the person says yes, never relates portions to insulin or medication, and never invents a clinical plan.
- Progress, widgets, the Live Activity and exports stay in calories and grams.
- Wording is noun-free: "2 protein", "4 protein and 5 carb left today". Strings in en, he, es and ru with plural forms; stored and model-facing values stay English.
- Dynamic Type (tiles stack at accessibility sizes), one VoiceOver element per tile, 44-point targets, "over" never by colour alone.
- Coach history rules in AGENTS.md: bounded owner queries, no full `DiarySnapshot` rebuild.

## Review Focus

- A model that sends an unknown, malformed or oversized `groups` value: the food is still logged, without groups, and counts by grams.
- A calorie-only goal edit (Settings or `set_goals` with only `targets`) made after portions was turned on, on today or a new date: the person stays in portions with the same budget and sizes.
- Portions switched off and on again: the earlier budget and sizes return, gram targets are untouched.
- A backup or goal written before this change: loads with no plan, shows grams, no crash.
- A grouped food with an unknown nutrient, and a plan whose size is zero or missing: the food counts zero for that group and a zero size is rejected at save; nothing divides by zero.
- A photo of a plan with no food in it: no meal, meal photo or food entry is created.

---

### Task 1: Plan model and the portion calculation

**Files:**
- Create: `ios/Mivu/Diary/TrackingPlan.swift`
- Modify: `ios/Mivu/Diary/DiaryModels.swift` (`GoalRecord`, `FoodItem`, `validateGoalFields`, `validateItems`)
- Test: `ios/MivuTests/PortionsTests.swift`

**Interfaces (produces):**

```swift
enum FoodGroup: String, Codable, CaseIterable, Sendable { case carb, protein, fat }
struct PortionValues: Codable, Equatable, Sendable {
    var carb: Double?; var protein: Double?; var fat: Double?
    subscript(group: FoodGroup) -> Double? { get set }
}
struct TrackingPlan: Codable, Equatable, Sendable {
    static let kinds = ["calories", "portions"]     // drives "How you track"; a later plan is a new entry
    static let defaultSizes = PortionValues(carb: 15, protein: 13, fat: 5)
    var kind: String                                // stored string; an unknown kind reads as calories
    var budget = PortionValues()                    // portions a day; nil = no number for that group
    var sizes = TrackingPlan.defaultSizes           // grams of the group's nutrient in one portion
    var isPortions: Bool { kind == "portions" }
    static func suggestedBudget(_ targets: NutritionValues, sizes: PortionValues) -> PortionValues  // target / size, nearest half
    mutating func turnOn(targets: NutritionValues)  // kind = "portions"; suggests a budget only when all three are nil
}
// GoalRecord gains `var plan: TrackingPlan? = nil` (nil = calories and grams), last, so call sites compile.
// FoodItem gains `var groups: [String]? = nil` (nil = never grouped, [] = free); strings so a newer backup loads.
enum Portions {
    static func used(_ items: [FoodItem], sizes: PortionValues) -> PortionValues  // unrounded; all three non-nil
    static func shown(_ value: Double) -> String        // nearest half: "0", "½", "1", "1½"
    static func line(_ used: PortionValues) -> String?   // localized "1 protein · 1 carb · 1 fat"; nil when all show "0"
}
```

`used` rule: a food with `groups == nil` counts `carbs / sizes.carb`, `protein / sizes.protein` and `fat / sizes.fat`; a grouped food counts only its listed known groups, each by its own nutrient; a nil nutrient or a nil size counts zero.

- [ ] Failing tests:
  - two eggs (carbs 1, protein 13, fat 10, groups `["protein"]`) give protein 1, carb 0, fat 0;
  - the same food with `groups == nil` gives carb 1/15, protein 1, fat 2; with `groups == []` gives all zero;
  - groups `["carb", "dairy"]` ignores `dairy`; groups `["carb"]` with `carbs == nil` gives carb 0;
  - protein size 7 turns 13 g into `shown == "2"`;
  - `shown(0.24) == "0"`, `shown(0.25) == "½"`, `shown(1.5) == "1½"`, `shown(3) == "3"`;
  - two foods of 0.3 carb each show "½" together (sum before rounding);
  - `suggestedBudget` for carbs 90, protein 65, fat 15 is 6, 5, 3, and carbs 100 gives 6.5; a nil target gives nil;
  - `turnOn` on a plan with budget 4/4/2 keeps it; on an empty budget fills it;
  - a goal JSON without `plan` decodes with `plan == nil`; kind `"points"` decodes and `isPortions == false`; a food JSON without `groups` decodes with nil;
  - `validateGoalFields` throws for a size of 0, a size above 1000, a budget below 0 or above 100, and a kind that is empty or longer than 40 characters; `validateItems` throws for more than 8 groups or an empty group name.
- [ ] Run `MivuTests/PortionsTests`, see them fail.
- [ ] Implement.
- [ ] Run, see them pass. Commit `feat(portions): tracking plan model and portion calculation`.

### Task 2: Pip writes groups and the plan

**Files:**
- Modify: `ios/Mivu/Coach/CoachTools.swift` (`declarations`, `foodItems`), `ios/Mivu/Coach/CoachManualEdits.swift` (`set_goals`, `edit_item`, `CoachManualEdit.goals`), `ios/Mivu/Coach/CoachWriteFingerprint.swift`, `ios/Mivu/Diary/DiaryDatabaseCoachMutations.swift` (the `.goals` case near line 479), `ios/Mivu/Coach/CoachTimelineModels.swift` (`CoachCommittedItem`), `ios/Mivu/Progress/ProgressAnalytics.swift` (`DailyProgress`, `daily`)
- Regenerate: `fixtures/coach/*.json`
- Test: `ios/MivuTests/PortionsTests.swift`, `ios/MivuTests/CoachManualEngineTests.swift`, `ios/MivuTests/ProgressAnalyticsTests.swift`

**Interfaces (consumes Task 1; produces):**

```swift
static func declarations(checking watched: [String]? = nil, portions: Bool = false) throws -> Data
// portions == true: food objects and edit_item gain "groups": array of enum ["carb","protein","fat"].
// Always: set_goals gains "plan": { "kind": enum TrackingPlan.kinds, "budget": [{ "group", "value": number|null }],
//                                    "sizes": [{ "group", "value": number }] }, every field optional.
struct CoachPortionEdit: Codable, Equatable, Sendable { var group: FoodGroup; var value: Double? }
struct CoachPlanEdit: Codable, Equatable, Sendable { var kind: String?; var budget: [CoachPortionEdit] = []; var sizes: [CoachPortionEdit] = [] }
case goals(date: String, targets: [CoachNutrientEdit], weight: Double?, clearWeight: Bool, exerciseCredit: Bool?, revision: Int?, plan: CoachPlanEdit? = nil)
// CoachCommittedItem gains `var groups: [String]? = nil`.
// DailyProgress gains `var portionsUsed: PortionValues? = nil`, set only when the day's goal isPortions.
```

The `.goals` mutation applies the plan as a patch onto the goal it already starts from (`exact ?? goal(on:)`), which is what carries the plan forward: `kind` "portions" calls `turnOn(targets:)`; a `budget` entry with a null value clears that number; `sizes` replace the named sizes. The `set_goals` guard accepts a call that names only `plan`.

- [ ] Failing tests:
  - `log_food` with `groups: ["protein"]` stores them; `groups: ["dairy"]`, a non-array, or 9 entries logs the food with `groups == nil`;
  - `declarations()` has no `groups` key and has `plan` on `set_goals`; `declarations(portions: true)` has `groups` on the food object and on `edit_item`;
  - `edit_item` with only `groups` is a valid edit and replaces them; `groups: []` makes the food free;
  - `set_goals` with `plan.kind: "portions"` on a goal with carbs 90, protein 65, fat 15 saves budget 6, 5, 3 with default sizes, leaves the gram targets as they were, and produces one receipt whose undo restores the old goal;
  - with a portions goal in effect, `set_goals` naming only kcal for a later date saves a new dated goal that still has the plan, budget and sizes;
  - `plan.kind: "calories"` keeps budget and sizes, and `"portions"` again brings the same budget back;
  - a plan with an unknown kind, a size of 0, or a budget of -1 throws `invalidArguments`;
  - the fingerprint of a goals edit without a plan and of a food without groups is unchanged (the existing fixture test);
  - `ProgressAnalytics.daily` has `portionsUsed` on a portions day and nil on a grams day.
- [ ] Run, see them fail.
- [ ] Implement. Fingerprints include `plan` and `groups` only when present.
- [ ] Regenerate fixtures with `TEST_RUNNER_MIVU_WRITE_FIXTURES=1`; the diff is only the new `plan` field on `set_goals`.
- [ ] Run, see them pass. Commit `feat(portions): Coach writes food groups and the tracking plan`.

### Task 3: Pip is told how to count

**Files:**
- Modify: `ios/Mivu/Diary/TrackingPlan.swift` (`TrackingPlan.instruction`), `ios/Mivu/Coach/CoachEngine.swift` (`stableRules`, input assembly beside the `FoodWatch.instruction` line, the `declarations` call), `ios/Mivu/Coach/CoachUITestInference.swift` (fixture foods get groups when the goal is portions)
- Test: `ios/MivuTests/PortionsTests.swift`, `ios/MivuTests/CoachEngineTests.swift`

**Interfaces (produces):** `static func instruction(_ goal: GoalRecord?) -> String?` on `TrackingPlan`; nil unless the goal's plan `isPortions`.

The message must carry, built from the plan: set `groups` on every food in `log_food`, `append_food` and when correcting a count with `edit_item`; the grouping list from the spec (carb: bread, rice, pasta, potato, corn, legumes, fruit, sweets; protein: meat, fish, eggs, cheese, milk, yogurt, tofu; fat: oil, butter, nuts, avocado, tahini; free, an empty list: salad vegetables, water, unsweetened coffee or tea); a mixed dish logged as one food lists every group that is a real part of it; Pip never computes the count, Mivu divides by the sizes; the person's sizes and budget as numbers; after logging, one short line with what the meal cost and what is left today, noun-free, from the tool result; talk in portions, not grams, unless asked; portions are a food count and are never related to insulin or medication.

`stableRules` gains: asking to track in portions or to go back to grams, or giving a portion budget or portion size, is an explicit request to change `plan` with `set_goals`. A dietitian's plan sent as a photo or text is read first: reply with the daily budget per group and any sizes it defines, a per-meal plan added up to a day, naming anything unreadable, state that it switches them to portions and that calories stay, and call `set_goals` only after the person agrees, in one call carrying kind, budget and sizes. A plan photo is never logged as food.

- [ ] Failing tests: `instruction(nil) == nil` and nil for kind "calories"; the portions message contains the person's sizes and budget numbers, "insulin" and "groups"; an engine turn for a portions goal sends the message and a tool list with `groups`; a turn without the plan sends neither and still has `plan` on `set_goals`; a turn carrying a photo whose only tool call is `set_goals` leaves the diary with no new meal, food or meal photo.
- [ ] Run, fail, implement, pass. Commit `feat(portions): Pip's counting instructions and plan intake rule`.

### Task 4: Portions on Today, meals and Coach cards, with the quick switch

**Files:**
- Create: `ios/Mivu/Diary/PortionViews.swift` (`PortionTiles`, `PortionPills`)
- Modify: `ios/Mivu/Diary/TodayView.swift` (`intakeHero`), `ios/Mivu/Diary/DiaryStyle.swift` (`MealRow`), `ios/Mivu/Diary/HistoryView.swift`, `ios/Mivu/Diary/MealDetailView.swift` (summary near line 344, `itemRow`), `ios/Mivu/Coach/CoachReceiptView.swift` (food rows), a UI test fixture goal and meal
- Test: `ios/MivuTests/PortionsTests.swift`, `ios/MivuUITests/DiaryUITests.swift`

**Interfaces (produces):**

```swift
struct PortionTiles: View { init(used: PortionValues, budget: PortionValues?) }   // budget nil: used only (a meal)
extension PortionTiles {
    static func caption(used: Double, budget: Double?) -> String?   // "2 left", "½ over", nil without a budget
    static func spoken(_ group: FoodGroup, used: Double, budget: Double?) -> String  // "Fat, 3½ of 3 portions, ½ over"
}
struct PortionPills: View { init(item: FoodItem, sizes: PortionValues) }  // one pill per group that shows above "0"; "Free" for groups == []
```

- The plan for a screen is the goal in effect for that day (`snapshot.activeGoal` on Today, the day's goal elsewhere); views read the goal, never the profile.
- The quick switch is a segmented `Picker` "Portions | Grams" above the tiles, shown only when the plan is portions, stored with `@AppStorage("portionsShowGrams")`. Grams shows the existing `DiaryMacroRow` unchanged. The same stored value picks portions or grams on meal rows, meal details and Coach cards.
- Tiles reuse `DiaryMetric` and the protein, carbs and fat colours, with a small `ProgressView` bar; over-budget adds an `exclamationmark.circle` symbol.
- `MealRow` gets a caption line from `Portions.line`; identifiers `portionTiles`, `portionSwitch`, `portionPill`.

- [ ] Failing tests: `caption(used: 3, budget: 5) == "2 left"`, `caption(used: 3.5, budget: 3) == "½ over"`, `caption(used: 3, budget: 3) == "0 left"`, nil without a budget; `spoken` for fat 3.5 of 3; UI test with a portions fixture: Today shows `portionTiles` and no gram row, choosing Grams shows the gram row and survives relaunch, a fixture meal row shows "1 protein · 1 carb", meal details show `portionPill` and "Free"; UI test with the ordinary fixture: no `portionSwitch` anywhere.
- [ ] Run, fail, implement, pass. Commit `feat(portions): portion tiles, pills and the Portions | Grams switch`.

### Task 5: "Counts as" in the food editor

**Files:**
- Modify: `ios/Mivu/Diary/MealDetailView.swift` (`FoodItemEditor`, its save path), `ios/Mivu/Localizable.xcstrings` (header "Portion" becomes "Amount eaten")
- Test: `ios/MivuTests/PortionsTests.swift`, `ios/MivuUITests/DiaryAmountEditorUITests.swift`

- A **Counts as** section, shown only when the meal's day is portions: four chips, Carb, Protein, Fat, Free, each at least 44 points tall. Carb, Protein and Fat toggle independently; Free clears them; a food with `groups == nil` opens with none selected and saves `nil` unless a chip is touched. Below, a read-only "Counts for" row from `Portions.line`, and the footer "Counted by food type, not by grams."
- Saving writes `groups`. Renaming the food or changing its amount keeps them.
- Identifiers `foodCountsAs`, `foodCountsFor`.

- [ ] Failing tests: a hand edit that picks Protein on an ungrouped cheese saves `groups == ["protein"]`; picking Free saves `[]`; an edit that touches no chip keeps `groups` nil; a rename and an amount-only edit keep the groups; UI test: the section exists for the portions fixture and not for the ordinary one, tapping Free deselects the others and "Counts for" reads "Free", the first header reads "Amount eaten".
- [ ] Run, fail, implement, update existing UI tests that look for the "Portion" header, pass. Commit `feat(portions): correct how a food counts in the editor`.

### Task 6: Goals, onboarding, the plan buttons and strings

**Files:**
- Modify: `ios/Mivu/Progress/ProgressEditorViews.swift` (`GoalEditorValues`, `GoalEditorView`), `ios/Mivu/Onboarding/OnboardingView.swift` (`results`, `save`), `ios/Mivu/Localizable.xcstrings`
- Test: `ios/MivuTests/ProgressEditorStateTests.swift`, `ios/MivuTests/OnboardingTargetsTests.swift`, `ios/MivuUITests/ProgressUITests.swift`, `ios/MivuUITests/LanguageSweepUITests.swift`

**Interfaces (produces):** `GoalEditorValues` gains `kind: String`, `budget: [FoodGroup: String]`, `sizes: [FoodGroup: String]`; `record(zone:)` returns a goal carrying the plan.

- **Goals:** a first section "How you track" listing `TrackingPlan.kinds` as rows with a checkmark and a one-line description each ("Grams of protein, carbs and fat" / "Protein, carb and fat portions, like a dietitian's plan"). With Portions selected, "Daily targets" shows Energy and three portion fields and hides the gram fields, whose stored values are kept; a section "One portion has" edits the three sizes with their unit ("13 g protein") and the examples from the spec; footer "Changes apply from today. Earlier days keep their own plan."; a button "Send my dietitian's plan to Pip". Choosing Portions with no budget fills the suggestion. The editor for a date with no exact goal starts from the plan in effect.
- **Onboarding:** on the "Your daily targets" step, a "Track in portions" switch (subtitle "Like a dietitian's plan"), off by default. On: the three gram fields become three portion fields filled by `suggestedBudget` from the current targets, the explainer line, and the button "I have a plan from my dietitian" with "Pip asks for it next, before your first day." `save()` writes the plan on the one goal it already saves, and with the switch off carries an existing goal's plan unchanged.
- **Both buttons** save first, then call `openDiaryCoach(nil, draft:)` with the localized draft "Here is the plan from my dietitian:" so the person adds the photo or text.
- **Strings:** every new string in en, he, es and ru, with plural variations for the "left" and "over" forms; the Hebrew word for the mode is "מנות".

- [ ] Failing tests: `GoalEditorValues(goal:)` for a portions goal exposes kind, budget and sizes, and `record` round-trips them; changing only kcal keeps the plan; selecting "calories" keeps budget and sizes in the record; an invalid size (0 or text) makes `valid` false; values for a date with no exact goal start from the plan in effect; onboarding answers with the switch on save a goal whose plan is portions with the suggested budget and whose gram targets equal the shown targets; with the switch off and an existing portions goal the plan survives; UI test: selecting Portions in Goals and saving shows `portionTiles` on Today and survives reopening Goals; the language sweep passes with the new screens.
- [ ] Run, fail, implement, add the strings, pass. Commit `feat(portions): choose and edit the plan in Goals and onboarding`.

### Task 7: Records and review

- [ ] Add the `portions-tracking` row to `docs/parity.md` (iOS done, Android pending) and `docs/verification/2026-11-30-portions-tracking.md` with the source SHA, simulator, result bundle and result counts.
- [ ] Run the focused suites named above with XcodeBuildMCP. Only those.
- [ ] UX reviewer on real simulator screenshots (light, dark, Hebrew right-to-left, one accessibility text size) and senior QA on a simulator, including a real plan photo read by Coach end to end; fix blocking findings.
- [ ] Ponytail Review of the branch; fix blocking findings. Note in the pull request what Android does with the new fields in a restored backup.
