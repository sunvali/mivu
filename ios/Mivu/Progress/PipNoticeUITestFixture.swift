#if DEBUG
import Foundation

/// UI tests pin what Pip noticed today instead of seeding weeks of synthetic history; the rules have their own unit tests.
enum PipNoticeUITestFixture {
    static var notice: PipNotice? {
        guard DiaryLaunch.isUITest else { return nil }
        if ProcessInfo.processInfo.arguments.contains("--pip-half-logged-fixture") { return .halfLogged(count: 3) }
        return ProcessInfo.processInfo.arguments.contains("--pip-notice-fixture") ? .proteinShort(short: 9, days: 12) : nil
    }
}

/// UI tests pin last week's letter instead of seeding a week of meals and weigh-ins; the rules have their own unit tests.
enum WeeklyLetterUITestFixture {
    static func letter(week: [String]) -> WeeklyLetter? {
        guard DiaryLaunch.isUITest, ProcessInfo.processInfo.arguments.contains("--pip-letter-fixture"), let start = week.first, let end = week.last else { return nil }
        return WeeklyLetter(start: start, end: end, lines: [.loggedNear(days: 6, near: 5), .favourite(name: "Synthetic Greek yogurt", meals: 4),
                                                             .proteinUp, .weight(kg: -0.4), .idea(.protein)])
    }
}
#endif
