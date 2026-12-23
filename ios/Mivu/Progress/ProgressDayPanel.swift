import SwiftUI

/// Beside the calorie chart: the day chosen on the chart (its meals, calories, weight and where its protein came from),
/// or the range at a glance when no day is chosen. Each offers Pip in context.
struct ProgressDayPanel: View {
    @Bindable var model: DiaryViewModel
    let snapshot: ProgressSnapshot
    let weights: [CoachWeightReference]
    @Binding var selectedDate: Date?
    @Environment(\.openDiaryCoach) private var openChat
    @State private var dayID: UUID?
    @State private var loadFailed = false

    private struct Request: Equatable { let label: String?; let ownership: DiarySelectionOwnership?; let generation: UInt64 }
    private var day: DailyProgress? { selectedDate.flatMap { ProgressInsights.selectedDay(snapshot.days, at: $0, zone: snapshot.zone) } }
    private var detail: DiaryDayReadModel? { dayID.flatMap(model.dayDetail) }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let day { dayDetails(day) } else { rangeSummary }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .diaryProgressCard()
        .accessibilityElement(children: .contain).accessibilityIdentifier("progressDayPanel")
        // One day at a time, through the same bounded day reads Diary uses.
        .task(id: Request(label: day?.localDate, ownership: model.selection, generation: model.changeGeneration)) { await load() }
    }

    private func dayDetails(_ day: DailyProgress) -> some View {
        Group {
            HStack(alignment: .firstTextBaseline) {
                Text(DiaryWeek.format(day.localDate, "EEEE, d MMM")).font(.headline).accessibilityAddTraits(.isHeader)
                Spacer()
                Button("Show the whole range", systemImage: "xmark.circle.fill") { selectedDate = nil }
                    .labelStyle(.iconOnly).foregroundStyle(Color.diarySecondary).frame(minWidth: 44, minHeight: 44)
                    .accessibilityIdentifier("clearProgressDay")
            }
            line(String(localized: "Calories"), value: day.foodTotals?.kcal.map { value in
                day.goal?.targets.kcal.map { String(localized: "\(kcal(value)) of \(kcal($0))", comment: "Calories eaten of the day's goal, e.g. '1,840 kcal of 2,000 kcal'") } ?? kcal(value)
            } ?? String(localized: "Not logged", comment: "A day with no calories recorded"))
            if let protein = day.foodTotals?.protein { line(String(localized: "Protein"), value: grams(protein)) }
            if let weight = detail?.weight ?? weights.first(where: { $0.localDate == day.localDate })?.record {
                line(String(localized: "Weight"), value: "\(weight.value.formatted()) \(weight.shownUnit)")
            }
            if let detail {
                let meals = detail.meals.filter { $0.dayID == detail.day.id }.sorted { $0.eatenAt < $1.eatenAt }
                if meals.isEmpty { Text("No meals recorded for this day.").font(.subheadline).foregroundStyle(Color.diarySecondary) }
                ForEach(meals, id: \.id) { meal in
                    NavigationLink { MealDetailView(model: model, mealID: meal.id) } label: {
                        HStack {
                            Text(meal.displayTitle).lineLimit(1)
                            Spacer(minLength: 8)
                            Text(meal.totals.kcal.map(kcal) ?? "—").foregroundStyle(Color.diarySecondary).monospacedDigit()
                            Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
                        }.font(.subheadline).frame(minHeight: 44).contentShape(.rect)
                    }.buttonStyle(.plain).accessibilityIdentifier("progressDayMeal")
                }
                let sources = ProgressInsights.proteinSources(meals.filter(\.isSaved).flatMap(\.items))
                if !sources.isEmpty {
                    Text("Protein from \(sources.map { "\($0.name) \(grams($0.nutrition.protein ?? 0))" }.formatted(.list(type: .and)))", comment: "The foods that gave the day's protein, e.g. 'Protein from chicken 31 g and eggs 12 g'")
                        .font(.subheadline).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("progressDayProtein")
                }
            } else if loadFailed {
                Text("Couldn’t load this day’s meals.").font(.subheadline).foregroundStyle(Color.diaryError)
            } else if day.status != nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 44)
            }
            coachButton(String(localized: "Ask Pip about this day"), id: "askPipProgressDay") {
                if let id = detail?.day.id {
                    openChat(.day(id), reply: CoachReply(target: .day(dayID: id), excerpt: DiaryWeek.format(day.localDate, "EEEE, d MMM")), expectedSelection: $0)
                } else {
                    openChat(nil, draft: String(localized: "For \(DiaryWeek.format(day.localDate, "EEEE, d MMM")): "), expectedSelection: $0)
                }
            }
        }
    }

    private var rangeSummary: some View {
        Group {
            Text("\(snapshot.range.title) at a glance").font(.headline).accessibilityAddTraits(.isHeader)
            line(String(localized: "Days logged"), value: String(localized: "\(snapshot.loggedDays) of \(snapshot.days.count)", comment: "Days with a log out of the days in the range"))
            line(String(localized: "Average calories", comment: "Mean daily calories over the range"), value: snapshot.averageKcal.map(kcal) ?? String(localized: "No complete days"))
            if let protein = snapshot.averages.protein { line(String(localized: "Average protein", comment: "Mean daily protein over the range"), value: grams(protein)) }
            if snapshot.range == .week || snapshot.range == .month {
                Text("Tap a bar to see that day.").font(.caption).foregroundStyle(Color.diarySecondary)
            }
            coachButton(String(localized: "Ask Pip to explain this range"), id: "askPipProgressRange") {
                openChat(nil, draft: String(localized: "Explain my progress over the last \(snapshot.days.count) days: "), expectedSelection: $0)
            }
        }
    }

    private func line(_ title: String, value: String) -> some View {
        LabeledContent(title, value: value).font(.subheadline).monospacedDigit()
    }
    private func grams(_ value: Double) -> String { String(localized: "\(value.formatted(.number.precision(.fractionLength(0)))) g") }
    private func coachButton(_ title: String, id: String, open: @escaping (DiarySelectionOwnership) -> Void) -> some View {
        Button { if let selection = model.selection { open(selection) } } label: {
            Label(title, systemImage: "sparkles").font(.subheadline.weight(.semibold)).frame(minHeight: 44)
        }
        .disabled(model.selection == nil || openChat.origin?.selection != model.selection)
        .accessibilityIdentifier(id)
    }

    private func load() async {
        // A save elsewhere reloads the same day in place; only a new day clears what is shown.
        if detail?.day.localDate != day?.localDate { dayID = nil }
        loadFailed = false
        guard let label = day?.localDate, day?.status != nil, let selection = model.selection else { return }
        do {
            let page = try await model.store.diaryWeek(from: label, through: label, expectedProfileID: selection.identity.profileID)
            try await model.store.validateSelectionOwnership(selection)
            guard !Task.isCancelled, model.selection == selection, let summary = page.days.first(where: { $0.day.localDate == label }) else { return }
            await model.loadDay(summary.day.id)
            guard !Task.isCancelled else { return }
            dayID = summary.day.id
        } catch { if !Task.isCancelled { loadFailed = true } }
    }
}
