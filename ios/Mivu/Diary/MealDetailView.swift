import Observation
import SwiftUI

/// Editable state for one food item, kept outside `MealDetailView` when the meal can move between Coach and its side pane.
@MainActor @Observable final class FoodItemEditDraft: Identifiable {
    let id = UUID()
    /// The diary this editor was opened in: a later restore or profile selection makes it stale, even with identical IDs.
    let ownership: DiarySelectionOwnership
    let restoreGeneration: Int
    let mealID: UUID
    let item: FoodItem
    let revision: Int?
    let submissionID: UUID?
    let plan: TrackingPlan?
    var showDetails = false
    var name: String
    var quantity: String
    var unit: String
    var kcal: String
    var carbs: String
    var protein: String
    var fat: String
    var explicitNutrients: Set<String> = []
    /// The portion groups as chosen here; nil until a chip is touched on a food that was never grouped.
    var groups: [String]?
    /// Turned on by the person: the corrected calories become this food's standing value too.
    var remembers = false

    convenience init?(model: DiaryViewModel, mealID: UUID, item: FoodItem, revision: Int?, submissionID: UUID?, plan: TrackingPlan?) {
        guard let selection = model.selection, !model.isChangingProfile else { return nil }
        self.init(ownership: selection, restoreGeneration: model.restoreGeneration, mealID: mealID, item: item, revision: revision, submissionID: submissionID, plan: plan)
    }

    init(ownership: DiarySelectionOwnership, restoreGeneration: Int, mealID: UUID, item: FoodItem, revision: Int?, submissionID: UUID?, plan: TrackingPlan?) {
        self.ownership = ownership; self.restoreGeneration = restoreGeneration
        self.mealID = mealID; self.item = item; self.revision = revision; self.submissionID = submissionID; self.plan = plan
        name = item.name; quantity = String(item.quantity); unit = item.unit
        kcal = item.nutrition.kcal.map { String($0) } ?? ""
        carbs = item.nutrition.carbs.map { String($0) } ?? ""
        protein = item.nutrition.protein.map { String($0) } ?? ""
        fat = item.nutrition.fat.map { String($0) } ?? ""
        groups = item.groups
    }

    func setNutrient(_ key: String, to value: String) {
        switch key {
        case "kcal": kcal = value
        case "carbs": carbs = value
        case "protein": protein = value
        case "fat": fat = value
        default: return
        }
        explicitNutrients.insert(key)
    }

    var hasChanges: Bool {
        !explicitNutrients.isEmpty || groups != item.groups || name != item.name || quantity != String(item.quantity) || unit != item.unit
            || kcal != (item.nutrition.kcal.map { String($0) } ?? "")
            || carbs != (item.nutrition.carbs.map { String($0) } ?? "")
            || protein != (item.nutrition.protein.map { String($0) } ?? "")
            || fat != (item.nutrition.fat.map { String($0) } ?? "")
    }

    func isCurrent(in model: DiaryViewModel) -> Bool {
        model.selection == ownership && model.restoreGeneration == restoreGeneration && !model.isChangingProfile
    }

    /// Writes for the diary the editor was opened in; `change` then refuses if the selection moves while it runs.
    private func write(in model: DiaryViewModel, _ operation: (UUID) async throws -> Void) async -> Bool {
        guard isCurrent(in: model) else { return false }
        let owner = ownership.identity.profileID
        return await model.change { try await operation(owner) } && isCurrent(in: model)
    }

    func save(_ updated: FoodItem, explicitNutrients: Set<String>, in model: DiaryViewModel) async -> Bool {
        await write(in: model) { owner in
            try await model.store.editItem(mealID: mealID, item: updated.droppingChecks(ifRenamedFrom: item), explicitNutrients: explicitNutrients,
                                           reviewSubmissionID: submissionID, expectedRevision: revision, expectedProfileID: owner)
        }
    }

    /// The value the typed calories stand for, offered only when they were typed.
    var value: RememberedFood? {
        guard explicitNutrients.contains("kcal"), let edited, let result = try? diaryCorrectedItem(edited, previous: item, explicitNutrients: explicitNutrients) else { return nil }
        return RememberedFood(result)
    }

    func deleteFood(in model: DiaryViewModel) async -> Bool {
        guard let revision else { return false }
        return await write(in: model) { owner in try await model.store.deleteItem(mealID: mealID, itemID: item.id, expectedRevision: revision, expectedProfileID: owner) }
    }

    func deleteMeal(in model: DiaryViewModel) async -> Bool {
        await write(in: model) { owner in try await model.store.deleteMeal(mealID, expectedProfileID: owner) }
    }

    func number(_ text: String) -> Double? { Double(text.replacingOccurrences(of: ",", with: ".")) }

    var edited: FoodItem? {
        guard !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !unit.isEmpty, let amount = number(quantity), amount >= 0, amount <= 100_000, amount.isFinite else { return nil }
        let inputs = [kcal, carbs, protein, fat]
        guard inputs.allSatisfy({ $0.isEmpty || number($0).map { $0 >= 0 && $0.isFinite && $0 <= 10_000_000 } == true }) else { return nil }
        var updated = item
        updated.name = name; updated.quantity = amount; updated.unit = unit; updated.groups = groups
        let values = inputs.map(number)
        updated.nutrition = NutritionValues(kcal: values[0], carbs: values[1], protein: values[2], fat: values[3])
        guard (try? validateItems([updated])) != nil else { return nil }
        return updated
    }
}

/// Owns an active food-item editor above the Coach/side-pane split so rotating or folding keeps the sheet and unsaved edits.
@MainActor @Observable final class FoodItemEditHost {
    var active: FoodItemEditDraft?

    func clear() { active = nil }

    func reconcile(pane: CoachPane?) {
        guard let active else { return }
        if pane != .meal(active.mealID) { self.active = nil }
    }
}

extension EnvironmentValues {
    @Entry var foodItemEditHost: FoodItemEditHost? = nil
}

struct FoodItemEditorSheet: View {
    @Bindable var model: DiaryViewModel
    @Bindable var draft: FoodItemEditDraft
    let openChat: OpenDiaryCoachAction
    let onDismissMeal: () -> Void
    let onClose: () -> Void

    var body: some View {
        let meal = model.meal(draft.mealID)
        let saved = draft.submissionID == nil && meal?.state == .saved
        let several = (meal?.items.count ?? 0) > 1
        FoodItemEditor(draft: draft, errorMessage: { model.errorMessage },
                       deleteFood: saved && several ? { await draft.deleteFood(in: model) } : nil,
                       deleteMeal: saved && !several ? { await deleteMeal() } : nil,
                       askPip: meal.map { meal in { askPip(about: draft.item, in: meal) } }) { updated, explicitNutrients in
            guard await draft.save(updated, explicitNutrients: explicitNutrients, in: model) else { return false }
            // The meal is saved either way; a value that could not be kept shows the diary's own error.
            if draft.remembers, let value = draft.value { _ = await model.remember(value) }
            return true
        }
    }

    private func deleteMeal() async -> Bool {
        let deleted = await draft.deleteMeal(in: model)
        if deleted { onDismissMeal() }
        return deleted
    }

    private func askPip(about item: FoodItem, in meal: MealReadModel) {
        guard draft.isCurrent(in: model) else { onClose(); return }
        let selection = draft.ownership
        let day = model.day(meal.dayID).map { DiaryWeek.format($0.localDate, "EEE d MMM") }
        let text = day.map { String(localized: "About the \(item.name) from \($0): ") } ?? String(localized: "About the \(item.name): ")
        let target: CoachSeekTarget = meal.sourceTurnID.map { .turn($0) } ?? .day(meal.dayID)
        onClose()
        let reply = CoachReply(target: .item(mealID: meal.id, itemID: item.id), excerpt: String(item.name.prefix(280)))
        if openChat(target, draft: text, reply: reply, expectedSelection: selection) { onDismissMeal() }
    }
}

