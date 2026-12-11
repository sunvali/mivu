import SwiftUI

/// What one card says, apart from how it is drawn.
struct CoachPickPresentation: Equatable {
    let pick: CoachPick
    /// Hedged on the card itself, so no calorie number stands alone as a fact.
    var energy: String {
        pick.nutrition.kcal.map { String(localized: "About \($0.formatted(.number.precision(.fractionLength(0)))) kcal", comment: "Estimated calories of a suggested dish, e.g. About 520 kcal") }
            ?? String(localized: "Energy unknown")
    }
    var macros: String? {
        let values = pick.nutrition
        guard values.carbs != nil || values.protein != nil || values.fat != nil else { return nil }
        return CoachReceiptPresentation.macros(carbs: values.carbs, protein: values.protein, fat: values.fat)
    }
    var marks: [FoodCheck] { (pick.checks ?? []).filter { $0.label != nil } }
    func spoken(pills: [Portions.Pill]) -> String {
        let energy = pick.nutrition.kcal.map { String(localized: "About \($0.formatted(.number.precision(.fractionLength(0)))) calories", comment: "VoiceOver: estimated calories of a suggested dish") }
            ?? String(localized: "Energy unknown")
        let amounts = pills.isEmpty ? macros : PortionPills.spoken(pills)
        return ([pick.name, energy, pick.reason] + [amounts].compactMap { $0 } + marks.compactMap(\.label)).joined(separator: ", ")
    }
}

/// Pip's picks: options for a meal not eaten yet. The cards are history and never change; "I had this" asks Coach to log one.
struct CoachPicksView: View {
    let picks: [CoachPick]
    /// The exchange's tracking day: portions show only for today's plan, as on a receipt card.
    let dayID: UUID?
    /// The person watches something now, so the ask-the-kitchen line shows even when no card has a mark.
    let watching: Bool
    /// Nil on an older exchange: the cards stay and the button leaves.
    let had: ((CoachPick) -> Void)?
    @Environment(\.dynamicTypeSize) private var typeSize
    @ShownPortions private var todaysPortions
    @Environment(\.portionDayID) private var today

    var body: some View {
        let plan = Portions.plan(todaysPortions, forDay: dayID, activeDay: today)
        VStack(alignment: .leading, spacing: 10) {
            Text("Pip's picks", comment: "Heading above the dishes Pip suggests before a meal")
                .font(.headline).foregroundStyle(Color.diaryText).accessibilityAddTraits(.isHeader)
            ForEach(Array(picks.enumerated()), id: \.offset) { _, pick in card(CoachPickPresentation(pick: pick), plan: plan) }
            // Under the cards, where a new reply lands, so the grams and portions read as estimates too.
            Text("Estimates for a typical serving.").font(.footnote).foregroundStyle(Color.diarySecondary)
                .fixedSize(horizontal: false, vertical: true)
            if watching || picks.contains(where: { !CoachPickPresentation(pick: $0).marks.isEmpty }) {
                // Never a promise: a mark is read off a menu, and only the kitchen knows how a dish is made.
                // An HStack, as in FoodCheckMark: a Label's icon column is too wide here and breaks apart at large text.
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Image(systemName: "exclamationmark.circle").accessibilityHidden(true)
                    Text("Gluten marks are estimates, not medical advice. Ask the kitchen how each dish is made.")
                        .fixedSize(horizontal: false, vertical: true)
                }
                .font(.footnote).foregroundStyle(Color.diaryText)
                .accessibilityElement(children: .combine).accessibilityIdentifier("coachPicksKitchen")
            }
        }
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachPicks")
    }

    private func card(_ shown: CoachPickPresentation, plan: TrackingPlan?) -> some View {
        let pills = plan.map { Portions.pills(groups: shown.pick.groups, nutrition: shown.pick.nutrition, sizes: $0.sizes) } ?? []
        return VStack(alignment: .leading, spacing: 6) {
            VStack(alignment: .leading, spacing: 4) {
                let name = Text(shown.pick.name).font(.body.weight(.semibold)).foregroundStyle(Color.diaryText).directionFromContent(shown.pick.name)
                let energy = Text(shown.energy).font(.subheadline.weight(.medium)).monospacedDigit().foregroundStyle(Color.diaryEnergy)
                if typeSize.isAccessibilitySize {
                    name.fixedSize(horizontal: false, vertical: true)
                    energy.fixedSize(horizontal: false, vertical: true)
                } else {
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        name.fixedSize(horizontal: false, vertical: true)
                        Spacer(minLength: 0)
                        energy.lineLimit(1).layoutPriority(1)
                    }
                }
                Text(shown.pick.reason).font(.subheadline).foregroundStyle(Color.diarySecondary).directionFromContent(shown.pick.reason)
                    .fixedSize(horizontal: false, vertical: true)
                if let plan { PortionPills(groups: shown.pick.groups, nutrition: shown.pick.nutrition, sizes: plan.sizes).padding(.top, 2) }
                else if let macros = shown.macros {
                    Text(macros).font(.caption).monospacedDigit().foregroundStyle(Color.diarySecondary).fixedSize(horizontal: false, vertical: true)
                }
                ForEach(Array(shown.marks.enumerated()), id: \.offset) { _, check in FoodCheckMark(check: check) }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(shown.spoken(pills: pills)).accessibilityAddTraits(.isStaticText)
            .accessibilityIdentifier("coachPick")
            if let had {
                Button { had(shown.pick) } label: {
                    // The capsule's own padding takes the 32-point label past the 44-point minimum target.
                    Text("I had this").font(.subheadline.weight(.semibold)).frame(minHeight: 32)
                }
                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(.diaryAccent).padding(.top, 4)
                // Spoken with the dish, so several buttons in a row can be told apart.
                .accessibilityLabel(Text("I had \(shown.pick.name)"))
                .accessibilityHint("Logs this food").accessibilityIdentifier("coachPickHad")
            }
        }
        .modifier(DiarySummaryCardStyle(padding: 14))
    }
}
