import SwiftUI

/// Settings: the calories the person taught Pip, to see, change, add and delete.
struct RememberedFoodsView: View {
    @Bindable var model: DiaryViewModel
    @State private var editing: RememberedFood?
    @State private var adding = false
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var tileSize = 36.0
    private var foods: [RememberedFood] { model.rememberedFoods.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending } }

    var body: some View {
        Form {
            Section {
                ForEach(foods) { food in
                    Button { editing = food } label: {
                        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 12))
                        layout {
                            if !typeSize.isAccessibilitySize { FoodEmojiTile(emojis: [FoodEmoji.emoji(for: food.name)].compactMap(\.self), size: tileSize) }
                            Text(food.name).directionFromContent(food.name).foregroundStyle(Color.diaryText).frame(minWidth: 80, maxWidth: .infinity, alignment: .leading)
                            Text(food.valueText).monospacedDigit().foregroundStyle(Color.diarySecondary).layoutPriority(1)
                        }
                        .multilineTextAlignment(.leading).frame(minHeight: 44).contentShape(.rect)
                    }
                    .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
                    .accessibilityIdentifier("rememberedFood")
                    .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { Task { _ = await model.forget(food) } } }
                }
                Button("Add a food", systemImage: "plus") { adding = true }.frame(minHeight: 44).accessibilityIdentifier("addRememberedFood")
            } footer: {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Pip uses your calories for these foods instead of an estimate. Meals you already logged stay as they are.")
                    Text("You can also tell Pip, for example: “Remember my oat milk is 45 kcal per 100 ml.”")
                }
            }
        }
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle("Foods Pip remembers").navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .sheet(item: $editing) { RememberedFoodEditor(model: model, food: $0) }
        .sheet(isPresented: $adding) { RememberedFoodEditor(model: model, food: nil) }
    }
}

/// One food, its calories and what they are for.
struct RememberedFoodEditor: View {
    let model: DiaryViewModel
    let food: RememberedFood?
    @State private var name: String
    @State private var kcal: String
    @State private var unit: String
    @State private var saving = false
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    private enum Field { case name, calories }
    @FocusState private var focused: Field?
    private static let units = ["g", "ml", "slice", "piece", "cup", "glass", "bowl", "serving", "tbsp", "tsp", "can", "bottle"]