struct MealDetailView: View {
    @Bindable var model: DiaryViewModel
    let mealID: UUID
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openDiaryCoach) private var openChat
    @Environment(\.foodItemEditHost) private var foodItemEditHost
    @Environment(ChatGPTConnection.self) private var connection: ChatGPTConnection?
    @State private var showCorrection = false
    @State private var showManualNutrition = false
    @State private var localFoodEdit: FoodItemEditDraft?
    @State private var checkedItem: FoodItem?
    private enum Deletion { case meal, photo(UUID), food(FoodItem, revision: Int) }
    @State private var deletion: Deletion?
    @State private var showMove = false
    @State private var showScale = false
    @State private var movedDayID: UUID?
    @State private var viewingPhoto: DiaryPhotoReference?
    /// The photo shown beside the meal when sideways; nil means the first.
    @State private var stagedPhotoID: UUID?
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.isWideLayout) private var isWide
    @ScaledMetric(relativeTo: .body) private var foodTileSize = 40.0
    @AppStorage("portionsShowGrams", store: DiaryLaunch.defaults) private var showGrams = false
    /// This meal's own day decides, wherever the meal was opened from.
    private var dayPlan: TrackingPlan? { model.meal(mealID).flatMap { model.portionPlan(forDay: $0.dayID) } }
    private var portions: TrackingPlan? { showGrams ? nil : dayPlan }
    var body: some View {
        Group {
            if let meal = model.meal(mealID), let snapshot = model.readModel {
                // Sideways with photos, the photo stays in view on the left while the details scroll on the right.
                // The list is `primary`, so it keeps its scroll and edits as the phone turns.
                let photosBeside = isWide && !meal.photos.isEmpty
                DuoSplit(showsSecondary: photosBeside, secondaryLeading: true) {
                List {
                    if let photo = meal.photos.first, !photosBeside {
                        Section {
                            Button { viewingPhoto = photo } label: {
                                DiaryPhotoPreview(model: model, reference: photo, height: 240)
                                    .clipShape(RoundedRectangle(cornerRadius: 24))
                            }
                            .buttonStyle(.plain).accessibilityLabel("Meal photo")
                            .accessibilityHint("Open full-screen photo viewer").accessibilityIdentifier("viewMealPhoto")
                            .listRowInsets(EdgeInsets(top: 8, leading: 20, bottom: 0, trailing: 20))
                            .listRowSeparator(.hidden).listRowBackground(Color.clear)
                        }
                    }
                    Section { mealSummary(meal, snapshot: snapshot).diarySummaryCard() }
                    if let review = meal.submissions.last(where: { $0.state == .awaitingReview }), let proposal = review.proposal {
                        Section("Review estimate") {
                            Text("Check the portions before marking this reviewed. This proposal does not count in totals until you save it.")
                                .font(.subheadline).foregroundStyle(Color.diarySecondary)
                            NutritionSummary(totals: nutritionTotals(proposal.items), title: "Estimated totals", used: portions.map { Portions.used(proposal.items, sizes: $0.sizes) })
                            ForEach(proposal.items, id: \.id) { item in itemRow(item, editable: true, reviewSubmissionID: review.id) }
                        }.listRowBackground(Color.diarySurface)
                    }
                    if meal.photos.count > 1, !photosBeside {
                        Section("Attached photos") {
                            ForEach(meal.photos, id: \.id) { photo in
                                VStack(alignment: .leading, spacing: 8) {
                                    Button { viewingPhoto = photo } label: {
                                        DiaryPhotoPreview(model: model, reference: photo)
                                    }.buttonStyle(.plain).accessibilityLabel("Meal photo")
                                        .accessibilityHint("Open full-screen photo viewer").accessibilityIdentifier("viewMealPhoto")
                                    HStack {
                                        if let timing = photo.role.timing { Text(timing).font(.caption).foregroundStyle(Color.diarySecondary) }
                                        Spacer()
                                        Button("Delete photo", role: .destructive) { deletion = .photo(photo.photoID) }.frame(minHeight: 44)
                                    }
                                }.padding(.vertical, 4)
                            }
                        }.listRowBackground(Color.clear)
                    }
                    Section {
                        if meal.items.isEmpty { Text("No saved items yet").foregroundStyle(Color.diarySecondary).listRowBackground(Color.clear) }
                        ForEach(meal.items, id: \.id) { item in
                            foodRow(item, meal: meal)
                                .diarySummaryCard()
                                .swipeActions(edge: .trailing) {
                                    if meal.items.count > 1 && meal.state == .saved {
                                        Button("Delete", systemImage: "trash", role: .destructive) { deletion = .food(item, revision: meal.revision) }
                                    }
                                }
                                .swipeActions(edge: .leading) {
                                    Button("Ask Pip", systemImage: "sparkles") { askPip(about: item, in: meal) }.tint(.diaryAccent)
                                }
                        }
                    } header: { Text("Foods").font(.title3.weight(.bold)).foregroundStyle(Color.diaryText).textCase(nil) }
                    Section {
                        Button { if model.sampleMode { showCorrection = true } else { askPip(about: nil, in: meal) } } label: {
                            Label("Add note or photo", systemImage: "note.text.badge.plus").frame(minHeight: 44)
                        }.accessibilityIdentifier("correctMeal")
                        if meal.isSaved && !meal.hasUnresolvedInput {
                            Button("Add food manually", systemImage: "number") { showManualNutrition = true }
                                .frame(minHeight: 44).accessibilityIdentifier("addFoodManually")
                        }
                    }.listRowBackground(Color.clear)
                    Section {
                        DisclosureGroup {
                            LabeledContent("Captured on this iPhone") {
                                Text(meal.capturedAt, format: .dateTime.day().month().year().hour().minute())
                            }
                            LabeledContent("Current revision", value: meal.revision.formatted()).monospacedDigit()
                            Text("Saved submissions are shown below. Individual change times and before-and-after values are not recorded.")
                                .font(.subheadline).foregroundStyle(Color.diarySecondary)
                            if meal.submissions.isEmpty {
                                Text("No saved submissions.").foregroundStyle(Color.diarySecondary)
                            }
                            ForEach(Array(meal.submissions.enumerated()), id: \.element.id) { index, submission in
                                VStack(alignment: .leading, spacing: 8) {
                                    Text("Submission \(index + 1)").font(.subheadline.weight(.semibold))
                                    if !submission.text.isEmpty { Text(submission.text) }
                                    LabeledContent("Based on revision", value: submission.baseRevision.formatted()).monospacedDigit()
                                    Text(submission.state.title).font(.subheadline).foregroundStyle(submission.state.color)
                                    if let proposal = submission.proposal {
                                        DisclosureGroup("Stored proposal") {
                                            ForEach(proposal.items) { item in
                                                VStack(alignment: .leading, spacing: 4) {
                                                    Text(item.name).font(.subheadline.weight(.medium)).directionFromContent(item.name)
                                                    Text("\(item.quantity.formatted()) \(item.shownUnit)").font(.subheadline).monospacedDigit()
                                                    Text(item.sourceCaption).font(.caption).foregroundStyle(Color.diarySecondary)
                                                }.padding(.vertical, 4)
                                            }
                                        }
                                    }
                                }.padding(.vertical, 8)
                            }
                        } label: {
                            Label("Record history", systemImage: "clock.arrow.circlepath").frame(minHeight: 44)
                        }
                    }.listRowBackground(Color.clear)
                    if let message = model.errorMessage {
                        Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) }
                            .listRowBackground(Color.clear)
                    }
                }
                .listStyle(.plain)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            Button("Add note or photo", systemImage: "note.text.badge.plus") { if model.sampleMode { showCorrection = true } else { askPip(about: nil, in: meal) } }
                            Button("Move to another day", systemImage: "calendar") { showMove = true }
                            if meal.state == .needsRetry || meal.state == .captured {
                                Button("Retry analysis", systemImage: "arrow.clockwise") { if model.sampleMode { model.resumeWorker() } else { model.retryCoachMeal?(mealID) } }
                            }
                            Divider()
                            Button("Delete meal", systemImage: "trash", role: .destructive) { deletion = .meal }.accessibilityIdentifier("deleteMeal")
                        } label: { Label("Meal actions", systemImage: "ellipsis") }
                    }
                }
                } secondary: {
                    MealPhotoPane(model: model, photos: meal.photos, selectedID: $stagedPhotoID,
                                  openFullScreen: { viewingPhoto = $0 }, delete: { deletion = .photo($0.photoID) })
                }
            } else { ContentUnavailableView("Meal unavailable", systemImage: "fork.knife", description: Text("It may have been deleted or belong to another profile.")) }
        }
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .foregroundStyle(Color.diaryText).tint(.diaryAccent)
        .task(id: model.changeGeneration) { await model.loadMeal(mealID) }
        .navigationTitle("Meal")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .safeAreaInset(edge: .bottom) {
            if let meal = model.meal(mealID) {
                VStack(alignment: .leading, spacing: 8) {
                    if let movedDayID, let day = model.day(movedDayID) {
                        // The Diary tab shows the destination day; this only confirms the move.
                        Label("Moved to \(DiaryWeek.format(day.localDate, "EEEE, d MMM"))", systemImage: "checkmark.circle")
                            .font(.subheadline.weight(.semibold)).foregroundStyle(Color.diarySuccess)
                            .frame(minHeight: 44).accessibilityIdentifier("movedMealDayReceipt")
                    }
                    // A pending estimate pins its own primary action; Ask Pip shrinks to an icon beside it.
                    let review = meal.submissions.last(where: { $0.state == .awaitingReview && $0.proposal != nil })
                    HStack(spacing: 12) {
                        if let review, let owner = model.readModel?.profile.id {
                            Button { Task { await model.acceptReview(mealID: meal.id, submissionID: review.id, expectedProfileID: owner) } } label: {
                                Label("Mark reviewed", systemImage: "checkmark.circle").font(.headline).frame(maxWidth: .infinity, minHeight: 52)
                            }
                            .buttonStyle(.glassProminent).tint(.diaryAccent).foregroundStyle(Color.diaryActionText)
                            .accessibilityIdentifier("acceptReview")
                        }
                        Button { askPip(about: nil, in: meal) } label: {
                            Group {
                                if review != nil { Image(systemName: "sparkles").frame(width: 52, height: 52).accessibilityLabel("Ask Pip about this meal") }
                                else { Label("Ask Pip about this meal", systemImage: "sparkles").frame(maxWidth: .infinity, minHeight: 52) }
                            }.font(.headline)
                        }
                        .buttonStyle(.glass).tint(.diaryAccent)
                        .disabled(model.selection == nil || model.isChangingProfile || openChat.origin?.selection != model.selection)
                        // Keeps the identifier Coach navigation tests use for the source-conversation route.
                        .accessibilityIdentifier(meal.sourceTurnID != nil ? "mealSourceChat" : "mealAskPip")
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 12).background(Color.diaryCanvas)
            }
        }
        .fullScreenCover(item: $viewingPhoto) { photo in
            MealPhotoViewer(model: model, photo: photo) {
                guard let owner = model.readModel?.profile.id, model.meal(mealID)?.photos.contains(where: { $0.id == photo.id }) == true else { return false }
                return await model.change { try await model.store.deletePhoto(mealID: mealID, photoID: photo.photoID, expectedProfileID: owner) }
            }
        }
        .onChange(of: model.readModel?.profile.id) { _, _ in viewingPhoto = nil; movedDayID = nil; localFoodEdit = nil }
        // A restore or a new selection makes an open editor stale even when the IDs match.
        .onChange(of: model.selection) { _, _ in localFoodEdit = nil }
        .onChange(of: model.restoreGeneration) { _, _ in localFoodEdit = nil }
        .sheet(isPresented: $showManualNutrition) {
            if let meal = model.meal(mealID), let day = model.day(meal.dayID) {
                ManualNutritionView(model: model, target: .recorded(dayID: day.id, localDate: day.localDate, timeZoneID: day.timeZoneID), appendingTo: meal) { _ in }
            }
        }
        .sheet(isPresented: $showCorrection) { MealComposerView(model: model, correctingMealID: mealID) }
        .sheet(item: $checkedItem) { item in
            FoodCheckSheet(food: item.name, checks: (item.checks ?? []).filter { $0.label != nil }, set: { check, level in
                await setCheck(check, to: level, on: item)
            }, tellPip: {
                if let meal = model.meal(mealID) { askPip(about: item, in: meal) }
            })
        }
        .sheet(item: $localFoodEdit) { draft in
            FoodItemEditorSheet(model: model, draft: draft, openChat: openChat, onDismissMeal: { dismiss() }, onClose: { localFoodEdit = nil })
        }
        .alert(deletionTitle, isPresented: Binding(get: { deletion != nil }, set: { if !$0 { deletion = nil } }), presenting: deletion) { target in
            switch target {
            case .meal:
                Button("Delete meal", role: .destructive) { Task { await deleteMeal() } }
            case .food(let item, let revision):
                Button("Delete food", role: .destructive) { Task { await deleteFood(item, revision: revision) } }.accessibilityIdentifier("confirmDeleteFood")
            case .photo(let photoID):
                Button("Delete photo", role: .destructive) {
                    guard let owner = model.readModel?.profile.id else { return }
                    Task { await model.change { try await model.store.deletePhoto(mealID: mealID, photoID: photoID, expectedProfileID: owner) } }
                }
            }
            Button("Cancel", role: .cancel) { deletion = nil }
        } message: { target in
            switch target {
            case .meal: Text("This removes the meal and its attached photos from this diary.")
            case .photo: Text("Only this photo will be removed. The meal and its notes are kept.")
            case .food: Text("Only this food is removed. The meal keeps its other foods.")
            }
        }
        .sheet(isPresented: $showScale) {
            if let meal = model.meal(mealID), let owner = model.readModel?.profile.id { ScaleMealSheet(model: model, meal: meal, ownerID: owner) }
        }
        .sheet(isPresented: $showMove) {
            if let meal = model.meal(mealID), let owner = model.readModel?.profile.id {
                MoveMealSheet(model: model, meal: meal, ownerID: owner) { movedDayID = $0 }
            }
        }
    }
    private var deletionTitle: String {
        if case .some(.photo(_)) = deletion { return String(localized: "Delete this photo?") }
        if case .some(.food(let item, _)) = deletion { return String(localized: "Delete \(item.name)?") }
        guard let meal = model.meal(mealID), let day = model.day(meal.dayID) else { return String(localized: "Delete meal?") }
        return String(localized: "Delete “\(meal.spokenTitle)” on \(day.localDate)?")
    }
    /// `revision` is what the person saw when they chose to delete; a newer meal is refused as stale.
    private func deleteFood(_ item: FoodItem, revision: Int?) async -> Bool {
        guard let owner = model.readModel?.profile.id, let revision else { return false }
        return await model.change { try await model.store.deleteItem(mealID: mealID, itemID: item.id, expectedRevision: revision, expectedProfileID: owner) }
    }
    private func deleteMeal() async -> Bool {
        guard let owner = model.readModel?.profile.id else { return false }
        let deleted = await model.change { try await model.store.deleteMeal(mealID, expectedProfileID: owner) }
        if deleted { dismiss() }
        return deleted
    }
    /// Opens Coach at this meal's conversation (or its day), quoting the meal or food; a specific food also gets an unsent message naming it.
    private func askPip(about item: FoodItem?, in meal: MealReadModel) {
        guard let selection = model.selection else { return }
        let day = model.day(meal.dayID).map { DiaryWeek.format($0.localDate, "EEE d MMM") }
        let draft = item.map { item in day.map { String(localized: "About the \(item.name) from \($0): ") } ?? String(localized: "About the \(item.name): ") }
        let target: CoachSeekTarget = meal.sourceTurnID.map { .turn($0) } ?? .day(meal.dayID)
        localFoodEdit = nil; foodItemEditHost?.clear()
        let reply = CoachReply(target: item.map { .item(mealID: meal.id, itemID: $0.id) } ?? .meal(mealID: meal.id), excerpt: String((item?.name ?? meal.displayTitle).prefix(280)))
        if openChat(target, draft: draft, reply: reply, expectedSelection: selection) { dismiss() }
    }
    private func beginEditing(_ item: FoodItem, revision: Int?, submissionID: UUID?) {
        guard let draft = FoodItemEditDraft(model: model, mealID: mealID, item: item, revision: revision, submissionID: submissionID, plan: dayPlan) else { return }
        if let foodItemEditHost { foodItemEditHost.active = draft } else { localFoodEdit = draft }
    }
    /// The person's own level for one check; the food's nutrition and amount stay as they are.
    private func setCheck(_ check: FoodCheck, to level: FoodCheck.Level, on item: FoodItem) async {
        // The food as it is now, not as it was when the sheet opened, so nothing else is written back.
        guard let owner = model.readModel?.profile.id, let meal = model.meal(mealID), var updated = meal.items.first(where: { $0.id == item.id }) else { return }
        updated.checks = updated.checks?.map { $0.about == check.about ? FoodCheck(about: check.about, level: level, reason: "", confirmed: true) : $0 }
        _ = await model.change { try await model.store.editItem(mealID: mealID, item: updated, explicitNutrients: [], expectedRevision: meal.revision, expectedProfileID: owner) }
    }
    private func foodRow(_ item: FoodItem, meal: MealReadModel) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            foodRowActions(item, meal: meal)
            if let plan = portions { PortionPills(item: item, sizes: plan.sizes).padding(.bottom, 8) }
            FoodCheckButton(item) { checkedItem = item }
        }
    }
    @ViewBuilder private func amount(_ item: FoodItem) -> some View {
        Text("\(item.quantity.formatted()) \(item.shownUnit)").font(.subheadline).monospacedDigit().foregroundStyle(Color.diarySecondary)
        Text(item.nutrition.kcal.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(0)))) kcal") } ?? String(localized: "— kcal"))
            .font(.subheadline.weight(.medium)).monospacedDigit()
    }
    private func foodRowActions(_ item: FoodItem, meal: MealReadModel) -> some View {
        HStack(spacing: 12) {
            Button {
                beginEditing(item, revision: meal.revision, submissionID: nil)
            } label: {
                HStack(alignment: .center, spacing: 12) {
                    // At the largest sizes the words need the room more than the picture does.
                    if !typeSize.isAccessibilitySize { foodTile(item) }
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.provenance == .sample ? String(localized: "Apple (sample)") : item.name).font(.body.weight(.semibold)).directionFromContent(item.name)
                        // Under the name, so the picture does not squeeze it between the buttons.
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: 12) { amount(item) }
                            VStack(alignment: .leading, spacing: 4) { amount(item) }
                        }
                        if item.uncertain { Text("Portion or nutrients are uncertain").font(.caption).foregroundStyle(Color.diarySecondary) }
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain).accessibilityIdentifier("editItem")
            .accessibilityHint("Edit amount, nutrition or delete")
            Button { askPip(about: item, in: meal) } label: {
                Image(systemName: "sparkles").font(.body.weight(.semibold)).foregroundStyle(Color.diaryAccent)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(Color.diarySummarySurface))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Ask Pip about \(item.name)")
            .accessibilityIdentifier("askPipFood")
            if meal.state == .saved {
                // The meal's only food deletes the meal, as the food editor does.
                Button { deletion = meal.items.count > 1 ? .food(item, revision: meal.revision) : .meal } label: {
                    Image(systemName: "minus.circle").font(.body.weight(.semibold)).foregroundStyle(.red)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Delete \(item.name)")
                .accessibilityIdentifier("deleteFoodRow")
            }
        }
    }
    private func mealSummary(_ meal: MealReadModel, snapshot: DiaryReadModel) -> some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(meal.displayTitle).accessibilityLabel(meal.spokenTitle)
                .font(.title.weight(.semibold)).fixedSize(horizontal: false, vertical: true)
            if meal.timePrecision == .dateOnly {
                Text(model.day(meal.dayID)?.localDate ?? String(localized: "Historical meal"))
                    .font(.subheadline).foregroundStyle(Color.diarySecondary)
                Text("Time unspecified").font(.subheadline).foregroundStyle(Color.diarySecondary)
            } else {
                let clock = MealClock.label(meal)
                let date = meal.eatenAt.formatted(Date.FormatStyle(timeZone: TimeZone(identifier: meal.timeZoneID ?? TimeZone.current.identifier) ?? .current).day().month())
                Text("\(Text(verbatim: date + ", "))\(MealClock.text(clock))").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    .accessibilityLabel("\(date), \(clock.spoken)")
            }
            Label("Saved on this iPhone", systemImage: "checkmark.circle.fill")
                .font(.subheadline).foregroundStyle(Color.diarySuccess)
            if meal.state != .saved {
                Label(meal.state.title, systemImage: meal.state == .needsRetry ? "exclamationmark.circle" : "clock")
                    .font(.subheadline).foregroundStyle(meal.state.color)
            }
            if model.sampleMode { Text("Apple sample estimate — not food recognition").font(.caption).foregroundStyle(Color.diarySecondary) }
            if meal.isSaved { NutritionSummary(totals: meal.totals, used: portions.map { Portions.used(meal.items, sizes: $0.sizes) }) }
            else if meal.state != .awaitingReview {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Nutrition").font(.headline)
                    Text("— kcal").font(.largeTitle.weight(.semibold)).monospacedDigit()
                    Text("Not estimated yet").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    Text(meal.state == .cancelled ? "Analysis was cancelled. Your note and photos are kept." : meal.state == .needsRetry ? "Your meal is saved. Retry analysis when you’re ready." : meal.state == .waitingForConnection ? (connection?.planNotEligible == true ? "Your ChatGPT plan can’t be used in other apps. Add nutrition by hand." : connection?.accountState == .planPermissionMissing ? "Your meal is saved. Analysis will resume when available." : "Connect ChatGPT to analyze this saved meal.") : "Your meal is saved. Analysis will resume when available.")
                        .font(.subheadline).foregroundStyle(Color.diarySecondary)
                }
            }
            if meal.state == .saved, (meal.totals.kcal ?? 0) > 0 {
                Button { showScale = true } label: { Label("Adjust total", systemImage: "slider.horizontal.3").frame(maxWidth: .infinity, minHeight: 44) }
                    .buttonStyle(.glass).accessibilityHint("Resizes every food in this meal to reach a calorie total")
                    .accessibilityIdentifier("adjustMealTotal")
            }
            if meal.state == .waitingForConnection, let connection {
                if connection.planNotEligible {
                    Link("Learn more", destination: MivuLinks.chatGPTPlanHelp).frame(minHeight: 44).buttonStyle(.glass)
                } else {
                    ChatGPTPlanHint(connection: connection)
                    ChatGPTConnectButton(connection: connection, title: String(localized: "Connect ChatGPT"))
                        .frame(minHeight: 44).buttonStyle(.glass)
                }
            }
        }.padding(.vertical, 12)
    }
    private func foodTile(_ item: FoodItem) -> some View {
        FoodEmojiTile(emojis: [FoodEmoji.emoji(for: item.name)].compactMap { $0 }, size: foodTileSize)
    }
    private func itemRow(_ item: FoodItem, editable: Bool, reviewSubmissionID: UUID? = nil) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Button {
                beginEditing(item, revision: model.meal(mealID)?.revision, submissionID: reviewSubmissionID)
            } label: {
                VStack(alignment: .leading, spacing: 8) {
                    if typeSize.isAccessibilitySize {
                        Text(item.provenance == .sample ? String(localized: "Apple (sample)") : item.name).font(.body.weight(.medium)).directionFromContent(item.name)
                        Text("\(item.quantity.formatted()) \(item.shownUnit)").monospacedDigit().foregroundStyle(Color.diarySecondary)
                    } else {
                        HStack(spacing: 12) {
                            foodTile(item)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.provenance == .sample ? String(localized: "Apple (sample)") : item.name).font(.body.weight(.medium)).directionFromContent(item.name)
                                Text("\(item.quantity.formatted()) \(item.shownUnit)").font(.subheadline).monospacedDigit().foregroundStyle(Color.diarySecondary)
                            }
                            Spacer(minLength: 8)
                            Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(Color.diarySecondary).accessibilityHidden(true)
                        }
                    }
                    if let plan = portions { PortionPills(item: item, sizes: plan.sizes) }
                    Text(item.sourceCaption).font(.caption).foregroundStyle(Color.diarySecondary)
                    if item.uncertain { Text("Portion or nutrients are uncertain").font(.caption).foregroundStyle(Color.diarySecondary) }
                }.frame(maxWidth: .infinity, minHeight: 56, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain).disabled(!editable).accessibilityIdentifier("editItem")
            .accessibilityHint("Edit ingredient amount and nutrition")
            if !item.reference.isEmpty {
                DisclosureGroup("Source details") { Text(item.reference).font(.subheadline).foregroundStyle(Color.diarySecondary).padding(.vertical, 8) }
                    .font(.subheadline).frame(minHeight: 44)
            }
        }.padding(.vertical, 4)
    }

}


