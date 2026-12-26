import SwiftUI

extension DayReview {
    /// "Dec 1 – 4, Dec 7 – 9"; a long scattered list reads as its first and last day.
    static func shownDates(_ dates: [String], locale: Locale = .current) -> String {
        let all = runs(dates)
        let shown = all.count > 4 ? [(first: all[0].first, last: all[all.count - 1].last)] : all
        return shown.map { run in
            guard run.first != run.last, let first = CoachReplyLines.date(run.first), let last = CoachReplyLines.date(run.last) else { return CoachReplyLines.shortDate(run.first, locale: locale) }
            return (first..<last).formatted(Date.IntervalFormatStyle(locale: locale, calendar: .gregorianUTC, timeZone: .gmt).month(.abbreviated).day())
        }.formatted(.list(type: .and, width: .narrow).locale(locale))
    }
    /// Both averages as shown, when the skip moved the 30-day average enough to mention.
    var shownAverages: (before: String, after: String)? {
        guard let before = outcome?.averageBefore, let after = outcome?.averageAfter, abs(before - after) >= 10 else { return nil }
        return (Self.kcal(before), Self.kcal(after))
    }
    static func kcal(_ value: Double) -> String { value.formatted(.number.precision(.fractionLength(0))) }
}

/// The days Pip found: ticked days are skipped with one tap, and one Undo brings them all back.
struct CoachDayReviewView: View {
    let review: DayReview
    let turnID: UUID
    /// Read here, not in the row above: a timeline row is rebuilt only when its exchange changes.
    let coach: CoachViewModel
    @State private var showsAll = false
    @Environment(\.dynamicTypeSize) private var typeSize
    private static let shortList = 5

    var body: some View {
        Group {
            if let outcome = review.outcome { done(outcome) } else if days.isEmpty { done(.init()) } else { list }
        }
        // Not `disabled`, which would dim the new card for the moment it ignores taps.
        .allowsHitTesting(!coach.isChangingDays(turnID))
        .modifier(DiarySummaryCardStyle(padding: 14))
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachDayReview")
    }

    // MARK: Choosing