    init(model: DiaryViewModel, food: RememberedFood?) {
        self.model = model; self.food = food
        _name = State(initialValue: food?.name ?? ""); _unit = State(initialValue: food?.unit ?? "g")
        _kcal = State(initialValue: food.map { $0.kcal.formatted(.number.precision(.fractionLength(0...1)).grouping(.never)) } ?? "")
    }
    private var edited: RememberedFood? {
        // An untouched number keeps its full precision: 83.3 on screen can be 250 for three slices.
        let number = food.flatMap { kcal == $0.kcal.formatted(.number.precision(.fractionLength(0...1)).grouping(.never)) ? $0.kcal : nil }
            ?? Double(kcal.replacingOccurrences(of: ",", with: "."))
        return number.flatMap { RememberedFood(name: name, kcal: $0, per: ["g", "ml"].contains(unit) ? 100 : 1, unit: unit) }
    }
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent("Food") { TextField("Bread", text: $name).multilineTextAlignment(typeSize.isAccessibilitySize ? .leading : .trailing).focused($focused, equals: .name).accessibilityIdentifier("rememberedName") }
                        .frame(minHeight: 44).contentShape(.rect).onTapGesture { focused = .name }
                    LabeledContent("Calories") {
                        TextField(text: $kcal, prompt: Text(verbatim: "80")) { Text("Calories") }.keyboardType(.decimalPad).multilineTextAlignment(typeSize.isAccessibilitySize ? .leading : .trailing).monospacedDigit().focused($focused, equals: .calories).accessibilityIdentifier("rememberedCalories")
                    }.frame(minHeight: 44).contentShape(.rect).onTapGesture { focused = .calories }
                    Picker(String(localized: "For", comment: "What amount the calories are for, such as 100 g or 1 slice"), selection: $unit) {
                        ForEach(Self.units.contains(unit) ? Self.units : [unit] + Self.units, id: \.self) { unit in
                            Text(verbatim: "\(["g", "ml"].contains(unit) ? 100.formatted() : 1.formatted()) \(FoodItem.shownUnit(unit))").tag(unit)
                        }
                    }.frame(minHeight: 44).accessibilityIdentifier("rememberedUnit")
                } footer: { Text("Used for foods you log from now on.") }
                if let food {
                    Button("Delete", systemImage: "trash", role: .destructive) { Task { saving = true; defer { saving = false }; if await model.forget(food) { dismiss() } } }
                        .foregroundStyle(Color.diaryError).frame(minHeight: 44).accessibilityIdentifier("deleteRememberedFood")
                }
                if let message = model.errorMessage { Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) } }
            }
            .scrollDismissesKeyboard(.interactively)
            .scrollContentBackground(.hidden).background(Color.diaryCanvas).foregroundStyle(Color.diaryText).tint(.diaryAccent)
            .navigationTitle(food == nil ? "Add a food" : "Your value").navigationBarTitleDisplayMode(.inline)
            .onAppear { if food == nil { focused = .name } }
            .disabled(saving)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { Task { saving = true; defer { saving = false }; if let edited, await model.remember(edited, replacing: food) { dismiss() } } }
                        .disabled(edited == nil).accessibilityIdentifier("saveRememberedFood")
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Under the receipt of a calorie correction: one tap makes the corrected calories the food's standing value.
struct RememberFoodOffer: View {
    let food: RememberedFood
    /// Read here, not in the timeline row, which is rebuilt only when its exchange changes.
    let model: DiaryViewModel
    @State private var accepted = false
    @State private var editing: RememberedFood?
    @Environment(\.dynamicTypeSize) private var typeSize
    private var kept: RememberedFood? {
        model.rememberedFoods.first { $0.names(food.name) && $0.measures(food.unit) }.flatMap { accepted || $0.valueText == food.valueText ? $0 : nil }
    }

    var body: some View {
        let layout = typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 12))
        VStack(alignment: .leading, spacing: 8) {
            Divider().overlay(Color.diaryRule)
            layout {
                if let kept {
                    Label { Text("Pip remembers: \(kept.valueText)") } icon: { Image(systemName: "checkmark").foregroundStyle(Color.diarySuccess) }
                        .frame(maxWidth: .infinity, alignment: .leading).accessibilityIdentifier("foodRemembered")
                    Button { editing = kept } label: { Text("Change", comment: "Button that edits the calories Pip remembers for a food").fontWeight(.semibold).foregroundStyle(Color.diaryAccent).frame(minWidth: 44, minHeight: 44) }
                        .accessibilityLabel("Change the calories for \(kept.name)").accessibilityIdentifier("changeRememberedFood")
                } else {
                    Text("Use \(food.valueText) for \(food.name) from now on?").frame(maxWidth: .infinity, alignment: .leading)
                    Button {
                        Task {
                            accepted = await model.remember(food)
                            if accepted { AccessibilityNotification.Announcement(String(localized: "Pip remembers: \(food.valueText)")).post() }
                        }
                    } label: {
                        Text("Remember", comment: "Button: Pip keeps the calories shown beside it for this food").fontWeight(.semibold).foregroundStyle(Color.diaryAccent)
                            .padding(.horizontal, 16).frame(minHeight: 36).background(Color.diaryAccent.opacity(0.12), in: .capsule).frame(minHeight: 44)
                    }
                    .accessibilityIdentifier("rememberFood")
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
        .font(.subheadline).foregroundStyle(Color.diaryText).tint(.diaryAccent).buttonStyle(.borderless)
        .sensoryFeedback(.success, trigger: accepted) { _, accepted in accepted }
        .sheet(item: $editing) { RememberedFoodEditor(model: model, food: $0) }
    }
}