private struct MoveMealSheet: View {
    @Bindable var model: DiaryViewModel
    let mealID: UUID
    let onMoved: (UUID) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var ownerID: UUID
    @State private var originalDayID: UUID
    @State private var originalRevision: Int
    @State private var destination: UUID
    @State private var moving = false
    init(model: DiaryViewModel, meal: MealReadModel, ownerID: UUID, onMoved: @escaping (UUID) -> Void) {
        self.model = model; mealID = meal.id; self.onMoved = onMoved
        _ownerID = State(initialValue: ownerID)
        _originalDayID = State(initialValue: meal.dayID)
        _originalRevision = State(initialValue: meal.revision)
        _destination = State(initialValue: meal.dayID)
    }
    @State private var destinations: [TrackingDay] = []
    @State private var historyCursor: DiaryHistoryCursor?
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Destination waking day", selection: $destination) {
                        ForEach(destinations.sorted { $0.startAt > $1.startAt }) { day in
                            Text(day.id == originalDayID ? String(localized: "\(day.localDate) · Current day") : day.localDate).tag(day.id)
                                .frame(minHeight: 44)
                        }
                    }.pickerStyle(.inline).accessibilityIdentifier("moveMealDestination")
                    if historyCursor != nil { Button("Earlier days") { Task { await loadDestinations() } }.frame(minHeight: 44) }
                } footer: {
                    Text("Only this meal will move. The destination changes when you tap Move.")
                }
                if let message = model.errorMessage {
                    Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) }
                }
            }
            .disabled(moving)
            .scrollContentBackground(.hidden).background(Color.diaryCanvas).tint(.diaryAccent)
            .navigationTitle("Move meal").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() }.disabled(moving) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Move") { Task { await move() } }
                        .disabled(moving || destination == originalDayID || model.readModel?.profile.id != ownerID)
                        .accessibilityIdentifier("confirmMoveMeal")
                }
            }
            .task { await loadDestinations() }
            .interactiveDismissDisabled(moving)
            .onChange(of: model.readModel?.profile.id) { _, id in if id != ownerID { dismiss() } }
        }
    }
    private func loadDestinations() async {
        do {
            let page = try await model.store.diaryHistory(before: historyCursor, expectedProfileID: ownerID)
            guard model.readModel?.profile.id == ownerID else { return }
            // Earlier pages add to the list, so the days already shown (and a chosen one) stay.
            destinations += page.days.map(\.day).filter { day in !destinations.contains { $0.id == day.id } }
            historyCursor = page.hasMore ? page.cursor : nil
            if let original = model.day(originalDayID), !destinations.contains(where: { $0.id == originalDayID }) { destinations.append(original) }
        } catch { model.errorMessage = error.localizedDescription }
    }
    private func move() async {
        guard !moving, destination != originalDayID, model.readModel?.profile.id == ownerID else { return }
        moving = true
        defer { moving = false }
        let selectedDay = destination
        if await model.change({
            try await model.store.moveMeal(mealID, to: selectedDay, expectedRevision: originalRevision,
                                           expectedDayID: originalDayID, expectedProfileID: ownerID)
        }) { onMoved(selectedDay); dismiss() }
    }
}

