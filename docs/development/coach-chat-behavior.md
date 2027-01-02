# Coach chat behavior and recovery

Reviewed 2026-10-21 against the implemented Coach timeline and the approved
[design](../superpowers/specs/2026-10-18-coach-chat-history-design.md) and
[implementation plan](../superpowers/plans/2026-10-18-coach-chat-history.md);
context behavior follows the
[Coach context design](../superpowers/specs/2026-10-21-coach-context-design.md).
The production timeline is a self-sizing `UITableView` hosting SwiftUI rows
([CoachTimelineView.swift](../../ios/Mivu/Coach/CoachTimelineView.swift)); the
existing Coach view model, diary store and worker remain the owners of capture,
queries and mutations. This adds no chat service or runtime dependency.

## Timeline and history

- The latest page and each adjacent or seek page contain at most 20 exchanges.
  The resident timeline plus reserved/in-flight page capacity is at most 100
  exchanges across five pages. A request reserves capacity before it starts;
  retired work keeps consuming the same persistent window until its underlying
  read actually exits, including after invalidation.
- Scrolling toward a measured loaded edge automatically requests an available
  adjacent page. Capacity and interaction pins can defer reservation until the
  gesture settles. Available and exhausted edges have no persistent view or
  reserved height. Loading uses a transient spinner overlay; a failed edge has
  a transient retry overlay. Exhausted edges do not repeat reads.
- The existing Chat history toolbar button exposes named accessibility actions
  for available earlier/later pages and failed-page retries. They share the
  native measured-anchor request path and capacity checks with touch paging;
  ordinary activation still opens history. Named rotor-action invocation is a
  separate manual acceptance check in the verification record.
- History is a recent-first list of at most 30 distinct conversation segments
  per page. A segment is identified by its stable ID, not its displayed date;
  repeated date labels can therefore remain separate. Date filters preserve
  that identity.
- The reader opens at the latest exchange. New activity follows only while the
  reader is at the bottom. When the reader browses older content, appends and
  offscreen replies preserve the visible row and expose **Jump to latest**.
  Paging, cell updates and asynchronous photo growth retain the reader's
  ownership until intentional movement, a seek, latest jump or invalidation.
  Sending a message counts as a latest jump, wherever the reader was: "Ask Pip"
  opens an older message, and the reply must not land off screen.
