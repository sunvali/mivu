import UIKit

/// The process's one diary, connection and Coach, shared by the screens and the Siri action,
/// so a Siri prompt and the Coach tab never run two workers on the same diary.
@MainActor final class MivuServices {
    static let shared = MivuServices.local()

    let diary: DiaryViewModel
    let connection: ChatGPTConnection
    let coach: CoachViewModel
    let nutritionKeys: NutritionAPIKeyStore
    let inbox: CoachInbox
    private let restore: @MainActor () async -> Void
    private var loading: Task<Void, Never>?
    private var starting: Task<Void, Never>?
    private var backgroundLease: UIBackgroundTaskIdentifier = .invalid
    /// Workouts from Apple Health for the selected diary.
    lazy var health = HealthWorkoutSync(reader: HKHealthReader(), model: diary, defaults: DiaryLaunch.defaults)

    init(diary: DiaryViewModel, connection: ChatGPTConnection, coach: CoachViewModel, nutritionKeys: NutritionAPIKeyStore,
         inbox: CoachInbox = .local, restore: (@MainActor () async -> Void)? = nil) {
        self.diary = diary; self.connection = connection; self.coach = coach; self.nutritionKeys = nutritionKeys; self.inbox = inbox
        coach.inbox = inbox
        // UI tests never restore a saved connection.
        self.restore = restore ?? { if !DiaryLaunch.isUITest { await connection.restore() } }
    }

    private static func local() -> MivuServices {
        // UI tests never reach a live model, so the host Mac's Apple Intelligence cannot change their flows.
        var appleModelAvailable = ChatGPTConnection.appleIntelligenceAvailable
        var appleModelSupported = ChatGPTConnection.appleIntelligenceSupported
        if DiaryLaunch.isUITest { appleModelAvailable = { false }; appleModelSupported = { false } }
        let diary = DiaryViewModel.local(), session = ChatGPTConnection(preferences: DiaryLaunch.defaults, appleModelAvailable: appleModelAvailable,
                                                                        appleModelSupported: appleModelSupported)
        #if DEBUG
        if let state = DiaryLaunch.planAccessFixture { session.applyPlanAccessFixture(state) }
        if DiaryLaunch.isModelMenuFixture { session.applyModelMenuFixture() }
        #endif
        let keys = NutritionAPIKeyStore.local
        let foodSource = FoodEvidenceClient()
        let fixture: (() throws -> CoachViewModel.Inference)? = DiaryLaunch.isCoachInferenceFixture
            ? { { input, tools in try await CoachUITestInference.respond(input, tools) } } : nil
        let coach = CoachViewModel(diary: diary, connection: session, inference: fixture, lookup: { query in
            try await foodSource.search(query: query, apiKey: keys.load())
        })
        return MivuServices(diary: diary, connection: session, coach: coach, nutritionKeys: keys)
    }

    nonisolated static func shouldSync(isSending: Bool) -> Bool { !isSending }
    /// Runs the time zone sync at an activity point, never under a Coach request that already captured its day.
    func syncTimeZone() async {
        await coach.waitForWorker()
        guard Self.shouldSync(isSending: coach.isSending) else { return }
        await diary.syncTimeZone()
    }

    /// Loads the selected diary once; later calls wait for the first.
    func loadDiary(createDefaultProfile: Bool) async {
        if loading == nil {
            loading = Task { [diary, coach] in
                diary.resumeCoach = { coach.resume() }
                diary.retryCoachMeal = { id in Task { await coach.retryMeal(id) } }
                await diary.load(createDefaultProfile: createDefaultProfile)
            }
        }
        await loading?.value
    }

    /// Loads the diary, restores the connection, starts the Coach worker and lists waiting Siri prompts, once.
    func start(createDefaultProfile: Bool) async {
        await loadDiary(createDefaultProfile: createDefaultProfile)
        if starting == nil {
            starting = Task { [restore, coach, diary, inbox] in
                await restore()
                coach.startMonitoring(); coach.resume()
                #if DEBUG
                if DiaryLaunch.isUITest, ProcessInfo.processInfo.arguments.contains("--siri-queue-fixture"), let owner = diary.selection?.identity.profileID {
                    try? inbox.add(CoachInbox.Entry(id: UUID(), profileID: owner, text: "Synthetic queued toast", capturedAt: Date()))
                }
                #endif
                coach.loadQueuedSiri()
            }
        }
        await starting?.value
    }

    /// Loads the diary and imports from Apple Health when this profile connected it. Synthetic test diaries never read Health.
    func startHealth() async {
        guard !DiaryLaunch.isUITest, !DiaryLaunch.isSampleMode else { return }
        await loadDiary(createDefaultProfile: false)
        health.refresh()
        await health.sync()
    }

    /// Keeps the Coach worker running after the app leaves the screen; onExpire runs if iOS ends the time first.
    func continueCoachInBackground(onExpire: @escaping @MainActor () -> Void = {},
                                   beginTask: (@escaping @MainActor () -> Void) -> UIBackgroundTaskIdentifier = { expiration in
                                       UIApplication.shared.beginBackgroundTask(withName: "Finish saved meal") { expiration() }
                                   },
                                   endTask: @escaping @MainActor (UIBackgroundTaskIdentifier) -> Void = { UIApplication.shared.endBackgroundTask($0) }) {
        coach.continueInBackground(begin: { expire in
            var expired = false
            let lease = beginTask {
                expired = true
                onExpire()
                expire() // handler runs on the main actor and must end the task before returning
            }
            // iOS may expire the task before beginBackgroundTask returns, when `end` had no lease to end yet.
            if expired { if lease != .invalid { endTask(lease) } } else { backgroundLease = lease }
            return lease != .invalid
        }, end: { [weak self] in
            guard let self, backgroundLease != .invalid else { return }
            let lease = backgroundLease; backgroundLease = .invalid
            endTask(lease)
        })
    }
    func endCoachBackground() { coach.endBackgroundLease() }
}
