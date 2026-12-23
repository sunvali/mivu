import Foundation

/// Every gesture Pip knows. To add one, append an entry to `all` (and, for an app event, a case in `gesture(for:)`);
/// the validation tests and the debug preview pick it up automatically.
enum PipGestureLibrary {
    static let all: [PipGesture] = [
        // MARK: Greetings
        PipGesture("greeting") {
            $0.at(0.18) { $0.crouch(0.8); $0.face(0); $0.smile(0.3); $0.gaze(0, 0) }
            $0.at(0.46, hop: 0.10) { wave(&$0, paw: 24); $0.tall(0.7); $0.wide = 0.4; $0.brows(0.04) }
            $0.at(0.64) { wave(&$0, paw: -26); $0.tilt = 15 }
            $0.at(0.82) { wave(&$0, paw: 26); $0.tilt = 10; $0.smile(0.4) }
            $0.at(1.00) { wave(&$0, paw: -26); $0.tilt = 15; $0.smile(1); $0.wag = 0.7 }
            $0.at(1.18) { wave(&$0, paw: 18); $0.smile(1); $0.mouthOpen = 0.6; $0.wag = 0.7 }
            $0.settle(at: 1.8)
        },
        // The long bow of a fox who just got up, and then the wave.
        PipGesture("greeting-morning") {
            $0.at(0.24) { drowsy(&$0); $0.lids(1); $0.y = -0.08; $0.nod = 10; $0.brows(-0.02) }
            $0.at(0.70) { bow(&$0) }
            $0.at(1.05) { bow(&$0); $0.mouthOpen = 0.9; $0.round = 0.4; $0.tailLift = 19 }
            $0.at(1.34) { $0.crouch(0.7); $0.face(6); $0.lids(0.15) }
            $0.at(1.60, hop: 0.10) { wave(&$0, paw: 24); $0.tall(0.6); $0.brows(0.04) }
            $0.at(1.78) { wave(&$0, paw: -26); $0.tilt = 15; $0.smile(0.5) }
            $0.at(1.96) { wave(&$0, paw: 20); $0.smile(1) }
            $0.settle(at: 2.4)
        },
        PipGesture("greeting-evening") {
            $0.at(0.55) { $0 = .sitting; drowsy(&$0); $0.lids(0.4); $0.nod = 7; $0.gaze(0, -0.2) }
            $0.at(0.80) { $0 = .sitting; drowsy(&$0); $0.lids(1); $0.nod = 9 }
            $0.at(1.10) { softWave(&$0, paw: 20) }
            $0.at(1.38) { softWave(&$0, paw: -20); $0.tilt = 12 }
            $0.at(1.66) { softWave(&$0, paw: 18); $0.tilt = 9 }
            $0.at(1.94) { softWave(&$0, paw: -8); $0.tilt = 12 }
            $0.at(2.25) { $0 = .sitting; drowsy(&$0); $0.smile(1); $0.nod = 5 }
            $0.settle(at: 2.8)
        },
        // Can it be? It is!
        PipGesture("welcome-back") {
            $0.at(0.14) { stunned(&$0) }
            $0.at(0.40) { stunned(&$0); $0.nod = -8; $0.y = 0.05; $0.earLeft = 20 }
            for (i, at) in [0.54, 0.66, 0.78, 0.90].enumerated() { $0.at(at) { dance(&$0, i % 2 == 0 ? .left : .right) } }
            $0.at(1.04) { $0.crouch(1.2); $0.face(4); $0.gaze(0, 0); $0.smile(0.4); $0.wag = 1 }
            $0.at(1.28, hop: 0.34) { cheer(&$0); $0.wag = 1 }
            $0.at(1.54) { cheer(&$0); $0.y = -0.16; $0.wag = 1; $0.tilt = 6 }
            $0.at(1.80) { wave(&$0, paw: 26); $0.smile(1); $0.blush = 1; $0.wag = 0.8 }
            $0.at(1.98) { wave(&$0, paw: -26); $0.smile(1); $0.blush = 1; $0.wag = 0.8 }
            $0.at(2.16) { wave(&$0, paw: 22); $0.smile(1); $0.blush = 1; $0.wag = 0.5 }
            $0.settle(at: 2.8)
        },

        // MARK: Loops
        // Leaning in while the person types: `look(at:)` moves the eyes along the text.
        PipGesture("attentive", loops: true) {
            $0.at(0.35) { listen(&$0); $0.tilt = -10 }
            $0.at(2.10) { listen(&$0); $0.tilt = -7; $0.earRight = 16; $0.x = 0.08 }
            $0.at(3.60, blinks: true) { listen(&$0); $0.tilt = 9; $0.earLeft = 16; $0.x = -0.04 }
            $0.at(5.20) { listen(&$0); $0.tilt = -10 }
        },
        // Paw on chin; the eyes search one side, then the other, then he has an idea and loses it.
        PipGesture("thinking", loops: true) {
            $0.at(0.42) { ponder(&$0); $0.gaze(0.8, 0.8) }
            $0.at(1.15) { ponder(&$0); $0.gaze(0.7, 0.9); $0.tilt = 13; $0.browLeft = 0.06; $0.tailYaw = 62 }
            $0.at(1.55, blinks: true) { ponder(&$0); $0.gaze(-0.2, 0.4); $0.yaw = 2 }
            $0.at(1.95) { ponder(&$0); $0.gaze(-0.9, 0.8); $0.yaw = -22; $0.turn = 6; $0.tilt = 2; $0.tailYaw = 92 }
            $0.at(2.75) { ponder(&$0); $0.gaze(-0.8, 0.9); $0.yaw = -24; $0.turn = 6; $0.tilt = -2; $0.browRight = 0.07; $0.tailYaw = 66; $0.toeLeft = 22 }
            $0.at(3.10) { ponder(&$0); $0.gaze(0, -0.3); $0.lids(0.35); $0.nod = 9; $0.yaw = 2 }
            $0.at(3.60) { ponder(&$0); $0.gaze(0.8, 0.8) }
        },
        // Reading his own chart and rather pleased with it.
        PipGesture("presenting-cheer", loops: true) {
            $0.at(0.40) { readCard(&$0); $0.mouthOpen = 0.35 }
            $0.at(1.40) { readCard(&$0); $0.gaze(0.9, -0.4); $0.brows(0.04); $0.tailYaw = 58; $0.x = 0.08 }
            $0.at(1.95, blinks: true) { $0.face(0); $0.gaze(0, 0); $0.mouthOpen = 0.45; $0.brows(0.04); $0.tilt = 7 }
            $0.at(2.90) { $0.face(-3); $0.gaze(0, 0); $0.smile(1); $0.mouthOpen = 0.35; $0.tilt = 9; $0.tailYaw = 98 }
            $0.at(3.70) { readCard(&$0) }
        },
        PipGesture("presenting-calm", loops: true) {
            $0.at(0.50) { readCard(&$0) }
            $0.at(1.90) { readCard(&$0); $0.gaze(0.9, -0.4); $0.x = 0.06 }
            $0.at(2.50, blinks: true) { $0.face(2); $0.gaze(0, 0); $0.tilt = 5 }
            $0.at(3.80) { $0.face(0); $0.gaze(0, 0); $0.tilt = 6; $0.smile(0.25) }
            $0.at(4.60) { readCard(&$0) }
        },

        // MARK: Feedback
        PipGesture("submitted") {
            $0.at(0.14) { $0.nod = -9; $0.brows(0.06); $0.wide = 0.4; $0.ears(12); $0.y = 0.04; $0.liftRight = 0.22 }
            $0.at(0.32) { $0.nod = 16; $0.lids(1); $0.y = -0.12; $0.stretch = -0.03 }
            $0.at(0.54) { $0.nod = -6; $0.brows(0.04); $0.smile(1); $0.mouthOpen = 0.35; $0.stretch = 0.03; $0.wag = 0.7 }
            $0.settle(at: 1.0)
        },
        // Got it: a nod with his eyes shut, then up with an open paw.
        PipGesture("saved") {
            $0.at(0.20) { $0.nod = 16; $0.lids(1); $0.y = -0.12; $0.stretch = -0.03 }
            $0.at(0.50, hop: 0.08) { offer(&$0); $0.tall(0.5); $0.mouthOpen = 0.4; $0.wag = 0.6 }
            $0.at(0.86) { offer(&$0); $0.tilt = -13; $0.wag = 0.6 }
            $0.settle(at: 1.4)
        },
        // The answer is ready: down like a pup who wants to play, and up with both paws in the air.
        PipGesture("reviewed") {
            $0.at(0.22) { playBow(&$0) }
            $0.at(0.54) { playBow(&$0); $0.wag = 1; $0.y = -0.36; $0.brows(0.04) }
            $0.at(0.80, hop: 0.24) { cheer(&$0); $0.tall(1); $0.blush = 0.6; $0.wag = 1 }
            $0.at(1.12) { cheer(&$0); $0.y = -0.06; $0.mouthOpen = 0.8; $0.blush = 0.8; $0.tilt = 8; $0.wag = 1 }
            $0.at(1.44) { $0.smile(1); $0.tilt = 6; $0.y = -0.05; $0.blush = 0.5; $0.wag = 0.8 }
            $0.settle(at: 1.9)
        },
        // Never cheerful: he tilts his head, opens a paw and waits with you.
        PipGesture("recovery") {
            $0.at(0.30) { sorry(&$0); $0.arm(.left, 60, fore: 50, reach: 0.7, open: 0.6) }
            $0.at(0.72) { sorry(&$0) }
            $0.at(1.15, blinks: true) { sorry(&$0); $0.tilt = 13 }
            $0.at(1.70) { sorry(&$0); $0.mood = 0.2; $0.tilt = 10 }
            $0.settle(at: 2.4)
        },

        // MARK: Affection and habits
        PipGesture("first-meal-today") {
            $0.at(0.14) { stunned(&$0); $0.mouthOpen = 0.15 }
            for (i, at) in [0.28, 0.39, 0.50].enumerated() { $0.at(at) { dance(&$0, i % 2 == 0 ? .right : .left) } }
            $0.at(0.62) { $0.crouch(0.8); $0.face(6); $0.wide = 0.6; $0.gaze(0, 0) }
            $0.at(0.86, hop: 0.18, hearts: 2) { adore(&$0); $0.tall(0.7); $0.wag = 0.8 }
            $0.at(1.14) { adore(&$0); $0.tilt = 11; $0.x = 0.10; $0.wag = 0.8 }
            $0.at(1.44, hearts: 1) { adore(&$0); $0.tilt = -11; $0.x = -0.10; $0.wag = 0.8 }
            $0.at(1.74) { adore(&$0); $0.adore = 0; $0.smile(1); $0.tilt = 7; $0.wag = 0.5 }
            $0.settle(at: 2.3)
        },
        // Round and round he goes: a leap with a whole turn in it, and one more hop because once is not enough.
        PipGesture("day-complete") {
            $0.at(0.24) { $0.crouch(1.3); $0.face(-6); $0.twist = -24; $0.smile(0.3); $0.gaze(0, 0) }
            $0.at(0.80, hop: 0.62, spin: 1, hearts: 2) { cheer(&$0); $0.tall(0.6); $0.plant(0.4) }
            $0.at(1.02) { cheer(&$0); $0.plant(1); $0.y = -0.22; $0.tilt = 8; $0.wag = 1 }
            $0.at(1.30, hop: 0.24, hearts: 1) { cheer(&$0); $0.plant(1); $0.tilt = -10; $0.wag = 1 }
            $0.at(1.58) { cheer(&$0); $0.plant(0.8); $0.y = -0.12; $0.tilt = -7; $0.wag = 1 }
            $0.at(1.90) { hug(&$0); $0.tilt = 9; $0.y = -0.05; $0.wag = 0.6 }
            $0.settle(at: 2.6)
        },
        PipGesture("curious") {
            $0.at(0.16) { $0.gaze(1, -0.1); $0.yaw = 30; $0.ears(18); $0.wide = 0.5; $0.brows(0.05) }
            $0.at(0.46) { sniff(&$0); $0.liftLeft = 0.46 }
            $0.at(0.62) { sniff(&$0); $0.liftLeft = 0.50; $0.nod = 3 }
            $0.at(0.76) { sniff(&$0); $0.liftLeft = 0.50; $0.nod = 10 }
            $0.at(0.90) { sniff(&$0); $0.liftLeft = 0.50; $0.nod = 4 }
            $0.at(1.26) { $0.face(6); $0.gaze(0, 0); $0.tilt = 14; $0.wide = 0.5; $0.earLeft = 16; $0.earRight = -6; $0.liftLeft = 0.44; $0.mouthOpen = 0.15 }
            $0.settle(at: 1.8)
        },
        // Leans into the hand and melts, away from the number beside him on Today.
        PipGesture("patted") {
            $0.at(0.18) { patted(&$0); $0.tilt = 4 }
            $0.at(0.50, hearts: 1) { patted(&$0); $0.tilt = -15; $0.x = -0.12; $0.wag = 0.7 }
            $0.at(0.82) { patted(&$0); $0.tilt = -5; $0.x = -0.04; $0.wag = 0.9 }
            $0.at(1.14, hearts: 1) { patted(&$0); $0.tilt = -16; $0.x = -0.12; $0.wag = 0.9 }
            $0.at(1.46) { patted(&$0); $0.tilt = -8; $0.wag = 0.6 }
            $0.settle(at: 2.1)
        },

        // MARK: Taps
        PipGesture("tap-giggle") {
            $0.at(0.16) { tickled(&$0); $0.crouch(0.6) }
            $0.at(0.44) { tickled(&$0); $0.nod = -6; $0.roll = 4; $0.tilt = 8 }
            $0.at(0.72) { tickled(&$0); $0.crouch(0.3); $0.roll = -4; $0.tilt = -7 }
            $0.at(0.94) { tickled(&$0); $0.laugh = 0.3; $0.mouthOpen = 0.5 }
            $0.settle(at: 1.4)
        },
        PipGesture("tap-ear-wiggle") {
            $0.at(0.12) { $0.earLeft = 26; $0.earRight = -24; $0.gaze(-0.6, 0.8); $0.brows(0.04); $0.yaw = -1 }
            $0.at(0.28) { $0.earLeft = -24; $0.earRight = 26; $0.gaze(0.6, 0.8); $0.brows(0.04); $0.yaw = 5 }
            $0.at(0.44) { $0.earLeft = 26; $0.earRight = -24; $0.gaze(-0.6, 0.8); $0.mouthOpen = 0.2; $0.yaw = -1 }
            $0.at(0.60) { $0.earLeft = -20; $0.earRight = 26; $0.gaze(0.5, 0.6); $0.mouthOpen = 0.3; $0.yaw = 5 }
            $0.at(0.80) { $0.ears(14); $0.smile(1); $0.mouthOpen = 0.45; $0.tilt = 8 }
            $0.settle(at: 1.3)
        },
        PipGesture("tap-wink") {
            $0.at(0.16) { $0.crouch(0.4); $0.face(-4); $0.smile(0.2); $0.gaze(0, 0) }
            $0.at(0.42) { wink(&$0) }
            $0.at(0.80) { wink(&$0); $0.tilt = 15; $0.reachLeft = 0.86 }
            $0.settle(at: 1.4)
        },
        // Looks back at his own tail, which has ideas of its own.
        PipGesture("tap-tail-flick") {
            $0.at(0.16) { $0.tailYaw = 108; $0.gaze(-1, -0.2); $0.yaw = -14; $0.wide = 0.5; $0.earLeft = 16 }
            $0.at(0.40) { $0.tailYaw = 48; $0.tailLift = 30; $0.gaze(-1, -0.1); $0.yaw = -52; $0.wide = 0.8; $0.round = 1; $0.mouthOpen = 0.18; $0.twist = -10 }
            $0.at(0.66) { $0.tailYaw = 104; $0.tailLift = 4; $0.gaze(-1, -0.2); $0.yaw = -52; $0.wide = 0.5; $0.brows(0.07); $0.tilt = -8; $0.twist = -10 }
            $0.at(0.94) { $0.tailYaw = 60; $0.gaze(0, 0); $0.yaw = 6; $0.smile(1); $0.mouthOpen = 0.45; $0.tilt = 9 }
            $0.settle(at: 1.4)
        },
        PipGesture("shake-off") {
            $0.at(0.16) { $0.crouch(0.6); $0.lids(1) }
            $0.at(0.27) { shake(&$0, 1) }
            $0.at(0.38) { shake(&$0, -1) }
            $0.at(0.49) { shake(&$0, 1) }
            $0.at(0.60) { shake(&$0, -0.9) }
            $0.at(0.71) { shake(&$0, 0.6) }
            $0.at(0.94) { $0.yaw = 6; $0.gaze(0, 0); $0.wide = 0.4; $0.brows(0.05); $0.y = 0.05; $0.mouthOpen = 0.15; $0.ears(10) }
            $0.settle(at: 1.4)
        },
        PipGesture("ear-twitch") {
            $0.at(0.07) { $0.earRight = 24 }
            $0.at(0.16) { $0.earRight = -12 }
            $0.settle(at: 0.36)
        },

        // MARK: Progress
        PipGesture("progress-entrance") {
            $0.at(0.18) { $0.crouch(0.8); $0.face(-6) }
            $0.at(0.44, hop: 0.14) { $0.tall(0.8); $0.brows(0.05); $0.mouthOpen = 0.4; $0.armRight = 92; $0.reachRight = 0.84 }
            $0.at(0.86) { readCard(&$0) }
            $0.at(1.36) { readCard(&$0); $0.brows(0.04) }
            $0.settle(at: 2.0)
        },
        // On an on-track period he is happy about the trend. No hearts or points: it is not about the food.
        PipGesture("progress-entrance-cheer") {
            $0.at(0.20) { $0.crouch(1); $0.face(-4) }
            $0.at(0.50, hop: 0.28) { hooray(&$0); $0.tall(0.9); $0.mouthOpen = 1 }
            $0.at(0.86) { hooray(&$0); $0.tilt = 9; $0.wag = 1 }
            $0.at(1.28) { readCard(&$0); $0.mouthOpen = 0.35 }
            $0.at(1.66) { readCard(&$0) }
            $0.settle(at: 2.2)
        },
        PipGesture("progress-range") {
            $0.at(0.14) { $0.wide = 0.8; $0.ears(17); $0.gaze(1, 0); $0.brows(0.06); $0.yaw = 30 }
            $0.at(0.52) { readCard(&$0); $0.mouthOpen = 0.14 }
            $0.at(0.88, blinks: true) { readCard(&$0); $0.nod = 11 }
            $0.settle(at: 1.4)
        },
        // Taps on Progress Pip: six silly one-shots, one per tap, in turn.
        PipGesture("progress-tap-boing") {
            $0.at(0.16) { $0.crouch(1.3); $0.smile(1) }
            $0.at(0.44, hop: 0.48) { $0.tall(1); $0.wide = 1; $0.mouthOpen = 0.9; $0.arm(.left, 124, reach: 1.05, open: 1) }
            $0.at(0.78) { $0.crouch(0.9); $0.wide = 0.6; $0.round = 1; $0.mouthOpen = 0.3 }
            $0.at(1.02, hop: 0.18) { $0.tall(0.6); $0.smile(1); $0.mouthOpen = 0.7; $0.arm(.left, 90, reach: 0.95, open: 1) }
            $0.settle(at: 1.7)
        },
        PipGesture("progress-tap-dizzy") {
            $0.at(0.22) { dizzy(&$0, 1) }
            $0.at(0.48) { dizzy(&$0, -1) }
            $0.at(0.74) { dizzy(&$0, 0.8) }
            $0.at(1.00) { dizzy(&$0, -0.5) }
            $0.at(1.24) { $0.face(0); $0.gaze(0, 0); $0.wide = 0.8; $0.brows(0.07); $0.ears(16); $0.stretch = 0.03 }
            $0.at(1.46) { $0.face(4); $0.gaze(0, 0); $0.smile(1); $0.mouthOpen = 0.7; $0.laugh = 0.7; $0.tilt = 7 }
            $0.settle(at: 1.9)
        },
        PipGesture("progress-tap-tail-chase") {
            $0.at(0.20) { $0.crouch(0.6); $0.yaw = -46; $0.gaze(-1, -0.2); $0.wide = 0.6; $0.tailYaw = 60; $0.twist = -16; $0.ears(12) }
            $0.at(0.78, hop: 0.10, spin: -1) { $0.yaw = -46; $0.gaze(-1, -0.2); $0.wide = 0.8; $0.round = 1; $0.mouthOpen = 0.3; $0.arm(.left, 84, fore: 20, reach: 1.05, open: 1) }
            $0.at(1.08) { $0.face(-4); $0.gaze(0, 0); $0.y = -0.14; $0.roll = 5; $0.tilt = 12; $0.tailYaw = 100; $0.wide = 0.6 }
            $0.at(1.36) { $0.face(4); $0.gaze(0, 0); $0.smile(1); $0.blush = 1; $0.mouthOpen = 0.8; $0.tilt = -8; $0.laugh = 0.8 }
            $0.settle(at: 1.9)
        },
        PipGesture("progress-tap-heart-eyes") {
            $0.at(0.14) { $0.wide = 0.8; $0.face(2); $0.brows(0.06); $0.gaze(0, 0) }
            $0.at(0.38, hearts: 1) { smitten(&$0); $0.mouthOpen = 0.8; $0.tall(0.4) }
            $0.at(0.80) { smitten(&$0); $0.tilt = 13; $0.x = 0.10; $0.wag = 0.8 }
            $0.at(1.18) { smitten(&$0); $0.tilt = -11; $0.x = -0.08; $0.wag = 0.8 }
            $0.settle(at: 1.8)
        },
        PipGesture("progress-tap-surprise") {
            $0.at(0.10) { stunned(&$0); $0.y = -0.12; $0.stretch = -0.04 }
            $0.at(0.34, hop: 0.26) { stunned(&$0); $0.tall(0.8); $0.arm(.left, 100, reach: 0.9, open: 1) }
            $0.at(0.76) { readCard(&$0); $0.wide = 0.4 }
            $0.at(1.10) { $0.face(2); $0.gaze(0, 0); $0.smile(1); $0.mouthOpen = 0.7; $0.tilt = 8; $0.laugh = 0.7 }
            $0.settle(at: 1.7)
        },
        // Taps the card with the other paw: this one, look.
        PipGesture("progress-tap-sign-tap") {
            $0.at(0.26) { point(&$0, 0.98) }
            $0.at(0.42) { point(&$0, 1.14) }
            $0.at(0.56) { point(&$0, 0.98) }
            $0.at(0.72) { point(&$0, 1.14) }
            $0.at(1.06) { $0.face(0); $0.gaze(0, 0); $0.smile(1); $0.mouthOpen = 0.55; $0.tilt = 9 }
            $0.settle(at: 1.6)
        },

        // MARK: Idle beats (see PipIdleScheduler); blinks and glances use the rig's own blink and look
        PipGesture("idle-ear-flick") {
            $0.at(0.07) { $0.earLeft = 24 }
            $0.at(0.16) { $0.earLeft = -12; $0.tilt = -3 }
            $0.settle(at: 0.42)
        },
        // The ear flick for a sleeping Pip: the eyes never open.
        PipGesture("asleep-ear-flick", wakes: false) {
            $0.at(0.07) { $0 = .asleep; $0.earLeft = 10 }
            $0.at(0.16) { $0 = .asleep; $0.earLeft = -24 }
            $0.settle(at: 0.42)
        },
        // Shifts his weight and has a look at the other side of the room.
        PipGesture("idle-weight-shift") {
            $0.at(0.40) { $0.gaze(-0.9, 0); $0.yaw = -18; $0.x = 0.07; $0.roll = 1.5; $0.earLeft = 12 }
            $0.at(0.62) { $0.gaze(-0.9, 0); $0.yaw = -26; $0.x = 0.08; $0.liftLeft = 0.16; $0.earLeft = 12 }
            $0.at(0.90) { $0.gaze(-0.7, 0.1); $0.yaw = -34; $0.turn = 8; $0.x = -0.10; $0.y = -0.03; $0.tilt = -6; $0.tailYaw = 92 }
            $0.at(2.30, blinks: true) { $0.gaze(-0.6, 0.2); $0.yaw = -30; $0.turn = 8; $0.x = -0.10; $0.tilt = 5; $0.tailYaw = 62 }
            $0.at(2.62) { $0.gaze(0.4, 0); $0.yaw = 4; $0.liftLeft = 0.14; $0.x = 0.04 }
            $0.settle(at: 3.1)
        },
        PipGesture("idle-yawn") {
            $0.at(0.40) { $0 = .sitting; drowsy(&$0); $0.lids(0.45); $0.nod = 5; $0.ears(-8) }
            $0.at(1.00) { $0 = .sitting; yawn(&$0) }
            $0.at(1.65) { $0 = .sitting; yawn(&$0); $0.nod = -20; $0.stretch = 0.05; $0.mouthOpen = 1 }
            $0.at(2.05) { $0 = .sitting; drowsy(&$0); $0.lids(1); $0.nod = 8; $0.mouthOpen = 0.1 }
            $0.at(2.40, blinks: true) { $0 = .sitting; $0.lids(0.2) }
            $0.settle(at: 3.0)
        },
        // The long bow of a fox who has been standing around: chest down, tail up, a yawn at the bottom of it.
        PipGesture("idle-stretch") {
            $0.at(0.35) { $0 = .standing; $0.lids(0.3) }
            $0.at(1.00) { bow(&$0) }
            $0.at(1.70) { bow(&$0); $0.mouthOpen = 0.9; $0.round = 0.4; $0.tailLift = 23 }
            $0.at(2.20) { $0 = .standing; $0.y = -0.10; $0.z = 0; $0.pitch = 28; $0.nod = -14; $0.smile(1); $0.tailLift = 7 }
            $0.settle(at: 2.9)
        },
        // Sits down, pulls the tail round and has a moment with it.
        PipGesture("idle-hug-tail") {
            $0.at(0.55) { $0 = .sitting; $0.gaze(-1, -0.4); $0.yaw = -16; $0.tailLift = 6 }
            $0.at(1.20) { cuddle(&$0); $0.tilt = -10 }
            $0.at(1.80) { cuddle(&$0); $0.tilt = -15; $0.nod = 16 }
            $0.at(2.40) { cuddle(&$0); $0.tilt = -11 }
            $0.settle(at: 3.2)
        },
        // Sits, nods off, catches himself, gives in and curls up.
        PipGesture("curl-up", sleeps: true) {
            $0.at(0.60) { $0 = .sitting; drowsy(&$0); $0.lids(0.45); $0.nod = 6; $0.ears(-8) }
            $0.at(1.25) { $0 = .sitting; drowsy(&$0); $0.lids(1); $0.nod = 22; $0.ears(-16); $0.tilt = 7 }
            $0.at(1.48) { $0 = .sitting; drowsy(&$0); $0.lids(0.15); $0.nod = -2; $0.ears(8); $0.brows(0.05) }
            $0.at(2.00) { $0 = .sitting; drowsy(&$0); $0.lids(1); $0.nod = 10; $0.ears(-8); $0.mouthOpen = 0.12; $0.round = 1 }
            $0.at(2.90) { $0 = .asleep }
        },
        PipGesture("wake") {
            $0.at(0.25) { $0 = .asleep; $0.lids(0.5); $0.worry = 0.2; $0.nod = -4; $0.ears(6) }
            $0.at(0.70) { $0 = .sitting; $0.lids(0.3); $0.ears(10); $0.gaze(0, 0) }
            $0.at(1.00) { $0.y = 0.06; $0.wide = 0.4; $0.brows(0.05); $0.gaze(0, 0); $0.stretch = 0.04; $0.ears(12) }
            $0.settle(at: 1.5)
        },
    ]

