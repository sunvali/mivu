import SwiftUI

struct DiarySummaryCardStyle: ViewModifier {
    var padding: CGFloat = 20
    var fill: Color = .diarySurface
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.colorSchemeContrast) private var contrast

    func body(content: Content) -> some View {
        content
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                RoundedRectangle(cornerRadius: 24)
                    .fill(fill)
                    .shadow(color: .black.opacity(colorScheme == .dark ? 0.18 : 0.06), radius: 10, x: 0, y: 4)
            }
            .overlay {
                RoundedRectangle(cornerRadius: 24)
                    .strokeBorder(Color.diaryRule.opacity(contrast == .increased ? 1 : 0.35), lineWidth: contrast == .increased ? 1 : 0.5)
                    .allowsHitTesting(false)
            }
    }
}

extension View {
    func diarySummaryCard(padding: CGFloat = 20, fill: Color = .diarySurface, verticalInset: CGFloat = 8) -> some View {
        modifier(DiarySummaryCardStyle(padding: padding, fill: fill)).diaryCardRow(verticalInset: verticalInset)
    }
    /// Repeat it after `duoScrollAnchor`, which on iOS 27.1 hides the row's styling from the List: white bands and dividers show.
    func diaryCardRow(verticalInset: CGFloat = 8) -> some View {
        listRowInsets(EdgeInsets(top: verticalInset, leading: 20, bottom: verticalInset, trailing: 20))
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
    }
}

struct SampleBanner: View {
    var body: some View {
        DisclosureGroup {
            Text("Every capture gets a synthetic apple estimate. Photos and text are saved, but no food recognition runs.")
                .font(.subheadline).foregroundStyle(Color.diarySecondary).padding(.top, 8)
        } label: {
            Label("Apple sample mode", systemImage: "leaf").font(.subheadline.weight(.semibold))
        }
        .tint(.diaryAccent).foregroundStyle(Color.diaryText)
        .frame(minHeight: 44).padding(.horizontal, 12).padding(.vertical, 4)
    }
}

/// The primary Today action: one photo, logged without a chat.
struct DiaryCaptureAction: View {
    let action: () -> Void
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    var body: some View {
        if reduceTransparency {
            button.buttonStyle(.borderedProminent)
        } else {
            button.buttonStyle(.glassProminent)
        }
    }
    private var button: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Label("Snap It", systemImage: "camera.fill").font(.headline)
                // Coach also takes photos; the caption says this one skips the chat.
                // Capped so the always-visible bar leaves room for the day at the largest sizes.
                Text("Instant photo log").font(.caption).opacity(0.85).dynamicTypeSize(...DynamicTypeSize.accessibility1)
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility2)
            .frame(maxWidth: .infinity, minHeight: 36) // glass adds ~13pt, so the button is ~50pt: 44pt+ to tap, short enough to show the day
        }
        .tint(.diaryAccent).foregroundStyle(Color.diaryActionText)
        .accessibilityHint("Logs one photo, no chat.")
        .accessibilityIdentifier("snapIt")
    }
}

/// A secondary entry under Snap It; by default, typing nutrition in by hand.
struct DiaryManualAction: View {
    var title: LocalizedStringKey = "Add manually"
    var systemImage = "square.and.pencil"
    let identifier: String
    let action: () -> Void
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    var body: some View {
        if reduceTransparency {
            button.buttonStyle(.bordered)
        } else {
            button.buttonStyle(.glass)
        }
    }
    private var button: some View {
        Button(action: action) {
            Label { Text(title) } icon: { Image(systemName: systemImage).foregroundStyle(Color.diaryAccent) }
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 36)
        }
        .tint(.diaryAccent)
        .accessibilityIdentifier(identifier)
    }
}

