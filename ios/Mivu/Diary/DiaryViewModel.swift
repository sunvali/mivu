import Foundation
import Observation
import UIKit

struct MealDraft: Equatable {
    var submissionID = UUID()
    var text = ""
    var photos: [Data] = []
    var reviewFirst = false
    var isValid: Bool { !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !photos.isEmpty }
}

enum DiaryCaptureDestination: Equatable, Sendable {
    case automatic, day(UUID, dateOnly: Bool), newDay, meal(UUID)
}
enum DiaryCaptureResult: Equatable, Sendable {
    case saved(UUID), failed
}

@MainActor @Observable final class DiaryViewModel {
    /// A message a sheet or setup wants left unsent in Coach; the root view opens Coach with it and clears it.
    var pendingCoachDraft: String?
    let store: DiaryStore
    let sampleMode: Bool
    let photoWorkLimiter: PhotoWorkLimiter
    let exportCoordinator: DiaryExportCoordinator
    private let profileSelection: @Sendable (UUID) async throws -> DiaryReadModel
    // Foreground actions have their own load boundary; subscriber loads are independent.
    private let actionReadModelLoading: @Sendable (UUID) async throws -> DiaryReadModel
    private let subscriberReadModelLoading: @Sendable (UUID) async throws -> DiaryReadModel
    private let mealDetailLoading: @Sendable (UUID, UUID) async throws -> MealReadModel
    private let dayDetailLoading: @Sendable (UUID, UUID) async throws -> DiaryDayReadModel
    private let manualNutritionSaving: @Sendable (ManualNutritionPayload, DiarySelectionOwnership) async throws -> ManualNutritionSaveResult
    @ObservationIgnored private var captureTask: Task<DiaryCaptureResult, Never>?
    @ObservationIgnored private let beginCaptureProtection: @MainActor () -> (@MainActor () -> Void)
    private let captureDayAssignment: @Sendable (Date, DiarySelectionOwnership) async throws -> DayAssignment
    private let deviceTimeZone: @Sendable () -> TimeZone
    private let preferences: UserDefaults?
    let backup: FolderBackup?
    private(set) var readModel: DiaryReadModel?
    private(set) var timeZoneNotice: TimeZoneSwitch?
    private(set) var timeZoneMode: TimeZoneMode?
    /// Settings shows automatic until the diary is pinned; a profile with no saved mode follows the phone.
    var timeZoneAutomatic: Bool { if case .pinned = timeZoneMode { false } else { true } }
    private(set) var deviceZoneID: String?
    /// The zones behind the header tag: pinned to a profile zone whose clock differs from the phone's.
    var pinnedZones: (profile: String, device: String)? {
        guard case .pinned = timeZoneMode, let profile = readModel?.profile.timeZoneID, let device = deviceZoneID,
              TimeZoneSync.clockDiffers(profile, device, at: Date()) else { return nil }
        return (profile, device)
    }
    private(set) var selection: DiarySelectionOwnership?
    private(set) var workStatus = CoachWorkStatus()
    private(set) var photoLoader: DiaryPhotoLoader?
    private(set) var photoRequestGeneration: UInt64 = 0
    private(set) var changeGeneration: UInt64 = 0
    private(set) var savedMealID: UUID?
    private struct CaptureAttempt {
        let selection: DiarySelectionOwnership
        let draft: MealDraft
        let destination: DiaryCaptureDestination
        let photoRole: PhotoRole
        let at: Date
        let photos: [MealPhoto]
        let isNew: Bool
        var resolvedDestination: DiaryCaptureDestination?
    }
    private var manualCaptureAttempt: CaptureAttempt?
    private var exactMeals: [UUID: MealReadModel] = [:]
    private var exactDays: [UUID: DiaryDayReadModel] = [:]
    private var mealDetailRequests: [UUID: UUID] = [:]
    private var dayDetailRequests: [UUID: UUID] = [:]
    var resumeCoach: (() -> Void)?
    var retryCoachMeal: ((UUID) -> Void)?
    var protectedDataAvailable: () -> Bool = { UIApplication.shared.isProtectedDataAvailable }
    var profiles: [DiaryProfile] = []
    var errorMessage: String?
    var manualDayChanged = false
    var isSaving = false
    private(set) var isChangingProfile = false
    private(set) var captureReceipt: UUID?
    private(set) var companionCaptureEvent: CompanionEvent?
    private(set) var companionReviewEvent: CompanionEvent?
    private(set) var companionHabitEvent: CompanionEvent?
    private var companionReviewSubmissions: [UUID: Set<UUID>] = [:]
    var restoreGeneration = 0
    var backupStatus = FolderBackupStatus()
    private var backupGeneration: UUID?
    private var backupTask: Task<Void, Never>?
    private var backupTaskID: UUID?
    private var backupRequested: (DiarySelectionOwnership, Int, UUID)?
    private var backupScheduledRevision: Int?
    private var changesTask: Task<Void, Never>?
    private var sampleProcessingAllowed = true
    private var workerRerun = false
    private var worker: Task<Void, Never>?
    private var workerID: UUID?
    @ObservationIgnored private var memoryTask: Task<Void, Never>?

