import SwiftUI

extension FoodCheck.Level {
    /// Each level has its own shape, so the mark never depends on colour alone.
    var symbol: String {
        switch self {
        case .contains: "exclamationmark.triangle.fill"
        case .may: "questionmark.circle.fill"
        case .none: "checkmark.circle"
        }
    }
    var tone: Color {
        switch self {
        case .contains: .diaryError
        case .may: .diaryWarning
        case .none: .diarySecondary
        }
    }
}

/// One food check as a quiet caption: a toned icon and plain text.
struct FoodCheckMark: View {
    let check: FoodCheck
    var body: some View {
        if let label = check.label {
            Label { Text(label).foregroundStyle(check.level == .none ? Color.diarySecondary : Color.diaryText) }
                icon: { Image(systemName: check.level.symbol).foregroundStyle(check.level.tone) }
                .font(.caption.weight(.medium))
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
                HStack(spacing: 12) {
                    ForEach(Array(checks.enumerated()), id: \.offset) { _, check in FoodCheckMark(check: check) }
                    Image(systemName: "info.circle").font(.caption).foregroundStyle(Color.diarySecondary).accessibilityHidden(true)
                }
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint("Shows why")
            .accessibilityIdentifier("foodCheckMark")
        }
    }
}

/// Why a food got its marks, and the way to correct them through Pip.
struct FoodCheckSheet: View {
    let food: String
    let checks: [FoodCheck]
    let tellPip: () -> Void
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    ForEach(Array(checks.enumerated()), id: \.offset) { _, check in
                        VStack(alignment: .leading, spacing: 8) {
                            Label { Text(check.label ?? "").font(.title3.weight(.semibold)) }
                                icon: { Image(systemName: check.level.symbol).font(.title3).foregroundStyle(check.level.tone) }
                            Text(check.reason).font(.body).accessibilityIdentifier("foodCheckReason")
                        }
                    }
                    Text("This is an estimate from the food's name and photo. Mivu cannot prove what a food contains, so check the label when it matters.")
                        .font(.footnote).foregroundStyle(Color.diarySecondary)
                    DiaryManualAction(title: "Not right? Tell Pip", systemImage: "sparkles", identifier: "foodCheckTellPip") { dismiss(); tellPip() }
                        .padding(.top, 8)
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(24)
            }
            .background(Color.diaryCanvas)
            .navigationTitle(food).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}