/// Resizes the whole meal to a calorie total; the revision is captured when the sheet opens.
private struct ScaleMealSheet: View {
    @Bindable var model: DiaryViewModel
    let mealID: UUID
    let ownerID: UUID
    let revision: Int
    let currentKcal: Double
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var target: String
    @State private var saving = false
    @FocusState private var focused: Bool
    init(model: DiaryViewModel, meal: MealReadModel, ownerID: UUID) {
        self.model = model; mealID = meal.id; self.ownerID = ownerID; revision = meal.revision
        currentKcal = meal.totals.kcal ?? 0
        _target = State(initialValue: (meal.totals.kcal ?? 0).formatted(.number.precision(.fractionLength(0)).grouping(.never)))
    }
    private var value: Double? {
        guard let kcal = Double(target.replacingOccurrences(of: ",", with: ".")), kcal.isFinite, (0.1...3).contains(kcal / currentKcal) else { return nil }
        return kcal
    }
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    LabeledContent { TextField("kcal", text: $target).keyboardType(.decimalPad).multilineTextAlignment(.trailing).monospacedDigit()
                        .focused($focused).accessibilityIdentifier("mealTargetKcal") } label: { Text("Total calories") }
                        .frame(minHeight: 44).accessibilityElement(children: .contain)
                } header: { Text("New total") } footer: {
                    Text("Every food in this meal is resized by the same amount. Allowed: 10% to 300% of the current \(currentKcal.formatted(.number.precision(.fractionLength(0)))) kcal.")
                }
                Section("Preview") {
                    let text = value.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—"
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Text(text).font(.largeTitle.weight(.semibold)).monospacedDigit().foregroundStyle(Color.diaryEnergy).contentTransition(.numericText())
                        Text("kcal").foregroundStyle(Color.diarySecondary)
                    }
                    .accessibilityElement(children: .ignore).accessibilityLabel(value == nil ? "No valid total" : "\(text) kcal").accessibilityIdentifier("mealPreviewKcal")
                    if let value { Text("\((value / currentKcal).formatted(.number.precision(.fractionLength(2))))× of the current portions").font(.subheadline).foregroundStyle(Color.diarySecondary) }
                }
                if let message = model.errorMessage {
                    Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) }
                }
            }
            .disabled(saving)
            .scrollContentBackground(.hidden).background(Color.diaryCanvas).tint(.diaryAccent)
            .navigationTitle("Adjust total").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItemGroup(placement: .keyboard) { Spacer(); Button("Done") { focused = false } }
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() }.disabled(saving) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { Task { await save() } }
                        .disabled(saving || value == nil || model.readModel?.profile.id != ownerID).accessibilityIdentifier("saveMealTotal")
                }
            }
            .interactiveDismissDisabled(saving)
            .onChange(of: model.readModel?.profile.id) { _, id in if id != ownerID { dismiss() } }
        }
    }
    private func save() async {
        guard let kcal = value, !saving else { return }
        saving = true; defer { saving = false }
        if await model.change({ try await model.store.scaleMeal(mealID: mealID, targetKcal: kcal, expectedRevision: revision, expectedProfileID: ownerID) }) { dismiss() }
    }
}

