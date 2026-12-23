# App Store submission checklist

A draft for the owner. Nothing here has been entered in App Store Connect, and no
terms have been accepted. Check each answer against the current form before you
submit.

## Done in the app

- `PrivacyInfo.xcprivacy`: UserDefaults (CA92.1) and disk space (E174.1).
  Photos, health, fitness, user content, and (for Send feedback) email address
  and other diagnostic data are declared as collected for app functionality,
  linked to the user and not used for tracking.
- OpenAI sharing consent appears before connecting ChatGPT. A connection saved
  before consent stays unused until the person agrees and reconnects.
- Privacy Policy link and an "estimates, not medical advice" note in Settings.
  The same note appears on the onboarding targets step and in the empty Coach
  screen.
- Onboarding will not set a weight-loss target below BMI 18.5. Pace is at most
  0.75 kg a week, calories never go below 1200, and the minimum age is 13.
- Deleting the last local profile also disconnects ChatGPT.
- iPhone only, portrait only. `ITSAppUsesNonExemptEncryption = NO`: the app uses
  HTTPS, hashing and Keychain only.
- UI-test, sample-mode and connection diagnostic switches exist only in Debug
  builds.
- HealthKit, read-only (workouts and active energy), with background delivery.
  Health workouts stay on the iPhone. Coach, so OpenAI, never sees them or their
  calories, and folder backups (which may be in iCloud Drive) leave them out
  (5.1.3). Only an export the person makes includes them. Settings › Diary
  preferences › Apple Health turns it on.

## Still needed from the owner

1. **Publish mivuapp.com.** `MivuLinks.privacyPolicy` already points to
   `https://mivuapp.com/privacy`. The pages live in the private `mivu-site`
   repo and the hosting in `mivu-infra`; the link is dead until the domain is
   registered and both are deployed. Enter the same URL in App Store Connect.
