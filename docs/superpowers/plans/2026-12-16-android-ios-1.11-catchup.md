# Android catch-up to iOS 1.11.0: roadmap

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan milestone by milestone. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Close every gap in [`docs/parity.md`](../../parity.md) where Android is `pending` or
`partial` against iOS 1.11.0 (`origin/main` `e4d037cb`) and the feature applies to Android, then
bring Android 0.3.1 to a Play closed test.

**Where Android stands (2026-12-16):** 25 rows `done`, 18 `partial`, 23 `pending`, 3 `n/a`. Android
has never been uploaded (`android/play-uploads.txt` is empty), and release PR #123 (android 0.4.0)
is open. About a third of the gap is **finished work that was never merged**: four branches whose
review rounds were recorded on 2026-11-30 and have no PRs, and open PR #144.

**Architecture:** This is a roadmap of milestones, one PR each, in dependency order. The scope covers
about a dozen separate subsystems. So each milestone that ports new behavior gets its own detailed
TDD plan, written when it starts from the merged iOS diff, in the form of
[2026-10-26-android-ios-catchup.md](2026-10-26-android-ios-catchup.md). Milestone 0 needs no new plan:
its branches already have plans and verification records. Every port goes into the Android owner that
already mirrors the iOS file. Nothing is shared with `ios/`.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), `kotlinx.serialization` (`SwiftJson`),
WorkManager, RemoteViews widgets, CameraX, JUnit and Compose UI tests on the emulator. New
dependencies only where the platform requires them: Play In-App Updates (M4) and Health Connect (M12,
if approved).

**Spec:** `docs/parity.md` (rows, iOS evidence and named iOS tests), the iOS PR named on each
milestone (the source of truth; copy is verbatim), and the
[Android app design](../specs/2026-10-23-android-app-design.md).

## Owner decisions (2026-12-16)