    // MARK: - Shared poses

    /// The hero pose: turned to his own right on two legs, paw up, head tipped, tail out behind.
    private static func wave(_ p: inout PipControls, paw: Float) {
        p.face(-18)
        p.arm(.left, 128, fore: 25, reach: 0.92, open: 1, paw: paw)
        (p.tilt, p.side, p.x, p.earRight, p.mouthOpen) = (12, -6, -0.12, -14, 0.9) // leans away from what stands beside him
        p.gaze(0.35, 0)
        p.plant(0.3)
    }

    /// The same wave from where he sits, half asleep.
    private static func softWave(_ p: inout PipControls, paw: Float) {
        p = .sitting
        drowsy(&p)
        p.gripLeft = 0
        p.arm(.left, 118, fore: 10, reach: 0.9, open: 1, paw: paw)
        p.smile(1)
        (p.turn, p.yaw, p.tilt, p.side, p.mouthOpen) = (22, 4, 8, -4, 0.12)
    }

    /// Both paws up and eyes shut with joy.
    private static func cheer(_ p: inout PipControls) {
        p.face(6)
        p.arm(.both, 128, fore: 15, reach: 1.12, open: 1)
        p.smile(1)
        (p.mouthOpen, p.blush, p.nod) = (1, 1, -8)
        p.plant(0.2)
        p.brows(0.04)
        p.ears(6)
    }