struct NutritionSummary: View {
    let totals: NutritionTotals
    let title: LocalizedStringKey
    /// Portions to show in place of grams, with the day's budget when there is one.
    let used: PortionValues?
    let budget: PortionValues?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .largeTitle) private var energySize = 48.0

    init(totals: NutritionTotals, title: LocalizedStringKey = "Recorded intake", used: PortionValues? = nil, budget: PortionValues? = nil) {
        self.totals = totals
        self.title = title
        self.used = used
        self.budget = budget
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(title).font(.subheadline.weight(.medium)).foregroundStyle(Color.diarySecondary)
            if typeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 0) {
                    energyValue
                    Text("kcal").font(.body).foregroundStyle(Color.diarySecondary)
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    energyValue
                    Text("kcal").font(.title3.weight(.medium)).foregroundStyle(Color.diarySecondary)
                }
            }
            if let used {
                PortionTiles(used: used, budget: budget)
            } else if typeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 16) {
                    metric("Protein", totals.protein, color: .diaryProtein)
                    metric("Carbs", totals.carbs, color: .diaryCarbs)
                    metric("Fat", totals.fat, color: .diaryFat)
                }
            } else {
                HStack(spacing: 0) {
                    metric("Protein", totals.protein, color: .diaryProtein).frame(maxWidth: .infinity, alignment: .leading)
                    separator
                    metric("Carbs", totals.carbs, color: .diaryCarbs).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
                    separator
                    metric("Fat", totals.fat, color: .diaryFat).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
                }
            }
            if totals.unknownItemCount > 0 {
                Text("Some nutrients are unknown. Recorded totals may be incomplete.").font(.caption).foregroundStyle(Color.diarySecondary)
            }
        }
    }
    private var energyValue: some View {
        Text(totals.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—")
            .font(.system(size: energySize, weight: .semibold, design: .default)).monospacedDigit().foregroundStyle(Color.diaryEnergy)
            .contentTransition(.numericText()).animation(reduceMotion ? nil : .snappy(duration: MivuMotion.numeric), value: totals.kcal)
            .accessibilityIdentifier("nutritionEnergy")
    }
    private var separator: some View {
        Rectangle().fill(Color.diaryRule).frame(width: 1, height: 36).padding(.horizontal, 10).accessibilityHidden(true)
    }
    private func metric(_ label: LocalizedStringKey, _ value: Double?, color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Capsule().fill(color).frame(width: 24, height: 3).accessibilityHidden(true)
            Text(label).font(.caption).foregroundStyle(color)
            Text(value.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(1)))) g") } ?? "—").font(.body.weight(.medium)).monospacedDigit().foregroundStyle(color)
        }
    }
}

/// A small dot-labelled value, as in Today's protein / carbs / fat row.
struct DiaryMetric: View {
    let title: LocalizedStringKey
    let value: String?
    let color: Color
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 3) {
                Circle().fill(color).frame(width: 7, height: 7).accessibilityHidden(true)
                Text(title).font(.caption).fixedSize(horizontal: true, vertical: false)
            }
            Text(value ?? "—").font(.system(size: 17, weight: .medium)).monospacedDigit()
        }.foregroundStyle(Color.diaryText).frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Protein, carbs and fat side by side, or stacked when large text or a long word ("Carbohidratos") leaves no room.
struct DiaryMacroRow: View {
    let protein: Double?
    let carbs: Double?
    let fat: Double?
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) { metrics(divided: true) }
            VStack(alignment: .leading, spacing: 12) { metrics(divided: false) }
        }
    }
    @ViewBuilder private func metrics(divided: Bool) -> some View {
        metric("Protein", protein, .diaryProtein)
        if divided { Divider().frame(height: 32) }
        metric("Carbs", carbs, .diaryCarbs)
        if divided { Divider().frame(height: 32) }
        metric("Fat", fat, .diaryFat)
    }
    private func metric(_ title: LocalizedStringKey, _ grams: Double?, _ color: Color) -> some View {
        DiaryMetric(title: title, value: grams.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(0)))) g") }, color: color)
    }
}

struct DiarySectionLabel: View {
    let title: LocalizedStringKey
    let symbol: String
    let color: Color
    var body: some View {
        Label { Text(title).foregroundStyle(Color.diaryText) } icon: {
            Image(systemName: symbol).foregroundStyle(color).accessibilityHidden(true)
        }.font(.headline).textCase(nil)
    }
}

extension SubmissionState {
    var color: Color {
        switch self {
        case .saved: .diarySuccess
        case .needsRetry: .diaryError
        case .captured, .waitingForConnection, .awaitingReview: .diaryWarning
        case .analyzing: .diaryAccent
        case .cancelled: .diarySecondary
        }
    }
    var title: LocalizedStringKey {
        switch self {
        case .captured: "Captured"
        case .waitingForConnection: "Waiting for connection"
        case .analyzing: "Analyzing"
        case .awaitingReview: "Awaiting review"
        case .saved: "Saved"
        case .needsRetry: "Needs retry"
        case .cancelled: "Cancelled"
        }
    }
}

extension CoachTurnState {
    /// Short row wording for the states the Coach screen explains in full; `completed` never reaches a row.
    var rowTitle: LocalizedStringKey {
        switch self {
        case .captured: "Waiting to start"
        case .analyzing: "Thinking…"
        case .waitingForConnection: "Waiting for connection"
        case .waitingForNetwork: "Offline"
        case .needsRetry: "Needs retry"
        case .needsClarification: "Needs more detail"
        case .completed: "Completed"
        }
    }
    var rowColor: Color {
        switch self {
        case .analyzing: .diaryAccent
        case .needsRetry: .diaryError
        default: .diaryWarning
        }
    }
}

