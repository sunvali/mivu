# Google Play submission (draft)

A draft for the owner. Nothing here has been entered in Play Console, and no
terms have been accepted.

No agent creates the account, accepts terms, signs with the upload key,
uploads, fills in Console forms or publishes. Steps marked **Owner** are done by
the owner, in the owner's own accounts. Check every answer against the live
Console form before you submit; Google changes the wording of its forms.
Answers marked **owner to confirm** are the ones the code alone cannot settle.

Sources: the [Android app design](../superpowers/specs/2026-10-23-android-app-design.md)
("Path to Google Play", "Play policy requirements"), the
[milestone 9 plan](../superpowers/plans/2026-10-25-android-play-readiness.md),
the [Phase 0 record](../verification/2026-10-23-android-phase0.md) and the
[milestone 9 record](../verification/2026-10-25-android-play-readiness.md). The
iOS counterpart is [app-store-submission.md](app-store-submission.md).

## What the owner does, in order

Each step links to the text to paste or the answers to give below. Steps 1 to 4 can
wait days on other people, so start with them.

1. **Decide:** does the [plan-usage evidence](play-openai-plan-usage.md) close Phase 0
   item 1 (may a Play app use the person's ChatGPT plan)? If not, get OpenAI's written answer first.
2. **Create the Play Console account:** choose personal or organization, pay, verify your
   identity, accept the agreement, and register `com.yakov103.mivu`. A personal account made after
   13 November 2023 needs [12 testers for 14 days](#closed-test) before production.
3. **Find the testers** now (their Google account emails), if step 2 says you need 12.
4. **Prepare a ChatGPT account for Google's reviewer**, on a paid plan, without a one-time code
   ([App access](#app-access-reviewer-instructions-draft)).
5. **Publish the new text on `mivuapp.com/privacy/android`.** The live page lacks four things the
   app now does; the text is [ready to paste](#privacy-policy-text-to-add).
6. **Check** that `support@mivuapp.com` receives mail, and that a Coach reply report and a feedback
   message arrive in your inbox.
7. **Merge the Android release PR** ([#123](https://github.com/sunvali/mivu/pull/123), version 0.4.0). That creates the tag.
8. **Create the upload key, build and sign the AAB** ([release steps](#release-steps-owner) 0 to 2).
9. **Install that exact AAB on your phone and run the [phone checklist](../verification/2026-12-23-android-closed-test-readiness.md#owner-phone-checklist).**
   A Mivu you already have from Android Studio is signed with another key, so it must be uninstalled first,
   **and that deletes its diary**. Export the diary first, then restore it. Stop if one of the first five checks fails.
10. **Create the app in the Console:** name, default language English (United States), app, free.
11. **Fill in App content:** privacy policy URL, [app access](#app-access-reviewer-instructions-draft), ads, content rating,
    target audience, [Data safety](#data-safety-draft-answers), [Health apps](#health-apps-declaration-draft) and
    [the other forms](#other-console-forms-draft).
12. **Fill in the [store listing](#store-listing-draft)** and upload the icon, feature graphic and screenshots.
13. **Create the closed track:** countries, testers, upload the same AAB, enroll in Play App Signing, paste the release
    notes, then submit the [Health Connect](#health-connect-draft) form, which appears once the bundle is uploaded.
14. **Add the upload line** to `android/play-uploads.txt` and commit it (release step 5). The next build gets its version
    code from it.
15. **Send for review, read the pre-launch report,** then send the testers the opt-in link.

Decisions only you can make: personal or organization account; category; whether to keep the Gemini Nano paragraph;
whether 18+ needs the birth month and should also be checked on restore; trader status; every "owner to confirm" below.

## Done in the app

- **Consent before ChatGPT.** Settings › Coach AI › Connect ChatGPT first shows
  "Share with OpenAI?", naming the data sent ("meals, photos, messages,
  weights, workouts, goals and profile details"). Sign-in opens only after
  "Agree and Continue" (`ChatGPTConnectButton.kt`, `ConnectionScreenTest`).
- **Privacy link.** Settings › Support links `MivuLinks.PRIVACY`
  (`https://mivuapp.com/privacy/android`, the Android policy; `/privacy` is the
  iPhone one and stays as it is).
- **"Estimates, not medical advice".** In Settings, on the onboarding targets
  step and in the empty Coach screen. Onboarding refuses birth years less than
  18 years back (iOS: 13). It asks for the year only, so someone who turns 18
  later this year can pass; **owner to decide** whether to ask for the month.
  "Later" skips setup, so the gate is a safeguard inside setup; the 18+ answer
  under Target audience is what declares the audience.
- **Backup rules.** `data_extraction_rules.xml` excludes everything from cloud
  backup; device-to-device transfer carries only the diary database and files.
  ChatGPT credentials are Keystore-encrypted under `noBackupFilesDir` and never
  leave the phone (`BackupRulesTest`).
- **No debug code in release.** The proof, capture-probe and rig-preview
  activities live in `src/debug`; sample mode is a constant `false` in release
  (`ReleaseSmokeTest.releaseShipsNoDebugComponents`).
- **Report a Coach reply.** Long-press a Pip reply (or the TalkBack action) ›
  "Report reply" › pick a reason › Report. The report is saved on the phone and
  sent in the app to `https://reports.mivuapp.com/` (the mivu-infra worker,
  which emails it to the owner), so the person never leaves Mivu. If it cannot
  be sent, an email draft to `support@mivuapp.com` opens instead; without an
  email app the dialog offers "Copy address" and "Share"
  (`CoachReplyActionsTest`, `CoachReportsTest`).
- **Folder backup** goes only to a folder the person picks in Android's file picker, and leaves Health Connect
  workouts out.
- **Update and rating prompts** use Google Play's own libraries. The app also reads one public file,
  `https://mivuapp.com/app-config.json`, for an emergency minimum version; the request carries no identifier. Android reads
  only `androidMinimum`, which the file does not have, so nobody is blocked.
- **Four languages:** English, Hebrew, Spanish and Russian.
- **Target API 37**, compile SDK 37. Play requires API 36 for new apps from
  31 August 2026.
- **minSdk 31 (Android 12).** apilevels.com (read 2026-10-25) puts Android 12
  and 12L at about 9.9 % of devices, far above the 3 % cut-off. Lint runs before
  every Android push, so an unguarded Android 13 call cannot ship.
- **16 KB pages.** The release APK passes `zipalign -c -P 16`; every 64-bit
  native library is 16 KB-aligned.
- **Version code** comes from `android/play-uploads.txt` (`nextVersionCode`),
  checked by `scripts/ci/play_ledger.py`.

## Store listing (draft)

Copy follows [the App Store listing](../app-store/listing.md), with the iPhone
parts swapped for their Android counterparts. Recount after edits.

- **App name (30):** Mivu – Food Diary & Coach
- **Short description (80):** Log meals by photo or voice. No Mivu account; your diary is kept on your phone.
- **Category:** Health & Fitness (**owner to confirm**; Food & Drink is the
  alternative).
- **Contact email:** support@mivuapp.com (**Owner:** check that it receives mail).
- **Privacy policy URL:** https://mivuapp.com/privacy/android (live; **Owner:** [add the new text](#privacy-policy-text-to-add) first).
- **App icon (512 × 512):** `design-system/mivu/precision-glass/icon/android/play-icon-512.png`.
- **Feature graphic (1024 × 500):** `docs/verification/android-play/listing/feature-graphic.png` (Pip, the name and
  the App Store subtitle; rendered from HTML with headless Chrome).

**Full description (4000):**

> Mivu is a private food diary with a friendly coach. Tell it what you ate in
> your own words, take a photo, or speak, and Mivu records the meal with
> estimated calories, protein, carbs and fat. Every estimate is yours to review
> and correct.
>
> LOG THE WAY YOU TALK
> • Describe a meal in plain language: "two eggs, toast and a coffee with milk".
> • Add photos of your plate, or speak and review the text before sending.
> • Record morning weight and workouts in the same conversation.
> • Ask Coach to fix an amount or a food, and it updates your diary.
>
> SEE YOUR DAY AT A GLANCE
> • Today shows calories and macros against targets that fit you.
> • The Diary keeps every day, with photo-led meal details.
> • Progress charts your weight and intake over time.
> • Track in grams, or in portions like a dietitian's plan.
> • Two home-screen widgets: calories with Snap It and Coach one tap away, and
>   Pip, who reacts to your day.
> • Choose to read workouts from Health Connect, and earn back their calories.
> • Log from the app icon's shortcuts, a Quick Settings tile, or by sharing a
>   photo or text into Mivu.
>
> MEET PIP
> Pip, Mivu's fox companion, sets up your daily targets in about a minute and
> reacts as you log. Pip points out patterns in your diary and writes you a
> short weekly letter. Pip respects the system's Remove animations setting.
>
> EATING GLUTEN-FREE
> Pick Celiac or Gluten-free and Pip marks foods that may contain gluten. It is
> an estimate, so always check the label.
>
> PRIVATE BY DESIGN
> • No Mivu account. Your diary and photos are stored on your phone.
> • No ads, and no analytics or tracking of our own.
> • Back up to a folder you choose, or export your diary and photos to a file at
>   any time.
> • Separate diaries for separate people on one phone.
>
> AI THAT USES YOUR OWN PLAN
> Connect your ChatGPT account to estimate nutrition and chat with Coach.
> Coach needs an eligible ChatGPT plan; requests use it, and you can manage
> usage or disconnect in Settings. Mivu asks before anything is shared with OpenAI.
>
> On supported phones you can choose Gemini Nano on the phone instead of
> ChatGPT. It needs no account, but it only logs meals and changes amounts,
> with lower accuracy. Adding meals by hand works without either.
>
> Mivu speaks English, Hebrew, Spanish and Russian.
>
> Nutrition figures are estimates, not medical advice. Mivu is not a medical
> device and does not diagnose, treat, cure, or prevent any medical condition.
> Consult a healthcare professional for medical advice, diagnosis, or
> treatment.
>
> Mivu is an independent app and is not affiliated with or endorsed by OpenAI
> or Google. ChatGPT is a trademark of OpenAI, and Gemini is a trademark of
> Google.

**Owner:** the Gemini Nano paragraph describes a feature tested only with a
fake model so far (the Pixel 8 Pro and the emulator report it unavailable). Keep
it once the on-device Coach has been seen working on a supported phone;
otherwise delete it and its mention in the last line.

**Release notes (500):**

> The first Mivu for Android. Log meals by photo, text or voice, or by hand. Please try setup, a few days of logging,
> the widgets, and Backup & export. Found a problem? Settings › Send feedback.

## Screenshots

Phone screenshots at 1080 × 2160 (Play: 2 to 8 images, each side 320 to 3840 px,
the long side at most twice the short one, so the emulator's native 1080 × 2400 is
too tall). Taken on the emulator (`wm size 1080x2160`, demo-mode status bar at
9:41) with synthetic data: two weeks of meals and weights under a 2,000 kcal goal,
seeded by `ListingFixtureSeed` (`-e seedListing true`; the Coach shot adds
`-e holdCoachSeconds N`, which shows the app with a connected-looking Coach and
no sign-in). Retaken 2026-12-23
from the current app. Files in
[`docs/verification/android-play/listing/`](../verification/android-play/listing/):

1. `play-01-today.png` — Your day at a glance (Today with Pip)
2. `play-02-coach.png` — Log a meal in your own words (Saved food receipt and Pip's reply)
3. `play-03-progress.png` — See how close you land (Progress week with Pip)
4. `play-04-diary.png` — Every day, kept on your phone (Diary week)
5. `play-05-letter.png` — A letter from Pip every week
6. `play-06-setup.png` — Pip sets your targets in about a minute (Setup)

There is no widget shot: the home screen around it shows other companies' icons.

Shots 2 and 6 show "ChatGPT" as it appears in the app; the description's
non-affiliation line covers that use. They are raw captures; framing with brand teal and captions is the owner's
choice. A photo-capture shot is not included: it needs a real meal photo the
owner has rights to. The earlier 1080 × 1920 captures in `android-play/` are
superseded.

## Data safety (draft answers)

**Owner ruling (2026-10-25): declare the data sent to OpenAI as shared.** The
user-initiated-transfer exception was considered and not taken.

How the app works, from the code:
- The diary (meals, photos, weights, workouts, goals, profile, Coach chat) is
  stored only on the phone, in the app's private storage. There is no Mivu
  server for the diary and no Mivu account; the only Mivu service is the
  reply-reports worker described below.
- When the person connects ChatGPT and uses Coach, Mivu sends the turn's text
  and photos plus bounded diary context (profile, recent meals, weights,
  workouts, goal, recent Coach exchanges) to `api.openai.com` with the person's
  own ChatGPT token (`CoachContext.kt`, `ResponsesClient.kt`). Requests set
  `store: false`.
- Sign-in sends a random per-install host ID (`ext_agent_host_id`, a UUID) to
  `auth.openai.com` (`CredentialStore.hostID`, `OAuthAttempt.kt`).
- All network traffic is HTTPS. The only `http://` address is the sign-in
  callback on `127.0.0.1`, which never leaves the phone.
- With Gemini Nano chosen, Coach turns run on the phone and meals stay on the
  phone.
- Google's ML Kit GenAI SDK (`genai-prompt`) runs for every user, not only with
  Gemini Nano chosen: its init provider starts with the app, and Mivu asks it
  whether Gemini Nano is available at each launch and return
  (`MivuApplication.kt`, `MainActivity.onStart`). Google's
  [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure)
  (read 2026-11-11) says GenAI features collect device information, the app's
  package name and version, "user, device or other identifiers", per-install
  identifiers, performance metrics, input and output size, event types,
  error codes and the configured languages, for diagnostics and usage
  analytics. Meals and messages are not
  in that list.
- Two Google Play libraries run for every user, or when used. In-App Updates checks for a new version; Google says it
  collects device metadata, the app version and installed modules, encrypted and not passed to third parties
  ([source](https://developer.android.com/guide/playcore/in-app-updates#data-safety), read 2026-12-23). In-App Review
  collects only the rating and review the person writes in Google's own sheet
  ([source](https://developer.android.com/guide/playcore/in-app-review#data-safety)); in a closed test the owner sees it privately.
- No analytics, crash reporting, advertising or location SDK of Mivu's own; no
  advertising ID.

**Overview questions**

| Question | Draft answer |
|---|---|
| Does your app collect or share any of the required user data types? | Yes |
| Is all of the user data collected by your app encrypted in transit? | Yes (HTTPS only) |
| Do you provide a way for users to request that their data is deleted? | Yes: in-app deletion of each meal, photo, weight and workout; Disconnect ChatGPT; Android's Clear storage or uninstall erases everything. Mivu holds no copy elsewhere, except Coach reply reports the person chose to send, which sit in Mivu's support inbox and are deleted on request to support@mivuapp.com. **Owner to confirm** how to describe data already sent to OpenAI under the person's ChatGPT account. |
| Account creation | The app does not let users create an account. ChatGPT sign-in is OpenAI's account, so account deletion does not apply. |

**Data types** — each, except the ML Kit row, is collected and shared with
OpenAI, only when the person uses Coach with ChatGPT connected; optional (the diary works without it); for
App functionality; not used for tracking, ads, analytics or personalization by
Mivu.

| Play data type | What Mivu sends | Collected | Shared | Ephemeral | Required |
|---|---|---|---|---|---|
| Photos and videos › Photos | Meal photos attached to a Coach turn | Yes | Yes | No (**owner to confirm**: `store: false`, but OpenAI's retention applies) | Optional |
| Health and fitness › Health info | Weight entries, height, pace, calorie and macro goals, the calories and macros of logged meals, diet tags and the free-text allergy, intolerance or health notes | Yes | Yes | No (as above) | Optional |
| Personal info › Other info | Birth year and sex from the profile (**owner to confirm** against the live form; they may belong under Health info instead) | Yes | Yes | No (as above) | Optional |
| Health and fitness › Fitness info | Logged workouts (kind, minutes) | Yes | Yes | No (as above) | Optional |
| App activity › Other user-generated content | Coach messages and meal names and notes | Yes | Yes | No (as above) | Optional |
| Personal info › Name | The profile name, part of the profile in the Coach context (**owner to confirm**: it is often a nickname, but it is sent) | Yes | Yes | No (as above) | Optional |
| Device or other IDs | The random per-install `ext_agent_host_id` sent at sign-in (**owner to confirm** whether Play counts it) | Yes | Yes | No | Optional |
| App info and performance › Diagnostics, and Device or other IDs (ML Kit) | Device information, app name and version, device and per-install identifiers, performance metrics, event types, error codes and configured languages that Google's ML Kit collects whenever the app runs, for every user. Purpose: Analytics (Google states diagnostics and usage analytics only). Not shared by Mivu (**owner to confirm** the exact rows against Google's ML Kit disclosure and the live form) | Yes | No | No | Required |
| App info and performance › Diagnostics (Play In-App Updates) | Device metadata and the app version, to see whether an update exists. Purpose: App functionality. Not shared (**owner to confirm** against the live form) | Yes | No | No | Required |

**Folder backup, exports, the weekly letter and shared reports** add no row: the person picks the folder or the app they
go to. **App config** adds no row: the request carries no user data.

**Health Connect** adds no row. Workouts read from it are stored only in the
diary on the phone, and Play counts data as collected only when it leaves the
device. Mivu's code keeps them out of every request to OpenAI, feedback, reports
and folder backups; they leave the phone only in an export the person makes.
**Owner to confirm** against the live form. The Fitness info row above stays as
it is: it covers workouts the person logs by hand or through Coach.

**Not collected:** location, contacts, financial info, calendar, files and docs,
web browsing, app interactions, crash logs, advertising ID. Mivu itself collects
no diagnostics; ML Kit's are in the row above and apply to every user.

**Voice input** uses Android's system speech recognizer; Mivu receives only the
transcribed text, which then goes into the message like typed text. The audio
is handled by the phone's speech service, which may process it on its
provider's servers (on most phones, Google); Mivu never receives or stores
audio. **Owner to confirm**
that Audio › Voice or sound recordings is "not collected".

**Coach reply reports**: when the person reports a reply, its text, the
reason, their note and the app version go to Mivu's own inbox through the
reports worker (Cloudflare, a service provider). Declare App activity › Other
user-generated content as collected, not shared, optional, for App
functionality (**owner to confirm** the purpose against the live form). A
reported reply can mention the person's meals, calories or weight, so also
mark Health and fitness › Health info as collected, not shared, optional, for
this feature. The email fallback is sent by the person, from their own email
app.

**Send feedback**: when the person sends feedback from Settings › Support, the
type (bug, idea or question), their message, an optional reply email, the app
version and build, the Android version, the device model, the language and,
after a failed Coach turn, a short error code (`coach_network`,
`coach_session` or `coach_other`) go to Mivu's own inbox through the reports
worker (Cloudflare, a service provider). The form shows everything except the
message and email before sending, and never adds diary data. Declare Personal
info › Email address (only when typed), App activity › Other user-generated
content and App info and performance › Diagnostics as collected, not shared,
optional, for App functionality (**owner to confirm** against the live form).
The message can mention the person's meals, so also mark Health and fitness ›
Health info as collected, not shared, optional, for this feature. The email
fallback is sent by the person, from their own email app. The live privacy page
does not mention it yet; see [the text to add](#privacy-policy-text-to-add).

## Privacy policy: text to add

`https://mivuapp.com/privacy/android` is live (read 2026-12-23, effective 11 November 2026) and covers the diary on the
phone, camera and voice, ChatGPT, Gemini Nano, ML Kit, reply reports, deletion and age. It does **not** cover the four
parts below. **Owner:** add them, update the effective date, and publish before the build is uploaded.

> **Workouts from Health Connect.** If you turn it on in Settings, Mivu reads
> your exercise sessions and the active calories recorded around them from Health
> Connect, for about the last week and again when you open the app. We keep the
> workouts of the last 7 days and the calories burned during them, only to show your workouts in your diary and, if you choose, to add their calories
> to your daily food budget. Mivu never writes to Health Connect.
>
> These workouts are stored in your diary on your phone. They are not sent to us,
> to OpenAI or to anyone else, are not used for advertising, and are never sold.
> They are left out of folder backups. They leave your phone only if you export
> your diary yourself or move it to a new phone with Android's device transfer.
>
> You can turn this off in Mivu's Settings or remove access in Health Connect at
> any time. Workouts already in your diary stay until you delete them there,
> delete the diary or uninstall Mivu. Mivu's use of information received from
> Health Connect follows the Health Connect Permissions policy, including the
> Limited Use requirements.
>
> **Backup folder.** If you choose a backup folder, Mivu saves a copy of your diary and photos there as you log. You
> choose the folder in Android's file picker. If it belongs to a cloud service such as Google Drive, that service
> uploads and stores the copy under its own terms. Mivu cannot see it. You can choose another folder in Settings › Backup &
> export at any time, and deleting the folder stops the copies. Copies already saved stay until you delete them; deleting a profile in Mivu also deletes its copy.
>
> **Send feedback.** If you send feedback from Settings, we receive what you wrote, its type, your email address if you
> added one, the app version, your Android version, phone model and language, and a short error code if Coach had just
> failed. The form shows these details before you send. Your diary is never attached. It reaches our support inbox through the same
> Cloudflare service as reply reports, and we delete it on request to support@mivuapp.com.
>
> **Updates and ratings.** Google Play tells Mivu whether a newer version exists and shows its own rating sheet; Google
> receives device details and the app version for this. Mivu also reads a small public file from mivuapp.com to
> check that your version still works. That request contains no information about you beyond your internet address,
> which every website receives.

The page's sentence that exports happen only when you ask should then say "Exports and backups".

## Health apps declaration (draft)

- Features: nutrition and calorie tracking; weight management; activity
  (workout) logging and reading. The gluten marks are food information for people who avoid gluten, not a diagnosis.
- Not a medical device; no diagnosis, treatment or medical claims.
- Disclaimers in the app: "estimates, not medical advice" in Settings, on the
  onboarding targets step and in the empty Coach. Onboarding keeps weight-loss
  targets to a healthy BMI (not below 18.5), at most 0.75 kg a week and never
  more than 1% of body weight a week, and never below 1,200 kcal (female),
  1,500 (male) or 1,350 (sex not given); a "Pregnant or breastfeeding" choice
  keeps weight steady instead of setting a deficit; minimum age 18. Those limits apply to the targets setup
  proposes; a person can later edit their own goal to any value, by hand or
  by asking Coach.
- Health Connect: read only, two data types, off until the person turns it on. See
  [Health Connect](#health-connect-draft).
- No sensor, activity or location permissions. The camera (meal photos) and
  the microphone (voice logging through the system speech recognizer) are used only to log meals.

## Health Connect (draft)

Play asks for this in App content › Health apps, once a bundle that declares the
permissions is uploaded. **Owner:** submit it with, or before, that release;
Google reviews health permissions separately and the release waits for it.

- **Use case:** Fitness, wellness and coaching.
- **Permissions:** two, both read, both asked for together only when the person
  turns on Settings › Health Connect. Mivu writes nothing, and does not ask for
  background access, for history older than 30 days or for exercise routes.

| Permission | Justification to paste |
|---|---|
| `android.permission.health.READ_EXERCISE` | Mivu is a food diary with an optional daily calorie budget. When the person turns this on, Mivu reads the exercise sessions of the last 8 days (type, start, end and the app that recorded them; the extra day covers time zones) and lists those of the last 7 in the diary on the day they happened, so workouts recorded on a watch do not have to be typed in. |
| `android.permission.health.READ_ACTIVE_CALORIES_BURNED` | Mivu reads the active calorie records the same app wrote during each of those sessions or starting up to an hour before it, because some apps write hourly totals. It keeps only the part burned during the session. If the person chooses "Add workout calories to my budget", they are added to that day's food budget. Without this permission a workout could not earn back any budget. |

- **Where the reason is shown in the app:** the sheet before the permission
  request, and `HealthRationaleActivity`, which Android opens from the Health
  Connect permission screens and which links to the privacy policy.
- **Limited use:** the data is used only for the two features above. It is not
  sold, shared, used for ads or credit, or read by people. It is not sent to
  Coach (OpenAI) or to Mivu.
- **Storage and deletion:** on the phone, in the diary. Turning the switch off or
  removing the permission stops reading and keeps the workouts already in the
  diary; each can be deleted there, and deleting the diary, Clear storage or
  uninstalling removes them all. Android's cloud backup is off for the diary; a
  direct phone-to-phone transfer includes it.
- **If Play asks for a video:** Settings › Health Connect › turn on › Continue ›
  allow both › the workout in Progress › Workouts and on Today.

## AI-generated content (draft)

- Coach replies are generated by OpenAI models through the person's own
  ChatGPT account. The owner ruled the AI-generated content policy applies.
- In-app reporting: long-press a Pip reply (or use the TalkBack action) ›
  "Report reply" › reason and optional note › Report. The report is saved on the
  phone and sent to Mivu without leaving the app, as the policy requires; an
  email draft is only the fallback when sending fails. **Owner:** apply the
  reports worker in mivu-infra and read the inbox before release.
- Coach's instructions treat user text and retrieved content as data, keep
  replies short, and never state numbers it did not read.
- Restricted content: Coach's instructions tell it never to produce sexual,
  violent, hateful or self-harm content and to decline such requests
  (`CoachEngine.STABLE_RULES`, `CoachRestrictedContentTest`; Android only until
  the iPhone review is over). Coach can only call Mivu's food-diary tools and
  replies in a couple of short sentences. Beyond that rule Mivu adds no filter
  of its own and relies on the safeguards built into OpenAI's models; the
  on-device model only extracts foods as structured data, and Mivu words that
  reply itself (`OnDeviceInference.kt`). Reports are how a
  bad reply reaches the developer.

## Account deletion

Not applicable: Mivu creates no account. The diary is local; ChatGPT sign-in is
OpenAI's account. Data deletion: Settings › Coach AI › Disconnect ChatGPT
(deletes the stored tokens and revokes them), per-item delete in the app, and
Android Settings › Apps › Mivu › Storage › Clear storage (or uninstall). Owner
to confirm in the Console. OpenAI's sign-in page also offers sign-up, so if
the Console asks for a deletion link, give
`https://mivuapp.com/privacy/android#deleting`.

## App access (reviewer instructions, draft)

> Mivu is a private food diary. Diary data is stored only on this phone. Meal
> entry, editing, history, progress, widgets, export and reports work without
> any account.
>
> On first launch Pip's setup opens; finish it or tap Later. If you enter a
> birth year, use one at least 18 years back.
>
> Coach uses the person's own ChatGPT account. To test it: Settings › Coach AI ›
> Connect ChatGPT › Agree and Continue, then sign in to ChatGPT in the browser
> tab with the test account below. OpenAI then shows a page asking to let
> "Mivu" use the account; tap Continue. The browser returns to Mivu by itself;
> if it does not, tap "Return to Mivu". Coach AI now shows "ChatGPT connected". Open the
> Coach tab and send "two boiled eggs and a slice of toast"; Pip saves the meal
> and replies.
>
> To report an AI reply: long-press Pip's reply › Report reply › pick a reason ›
> Report. It is sent without leaving the app.
>
> Test ChatGPT account: `<email>` / `<password>`

In Console choose "All or some functionality is restricted" and add these
instructions with the account.

Settings › Health Connect works without any account; the reviewer needs a workout app that writes to Health Connect.

**Owner:** Phase 0 item 6 is still blocked. The account must be on a paid
ChatGPT plan and sign in from any country without a one-time code the reviewer
cannot receive; the owner must authorize it. The last recorded emulator sign-in
after the return-to-Mivu change ended in "Can't reach ChatGPT"
([record](../verification/2026-10-29-android-gemini-nano.md), cause not
found), so prove sign-in on the physical phone (check P1) before entering this.

## Other Console forms (draft)

- **Content rating (IARC):** reference app / utility; no violence, sexuality,
  profanity, drugs or gambling; users do not interact with each other; no
  location sharing; generated text from an AI chatbot (answer the AI question
  "yes"). **Owner to confirm** the rating the questionnaire returns.
- **Target audience:** 18 and over (owner ruling 2026-11-02: 18+ on Android,
  13+ on iOS). The [ML Kit GenAI terms](https://developers.google.com/ml-kit/genai-terms)
  bar apps "directed towards or likely to be accessed by individuals under the
  age of 18". Android onboarding refuses birth years under 18 and says "Mivu is
  for ages 18 and up" (`OnboardingScreenTest.underEighteenCannotContinue`).
  The gate covers setup only: a diary archive restored from another phone
  keeps its profile, including one made on iPhone by someone aged 13 to 17
  (**owner to decide** whether restore should check the birth year). The same
  terms ask the developer to tell users that Google processes ML Kit's
  metrics; today that is said in the Android privacy policy only (**owner to
  decide** whether to add a line in Settings › Coach AI).
  Pip, the cartoon fox, is a mascot for adults tracking calories and weight;
  nothing in the listing is addressed to children. Keep that answer ready if
  review asks about the artwork.
- **Ads:** no ads.
- **News app:** no. **Government app:** no. **Financial features:** none.
- **COVID-19 / health research:** no.
- **Advertising ID:** no. The merged release manifest has no
  `com.google.android.gms.permission.AD_ID`.
- **Package registration:** register `com.yakov103.mivu` in Console for Android
  developer verification.
- **Trader status:** **owner to confirm** against the Console page. Who must
  declare it, and for which regions, was not verified here.
- **Countries:** Israel and the United States must be included. Leave out
  China and countries under United States sanctions. Europe comes later, so
  nothing here is adapted for it yet.

## Closed test

- If the owner's developer account is a personal one created after
  13 November 2023, Play requires a closed test with at least 12 testers opted
  in for 14 continuous days before production. Testers only need Google
  accounts that opt in.
- The test starts only after the first five checks of the
  [phone checklist](../verification/2026-12-23-android-closed-test-readiness.md#owner-phone-checklist) pass. They cover Phase 0 items 2–5.
- Testers need their own ChatGPT accounts for Coach; the rest of the app works
  without one.
- Applying for production is the owner's decision after the 14 days.

## Release steps (Owner)

0. `git checkout android-v<version>` (the tag of the version PR you merged),
   with a clean tree, and note `git rev-parse HEAD` for the ledger line in
   step 5.
1. Create the upload keystore
   (`keytool -genkeypair -v -keystore <absolute path> -alias <alias> -keyalg RSA -keysize 2048 -validity 10000`;
   check the key requirements on Play's app signing page first), keep it and its passwords outside
   the repo, and set `MIVU_UPLOAD_STORE_FILE` (absolute path),
   `MIVU_UPLOAD_STORE_PASSWORD`, `MIVU_UPLOAD_KEY_ALIAS` and
   `MIVU_UPLOAD_KEY_PASSWORD` in `~/.gradle/gradle.properties`.
2. `cd android && ./gradlew :app:bundleRelease`. Without the four values the
   bundle is built unsigned, so check it before going on:
   `jarsigner -verify app/build/outputs/bundle/release/app-release.aab` must
   say "jar verified", and
   `bundletool dump config --bundle=app/build/outputs/bundle/release/app-release.aab | grep -i alignment`
   must show `PAGE_ALIGNMENT_16K`. The permission and 16 KB facts in this
   draft came from an earlier local build, so repeat them on this bundle:
   `bundletool build-apks --mode=universal`, unzip the APK, then
   `apkanalyzer manifest print` (same permissions as "Done in the app" and
   the Health section, targetSdk 37) and `zipalign -c -P 16 4` on it.
3. Install the same AAB on the phone with bundletool
   (`build-apks --connected-device`, then `install-apks`) and run the
   [phone checklist](../verification/2026-12-23-android-closed-test-readiness.md#owner-phone-checklist).
4. Upload the AAB to the internal or closed track in Play Console, and enroll
   in Play App Signing.
5. Add the ledger line `code name sha date track` to `android/play-uploads.txt`,
   run `python3 scripts/ci/play_ledger.py android/play-uploads.txt`, and commit
   it.
6. Read the pre-launch report.

## Later

- From April 2027 Play expects sign-in to be restored on a new phone. Mivu
  keeps ChatGPT credentials out of backups and transfers on purpose, so before
  then either adopt the Restore Credentials API or ask for an exemption in
  Console.
- The app targets API 37 and receives the sign-in redirect on `127.0.0.1`
  without a local-network permission. Check P1 on an Android 17 phone settles
  whether that works; Play's Local Network declaration (from 25 August 2027)
  applies only if the permission is ever added.
- Notifications are asked for when the morning reminder is turned on, and once
  after the first message shared into Mivu is saved.