    init(store: DiaryStore, sampleMode: Bool = false, preferences: UserDefaults? = nil, backup: FolderBackup? = nil,
         profileSelection: (@Sendable (UUID) async throws -> DiaryReadModel)? = nil,
         actionReadModelLoading: (@Sendable (UUID) async throws -> DiaryReadModel)? = nil,
         subscriberReadModelLoading: (@Sendable (UUID) async throws -> DiaryReadModel)? = nil,
         mealDetailLoading: (@Sendable (UUID, UUID) async throws -> MealReadModel)? = nil,
         dayDetailLoading: (@Sendable (UUID, UUID) async throws -> DiaryDayReadModel)? = nil,
         photoWorkLimiter: PhotoWorkLimiter = PhotoWorkLimiter(), exportCoordinator: DiaryExportCoordinator? = nil,
         manualNutritionSaving: (@Sendable (ManualNutritionPayload, DiarySelectionOwnership) async throws -> ManualNutritionSaveResult)? = nil,
         deviceTimeZone: @Sendable @escaping () -> TimeZone = { NSTimeZone.resetSystemTimeZone(); return .current },
         beginCaptureProtection: @escaping @MainActor () -> (@MainActor () -> Void) = { CoachCaptureProtection.begin() },
         captureDayAssignment: (@Sendable (Date, DiarySelectionOwnership) async throws -> DayAssignment)? = nil) {
        self.manualNutritionSaving = manualNutritionSaving ?? { try await store.saveManualNutrition($0, expectedSelection: $1, expectedProfileID: $0.profileID) }
        self.captureDayAssignment = captureDayAssignment ?? { try await store.dayAssignment(at: $0, expectedSelection: $1, expectedProfileID: $1.identity.profileID) }
        self.beginCaptureProtection = beginCaptureProtection
        self.deviceTimeZone = deviceTimeZone
        self.store = store; self.sampleMode = sampleMode; self.preferences = preferences; self.backup = backup
        self.profileSelection = profileSelection ?? { try await store.selectProfile($0) }
        self.actionReadModelLoading = actionReadModelLoading ?? { try await store.diaryReadModel(expectedProfileID: $0) }
        self.subscriberReadModelLoading = subscriberReadModelLoading ?? { try await store.diaryReadModel(expectedProfileID: $0) }
        self.mealDetailLoading = mealDetailLoading ?? { try await store.meal(id: $0, expectedProfileID: $1) }
        self.dayDetailLoading = dayDetailLoading ?? { try await store.diaryDay(id: $0, expectedProfileID: $1) }
        self.photoWorkLimiter = photoWorkLimiter; self.exportCoordinator = exportCoordinator ?? DiaryExportCoordinator(store: store)
        memoryTask = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: UIApplication.didReceiveMemoryWarningNotification) {
                guard let self, !Task.isCancelled else { return }
                await self.photoLoader?.purgeForMemoryPressure(); self.photoRequestGeneration &+= 1
            }
        }
    }
    deinit { memoryTask?.cancel() }
    static func local() -> DiaryViewModel {
        let directory = DiaryLaunch.directory
        let processTime: @Sendable () -> Date = {
            #if DEBUG
            if CoachCorrectionUITestFixture.isEnabled { return CoachCorrectionUITestFixture.processInstant }
            #endif
            return Date()
        }
        var deviceZone: @Sendable () -> TimeZone = { NSTimeZone.resetSystemTimeZone(); return .current }
        if DiaryLaunch.isTimeZoneUITest { deviceZone = { TimeZone(identifier: "America/New_York") ?? .gmt } }
        return DiaryViewModel(store: DiaryStore(directory: directory, currentTime: processTime), sampleMode: DiaryLaunch.isSampleMode, preferences: DiaryLaunch.defaults,
            backup: FolderBackup(directory: directory.deletingLastPathComponent().appending(path: DiaryLaunch.isUITest ? "BackupSettings-" + (DiaryLaunch.testID?.uuidString ?? "test") : "BackupSettings", directoryHint: .isDirectory)),
            deviceTimeZone: deviceZone)
    }
    var activeDay: TrackingDay? { readModel?.activeDay }
    var todaysMeals: [MealReadModel] { readModel?.meals.sorted { $0.capturedAt > $1.capturedAt } ?? [] }
    func meal(_ id: UUID) -> MealReadModel? { readModel?.meals.first { $0.id == id } ?? exactMeals[id] }
    func day(_ id: UUID) -> TrackingDay? { activeDay?.id == id ? activeDay : exactDays[id]?.day }
    func dayDetail(_ id: UUID) -> DiaryDayReadModel? { exactDays[id] }
    /// The portions plan of the day a meal belongs to: today's goal for today, a loaded Diary day's own goal, and nil (grams) for any other day.
    func portionPlan(forDay dayID: UUID) -> TrackingPlan? {
        Portions.plan(readModel?.activeGoal?.portionPlan, forDay: dayID, activeDay: readModel?.activeDay?.id) ?? exactDays[dayID]?.goal?.portionPlan
    }
    func loadMeal(_ id: UUID) async {
        guard let token = selection, !Task.isCancelled else { return }
        let generation = changeGeneration, request = UUID()
        if mealDetailRequests[id] == nil, mealDetailRequests.count >= 30 { mealDetailRequests = [:] }
        mealDetailRequests[id] = request
        func isCurrent() -> Bool {
            !Task.isCancelled && !isChangingProfile && selection == token && changeGeneration == generation && mealDetailRequests[id] == request
        }
        defer { if mealDetailRequests[id] == request { mealDetailRequests[id] = nil } }
        do {
            let value = try await mealDetailLoading(id, token.identity.profileID)
            try await store.validateSelectionOwnership(token)
            guard isCurrent() else { return }
            if exactMeals.count >= 30 { exactMeals = [:] }; exactMeals[id] = value
            await loadDay(value.dayID)
        } catch DiaryError.notFound { if isCurrent() { exactMeals[id] = nil } }
        catch { if isCurrent() { present(error) } }
    }
    func loadDay(_ id: UUID) async {
        guard let token = selection, !Task.isCancelled else { return }
        let generation = changeGeneration, request = UUID()
        if dayDetailRequests[id] == nil, dayDetailRequests.count >= 30 { dayDetailRequests = [:] }
        dayDetailRequests[id] = request
        func isCurrent() -> Bool {
            !Task.isCancelled && !isChangingProfile && selection == token && changeGeneration == generation && dayDetailRequests[id] == request
        }
        defer { if dayDetailRequests[id] == request { dayDetailRequests[id] = nil } }
        do {
            let value = try await dayDetailLoading(id, token.identity.profileID)
            guard isCurrent() else { return }; if exactDays.count >= 30 { exactDays = [:] }; exactDays[id] = value
        } catch { if isCurrent() { present(error) } }
    }
    func load(createDefaultProfile: Bool = true) async {
        guard beginProfileTransition() else { return }
        let previous = readModel?.head.profile.id
        defer { finishProfileTransition() }
        do {
            profiles = try await store.profiles()
            #if DEBUG
            if DiaryHistoryUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(DiaryHistoryUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if QuickPromptsUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(QuickPromptsUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if UsualMealsUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(UsualMealsUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if PortionsUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(PortionsUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if DayReviewUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(DayReviewUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if ProgressUITestFixture.isEnabled, profiles.isEmpty {
                _ = try await store.importProfile(ProgressUITestFixture.snapshot())
                profiles = try await store.profiles()
            }
            if DiaryLaunch.isCoachHistoryFixture, profiles.isEmpty {
                _ = try await store.importProfile(CoachUITestInference.historySnapshot())
                profiles = try await store.profiles()
            }
            #endif
            if preferences?.bool(forKey: "diarySignedOut") == true { await clearProfileSelection(); return }
            if let profile = profiles.first(where: { $0.id.uuidString == preferences?.string(forKey: "diarySelectedProfile") }) ?? profiles.first {
                try await install(try await profileSelection(profile.id))
            } else if createDefaultProfile {
                // The time-zone fixture starts a Jerusalem diary, automatic, on a phone that is in New York.
                let zone = DiaryLaunch.isTimeZoneUITest ? "Asia/Jerusalem" : deviceTimeZone().identifier
                let created = try await store.createProfile(DiaryProfile(name: String(localized: "My diary"), language: DiaryLaunch.language, timeZoneID: zone))
                if DiaryLaunch.isTimeZoneUITest, let preferences {
                    TimeZoneStateStore(defaults: preferences).save(TimeZoneState(mode: .automatic, knownProfileZone: zone), for: created.head.profile.id)
                }
                try await install(created)
                profiles = try await store.profiles()
            }
        } catch { await recoverProfileSelection(previous); presentUnlessLocked(error) }
    }
    private func install(_ initial: DiaryReadModel) async throws {
        let owner = initial.head.profile.id, token = try await store.selectionOwnership(expectedProfileID: initial.head.profile.id)
        changesTask?.cancel()
        let stream = await store.changes(expectedProfileID: owner)
        let scope = DiaryPhotoScope(identity: token.identity, selectionEpoch: token.selectionEpoch)
        if let photoLoader { await photoLoader.reset(to: scope) }
        else {
            let store = store
            photoLoader = DiaryPhotoLoader(scope: scope, limiter: photoWorkLimiter, reader: { reference, scope in
                try await store.validateSelection(epoch: scope.selectionEpoch, expectedProfileID: scope.identity.profileID)
                guard try await store.diaryHead(expectedProfileID: scope.identity.profileID).timelineGeneration == scope.identity.timelineGeneration else { throw DiaryError.wrongOwner }
                let bytes = try await store.photoContent(reference, expectedProfileID: scope.identity.profileID)
                try await store.validateSelection(epoch: scope.selectionEpoch, expectedProfileID: scope.identity.profileID)
                guard try await store.diaryHead(expectedProfileID: scope.identity.profileID).timelineGeneration == scope.identity.timelineGeneration else { throw DiaryError.wrongOwner }
                return bytes
            })
        }
        let current = try await store.diaryReadModel(expectedProfileID: owner)
        let status = try await store.coachWorkStatus(expectedProfileID: owner)
        try await store.validateSelection(epoch: token.selectionEpoch, expectedProfileID: owner)
        selection = token; exactMeals = [:]; exactDays = [:]; savedMealID = nil; manualCaptureAttempt = nil
        photoRequestGeneration &+= 1; changeGeneration &+= 1
        readModel = current; workStatus = status
        timeZoneNotice = nil; timeZoneMode = preferences.flatMap { TimeZoneStateStore(defaults: $0).state(for: owner)?.mode }
        #if DEBUG
        if CoachCorrectionUITestFixture.isEnabled { try CoachCorrectionUITestFixture.installAudit() }
        #endif
        await selectBackupProfile(owner); rememberSelection()
        changesTask = Task { [weak self] in
            for await changes in stream {
                guard let self, !Task.isCancelled, !self.isChangingProfile, self.selection == token else { return }
                do { try await self.refresh(profileID: owner, changes: changes) }
                catch { if !self.isChangingProfile, self.selection == token { self.present(error) } }
            }
        }
    }
    func refresh(profileID: UUID) async throws { try await refresh(profileID: profileID, changes: nil) }
    private func refresh(profileID: UUID, changes: DiaryChanges?) async throws {
        guard let token = selection, token.identity.profileID == profileID else { return }
        let updated = try await (changes == nil ? actionReadModelLoading(profileID) : subscriberReadModelLoading(profileID))
        guard !isChangingProfile, selection == token else { return }
        guard updated.head.timelineGeneration == token.identity.timelineGeneration,
              updated.head.revision >= (readModel?.head.revision ?? 0) else { return }
        if updated.head.revision == readModel?.head.revision { return }
        let status = try await store.coachWorkStatus(expectedProfileID: profileID)
        if let changes { await photoLoader?.invalidate(changes) }
        else { await photoLoader?.purgeForMemoryPressure() }
        var meals: [UUID: MealReadModel] = [:], days: [UUID: DiaryDayReadModel] = [:]
        for id in exactMeals.keys { do { meals[id] = try await store.meal(id: id, expectedProfileID: profileID) } catch DiaryError.notFound {} }
        for id in exactDays.keys { do { days[id] = try await store.diaryDay(id: id, expectedProfileID: profileID) } catch DiaryError.notFound {} }
        guard !isChangingProfile, selection == token, updated.head.revision >= (readModel?.head.revision ?? 0) else { return }
        photoRequestGeneration &+= 1; changeGeneration &+= 1
        readModel = updated; workStatus = status; exactMeals = meals; exactDays = days
        if let index = profiles.firstIndex(where: { $0.id == profileID }) { profiles[index] = updated.head.profile }
        queueBackup()
    }
    struct MorningRecap: Equatable { var previous: DiaryDaySummary; var target: Double? }
    /// The day before the active one, for the morning check-in on Today and Coach; nil on a diary's first day.
    private(set) var morningRecap: MorningRecap?
    func loadMorningRecap() async {
        guard let day = activeDay, let owner = readModel?.profile.id,
              let page = try? await store.diaryHistory(limit: 2, expectedProfileID: owner) else { morningRecap = nil; return }
        guard let previous = page.days.first(where: { $0.day.id != day.id && $0.day.localDate < day.localDate }) else { morningRecap = nil; return }
        let target = (try? await store.goal(on: previous.day.localDate, expectedProfileID: owner))??.targets.kcal
        if activeDay?.id == day.id { morningRecap = MorningRecap(previous: previous, target: target) }
    }
    /// What was loaded, with its owner and day, so a profile switch or a new day never shows a stale notice.
    private var loadedPipNotice: (profileID: UUID, shown: PipNoticeLog.Shown)?
    private var currentPipNotice: PipNoticeLog.Shown? {
        guard preferences?.object(forKey: PipNoticeStore.enabledKey) as? Bool ?? true, let loaded = loadedPipNotice,
              loaded.profileID == readModel?.head.profile.id, loaded.shown.localDate == activeDay?.localDate else { return nil }
        return loaded.shown
    }
    /// What Pip noticed for the active day, whether or not it is still on screen. Coach is told this one.
    var todaysPipNotice: PipNotice? { currentPipNotice?.notice }
    /// The notice while it should show: until the offer is tapped or the first meal of the day is captured, like the morning card.
    var visiblePipNotice: PipNotice? { currentPipNotice?.offerTapped == false && todaysMeals.isEmpty ? todaysPipNotice : nil }
    /// One scan per waking day and profile; later calls read the small log. A failed read leaves the day unscanned so it is tried again.
    func loadPipNotice(scan: @Sendable (DiaryStore, UUID, String, String) async -> [PipNotice]? = DiaryViewModel.pipNoticeCandidates) async {
        guard let defaults = preferences, defaults.object(forKey: PipNoticeStore.enabledKey) as? Bool ?? true,
              let token = selection, let day = activeDay, let profile = readModel?.head.profile else { return }
        let notices = PipNoticeStore(defaults: defaults), today = day.localDate
        if notices.log(for: profile.id).scanned != today {
            var candidates: [PipNotice]?
            #if DEBUG
            candidates = PipNoticeUITestFixture.notice.map { [$0] }
            #endif
            if candidates == nil { candidates = await scan(store, profile.id, today, profile.timeZoneID) }
            guard let candidates, selection == token, activeDay?.id == day.id, !Task.isCancelled else { return }
            // A second load may have finished while this one read; it finds the day already scanned.
            var log = notices.log(for: profile.id)
            if log.scanned != today {
                log.scanned = today
                if let chosen = PipNotices.choose(candidates, shown: log.shown, today: today) { log.shown.append(.init(localDate: today, notice: chosen)) }
                notices.save(log, for: profile.id)
            }
        }
        loadedPipNotice = notices.log(for: profile.id).shown.last { $0.localDate == today }.map { (profile.id, $0) }
    }
    func markPipOfferTapped() {
        guard var loaded = loadedPipNotice, let defaults = preferences else { return }
        loaded.shown.offerTapped = true; loadedPipNotice = loaded
        let notices = PipNoticeStore(defaults: defaults)
        var log = notices.log(for: loaded.profileID)
        guard let index = log.shown.lastIndex(where: { $0.localDate == loaded.shown.localDate }) else { return }
        log.shown[index].offerTapped = true; notices.save(log, for: loaded.profileID)
    }
    /// Last week's letter with its owner, day and diary revision, so a profile switch, a new day or an edit never shows a stale one.
    private var loadedLetter: (profileID: UUID, today: String, generation: UInt64, letter: WeeklyLetter?, mark: WeeklyLetterMark?)?
    /// Pip's letter about the last full week; nil without enough of a week, or with Pip's observations off.
    var weeklyLetter: WeeklyLetter? {
        guard preferences?.object(forKey: PipNoticeStore.enabledKey) as? Bool ?? true, let loaded = loadedLetter,
              loaded.profileID == readModel?.head.profile.id, loaded.today == activeDay?.localDate else { return nil }
        return loaded.letter
    }
    var weeklyLetterUnread: Bool { weeklyLetter != nil && loadedLetter?.mark?.opened == false }
    /// The morning card carries the letter on the first day it is on screen in a new week, until the letter is opened.
    var weeklyLetterInMorning: Bool { weeklyLetterUnread && loadedLetter?.mark?.morningDay == activeDay?.localDate }
    /// Two bounded reads per profile, day and diary change. `morning` says the full morning card is on screen. A failed read keeps what was loaded.
    func loadWeeklyLetter(morning: Bool = false) async {
        guard let defaults = preferences, let token = selection, let day = activeDay, let profile = readModel?.head.profile else { return }
        let today = day.localDate, generation = changeGeneration, week = WeeklyLetter.week(before: today)
        var letter = loadedLetter?.letter
        if loadedLetter.map({ $0.profileID != profile.id || $0.today != today || $0.generation != generation }) ?? true {
            letter = nil
            #if DEBUG
            letter = WeeklyLetterUITestFixture.letter(week: week)
            #endif
            if letter == nil {
                do { letter = try await Self.composeWeeklyLetter(store: store, profileID: profile.id, week: week) } catch { return }
            }
            guard selection == token, activeDay?.id == day.id, !Task.isCancelled else { return }
        }
        let marks = WeeklyLetterStore(defaults: defaults)
        var mark = letter.map { marks.mark(for: profile.id, week: $0.end) }
        // With Pip's observations off nothing was shown, so the morning is not used up.
        if morning, mark?.morningDay == nil, mark?.opened == false, defaults.object(forKey: PipNoticeStore.enabledKey) as? Bool ?? true {
            mark?.morningDay = today; mark.map { marks.save($0, for: profile.id) }
        }
        loadedLetter = (profile.id, today, generation, letter, mark)
    }
    func markWeeklyLetterOpened() {
        guard var loaded = loadedLetter, loaded.mark?.opened == false, let defaults = preferences else { return }
        loaded.mark?.opened = true; loadedLetter = loaded
        loaded.mark.map { WeeklyLetterStore(defaults: defaults).save($0, for: loaded.profileID) }
    }
    /// The week and the week before in one 30-day report, plus the week's meals.
    /// shortcut: `recentMeals` returns the newest 60, so a week with more undercounts the favourite food; count in SQL if that ever shows.
    nonisolated static func composeWeeklyLetter(store: DiaryStore, profileID: UUID, week: [String]) async throws -> WeeklyLetter? {
        guard let start = week.first, let end = week.last else { return nil }
        let progress = try await store.progressForDisplay(endingOn: end, days: 30, expectedProfileID: profileID)
        let meals = try await store.recentMeals(from: start, to: end, expectedProfileID: profileID)
        return WeeklyLetter.compose(week: week, reports: progress.dailyReports ?? [], weightChangeKg: progress.weight.changeFromSevenDaysAgoKg, meals: meals)
    }
    /// Candidates for `today` from four bounded reads; nil when a read fails.
    nonisolated static func pipNoticeCandidates(store: DiaryStore, profileID: UUID, today: String, zone: String) async -> [PipNotice]? {
        let week = ProgressAnalytics.window(endingOn: today, days: 7, offset: 1, zone: zone)
        guard let from = week.first, let yesterday = week.last, let logged = try? await store.loggedDayCount(expectedProfileID: profileID) else { return nil }
        guard logged >= 14 else { return [] }
        guard let progress = try? await store.progressForDisplay(endingOn: yesterday, days: 30, expectedProfileID: profileID),
              let meals = try? await store.recentMeals(from: from, to: yesterday, expectedProfileID: profileID),
              let halfLogged = try? await store.halfLoggedDayCount(expectedProfileID: profileID) else { return nil }
        // The region of the phone, not the app language, decides which days are the weekend.
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: zone) ?? .current; calendar.locale = .current
        return PipNotices.candidates(PipNoticeInput(today: today, reports: progress.dailyReports ?? [], meals: meals, loggedDays: logged, calendar: calendar, halfLogged: halfLogged))
    }
    /// The person's usual meal times for the widgets' Pip, kept with the day they were read for so another profile's never publish.
    private var usualTimes: (dayID: UUID, minutes: [Int])?
    var usualMealMinutes: [Int]? { usualTimes.flatMap { $0.dayID == activeDay?.id && !$0.minutes.isEmpty ? $0.minutes : nil } }
    /// One bounded read per active day: the seven days ending yesterday, as Pip's notices read them.
    func loadUsualMealTimes() async {
        guard let token = selection, let day = activeDay, let profile = readModel?.head.profile else { return }
        let week = ProgressAnalytics.window(endingOn: day.localDate, days: 7, offset: 1, zone: profile.timeZoneID)
        guard let from = week.first, let to = week.last,
              let meals = try? await store.recentMeals(from: from, to: to, expectedProfileID: profile.id), selection == token else { return }
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: profile.timeZoneID) ?? .current
        usualTimes = (day.id, WidgetSnapshot.usualMealMinutes(meals, calendar: calendar))
    }
    /// The three weeks before today and the usual meals in them, with their owner and day, so a profile switch or a new day never offers a stale one.
    private var loadedMeals: (profileID: UUID, today: String, recent: [RecentMeal], usual: [UsualMeal])?
    private var currentMeals: (profileID: UUID, today: String, recent: [RecentMeal], usual: [UsualMeal])? {
        loadedMeals.flatMap { $0.profileID == readModel?.head.profile.id && $0.today == today ? $0 : nil }
    }
    /// Before the morning starts a day, the calendar still says which day it is.
    private var today: String? { readModel.map { $0.activeDay?.localDate ?? ProgressAnalytics.dateLabel(.now, zone: $0.profile.timeZoneID) } }
    /// Saved meals before today, newest first.
    var recentMeals: [RecentMeal] { currentMeals?.recent ?? [] }
    var usualMeals: [UsualMeal] { currentMeals?.usual ?? [] }
    /// One bounded read per diary change. A failed read only costs the offers.
    func loadRecentMeals() async {
        guard let token = selection, let today, let profile = readModel?.head.profile else { return }
        let days = ProgressAnalytics.window(endingOn: today, days: UsualMeals.days, offset: 1, zone: profile.timeZoneID)
        guard let from = days.first, let to = days.last,
              let recent = try? await store.recentMeals(from: from, to: to, limit: 150, expectedProfileID: profile.id) else { return }
        let calendar = diaryCalendar(profile.timeZoneID)
        // The offer shows and logs the calories the person taught Pip since, as Coach would.
        let remembered = profile.rememberedFoods ?? []
        let usual = await Task.detached {
            UsualMeals.find(recent.map { var entry = $0; entry.meal.items = RememberedFood.apply(remembered, to: entry.meal.items); return entry }, calendar: calendar)
        }.value
        guard selection == token, !Task.isCancelled else { return }
        loadedMeals = (profile.id, today, recent, usual)
    }
    /// The usual meal for this time of day, until something is eaten for it.
    func usualMeal(at now: Date = UsualMeals.now) -> UsualMeal? {
        guard !sampleMode, let zone = readModel?.profile.timeZoneID else { return nil }
        let calendar = diaryCalendar(zone)
        return UsualMeals.offer(usualMeals, minute: UsualMeals.minute(of: now, calendar), todaysMeals: todaysMeals, calendar: calendar)
    }
    var rememberedFoods: [RememberedFood] { readModel?.profile.rememberedFoods ?? [] }
    /// Keeps the person's value for a food, in place of `old` when it is being changed.
    func remember(_ food: RememberedFood, replacing old: RememberedFood? = nil) async -> Bool {
        guard let owner = selection?.identity.profileID else { return false }
        return await change { try await store.changeRememberedFoods(expectedProfileID: owner) { profile in
            if let old { profile.forget { $0.id == old.id } }
            profile.remember(food)
        } }
    }
    func forget(_ food: RememberedFood) async -> Bool {
        guard let owner = selection?.identity.profileID else { return false }
        return await change { try await store.changeRememberedFoods(expectedProfileID: owner) { $0.forget { $0.id == food.id } } }
    }
    /// One offer on one day. By date: a day row may not exist yet in the morning.
    func hiddenKey(_ usual: UsualMeal) -> String { "\(readModel?.profile.id.uuidString ?? "")/\(today ?? "")/\(usual.minute)" }
    private func diaryCalendar(_ zone: String) -> Calendar {
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: zone) ?? .current; return calendar
    }
    /// Logs the usual meal on this phone alone. The receipt's key undoes it.
    func logUsualMeal(_ usual: UsualMeal, at now: Date = UsualMeals.now) async -> CoachReceipt? {
        // Asked again here, so a second tap, on Today or in Coach, finds nothing left to log.
        guard !isSaving, !isChangingProfile, let token = selection, usualMeal(at: now) == usual else { return nil }
        isSaving = true; defer { isSaving = false }
        do {
            let receipt = try await store.logMealAgain(usual.meal, text: usual.title, at: now, expectedSelection: token)
            guard selection == token, !isChangingProfile else { return nil }
            captureReceipt = receipt.turnID
            companionCaptureEvent = CompanionEvent(profileID: token.identity.profileID, operationID: receipt.turnID, kind: .saved, committedAt: Date())
            do { try await refresh(profileID: token.identity.profileID) }
            catch {
                // Without today's meals the offer would come back for a meal that is already saved.
                loadedMeals = nil
                errorMessage = String(localized: "Saved on this iPhone. Reload the diary to refresh totals.")
            }
            return receipt
        } catch { if selection == token { present(error) }; return nil }
    }
    /// Follows the phone's time zone at an activity point; a failed write leaves the state alone so the next sync retries.
    func syncTimeZone(now: Date = Date()) async {
        guard !isChangingProfile, let defaults = preferences, let profile = readModel?.head.profile else { return }
        let states = TimeZoneStateStore(defaults: defaults), stored = states.state(for: profile.id), device = deviceTimeZone().identifier
        deviceZoneID = device
        let decision = TimeZoneSync.decide(state: stored, profileZone: profile.timeZoneID, deviceZone: device, now: now)
        if let zone = decision.newProfileZone, !(await writeProfileZone(zone, profile)) { return }
        if decision.state != stored { states.save(decision.state, for: profile.id) }
        // A profile switch during the write must not receive this profile's mode or notice.
        guard readModel?.profile.id == profile.id else { return }
        timeZoneMode = decision.state.mode
        // A switch made without the UI (Shortcut, Siri) shows once on the next open while it is still the same day.
        let zone = decision.state.knownProfileZone
        if let last = decision.state.lastSwitch, !last.announced, wakingDateLabel(last.at, zone: zone) == wakingDateLabel(now, zone: zone) { timeZoneNotice = last }
    }
    func markTimeZoneNoticeShown() {
        guard let defaults = preferences, let id = readModel?.profile.id else { return }
        timeZoneNotice = nil
        let states = TimeZoneStateStore(defaults: defaults)
        guard var state = states.state(for: id), state.lastSwitch?.announced == false else { return }
        state.lastSwitch?.announced = true; states.save(state, for: id)
    }
    func keepPreviousTimeZone() async {
        guard let defaults = preferences, let profile = readModel?.head.profile,
              var state = TimeZoneStateStore(defaults: defaults).state(for: profile.id), let from = state.lastSwitch?.from,
              await writeProfileZone(from, profile) else { return }
        state.mode = .pinned(zone: from, untilDeviceZone: from); state.knownProfileZone = from; state.lastSwitch?.announced = true
        TimeZoneStateStore(defaults: defaults).save(state, for: profile.id)
        guard readModel?.profile.id == profile.id else { return }
        timeZoneMode = state.mode; timeZoneNotice = nil
    }
    func useDeviceTimeZone() async { await setTimeZoneMode(automatic: true, zone: nil) }
    func setTimeZoneMode(automatic: Bool, zone: String?) async {
        guard let defaults = preferences, let profile = readModel?.head.profile else { return }
        let states = TimeZoneStateStore(defaults: defaults)
        var state = states.state(for: profile.id) ?? TimeZoneState(mode: .automatic, knownProfileZone: profile.timeZoneID)
        if automatic { state.mode = .automatic }
        else {
            let pinned = zone ?? profile.timeZoneID
            if pinned != profile.timeZoneID, !(await writeProfileZone(pinned, profile)) { return }
            state.mode = .pinned(zone: pinned, untilDeviceZone: nil); state.knownProfileZone = pinned
        }
        states.save(state, for: profile.id)
        guard readModel?.profile.id == profile.id else { return }
        timeZoneMode = state.mode
        if automatic { await syncTimeZone() }
    }
    private func writeProfileZone(_ zone: String, _ profile: DiaryProfile) async -> Bool {
        var updated = profile; updated.timeZoneID = zone
        do { try await store.updateProfile(updated, expectedProfile: profile, expectedProfileID: profile.id) } catch { return false }
        try? await refresh(profileID: profile.id); return true
    }
    /// Starts the new waking day once the cutoff has passed, so logging never has to ask which day.
    func rollOverDay(at: Date = Date()) async {
        guard !isChangingProfile, let token = selection, activeDay != nil,
              (try? await store.dayAssignment(at: at, expectedSelection: token, expectedProfileID: token.identity.profileID)) == .newDay else { return }
        await change { _ = try await store.startDay(at: at, expectedSelection: token, expectedProfileID: token.identity.profileID) }
    }
    /// The morning weigh-in records on the day that is already open; Pip nods once it is saved.
    func saveMorningWeight(kg: Double) async -> Bool {
        guard let token = selection else { return false }
        let saved = await change { _ = try await store.recordWeight(value: (kg * 10).rounded() / 10, startNewDay: false, expectedProfileID: token.identity.profileID) }
        if saved { companionHabitEvent = CompanionEvent(profileID: token.identity.profileID, operationID: UUID(), kind: .saved, committedAt: Date()) }
        return saved
    }
    @discardableResult func change(_ operation: () async throws -> Void) async -> Bool {
        guard !isChangingProfile, let token = selection else { return false }
        do {
            try await operation(); try await refresh(profileID: token.identity.profileID)
            return !Task.isCancelled && selection == token
        } catch { if selection == token { present(error) }; return false }
    }
    @discardableResult func acceptReview(mealID: UUID, submissionID: UUID, expectedProfileID: UUID, currentTime: () -> Date = Date.init) async -> Bool {
        guard selection?.identity.profileID == expectedProfileID else { return false }
        let prior = try? await store.meal(id: mealID, expectedProfileID: expectedProfileID)
        let fresh = prior?.submissions.contains { $0.id == submissionID && $0.state == .awaitingReview } == true
        let result = await change { try await store.acceptReview(mealID: mealID, submissionID: submissionID, expectedProfileID: expectedProfileID) }
        if result, fresh, companionReviewSubmissions[expectedProfileID, default: []].insert(submissionID).inserted {
            companionReviewEvent = CompanionEvent(profileID: expectedProfileID, operationID: submissionID, kind: .reviewed, committedAt: currentTime())
        }
        return result
    }
    func capture(_ draft: MealDraft, dayID: UUID, at: Date = Date(), dateOnly: Bool = false, photoPreparation: PhotoPreparation? = nil, expectedSelection: DiarySelectionOwnership? = nil) async -> Bool {
        if case .saved = await capture(draft, destination: .day(dayID, dateOnly: dateOnly), at: at,
                                      photoPreparation: photoPreparation, expectedSelection: expectedSelection) { return true }
        return false
    }
    func capture(_ draft: MealDraft, destination: DiaryCaptureDestination, at: Date = Date(), photoRole: PhotoRole = .unspecified,
                 photoPreparation: PhotoPreparation? = nil, expectedSelection: DiarySelectionOwnership? = nil) async -> DiaryCaptureResult {
        guard draft.isValid, photoPreparation?.canCapture != false, !isSaving, !isChangingProfile, let token = selection,
              expectedSelection == nil || expectedSelection == token, captureTask == nil else { return .failed }
        isSaving = true
        let endProtection = beginCaptureProtection()
        let task = Task {
            defer { endProtection(); isSaving = false }
            return await performCapture(draft, destination: destination, at: at, photoRole: photoRole, token: token)
        }
        captureTask = task
        defer { captureTask = nil }
        return await task.value
    }
    var hasCaptureInFlight: Bool { captureTask != nil }
    func waitForCapture() async { _ = await captureTask?.value }
    private func performCapture(_ draft: MealDraft, destination: DiaryCaptureDestination, at: Date, photoRole: PhotoRole,
                                token: DiarySelectionOwnership) async -> DiaryCaptureResult {
        var committedID: UUID?
        do {
            var attempt: CaptureAttempt
            if let prior = manualCaptureAttempt, prior.selection == token, prior.draft.submissionID == draft.submissionID {
                guard prior.draft == draft, prior.destination == destination, prior.photoRole == photoRole else { throw DiaryError.staleRevision }
                attempt = prior
            } else {
                let prior = try await store.capturedMeal(submissionID: draft.submissionID, expectedSelection: token, expectedProfileID: token.identity.profileID)
                guard selection == token, !isChangingProfile else { return .failed }
                let references = prior?.submissions.first { $0.id == draft.submissionID }?.photoIDs.compactMap { id in prior?.photos.first { $0.photoID == id } } ?? []
                let photos = draft.photos.enumerated().map { index, data in
                    if references.indices.contains(index) {
                        let reference = references[index]
                        return MealPhoto(id: reference.photoID, data: data, createdAt: reference.createdAt, role: reference.role)
                    }
                    return MealPhoto(data: data, role: photoRole)
                }
                attempt = CaptureAttempt(selection: token, draft: draft, destination: destination, photoRole: photoRole,
                                         at: at, photos: photos, isNew: prior == nil, resolvedDestination: nil)
                // A committed automatic capture must not create another day during reconciliation.
                if let prior, destination == .automatic || destination == .newDay {
                    attempt.resolvedDestination = .day(prior.dayID, dateOnly: false)
                }
                manualCaptureAttempt = attempt
            }
            if attempt.resolvedDestination == nil {
                switch destination {
                case .automatic:
                    switch try await captureDayAssignment(attempt.at, token) {
                    case .existing(let id): attempt.resolvedDestination = .day(id, dateOnly: false)
                    case .newDay:
                        let day = try await store.startDay(at: attempt.at, expectedSelection: token, expectedProfileID: token.identity.profileID)
                        attempt.resolvedDestination = .day(day.id, dateOnly: false)
                    }
                case .newDay:
                    let day = try await store.startDay(at: attempt.at, expectedSelection: token, expectedProfileID: token.identity.profileID)
                    attempt.resolvedDestination = .day(day.id, dateOnly: false)
                case .day, .meal: attempt.resolvedDestination = destination
                }
                manualCaptureAttempt = attempt
            }
            let saved: MealReadModel
            switch attempt.resolvedDestination {
            case .meal(let id):
                saved = try await store.correctMealProjection(mealID: id, text: draft.text, photos: attempt.photos, reviewFirst: draft.reviewFirst,
                    submissionID: draft.submissionID, forCoach: !sampleMode, at: attempt.at, expectedSelection: token, expectedProfileID: token.identity.profileID)
            case .day(let id, let dateOnly):
                saved = try await store.captureProjection(text: draft.text, photos: attempt.photos, reviewFirst: draft.reviewFirst,
                    dayID: id, at: attempt.at, dateOnly: dateOnly, submissionID: draft.submissionID, forCoach: !sampleMode,
                    expectedSelection: token, expectedProfileID: token.identity.profileID)
            default: throw DiaryError.invalidData
            }
            committedID = saved.id
            try await store.validateSelectionOwnership(token)
            guard selection == token, !isChangingProfile else { return .failed }
            savedMealID = saved.id
            if attempt.isNew, companionCaptureEvent?.profileID != token.identity.profileID || companionCaptureEvent?.operationID != draft.submissionID {
                captureReceipt = draft.submissionID
                companionCaptureEvent = CompanionEvent(profileID: token.identity.profileID, operationID: draft.submissionID, kind: .saved, committedAt: Date())
            }
            resumeWorker()
            var refreshNeeded = false
            do { try await refresh(profileID: token.identity.profileID) }
            catch { refreshNeeded = true }
            try await store.validateSelectionOwnership(token)
            guard selection == token, !isChangingProfile else { return .failed }
            await loadSavedMealIfNeeded(saved.id)
            // Concurrent diary changes can invalidate every detail read; one direct read still owns this receipt.
            var latest: MealReadModel?
            if meal(saved.id) == nil { latest = try? await mealDetailLoading(saved.id, token.identity.profileID) }
            try await store.validateSelectionOwnership(token)
            guard selection == token, !isChangingProfile else { return .failed }
            if let latest, meal(saved.id) == nil {
                if exactMeals.count >= 30 { exactMeals = [:] }
                exactMeals[saved.id] = latest
            }
            if meal(saved.id) == nil { refreshNeeded = true }
            if attempt.isNew, !refreshNeeded { noteFirstMealOfDay(saved, profileID: token.identity.profileID, operationID: draft.submissionID) }
            errorMessage = refreshNeeded ? String(localized: "Saved on this iPhone. Reload the diary to refresh totals.") : nil
            return .saved(saved.id)
        } catch {
            guard selection == token, !isChangingProfile else { return .failed }
            do { try await store.validateSelectionOwnership(token) }
            catch DiaryError.wrongOwner, DiaryError.noProfile { return .failed }
            catch { /* Storage failure does not prove that the selected owner changed. */ }
            if let committedID {
                errorMessage = String(localized: "Saved on this iPhone. Reload the diary to refresh totals.")
                return .saved(committedID)
            }
            present(error)
            return .failed
        }
    }
    /// Decided after the durable write, from refreshed state: a new meal that is the active day's only one.
    private func noteFirstMealOfDay(_ meal: MealReadModel, profileID: UUID, operationID: UUID) {
        guard meal.submissions.count == 1, readModel?.activeDay?.id == meal.dayID, readModel?.meals.map(\.id) == [meal.id],
              companionHabitEvent?.profileID != profileID || companionHabitEvent?.operationID != operationID else { return }
        companionHabitEvent = CompanionEvent(profileID: profileID, operationID: operationID, kind: .firstMealToday, committedAt: Date())
    }
    private func loadSavedMealIfNeeded(_ id: UUID) async {
        // One bounded retry when a newer projection invalidates an in-flight detail read.
        for _ in 0..<2 where meal(id) == nil && !Task.isCancelled {
            let generation = changeGeneration
            await loadMeal(id)
            if generation == changeGeneration { break }
        }
    }
    func saveManualNutrition(_ payload: ManualNutritionPayload,
                             expectedSelection: DiarySelectionOwnership) async -> ManualNutritionSaveResult? {
        guard !isSaving, !isChangingProfile, selection == expectedSelection,
              payload.profileID == expectedSelection.identity.profileID else { return nil }
        isSaving = true; defer { isSaving = false }
        manualDayChanged = false
        let generation = changeGeneration
        do {
            let result = try await manualNutritionSaving(payload, expectedSelection)
            try await store.validateSelectionOwnership(expectedSelection)
            guard !Task.isCancelled, selection == expectedSelection, !isChangingProfile else { return nil }
            var refreshNeeded = false
            do { try await refresh(profileID: payload.profileID) }
            catch { refreshNeeded = true }
            try await store.validateSelectionOwnership(expectedSelection)
            guard !Task.isCancelled, selection == expectedSelection, !isChangingProfile else { return nil }
            if changeGeneration == generation {
                if exactMeals.count >= 30 { exactMeals = [:] }
                exactMeals[result.meal.id] = result.meal
            } else { await loadSavedMealIfNeeded(result.meal.id) }
            try await store.validateSelectionOwnership(expectedSelection)
            guard !Task.isCancelled, selection == expectedSelection, !isChangingProfile else { return nil }
            if meal(result.meal.id) == nil { refreshNeeded = true }
            savedMealID = result.meal.id
            errorMessage = refreshNeeded ? String(localized: "Saved on this iPhone. Reload the diary to refresh totals.") : nil
            if !result.replayed, companionCaptureEvent?.operationID != result.submissionID {
                captureReceipt = result.submissionID
                companionCaptureEvent = CompanionEvent(profileID: payload.profileID, operationID: result.submissionID, kind: .saved, committedAt: Date())
            }
            if !result.replayed, !refreshNeeded { noteFirstMealOfDay(result.meal, profileID: payload.profileID, operationID: result.submissionID) }
            return result
        } catch {
            guard selection == expectedSelection, !isChangingProfile else { return nil }
            do { try await store.validateSelectionOwnership(expectedSelection) }
            catch DiaryError.wrongOwner, DiaryError.noProfile { return nil }
            catch { /* Storage failure does not prove that the selected owner changed. */ }
            if error as? DiaryError == .ambiguousDay { manualDayChanged = true } else { present(error) }
            return nil
        }
    }
    func switchProfile(_ id: UUID) async {
        guard beginProfileTransition() else { return }; let previous = readModel?.head.profile.id
        defer { finishProfileTransition() }
        do { try await install(try await profileSelection(id)) } catch { await recoverProfileSelection(previous); present(error) }
    }
    func createProfile(name: String) async {
        guard beginProfileTransition() else { return }; let previous = readModel?.head.profile.id
        defer { finishProfileTransition() }
        do { try await install(try await store.createProfile(DiaryProfile(name: name, timeZoneID: deviceTimeZone().identifier))); profiles = try await store.profiles() }
        catch { await recoverProfileSelection(previous); present(error) }
    }
    /// Only a readable, empty diary folder starts "My diary"; a failed read (locked phone, upgrade error) retries instead.
    @discardableResult func createFirstProfile() async -> Bool {
        do { profiles = try await store.profiles() } catch { presentUnlessLocked(error); return false }
        guard profiles.isEmpty else { await load(createDefaultProfile: false); return false }
        await createProfile(name: String(localized: "My diary")); return readModel != nil
    }
    func signOut() async { guard beginProfileTransition() else { return }; defer { finishProfileTransition() }; await clearProfileSelection() }
    func deleteProfile(_ owner: UUID) async {
        guard beginProfileTransition() else { return }; defer { finishProfileTransition() }
        let selected = readModel?.head.profile.id == owner
        do {
            try await backup?.removeProfile(owner); try await store.deleteProfile(owner); preferences.map { CompanionLastActive(defaults: $0).forget(owner); TimeZoneStateStore(defaults: $0).forget(owner) }
            if selected { await clearProfileSelection() }
            profiles = try await store.profiles()
        } catch { present(error) }
        // The transition stopped the open diary's change stream and backup, so reattach them when it stays open.
        if let current = readModel {
            do { try await install(current) } catch { await recoverProfileSelection(current.head.profile.id); present(error) }
        }
    }
    private func beginProfileTransition() -> Bool {
        guard !isChangingProfile, !isSaving else { return false }; isChangingProfile = true; photoRequestGeneration &+= 1
        changesTask?.cancel(); cancelSampleWorker(); backupTask?.cancel(); backupRequested = nil; return true
    }
    private func finishProfileTransition() { isChangingProfile = false; queueBackup(); resumeWorker(); Task { await syncTimeZone() } }
    private func clearProfileSelection(rememberSignOut: Bool = true) async {
        await backup?.selectProfile(nil); await store.signOut()
        if let photoLoader { await photoLoader.purgeForMemoryPressure() }
        selection = nil; timeZoneNotice = nil; timeZoneMode = nil; manualCaptureAttempt = nil; readModel = nil; exactMeals = [:]; exactDays = [:]; workStatus = CoachWorkStatus()
        photoRequestGeneration &+= 1; changeGeneration &+= 1
        backupGeneration = nil; backupStatus = FolderBackupStatus(); backupScheduledRevision = nil
        if rememberSignOut { preferences?.set(true, forKey: "diarySignedOut"); preferences?.removeObject(forKey: "diarySelectedProfile") }
    }
    private func recoverProfileSelection(_ previous: UUID?) async {
        if let previous { do { try await install(try await profileSelection(previous)); return } catch {} }
        // A failed read (locked phone, Snap It launch) is not a sign-out; the next read reopens the same diary.
        await clearProfileSelection(rememberSignOut: false)
    }
    private func rememberSelection() { if let id = readModel?.head.profile.id { preferences?.set(id.uuidString, forKey: "diarySelectedProfile"); preferences?.set(false, forKey: "diarySignedOut") } }
    func loadProfiles() async { guard !isChangingProfile else { return }; do { profiles = try await store.profiles() } catch { present(error) } }
    private func selectBackupProfile(_ profileID: UUID?) async {
        backupGeneration = nil; backupScheduledRevision = nil; backupRequested = nil
        await backup?.selectProfile(profileID)
        if let owner = profileID, let backup {
            do { backupGeneration = try await backup.generation(profileID: owner) } catch { backupStatus = FolderBackupStatus(pendingError: String(localized: "Backup pending")); return }
            backupStatus = await backup.status(profileID: owner)
        } else { backupStatus = FolderBackupStatus() }
    }
    func queueBackup() {
        guard !isChangingProfile, let token = selection, let head = readModel?.head, backupStatus.configured,
              let generation = backupGeneration, backup != nil, backupScheduledRevision != head.revision else { return }
        backupRequested = (token, head.revision, generation); backupScheduledRevision = head.revision
        guard backupTask == nil || backupTask?.isCancelled == true else { return }
        let id = UUID(); backupTaskID = id
        backupTask = Task {
            defer { if backupTaskID == id { backupTask = nil; backupTaskID = nil } }
            while let pending = backupRequested, !Task.isCancelled {
                backupRequested = nil
                guard selection == pending.0, let backup else { return }
                let owner = pending.0.identity.profileID
                let status = await backup.status(profileID: owner)
                guard selection == pending.0, status.configured else { return }
                do {
                    let request = try await store.exportRequest(expectedProfileID: owner, backupGeneration: pending.2)
                    guard selection == pending.0, !Task.isCancelled else { return }
                    try await backup.save(request, coordinator: exportCoordinator)
                } catch {
                    guard selection == pending.0, !Task.isCancelled else { return }
                    backupStatus = await backup.status(profileID: owner)
                    if backupStatus.pendingError == nil { backupStatus.pendingError = String(localized: "Backup pending") }
                    // The failed revision may be retried later; a newer one queued meanwhile still runs now.
                    backupScheduledRevision = backupRequested?.1
                    continue
                }
                if selection == pending.0 { backupStatus = await backup.status(profileID: owner) }
            }
        }
    }
    func retryBackup() {
        backupScheduledRevision = nil
        queueBackup()
    }
    func waitForBackup() async { await backupTask?.value }
    func selectBackupFolder(_ url: URL) async {
        guard !isChangingProfile, let backup, let token = selection else { return }
        do {
            try await backup.selectFolder(url, profileID: token.identity.profileID)
            guard selection == token else { return }
            backupGeneration = try await backup.generation(profileID: token.identity.profileID)
            backupStatus = await backup.status(profileID: token.identity.profileID); backupScheduledRevision = nil; queueBackup()
        } catch { errorMessage = String(localized: "Could not choose this backup folder. Your local diary is preserved.") }
    }
    func importArchive(_ archive: DiarySnapshot) async -> Bool {
        guard beginProfileTransition() else { return false }; let previous = readModel?.head.profile.id
        defer { finishProfileTransition() }
        do {
            if profiles.contains(where: { $0.id == archive.profile.id }) {
                guard previous == archive.profile.id else { throw DiaryError.wrongOwner }
                try await store.restore(archive, expectedProfileID: archive.profile.id)
                try await install(try await store.diaryReadModel(expectedProfileID: archive.profile.id))
            } else {
                try await install(try await store.importProfile(archive)); profiles = try await store.profiles()
                // A profile deleted earlier on this iPhone retired its backup settings; restoring it starts them fresh.
                if let backup, backupGeneration == nil {
                    backupGeneration = try await backup.authorizeRestoredProfile(archive.profile.id)
                    backupStatus = await backup.status(profileID: archive.profile.id)
                }
            }
            restoreGeneration += 1; return true
        } catch { await recoverProfileSelection(previous); present(error); return false }
    }
    private func cancelSampleWorker() { worker?.cancel(); worker = nil; workerID = nil; workerRerun = false }
    func enterBackground() { sampleProcessingAllowed = false; cancelSampleWorker() }
    func waitForWorker() async { await worker?.value }
    func resumeWorker(allowProcessing: Bool = false) {
        if allowProcessing { sampleProcessingAllowed = true }
        guard sampleMode else { resumeCoach?(); return }
        guard sampleProcessingAllowed, !isChangingProfile, let token = selection else { return }
        // A capture committed while the worker runs may miss its queue read, so the worker goes around once more.
        guard worker == nil else { workerRerun = true; return }
        let id = UUID(); workerID = id
        worker = Task {
            defer { if workerID == id { worker = nil; workerID = nil } }
            do {
                repeat {
                    workerRerun = false
                    try Task.checkCancellation(); try await store.processPending(expectedProfileID: token.identity.profileID); try Task.checkCancellation(); try await refresh(profileID: token.identity.profileID)
                } while workerRerun
            } catch is CancellationError {} catch { if selection == token { present(error) } }
        }
    }
    /// A locked phone keeps the diary closed until unlock, when setup retries; a real failure shows then.
    private func presentUnlessLocked(_ error: Error) { if protectedDataAvailable() { present(error) } }
    private func present(_ error: Error) { errorMessage = (error as? LocalizedError)?.errorDescription ?? String(localized: "Could not save on this iPhone. Your input is still here.") }
}

enum DiaryLaunch {
    static func shouldLaunchDiary(arguments: [String], environment: [String: String]) -> Bool {
        guard environment["XCTestConfigurationFilePath"] != nil else { return true }
        guard let index = arguments.firstIndex(of: "--diary-ui-test"), arguments.indices.contains(index + 1) else { return false }
        return UUID(uuidString: arguments[index + 1]) != nil
    }
    static var shouldLaunchDiary: Bool {
        shouldLaunchDiary(arguments: ProcessInfo.processInfo.arguments, environment: ProcessInfo.processInfo.environment)
    }
    /// UI-test and sample launch switches exist only in Debug builds, so Release has no hidden modes.
    static var testID: UUID? {
        #if DEBUG
        let args = ProcessInfo.processInfo.arguments
        guard let index = args.firstIndex(of: "--diary-ui-test"), args.indices.contains(index + 1) else { return nil }
        return UUID(uuidString: args[index + 1])
        #else
        return nil
        #endif
    }
    static var isUITest: Bool { testID != nil }
    static var isTimeZoneUITest: Bool { isUITest && ProcessInfo.processInfo.arguments.contains("--time-zone-ui-test") }
    /// UI tests run at any wall-clock time, so fixtures keep their day unless a test asks for the rollover.
    static var rollsOverDays: Bool { !isUITest || ProcessInfo.processInfo.arguments.contains("--rollover-ui-test") }
    #if DEBUG
    static var isCoachHistoryFixture: Bool { isCoachUITest && ProcessInfo.processInfo.arguments.contains("--coach-history-fixture") }
    #endif
    static var isCoachUITest: Bool { isUITest && ProcessInfo.processInfo.arguments.contains("--coach-ui-test") }
        #if DEBUG
    static var planAccessFixture: ProofState? {
        guard isUITest else { return nil }
        let args = ProcessInfo.processInfo.arguments
        if args.contains("--plan-not-eligible-fixture") { return .planNotEligible }
        if args.contains("--plan-permission-missing-fixture") { return .planPermissionMissing }
        return nil
    }
    #endif
    static var isModelMenuFixture: Bool {
        #if DEBUG
        isUITest && ProcessInfo.processInfo.arguments.contains("--model-menu-fixture")
        #else
        false
        #endif
    }
    static var isCoachInferenceFixture: Bool { isCoachUITest && ProcessInfo.processInfo.arguments.contains("--coach-inference-fixture") }
    static var isSampleMode: Bool {
        #if DEBUG
        (isUITest && !isCoachUITest) || ProcessInfo.processInfo.arguments.contains("--sample-mode")
        #else
        false
        #endif
    }
    static var defaults: UserDefaults {
        if let id = testID, let defaults = UserDefaults(suiteName: "MivuUITest-" + id.uuidString) { return defaults }
        return .standard
    }
    static var language: String { "en" }
    static var directory: URL {
        if let id = testID { return URL.temporaryDirectory.appending(path: "MivuUITest-" + id.uuidString, directoryHint: .isDirectory) }
        return URL.documentsDirectory.appending(path: "Diary", directoryHint: .isDirectory)
    }
}

struct DiaryPreferencesDraft {
    var timezone = TimeZone.current.identifier
    var preferences = ""
    var dietTags: [String] = []
    private var savedDietTags: [String] = []
    private var profileID: UUID?
    private var synchronizedRestoreGeneration: Int?
    private var savedTimezone = TimeZone.current.identifier
    private var savedPreferences = ""
    private(set) var timezoneConflict = false
    private(set) var preferencesConflict = false
    private(set) var dietConflict = false
    var hasConflict: Bool { timezoneConflict || preferencesConflict || dietConflict }
    var isDirty: Bool { timezone != savedTimezone || preferences != savedPreferences || dietTags != savedDietTags }

    mutating func synchronize(_ profile: DiaryProfile?, restoreGeneration: Int) {
        if profileID != profile?.id || synchronizedRestoreGeneration != restoreGeneration {
            profileID = profile?.id; synchronizedRestoreGeneration = restoreGeneration
            useSaved(profile)
            return
        }
        let currentTimezone = profile?.timeZoneID ?? TimeZone.current.identifier
        let currentPreferences = profile?.preferences ?? ""
        if currentTimezone != savedTimezone {
            if timezone == savedTimezone || timezone == currentTimezone { timezone = currentTimezone; timezoneConflict = false }
            else { timezoneConflict = true }
            savedTimezone = currentTimezone
        }
        if currentPreferences != savedPreferences {
            if preferences == savedPreferences || preferences == currentPreferences { preferences = currentPreferences; preferencesConflict = false }
            else { preferencesConflict = true }
            savedPreferences = currentPreferences
        }
        let currentDietTags = profile?.dietTags ?? []
        if currentDietTags != savedDietTags {
            if dietTags == savedDietTags || dietTags == currentDietTags { dietTags = currentDietTags; dietConflict = false } else { dietConflict = true }
            savedDietTags = currentDietTags
        }
    }
    mutating func useSaved(_ profile: DiaryProfile?) {
        timezone = profile?.timeZoneID ?? TimeZone.current.identifier
        preferences = profile?.preferences ?? ""
        dietTags = profile?.dietTags ?? []
        savedTimezone = timezone; savedPreferences = preferences; savedDietTags = dietTags
        timezoneConflict = false; preferencesConflict = false; dietConflict = false
    }
    func conflicts(with profile: DiaryProfile) -> Bool {
        hasConflict || (timezone != savedTimezone && profile.timeZoneID != savedTimezone && profile.timeZoneID != timezone)
            || (preferences != savedPreferences && profile.preferences != savedPreferences && profile.preferences != preferences)
            || (dietTags != savedDietTags && profile.dietTags != savedDietTags && profile.dietTags != dietTags)
    }
    func applying(to profile: DiaryProfile) -> DiaryProfile {
        var updated = profile
        if !timezoneConflict && timezone != savedTimezone { updated.timeZoneID = timezone }
        if !preferencesConflict && preferences != savedPreferences { updated.preferences = preferences }
        if !dietConflict && dietTags != savedDietTags { updated.dietTags = dietTags }
        return updated
    }
}
