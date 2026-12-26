# Pip: character and motion bible

Status: live 3D motion contract, iOS since 22 December 2026 and Android since 26 December 2026. Android keeps the layered
vector rig as its fallback (see [`rig/README.md`](rig/README.md)). Identity is the orange fox in `reference.png` and `storyboard.png`: cream muzzle, chest
and tail tip, brown eyes and paws, teal scarf, big pointed ears.

## Runtime

Pip is one skinned mesh drawn by the app's own Metal shaders, posed live. There are no recorded clips.

| Piece | Job |
| --- | --- |
| `PipFigure.swift` | `PipControls`, every number he can be posed with, and `PipSkeleton`, which turns them into bones |
| `PipGesture.swift` | the words poses are written in, and the whole poses `.standing`, `.sitting`, `.peeking`, `.presenting`, `.asleep` |
| `PipGestureLibrary.swift` | every gesture, and the only mapping from app moments to gestures |
| `PipMotion.swift` | springs between the poses, plus breath, balance, eyes, ears, tail, scarf, hops and particles |
| `PipRenderer.swift`, `PipShaders.metal` | the drawing |
| `PipRigView.swift` | the view, its display link and frame rate |

Android has a port of each piece ([owners](../../../../.agents/skills/mivu-animation/SKILL.md)) and plays the same gestures. One
difference is on purpose: a few seconds after anything happens his breath settles and nothing is drawn until the next idle beat,
where iOS keeps breathing.

A gesture lists key poses. `PipMotion` draws one smooth curve through them and every control chases it on its own spring, so
parts arrive one after another and a new gesture picks up the momentum of the old one. Never key ears, tail or scarf to
follow the body: they do so by themselves.

## Stances

- **Today and setup:** sitting up, front paws together, looking at you. He waves from where he sits and stands up when a
  gesture uses both arms. His tail stays on the viewer's left, because the numbers are on his right.
- **Coach:** leaning on the composer with both paws on its edge.
- **Progress:** upright, reading glasses on, a chart card in his paw.
- **Long idle on Today:** hugs his tail, stretches on all fours, then curls up asleep.

## Performance

One draw call and no textures. 60 frames a second only while a one-shot plays, 30 at rest and in loops, 20 asleep, and
none at all when he is hidden, covered or still. The renderer loads once, away from the main thread, when the app starts;
after that every new surface shows the live Pip in its first frame.

## Acting rules

Warm and affectionate beats are welcome. Never celebrate or comment on food amounts; no confetti, points or streak
counters. Recovery is never cheerful. Eyelids do not rest half shut: over a smile that reads as sly.

| Moment | Seconds | Gesture |
| --- | ---: | --- |
| Greeting | 1.8 to 2.8 | A wave; a stretch first in the morning; sitting and soft in the evening |
| Welcome back | 2.8 | Excited steps, a leap, a wave |
| Attentive (typing) | loop | Leans in, eyes follow the text |
| Submitted | 1.0 | A quick nod |
| Thinking | loop | Paw to chin, looks up |
| Saved | 1.4 | Happy eyes and a small bounce |
| Reviewed | 1.9 | A wiggling play bow, then a cheer |
| First meal today | 2.3 | Heart eyes, three hearts |
| Day complete | 2.6 | Leap with a spin, then a cheer |
| Curious (photo added) | 1.8 | Nose out, one paw held up |
| Recovery | 2.4 | Ears down, paw on heart, calm mouth |
| Tap | 1.3 to 1.4 | Giggle, ear wiggle, wink, tail flick; quick taps end in a shake-off |
| Pat (long press) | 2.1 | Leans into the hand, tail wags, hearts |
| Progress | 1.4 to 2.2 | Opening the tab, switching range, and six silly taps |

A reaction's lifetime in `MivuMotion` must cover its gesture (tested). During recovery or processing a tap gives only an
ear twitch.

## Priority and presentation rules

policy > recovery > typing > fresh success (including affection and habit
moments) > processing > tap/pat > greeting > idle beats > rest.
Accepted submit feedback begins before its first await using a separate signal with
profile, operation and transient attempt IDs; a fresh retry gets its own attempt
and re-observing one does not replay it. Saved is emitted only after durable local
capture and queues behind the submit gesture. Feedback is deduplicated by profile,
operation (and attempt), lives 10 s (`MivuMotion.feedbackLifetime`) and only the
newest fresh success plays. Profiles never share reactions. Errors, typing,
hidden/background and policy cancel stale feedback; expired reactions do not replay.

## Policy and accessibility

`MotionPolicy` allows animation only for an eligible visible root. Reduce Motion, Low Power Mode and serious or critical
thermal state show the moment's telling pose, held still, with no display link and no timers. Pip is decorative:
`accessibilityHidden(true)`. Native text carries every status.

## Idle