- The floating **Jump to latest** control is a 48-point circular down-arrow
  with a spoken action label. It remains a native glass `UIButton` owned by
  the timeline table, so a drag on it reaches the table's pan gesture. Preserve
  the table's existing accessibility-element prefix and append the button via
  [`UIAccessibilityContainer`](https://developer.apple.com/documentation/uikit/uiaccessibilitycontainer)
  methods. Keep a target at least 44 points high and focus/reader ownership off
  the underlying exchange. Verify an actual button drag and tap, icon fit at
  normal/accessibility sizes, and reader restoration within 2 points.
- Ordinary startup, profile selection, refresh, capture and worker paths use
  bounded owner queries. They do not reconstruct a complete diary snapshot for
  the Coach timeline. Diary retains status metadata, not a separate transcript;
  opening Coach reads its first page once into the same persistent window.
- Diary-day navigation opens that exact day's first conversation, when present.
  A meal's **View conversation** action follows its persisted source-turn link,
  including when the meal was backdated. Missing chat, missing source and
  unavailable records remain distinct outcomes; the UI does not invent a link.

## Capture, camera and photos

The composer supports up to eight in-memory draft attachments. Draft text and
attachments are not accepted or durable until the user sends; process restart
does not restore an unsent draft. Camera opens directly from its own control,
with a separate existing-photos control. Capturing or picking a photo returns it
to the composer and never sends or creates food by itself. Access denial,
cancellation and interruption leave the composer usable.

Photo loading uses at most two global jobs and a 16 MiB decoded-image cache.
Rows hold references and load on demand; evicted content may be loaded again.
These limits describe the decoded cache and concurrent loader, not the peak
memory used while PhotosPicker transfers or normalizes an import.

Accepted capture freezes its submission identity, text, attachment identities,
capture instant, timezone and active-day context. If the save result is
uncertain, the app reconciles that same identity and immutable payload before
resending or clearing the composer. An accepted capture resumes through the
existing worker after relaunch. This is not a durable unsent-draft queue and does
not claim exactly-once remote inference.

## Receipts, history and corrections

Show one compact, immutable receipt for a committed food operation, styled
like Today's cards: its original status, date, each dish with its amount and
calories, the meal total, and a visible carbs/protein/fat split with gram
totals, with Review / Edit opening current record details. Per-dish grams sit
behind a native disclosure; unknown nutrient completeness and estimation labels
remain visible. A saved weigh-in shows a compact chip with its committed value. Do not repeat the
current saved meal, date or nutrition as a second block. A short notice appears
only when known receipt facts differ from the current record; unrelated revision
or capture timestamps do not count as changes. Current meal status, totals,
items and availability come from a current bounded diary read. A later edit or
deletion does not rewrite the historical receipt. Diary totals continue to
reflect the current record. Unknown nutrients remain unknown, and estimated
values remain labelled.

A new consumption statement records new intake. An explicit edit of an existing
meal changes that same meal. For a clear “one more”, “another” or “same again”
about a uniquely grounded existing meal, Coach may reuse the committed item's
food and serving as an explicitly uncertain estimate. It must resolve the same
item and serving; ambiguity about the meal, item or amount is clarified instead
of guessed. Missing weight information is never invented. A grounded edit uses
the record revision it read; a concurrent edit makes that correction stale and
requires a fresh user decision. Retries reuse the original immutable receipt and
do not increment the item twice. A later manual edit remains the current value
and does not change the earlier receipt.

An unaccepted proposal is not consumed food. Current explicit amounts, labels
and visible evidence of a different item or serving take precedence over an
earlier committed portion. Coach shows the model's short reply only when every
number in it appears in this turn's context, tool results, saved receipts or a
fresh read of the saved day, and it never claims a save without a matching
receipt or calls a review-first estimate saved. Otherwise the app writes one
short line from receipts or current diary reads. Edits that have no card (undo,
move, scale, retry, photo changes, goals and preferences) keep their app-written
sentence. Saved facts are always displayed by receipts and cards. A clarification is an
app-owned response for a typed missing detail and commits no food mutation.

Existing meal/photo estimation guidance remains in force: consider the current
photos and description together; estimate a visible serving first, then a
labelled typical serving or mixture when identified but not measurable. A
cocktail photo does not establish hidden alcohol or mixer amounts. Exact grams
or millilitres are not required when a reasonable uncertain estimate is
otherwise possible. An uncertain photo with a reasonable guess is logged as
that guess, and the reply names it and invites a correction; the `food`
question is only for photos where nothing suggests a food.

An answer to a photo turn's `food` or `portion` question fills that photo's
empty meal. The answer is the text-only turn right after the question, or a
reply to that Pip message. The answering turn is sent with that meal's photo.
When it logs food, it gets its own capture on the photo meal and the question's
capture is settled, so one meal holds the photo and the food. Later unrelated
messages never take over the old photo meal.

The bounded inference context is 14 tracking days, at most 40 eligible meals
within 24 KB and 60 KB overall. Those are diary-projection byte limits, not a
multimodal request or token limit. Omitted records can still be retrieved with
`get_meals_for_date`, `find_meals` or `get_meal`; prior photos are not replayed,
except the photo a question's answer describes.
The request stays stateless (`store: false`).

## Conversation context

- **History as messages.** The request is the stable rules developer message,
  then up to 12 recent exchanges as ordinary user/assistant messages (1 KB per
  exchange, 8 KB total), then one tail developer message (waking-day sentence,
  `replyTo` sentence, `Context: <json>` with `recentTurns` empty), then the
  current capture. An assistant message ends with a receipt line
  `[saved key=… meal=… item=…]` for meal/item receipts, so the model has real
  ids for what it saved earlier. Weight, workout and goal receipts add no line.
- **Focus.** `focus.lastChanged` is the saved meal of the current waking day
  (`context.activeDayID`) with the highest `changedRevision`: id, revision,
  name and up to 8 item names. It covers food changes only, from Coach or by
  hand. `focus.pendingQuestion` is the previous completed turn's clarification:
  kind, candidates and the original request (1 KB). `focus` is absent when both
  are empty. A reply carries `replyTo`.
- **Resolution order.** Which record a message means: explicit mention, then
  `replyTo`, then `pendingQuestion`, then `focus.lastChanged`, then the newest
  matching meal. When one wins, Coach acts. It asks only when two candidates
  tie or before deleting a whole meal. Truncated context is not ambiguity:
  Coach uses `get_meals_for_date`, or `find_meals` for an older reference,
  then `get_meal` before editing.

- **On the iPhone's own model** the same order holds, with less judgment. When
  the food is known (a food reply, or a food named in the message), a second
  small reading (`LocalFix`) returns only what changes: an amount, a share or a
  removal. The app reads calories from the text and does the arithmetic. A
  message it cannot read safely, or that asks for anything else, is declined
  with what it can do. It never falls through to `log_food`. A question gets
  today's numbers from `get_progress`.

## Clarification

`ask_clarification` may carry up to four candidates (`meal_id`, optional
`item_id`), validated against records Coach has seen. The question is stored on
the turn and shown as tappable chips ("Which one did you mean?"), on the true
latest exchange only. A chip sends its label with the matching record as the
reply target, so the next turn resumes the original request through
`pendingQuestion`. A clarification asked after a write finishes the turn with
the committed summary plus the question and adds no writes.

Deleting a whole meal first asks a `confirm` question, "Remove the whole <meal
name> meal?", with **Remove** and **Keep** (44 points; Remove is destructive).
They send "Remove it" / "Keep it" with the meal as reply target.

## Pip's picks

Before a meal, `suggest_options` (each app adds it to the shared tool contract) carries 2 to 4 options: a
name, a one-line reason with no number in it, estimated kcal, carbs,
protein and fat for one typical serving, and the gluten check and portion
groups when the person has them. When the person watches gluten (Celiac or
Gluten-free) every option must carry its check. The tool writes nothing to the diary. The app validates
the options, returns them as the tool result, so a number Pip repeats is
grounded like any other, and stores them on the turn (`picks`) in the mutation
that completes it. Like a receipt they are history: a completed turn keeps
them, a retry starts clean, and they travel with the turn through paging,
relaunch and archives with no extra read. A stored or restored turn holds at
most 4 options in 4 KB.

The cards sit under Pip's reply; each calorie figure says "About" and a line
under the cards calls them estimates for a typical serving. With a gluten mark,
or a watched diet chip, a second line tells the person to ask the kitchen;
nothing calls a dish safe. **I had this** shows on the true latest
exchange only and sends "I had <dish>" as a reply to Pip's message. The tap
then shows the latest exchange, because the first card can sit a screen above
the receipt it produces. The model
reads the option's numbers from a `[picks …]` line (1 KB) on that message, in
history and in `replyTo`, and logs it with `log_food` as an uncertain estimate
with an ordinary receipt and Undo. The card itself never changes, and the
button is never disabled while Coach works: a timeline row is not redrawn when
that ends, and a tap then only queues the message.

## Skipping missed and half-logged days

`review_days` and `skip_days` (sent by the Coach engine on iOS and Android,
outside the contract in `fixtures/coach`) let a person settle many past days at
once. The app finds the days; the model never judges one. A day is listed when nothing is logged on it, or when its food is
under half of that day's calorie target. Without a target, with a food of
unknown calories, or with unfinished input a day with food is never listed. The
period is the one the person named, the last 30 days by default and at most a
year back. Today, days before the first log and days already skipped stay out.

- `review_days` writes nothing. Its days are stored on the turn (`dayReview`)
  when the turn completes and show as a card with every day ticked; all empty
  days share one row. Unticking keeps a day. **Skip N days** is a direct diary
  edit, not a chat exchange, and leaves alone a day that changed since the list
  was made, was counted by hand, or has new food still being read; such days
  leave the card. For half a second after a skip or its Undo the card ignores
  taps, so a double tap never reverses itself. Unticked days with food are stored as `complete`, meaning the person
  said they were real, and are not offered again.
- `skip_days` is for "detect missing or half days and ignore them"
  (`only_unfinished: true`) and for dates the person names
  (`only_unfinished: false`, dates required). It skips without asking, has an
  ordinary receipt, and shows the same card in its done state. Several periods
  in one message share one card and one Undo.

Skipping sets `TrackingDay.completeness` to `untracked`. Food is never touched;
averages leave the day out. An empty day without a row gets one. Such rows are
left out of recent-day lists, the model's 14 recent days and the report. The
card keeps what each day was, so Undo, by button or by asking, restores exactly
that and removes the rows it added unless a record, a chat turn or a meal moved
away since still names them. A day changed since the skip is left as the person made it. After Undo
the list is back and can be used again.

A committed skip stays on its turn through retries, paging, relaunch and
archives. The model reads a `[skipped days key=…]` or `[days to skip shown …]`
line (1 KB) on that message.

Pip offers the list at most once a week and never skips by himself: on return
after days away, and when 3 or more of the last 14 days look half logged. Once
today's newest reply carries the card, the offer counts as answered on Today
and Coach, and the pinned morning check-in steps aside so it cannot cover the
list.

## Usual meals

The phone works out usual meals from the diary; nothing extra is stored and no
model is asked (`UsualMeals`).

- A meal is usual when a similar one was eaten at about the same time on at
  least three of the last 21 days, on two of the last seven days that have a
  meal around then, and on 30% of those days. Meals are similar when most of
  their calories come from the same foods, so an extra banana or a slightly
  different name does not hide a habit and a shared coffee does not make one.
  The version eaten on the most days is offered, the newest on a tie.
- It is offered from 90 minutes before to three hours after its usual time, on
  Today above the capture buttons and as the first chip in Coach, until
  something is eaten for it. A small drink before it does not count as the
  meal. "Hide for today" puts Today's card away; turning off **Pip's
  observations** keeps it away.
- One tap logs exactly those foods and amounts at the current time. The chat
  message, the meal and the finished reply commit in one transaction, so it
  works without a connection or a provider, and it has the ordinary receipt and
  Undo. A second tap, in either place, finds nothing to log.
- When nothing is usual, the "Same breakfast" chip still fills the message with
  yesterday's meal for the person to check and send.
- ChatGPT is told which saved meals are usual, so "log my usual breakfast"
  copies the same meal with `copy_meal`. The iPhone's own model is not told;
  there the chip and the card do it.

## Remembered foods

The person can teach Pip the calories of a food: "bread is 80 kcal per slice"
(`RememberedFood`). The list is part of the profile, so backups, exports,
imports and deleting the profile cover it, and a diary without one is stored as
before.

- Nothing is remembered without a yes. After a calorie correction the newest
  receipt asks "Use 80 kcal per slice for Bread from now on?", the food editor
  has a switch that is off, and Coach calls `remember_food` only when asked.
- The app, not the model, puts the value on a food, in one place for ChatGPT
  and the iPhone's own model (`RememberedFood.apply`, after a tool call is
  parsed). The receipt then says "Your value: 80 kcal per slice". Usual meals
  and copied meals take the value too.