    private static func stunned(_ p: inout PipControls) {
        p.face(4)
        p.ears(18)
        p.brows(0.08)
        p.gaze(0, 0)
        (p.wide, p.round, p.mouthOpen, p.nod) = (1, 1, 0.4, -4)
    }

    /// Front down, back up, tail high.
    private static func bow(_ p: inout PipControls) {
        p = .standing
        (p.pitch, p.y, p.z, p.restZ, p.bend) = (68, -0.18, -0.41, 1.28, -18)
        (p.yaw, p.nod, p.tailLift) = (10, -12, 13)
        p.smile(1)
        p.ears(-16)
    }

    private static func playBow(_ p: inout PipControls) {
        p = .standing
        (p.pitch, p.y, p.z, p.restZ) = (62, -0.32, -0.31, 1.10)
        (p.yaw, p.nod, p.tailLift, p.tailYaw) = (4, 2, 13, 60)
        (p.wide, p.mouthOpen) = (0.3, 0.2)
        p.ears(10)
    }

    private static func listen(_ p: inout PipControls) {
        p.ears(11)
        (p.nod, p.pitch, p.wide) = (5, 5, 0.25)
        p.brows(0.03)
        p.gaze(0, -0.2)
    }

    /// Paw on the chin, the other arm across to prop it up.
    private static func ponder(_ p: inout PipControls) {
        p.face(24)
        p.arm(.right, 96, fore: 112, reach: 0.62)
        p.arm(.left, 48, fore: 100, reach: 0.55)
        (p.tilt, p.nod, p.mood, p.worry, p.side) = (9, -4, 0.1, 0.10, 3)
        p.earLeft = 6
        p.earRight = -10
    }