private struct FoodItemEditor: View {
    @Bindable var draft: FoodItemEditDraft
    let save: (FoodItem, Set<String>) async -> Bool
    let errorMessage: () -> String?
    /// Nil for estimate items under review; set exactly one of the two deletes for saved foods.
    var deleteFood: (() async -> Bool)? = nil
    var deleteMeal: (() async -> Bool)? = nil
    var askPip: (() -> Void)? = nil
    @Environment(\.dismiss) private var dismiss
    @State private var confirmDelete = false
    @State private var saving = false
    @State private var showDiscard = false
    @FocusState private var editingField: String?
    @Environment(\.dynamicTypeSize) private var typeSize
    init(draft: FoodItemEditDraft, errorMessage: @escaping () -> String?, deleteFood: (() async -> Bool)? = nil, deleteMeal: (() async -> Bool)? = nil,
         askPip: (() -> Void)? = nil, save: @escaping (FoodItem, Set<String>) async -> Bool) {
        self.draft = draft; self.save = save; self.errorMessage = errorMessage
        self.deleteFood = deleteFood; self.deleteMeal = deleteMeal; self.askPip = askPip
    }
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text(draft.name.isEmpty ? draft.item.name : draft.name).font(.title2.weight(.semibold)).padding(.vertical, 4)
                    nutrientField(String(localized: "Amount"), text: $draft.quantity, identifier: "itemQuantity")
                    LabeledContent("Unit") { TextField("Unit", text: $draft.unit).multilineTextAlignment(.trailing).focused($editingField, equals: "Unit") }
                    portionChips
                } header: { Text("Amount eaten") }
                if let plan = draft.plan { countsAs(plan) }
                Section { preview } header: { Text("This food") }
                Section {
                    Button { withAnimation(.snappy) { draft.showDetails.toggle() } } label: {
                        HStack {
                            Text("More details")
                            Spacer()
                            Image(systemName: "chevron.down").rotationEffect(.degrees(draft.showDetails ? 180 : 0)).accessibilityHidden(true)
                        }.frame(minHeight: 44)
                    }
                    .accessibilityValue(draft.showDetails ? String(localized: "Expanded") : String(localized: "Collapsed")).accessibilityIdentifier("foodMoreDetails")
                    if draft.showDetails {
                        TextField("Name", text: $draft.name).focused($editingField, equals: "Name")
                        nutrientField(String(localized: "Energy (kcal)"), text: nutrientBinding("kcal", $draft.kcal), identifier: "itemCalories")
                        if let value = draft.value {
                            Toggle(isOn: $draft.remembers) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("Remember for next time")
                                    Text("\(value.name): \(value.valueText)").font(.footnote).foregroundStyle(Color.diarySecondary)
                                }
                            }.frame(minHeight: 44).accessibilityIdentifier("rememberFoodToggle")
                        }
                        nutrientField(String(localized: "Protein (g)"), text: nutrientBinding("protein", $draft.protein))
                        nutrientField(String(localized: "Carbs (g)"), text: nutrientBinding("carbs", $draft.carbs))
                        nutrientField(String(localized: "Fat (g)"), text: nutrientBinding("fat", $draft.fat))
                        Text(draft.item.sourceCaption).foregroundStyle(Color.diarySecondary)
                        if !draft.item.reference.isEmpty { Text(draft.item.reference).font(.subheadline).foregroundStyle(Color.diarySecondary) }
                        if draft.item.uncertain { Label("Portion or nutrients are uncertain", systemImage: "info.circle").font(.subheadline).foregroundStyle(Color.diarySecondary) }
                    }
                } footer: {
                    if draft.showDetails {
                        if draft.remembers, draft.value != nil { Text("Leave unknown values blank. Changing only the amount scales the recorded nutrients. Changes update this meal, and Pip uses these calories from now on.") }
                        else { Text("Leave unknown values blank. Changing only the amount scales the recorded nutrients. Changes update this meal only.") }
                    }
                }
                if askPip != nil || deleteFood != nil || deleteMeal != nil {
                    Section {
                        if let askPip {
                            Button { dismiss(); askPip() } label: { Label("Ask Pip to fix this", systemImage: "sparkles").frame(minHeight: 44) }
                                .accessibilityIdentifier("askPipAboutFood")
                        }
                        if deleteFood != nil {
                            Button("Delete food", systemImage: "trash", role: .destructive) { confirmDelete = true }
                                .foregroundStyle(Color.diaryError).frame(minHeight: 44).accessibilityIdentifier("deleteFood")
                        } else if deleteMeal != nil {
                            Button("Delete meal", systemImage: "trash", role: .destructive) { confirmDelete = true }
                                .foregroundStyle(Color.diaryError).frame(minHeight: 44).accessibilityIdentifier("deleteMealFromFood")
                        }
                    } footer: {
                        if deleteFood == nil && deleteMeal != nil { Text("This is the meal’s only food, so deleting it deletes the meal.") }
                    }
                }
                if let message = errorMessage() {
                    Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) }
                }
            }
            .confirmationDialog(deleteFood != nil ? String(localized: "Delete \(draft.item.name)?") : String(localized: "Delete this meal?"), isPresented: $confirmDelete, titleVisibility: .visible) {
                Button(deleteFood != nil ? String(localized: "Delete food") : String(localized: "Delete meal"), role: .destructive) {
                    Task {
                        saving = true; defer { saving = false }
                        if await (deleteFood ?? deleteMeal)?() == true { dismiss() }
                    }
                }.accessibilityIdentifier("confirmDeleteFood")
            } message: {
                Text(deleteFood != nil ? "Only this food is removed. The meal keeps its other foods." : "This removes the meal and its attached photos from this diary.")
            }
            .scrollContentBackground(.hidden).background(Color.diaryCanvas)
            .scrollDismissesKeyboard(.interactively)
            .foregroundStyle(Color.diaryText).tint(.diaryAccent)
            .navigationTitle("Edit food").navigationBarTitleDisplayMode(.inline)
            .interactiveDismissDisabled(draft.hasChanges || saving)
            .toolbar {
                ToolbarItemGroup(placement: .keyboard) { Spacer(); Button("Done") { editingField = nil } }
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") {
                        editingField = nil
                        if draft.hasChanges { showDiscard = true } else { dismiss() }
                    }
                    .disabled(saving)
                    .alert("Discard changes?", isPresented: $showDiscard) {
                        Button("Discard changes", role: .destructive) { dismiss() }
                        Button("Keep editing", role: .cancel) {}
                    } message: { Text("The saved ingredient will keep its original values.") }
                }
                ToolbarItem(placement: .confirmationAction) { Button("Save") {
                    guard var updated = draft.edited else { return }
                    updated.provenance = .user
                    Task { saving = true; defer { saving = false }; if await save(updated, draft.explicitNutrients) { dismiss() } }
                }.disabled(draft.edited == nil || saving).accessibilityIdentifier("saveItem") }
            }
        }
    }
    /// Which portion groups this food counts in, for a person whose list differs from Pip's.
    private func countsAs(_ plan: TrackingPlan) -> some View {
        let result = draft.edited.flatMap { try? diaryCorrectedItem($0, previous: draft.item, explicitNutrients: draft.explicitNutrients) }
        let pills = Portions.pills(groups: draft.groups, nutrition: (result ?? draft.item).nutrition, sizes: plan.sizes)
        let counted = pills.isEmpty ? "0" : pills.map(\.text).joined(separator: " · ")
        func chip(_ title: String, selected: Bool, id: String, action: @escaping () -> Void) -> some View {
            Button(action: action) {
                Text(title).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.8).frame(maxWidth: .infinity, minHeight: 44)
                    .foregroundStyle(selected ? Color.diaryActionText : Color.diaryText)
                    .background(Capsule().fill(selected ? Color.diaryAccent : Color.diarySummarySurface))
            }
            .buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : []).accessibilityIdentifier(id)
        }
        let chips = Group {
            ForEach(FoodGroup.allCases, id: \.self) { group in
                chip(group.title, selected: draft.groups?.contains(group.rawValue) == true, id: "countsAs-" + group.rawValue) { draft.groups = Portions.toggling(group, in: draft.groups) }
            }
            chip(Portions.Pill.free.text, selected: draft.groups == [], id: "countsAs-free") { draft.groups = [] }
        }
        return Section {
            // Four chips do not fit side by side at accessibility sizes.
            (typeSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing: 8)) : AnyLayout(HStackLayout(spacing: 8))) { chips }
                .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
            LabeledContent("Counts for") { Text(counted).monospacedDigit() }
                .accessibilityElement(children: .ignore).accessibilityLabel("Counts for").accessibilityValue(counted)
                .accessibilityIdentifier("foodCountsFor")
        } header: { Text("Counts as") } footer: { Text("Counted by food type, not by grams. Pick every group your plan counts this food in.") }
    }
    private var portionChips: some View {
        HStack(spacing: 8) {
            ForEach([(0.5, "½×", String(localized: "Half")), (1, "1×", String(localized: "Original")), (1.5, "\(Portions.shown(1.5))×", String(localized: "One and a half")), (2, "2×", String(localized: "Double"))], id: \.0) { factor, title, spoken in
                let value = draft.item.quantity * factor
                let selected = draft.number(draft.quantity) == value
                Button {
                    draft.quantity = String(value)
                } label: {
                    Text(title).font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 44)
                        .foregroundStyle(selected ? Color.diaryActionText : Color.diaryText)
                        .background(Capsule().fill(selected ? Color.diaryAccent : Color.diarySummarySurface))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(spoken) portion")
                .accessibilityAddTraits(selected ? .isSelected : [])
                .accessibilityIdentifier("foodScale" + (factor == 1.5 ? "1.5" : factor == 0.5 ? "0.5" : String(Int(factor))))
            }
        }
        .listRowInsets(EdgeInsets(top: 8, leading: 16, bottom: 8, trailing: 16))
    }
    /// What saving would record, using the same scaling rule as the store.
    private var preview: some View {
        let result = draft.edited.flatMap { try? diaryCorrectedItem($0, previous: draft.item, explicitNutrients: draft.explicitNutrients) }
        let kcalText = result?.nutrition.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—"
        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Text(kcalText).font(.largeTitle.weight(.semibold)).monospacedDigit().foregroundStyle(Color.diaryEnergy)
                    .contentTransition(.numericText())
                Text("kcal").foregroundStyle(Color.diarySecondary)
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(kcalText) kcal")
            .accessibilityIdentifier("foodPreviewCalories")
            if let result {
                HStack(spacing: 16) {
                    macro(String(localized: "Protein"), result.nutrition.protein, .diaryProtein)
                    macro(String(localized: "Carbs"), result.nutrition.carbs, .diaryCarbs)
                    macro("Fat", result.nutrition.fat, .diaryFat)
                }
            }
        }
        .padding(.vertical, 4)
    }
    private func macro(_ title: String, _ value: Double?, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.caption).foregroundStyle(color)
            Text(value.map { String(localized: "\($0.formatted(.number.precision(.fractionLength(1)))) g") } ?? "—").font(.subheadline.weight(.medium)).monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }
    private func nutrientBinding(_ key: String, _ value: Binding<String>) -> Binding<String> {
        Binding(get: { value.wrappedValue }, set: { newValue in
            draft.setNutrient(key, to: newValue)
        })
    }
    private func nutrientField(_ title: String, text: Binding<String>, identifier: String = "") -> some View {
        Group {
            if typeSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: 8) {
                    Text(title)
                    numericInput(title, text: text, identifier: identifier)
                }.padding(.vertical, 8)
            } else {
                LabeledContent { numericInput(title, text: text, identifier: identifier) } label: { Text(title) }
            }
        }.frame(minHeight: 44)
    }
    private func numericInput(_ title: String, text: Binding<String>, identifier: String) -> some View {
        TextField("Unknown", text: text).keyboardType(.decimalPad)
            .multilineTextAlignment(typeSize.isAccessibilitySize ? .leading : .trailing)
            .monospacedDigit().focused($editingField, equals: title).accessibilityIdentifier(identifier)
            .accessibilityLabel(title)
    }
}

