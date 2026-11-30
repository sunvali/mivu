import SwiftUI

extension FoodCheck.Level {
    /// Each level has its own outlined shape, so the mark stays quiet and never depends on colour alone.
    var symbol: String {
        switch self {
        case .contains: "exclamationmark.triangle"
        case .may: "questionmark.circle"
        case .notExpected: "checkmark.circle"
        }
    }
    var tone: Color {
        switch self {
        case .contains: .diaryError
        case .may: .diaryWarning
        case .notExpected: .diarySecondary
        }
    }
}

/// One food check as a quiet caption: a toned icon and plain text.
struct FoodCheckMark: View {
    let check: FoodCheck
    var body: some View {
        if let label = check.label {
            // An HStack, not a Label: a Label's icon column is too wide for a caption.
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Image(systemName: check.level.symbol).foregroundStyle(check.level.tone).accessibilityHidden(true)
                Text(label).foregroundStyle(check.level == .notExpected ? Color.diarySecondary : Color.diaryText)
            }
            .font(.caption.weight(.medium))
            .accessibilityElement(children: .combine)
        }
    }
}

/// What a watched chip switches on, shown where the chips are chosen. Empty without one.
struct FoodWatchNote: View {
    let tags: [String]
    var body: some View {
        if !FoodWatch.active(tags).isEmpty {
            Text("Pip marks gluten on the foods it logs. It is an estimate, not medical advice, so check the label when it matters.")
                .font(.subheadline).foregroundStyle(Color.diarySecondary).fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("foodWatchNote")
        }
    }
}

/// A food's marks as one tap target that opens their reasons. Shows nothing for an unchecked food.
struct FoodCheckButton: View {
    let checks: [FoodCheck]
    let action: () -> Void
    init(_ item: FoodItem, action: @escaping () -> Void) { checks = (item.checks ?? []).filter { $0.label != nil }; self.action = action }
    var body: some View {
        if !checks.isEmpty {
            Button(action: action) {
                HStack(spacing: 10) {
                    ForEach(Array(checks.enumerated()), id: \.offset) { _, check in FoodCheckMark(check: check) }
                    Image(systemName: "chevron.forward").font(.caption2.weight(.semibold)).foregroundStyle(Color.diarySecondary).accessibilityHidden(true)
                }
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(Capsule().fill(Color.diarySummarySurface))
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Shows why and lets you change it")
            .accessibilityIdentifier("foodCheckMark")
        }
    }
}

/// Why a food got its marks, with two ways to correct them: set the level here, or tell Pip.
struct FoodCheckSheet: View {
    let food: String
    let checks: [FoodCheck]
    /// Saves a level the person picked themselves.
    let set: (FoodCheck, FoodCheck.Level) async -> Void
    let tellPip: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var saving = false
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ForEach(Array(checks.enumerated()), id: \.offset) { _, check in
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Image(systemName: check.level.symbol).foregroundStyle(check.level.tone).accessibilityHidden(true)
                                Text(check.label ?? "")
                            }.font(.title3.weight(.semibold)).accessibilityElement(children: .combine)
                            Text(check.shownReason).font(.body).accessibilityIdentifier("foodCheckReason")
                            Text("Mark it yourself").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diarySecondary).padding(.top, 8)
                            VStack(spacing: 0) {
                                ForEach(FoodCheck.Level.allCases, id: \.self) { level in
                                    if level != .contains { Divider().overlay(Color.diaryRule) }
                                    Button {
                                        guard level != check.level else { dismiss(); return }
                                        saving = true
                                        Task { await set(check, level); dismiss() }
                                    } label: {
                                        HStack(spacing: 10) {
                                            Image(systemName: level.symbol).foregroundStyle(level.tone).frame(width: 24)
                                            Text(check.label(at: level) ?? "").foregroundStyle(Color.diaryText)
                                            Spacer(minLength: 8)
                                            if level == check.level { Image(systemName: "checkmark").font(.body.weight(.semibold)).foregroundStyle(Color.diaryAccent) }
                                        }
                                        .frame(minHeight: 48).contentShape(Rectangle())
                                    }
                                    .buttonStyle(.plain)
                                    .accessibilityAddTraits(level == check.level ? [.isSelected] : [])
                                    .accessibilityIdentifier("foodCheckSet-" + level.rawValue)
                                }
                            }
                            .padding(.horizontal, 16)
                            .background(RoundedRectangle(cornerRadius: 16).fill(Color.diarySurface))
                        }
                    }
                    Text("This is an estimate from the food's name and photo, not medical advice. Mivu cannot prove what a food contains, so check the label and follow your doctor's or dietitian's guidance.")
                        .font(.footnote).foregroundStyle(Color.diarySecondary)
                    DiaryManualAction(title: "Not right? Tell Pip", systemImage: "sparkles", identifier: "foodCheckTellPip") { dismiss(); tellPip() }
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(24)
            }
            .disabled(saving)
            .background(Color.diaryCanvas)
            .navigationTitle(food).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

/// The marked foods of a Progress range, day by day, newest first.
struct FoodExposureDetail: View {
    let title: String
    let exposures: [FoodExposure]
    private var days: [(date: String, foods: [FoodExposure])] {
        Dictionary(grouping: exposures, by: \.localDate).sorted { $0.key > $1.key }.map { ($0.key, $0.value) }
    }
    var body: some View {
        List {
            if exposures.isEmpty {
                Section { ProgressPlaceholder(symbol: "checkmark.circle", text: String(localized: "No marked foods in this range.")) }
            }
            ForEach(days, id: \.date) { day in
                Section(DiaryWeek.format(day.date, "EEE d MMM")) {
                    ForEach(Array(day.foods.enumerated()), id: \.offset) { _, food in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(food.name).foregroundStyle(Color.diaryText).directionFromContent(food.name)
                            FoodCheckMark(check: food.check)
                        }
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .accessibilityElement(children: .combine)
                    }
                }
            }
            Section {} footer: {
                Text("Foods marked as containing gluten, or possibly containing it. These are estimates from your log, not medical advice.")
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .accessibilityIdentifier("foodExposureList")
    }
}