    /// The open paw that says: there you go.
    private static func offer(_ p: inout PipControls) {
        p.face(-12)
        p.arm(.left, 86, fore: 24, reach: 0.98, open: 1, paw: -8)
        p.smile(1)
        (p.tilt, p.side, p.x) = (-9, 4, 0.04)
        p.gaze(0.25, 0)
        p.plant(0.2)
    }

    private static func sorry(_ p: inout PipControls) {
        p.face(-10)
        p.arm(.left, 66, fore: 42, reach: 0.86, open: 1, paw: -10)
        p.ears(-22)
        (p.tilt, p.nod, p.mood, p.worry, p.wide, p.y, p.tailLift) = (11, 4, -0.4, 0.38, 0.3, -0.05, -8)
        p.gaze(0.2, 0)
    }

    /// Both paws to his heart.
    private static func hug(_ p: inout PipControls) {
        p.face(4)
        p.arm(.both, 62, fore: 116, reach: 0.52)
        p.smile(1)
        p.blush = 1
    }

    private static func adore(_ p: inout PipControls) {
        hug(&p)
        p.smile(0)
        (p.adore, p.mouthOpen) = (1, 0.7)
        p.brows(0.06)
        p.gaze(0, 0)
    }

    private static func smitten(_ p: inout PipControls) {
        p.face(2)
        (p.adore, p.mouthOpen, p.blush) = (1, 0.6, 1)
        p.brows(0.06)
        p.gaze(0, 0)
    }

