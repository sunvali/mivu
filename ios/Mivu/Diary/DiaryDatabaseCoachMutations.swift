import Foundation
import SQLite3

extension DiaryDatabase {
    func applyCoachWrites(_ writes: [CoachWrite], turnID: UUID, mode: CoachWriteMode = .uninterrupted,
                          at: Date, expected: DiaryHead, maximumBytes: Int) throws -> DiaryCommit<[CoachReceipt]> {
        try transaction(expected: expected, maximumBytes: maximumBytes) { try $0.applyCoachWrites(writes, turnID: turnID, mode: mode, at: at) }
    }
    /// Logs a meal the person already had: the chat message, the meal and the finished reply commit together, so no model ever sees it.
    func logMealAgain(_ meal: MealReadModel, payload: CoachSubmissionPayload, expected: DiaryHead, maximumBytes: Int) throws -> DiaryCommit<CoachReceipt> {
        try transaction(expected: expected, maximumBytes: maximumBytes) { transaction in
            try transaction.appendCapture(payload)
            // Finished before the meal is written: a turn cannot be read back while it holds this commit's own receipt.
            guard var turn = try transaction.turn(id: payload.submissionID) else { throw DiaryError.notFound }
            turn.state = .completed; turn.assistantText = Self.savedLine(kcal: meal.totals.kcal)
            try transaction.saveTurn(turn)
            let items = meal.items.map { var item = $0; item.id = UUID(); return item }, context = payload.context
            let title = meal.title.flatMap { $0.names(meal.items) ? $0.text : nil }
            let receipts = try transaction.applyCoachWrites([.food(date: wakingDateLabel(context.capturedAt, zone: context.timeZoneID), items: items, eatenAt: nil, title: title)],
                                                            turnID: turn.id, mode: .uninterrupted, answersPhoto: false, at: context.capturedAt)
            guard let receipt = receipts.first else { throw DiaryError.notFound }
            return receipt
        }
    }
    func validateCoachWrites(_ writes: [CoachWrite], turnID: UUID, mode: CoachWriteMode, at: Date, expectedProfileID: UUID) throws {
        try domainRead(expectedProfileID: expectedProfileID) { head in
            let transaction = DiaryTransaction(database: self, head: head)
            guard let turn = try transaction.turn(id: turnID) else { throw DiaryError.notFound }
            _ = try transaction.validateCoachWrites(writes, turn: turn, mode: mode, at: at)
        }
    }
}