/// Sideways: one large zoomable photo, with the meal's other photos (before and after eating, when marked) to switch between.
private struct MealPhotoPane: View {
    @Bindable var model: DiaryViewModel
    let photos: [DiaryPhotoReference]
    @Binding var selectedID: UUID?
    let openFullScreen: (DiaryPhotoReference) -> Void
    let delete: (DiaryPhotoReference) -> Void
    @State private var zoom: CGFloat = 1
    private var selected: DiaryPhotoReference? { photos.first { $0.photoID == selectedID } ?? photos.first }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let selected {
                MealPhotoStage(model: model, photo: selected, zoom: $zoom)
                    .clipShape(RoundedRectangle(cornerRadius: 24))
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                HStack(spacing: 8) {
                    Text(selected.role.timing ?? String(localized: "Pinch to zoom")).font(.subheadline).foregroundStyle(Color.diarySecondary)
                    Spacer(minLength: 8)
                    Button(String(localized: "Full screen", comment: "Opens the meal photo full screen"), systemImage: "arrow.up.left.and.arrow.down.right") { openFullScreen(selected) }
                        .labelStyle(.iconOnly).frame(minWidth: 44, minHeight: 44).accessibilityIdentifier("viewMealPhoto")
                    Button("Delete photo", systemImage: "trash", role: .destructive) { delete(selected) }
                        .labelStyle(.iconOnly).frame(minWidth: 44, minHeight: 44).accessibilityIdentifier("deleteStagedPhoto")
                }
                if photos.count > 1 { thumbnails(selected) }
            }
        }
        .padding(.horizontal, 20).padding(.vertical, 12)
        .onChange(of: selected?.photoID) { zoom = 1 }
        .accessibilityElement(children: .contain).accessibilityIdentifier("mealPhotoPane")
    }
    private func thumbnails(_ selected: DiaryPhotoReference) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(photos) { photo in
                    let current = photo.photoID == selected.photoID
                    Button { selectedID = photo.photoID } label: {
                        VStack(spacing: 4) {
                            DiaryPhotoPreview(model: model, reference: photo, height: 64).frame(width: 84)
                                .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(current ? Color.diaryAccent : .clear, lineWidth: 3) }
                            if let timing = photo.role.timing { Text(timing).font(.caption2).foregroundStyle(Color.diarySecondary).lineLimit(1) }
                        }.frame(minHeight: 44)
                    }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(photo.role.timing.map { String(localized: "Meal photo, \($0)", comment: "Spoken label of a meal photo thumbnail with its timing, e.g. 'Meal photo, Before eating'") } ?? String(localized: "Meal photo"))
                    .accessibilityAddTraits(current ? .isSelected : [])
                    .accessibilityIdentifier("mealPhotoThumbnail")
                }
            }
        }.scrollIndicators(.hidden).fixedSize(horizontal: false, vertical: true)
    }
}