    /// Trampling with excitement: one front paw, then the other.
    private static func dance(_ p: inout PipControls, _ side: PipControls.Side) {
        let left = side == .left
        (p.liftLeft, p.liftRight) = left ? (0.26, 0) : (0, 0.26)
        (p.x, p.roll, p.y, p.nod, p.tilt) = (left ? 0.05 : -0.05, left ? 2 : -2, 0.05, -6, left ? 5 : -5)
        (p.wide, p.mouthOpen, p.wag) = (0.6, 0.6, 1)
        p.gaze(0, 0)
        p.brows(0.05)
        p.ears(8)
    }

    /// Nose out towards it, one paw held up: the way a fox stops for a scent.
    private static func sniff(_ p: inout PipControls) {
        (p.z, p.x, p.pitch, p.nod, p.yaw, p.y) = (0.08, 0.12, 5, 7, 34, -0.05)
        p.gaze(0.9, -0.5)
        p.ears(15)
        (p.wide, p.tailLift) = (0.3, 20)
    }

    private static func patted(_ p: inout PipControls) {
        p.smile(1)
        p.ears(-20)
        (p.blush, p.nod, p.stretch, p.mouthOpen, p.y) = (1, 7, -0.03, 0.15, -0.08)
    }

    /// Paws on his belly, laughing.
    private static func tickled(_ p: inout PipControls) {
        p.face(8)
        p.arm(.both, 44, fore: 108, reach: 0.58)
        p.smile(1)
        (p.mouthOpen, p.blush, p.laugh) = (1, 1, 1)
        p.plant(0.3)
    }