- The name must be the same food word for word. Plurals and "slice of" do not
  matter in the four shipped languages; any other word or percentage makes
  another food, so "banana bread" is not bread and "1% milk" is not "3% milk".
- The amount must be countable: the same unit, or grams to kilograms and
  millilitres to spoons. "Two slices" with a value per 100 g keeps the estimate
  and does not say "Your value".
- Only calories are remembered. Protein, carbs and fat of the new estimate are
  scaled by the same factor, so they still fit the calories.
- Calories stated in the message win, and so does a nutrition label in the
  photo. Amounts, times and percentages in the message are not calories. When a
  single food is logged as one serving and the model missed the stated number,
  the app uses it; for more servings nobody can tell each from all, so the
  model's own number stays.
- Meals already logged never change. A new value replaces the old one for that
  food and way of measuring.
- Settings, **Foods Pip remembers**, lists, adds, changes and deletes them.
  Coach does the same with `get_remembered_foods`, `remember_food` and
  `forget_food`. With the iPhone's own model the app reads fixed wordings
  itself (`LocalMemoryRequest`).
- A request to ChatGPT carries only the values of foods named in that message.
  The whole list goes only when `get_remembered_foods` is called.

## Partial success

If a turn has committed receipts and a later step fails, the turn completes as
incomplete: the saved card stays, with "Couldn't finish the rest" and **Retry**.
Cancellation, a profile change and a failure with no receipt keep the ordinary
failure path. A network failure after a save also needs a **Retry** tap; it no
longer resumes by itself when connectivity returns. Retry sends the original
text with the turn as reply target ("Finish the rest" for a photo-only turn);
Coach does only what is missing, and committed receipts are never reapplied.