enum MealPhotoStageState {
    case loading
    case loaded(UIImage)
    case unavailable

    var isLoading: Bool { if case .loading = self { true } else { false } }
    var isUnavailable: Bool { if case .unavailable = self { true } else { false } }
}

/// Loads one full-resolution meal photo while guarding against stale or cancelled fetches overwriting a newer photo.
@MainActor @Observable final class MealPhotoStageLoader {
    private(set) var state: MealPhotoStageState = .loading
    private var activeRequestID = UUID()

    func load(photo: DiaryPhotoReference, selection: DiarySelectionOwnership?, isChangingProfile: Bool,
              currentSelection: @MainActor () -> DiarySelectionOwnership?,
              currentChangingProfile: @MainActor () -> Bool,
              fetch: @Sendable (DiaryPhotoReference, DiarySelectionOwnership) async throws -> Data) async {
        let requestID = UUID()
        activeRequestID = requestID
        state = .loading
        guard !isChangingProfile else { return }
        guard let token = selection else { state = .unavailable; return }
        do {
            let data = try await fetch(photo, token)
            guard !Task.isCancelled, activeRequestID == requestID, !currentChangingProfile(), currentSelection() == token else { return }
            if let image = UIImage(data: data) { state = .loaded(image) } else { state = .unavailable }
        } catch {
            guard !Task.isCancelled, activeRequestID == requestID, !currentChangingProfile(), currentSelection() == token else { return }
            state = .unavailable
        }
    }
}

/// A saved photo at full resolution, zoomed around the pinch point.
private struct MealPhotoStage: View {
    @Bindable var model: DiaryViewModel
    let photo: DiaryPhotoReference
    @Binding var zoom: CGFloat
    @State private var loader = MealPhotoStageLoader()