2. **Support URL** in App Store Connect: `https://mivuapp.com/support`.
3. **OpenAI terms (5.2.2).** Mivu uses OpenAI's published plan-usage flow for
   open-source, locally hosted apps; see [the evidence below](#openai-plan-usage-evidence).
   OpenAI has not sent written permission. Apple may still ask for it.
4. **A test ChatGPT account** with an eligible plan for App Review (2.1).

## App Privacy answers (draft)

| Data type | Collected | Linked to user | Tracking | Purpose |
|---|---|---|---|---|
| Photos or Videos (meal photos) | Yes | Yes | No | App Functionality |
| Health (height, weight history, age, sex, goal, diet notes, the diet and health conditions you select, gluten marks on foods) | Yes | Yes | No | App Functionality |
| Fitness (logged workouts, workouts read from Apple Health) | Yes | Yes | No | App Functionality |
| Other User Content (meal notes, Coach messages, feedback messages you send) | Yes | Yes | No | App Functionality |
| Email Address (only if typed into Send feedback, to reply) | Yes | Yes | No | App Functionality |
| Other Diagnostic Data (app version, iOS version, device model and app language sent with feedback) | Yes | Yes | No | App Functionality |

No analytics, advertising, location, contacts or identifiers are collected.

The feedback rows are new with direct sending (Settings › Support › Send
feedback). **The owner must add Email Address and Other Diagnostic Data to the
App Privacy answers in App Store Connect before the build that sends feedback
directly is submitted.** Diary data is never part of a feedback report.

### Privacy policy paragraph (draft, for `mivu-site`)

> **Feedback you send us.** If you use Send feedback in the app, we receive the
> message you write, your email address if you choose to add one, and your app
> version, iOS version, device model and app language. We use this only to
> read and answer your report. It is delivered to our support inbox by email
> through Cloudflare and is not stored on any other Mivu server. Your diary is
> never included. To have a report deleted, write to support@mivuapp.com.

## Notes for Review (draft)

> Mivu is a private food diary. Diary data is stored only on this iPhone. Meal
> capture, editing, history, progress, backup and export all work without an
> account.
>
> Optional AI analysis uses the person's own ChatGPT account. Settings › ChatGPT
> connection › Continue with ChatGPT first shows a consent prompt naming OpenAI
> and the data sent, then opens OpenAI's sign-in. Requests go to the public
> OpenAI API with the person's token, which is stored in the Keychain. Mivu sells
> nothing and has no in-app purchases or purchase links. ChatGPT usage counts
> against the person's own plan.
>
> Mivu's source is public under AGPL-3.0 at https://github.com/sunvali/mivu and
> the app runs entirely on the device with no Mivu server. It uses OpenAI's
> published ChatGPT plan-usage flow for open-source, locally hosted apps
> (https://developers.openai.com/siwc/token-sharing-open-source): OpenAI's own
> sign-in page, a client registered by OpenAI for that person, and the documented
> request settings.
>
> Test ChatGPT account: <email> / <password>
>
> Gluten marks: Settings › Diary preferences › How you eat › Celiac or
> Gluten-free. Pip then marks each food it logs as "Contains gluten", "May
> contain gluten" or "No gluten expected". It is an AI estimate from the
> food's name and photo, with no ingredient database, and makes no safety
> claim. The note on the mark's sheet and under the chips says it is an
> estimate, not medical advice, and to check the label. The person can change
> a mark by hand on that sheet. Progress › More › Possible gluten lists the
> days with marked foods, again labelled as estimates.
>
> Nutrition figures are labelled as estimates, not medical advice. Weight-loss
> targets are limited to a healthy BMI and a moderate pace.

## Age rating (draft)

- Medical or treatment information: **Infrequent** (nutrition estimates only).
- Social media capability questions: **No**. There is no feed, messaging
  between people or user-to-user content.
- Unrestricted web access: **No**.
- AI-generated content: Coach replies are generated by the model. Answer the
  questionnaire's AI question accordingly.

## OpenAI plan usage evidence

Checked against OpenAI's docs on 2026-10-28. Plan usage is offered to
"open-source and locally hosted apps"
([overview](https://developers.openai.com/siwc/token-sharing-open-source)).
The docs say nothing about mobile apps or App Store distribution.

| OpenAI requirement | Mivu |
|---|---|
| Open-source client | Public under AGPL-3.0 at `github.com/sunvali/mivu` |
| Locally hosted, no app server | All requests go from the iPhone to `api.openai.com` |
| `client_id=dynamic_agent_client` on first sign-in, then the issued ID | `OAuthAttempt.swift` |
| Opaque `ext_agent_host_id` per host | Random `urn:uuid:` in `CredentialStore.swift` |
| `agent_name_hint` only on first registration | `OAuthAttempt.swift` |
| Documented scopes, `resource`, PKCE S256, fresh `state` and `nonce` | `OAuthAttempt.swift` |
| Loopback redirect `http://127.0.0.1:<port>/auth/callback` | `OAuthAttempt.swift` |
| Responses API with `store: false`, `stream: true` | `ResponsesClient.swift` |
| Tokens stay with the user | Stored in the Keychain; sent only to OpenAI |

## Every version update

Before review:

- Bump the version and build number. The new build must still read every
  diary, archive and backup that older versions wrote.
- Write "What's New" in plain words: one or two benefits, not a change log.
- For a feature release, add up to three short highlight lines in
  `WhatsNew.notes` (`ios/Mivu/Diary/AppUpdate.swift`), keyed by the new
  version, and translate them in every catalog language. Fix-only versions
  get none. Pip shows them once to people who updated.
- Choose **Manually release this version** and **Release update over 7-day
  phased release**.

After approval:

- Release when you can watch it. Check crashes and reviews in App Store Connect
  every day of the phased release.
- If something is broken, pause the phased release. Pausing is not a rollback,
  and anyone can still update by hand. Ship a fixed build with a higher build
  number and ask for an expedited review if the problem is serious.
- Release Android with a Play staged rollout and watch crashes and ANRs the
  same way.

## Getting people to update

- Most iPhones install updates automatically. That stays the baseline.
- **Update card and Settings row:** once a version has been on the App Store
  for 7 days, Today shows a dismissible "Mivu x.y is available" card. It shows
  once, then one more time a week after it was dismissed. Settings › Support
  shows "Update available" until the person updates.
- **Rating:** the system prompt after a saved meal (`RatingPrompt`), never on
  the first launch after an update.

### Raising the emergency minimum

Use this only when an old version is broken or unsafe. Any iOS version below
the minimum shows a full-screen "Please update Mivu" with Update and Export
only.

1. Check that the fixed version is live in every country.
2. Edit `mivu-site/public/app-config.json`, for example
   `{"ios":"1.9.1","android":"1.0.0"}`.
3. Run `aws sts get-caller-identity --profile mivu` and check that the account
   is 582169340364.
4. Run `mivu-site/deploy.sh`.
5. Open https://mivuapp.com/app-config.json and check the new value. Apps pick
   it up on their next launch or return to the app, at most once an hour.

A failed fetch never blocks anyone, and it never unblocks anyone either. To
undo a block, lower the minimum and deploy again.

Android reads the separate `androidMinimum` key, for example
`{"ios":"1.9.1","android":"1.0.0","androidMinimum":"0.4.0"}`, and blocks
nobody while it is missing. The older `android` key is not used: it was
deployed as `1.0.0` before the Android app had reached that version. Add
`androidMinimum` only when an Android version must stop working, once the
fixed one is live in Google Play for everyone.
