import SwiftUI

/// Current target availability is independent of the original committed receipt.
enum CoachReceiptTarget: Equatable, Sendable {
    case loading, unavailable, failed
    case meal(MealReadModel, localDate: String)
    case workout(WorkoutSession, localDate: String)
}

/// Read from coach_undo; the committed receipt itself never changes.
enum CoachUndoState: Equatable, Sendable { case available, undone }

struct CoachReceiptPresentation: Equatable {
    let receipt: CoachCommittedReceipt
    let target: CoachReceiptTarget
    var committedDate: String? { receipt.targetLocalDate }
    var committedItems: [String] {
        receipt.items.map { "\($0.name) · \($0.quantity.formatted(.number.grouping(.never))) \(FoodItem.shownUnit($0.unit))" }
    }
    /// The write after the turn ID, so an undo of a delete never reads as the delete itself.
    private static func write(_ key: String) -> Substring { key.split(separator: "/", maxSplits: 1).last ?? "" }
    /// Decided by the receipt alone, so a card never vanishes while undo availability reloads.
    static func showsCard(_ receipt: CoachCommittedReceipt) -> Bool {
        // Days that count again have no record to open; the list card above already shows them.
        if write(receipt.operationKey).hasPrefix("undo/"), receipt.operationKey.contains("/skip_days") { return false }
        return receipt.mealID != nil || receipt.workoutID != nil || ["delete_weight/", "undo/"].contains { write(receipt.operationKey).hasPrefix($0) }
    }
    /// A whole record the Coach deleted; its card only offers Undo.
    var isRemoval: Bool { ["delete_meal/", "delete_weight/", "delete_workout/"].contains { Self.write(receipt.operationKey).hasPrefix($0) } }
    var committedStatus: String {
        if isRemoval { return String(localized: "Removed") }
        if Self.write(receipt.operationKey).hasPrefix("delete_photo/") { return "Photo removed" }
        return switch receipt.submissionState {
        case .saved: String(localized: "Saved food")
        case .awaitingReview: String(localized: "Estimate awaiting review")
        default: String(localized: "Recorded operation")
        }
    }
    var committedNutrition: String? {
        guard !receipt.items.isEmpty else { return nil }
        return committedTotal(\.kcal).map(Self.energy) ?? String(localized: "Energy unknown")
    }
    var committedMacros: String? {
        guard !receipt.items.isEmpty else { return nil }
        return Self.macros(carbs: committedTotal(\.carbs), protein: committedTotal(\.protein), fat: committedTotal(\.fat))
    }
    /// Adds the items that know the nutrient, like the diary totals; nutritionCompleteness discloses the gap.
    private func committedTotal(_ nutrient: KeyPath<NutritionValues, Double?>) -> Double? {
        let known = receipt.items.compactMap { $0.nutrition?[keyPath: nutrient] }
        return known.isEmpty ? nil : known.reduce(0, +)
    }
    var nutritionCompleteness: String? {
        guard !receipt.items.isEmpty else { return nil }
        return receipt.items.contains { item in
            guard let values = item.nutrition else { return true }
            return values.kcal == nil || values.carbs == nil || values.protein == nil || values.fat == nil
        } ? String(localized: "Some nutrients unknown") : nil
    }
    var estimateLabel: String? {
        guard !receipt.items.isEmpty else { return nil }
        if receipt.items.allSatisfy({ $0.provenance == .confirmedLabel }) { return String(localized: "From package label") }
        if receipt.items.contains(where: { $0.uncertain == true || $0.provenance == .estimate }) { return String(localized: "Estimated nutrition") }
        if receipt.items.contains(where: { $0.provenance == nil }) { return String(localized: "Nutrition provenance unknown") }
        return nil
    }
    var currentStatus: String {
        switch target {
        case .loading: return String(localized: "Loading current record")
        case .unavailable: return String(localized: "Record unavailable")
        case .failed: return String(localized: "Could not load current record")
        case .meal(let meal, _):
            if meal.state == .awaitingReview { return String(localized: "Needs review") }
            if meal.state == .needsRetry { return String(localized: "Analysis needs retry") }
            return meal.isSaved ? String(localized: "Current saved meal") : String(localized: "Captured on this iPhone")
        case .workout: return String(localized: "Current workout")
        }
    }
    var currentDate: String? {
        switch target { case .meal(_, let date), .workout(_, let date): date; default: nil }
    }
    var currentNutrition: String? {
        switch target {
        case .meal(let meal, _): meal.totals.kcal.map(Self.energy) ?? String(localized: "Energy unknown")
        default: nil
        }
    }
    var currentMacros: String? {
        guard case .meal(let meal, _) = target else { return nil }
        let totals = meal.totals
        return Self.macros(carbs: totals.carbs, protein: totals.protein, fat: totals.fat)
    }
    var targetNotice: String? {
        switch target {
        case .loading, .unavailable, .failed: return currentStatus
        case .meal(let meal, _):
            if meal.state == .awaitingReview && receipt.submissionState == .awaitingReview { return nil }
            if meal.state == .needsRetry || !meal.isSaved { return currentStatus }
            if meal.state == .awaitingReview && receipt.submissionState != .awaitingReview { return currentStatus }
            return nil
        case .workout: return nil
        }
    }
    var changeNotice: String? {
        let moved = committedDate != nil && currentDate != nil && committedDate != currentDate
        var edited = false
        var stateChanged = false
        if case .meal(let meal, _) = target {
            stateChanged = receipt.submissionState.map { $0 != meal.state } ?? false
            if !receipt.items.isEmpty {
                let current = meal.state == .awaitingReview ? meal.submissions.last?.proposal?.items ?? meal.items : meal.items
                edited = receipt.itemID == nil && receipt.items.count != current.count
                edited = edited || receipt.items.contains { original in
                    guard let item = current.first(where: { $0.id == original.itemID }) else { return true }
                    return original.name != item.name || original.quantity != item.quantity || original.unit != item.unit
                        || original.nutrition.map { $0 != item.nutrition } == true
                        || original.provenance.map { $0 != item.provenance } == true
                        || original.uncertain.map { $0 != item.uncertain } == true
                        || (original.checks ?? []) != (item.checks ?? [])
                }
            }
        }
        if moved, let date = currentDate {
            let day = CoachReplyLines.shortDate(date)
            return edited ? String(localized: "Edited · moved to \(day)") : String(localized: "Moved to \(day)")
        }
        if edited { return String(localized: "Edited later") }
        return stateChanged ? String(localized: "Status changed later") : nil
    }
    static func macros(carbs: Double?, protein: Double?, fat: Double?) -> String {
        func grams(_ value: Double?) -> String {
            value.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(0...1)))) g") } ?? String(localized: "unknown")
        }
        return String(localized: "Carbs \(grams(carbs)) · Protein \(grams(protein)) · Fat \(grams(fat))")
    }
    /// The meal's foods as they are now, with the ones waiting for review; nil while it is not known what happened to them, and empty once the record is gone.
    private var liveItems: [UUID: FoodItem]? {
        switch target {
        case .meal(let meal, _):
            let proposed = meal.state == .awaitingReview ? meal.submissions.last?.proposal?.items ?? [] : []
            // A meal never saved has no foods of its own yet, so none was deleted.
            guard meal.isSaved || !proposed.isEmpty else { return nil }
            // A saved food stays as it is until its correction is accepted, except on that correction's own card.
            let isProposal = receipt.submissionState == .awaitingReview && meal.submissions.last?.id == receipt.turnID
            return Dictionary((meal.items + proposed).map { ($0.id, $0) }, uniquingKeysWith: { saved, proposed in isProposal ? proposed : saved })
        case .unavailable: return [:]
        default: return nil
        }
    }
    /// `removed`: the meal is still there without this food, so its row says why it has no mark.
    var itemRows: [(name: String, amount: String, kcal: String, checks: [FoodCheck], removed: Bool)] {
        // The meal's marks as they are now: a corrected mark must never linger on the card, nor an old one return once the food is deleted.
        let live = liveItems
        return receipt.items.map { ($0.name, "\($0.quantity.formatted(.number.grouping(.never))) \(FoodItem.shownUnit($0.unit))", $0.nutrition?.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—",
                             ((live == nil ? $0.checks : live?[$0.itemID]?.checks) ?? []).filter { $0.label != nil },
                             target != .unavailable && live != nil && live?[$0.itemID] == nil) }
    }
    /// What each food row counts in for portions, as the meal has it now: a corrected count must never linger on the card, and a deleted food counts nothing.
    var itemGroups: [(groups: [String]?, nutrition: NutritionValues)] {
        guard let live = liveItems else { return receipt.items.map { ($0.groups, $0.nutrition ?? NutritionValues()) } }
        return receipt.items.map { (live[$0.itemID]?.groups, live[$0.itemID]?.nutrition ?? NutritionValues()) }
    }
    /// "Your value: 80 kcal per slice" under each food whose calories are the person's own standing value.
    var itemValues: [String?] { receipt.items.map { $0.ownCalories == .remembered ? $0.ownValue.map { String(localized: "Your value: \($0.valueText)") } : nil } }
    /// The calories this card's correction gave a food, for Pip to offer to remember.
    var correctedValue: RememberedFood? {
        guard Self.write(receipt.operationKey).hasPrefix("edit_item/"), let item = receipt.items.first(where: { $0.itemID == receipt.itemID }), item.ownCalories == .corrected else { return nil }
        return item.ownValue
    }
    /// What VoiceOver reads for one food row, its check marks included.
    static func spoken(_ row: (name: String, amount: String, kcal: String, checks: [FoodCheck], removed: Bool)) -> String {
        let food = row.kcal == "—" ? String(localized: "\(row.name), \(row.amount), calories unknown") : String(localized: "\(row.name), \(row.amount), \(row.kcal) calories")
        return ([food] + row.checks.compactMap(\.label) + (row.removed ? [String(localized: "Removed")] : [])).joined(separator: ", ")
    }
    /// Energy share of carbs, protein and fat (4/4/9 kcal per gram); nil when any total is unknown.
    var macroShare: (carbs: Double, protein: Double, fat: Double)? {
        guard !receipt.items.isEmpty, let carbs = committedTotal(\.carbs), let protein = committedTotal(\.protein), let fat = committedTotal(\.fat) else { return nil }
        let energy = carbs * 4 + protein * 4 + fat * 9
        guard energy > 0 else { return nil }
        return (carbs * 4 / energy, protein * 4 / energy, fat * 9 / energy)
    }
    var macroTotals: (carbs: String, protein: String, fat: String)? {
        guard let carbs = committedTotal(\.carbs), let protein = committedTotal(\.protein), let fat = committedTotal(\.fat) else { return nil }
        func grams(_ value: Double) -> String { String(localized: "\(value.formatted(.number.precision(.fractionLength(0...1)))) g") }
        return (grams(carbs), grams(protein), grams(fat))
    }
    /// Per-dish grams for the disclosure; nil for a single dish, whose totals the legend already shows.
    var itemMacros: String? {
        guard receipt.items.count > 1 else { return nil }
        return receipt.items.map { item in
            "\(item.name): " + Self.macros(carbs: item.nutrition?.carbs, protein: item.nutrition?.protein, fat: item.nutrition?.fat)
        }.joined(separator: "\n")
    }
    var weightLabel: String? {
        guard receipt.weightID != nil, !receipt.operationKey.contains("/delete_weight/") else { return nil }
        guard let value = receipt.weightValue, let unit = receipt.weightUnit else { return String(localized: "Weight saved") }
        return String(localized: "Weight saved · \(value.formatted(.number.grouping(.never))) \(WeightEntry.shownUnit(unit))")
    }
    var canOpenTarget: Bool {
        switch target { case .meal, .workout: true; default: false }
    }
    private static func energy(_ value: Double) -> String { String(localized: "\(value.formatted(.number.precision(.fractionLength(0)))) kcal") }
}