- **First Play closed test after M0–M5, then M-final.** M6–M10 (gluten, portions, picks, Pip's observations, time zone travel) ship as updates after it.
- **Languages (M11) come after the first release.** Android launches in English, but new strings still go in resources.
- **Health Connect (M12) is later**, not in the first release.
- **Execution is native:** one session does each milestone, with the UX and QA subagents before each PR.

## Update (2026-12-23): close every gap, in parallel

The owner asked to close all remaining gaps now. This replaces the 2026-12-16 decisions on order and on one session
doing everything. M0 and M1 are merged. The target is now iOS 1.12.0 (`84543375`).

Each lane is one thread with its own worktree and its own emulator. It works through its milestones in order, with one
PR per milestone, and rebases on `main` before each one.

| Lane | Milestones, in order | iOS 1.12 fixes to check on Android |
|---|---|---|
| A: Coach | M2, M5, M13 | #220, #221 |
| B: Food knowledge | M6, M7, M8 | - |
| C: Logging and settings | M3, M4 | #218, #219 |
| D: Pip and travel | M9a, M9b, M10 | #217 |
| Second wave, after A-D merge | M11 languages, M12 Health Connect, M-final | - |

- Languages wait because almost all Android text is still inline, so extracting it touches every screen.
- The iOS 1.12 fixes say "iOS only", but the same flaw may exist in the Android port. Check each one, fix only what is
  real on Android, and record the result.
- Releases stay with the owner: no lane merges the android release PR (#123) or uploads to Play.

## Global Constraints

- Android never reads `ios/` from Gradle, tests or code. Shared assets get Android copies, written by the shared scripts. The CI contract test stays green.
- `fixtures/coach/tools.json` is the shared base Coach contract. iOS-only tool fields (`plan`, `groups`, `checks`, `picks`, `suggest_options`, `diet_on`/`diet_off`) join Android's tool list in the milestone that ports them. That milestone also decides whether to promote them into the shared fixture.
- Archives round-trip both ways. Every model change adds or updates a golden fixture in `fixtures/archive/`.
- Copy is iOS verbatim, with "iPhone" changed to "phone" and App Store links changed to Play links (`https://play.google.com/store/apps/details?id=com.yakov103.mivu&referrer=utm_campaign%3D<ct>`).
- Every new user-facing string goes in `res/values/strings.xml`, never inline, so M11 needs no rework.
- Every milestone that adds day logic reads time through an injected `java.time.Clock` (carried item: day tests fail between 00:00 and the cutoff and on Sundays).
- Each PR: a feature branch off `main`, a Conventional Commit title, a parity row update with a verification record and a 40-character SHA, and named focused tests (only the tests the change needs).
- UI milestones run the `ux-ui-reviewer` and `senior-qa` subagents on emulator screenshots (light, dark, font scale 2.0, TalkBack labels; touch targets of at least 48 dp) before the PR.
- Pushing needs Android Studio's `JAVA_HOME` (see `.githooks`). An Android check that is red on `main` never blocks an iOS PR.
- No Play upload, Play Console entry or publishing without the owner. Physical-phone and live ChatGPT checks belong to the owner and are recorded as `blocked` until done.

## Review Focus

1. **iOS diary → Android → iOS.** Gluten checks, the portion plan, food `groups`, Pip's `picks` and Health workouts must come back unchanged. Today Android's `SwiftJson` sets `ignoreUnknownKeys = true` and drops them on re-export. Tested in M1.
2. **Stacked branches after the #201 squash.** Three M0 branches (free-tier, support-rows, manual-entry) carry the Coach-contract commits that #201 squash-merged. A rebase must drop exactly those commits and keep each branch's own diff. Tested in M0, step 2.
3. **Model sends an iOS-only tool name to Android** (`suggest_options`, `diet_on`) before that milestone lands. Coach must reject it through the existing correction retry, never crash or save half a batch. A test is added in M2 (`CoachEngineTest.unknownToolIsReturnedForCorrection`).
4. **Day and week edges.** The Monday-to-Sunday weekly letter, the 14-day notice floor, mood times near midnight, and travel across the 04:00 cutoff. Each owning milestone tests a fixed `Clock` at 03:59 and 04:00 and on a Sunday-to-Monday rollover.
5. **Opaque fields go stale.** If Android edits a food that carries an iOS gluten `checks` or `groups` value, the kept value may no longer match. M1 follows the iOS rule for an edited food (read `ios/Mivu/Diary/FoodChecks.swift` and `TrackingPlan.swift` for the rule, never import them). Test: `DiaryArchiveTest.editedFoodDropsStaleCheck`, or keeps it if iOS keeps it.

---

### M0: Land the finished Android work (no new behavior)

**Closes:** `camera-controls`, `onboarding` (rework), `today`, `quick-capture` (Snap It bar),
`pip-entry-points` (named test), part of `meal-edit` ("Easier: just describe it", "Log with Pip"),
`send-feedback`, `rating-prompt`, `share-app`, `chatgpt-plan-not-eligible` (issue #151).

| Branch / PR | Own commits | Parity rows |
|---|---|---|
| PR #144 `feat/android-camera-controls` | open since 2026-11-17, mergeable | camera-controls |
| `feat/chatgpt-not-eligible-android` (worktree `mivu-android-free-tier`) | 7 | chatgpt-plan-not-eligible |
| `feat/android-support-rows` (`mivu-android-support`) | 10 | send-feedback, rating-prompt, share-app |
| `feat/android-manual-entry` (`mivu-android-manual`) | 8 | today, quick-capture, pip-entry-points, meal-edit (part) |
| `feat/android-onboarding-rework` (`mivu-android-onboarding`) | 8 (not stacked) | onboarding |

- [ ] **Step 1:** Merge order: #144, then free-tier, support-rows, manual-entry and onboarding. They all edit `SettingsScreen.kt` and `docs/parity.md`, so land them one at a time and rebase the next onto the new `main`.
- [ ] **Step 2:** Rebase the three stacked branches with `git rebase --onto origin/main <last contract commit> <branch>`, where the last contract commit is "docs: record the Android Coach contract review round". Rebase onboarding and #144 with a plain `git rebase origin/main`. Check: `git range-diff` shows only the branch's own commits, and every own commit maps to the rebased branch.
- [ ] **Step 3:** Run the focused tests named in each branch's verification record and record the new SHA. Expected: the same pass counts as in the record.
- [ ] **Step 4:** Open the PR, wait for CI to pass, then merge. Resolve `docs/parity.md` conflicts row by row (keep both sides' Android notes).
- [ ] **Step 5:** After the last merge, let release-please refresh PR #123 (android 0.4.0). Do not merge it until the owner says so.

### M1: Archives keep iOS-only fields

**Closes:** the data-loss note on `pips-picks`, and a prerequisite for M6–M8.

**Files:** `android/.../diary/DiaryModels.kt`, `fixtures/archive/ios-v5-food-plans.json` (new, with
`checks`, `groups`, goal `plan`, `picks`, diet chips and a Health workout),
`android/app/src/test/.../diary/DiaryArchiveTest.kt`.

- [ ] **Step 1:** Failing test `DiaryArchiveTest.iosOnlyFieldsSurviveReexport`. Decode the fixture, encode it, decode it again, and assert that every one of those JSON paths is equal to the source.
- [ ] **Step 2:** Add optional `JsonElement?` properties with the iOS key names on the owning models. Comment: `shortcut: opaque until the milestone that ports the feature types it (M6 checks, M7 plan/groups, M8 picks)`.
- [ ] **Step 3:** Add Review Focus 5 (`editedFoodDropsStaleCheck`, or its iOS-matching opposite).
- [ ] **Step 4:** Check that iOS `ArchiveFixtureTests` reads the regenerated `android-v4-full.json` (owner-run or a local Xcode run; record it).

### M2: Coach recovers on its own (iOS #198, #34, label photos, photo tiles)

**Closes:** `coach-correction`, `analyzed-notification`, the remaining `coach-capture` and
`coach-context` notes.

**Owners:** `coach/CoachEngine.kt`, `coach/CoachWorker.kt`, `analysis/ResponsesClient.kt`,
`coach/CoachReplyNotification.kt`, `ui/coach/CoachComposer.kt`.

- A reply cut off by leaving the app resumes on return. A server error gets about 30 s of retries, then reads "ChatGPT is busy" (not offline). A failed sign-in refresh is retried. The newest message, if it failed within the last day, is retried once after 20 s or at the next wake. Port the iOS `CoachRecoveryTests` names as `CoachRecoveryTest`.
- Carried item: Responses-host network errors map to the offline notice.
- A meal analyzed while the app is in the background posts a notification. It says "At least N kcal" when some foods lack calories (iOS #34, #72). Test: `CoachReplyNotificationTest.backgroundMealPostsFloorCalories`.
- Vision copies for label photos: long edge 2048 px, `detail: high`.
- Photos waiting to send sit as tiles inside the field, each with a remove badge; the prompt reads "Add a note or send".
- Review Focus 3 test.

### M3: Logging details (iOS #179, Diary gaps)

**Closes:** `meal-edit`, `diary`.

- Manual entry: an amount ruler with presets, a g/ml/serving/piece picker that scales nutrients live, a live energy summary, and up to 8 recent-food chips. Reuse `MeasureRuler` from the onboarding branch (M0).
- Diary: every tracking day for a date (not only the first), the "Record history" disclosure, the saved-meal receipt, and "Log meal" for a chosen day.
- Correction capture: "Add note or photo" from the meal screen goes through the Coach composer.

### M4: Settings and keeping users current (iOS #50, #176, folder backup)

**Closes:** `settings`, `profile-delete`, `folder-backup`, `update-prompts`.

- A profiles list with delete. Deleting the last profile disconnects ChatGPT and forgets `companion.lastActive`. Also add diary preferences.
- Folder backup: the user picks a folder through the Storage Access Framework, and a WorkManager periodic export writes the archive there. Keep the iOS rule: a save acknowledgement is not a sync claim, and stale data never overwrites deletions.
- Update prompts: Play In-App Updates (flexible updates, immediate ones for the minimum-version block), the `android` key in `mivuapp.com/app-config.json` (deploying it is the owner's), and Pip's What's New.
- Carried item: the "Coach AI" title at font scale 2.0.

### M5: Coach composer helpers (iOS #153, #187, #184 leftovers)

**Closes:** `coach-quick-prompts`, `coach-reply-tip`, the model-menu notes on `coach-context`.

- Rule-chosen chips (send or fill), an exact "Same/Usual {meal}" re-log through `copy_meal`, and follow-ups after a saved meal; collapse, hide and a Settings switch. Drop "See today" and "See progress".
- Pip's "Swipe right to reply." tip on up to three visits, stopping for good after the first reply, and skipped under TalkBack.
- The model menu remembers the model per account, shows model-family upgrade notices and an Undo bar.

### M6: Gluten check (iOS #199)

**Closes:** `gluten-check`. Types M1's `checks` and adds the Celiac and Gluten-free diet chips,
`diet_on`/`diet_off`, marks on the Coach card and meal screen, a hand-set mark, and Progress › More ›
Possible gluten (`get_progress` exposures).

### M7: Portions tracking (iOS #202)

**Closes:** `portions-tracking`. Types the goal `plan` and food `groups`, adds the Portions/Grams
switch, "Counts as" in the food editor, and the plan in Goals and in onboarding (on top of the M0
onboarding rework).

### M8: Pip's picks (iOS #204, needs M6 and M7)

**Closes:** `pips-picks`. Adds the read-only `suggest_options` tool and its validation and echo, types
`picks` on the Coach turn, and adds the cards, the "I had this" reply and the "What to order?" chip
(hidden for Gemini Nano, as iOS hides it for Apple Intelligence).

### M9: Pip's observations (iOS #196, #205, #206)

**Closes:** `pip-notices`, `pip-weekly-letter`, `pip-mood-widget`. Notices and the letter share
the Pip's observations switch and the on-phone rules over daily reports. Two PRs:

- **M9a, notices and letter:** a notice needs 14 logged days and shows once a day in the bubble and the morning check-in, with an offer chip. The letter covers Monday to Sunday and needs 4 logged days. It is a card on Progress until opened, then a row under More, and its share picture leaves out weight, protein and tips.
- **M9b, mood widget:** the calories widget and a new small Pip widget show six moods from the sticker poses. Updates are scheduled at each mood change for the day (an AlarmManager inexact window, or WorkManager), and usual meal times come from the last 7 days.

### M10: Time zone travel (iOS #149, #162)

**Closes:** `time-zone-travel`. Follow the phone's time zone, show the travel banner and picker, and
keep the 04:00 cutoff in the meal's zone. Review Focus 4 at the zone boundary.

### M11: Languages (iOS #132, #139, #140, #152, #168, #182)

**Closes:** `languages`, `languages-widgets`, `languages-notifications`, `languages-reports`,
`languages-es-ru`, and Pip's right-to-left gaze. `languages-siri` stays `n/a` (no Assistant intents).

- Move every remaining inline string to resources, and make lint `HardcodedText` an error.
- Hebrew with `supportsRtl` and mirrored layouts, plus Spanish and Russian from the iOS glossaries ([es](../../languages/es.md), [ru](../../languages/ru.md)). Per-app language comes from `locales_config.xml` (Android 13+).
- The morning reminder follows a language change. The PDF lays out right to left (charts and Pip are not mirrored), and the CSV starts with a byte-order mark when it has non-ASCII text.
- Pip's gaze follows a right-to-left draft's caret.

### M12: Health Connect workouts (iOS #147), only if the owner approves

**Closes:** `health-workouts`. Health Connect import, the exercise-credit rule and the overlap
warning. This adds a Play Health Connect declaration.

### M13: Skip missed and half-logged days (iOS #216)

**Closes:** `coach-skip-days`. Adds `review_days` and `skip_days`, the card to untick real days, one Undo for the whole
group, and Pip's offer. The turn's `dayReview` must survive an archive round trip; Android drops it today.

### M-final: Release gate for a Play closed test

- [ ] Run the full Android unit and connected suites once on the merged SHA, plus the minified release `ReleaseSmokeTest`.
- [ ] Refresh the [Play submission draft](../../development/play-submission.md): Data safety for feedback reports, Play review and update checks, and Health Connect if M12 is in.
- [ ] Hand the owner the physical-phone checklist: sign-in, live Coach, voice, TalkBack, widgets, notifications, Gemini Nano on a supported phone, the Drive/folder backup, and a real WhatsApp sticker import.
- [ ] The owner uploads to the closed test, then add the line to `android/play-uploads.txt`.

## Not planned

- `n/a` by design: `live-activity`, `iphone-duo`, `meal-notification-floor` (folded into M2), the Coach side pane (Duo only), and `languages-siri`.
- Owner or live checks only (no code): `chatgpt-connection`, `coach-voice`, `coach-edit-parity`, `coach-on-device`, `store-readiness`, `pip-stickers`, `siri-coach`.
- `sample-mode`: a debug flag. Propose `equivalent` for the missing debug-only paths in M-final rather than porting them.
- Pip head-turn morph, the upright stance moments (not tied to a moment on iOS either), and the `MaterialExpressiveTheme` wait: these stay in [android-carried-items.md](android-carried-items.md) under Later.