    /// The listed days still worth asking about: one the person has filled in since is theirs.
    private var days: [DayReview.Day] {
        let settled = coach.settledDays(turnID)
        return review.days.filter { !settled.contains($0.localDate) }
    }
    private var list: some View {
        let kept = coach.keptDays(turnID), logged = days.filter { $0.mealCount > 0 }, empty = days.filter { $0.mealCount == 0 }.map(\.localDate)
        let count = days.filter { !kept.contains($0.localDate) }.count
        return VStack(alignment: .leading, spacing: 0) {
            Text("Days to skip", comment: "Heading of the card listing days with little or nothing logged; skipped days stay out of averages")
                .font(.headline).foregroundStyle(Color.diaryText).accessibilityAddTraits(.isHeader)
            if review.undone == true {
                Text("Undone. These days count again.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    .fixedSize(horizontal: false, vertical: true).padding(.top, 2)
            }
            ForEach(showsAll || logged.count <= Self.shortList + 1 ? logged : Array(logged.prefix(Self.shortList))) { day in
                row([day.localDate], title: Self.weekday(day.localDate), detail: Self.detail(day), kept: kept)
                Divider()
            }
            if !showsAll, logged.count > Self.shortList + 1 {
                Button { showsAll = true } label: {
                    Text("Show all \(logged.count) days", comment: "Button under a shortened list of half-logged days").frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(.rect)
                }
                .buttonStyle(.borderless).foregroundStyle(Color.diaryAccent).font(.subheadline.weight(.medium)).accessibilityIdentifier("coachDayReviewShowAll")
                Divider()
            }
            if !empty.isEmpty { row(empty, title: String(localized: "\(empty.count) days with nothing logged"), detail: DayReview.shownDates(empty), kept: kept) }
            Button { change { await coach.skipReviewedDays(turnID) ? (count == 0 ? String(localized: "These days stay counted") : String(localized: "Skipped \(count) days")) : nil } } label: {
                (count == 0 ? Text("Count all these days", comment: "Button when the person unticked every day in the list; they all stay in the averages")
                            : Text("Skip \(count) days", comment: "Button that keeps these days out of averages"))
                    .font(.body.weight(.semibold)).multilineTextAlignment(.center).frame(maxWidth: .infinity, minHeight: 32)
            }
            .buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(.diaryAccent).foregroundStyle(Color.diaryActionText)
            .padding(.top, 10).accessibilityIdentifier("coachDayReviewSkip")
            Text("Your meals stay in the Diary. Skipped days don't count in your averages.")
                .font(.footnote).foregroundStyle(Color.diarySecondary).fixedSize(horizontal: false, vertical: true).padding(.top, 10)
        }
    }
    private func row(_ dates: [String], title: String, detail: String, kept: Set<String>) -> some View {
        let isTicked = !dates.allSatisfy(kept.contains)
        return Button { coach.setDays(dates, kept: isTicked, turnID: turnID) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.body.weight(.medium)).foregroundStyle(Color.diaryText)
                    Text(detail).font(.subheadline).foregroundStyle(Color.diarySecondary).monospacedDigit()
                }
                .multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Image(systemName: isTicked ? "checkmark.circle.fill" : "circle").font(.title2)
                    .foregroundStyle(isTicked ? Color.diaryAccent : Color.diarySecondary)
            }
            .padding(.vertical, 8).frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore).accessibilityLabel("\(title), \(detail)")
        .accessibilityAddTraits(isTicked ? [.isButton, .isSelected] : .isButton)
        .accessibilityHint(isTicked ? Text("Counts this in your averages", comment: "VoiceOver hint: unticking a day keeps it in the averages") : Text("Leaves this out of your averages", comment: "VoiceOver hint: ticking a day marks it to be skipped"))
        .accessibilityIdentifier("coachDayReviewRow")
    }

    // MARK: Done

    private func done(_ outcome: DayReview.Outcome) -> some View {
        let dates = outcome.skipped.isEmpty ? outcome.kept : outcome.skipped
        let title = !outcome.skipped.isEmpty ? String(localized: "Skipped \(outcome.skipped.count) days")
            : !outcome.kept.isEmpty ? String(localized: "These days stay counted") : String(localized: "These days are already settled")
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 12))
        return VStack(alignment: .leading, spacing: 8) {
            layout {
                HStack(spacing: 12) {
                    Image(systemName: "checkmark.circle.fill").font(.title2).foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title).font(.headline).foregroundStyle(Color.diaryText).accessibilityIdentifier("coachDayReviewDone")
                        if !dates.isEmpty { Text(DayReview.shownDates(dates)).font(.subheadline).foregroundStyle(Color.diarySecondary).monospacedDigit() }
                    }
                    .fixedSize(horizontal: false, vertical: true)
                }
                if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                if !dates.isEmpty {
                    Button { change { await coach.undoDaySkip(turnID) ? String(localized: "Undone. These days count again.") : nil } } label: {
                        Text("Undo").font(.subheadline.weight(.semibold)).frame(minHeight: 32)
                    }
                    .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(.diaryAccent)
                    .accessibilityLabel(Text("Undo, count these days again", comment: "VoiceOver label of the Undo button on the skipped-days card"))
                    .accessibilityIdentifier("coachDayReviewUndo")
                }
            }
            if let averages = review.shownAverages {
                Text("Your 30-day average went from \(averages.before) to \(averages.after) kcal.", comment: "Both placeholders are calorie amounts, before and after skipping half-logged days")
                    .font(.subheadline).foregroundStyle(Color.diaryText).fixedSize(horizontal: false, vertical: true)
            }
            if !outcome.skipped.isEmpty, review.days.contains(where: { $0.mealCount > 0 && outcome.skipped.contains($0.localDate) }) {
                Text("Your meals stay in the Diary.").font(.footnote).foregroundStyle(Color.diarySecondary).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// The card replaces itself, so VoiceOver hears what happened instead of losing its place in silence.
    private func change(_ work: @escaping () async -> String?) {
        Task { if let spoken = await work() { AccessibilityNotification.Announcement(spoken).post() } }
    }
    private static func weekday(_ localDate: String) -> String {
        CoachReplyLines.date(localDate)?.formatted(Date.FormatStyle(locale: .current, calendar: .gregorianUTC, timeZone: .gmt).weekday(.abbreviated).month(.abbreviated).day()) ?? localDate
    }
    private static func detail(_ day: DayReview.Day) -> String {
        let meals = String(localized: "\(day.mealCount) meals", comment: "How many meals a day holds")
        return day.kcal.map { meals + " · " + String(localized: "\(DayReview.kcal($0)) kcal", comment: "Calorie amount; %@ is a number") } ?? meals
    }
}
