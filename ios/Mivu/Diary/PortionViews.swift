import SwiftUI

extension EnvironmentValues {
    /// The portions plan of the day on screen; nil when that day counts calories and grams.
    @Entry var portionPlan: TrackingPlan? = nil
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
    static func spoken(_ pills: [Portions.Pill]) -> String { pills.map(text).joined(separator: ", ") }
    private static func text(_ pill: Portions.Pill) -> String {
        switch pill {
        case .counted(let group, let shown): group.counted(shown)
        case .free: String(localized: "Free", comment: "A food that costs no portions, such as salad vegetables")
        }
    }

    var body: some View {
        if !pills.isEmpty {
            HStack(spacing: 6) {
                ForEach(Array(pills.enumerated()), id: \.offset) { _, pill in
                    let color: Color = if case .counted(let group, _) = pill { group.color } else { .diaryAccent }
                    Text(Self.text(pill)).font(.caption.weight(.semibold)).foregroundStyle(color)
                        .padding(.horizontal, 8).padding(.vertical, 3)
                        .background(color.opacity(0.12), in: Capsule())
                }
            }
            .accessibilityElement(children: .ignore).accessibilityLabel(Self.spoken(pills)).accessibilityIdentifier("portionPill")
        }
    }
}