## Meal tools and Undo

- `scale_meal(meal_id, target_kcal, expected_revision)` multiplies every item
  quantity by target/current kcal, rounded to 2 decimals. It refuses a meal
  that is not accepted, has known kcal of 0, a stale revision, or a ratio
  outside 0.1–3. The manual equivalent is **Adjust total** on the meal detail,
  with a live preview. Both write the same "Direct meal scale" submission.
- `find_meals(query, from_date?, to_date?)` matches item names (ASCII
  case-insensitive), newest first, at most 10. Found meals are not editable
  until `get_meal` returns them.
- **Undo** appears on a food receipt card (log, append, edit, correct, scale,
  delete item), in the card's header row (its own row when the row is too
  narrow, after Review / Edit at accessibility sizes), and by asking
  (`undo_change`). A snapshot of the meal's saved
  items is stored with the receipt (`coach_undo`, not archived or restored).
  Undo restores it, or removes the meal a log created, and the card then reads
  "Undone". It is available only while the meal still matches its after-state
  fingerprint: revision, day, submission ids and photo ids. A later manual
  edit, capture, photo or move hides it; a stale request fails with a fresh-read
  error. There is no undo for deleting a whole meal (never restore over a
  deletion), nor for weight or workout receipts, review proposals, or an undo.