extension DiaryTransaction {
    /// `answersPhoto` is false for a write that is not a reply, so it never lands on the photo meal Pip just asked about.
    func applyCoachWrites(_ writes: [CoachWrite], turnID: UUID, mode: CoachWriteMode, answersPhoto: Bool = true, at: Date) throws -> [CoachReceipt] {
        guard at.timeIntervalSince1970.isFinite else { throw DiaryError.invalidData }
        guard var turn = try self.turn(id: turnID) else { throw DiaryError.notFound }
        if answersPhoto, writes.filter({ if case .food = $0 { true } else { false } }).count == 1, let mealID = try answeredPhotoMeal(turn) {
            turn = try adoptAnsweredPhotoMeal(mealID, turn: turn)
        }
        let normalized = try validateCoachWrites(writes, turn: turn, mode: mode, at: at)
        var results: [CoachReceipt] = [], newReceipts: [CoachReceipt] = []
        for write in normalized {
            let key = "\(turnID)/\(write.target)"
            if let prior = turn.receipts.first(where: { $0.operationKey == key }) { results.append(prior); continue }
            let before = try undoSnapshot(write, turn: turn), held = try deletedSnapshot(write)
            var receipt = try applyCoachWrite(write, turn: turn, at: at)
            receipt.operationKey = key; receipt.commandFingerprint = try write.commandFingerprint()
            if let before, let mealID = receipt.mealID { try saveUndo(key: key, turnID: turnID, mealID: mealID, before: before) }
            if let held {
                try saveDeletedUndo(key: key, turnID: turnID, snapshot: held, at: at)
                // Tells the model this delete can still be undone.
                var result = try JSONSerialization.jsonObject(with: Data(receipt.resultJSON.utf8)) as? [String: Any] ?? [:]
                result["undo_key"] = key; result["undo_until"] = "next message"
                receipt.resultJSON = String(decoding: try JSONSerialization.data(withJSONObject: result, options: .sortedKeys), as: UTF8.self)
            }
            newReceipts.append(receipt); results.append(receipt)
        }
        if !newReceipts.isEmpty {
            // Photo/day helpers can update visible links before the final proposed-revision receipts exist.
            guard var final = try self.turn(id: turnID) else { throw DiaryError.notFound }
            final.receipts.append(contentsOf: newReceipts)
            if let id = final.pendingMealID, let row = try records("meal", clause: "id = ?", values: [.text(id.uuidString)], limit: 1).first {
                final.pendingMealRevision = try database.decode(DiaryMeal.self, row).revision
            }
            try saveTurn(final)
        }
        return results
    }
    /// The empty photo meal whose food or portion question this text-only turn answers: the turn just before it, or the Pip message it replies to.
    func answeredPhotoMeal(_ turn: CoachTurn) throws -> UUID? {
        guard turn.pendingMealID == nil, turn.receipts.isEmpty, turn.photoIDs.isEmpty else { return nil }
        let askingID: UUID?
        if let reply = turn.submissionManifest?.reply {
            guard case .message(let id, true) = reply.target else { return nil }
            askingID = id
        } else {
            askingID = try ids("SELECT turnID FROM coach_index WHERE sequence < (SELECT sequence FROM coach_index WHERE turnID = ?) ORDER BY sequence DESC LIMIT 1", [.text(turn.id.uuidString)]).first
        }
        guard let askingID, let asking = try self.turn(id: askingID), asking.state == .completed, asking.receipts.isEmpty,
              let kind = asking.question?.kind, [.food, .portion].contains(kind),
              // An answer that drew a portion question, or a food question naming it with options, still points at the
              // photo meal; one that drew a plain food question did not fit it, so a resend must not carry the stale photo.
              let mealID = try asking.pendingMealID ?? (kind == .portion || asking.question?.options != nil ? answeredPhotoMeal(asking) : nil),
              try database.mutationInteger("SELECT COUNT(*) FROM meal WHERE id = ?", [.text(mealID.uuidString)]) == 1,
              try mealItems(id: mealID).isEmpty else { return nil }
        return mealID
    }
    /// Gives the answer its own capture on the photo meal and settles the question's capture, so the meal is not left pending.
    func adoptAnsweredPhotoMeal(_ mealID: UUID, turn: CoachTurn) throws -> CoachTurn {
        let meal = try mealRecord(id: mealID)
        for var asked in try mealSubmissions(id: mealID) where asked.state != .saved && asked.state != .cancelled {
            asked.state = .saved; try saveSubmission(asked, meal: meal)
        }
        try saveSubmission(MealSubmission(id: turn.id, baseRevision: meal.revision, text: turn.text, photoIDs: [], reviewFirst: false), meal: meal)
        var adopted = turn; adopted.pendingMealID = mealID; adopted.pendingMealRevision = meal.revision
        try saveTurn(adopted)
        return adopted
    }
    func validateCoachWrites(_ writes: [CoachWrite], turn: CoachTurn, mode: CoachWriteMode, at: Date) throws -> [CoachWrite] {
        guard Set(writes.map(\.target)).count == writes.count else { throw CoachError.invalidArguments }
        let normalized = try writes.map { try resolvedWeightWrite($0, turn: turn) }
        guard Set(normalized.map(\.target)).count == normalized.count else { throw CoachError.invalidArguments }
        let targets = normalized.compactMap { write -> String? in
            switch write {
            case .correctWeight(let id, _, _, _), .deleteWeight(let id, _): "weight/\(id)"
            case .editWorkout(let id, _, _), .deleteWorkout(let id, _): "workout/\(id)"
            case .weight(let date, _, _, _): "weight-date/\(date)"
            case .workout(let date, _): "workout-date/\(date)"
            default: nil
            }
        }
        guard Set(targets).count == targets.count else { throw CoachError.invalidArguments }
        if turn.pendingMealID != nil {
            guard normalized.filter({ if case .food = $0 { return true }; return false }).count <= 1 else { throw CoachError.invalidArguments }
        }
        var newCount = 0
        for write in normalized {
            let key = "\(turn.id)/\(write.target)"
            if let receipt = turn.receipts.first(where: { $0.operationKey == key }) {
                if let fingerprint = receipt.commandFingerprint { guard try fingerprint == write.commandFingerprint() else { throw CoachError.invalidArguments } }
                try validateReplay(write, receipt: receipt)
            } else {
                guard mode != .replayOnly else { throw CoachError.invalidArguments }
                newCount += 1; try validateCoachWrite(write, turn: turn, at: at)
            }
        }
        guard turn.receipts.count + newCount <= 16 else { throw CoachError.limitExceeded }
        return normalized
    }
    private func resolvedWeightWrite(_ write: CoachWrite, turn: CoachTurn) throws -> CoachWrite {
        guard case .weight(let date, let value, let unit, let revision) = write else { return write }
        if turn.receipts.contains(where: { $0.operationKey == "\(turn.id)/weight/\(date)" }) { return write }
        guard let day = try dayForDate(date) else { return write }
        if let receipt = turn.receipts.first(where: { $0.weightID != nil && $0.operationKey == "\(turn.id)/correct_weight/\($0.weightID!)" && $0.dayID == day.id }) {
            guard let revision else { throw DiaryError.staleRevision }; return .correctWeight(id: receipt.weightID!, value: value, unit: unit, revision: revision)
        }
        if let existing = try weight(on: day.id) { guard let revision else { throw DiaryError.staleRevision }; return .correctWeight(id: existing.id, value: value, unit: unit, revision: revision) }
        return write
    }
    private func validateReplay(_ write: CoachWrite, receipt: CoachReceipt) throws {
        switch write {
        case .deleteWeight(let id, _): guard try exists("weight_tombstone", id) else { throw DiaryError.notFound }; return
        case .deleteWorkout(let id, _): guard try exists("workout_tombstone", id) else { throw DiaryError.notFound }; return
        case .manual(.deleteMeal(let id, _), _): guard try exists("tombstone", id) else { throw DiaryError.notFound }; return
        case .manual(.deleteItem(let meal, let item, _, _), _):
            guard try !mealItems(id: meal).contains(where: { $0.id == item }) else { throw DiaryError.notFound }; return
        case .manual(.deletePhoto(let meal, let photo, _), _):
            _ = try mealRecord(id: meal); guard try photoMetadata(photoID: photo, owner: .meal(meal)) == nil else { throw DiaryError.notFound }; return
        case .manual(.attach(let meal, let ids, _, _), _):
            _ = try mealRecord(id: meal)
            for id in ids { guard try photoMetadata(photoID: id, owner: .meal(meal)) != nil else { throw DiaryError.notFound } }; return
        default: break
        }
        if let id = receipt.mealID {
            _ = try mealRecord(id: id)
            if let item = receipt.itemID { guard try mealItems(id: id).contains(where: { $0.id == item }) else { throw DiaryError.notFound } }
        }
        if let id = receipt.weightID { _ = try weight(id: id) }
        if let id = receipt.workoutID { _ = try workout(id: id) }
        if let id = receipt.goalID { guard try exists("goal", id) else { throw DiaryError.notFound } }
        if let id = receipt.dayID { _ = try database.trackingDay(id: id) }
    }
    private func exists(_ table: String, _ id: UUID) throws -> Bool { try database.mutationInteger("SELECT COUNT(*) FROM \(table) WHERE id = ?", [.text(id.uuidString)]) == 1 }
    private func validateCoachWrite(_ write: CoachWrite, turn: CoachTurn, at: Date) throws {
        func meal(_ id: UUID, revision: Int) throws -> DiaryMeal {
            guard turn.pendingMealID == nil || turn.pendingMealID == id else { throw DiaryError.invalidData }
            let meal = try mealRecord(id: id)
            guard meal.revision == revision, turn.pendingMealID != id || turn.pendingMealRevision == revision else { throw DiaryError.staleRevision }; return meal
        }
        switch write {
        case .food(let date, let items, let time, _, _):
            guard !items.isEmpty else { throw DiaryError.invalidData }; try validateItems(items); _ = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
            // After midnight a meal still belongs to the waking day before it.
            if let time { guard time.timeIntervalSince1970.isFinite, [diaryDateLabel(time, zone: turn.captureTimeZoneID), wakingDateLabel(time, zone: turn.captureTimeZoneID)].contains(date) else { throw DiaryError.invalidData } }
            if let id = turn.pendingMealID {
                let current = try mealRecord(id: id), submission = try submission(id: turn.id, mealID: id)
                guard submission.state != .cancelled else { throw DiaryError.notFound }
                guard current.revision == turn.pendingMealRevision else { throw DiaryError.staleRevision }
                _ = try addedCoachItems(items, meal: current, turnID: turn.id)
                if current.revision > 0 { let day = try database.trackingDay(id: current.dayID); guard day.localDate == date else { throw DiaryError.ambiguousDay } }
            }
        case .correction(let id, let item, let revision):
            _ = try meal(id, revision: revision)
            guard let previous = try mealItems(id: id).first(where: { $0.id == item.id }) else { throw DiaryError.notFound }
            try validateItems([diaryCorrectedItem(item, previous: previous, explicitNutrients: [])])
        case .close(let date, _), .workout(let date, _): _ = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
        case .weight(let date, let value, let unit, let revision):
            _ = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
            guard revision == nil else { throw DiaryError.staleRevision }
            try validateWeightFields(WeightEntry(dayID: nil, measuredAt: turn.capturedAt, value: value, unit: unit))
        case .correctWeight(let id, let value, let unit, let revision):
            var record = try weight(id: id); guard record.revision == revision else { throw DiaryError.staleRevision }; record.value = value; record.unit = unit; record.revision += 1; try validateWeightFields(record)
        case .editWorkout(let id, let draft, let revision):
            var record = try workout(id: id); guard !record.isFromHealth else { throw DiaryError.notFound } // Coach never changes Health workouts
            guard record.revision == revision else { throw DiaryError.staleRevision }
            record.kind = draft.kind; record.durationMinutes = draft.durationMinutes; record.exercises = draft.exercises; record.estimatedBurnKcal = draft.estimatedBurnKcal; record.burnSource = draft.burnSource; record.revision += 1; try validateWorkoutFields(record)
        case .deleteWeight(let id, let revision): guard try weight(id: id).revision == revision else { throw DiaryError.staleRevision }
        case .deleteWorkout(let id, let revision):
            let record = try workout(id: id); guard !record.isFromHealth else { throw DiaryError.notFound }
            guard record.revision == revision else { throw DiaryError.staleRevision }
        case .manual(let edit, _):
            switch edit {
            case .item(let id, let item, let revision, let submissionID, let explicitNutrients, let original, _):
                _ = try meal(id, revision: revision)
                let items = try submissionID.map { try submission(id: $0, mealID: id).proposal?.items ?? [] } ?? mealItems(id: id)
                guard items.first(where: { $0.id == item.id }) == original else { throw DiaryError.staleRevision }; try validateItems([diaryCorrectedItem(item, previous: original, explicitNutrients: explicitNutrients)])
            case .append(let id, let items, let revision, _): _ = try meal(id, revision: revision); try validateItems(items); guard try mealProjection(id: id).state == .saved else { throw DiaryError.invalidData }
            case .accept(let id, let submissionID, let revision): _ = try meal(id, revision: revision); _ = try submission(id: submissionID, mealID: id)
            case .move(let id, let date, let revision, let day): guard try meal(id, revision: revision).dayID == day else { throw DiaryError.staleRevision }; _ = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
            case .deleteMeal(let id, let revision), .retry(let id, let revision): _ = try meal(id, revision: revision)
            case .attach(let id, let photos, _, let revision):
                _ = try meal(id, revision: revision)
                guard !photos.isEmpty, Set(photos).count == photos.count else { throw DiaryError.invalidData }
                for photo in photos { guard turn.photoIDs.contains(photo), try photoMetadata(photoID: photo, owner: .meal(id)) == nil else { throw DiaryError.notFound } }
            case .deleteItem(let id, let item, let revision, _):
                _ = try meal(id, revision: revision); let items = try mealItems(id: id)
                guard items.contains(where: { $0.id == item }) else { throw DiaryError.notFound }; guard items.count > 1 else { throw DiaryError.invalidData }
            case .scaleMeal(let id, let target, let revision):
                _ = try meal(id, revision: revision); guard try mealProjection(id: id).state == .saved else { throw DiaryError.invalidData }
                let known = try mealItems(id: id).compactMap(\.nutrition.kcal).reduce(0, +)
                guard known > 0, (0.1...3).contains(target / known) else { throw DiaryError.invalidData }
            case .deletePhoto(let id, let photo, let revision): _ = try meal(id, revision: revision); guard try photoMetadata(photoID: photo, owner: .meal(id)) != nil else { throw DiaryError.notFound }
            case .goals(let date, let targets, _, _, _, let revision, _):
                guard try exactGoal(on: date)?.revision == revision else { throw DiaryError.staleRevision }
                guard Set(targets.map(\.nutrient)).count == targets.count, targets.allSatisfy({ ["kcal", "carbs", "protein", "fat"].contains($0.nutrient) }) else { throw DiaryError.invalidData }
            case .preferences(_, _, let revision, _, _): guard head.revision == revision else { throw DiaryError.staleRevision }
            case .remember: break
            case .forget(let name): guard (head.profile.rememberedFoods ?? []).contains(where: { $0.names(name) }) else { throw DiaryError.notFound }
            case .startDay(let revision):
                guard head.revision == revision else { throw DiaryError.staleRevision }
                guard wakingDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID) == wakingDateLabel(at, zone: head.profile.timeZoneID), try head.activeDayID.map({ try database.trackingDay(id: $0).startAt <= turn.capturedAt }) ?? true else { throw DiaryError.ambiguousDay }
            case .coverage(let date, _): _ = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
            case .skipDays:
                // The receipt needs a day to belong to, even when there is nothing to skip.
                guard head.activeDayID != nil else { throw DiaryError.notFound }
            case .undo(let key) where DayReview.turnID(operationKey: key) != nil:
                guard let id = DayReview.turnID(operationKey: key), try self.turn(id: id)?.dayReview?.outcome != nil else { throw DiaryError.staleRevision }
            case .undo(let key) where try isHeldDelete(key):
                guard try deletedUndoUsable(key, now: at, turn: turn) else { throw DiaryError.staleRevision }
            case .undo(let key):
                guard let undo = try coachUndo(key) else { throw CoachError.invalidArguments }
                guard !undo.undone, try undoState(undo.mealID) == undo.afterState else { throw DiaryError.staleRevision }
            case .open: break
            }
        }
    }
    private func coachDay(_ date: String, turn: CoachTurn, activateIfEmpty: Bool = true, exact: Bool = false) throws -> TrackingDay {
        let noon = try diaryDateOnlyInstant(date, zone: turn.captureTimeZoneID)
        let calendarDate = diaryDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID), waking = wakingDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID)
        let active = date == calendarDate || date == waking ? try turn.activeDayID.map { try database.trackingDay(id: $0) } : nil
        // A send after midnight is current for its waking date too, unless a later day already started (early start, flying west).
        let current = date == calendarDate || (date == waking && (active == nil || active!.localDate <= waking))
        var rollsOver = false
        if !exact && current {
            if let id = turn.resolvedDayID { return try database.trackingDay(id: id) }
            if let active {
                // The open day also covers a waking date at or before it (before the cutoff, or after flying west), so food stays in it.
                if waking <= active.localDate { return active }
                // After the cutoff with yesterday still open (the app stayed open), this capture starts the new day.
                rollsOver = active.localDate < waking && date == waking && head.activeDayID == active.id
                if active.localDate != date && !rollsOver { throw DiaryError.ambiguousDay }
            }
        }
        let day = try resolveDay(localDate: date, timeZoneID: turn.captureTimeZoneID, at: current ? turn.capturedAt : noon)
        if activateIfEmpty && current && (head.activeDayID == nil || rollsOver) { try activateDay(day) }
        return day
    }
    private func addSource(kind: String, recordID: UUID, turnID: UUID, origin: Bool) throws {
        guard try exists(kind, recordID) else { return }
        try database.execute("INSERT OR IGNORE INTO record_source(kind, recordID, turnID, relation) VALUES (?, ?, ?, ?)", [.text(kind), .text(recordID.uuidString), .text(turnID.uuidString), .text(origin ? "origin" : "reference")])
    }
    private func addedCoachItems(_ items: [FoodItem], meal: DiaryMeal, turnID: UUID) throws -> [FoodItem] {
        guard meal.revision > 0 else { return items }
        let pending = try mealSubmissions(id: meal.id).first { $0.id == turnID && $0.state == .awaitingReview }?.proposal?.items
        let previous = try pending ?? mealItems(id: meal.id), ids = Set(previous.map(\.id)), names = Set(previous.map { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() })
        guard items.allSatisfy({ !ids.contains($0.id) && !names.contains($0.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()) }) else { throw DiaryError.invalidData }
        let result = previous + items; try validateItems(result); return result
    }
    /// Names the meal for its foods as they stand after this write, including foods still awaiting review.
    // shortcut: Coach undo restores items only, so an undone retitle shows the food names; store the title in coach_undo if owners miss it.
    private func titleMeal(_ id: UUID, _ text: String?) throws {
        guard let text else { return }
        var meal = try mealRecord(id: id)
        let review = try mealSubmissions(id: id).last { $0.state == .awaitingReview }?.proposal?.items
        meal.title = MealTitle(text: text, foods: try (review ?? mealItems(id: id)).map(\.name))
        try saveMeal(meal)
    }
    private func mealResult(_ id: UUID) throws -> CoachContext.Meal {
        let meal = try mealProjection(id: id)
        var result = CoachContext.Meal(id: meal.id, dayID: meal.dayID, revision: meal.revision, eatenAt: meal.eatenAt, timePrecision: meal.timePrecision, items: meal.items, state: meal.state)
        result.portions = try coachPortions(dayID: meal.dayID, meal: meal.state == .saved ? meal.items : nil)
        return result
    }
    fileprivate func applyCoachWrite(_ write: CoachWrite, turn: CoachTurn, at: Date) throws -> CoachReceipt {
        var receipt = CoachReceipt(operationKey: "\(turn.id)/\(write.target)", turnID: turn.id, dayID: nil, committedRevision: head.revision + 1, resultJSON: "{}")
        switch write {
        case .food(let date, let items, let time, let review, let title):
            let day = try coachDay(date, turn: turn), isNew = turn.pendingMealID == nil
            // A time the user stated wins; otherwise food for the send date, or the waking day a late-night send still
            // belongs to, takes the send time and other dates stay date-only.
            let sentToday = [diaryDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID), wakingDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID)].contains(date)
            var meal = try turn.pendingMealID.map { try mealRecord(id: $0) } ?? DiaryMeal(dayID: day.id, capturedAt: turn.capturedAt, eatenAt: time ?? (sentToday ? turn.capturedAt : day.startAt), revision: 0, timePrecision: time != nil || sentToday ? nil : .dateOnly, timeZoneID: turn.captureTimeZoneID)
            if isNew { try insertMeal(meal) }
            let proposalItems = try addedCoachItems(items, meal: meal, turnID: turn.id)
            if let pending = turn.pendingMealID {
                var submission = try submission(id: turn.id, mealID: pending)
                submission.proposal = AnalysisOutput(profileID: head.profile.id, mealID: meal.id, submissionID: turn.id, baseRevision: meal.revision, items: proposalItems)
                meal.dayID = day.id
                if submission.reviewFirst || review { submission.state = .awaitingReview }
                else {
                    try saveMeal(meal)
                    meal = try commitSavedItems(mealID: meal.id, items: proposalItems, expectedRevision: meal.revision); submission.state = .saved
                }
                if turn.pendingMealRevision == 0, let time { meal.eatenAt = time; meal.timePrecision = nil }
                else if turn.pendingMealRevision == 0 && day.id != turn.activeDayID { meal.eatenAt = day.startAt; meal.timePrecision = .dateOnly }
                try saveMeal(meal); try saveSubmission(submission, meal: meal)
            } else if review {
                let proposal = AnalysisOutput(profileID: head.profile.id, mealID: meal.id, submissionID: turn.id, baseRevision: 0, items: items)
                try saveSubmission(MealSubmission(id: turn.id, baseRevision: 0, text: turn.text, photoIDs: turn.photoIDs, reviewFirst: true, state: .awaitingReview, proposal: proposal), meal: meal)
            } else { meal = try commitSavedItems(mealID: meal.id, items: items, expectedRevision: meal.revision) }
            try addSource(kind: "meal", recordID: meal.id, turnID: turn.id, origin: isNew)
            for photo in try photoReferences(owner: .coachTurn(turn.id)) {
                guard try photoConsumers(photoID: photo.photoID, owner: photo.owner) == [turn.id] else { throw DiaryError.invalidData }
                // The final receipt establishes this consumer's meal link atomically; never reread a future receipt.
                try transferPhoto(photoID: photo.photoID, from: photo.owner, to: .meal(meal.id), consumers: [], removeSource: false)
                try database.execute("INSERT INTO photo_consumer(ownerKind, parentID, photoID, turnID) VALUES ('meal', ?, ?, ?)", [.text(meal.id.uuidString), .text(photo.photoID.uuidString), .text(turn.id.uuidString)])
                try removePhoto(photoID: photo.photoID, owner: photo.owner)
            }
            try titleMeal(meal.id, title)
            receipt.dayID = day.id; receipt.mealID = meal.id; receipt.resultJSON = try coachJSON(mealResult(meal.id))
        case .correction(let id, let item, _):
            var meal = try mealRecord(id: id), items = try mealItems(id: id)
            let pending = turn.pendingMealID == id ? try submission(id: turn.id, mealID: id) : nil
            if let proposal = pending?.proposal, pending?.state == .awaitingReview { items = proposal.items }
            guard let index = items.firstIndex(where: { $0.id == item.id }) else { throw DiaryError.notFound }
            let edited = try diaryCorrectedItem(item, previous: items[index], explicitNutrients: []); items[index] = edited; try validateItems(items)
            if var submission = pending {
                submission.proposal = AnalysisOutput(profileID: head.profile.id, mealID: id, submissionID: turn.id, baseRevision: submission.baseRevision, items: items)
                if submission.reviewFirst { submission.state = .awaitingReview }
                else { try updateCoachItem(edited, mealID: id); meal.revision += 1; submission.state = .saved }
                try saveMeal(meal); try saveSubmission(submission, meal: meal)
            } else { try updateCoachItem(edited, mealID: id); meal.revision += 1; try saveMeal(meal) }
            struct Result: Encodable { var mealID: UUID; var targetLocalDate: String; var revision: Int; var state: SubmissionState; var item: FoodItem }
            receipt.dayID = meal.dayID; receipt.mealID = id; receipt.itemID = item.id
            receipt.resultJSON = try coachJSON(Result(mealID: id, targetLocalDate: database.trackingDay(id: meal.dayID).localDate, revision: meal.revision, state: mealProjection(id: id).state, item: edited))
            try addSource(kind: "meal", recordID: id, turnID: turn.id, origin: false)
        case .close(let date, let completeness):
            var day = try coachDay(date, turn: turn); day.completeness = completeness; day.closedAt = turn.capturedAt; try saveDay(day)
            receipt.dayID = day.id; receipt.resultJSON = try coachJSON(day)
        case .weight(let date, let value, let unit, let revision):
            let current = date == diaryDateLabel(turn.capturedAt, zone: turn.captureTimeZoneID)
            var clock = turn; if current { clock.activeDayID = nil; clock.resolvedDayID = nil }
            let day = try coachDay(date, turn: clock, activateIfEmpty: false)
            let conflicting = try records("day", clause: "json_extract(CAST(payload AS TEXT), '$.localDate') = ? AND id != ?", values: [.text(date), .text(day.id.uuidString)])
            for row in conflicting { guard let id = UUID(uuidString: row.id) else { throw DiaryError.invalidData }; guard try weight(on: id) == nil else { throw DiaryError.staleRevision } }
            let active = try head.activeDayID.map { try database.trackingDay(id: $0) }
            if current && date == diaryDateLabel(at, zone: head.profile.timeZoneID) && (active == nil || (active!.localDate <= date && active!.startAt <= turn.capturedAt)) { try activateDay(day) }
            let saved = try setWeight(dayID: day.id, value: value, unit: unit, expectedRevision: revision)
            receipt.dayID = day.id; receipt.weightID = saved.id; receipt.resultJSON = try coachJSON(saved)
            try addSource(kind: "weight", recordID: saved.id, turnID: turn.id, origin: true)
        case .correctWeight(let id, let value, let unit, _):
            var record = try weight(id: id); record.value = value; record.unit = unit; record.revision += 1; try saveWeight(record)
            receipt.dayID = try weightReceiptDay(record).id; receipt.weightID = id; receipt.resultJSON = try coachJSON(record)
            try addSource(kind: "weight", recordID: id, turnID: turn.id, origin: false)
        case .workout(let date, let draft):
            let day = try coachDay(date, turn: turn), saved = try createWorkout(dayID: day.id, draft: draft)
            receipt.dayID = day.id; receipt.workoutID = saved.id; receipt.resultJSON = try coachJSON(saved)
            try addSource(kind: "workout", recordID: saved.id, turnID: turn.id, origin: true)
        case .editWorkout(let id, let draft, _):
            var record = try workout(id: id); record.kind = draft.kind; record.durationMinutes = draft.durationMinutes; record.exercises = draft.exercises; record.estimatedBurnKcal = draft.estimatedBurnKcal; record.burnSource = draft.burnSource; record.revision += 1; try saveWorkout(record)
            receipt.dayID = record.dayID; receipt.workoutID = id; receipt.resultJSON = try coachJSON(record)
            try addSource(kind: "workout", recordID: id, turnID: turn.id, origin: false)
        case .deleteWeight(let id, let revision):
            receipt.dayID = try weightReceiptDay(weight(id: id)).id; receipt.weightID = id
            try deleteWeight(id: id, revision: revision); receipt.resultJSON = try coachJSON(Deleted(id: id))
        case .deleteWorkout(let id, let revision):
            receipt.dayID = try workout(id: id).dayID; receipt.workoutID = id
            try deleteWorkout(id: id, revision: revision); receipt.resultJSON = try coachJSON(Deleted(id: id))
        case .manual(let edit, _): try applyManual(edit, turn: turn, at: at, receipt: &receipt)
        }
        return receipt
    }
    private struct Deleted: Encodable { var id: UUID; var deleted = true }
    /// Food writes only: the meal's saved items before the change; empty for a new meal, whose undo deletes it.
    func undoSnapshot(_ write: CoachWrite, turn: CoachTurn) throws -> [FoodItem]? {
        switch write {
        case .food:
            // A capture placeholder has no saved items; deleting it would strand its turn, so it gets no undo.
            guard let id = turn.pendingMealID else { return [] }
            let items = try mealItems(id: id); return items.isEmpty ? nil : items
        case .correction(let id, _, _), .manual(.item(let id, _, _, _, _, _, _), _), .manual(.append(let id, _, _, _), _),
             .manual(.deleteItem(let id, _, _, _), _), .manual(.scaleMeal(let id, _, _), _): return try mealItems(id: id)
        default: return nil
        }
    }
    func saveUndo(key: String, turnID: UUID, mealID: UUID, before: [FoodItem]) throws {
        // Review proposals stay with their own review flow.
        guard try mealProjection(id: mealID).state == .saved else { return }
        let payload: DiaryDatabase.Value = before.isEmpty ? .null : .blob(try JSONEncoder().encode(before))
        try database.execute("INSERT OR IGNORE INTO coach_undo(operationKey, turnID, mealID, afterRevision, afterState, beforePayload) VALUES (?, ?, ?, ?, ?, ?)",
            [.text(key), .text(turnID.uuidString), .text(mealID.uuidString), .integer(try mealRecord(id: mealID).revision), .text(try undoState(mealID)), payload])
    }
    /// Captures, photos and moves don't bump the meal revision, so availability also compares day, submissions and photos.
    private func undoState(_ mealID: UUID) throws -> String {
        let meal = try mealRecord(id: mealID)
        let submissions = try mealSubmissions(id: mealID).map(\.id.uuidString).sorted(), photos = try photoReferences(owner: .meal(mealID)).map(\.photoID.uuidString).sorted()
        return "\(meal.revision)/\(meal.dayID)/" + submissions.joined(separator: ",") + "/" + photos.joined(separator: ",")
    }
    func coachUndo(_ key: String) throws -> (mealID: UUID, afterRevision: Int, afterState: String, before: [FoodItem]?, undone: Bool)? {
        let statement = try database.mutationStatement("SELECT mealID, afterRevision, beforePayload, undone, afterState FROM coach_undo WHERE operationKey = ?", [.text(key)])
        defer { sqlite3_finalize(statement) }
        guard try database.mutationStep(statement) else { return nil }
        guard let mealID = try database.mutationOptionalUUID(statement, 0) else { throw DiaryError.invalidData }
        let before = sqlite3_column_type(statement, 2) == SQLITE_NULL ? nil : try JSONDecoder().decode([FoodItem].self, from: database.mutationBlob(statement, 2))
        return (mealID, Int(sqlite3_column_int64(statement, 1)), try database.mutationText(statement, 4), before, sqlite3_column_int64(statement, 3) != 0)
    }
    func coachUndoState(_ key: String, now: Date) throws -> CoachUndoState? {
        if try database.mutationInteger("SELECT COUNT(*) FROM coach_undo_deleted WHERE operationKey = ?", [.text(key)]) == 1 { return try deletedUndoState(key, now: now) }
        guard let undo = try coachUndo(key) else { return nil }
        if undo.undone { return .undone }
        do { return try undoState(undo.mealID) == undo.afterState ? .available : nil } catch DiaryError.notFound { return nil }
    }
    /// Restores the snapshot only while the meal is exactly as that change left it; never recreates a deleted meal.
    @discardableResult func undoCoachChange(_ key: String, now: Date) throws -> UUID? {
        if try isHeldDelete(key) {
            switch try deletedUndoState(key, now: now) {
            case .available: break
            case .undone: throw DiaryError.staleRevision
            case nil: throw DiaryError.undoExpired
            }
            if case .meal(let id) = try undoDeleted(key) { return id } else { return nil }
        }
        guard let undo = try coachUndo(key) else {
            // A purged held copy leaves only the key behind.
            throw ["/delete_", "/undo/"].contains(where: key.contains) ? DiaryError.undoExpired : DiaryError.notFound
        }
        guard !undo.undone, try undoState(undo.mealID) == undo.afterState else { throw DiaryError.staleRevision }
        if let before = undo.before { _ = try commitSavedItems(mealID: undo.mealID, items: before, expectedRevision: undo.afterRevision) }
        else { try deleteMeal(undo.mealID) }
        try database.execute("UPDATE coach_undo SET undone = 1 WHERE operationKey = ?", [.text(key)])
        return undo.before == nil ? nil : undo.mealID
    }
    private func updateCoachItem(_ item: FoodItem, mealID: UUID) throws {
        let id = "\(mealID)/\(item.id)", bytes = try JSONEncoder().encode(item)
        try database.execute("UPDATE item SET payload = ? WHERE id = ? AND parent = ?", [.blob(bytes), .text(id), .text(mealID.uuidString)])
        guard sqlite3_changes(database.connection) == 1 else { throw DiaryError.notFound }
        try contribution(table: "item", rowID: id, parentID: mealID.uuidString, encodedBytes: bytes.count)
    }
    private func weightReceiptDay(_ weight: WeightEntry) throws -> TrackingDay {
        if let id = weight.dayID { return try database.trackingDay(id: id) }
        let date = diaryDateLabel(weight.measuredAt, zone: head.profile.timeZoneID)
        return try resolveDay(localDate: date, timeZoneID: head.profile.timeZoneID, at: diaryDateOnlyInstant(date, zone: head.profile.timeZoneID))
    }
    private func applyManual(_ edit: CoachManualEdit, turn: CoachTurn, at: Date, receipt: inout CoachReceipt) throws {
        switch edit {
        case .item(let id, let item, _, let submissionID, let explicitNutrients, _, let title):
            try editItem(mealID: id, item: item, explicitNutrients: explicitNutrients, reviewSubmissionID: submissionID, expectedRevision: nil)
            try titleMeal(id, title)
            receipt.mealID = id; receipt.itemID = item.id; receipt.dayID = try mealRecord(id: id).dayID; receipt.resultJSON = try coachJSON(mealResult(id))
        case .append(let id, let items, _, let title):
            let meal = try mealRecord(id: id), submissionID = UUID(), previous = try mealItems(id: id)
            try saveSubmission(MealSubmission(id: submissionID, baseRevision: meal.revision, text: turn.text, photoIDs: [], reviewFirst: false), meal: meal)
            try applyAnalysis(AnalysisOutput(profileID: head.profile.id, mealID: id, submissionID: submissionID, baseRevision: meal.revision, items: previous + items))
            try titleMeal(id, title)
            receipt.dayID = meal.dayID; receipt.mealID = id; receipt.resultJSON = try coachJSON(mealResult(id))
        case .accept(let id, let submissionID, _):
            try acceptReview(mealID: id, submissionID: submissionID)
            receipt.mealID = id; receipt.dayID = try mealRecord(id: id).dayID; receipt.resultJSON = try coachJSON(mealResult(id))
        case .move(let id, let date, _, _):
            let day = try coachDay(date, turn: turn, activateIfEmpty: false, exact: true)
            try moveMeal(id, to: day.id, eatenAt: nil, expectedRevision: nil, expectedDayID: nil)
            receipt.dayID = day.id; receipt.mealID = id; receipt.resultJSON = try coachJSON(mealResult(id))
        case .deleteMeal(let id, _):
            receipt.dayID = try mealRecord(id: id).dayID; receipt.mealID = id; try deleteMeal(id); receipt.resultJSON = try coachJSON(Deleted(id: id))
        case .attach(let id, let photos, let role, _):
            for photoID in photos {
                let statement = try database.domainStatement("SELECT ownerKind, parentID FROM photo_consumer WHERE turnID = ? AND photoID = ?", [.text(turn.id.uuidString), .text(photoID.uuidString)])
                defer { sqlite3_finalize(statement) }; guard try database.mutationStep(statement), let parent = try database.mutationOptionalUUID(statement, 1) else { throw DiaryError.notFound }
                let owner: DiaryPhotoOwner = try database.mutationText(statement, 0) == "meal" ? .meal(parent) : .coachTurn(parent)
                guard try !database.mutationStep(statement) else { throw DiaryError.invalidData }
                try transferPhoto(photoID: photoID, from: owner, to: .meal(id), consumers: [], removeSource: false)
                try updatePhotoRole(mealID: id, photoID: photoID, role: role)
                try database.execute("INSERT INTO photo_consumer(ownerKind, parentID, photoID, turnID) VALUES ('meal', ?, ?, ?)", [.text(id.uuidString), .text(photoID.uuidString), .text(turn.id.uuidString)])
                if owner == .coachTurn(turn.id) { try removePhoto(photoID: photoID, owner: owner) }
            }
            receipt.dayID = try mealRecord(id: id).dayID; receipt.mealID = id; receipt.resultJSON = try coachJSON(mealResult(id))
        case .deleteItem(let id, let item, _, let title):
            try deleteItem(mealID: id, itemID: item, expectedRevision: nil)
            try titleMeal(id, title)
            receipt.mealID = id; receipt.itemID = item; receipt.dayID = try mealRecord(id: id).dayID; receipt.resultJSON = try coachJSON(mealResult(id))
        case .scaleMeal(let id, let target, _):
            try scaleMeal(mealID: id, targetKcal: target, expectedRevision: nil)
            receipt.mealID = id; receipt.dayID = try mealRecord(id: id).dayID; receipt.resultJSON = try coachJSON(mealResult(id))
        case .deletePhoto(let id, let photoID, _):
            receipt.dayID = try mealRecord(id: id).dayID; receipt.mealID = id
            try deleteMealPhoto(mealID: id, photoID: photoID); receipt.resultJSON = try coachJSON(Deleted(id: photoID))
        case .retry(let id, _):
            let selected = try ids("SELECT i.turnID FROM coach_index i WHERE i.turnID != ? AND i.state IN ('needsRetry','needsClarification','waitingForConnection','waitingForNetwork','captured') AND (i.pendingMealID = ? OR EXISTS (SELECT 1 FROM record_source r WHERE r.turnID = i.turnID AND r.kind = 'meal' AND r.recordID = ?)) ORDER BY i.sequence DESC LIMIT 1", [.text(turn.id.uuidString), .text(id.uuidString), .text(id.uuidString)])
            guard let selectedID = selected.first, var paused = try self.turn(id: selectedID) else { throw DiaryError.notFound }
            if paused.receipts.isEmpty, paused.pendingMealID != nil {
                let meal = try mealRecord(id: id); var submission = try submission(id: paused.id, mealID: id)
                submission.baseRevision = meal.revision; submission.proposal = nil; try saveSubmission(submission, meal: meal); paused.pendingMealRevision = meal.revision
            }
            paused.state = .captured; paused.assistantText = nil; try saveTurn(paused)
            struct Queued: Encodable { var queued = true; var turnID: UUID }
            receipt.dayID = try mealRecord(id: id).dayID; receipt.mealID = id; receipt.resultJSON = try coachJSON(Queued(turnID: selectedID))
        case .goals(let date, let targets, let weight, let clear, let credit, _, let plan):
            let exact = try exactGoal(on: date)
            var value = try exact ?? goal(on: date) ?? GoalRecord(effectiveLocalDate: date, timeZoneID: turn.captureTimeZoneID, targets: NutritionValues(), goalWeightKg: nil, exerciseCreditEnabled: false)
            if exact == nil { value.id = UUID(); value.effectiveLocalDate = date; value.timeZoneID = turn.captureTimeZoneID }
            for target in targets { value.targets.set(target) }
            if clear { value.goalWeightKg = nil } else if let weight { value.goalWeightKg = weight }
            if let credit { value.exerciseCreditEnabled = credit }
            // The goal started from the one in effect, so its plan carries forward; only what the edit names changes.
            if let plan {
                var updated = value.plan ?? TrackingPlan(kind: "calories")
                for edit in plan.budget { updated.budget[edit.group] = edit.value }
                for edit in plan.sizes { updated.sizes[edit.group] = edit.value }
                if plan.kind == "portions" { updated.turnOn(targets: value.targets) } else if let kind = plan.kind { updated.kind = kind }
                value.plan = updated
            }
            let saved = try setGoal(value, revision: exact?.revision); receipt.goalID = saved.id; receipt.resultJSON = try coachJSON(saved)
        case .preferences(let zone, let text, _, let dietOn, let dietOff):
            var profile = head.profile; if let zone { profile.timeZoneID = zone }; if let text { profile.preferences = text }
            let kept = profile.dietTags.filter { !dietOff.contains($0) }
            if !dietOn.isEmpty || !dietOff.isEmpty { profile.dietTags = kept + dietOn.filter { !kept.contains($0) } }
            try updateProfile(profile, expectedProfile: nil)
            profile.rememberedFoods = nil // read with get_remembered_foods
            struct Result: Encodable { var profile: DiaryProfile; var diaryRevision: Int }
            receipt.resultJSON = try coachJSON(Result(profile: profile, diaryRevision: head.revision + 1))
        case .remember(let food):
            var profile = head.profile; profile.remember(food)
            try updateProfile(profile, expectedProfile: nil)
            receipt.resultJSON = try coachJSON(RememberedFoodResult(remembered: food))
        case .forget(let name):
            var profile = head.profile; let forgotten = profile.rememberedFoods?.first { $0.names(name) }
            profile.forget { $0.names(name) }
            try updateProfile(profile, expectedProfile: nil)
            receipt.resultJSON = try coachJSON(RememberedFoodResult(forgotten: forgotten))
        case .startDay:
            let day = try startDay(at: turn.capturedAt); receipt.dayID = day.id; receipt.resultJSON = try coachJSON(day)
        case .coverage(let date, let completeness):
            var day = try coachDay(date, turn: turn, activateIfEmpty: false, exact: true); day.completeness = completeness
            // Counting a day with food again says it was real, so it is not offered for skipping next time.
            if completeness == .unknown, try daySummary(day).savedMealCount > 0 { day.completeness = .complete }
            try saveDay(day)
            receipt.dayID = day.id; receipt.resultJSON = try coachJSON(day)
        case .skipDays(let from, let to, let onlyUnfinished, let keep):
            receipt.dayID = head.activeDayID
            receipt.resultJSON = try skipDays(from: from, to: to, onlyUnfinished: onlyUnfinished, keep: Set(keep), turnID: turn.id, now: at)
        case .undo(let key) where DayReview.turnID(operationKey: key) != nil:
            guard let id = DayReview.turnID(operationKey: key) else { throw DiaryError.notFound }
            struct Undone: Encodable { var undone = true; var counted_again: [String] }
            receipt.dayID = head.activeDayID; receipt.resultJSON = try coachJSON(Undone(counted_again: DayReview.modelDates(try undoDaySkip(turnID: id))))
        case .undo(let key) where try isHeldDelete(key):
            switch try undoDeleted(key) {
            case .meal(let id): receipt.mealID = id; receipt.dayID = try mealRecord(id: id).dayID; receipt.resultJSON = try coachJSON(mealResult(id))
            case .weight(let id): let value = try weight(id: id); receipt.weightID = id; receipt.dayID = try weightReceiptDay(value).id; receipt.resultJSON = try coachJSON(value)
            case .workout(let id): let value = try workout(id: id); receipt.workoutID = id; receipt.dayID = value.dayID; receipt.resultJSON = try coachJSON(value)
            }
        case .undo(let key):
            guard let mealID = try coachUndo(key)?.mealID else { throw DiaryError.notFound }
            receipt.dayID = try mealRecord(id: mealID).dayID
            if let restored = try undoCoachChange(key, now: at) { receipt.mealID = restored; receipt.resultJSON = try coachJSON(mealResult(restored)) }
            else { receipt.resultJSON = try coachJSON(Deleted(id: mealID)) }
        case .open(let destination):
            receipt.destination = destination
            struct Handoff: Encodable { var destination: CoachDestination; var completed = false }
            receipt.resultJSON = try coachJSON(Handoff(destination: destination))
        }
        if let id = receipt.mealID { try addSource(kind: "meal", recordID: id, turnID: turn.id, origin: false) }
    }
}