    private static func wink(_ p: inout PipControls) {
        p.face(-12)
        p.arm(.left, 96, fore: 50, reach: 0.78, open: 1, paw: -6)
        (p.smileLeft, p.lidRight, p.browLeft, p.browRight) = (1, 0, -0.03, 0.07)
        (p.tilt, p.mouthOpen, p.side) = (12, 0.45, -4)
        p.gaze(0.2, 0)
    }

    /// A wet-dog shake: head one way, body the other.
    private static func shake(_ p: inout PipControls, _ way: Float) {
        p.lids(1)
        (p.yaw, p.tilt, p.twist, p.roll) = (2 + 34 * way, 14 * way, -22 * way, -9 * way)
        (p.y, p.tailYaw, p.mood) = (-0.10, 78 - 26 * way, 0.3)
        p.ears(-8)
    }

    private static func readCard(_ p: inout PipControls) {
        (p.turn, p.yaw, p.nod, p.tilt) = (16, 30, 7, 4)
        p.gaze(1, -0.5)
        p.brows(0.02)
        p.ears(6)
    }

    private static func hooray(_ p: inout PipControls) {
        p.face(0)
        p.arm(.left, 130, reach: 1.1, open: 1)
        p.smile(1)
        (p.mouthOpen, p.nod) = (0.8, -6)
    }