## Replies

Any message, the person's or Pip's, can be quoted: swipe a row right (replies
to Pip's answer, or to the person's message before an answer exists) or
long-press a message and choose Reply. Diary "Ask Pip" opens Coach with a quote
of the food, meal or day and an empty field; it never replaces a draft already
in progress. The quote sits inside the top of the field with a 44-point Cancel
reply control, and is unsent draft state like text.

The accepted `CoachReply` (target ids plus the quoted excerpt, at most 280
characters) is part of the immutable submission manifest, so reconciliation,
paging, relaunch and archives carry it unchanged. A later edit or deletion of
the quoted record does not rewrite it. Tapping the sent quote seeks the original
message or day through the ordinary seek path, or opens the current meal.

Only the turn being processed sends `replyTo` in its inference context: the
quoted message's current text and answer (1024 bytes each, read by id even
outside the 12 recent turns), or the current meal detail when it fits 8 KB, or
`unavailable`. Ordinary turns encode nothing new and the 60 KB limit holds.
Design: [Coach reply](../superpowers/specs/2026-10-21-coach-reply-design.md).

## Backups and acknowledgement

Local capture acknowledgement, committed food changes and backup-folder write
acknowledgement are separate facts. A file-provider write does not establish
remote synchronization. Keep pending errors visible and never restore stale
backup data over later captures or deletions. The bounded Coach timeline does
not reduce the completeness requirements of an explicit backup or restore.

## Evidence boundary

Current implementation and recorded evidence, including unverified device and
provider gates, are tracked in the
[Coach history verification record](../verification/2026-10-18-coach-chat-history.md)
and the [Coach context verification record](../verification/2026-10-21-coach-context.md).