    private struct Request: Equatable {
        let photo: DiaryPhotoReference.Identity
        let selection: DiarySelectionOwnership?
        let changing: Bool
    }

    var body: some View {
        Group {
            switch loader.state {
            case .loading:
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .accessibilityLabel("Loading photo")
                    .accessibilityIdentifier("mealPhotoLoading")
            case .loaded(let image):
                ZoomablePhoto(image: image, zoom: $zoom)
            case .unavailable:
                ContentUnavailableView("Photo unavailable", systemImage: "photo", description: Text("The saved attachment could not be displayed."))
            }
        }
        .onChange(of: photo.id) { zoom = 1 }
        .task(id: Request(photo: photo.id, selection: model.selection, changing: model.isChangingProfile)) {
            zoom = 1
            let store = model.store
            await loader.load(photo: photo, selection: model.selection, isChangingProfile: model.isChangingProfile,
                              currentSelection: { model.selection }, currentChangingProfile: { model.isChangingProfile }) { photo, token in
                let data = try await store.photoContent(photo, expectedProfileID: token.identity.profileID)
                try await store.validateSelection(epoch: token.selectionEpoch, expectedProfileID: token.identity.profileID)
                return data
            }
        }
    }
}

private struct MealPhotoViewer: View {
    @Bindable var model: DiaryViewModel
    let photo: DiaryPhotoReference
    let delete: () async -> Bool
    @Environment(\.dismiss) private var dismiss
    @State private var zoom: CGFloat = 1
    @State private var showDelete = false
    @State private var deleting = false
    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                MealPhotoStage(model: model, photo: photo, zoom: $zoom)
                VStack(spacing: 8) {
                    if let timing = photo.role.timing { Text("Photo timing: \(timing)").font(.subheadline).foregroundStyle(Color.diarySecondary) }
                    HStack(spacing: 20) {
                        Button { zoom = max(1, zoom - 1) } label: { Image(systemName: "minus.magnifyingglass").frame(minWidth: 44, minHeight: 44) }
                            .accessibilityLabel("Zoom out").accessibilityIdentifier("zoomOutPhoto").disabled(zoom <= 1)
                        Text("\(Int((zoom * 100).rounded()))%").monospacedDigit().accessibilityIdentifier("photoZoomLevel")
                        Button { zoom = min(5, zoom + 1) } label: { Image(systemName: "plus.magnifyingglass").frame(minWidth: 44, minHeight: 44) }
                            .accessibilityLabel("Zoom in").accessibilityIdentifier("zoomInPhoto").disabled(zoom >= 5)
                    }.buttonStyle(.glass)
                }.padding(.horizontal, 20).padding(.bottom, 12)
            }
            .background(Color.diaryCanvas).foregroundStyle(Color.diaryText).tint(.diaryAccent)
            .navigationTitle("Meal photo").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() }.disabled(deleting).accessibilityIdentifier("closeMealPhoto") }
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Delete photo", systemImage: "trash", role: .destructive) { showDelete = true }
                        .disabled(deleting).accessibilityIdentifier("deleteViewedPhoto")
                }
            }
            .alert("Delete this photo?", isPresented: $showDelete) {
                Button("Delete photo", role: .destructive) {
                    Task { deleting = true; defer { deleting = false }; if await delete() { dismiss() } }
                }
                Button("Cancel", role: .cancel) {}
            } message: { Text("Only this photo will be removed. The meal and its notes are kept.") }
            .interactiveDismissDisabled(deleting)
        }
    }
}

/// UIScrollView zooms around the pinch point and keeps the photo centered, like Photos.
private struct ZoomablePhoto: UIViewRepresentable {
    let image: UIImage
    @Binding var zoom: CGFloat
    func makeCoordinator() -> Coordinator { Coordinator(zoom: $zoom) }
    func makeUIView(context: Context) -> PhotoScrollView {
        let view = PhotoScrollView(image: image)
        view.delegate = context.coordinator
        let doubleTap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.doubleTap(_:)))
        doubleTap.numberOfTapsRequired = 2
        view.addGestureRecognizer(doubleTap)
        return view
    }
    func updateUIView(_ view: PhotoScrollView, context: Context) {
        context.coordinator.zoom = $zoom
        context.coordinator.isUpdating = true
        defer { context.coordinator.isUpdating = false }
        if view.imageView.image !== image { view.setImage(image) }
        if abs(view.zoomScale - zoom) > 0.01 { view.setZoomScale(zoom, animated: true) }
        view.imageView.accessibilityValue = String(localized: "Zoom \(Int((zoom * 100).rounded())) percent")
    }
    final class Coordinator: NSObject, UIScrollViewDelegate {
        var zoom: Binding<CGFloat>
        var isUpdating = false
        init(zoom: Binding<CGFloat>) { self.zoom = zoom }
        func viewForZooming(in scrollView: UIScrollView) -> UIView? { (scrollView as? PhotoScrollView)?.imageView }
        func scrollViewDidZoom(_ scrollView: UIScrollView) {
            scrollView.setNeedsLayout()
            guard !isUpdating, abs(zoom.wrappedValue - scrollView.zoomScale) > 0.001 else { return }
            zoom.wrappedValue = scrollView.zoomScale
        }
        @objc func doubleTap(_ tap: UITapGestureRecognizer) {
            guard let view = tap.view as? PhotoScrollView else { return }
            if view.zoomScale > 1 { view.setZoomScale(1, animated: true); return }
            let point = tap.location(in: view.imageView), size = CGSize(width: view.bounds.width / 2, height: view.bounds.height / 2)
            view.zoom(to: CGRect(x: point.x - size.width / 2, y: point.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }
}

final class PhotoScrollView: UIScrollView {
    let imageView: UIImageView
    private var fittedBounds = CGSize.zero
    private weak var fittedImage: UIImage?
    init(image: UIImage) {
        imageView = UIImageView(image: image)
        super.init(frame: .zero)
        minimumZoomScale = 1; maximumZoomScale = 5
        showsHorizontalScrollIndicator = false; showsVerticalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        accessibilityIdentifier = "mealPhotoZoom"
        imageView.contentMode = .scaleAspectFit
        imageView.isAccessibilityElement = true; imageView.accessibilityLabel = String(localized: "Meal photo")
        addSubview(imageView)
    }
    required init?(coder: NSCoder) { nil }
    func setImage(_ image: UIImage) {
        guard imageView.image !== image else { return }
        imageView.image = image
        fittedBounds = .zero
        fittedImage = nil
        if zoomScale != 1 { zoomScale = 1 }
        setNeedsLayout()
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        if let image = imageView.image, bounds.width > 0, bounds.height > 0, image.size.width > 0, image.size.height > 0,
           bounds.size != fittedBounds || fittedImage !== image {
            // Reset zoom before computing frame so the new aspect ratio fits cleanly at 100%.
            fittedBounds = bounds.size; fittedImage = image
            if zoomScale != 1 { zoomScale = 1 }
            let fit = min(bounds.width / image.size.width, bounds.height / image.size.height)
            imageView.frame = CGRect(origin: .zero, size: CGSize(width: image.size.width * fit, height: image.size.height * fit))
            contentSize = imageView.frame.size
            let x = max(0, (bounds.width - contentSize.width) / 2), y = max(0, (bounds.height - contentSize.height) / 2)
            contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
            contentOffset = CGPoint(x: -x, y: -y)
            return
        }
        // Center the photo while it is smaller than the screen.
        let x = max(0, (bounds.width - contentSize.width) / 2), y = max(0, (bounds.height - contentSize.height) / 2)
        if contentInset != UIEdgeInsets(top: y, left: x, bottom: y, right: x) { contentInset = UIEdgeInsets(top: y, left: x, bottom: y, right: x) }
    }
}

extension PhotoRole {
    /// Shown only when the owner chose before or after; most photos have no timing.
    var timing: String? { self == .before ? String(localized: "Before eating") : self == .after ? String(localized: "After eating") : nil }
}