    private static func point(_ p: inout PipControls, _ reach: Float) {
        readCard(&p)
        p.arm(.left, 84, fore: 128, reach: reach)
        (p.mouthOpen, p.twist) = (0.35, 14)
    }

    private static func dizzy(_ p: inout PipControls, _ way: Float) {
        p.lidLeft = way > 0 ? 0.5 : 0.2
        p.lidRight = way > 0 ? 0.2 : 0.5
        (p.x, p.roll, p.side, p.tilt, p.yaw) = (0.12 * way, 6 * way, -8 * way, 15 * way, -12 * way)
        (p.round, p.mouthOpen, p.mood) = (0.6, 0.18, 0)
        p.gaze(-0.6 * way, -0.3 * abs(way))
        p.ears(-12)
        p.plant(0.6)
    }

    private static func yawn(_ p: inout PipControls) {
        p.smile(1)
        (p.mouthOpen, p.round, p.nod, p.stretch, p.tilt) = (0.95, 0.4, -16, 0.03, 5)
        p.ears(-18)
        p.brows(0.05)
    }

    /// Heavy lids read as sly over a grin; a soft mouth and lifted inner brows make them sleepy.
    private static func drowsy(_ p: inout PipControls) { (p.mood, p.worry) = (0.6, 0.34) }