extension DayStatus {
    var title: LocalizedStringKey {
        switch self {
        case .open: "Open"
        case .closed: "Closed"
        case .skipped: "Skipped"
        }
    }
    var color: Color {
        switch self {
        case .open: .diaryAccent
        case .closed: .diarySuccess
        case .skipped: .diarySecondary
        }
    }
}

struct MealThumbnail: View {
    let meal: MealReadModel
    var model: DiaryViewModel? = nil
    let size: CGFloat
    var body: some View {
        if let reference = meal.photos.first, let model {
            DiaryPhotoPreview(model: model, reference: reference, height: size).frame(width: size)
        } else {
            FoodEmojiTile(emojis: FoodEmoji.emojis(for: meal), size: size)
        }
    }
}

/// The picture of a food or meal without a photo: one emoji, two for a meal of two foods, a plate when nothing fits.
/// Decoration beside a name, so it stays silent for VoiceOver and out of the row's text.
struct FoodEmojiTile: View {
    var emojis: [String]
    let size: CGFloat
    var body: some View {
        RoundedRectangle(cornerRadius: size / 4).fill(Color.diarySummarySurface).frame(width: size, height: size)
            .overlay {
                // Two would be cut off in the small round picture of a Coach chip.
                if emojis.count > 1, size >= 36 {
                    picture(emojis[0], 0.43).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    picture(emojis[1], 0.43).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                } else {
                    picture(emojis.first ?? FoodEmoji.neutral, 0.58)
                }
            }
            .accessibilityHidden(true)
    }
    /// Sized by the tile, which already follows the text size.
    private func picture(_ emoji: String, _ share: CGFloat) -> some View {
        Text(verbatim: emoji).font(.system(size: size * share)).fixedSize().padding(size * 0.05)
    }
}

/// Swipe or long-press a meal row to delete it, always behind the confirmation meal details use.
struct MealRowDeletion: ViewModifier {
    let meal: MealReadModel
    let model: DiaryViewModel
    @State private var confirming = false
    func body(content: Content) -> some View {
        content
            // Not .destructive: that role removes the row before the person confirms.
            .swipeActions(edge: .trailing) {
                Button("Delete", systemImage: "trash") { confirming = true }.tint(.red).accessibilityIdentifier("deleteMealRow")
            }
            .contextMenu { Button("Delete meal", systemImage: "trash", role: .destructive) { confirming = true } }
            .confirmationDialog("Delete this meal?", isPresented: $confirming, titleVisibility: .visible) {
                Button("Delete meal", role: .destructive) { Task { await delete() } }.accessibilityIdentifier("confirmDeleteMealRow")
                Button("Cancel", role: .cancel) {}
            } message: { Text("This removes the meal and its attached photos from this diary.") }
    }
    private func delete() async {
        guard let owner = model.readModel?.profile.id else { return }
        await model.change { try await model.store.deleteMeal(meal.id, expectedProfileID: owner) }
    }
}