struct CoachReceiptView: View {
    let receipt: CoachCommittedReceipt
    let target: CoachReceiptTarget
    var undoState: CoachUndoState? = nil
    var undo: () -> Void = {}
    /// Set on the newest exchange only, so an offer to remember never piles up in the chat.
    var diary: DiaryViewModel? = nil
    let open: () -> Void
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ShownPortions private var todaysPortions
    @Environment(\.portionDayID) private var today
    /// Today's plan only for a card of today's records; an earlier day's card stays in grams.
    private var portions: TrackingPlan? { Portions.plan(todaysPortions, forDay: receipt.dayID, activeDay: today) }
    private var presentation: CoachReceiptPresentation { CoachReceiptPresentation(receipt: receipt, target: target) }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 4) { receiptStatus; committedDate }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: 12) { receiptStatus; Spacer(minLength: 0); committedDate }
            }
            let groups = presentation.itemGroups, values = presentation.itemValues
            ForEach(Array(presentation.itemRows.enumerated()), id: \.offset) { index, row in
                let pills = portions.map { Portions.pills(groups: groups[index].groups, nutrition: groups[index].nutrition, sizes: $0.sizes) } ?? []
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    if !dynamicTypeSize.isAccessibilitySize { picture(row.name) }
                    VStack(alignment: .leading, spacing: 2) {
                        if dynamicTypeSize.isAccessibilitySize {
                            VStack(alignment: .leading, spacing: 2) { Text(row.name).directionFromContent(row.name); Text(row.amount).foregroundStyle(Color.diarySecondary); Text("\(row.kcal) kcal").monospacedDigit() }
                        } else {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text(row.name).lineLimit(2).directionFromContent(row.name)
                                Text(row.amount).foregroundStyle(Color.diarySecondary).lineLimit(1)
                                Spacer(minLength: 8)
                                Text(row.kcal).monospacedDigit().foregroundStyle(Color.diarySecondary)
                            }
                        }
                        if let plan = portions { PortionPills(groups: groups[index].groups, nutrition: groups[index].nutrition, sizes: plan.sizes) }
                        if let value = values[index] { Text(value).font(.caption.weight(.medium)).foregroundStyle(Color.diaryAccent).accessibilityIdentifier("coachReceiptOwnValue") }
                        ForEach(Array(row.checks.enumerated()), id: \.offset) { _, check in FoodCheckMark(check: check) }
                        if row.removed { Text("Removed").font(.caption.weight(.medium)).foregroundStyle(Color.diarySecondary) }
                    }
                }
                .padding(.vertical, 2)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(([CoachReceiptPresentation.spoken(row)] + [values[index]].compactMap(\.self) + (pills.isEmpty ? [] : [PortionPills.spoken(pills)])).joined(separator: ", "))
                .accessibilityAddTraits(.isStaticText)
                .accessibilityIdentifier("coachReceiptQuantity")
            }
            if presentation.macroShare != nil || presentation.committedNutrition != nil { Divider().overlay(Color.diaryRule).padding(.vertical, 4) }
            committedEnergy
            if let share = presentation.macroShare { macroBar(share); macroLegend }
            if let completeness = presentation.nutritionCompleteness { Text(completeness).accessibilityIdentifier("coachReceiptUnknown") }
            if let notice = presentation.changeNotice {
                Text(notice).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachReceiptChange")
            }
            if !presentation.isRemoval, let notice = presentation.targetNotice {
                Text(notice).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachReceiptTargetStatus")
            }
            if let macros = presentation.committedMacros {
                DisclosureGroup {
                    // The legend shows meal totals; the disclosure holds each dish's grams.
                    Text(presentation.itemMacros ?? macros).monospacedDigit().foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachReceiptMacros")
                } label: {
                    Text(presentation.estimateLabel ?? String(localized: "Nutrition details"))
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(minHeight: 44, alignment: .leading)
                }
                .disclosureGroupStyle(CoachReceiptDisclosureStyle())
            }
            // Actions close the card so they stay in view when a tall card sits above the composer.
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 0) { reviewButton; undoButton }
            } else {
                HStack(spacing: 12) { undoButton; Spacer(minLength: 0); reviewButton }
            }
            if let diary, undoState != .undone, let food = presentation.correctedValue { RememberFoodOffer(food: food, model: diary) }
        }
        .font(.subheadline)
        .modifier(DiarySummaryCardStyle(padding: 14))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("coachReceipt-" + receipt.operationKey)
    }
    /// The food's emoji at text size, without a tile, so the card stays a short list.
    private func picture(_ name: String) -> some View { Text(verbatim: FoodEmoji.emoji(for: name) ?? FoodEmoji.neutral).accessibilityHidden(true) }
    private var receiptStatus: some View {
        Text(undoState == .undone ? String(localized: "Undone") : presentation.committedStatus).font(.subheadline.weight(.semibold))
    }
    @ViewBuilder private var undoButton: some View {
        if undoState == .available {
            Button(action: undo) { Label("Undo", systemImage: "arrow.uturn.backward").frame(minWidth: 44, minHeight: 44) }
                .accessibilityIdentifier("coachUndo")
        }
    }
    @ViewBuilder private var committedDate: some View {
        if let date = presentation.committedDate {
            Text(CoachReplyLines.shortDate(date)).fixedSize(horizontal: false, vertical: true)
                .foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachReceiptDate")
        }
    }
    @ViewBuilder private var committedEnergy: some View {
        if let energy = presentation.committedNutrition {
            Text(energy).font(.headline).monospacedDigit().foregroundStyle(Color.diaryEnergy).accessibilityIdentifier("coachReceiptNutrition")
        }
    }
    @ViewBuilder private var macroLegend: some View {
        if let totals = presentation.macroTotals {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) { legend(totals) }
                VStack(alignment: .leading, spacing: 2) { legend(totals) }
            }
            .font(.caption.weight(.medium)).monospacedDigit()
            .accessibilityHidden(true)
        }
    }
    @ViewBuilder private func legend(_ totals: (carbs: String, protein: String, fat: String)) -> some View {
        Text("Carbs \(totals.carbs)").foregroundStyle(Color.diaryCarbs)
        Text("Protein \(totals.protein)").foregroundStyle(Color.diaryProtein)
        Text("Fat \(totals.fat)").foregroundStyle(Color.diaryFat)
    }
    /// One energy split bar in the Today macro colours.
    private func macroBar(_ share: (carbs: Double, protein: Double, fat: Double)) -> some View {
        // Canvas draws at the offered width without feeding a size back into the self-sizing table cell.
        Canvas { context, size in
            var x = 0.0
            for (part, color) in [(share.carbs, Color.diaryCarbs), (share.protein, Color.diaryProtein), (share.fat, Color.diaryFat)] {
                let width = max(0, size.width * part - 2)
                context.fill(Capsule().path(in: CGRect(x: x, y: 0, width: width, height: size.height)), with: .color(color))
                x += width + 2
            }
        }
        .frame(maxWidth: .infinity).frame(height: 6)
        .padding(.vertical, 4)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(presentation.committedMacros ?? "")
        .accessibilityIdentifier("coachReceiptMacroBar")
    }
    @ViewBuilder private var reviewButton: some View {
        if !presentation.isRemoval, receipt.mealID != nil || receipt.workoutID != nil {
            Button(action: open) {
                Group {
                    if dynamicTypeSize.isAccessibilitySize {
                        Text("Review / Edit").fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    } else {
                        Label("Review / Edit", systemImage: "square.and.pencil")
                    }
                }
                .frame(minWidth: 44, minHeight: 44)
            }
                .accessibilityLabel(String(localized: "\(presentation.currentStatus). Review / Edit"))
                .disabled(!presentation.canOpenTarget)
                .accessibilityIdentifier(receipt.mealID == nil ? "coachWorkoutLink" : "coachMealLink")
        }
    }
}

/// Make the whole nutrition row a reachable control, rather than only the native chevron.
private struct CoachReceiptDisclosureStyle: DisclosureGroupStyle {
    func makeBody(configuration: Configuration) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Button { configuration.isExpanded.toggle() } label: {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    configuration.label
                    Spacer(minLength: 0)
                    Image(systemName: configuration.isExpanded ? "chevron.down" : "chevron.forward")
                        .font(.caption.weight(.semibold))
                }
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
            }
            // A wrapped label at accessibility sizes must grow the row, not draw past the card.
            .fixedSize(horizontal: false, vertical: true)
            .buttonStyle(.plain).textSelection(.disabled)
            .accessibilityValue(configuration.isExpanded ? String(localized: "Expanded") : String(localized: "Collapsed"))
            .accessibilityIdentifier("coachReceiptDetails")
            if configuration.isExpanded { configuration.content }
        }
    }
}
