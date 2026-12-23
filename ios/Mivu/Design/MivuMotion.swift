import Foundation

/// A one-shot reaction's lifetime must cover its gesture (`PipGestureLibrary`); a test holds each to the authored length.
enum MivuMotion {
    static let numeric: TimeInterval = 0.25
    static let coachFollow: TimeInterval = 0.2
    static let status: TimeInterval = 0.18
    static let greeting: TimeInterval = 2.8
    static let submitted: TimeInterval = 1.0
    static let saved: TimeInterval = 1.4
    static let reviewed: TimeInterval = 1.9
    static let firstMealToday: TimeInterval = 2.3
    static let dayComplete: TimeInterval = 2.6
    static let curious: TimeInterval = 1.8
    static let tapped: TimeInterval = 1.4
    static let patted: TimeInterval = 2.1
    static let welcomeBack: TimeInterval = 2.8
    static let progressEntrance: TimeInterval = 2.2
    static let progressRange: TimeInterval = 1.4
    static let progressTap: TimeInterval = 1.9
    static let feedbackLifetime: TimeInterval = 10
}
