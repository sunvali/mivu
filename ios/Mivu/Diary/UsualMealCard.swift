import SwiftUI

/// Pip's offer above Today's capture buttons: the person's usual meal for this time of day, logged with one tap.
struct UsualMealCard: View {
    let usual: UsualMeal
    let model: DiaryViewModel
    let log: () -> Void
    let hide: () -> Void
    @Environment(\.dynamicTypeSize) private var typeSize
    private var foods: String { usual.meal.items.map(\.name).joined(separator: ", ") }
    var body: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
        Button(action: log) {
            layout {
                if !typeSize.isAccessibilitySize {
                    MealThumbnail(meal: usual.meal, model: model, size: 40).clipShape(.rect(cornerRadius: 14, style: .continuous))
                }
                VStack(alignment: .leading, spacing: 2) {
                    // Two lines when one is too narrow, so the dot never ends a line.
                    ViewThatFits(in: .horizontal) {
                        Text("\(usual.title) · \(usual.kcal) kcal").fixedSize()
                        VStack(alignment: .leading, spacing: 0) { Text(usual.title); Text("\(String(usual.kcal)) kcal") }
                    }
                    .font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryText)
                    Text(foods).font(.caption).foregroundStyle(Color.diarySecondary).lineLimit(typeSize.isAccessibilitySize ? nil : 2)
                }
                .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                // Quieter than Snap It, which stays the screen's one filled button.
                Text("Log", comment: "Button that logs the usual meal shown beside it").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryAccent)
                    .padding(.horizontal, 16).frame(minHeight: 34).background(Color.diaryAccent.opacity(0.12), in: .capsule).fixedSize()
            }
            .padding(.leading, typeSize.isAccessibilitySize ? 16 : 8).padding(.trailing, 12).padding(.vertical, typeSize.isAccessibilitySize ? 16 : 8)
            .frame(minHeight: 56)
            .background(Color.diarySurface, in: .rect(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Color.diaryRule))
            .contentShape(.rect(cornerRadius: 22, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(usual.title), \(usual.kcal) calories, \(foods)")
        .accessibilityHint("Logs this meal now")
        .accessibilityInputLabels([Text("Log"), Text(usual.title)])
        .accessibilityAction(named: Text("Hide for today"), hide)
        .accessibilityIdentifier("usualMealCard")
        .contentShape(.contextMenuPreview, .rect(cornerRadius: 22, style: .continuous))
        .contextMenu { Button("Hide for today", systemImage: "eye.slash", action: hide) }
    }
}
