import Testing
@testable import Mivu

@Suite struct PipGestureTests {
    @Test func everyGestureIsWellFormed() {
        let all = PipGestureLibrary.all
        #expect(Set(all.map(\.name)).count == all.count)
        for gesture in all {
            #expect(gesture.duration > 0 && (gesture.loops || gesture.duration <= 3.5), "\(gesture.name) lasts \(gesture.duration)")
            #expect(gesture.beats.map(\.at) == gesture.beats.map(\.at).sorted(), "\(gesture.name) has beats out of order")
            if gesture.loops { #expect(gesture.beats.first?.pose == gesture.beats.last?.pose, "\(gesture.name) must close") }
            else if !gesture.sleeps && gesture.wakes { #expect(gesture.beats.last?.pose == PipControls(), "\(gesture.name) must end at rest") }
        }
        #expect(all.filter(\.sleeps).map(\.name) == ["curl-up"])
    }

    @Test func loopsAreOnlyForStatesThatLast() {
        for moment in [PipMoment.attentive, .thinking, .presenting(cheer: true), .presenting(cheer: false)] {
            #expect(PipGestureLibrary.gesture(for: moment).loops, "\(moment)")
        }
        #expect(PipGestureLibrary.all.filter(\.loops).count == 4)
    }

    @Test func idleBeatsMapToGestures() {
        for beat in [PipIdleScheduler.Beat.earFlick, .weightShift, .yawn, .stretch, .hugTail, .curlUp] {
            #expect(PipGestureLibrary.gesture(forIdle: beat) != nil, "\(beat)")
        }
        #expect(PipGestureLibrary.gesture(forIdle: .earFlick, asleep: true)?.wakes == false)
        for beat in [PipIdleScheduler.Beat.blink, .doubleBlink, .glance(.zero)] { #expect(PipGestureLibrary.gesture(forIdle: beat) == nil) }
    }

    /// Each tap on Progress Pip plays the next of six silly one-shots, then wraps around.
    @Test func progressTapsCycleThroughSixGestures() {
        let names = (0..<6).map { PipGestureLibrary.gesture(for: .progressTap(level: $0)).name }
        #expect(Set(names).count == 6, "\(names)")
        #expect(PipGestureLibrary.gesture(for: .progressTap(level: 6)).name == names[0])
    }

    @Test func recoveryIsNeverCheerful() {
        for beat in PipGestureLibrary.gesture(for: .recovery).beats.dropLast() {
            #expect(beat.hearts == 0 && beat.hop == 0)
            #expect(beat.pose.smileLeft == 0 && beat.pose.adore == 0 && beat.pose.blush == 0 && beat.pose.wag == 0 && beat.pose.laugh == 0)
            #expect(beat.pose.mood < 0.5 && beat.pose.worry > 0)
        }
    }

    @Test func affectionShowsHearts() {
        for moment in [PipMoment.patted, .firstMealToday, .dayComplete] {
            #expect(PipGestureLibrary.gesture(for: moment).beats.contains { $0.hearts > 0 }, "\(moment)")
        }
        // A good period is about the trend, never a prize for eating.
        #expect(PipGestureLibrary.gesture(for: .progressEntrance(cheer: true)).beats.allSatisfy { $0.hearts == 0 })
    }
}