struct MealRow: View {
    let meal: MealReadModel
    var prominent = false
    var model: DiaryViewModel? = nil
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var thumbnail = 56.0
    @ShownPortions private var portions
    private var title: String { meal.displayTitle }
    private var needsReview: Bool { meal.state == .awaitingReview }
    /// A saved meal keeps its numbers; only live work replaces its status, so a stale failed turn can't mislabel it.
    private var coachState: CoachTurnState? {
        guard let state = meal.coachState, !meal.isSaved || state == .captured || state == .analyzing else { return nil }
        return state
    }
    private var statusText: Text {
        let time = meal.timePrecision == .dateOnly ? Text("Time unspecified") : MealClock.text(MealClock.label(meal))
        let estimated = meal.items.first?.provenance == .estimate ? Text(" · Estimated") : Text("")
        if let coach = coachState { return Text("\(Text(coach.rowTitle)) · \(time)") }
        return meal.state == .saved ? Text("\(time)\(estimated)") : Text("\(Text(meal.state.title)) · \(time)")
    }
    /// Combined rows read child labels, so a tagged time is spelled out in full ("7:40 PM, Jerusalem time").
    private var spokenStatus: Text? {
        guard meal.timePrecision != .dateOnly, case let clock = MealClock.label(meal), clock.tag != nil else { return nil }
        let estimated = meal.items.first?.provenance == .estimate ? Text(" · Estimated") : Text("")
        if let coach = coachState { return Text("\(Text(coach.rowTitle)) · \(Text(clock.spoken))") }
        return meal.state == .saved ? Text("\(Text(clock.spoken))\(estimated)") : Text("\(Text(meal.state.title)) · \(Text(clock.spoken))")
    }
    /// "Thinking… · 7:40 PM" on one line when it fits; large text puts the time on its own line instead of wrapping at the dot.
    private func coachStatus(_ coach: CoachTurnState) -> some View {
        let time = meal.timePrecision == .dateOnly ? Text("Time unspecified") : MealClock.text(MealClock.label(meal))
        let title = HStack(spacing: 6) {
            if coach == .analyzing { ProgressView().controlSize(.mini) }
            Text(coach.rowTitle)
        }
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 4) { title; Text("· \(time)") }.fixedSize()
            VStack(alignment: .leading, spacing: 2) { title; time }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spokenStatus ?? statusText)
    }
    @ViewBuilder private var calories: some View {
        if meal.isSaved {
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(meal.totals.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—").font(.headline).monospacedDigit()
                Text("kcal").font(.caption).foregroundStyle(Color.diarySecondary)
            }.fixedSize(horizontal: true, vertical: false)
        }
    }
    private var image: some View { MealThumbnail(meal: meal, model: model, size: thumbnail) }
    private var text: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 6) {
                Text(title).font(.body.weight(.semibold)).foregroundStyle(Color.diaryText).lineLimit(typeSize.isAccessibilitySize ? nil : 2).directionFromContent(title)
                    .accessibilityLabel(meal.spokenTitle)
                if needsReview { Circle().fill(Color.diaryWarning).frame(width: 8, height: 8).accessibilityHidden(true) }
            }
            Group {
                if let coach = coachState { coachStatus(coach) }
                else if let spokenStatus { statusText.accessibilityLabel(spokenStatus) } else { statusText }
            }
            .font(.subheadline).foregroundStyle(coachState?.rowColor ?? (meal.state == .saved ? Color.diarySecondary : meal.state.color))
            if meal.isSaved, let plan = portions, let line = Portions.line(Portions.used(meal.items, sizes: plan.sizes)) {
                Text(line).font(.caption).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("mealPortions")
            }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if typeSize.isAccessibilitySize {
                image.accessibilityHidden(true)
                text
                calories
            } else {
                HStack(spacing: 12) {
                    image.accessibilityHidden(true)
                    text.frame(maxWidth: .infinity, alignment: .leading)
                    calories
                }
            }
            MacroBar(totals: meal.totals).padding(.leading, typeSize.isAccessibilitySize ? 0 : thumbnail + 12)
        }
        .frame(minHeight: 56)
        .accessibilityElement(children: .combine)
        .accessibilityValue(needsReview ? Text("Needs review") : Text(""))
    }
}

/// Protein, carbs and fat as shares of one thin bar; hidden when every macro is unknown.
struct MacroBar: View {
    let totals: NutritionTotals
    var body: some View {
        let parts: [(Double, Color)] = [(totals.protein ?? 0, .diaryProtein), (totals.carbs ?? 0, .diaryCarbs), (totals.fat ?? 0, .diaryFat)]
        let sum = parts.reduce(0) { $0 + $1.0 }
        if sum > 0 {
            GeometryReader { proxy in
                HStack(spacing: 2) {
                    ForEach(parts.indices, id: \.self) { index in
                        if parts[index].0 > 0 {
                            Capsule().fill(parts[index].1).frame(width: max(4, (proxy.size.width - 4) * parts[index].0 / sum))
                        }
                    }
                }
            }
            .frame(height: 4)
            .accessibilityHidden(true)
        }
    }
}

extension NutritionProvenance {
    var description: String {
        switch self {
        case .sample: String(localized: "Synthetic apple estimate")
        case .user: String(localized: "Edited by you")
        case .confirmedLabel: String(localized: "From package label")
        case .identifiedSource: String(localized: "Retrieved nutrition source")
        case .estimate: String(localized: "Estimated nutrition")
        }
    }
}

extension FoodItem {
    /// "Estimated nutrition · ChatGPT": the provenance plus the Coach model that produced it, unless the person edited it.
    var sourceCaption: String {
        if remembered == true, let value = RememberedFood(self) { return String(localized: "Your value: \(value.valueText)") }
        return [provenance.description, provenance == .user ? nil : estimatedByLabel].compactMap { $0 }.joined(separator: " · ")
    }
}

struct DiarySectionHeader: View {
    let title: LocalizedStringKey
    @Environment(\.isWideLayout) private var isWide

    var body: some View {
        Text(title).font(.title3.weight(.bold)).foregroundStyle(Color.diaryText).textCase(nil)
            // Sideways the list can drop its side margin, so line up with the cards explicitly.
            .listRowInsets(isWide ? EdgeInsets(top: 8, leading: 20, bottom: 8, trailing: 20) : nil)
    }
}
