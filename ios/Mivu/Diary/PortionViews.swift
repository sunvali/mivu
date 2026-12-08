import SwiftUI

extension EnvironmentValues {
    /// The portions plan of the day on screen; nil when that day counts calories and grams.
    @Entry var portionPlan: TrackingPlan? = nil
    /// The day `portionPlan` belongs to at the root: today's. A card for another day must not borrow it.
    @Entry var portionDayID: UUID? = nil
}

/// The plan to draw portions with, or nil to draw grams: the day's plan unless the person flipped the Portions | Grams switch.
@MainActor @propertyWrapper struct ShownPortions: DynamicProperty {
    @Environment(\.portionPlan) private var plan
    @AppStorage("portionsShowGrams", store: DiaryLaunch.defaults) private var showGrams = false
    var wrappedValue: TrackingPlan? { showGrams ? nil : plan }
}

extension FoodGroup {
    var color: Color { switch self { case .protein: .diaryProtein; case .carb: .diaryCarbs; case .fat: .diaryFat } }
}

/// Flips Today and the meal screens between portions and exact grams. Two full-size buttons rather than a segmented
/// control, which stays 31 points tall and does not grow with the text size.
struct PortionSwitch: View {
    @Binding var showGrams: Bool

    var body: some View {
        HStack(spacing: 4) {
            side(String(localized: "Portions", comment: "Tracking in portions: the switch on Today and the choice in Goals"), grams: false, id: "portionSwitch-portions")
            side(String(localized: "Grams", comment: "Switch on Today: show protein, carbs and fat as exact grams"), grams: true, id: "portionSwitch-grams")
        }
        .padding(3).background(Color.diarySummarySurface, in: Capsule())
    }

    private func side(_ title: String, grams: Bool, id: String) -> some View {
        let selected = showGrams == grams
        return Button { showGrams = grams } label: {
            Text(title).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(selected ? Color.diaryText : Color.diarySecondary)
                .background(Capsule().fill(selected ? Color.diarySurface : .clear))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : []).accessibilityIdentifier(id)
    }
}

/// Portions per group, with the budget and what is left when the day has one.
struct PortionTiles: View {
    let used: PortionValues
    var budget: PortionValues? = nil
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        // Stacked at accessibility sizes: three columns cannot hold "3½ of 3".
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 16)) : AnyLayout(HStackLayout(alignment: .top, spacing: 12))
        layout { ForEach(FoodGroup.allCases, id: \.self) { tile($0) } }
            .accessibilityElement(children: .contain).accessibilityIdentifier("portionTiles")
    }

    private func tile(_ group: FoodGroup) -> some View {
        let eaten = used[group] ?? 0, limit = budget?[group]
        return VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 3) {
                Circle().fill(group.color).frame(width: 7, height: 7)
                Text(group.title).font(.caption).fixedSize(horizontal: true, vertical: false)
            }
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                Text(Portions.shown(eaten)).font(.system(size: 17, weight: .medium)).monospacedDigit()
                if let limit {
                    Text("of \(Portions.shown(limit))", comment: "A day's portion budget after the portions eaten, e.g. 3 of 5")
                        .font(.subheadline).foregroundStyle(Color.diarySecondary)
                }
            }
            if let limit, limit > 0 { ProgressView(value: min(eaten / limit, 1)).tint(group.color) }
            if let caption = Portions.caption(used: eaten, budget: limit) {
                // Over is said with a symbol and words, never by colour alone.
                Label { Text(caption) } icon: { if Portions.isOver(used: eaten, budget: limit) { Image(systemName: "exclamationmark.circle") } }
                    .labelStyle(.titleAndIcon).font(.caption)
                    .foregroundStyle(Portions.isOver(used: eaten, budget: limit) ? Color.diaryText : Color.diarySecondary)
            }
        }
        .foregroundStyle(Color.diaryText).frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore).accessibilityLabel(Portions.spoken(group, used: eaten, budget: limit))
    }
}

/// What one food cost, beside its amount: "2 protein", or "Free".
struct PortionPills: View {
    let pills: [Portions.Pill]

    init(groups: [String]?, nutrition: NutritionValues, sizes: PortionValues) { pills = Portions.pills(groups: groups, nutrition: nutrition, sizes: sizes) }
    init(item: FoodItem, sizes: PortionValues) { self.init(groups: item.groups, nutrition: item.nutrition, sizes: sizes) }

    /// What VoiceOver adds to the food's row.
    static func spoken(_ pills: [Portions.Pill]) -> String { pills.map(\.text).joined(separator: ", ") }

    var body: some View {
        if !pills.isEmpty {
            HStack(spacing: 6) {
                ForEach(Array(pills.enumerated()), id: \.offset) { _, pill in
                    let color: Color = if case .counted(let group, _) = pill { group.color } else { .diaryAccent }
                    Text(pill.text).font(.caption.weight(.semibold)).foregroundStyle(color)
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(color.opacity(0.12), in: Capsule())
                }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(Self.spoken(pills)).accessibilityIdentifier("portionPill")
        }
    }
}