    private static func cuddle(_ p: inout PipControls) {
        p = .sitting
        p.smile(1)
        (p.turn, p.yaw, p.nod, p.blush) = (20, -4, 12, 1)
        (p.tailYaw, p.tailLift, p.tailCurl, p.tailRoll) = (96, -2, 40, -70)
    }

    // MARK: - Lookup

    /// The pose a static Pip holds for a moment (Reduce Motion, Low Power, thermal): the one that tells it best.
    static func stillPose(for moment: PipMoment) -> PipControls {
        let gesture = gesture(for: moment), beats = gesture.beats
        if gesture.loops { return beats[0].pose }
        return beats[max(0, beats.count / 2)].pose
    }

    /// The idle beats that need body motion; blinks and glances use `blink(double:)` and `look(at:)` instead.
    static func gesture(forIdle beat: PipIdleScheduler.Beat, asleep: Bool = false) -> PipGesture? {
        switch beat {
        case .blink, .doubleBlink, .glance: return nil
        case .earFlick: return named(asleep ? "asleep-ear-flick" : "idle-ear-flick")
        case .weightShift: return named("idle-weight-shift")
        case .yawn: return named("idle-yawn")
        case .stretch: return named("idle-stretch")
        case .hugTail: return named("idle-hug-tail")
        case .curlUp: return named("curl-up")
        }
    }

    /// The only mapping from app moments to gestures. Variants (hour of day, tap level) are picked here.
    static func gesture(for moment: PipMoment) -> PipGesture {
        switch moment {
        case .greeting(let hour):
            return named(5...11 ~= hour ? "greeting-morning" : hour >= 19 || hour <= 4 ? "greeting-evening" : "greeting")
        case .welcomeBack: return named("welcome-back")
        case .attentive: return named("attentive")
        case .submitted: return named("submitted")
        case .thinking: return named("thinking")
        case .saved: return named("saved")
        case .reviewed: return named("reviewed")
        case .recovery: return named("recovery")
        case .firstMealToday: return named("first-meal-today")
        case .dayComplete: return named("day-complete")
        case .curious: return named("curious")
        case .tapped(let level):
            let rotation = ["tap-giggle", "tap-ear-wiggle", "tap-wink", "tap-tail-flick"]
            return named(level >= 4 ? "shake-off" : rotation[max(level, 0)])
        case .patted: return named("patted")
        case .earTwitch: return named("ear-twitch")
        case .presenting(let cheer): return named(cheer ? "presenting-cheer" : "presenting-calm")
        case .progressEntrance(let cheer): return named(cheer ? "progress-entrance-cheer" : "progress-entrance")
        case .progressRange: return named("progress-range")
        case .progressTap(let level):
            let rotation = ["progress-tap-boing", "progress-tap-dizzy", "progress-tap-tail-chase",
                            "progress-tap-heart-eyes", "progress-tap-surprise", "progress-tap-sign-tap"]
            return named(rotation[max(level, 0) % rotation.count])
        }
    }

    static func named(_ name: String) -> PipGesture { all.first { $0.name == name }! }
}