He blinks and glances on his own. `PipIdleScheduler` picks a beat every 2 to 6 seconds: blink, double blink, glance, ear
flick, weight shift; yawn and stretch after 30 seconds of quiet; on Today a tail hug and then sleep after 90. Any input wakes
him.

## History

The layered Core Animation rig (October to December 2026, `pip-rig.json`) was replaced on iOS by the 3D model; git history has it.

The Lottie player and its painted-atlas pipeline (October 2026, `pip.json`, atlas,
matte and eyelid PNGs, `lottie-source/`) were removed in favour of the native rig.
That contract is preserved below and in
`docs/superpowers/specs/2026-10-17-pip-lottie-fidelity.md` and
`docs/verification/2026-10-17-*`; its caps and timings no longer apply.

<details>
<summary>Retired painted-atlas motion contract (historical)</summary>

### Motion contract

The 512×512 Lottie composition uses the illustrated source atlas through
independent image layers, masks and authored transforms. Head, ears, torso,
paws, tail and scarf move gently around grounded feet. Continuous motion keeps
Pip visibly alive without abrupt gestures: 4–5 second chest/head breathing,
grounded idle and typing paws, asymmetric ear motion, tail/scarf follow-through,
and an occasional embedded painted blink.
The blink is part of the resting loop; the presenter does not schedule a
separate idle blink timer.

| State | Duration | Acting and meaning |
| --- | ---: | --- |
| Resting | 8 s loop | Continuous quiet breathing, ear/scarf/tail motion and embedded painted blink |
| Attentive | 8 s loop | Quieter continuous motion while the user types |
| Thinking | 4 s loop | Slow, restrained movement while processing |
| Recovery | 4 s loop | Calm, explanatory movement; never a frozen frame or success signal |
| Submitted | 800 ms | Immediate ear perk, nod and paw lift; visible response targets the first 100 ms |
| Saved | 800 ms | Gentle acknowledgment after durable local capture, then resting |
| Reviewed | 1 s | Gentle review acknowledgment, then resting |
| Greeting | 1.2 s | Unhurried welcome, then resting |
| Coach | Same state timings | Seated original painting throughout; static fallback uses that same pose |

Do not animate the Lottie layer tree through UIKit view transitions: that can
blend unrelated atlas poses and flash other Pip scenes. Apply every timeline
update without UIKit view animation. Coach keeps the same seated rig through
neutral joins, with no artwork dissolve. Submitted uses an explicit 80 ms
snapshot bridge on both surfaces; other Today pose changes use 350 ms. Surface
changes use the native tab transition and do not fade artwork across surfaces.
The 350 ms native focus and keyboard sizing animation remains separate from
character rendering. Saving and navigation never wait for character animation.
Accepted submit feedback begins before its first await using a separate signal
with profile ID, operation ID, transient attempt ID and acceptance time. A fresh
accepted retry gets its own attempt; re-observing an attempt does not replay it.
Saved feedback is emitted after durable capture and queues behind the submit gesture; data work never waits.
Error, typing, hidden/background and Reduce
Motion cancel stale feedback. Saved means durable local capture only. Cold load
can outlast the 800 ms submitted marker; expired reactions do not replay. Recovery
is not a success state.

### Lifecycle and accessibility

Only an eligible visible root may play. Stop playback when hidden, covered, in
the background, under Reduce Motion, in Low Power Mode, or at serious or critical
thermal state. Show the matching static pose when animation is stopped or
unavailable. VoiceOver ignores decorative art; native status text carries
meaning. Preserve native controls, keyboard behavior and scrolling, and never
communicate saved or error status through color or motion alone.

### Current source QA and validation status

At 88 pt Coach, source QA measured submitted face 2.507 pt/paw tip 1.687 pt
and saved face 2.474 pt/chest 2.214 pt. Today breathing is unchanged. These are not measured iPhone FPS. Coach
shares one painted rig; JSON fell from 162 layers / 976,470 bytes to 110 /
710,323 bytes (SHA-256 `5a39809af6996b9a4c8eb6dc6a21776c90bf192de3071b35eeb75ac4dd54b06d`).
Original PNG and fallback bytes are unchanged. Current motion-pass counts and revision boundaries are recorded in
`docs/verification/2026-10-17-pip-idle-and-coach.md`. The following results are historical baseline
evidence only.

### Historical baseline validation

Simulator motion and reference checks passed. Final native source `c0623c3`
passed 523 tests with 0 failures and 1 expected interactive sign-in skip;
the isolated cold-load regression/lifecycle run passed 47 checks, and the final
light/dark capture journey passed after that fix. The complete UI suite passed
37 tests with 0 failures/skips at `6707440`, before the isolated cold-load change.
The private draft is [#17](https://github.com/yakov103/mivu/pull/17). Physical
frame pacing, energy, thermals and manual phone acceptance remain pending.

</details>
