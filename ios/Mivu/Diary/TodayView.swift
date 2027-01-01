import SwiftUI
import TipKit
import Observation
import StoreKit

@MainActor @Observable final class DiarySettingsRouteOwner {
    struct Route: Identifiable { let id = UUID(); let destination: CoachDestination? }
    var route: Route?
}

extension EnvironmentValues {
    @Entry var diarySettingsRoutes: DiarySettingsRouteOwner? = nil
    @Entry var diaryPhotoLimiter: PhotoWorkLimiter? = nil
}

/// First launch never asks for a diary name: with no diaries one is created and Pip's setup opens;
/// with diaries (or after signing out) you pick one or start another.
private struct DiarySetupView: View {
    @Bindable var model: DiaryViewModel
    let onSelected: () -> Void
    var onCreated: () -> Void = {}
    @State private var failed = false
    var body: some View {
        if model.profiles.isEmpty {
            Group {
                if failed {
                    ContentUnavailableView {
                        Label("Couldn't open your diary", systemImage: "exclamationmark.triangle")
                    } actions: {
                        Button("Try again") { Task { await startNew() } }.buttonStyle(.glassProminent).tint(.diaryAccent)
                    }
                    // A locked phone keeps the diary file closed; open it as soon as the owner unlocks.
                    .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in Task { await startNew() } }
                } else {
                    ProgressView("Setting up your diary").task { await startNew() }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.diaryCanvas)
        } else {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Image(systemName: "chart.bar.xaxis").font(.largeTitle).foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
                        Text("Welcome back").font(.largeTitle.bold())
                        Text("Choose a diary on this iPhone, or start a new one.").foregroundStyle(Color.diarySecondary)
                    }.padding(.vertical, 12)
                }
                Section("Your diaries") {
                    ForEach(model.profiles) { profile in
                        Button(profile.name) {
                            Task { await model.switchProfile(profile.id); if model.readModel?.profile.id == profile.id { onSelected() } }
                        }.disabled(model.isChangingProfile).frame(minHeight: 44)
                    }
                    Button("Start a new diary", systemImage: "plus") { Task { await startNew() } }
                        .disabled(model.isChangingProfile).frame(minHeight: 44).accessibilityIdentifier("startNewDiary")
                }
                Section("Have a backup?") {
                    DiaryBackupSettings(model: model)
                }
            }
            .scrollContentBackground(.hidden).background(Color.diaryCanvas)
            .navigationTitle("Mivu")
        }
    }
    private func startNew() async {
        failed = false
        var created = true
        if model.profiles.isEmpty { created = await model.createFirstProfile() } else { await model.createProfile(name: String(localized: "Diary \(model.profiles.count + 1)")) }
        // Setup opens first so a waiting Snap It camera follows it instead of covering it.
        if model.readModel != nil { if created { onCreated() }; onSelected() } else { failed = true }
    }
}

struct DiaryRootView: View {
    @State private var model: DiaryViewModel
    @State private var connection: ChatGPTConnection
    @State private var coach: CoachViewModel
    @State private var selectedTab: String
    private typealias SettingsRoute = DiarySettingsRouteOwner.Route
    @State private var routes = DiarySettingsRouteOwner()
    @State private var coachRoutes = CoachNavigationOwner()
    /// What the pane beside the Coach chat shows on a sideways Duo; nil is Today.
    @State private var coachPane: CoachPane?
    @State private var coachChatExpanded = false
    /// Owns the Coach meal's food-item editor above the split so rotations/folds keep the sheet and unsaved edits.
    @State private var coachFoodEditor = FoodItemEditHost()
    @State private var coachHistory: CoachHistoryPresentation?
    @State private var hasLoaded = false
    @State private var showOnboarding = false
    @State private var appUpdate = AppUpdate.shared
    @State private var quickLog = QuickLogRequest.shared
    @State private var quickLogOwner: DiarySelectionOwnership?
    /// The camera is up while the diary still loads, so the lens wakes during launch instead of after it.
    @State private var quickLogEarly = false
    @State private var loggedMealID: UUID?
    @State private var noteMealID: UUID?
    @State private var mealNotifications = MealNotification.shared
    @State private var notifiedMealID: UUID?
    @State private var companion = CompanionPresentation()
    @State private var companionRuntime: CompanionRuntime
    #if DEBUG
    @State private var poseTrail = ""
    #endif
    @State private var lastActive = CompanionLastActive(defaults: DiaryLaunch.defaults)
    @State private var companionSelection: CompanionSelection
    @State private var companionContext = CompanionContext(surface: nil, isTyping: false, isProcessing: false, needsRecovery: false, playback: .hidden)
    @State private var companionOutput = CompanionOutput(pose: .resting, playback: .hidden, reactionID: nil, nextDeadline: nil)
    #if DEBUG
    private var observeCompanionOutput: ((CompanionOutput) -> Void)?
    private var observeCompanionApplication: ((CompanionOutput) -> Void)?
    #endif
    @State private var thermalState = ProcessInfo.processInfo.thermalState
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.requestReview) private var requestReview
    @AppStorage("diarySelectedTab") private var restoredTab = "today"
    /// Part of the load task's identity, so switching Pip's observations on shows today's notice without a relaunch.
    @AppStorage(PipNoticeStore.enabledKey, store: DiaryLaunch.defaults) private var pipNoticesOn = true
    private let nutritionKeys: NutritionAPIKeyStore
    private var services: MivuServices
    init() {
        let services = MivuServices.shared
        self.services = services
        nutritionKeys = services.nutritionKeys
        var catalog = CharacterCatalog.bundled
        #if DEBUG
        if DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--companion-two-fixtures") {
            // Test-only alias validates switching with the production rig; never a shipping character.
            let pip = catalog.resolve("pip")
            catalog = CharacterCatalog(characters: [pip, CharacterDescriptor(
                id: "pip-test-alias", displayName: "Pip test fixture", fallbackAssetPrefix: pip.fallbackAssetPrefix,
                previewAssetName: pip.previewAssetName)])
        }
        if DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--companion-unknown-selection") {
            DiaryLaunch.defaults.set("unavailable-test-character", forKey: "selectedCharacterID")
        }
        let pipFails = DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--companion-load-failure")
        _companionRuntime = State(initialValue: pipFails ? CompanionRuntime(renderer: nil, load: { nil }) : CompanionRuntime())
        #else
        _companionRuntime = State(initialValue: CompanionRuntime())
        #endif
        _companionSelection = State(initialValue: CompanionSelection(catalog: catalog, defaults: DiaryLaunch.defaults))
        _model = State(initialValue: services.diary)
        _connection = State(initialValue: services.connection)
        _coach = State(initialValue: services.coach)
        let startToday = DiaryLaunch.isUITest && ProcessInfo.processInfo.arguments.contains("--coach-navigation-start-today")
        _selectedTab = State(initialValue: DiaryLaunch.isUITest && !DiaryLaunch.isSampleMode && !startToday ? "coach" : "today")
    }
    #if DEBUG
    // Hosted integration tests exercise the actual root task on a synthetic diary.
    init(testDiary: DiaryViewModel, testCoach: CoachViewModel, testRuntime: CompanionRuntime, testTab: String, testDefaults: UserDefaults,
         observeCompanionApplication: ((CompanionOutput) -> Void)? = nil,
         observeCompanionOutput: @escaping (CompanionOutput) -> Void) {
        self.init()
        services = MivuServices(diary: testDiary, connection: testCoach.connection, coach: testCoach, nutritionKeys: nutritionKeys)
        _model = State(initialValue: testDiary)
        _coach = State(initialValue: testCoach)
        _connection = State(initialValue: testCoach.connection)
        _companionRuntime = State(initialValue: testRuntime)
        _selectedTab = State(initialValue: testTab)
        _restoredTab = AppStorage(wrappedValue: testTab, "diarySelectedTab", store: testDefaults)
        _companionSelection = State(initialValue: CompanionSelection(catalog: .bundled, defaults: testDefaults))
        _lastActive = State(initialValue: CompanionLastActive(defaults: testDefaults))
        self.observeCompanionOutput = observeCompanionOutput
        self.observeCompanionApplication = observeCompanionApplication
    }
    #endif
    @Environment(\.scenePhase) private var phase
    var body: some View {
        lifecycleView
        // Today's plan for every tab; a past day in the Diary tab sets its own.
        .environment(\.portionPlan, model.readModel?.activeGoal?.portionPlan)
        .environment(\.portionDayID, model.readModel?.activeDay?.id)
        .onChange(of: model.pendingCoachDraft) { _, draft in
            guard let draft, let selection = model.selection else { return }
            model.pendingCoachDraft = nil
            // Settings and setup sit over the tabs; close them so the person lands in Coach.
            routes.route = nil; showOnboarding = false; coachFoodEditor.clear()
            openCoachAction(nil, draft: draft, expectedSelection: selection)
        }
        .accessibilityHidden(appUpdate.isBlocked)
        .overlay { if appUpdate.isBlocked { UpdateRequiredView(model: model) } }
        .onChange(of: appUpdate.isBlocked, initial: true) { _, blocked in
            guard blocked else { return }
            routes.route = nil; coachHistory = nil; coachFoodEditor.clear(); noteMealID = nil; notifiedMealID = nil; quickLogOwner = nil; quickLogEarly = false
            // Sheets and covers owned deeper in the tree sit above the overlay, so close whatever is still presented.
            (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.keyWindow?.rootViewController?.dismiss(animated: false)
        }
        .alert("Could not complete action", isPresented: Binding(get: { model.errorMessage != nil }, set: { if !$0 { model.errorMessage = nil } })) {
            Button("OK", role: .cancel) { model.errorMessage = nil }
        } message: { Text(LocalizedStringKey(model.errorMessage ?? "")) }
        .preferredColorScheme(ProcessInfo.processInfo.arguments.contains("--proof-dark") ? .dark : ProcessInfo.processInfo.arguments.contains("--proof-light") ? .light : nil)
        .transformEnvironment(\.dynamicTypeSize) {
            let arguments = ProcessInfo.processInfo.arguments
            if arguments.contains("--proof-largest-text") { $0 = .accessibility5 }
            else if arguments.contains("--proof-large-text") { $0 = .accessibility3 }
        }
    }
    private var lifecycleView: some View {
        companionView
        .task {
            for await _ in NotificationCenter.default.notifications(named: .NSSystemTimeZoneDidChange) where hasLoaded { await services.syncTimeZone(); if DiaryLaunch.rollsOverDays { await model.rollOverDay() } }
        }
        .task {
            WhatsNew.shared.recordLaunch()
            if !DiaryLaunch.isUITest, ["today", "diary", "progress", "coach"].contains(restoredTab) { selectedTab = restoredTab }
            let hadSiriPrompts = !services.inbox.entries().isEmpty
            let createDefaultProfile = (DiaryLaunch.isUITest || DiaryLaunch.isSampleMode) && !ProcessInfo.processInfo.arguments.contains("--onboarding-ui-test")
            await services.loadDiary(createDefaultProfile: createDefaultProfile)
            hasLoaded = true
            Task { await checkForUpdate() }
            await services.syncTimeZone()
            if DiaryLaunch.rollsOverDays { await model.rollOverDay() }
            // Pip is set up by the profile and `hasLoaded` changes: this task still sees the launch's inactive phase and would freeze him.
            await services.start(createDefaultProfile: createDefaultProfile)
            await services.startHealth()
            // The first Siri use may have been on a locked phone, where no permission prompt can show.
            if hadSiriPrompts { await MealNotification.requestPermissionIfNeeded() }
        }
        .task(id: "\(model.activeDay?.id.uuidString ?? "")\(model.changeGeneration)\(pipNoticesOn)") { await model.loadMorningRecap(); await model.loadPipNotice() }
        .task(id: model.activeDay?.id) { await model.loadUsualMealTimes() }
        .task(id: "\(model.activeDay?.id.uuidString ?? "")\(model.changeGeneration)") { await model.loadRecentMeals() }
        .onChange(of: model.readModel, initial: true) { _, readModel in
            publishWidgetSnapshot(readModel, usualMealMinutes: model.usualMealMinutes); syncDayProgressActivity(readModel)
        }
        .onChange(of: model.usualMealMinutes) { _, usual in publishWidgetSnapshot(model.readModel, usualMealMinutes: usual) }
        .onChange(of: quickLog.pending, initial: true) { _, _ in openQuickLog() }
        .onChange(of: quickLog.openCoach, initial: true) { _, _ in openCoachRequest() }
        .onOpenURL { if $0.host == "today" { selectedTab = "today" } }
        .onChange(of: hasLoaded) { _, _ in openQuickLog(); openCoachRequest(); openNotifiedMeal() }
        .onChange(of: showOnboarding) { _, _ in openQuickLog() }
        .onChange(of: mealNotifications.openedMealID, initial: true) { _, _ in openNotifiedMeal() }
        .onChange(of: model.isChangingProfile) { _, changing in
            coachRoutes.synchronize(selection: model.selection, isChangingProfile: changing)
            if changing { coachHistory = nil; coachFoodEditor.clear() }
            if changing { coach.cancel(); companionRuntime.stop(); companion.enterBackground(); refreshCompanion() }
            else { resetCompanionProfile(); openQuickLog(); Task { await coach.waitForWorker(); coach.resume() } }
        }
        .onChange(of: model.readModel?.profile.id) { _, _ in
            coach.draft = MealDraft(); coach.errorMessage = nil
            resetCompanionProfile()
            if hasLoaded { Task { await services.startHealth() } }
        }
        .onChange(of: connection.sessionRevision) { _, _ in coach.cancel() }
        .onChange(of: connection.planAuthorized) { _, authorized in if authorized { coach.resume() } }
        // Waits until no sheet or cover is up (e.g. Settings, where people connect), so the alert is not dropped.
        .alert("You’re using your ChatGPT plan", isPresented: Binding(get: { showsPlanWelcome },
                                                                     set: { if !$0 { connection.acknowledgePlanWelcome() } })) {
            Button("Got it", role: .cancel) {}
            Button("Manage usage") { openURL(MivuLinks.chatGPTUsage) }
        } message: {
            Text("Coach and meal analysis in Mivu use your ChatGPT plan and count toward its usage limits.")
        }
        .alert("Your ChatGPT plan can’t be used in Mivu", isPresented: Binding(get: { showsNotEligibleNotice },
                                                                             set: { if !$0 { connection.acknowledgeNotEligibleNotice() } })) {
            Button("Got it", role: .cancel) {}
            Button("Learn more") { openURL(MivuLinks.chatGPTPlanHelp) }
        } message: {
            Text("You’re signed in, but your ChatGPT plan can’t be used in other apps. You can keep logging meals by hand.")
        }
        .onChange(of: connection.selectedModel) { _, _ in coach.cancel(); Task { await coach.waitForWorker(); coach.resume() } }
        .onChange(of: phase) { _, value in
            // iOS ends a Live Activity after about eight hours; each return to Mivu starts a fresh one.
            if value == .active { syncDayProgressActivity(model.readModel); if hasLoaded { Task { await services.startHealth() } }; Task { await SnapItTip.refreshControlAdded() }; Task { await checkForUpdate() } }
            if value != .active {
                companionRuntime.stop()
                if value == .background {
                    if let id = model.readModel?.profile.id { lastActive.record(Date(), for: id) }
                    companion.enterBackground()
                }
                refreshCompanion()
            }
            if value == .inactive { coach.pauseForInactiveScene() }
            if value == .background { continueInBackground() }
            if value == .active {
                // A suspended app misses thermal notifications, so a cooled phone would keep Pip still.
                thermalState = ProcessInfo.processInfo.thermalState
                attachCompanion()
                refreshCompanion()
            }
            if value == .active, hasLoaded { Task { await services.syncTimeZone(); if DiaryLaunch.rollsOverDays { await model.rollOverDay() } } }
            if value == .active { endBackgroundLease(); Task { await connection.enterForeground(); await coach.waitForWorker(); coach.enterForeground(); await drainSiriPrompts() }; model.resumeWorker(allowProcessing: true); model.queueBackup() }
        }
    }
    private var companionView: some View {
        routedContent
        .onChange(of: selectedTab) { _, value in
            if !DiaryLaunch.isUITest { restoredTab = value }
            refreshCompanion()
        }
        .onChange(of: [routes.route != nil, coachHistory != nil, coachFoodEditor.active != nil, showOnboarding, model.errorMessage != nil, model.isChangingProfile, hasLoaded, reduceMotion]) { _, _ in refreshCompanion() }
        .onChange(of: model.selection, initial: true) { _, selection in
            coachRoutes.synchronize(selection: selection, isChangingProfile: model.isChangingProfile)
            coachHistory = nil; coachFoodEditor.clear()
            if selection != quickLogOwner { quickLogOwner = nil }
        }
        .onChange(of: model.restoreGeneration) { _, _ in coachRoutes.invalidate(); coachHistory = nil; coachFoodEditor.clear() }
        .onChange(of: coachPane) { _, pane in coachFoodEditor.reconcile(pane: pane) }
        .onChange(of: thermalState) { _, _ in refreshCompanion() }
        .onChange(of: companionSelection.selectedCharacterID) { _, _ in
            companionRuntime.stop()
            companion.characterChanged(now: Date())
            refreshCompanion()
        }
        .onChange(of: model.companionCaptureEvent) { _, event in receiveCompanionEvent(event); considerRating(after: event) }
        .onChange(of: model.companionHabitEvent) { _, event in receiveCompanionEvent(event) }
        .onChange(of: model.companionReviewEvent) { _, event in receiveCompanionEvent(event) }
        .onChange(of: coach.companionSubmission) { _, _ in receiveCompanionSubmission() }
        .onChange(of: coach.companionCaptureEvent) { _, event in receiveCompanionEvent(event); considerRating(after: event) }
        .onChange(of: coach.companionPhotoEvent) { _, event in receiveCompanionEvent(event) }
        .onChange(of: [coach.isSending, coach.companionNeedsRecovery, coach.companionIsProcessing]) { _, _ in refreshCompanion() }
        .onReceive(NotificationCenter.default.publisher(for: ProcessInfo.thermalStateDidChangeNotification).receive(on: RunLoop.main)) { _ in
            thermalState = ProcessInfo.processInfo.thermalState
        }
        .task(id: runtimeUpdate) {
            guard hasLoaded else { return }
            let update = runtimeUpdate
            if companionRuntime.character.id != companionSelection.selectedCharacterID {
                await companionRuntime.attach(eligible: false)
            }
            await companionRuntime.select(companionSelection.selectedCharacter)
            guard !Task.isCancelled, update == runtimeUpdate else { return }
            await companionRuntime.attach(eligible: companionOutput.playback != .hidden)
            guard !Task.isCancelled, update == runtimeUpdate else { return }
            await companionRuntime.apply(companionOutput, darkMode: colorScheme == .dark, surface: selectedCompanionSurface ?? .today)
            #if DEBUG
            observeCompanionApplication?(companionOutput)
            #endif
        }
        .task(id: companionOutput.nextDeadline) {
            guard let deadline = companionOutput.nextDeadline else { return }
            do {
                try await Task.sleep(for: .seconds(max(0, deadline.timeIntervalSinceNow)))
                try Task.checkCancellation()
                guard companionOutput.nextDeadline == deadline else { return }
                refreshCompanion()
            } catch {}
        }
    }
    private var routedContent: some View {
        rootContent
        .tint(.diaryAccent)
        #if DEBUG
        .overlay(alignment: .topLeading) {
            // UI tests cannot see Pip (accessibility-hidden), so the applied pose is mirrored here.
            if DiaryLaunch.isUITest {
                Text("pose:\(String(describing: companionOutput.pose))").font(.system(size: 1)).opacity(0.01)
                    .allowsHitTesting(false).accessibilityIdentifier("companionDebugPose")
                    .accessibilityValue(poseTrail)
            }
        }
        #endif
        .foregroundStyle(Color.diaryText)
        .environment(\.diarySettingsRoutes, routes)
        .environment(\.diaryPhotoLimiter, model.photoWorkLimiter)
        .environment(\.openDiaryCoach, openCoachAction)
        .environment(connection)
        .sensoryFeedback(.success, trigger: model.captureReceipt)
        .sheet(item: $routes.route) { route in
            NavigationStack {
                SettingsView(model: model, connection: connection, nutritionKeys: nutritionKeys, destination: route.destination, companionSelection: $companionSelection)
            }
            .tint(.diaryAccent)
        }
        .fullScreenCover(isPresented: $showOnboarding) {
            OnboardingView(model: model, connection: connection) { showOnboarding = false }
        }
        // Closing the early camera by hand also drops the request, or it would reopen once the diary loads.
        // When setup closes it instead, `quickLogEarly` is already false and the request stays for afterwards.
        .fullScreenCover(isPresented: Binding(get: { quickLogOwner != nil || quickLogEarly }, set: {
            guard !$0 else { return }
            if quickLogEarly { quickLog.pending = false }
            quickLogOwner = nil; quickLogEarly = false
        })) {
            // Its own layout root: a full-screen cover sits outside the tabs' root, and the camera needs the fold.
            DuoLayoutRoot {
                QuickLogCameraView(model: model, ownership: quickLogOwner) { id in
                    quickLogOwner = nil; selectedTab = "today"
                    withAnimation { loggedMealID = id }
                    AccessibilityNotification.Announcement(String(localized: "Meal logged")).post()
                    Task { await MealNotification.requestPermissionIfNeeded() }
                }
            }
        }
        .sheet(isPresented: Binding(get: { noteMealID != nil }, set: { if !$0 { noteMealID = nil } })) {
            if let id = noteMealID { MealComposerView(model: model, correctingMealID: id) }
        }
        .sheet(isPresented: Binding(get: { notifiedMealID != nil }, set: { if !$0 { notifiedMealID = nil } })) {
            if let id = notifiedMealID {
                NavigationStack {
                    MealDetailView(model: model, mealID: id).toolbar {
                        ToolbarItem(placement: .confirmationAction) { Button("Done") { notifiedMealID = nil } }
                    }
                }
            }
        }
        .sheet(item: $coachHistory) { presentation in
            CoachHistoryView(model: model, routes: coachRoutes, presentation: presentation,
                             open: coachAction(from: presentation.origin))
        }
        .sheet(item: $coachFoodEditor.active) { draft in
            FoodItemEditorSheet(model: model, draft: draft, openChat: openCoachAction,
                                onDismissMeal: { if coachPane == .meal(draft.mealID) { coachPane = nil } },
                                onClose: { coachFoodEditor.clear() })
        }
    }
    private var rootContent: some View {
        Group {
            if !hasLoaded {
                ProgressView("Opening diary").frame(maxWidth: .infinity, maxHeight: .infinity).background(Color.diaryCanvas)
            } else if model.readModel == nil {
                NavigationStack { DiarySetupView(model: model, onSelected: { selectedTab = "today"; openQuickLog() }, onCreated: { showOnboarding = true }) }
            } else {
                DuoLayoutRoot { rootTabs }
            }
        }
    }
    private var rootTabs: some View {
        TabView(selection: $selectedTab) {
            Tab("Today", systemImage: "fork.knife", value: "today") {
                NavigationStack {
                    TodayView(model: model, companionOutput: output(for: .today), companionRuntime: companionRuntime,
                              onCompanionContextChanged: updateCompanionContext,
                              onCompanionTouch: touchCompanion, askPip: todayAskPip, canSuggest: connection.provider != .apple,
                              loggedMealID: loggedMealID, quickLogAnalyzing: connection.planAuthorized,
                              onAddQuickLogNote: { id in loggedMealID = nil; addNote(to: id) })
                        .zoneToastInset(model: model, toast: timeZoneToast)
                        .toolbar { profileControl }.duoReadableWidth()
                }
                .task(id: loggedMealID) {
                    guard loggedMealID != nil else { return }
                    try? await Task.sleep(for: .seconds(UIAccessibility.isVoiceOverRunning ? 10 : 5))
                    // Counted only once the toast has gone, so the tip never covers Add Note.
                    if !Task.isCancelled { withAnimation { loggedMealID = nil }; SnapItTip.logged.sendDonation() }
                }
            }
            Tab("Diary", systemImage: "text.document", value: "diary") {
                NavigationStack { HistoryView(model: model).zoneToastInset(model: model, toast: timeZoneToast).toolbar { profileControl }.duoReadableWidth() }
            }
            Tab("Progress", systemImage: "chart.bar.fill", value: "progress") {
                NavigationStack { DiaryProgressView(model: model, openDiary: { selectedTab = "diary" }).zoneToastInset(model: model, toast: timeZoneToast).toolbar { profileControl }.duoReadableWidth() }
            }
            Tab("Coach", systemImage: "bubble.left.fill", value: "coach") {
                // Sideways the chat is on the right, with what the conversation is about on the left.
                DuoBeside(secondaryLeading: true, primaryFills: $coachChatExpanded) {
                    NavigationStack {
                        CoachView(coach: coach, companionOutput: output(for: .coach), companionRuntime: companionRuntime,
                                  onCompanionContextChanged: updateCompanionContext,
                                  onCompanionTouch: touchCompanion,
                                  navigationRequest: coachRoutes.request,
                                  onNavigationConsumed: { coachRoutes.consume($0) },
                                  openHistory: openCoachHistory, openToday: { selectedTab = "today" },
                                  pane: $coachPane, chatExpanded: $coachChatExpanded, foodEditor: coachFoodEditor) { destination in
                            routes.route = SettingsRoute(destination: destination)
                        }.zoneToastInset(model: model, toast: timeZoneToast).toolbar { profileControl }.duoReadableWidth()
                    }
                } secondary: {
                    CoachSidePane(coach: coach, companionRuntime: companionRuntime, pane: $coachPane, openDiary: { selectedTab = "diary" },
                                  shown: !coachChatExpanded, foodEditor: coachFoodEditor)
                }
            }
            .badge(coach.queuedSiri.count)
        }
        .task(id: model.timeZoneNotice) {
            guard let notice = model.timeZoneNotice else { return }
            AccessibilityNotification.Announcement(String(localized: "Now on \(TimeZoneSync.city(notice.to)) time")).post()
            try? await Task.sleep(for: .seconds(UIAccessibility.isVoiceOverRunning ? 10 : 6))
            if !Task.isCancelled { withAnimation { model.markTimeZoneNoticeShown() } }
        }
    }
    private func timeZoneToast(_ notice: TimeZoneSwitch) -> some View {
        let globe = Image(systemName: "globe").foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
        let now = Text("Now on \(TimeZoneSync.city(notice.to)) time").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryText)
        let keep = Button { Task { await model.keepPreviousTimeZone() } } label: {
            Text("Keep \(TimeZoneSync.city(notice.from))").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryAccent)
                .frame(minWidth: 44, minHeight: 44).contentShape(.rect)
        }.accessibilityIdentifier("timeZoneKeep")
        // One row while both fit unwrapped; at large text sizes or with long translations, the button goes below.
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { globe; now.fixedSize(); Spacer(minLength: 8); keep.fixedSize() }
            VStack(alignment: .leading, spacing: 0) { HStack(alignment: .firstTextBaseline, spacing: 12) { globe; now }; keep }
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, 16).padding(.trailing, 12).padding(.vertical, 6)
        .background(Color.diarySurface, in: .rect(cornerRadius: 28, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).strokeBorder(Color.diaryRule))
        .shadow(color: .black.opacity(0.15), radius: 12, y: 4)
        .padding(.horizontal, 16).padding(.bottom, 8)
        .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("timeZoneToast")
    }
    /// UI tests and sample mode use the Debug fixtures instead of the network.
    private func checkForUpdate() async {
        guard !DiaryLaunch.isUITest, !DiaryLaunch.isSampleMode else { return }
        await appUpdate.check()
    }
    private func openQuickLog() {
        guard quickLog.pending, !appUpdate.isBlocked else { return }
        // A shortcut is a request to shoot now, so the camera appears without the slide-up.
        var instant = Transaction(); instant.disablesAnimations = true
        guard hasLoaded else { withTransaction(instant) { quickLogEarly = true }; return }
        // Without a diary there is nowhere to save; the request waits for setup so the camera still opens.
        guard let owner = model.selection, model.readModel != nil, !showOnboarding, !model.isChangingProfile else { quickLogEarly = false; return }
        quickLog.pending = false
        // shortcut: sheets presented inside a tab (composer, Coach camera) stay up and block this cover; dismiss them if that shows up in use.
        routes.route = nil; coachHistory = nil; coachFoodEditor.clear(); noteMealID = nil
        selectedTab = "today"
        withTransaction(instant) { quickLogOwner = owner; quickLogEarly = false }
    }
    private var showsNotEligibleNotice: Bool {
        hasLoaded && !showOnboarding && !appUpdate.isBlocked && routes.route == nil && coachHistory == nil && coachFoodEditor.active == nil && quickLogOwner == nil
            && noteMealID == nil && notifiedMealID == nil && connection.showsNotEligibleNotice
    }
    private var showsPlanWelcome: Bool {
        hasLoaded && !showOnboarding && !appUpdate.isBlocked && routes.route == nil && coachHistory == nil && coachFoodEditor.active == nil && quickLogOwner == nil
            && noteMealID == nil && notifiedMealID == nil && connection.showsPlanWelcome
    }
    private func openCoachRequest() {
        guard quickLog.openCoach, hasLoaded, !appUpdate.isBlocked else { return }
        quickLog.openCoach = false
        guard model.selection != nil, model.readModel != nil, !showOnboarding, !model.isChangingProfile else { return }
        routes.route = nil; coachHistory = nil; coachFoodEditor.clear(); noteMealID = nil
        selectedTab = "coach"
    }
    private func openNotifiedMeal() {
        guard let id = mealNotifications.openedMealID, hasLoaded, !appUpdate.isBlocked else { return }
        mealNotifications.openedMealID = nil
        guard model.readModel != nil, !showOnboarding, !model.isChangingProfile, quickLogOwner == nil else { return }
        routes.route = nil; coachHistory = nil; coachFoodEditor.clear(); noteMealID = nil
        selectedTab = "today"; notifiedMealID = id
    }
    /// Sample mode keeps the local composer; otherwise the note goes through Coach, quoting the meal.
    private func addNote(to id: UUID) {
        guard !model.sampleMode else { noteMealID = id; return }
        guard let selection = model.selection else { return }
        let title = model.meal(id)?.displayTitle ?? String(localized: "Meal")
        openCoachAction(nil, reply: CoachReply(target: .meal(mealID: id), excerpt: String(title.prefix(280))), expectedSelection: selection)
    }
    private var openCoachAction: OpenDiaryCoachAction {
        coachAction(from: coachRoutes.origin(selection: model.selection, isChangingProfile: model.isChangingProfile))
    }
    private func coachAction(from origin: CoachNavigationOrigin?) -> OpenDiaryCoachAction {
        OpenDiaryCoachAction(origin: origin) { target, draft, reply, captured in
            guard coachRoutes.queue(target, draft: draft, reply: reply, from: captured, selection: model.selection,
                                    isChangingProfile: model.isChangingProfile) else { return false }
            selectedTab = "coach"
            return true
        }
    }
    private var todayAskPip: ((String, UUID) async -> Bool)? {
        connection.canInfer || DiaryLaunch.isCoachInferenceFixture ? { text, id in await askPip(text, submissionID: id) } : nil
    }
    /// The caller keeps one submission ID per text, so a retry after an uncertain save reconciles instead of logging twice.
    private func askPip(_ text: String, submissionID: UUID) async -> Bool {
        guard let selection = model.selection else { return false }
        do { try await coach.captureExternal(profileID: selection.identity.profileID, text, submissionID: submissionID, capturedAt: Date()) }
        catch { return false }
        openCoachAction(nil, expectedSelection: selection)
        return true
    }
    private func openCoachHistory() {
        guard let origin = coachRoutes.origin(selection: model.selection, isChangingProfile: model.isChangingProfile) else { return }
        coachHistory = CoachHistoryPresentation(origin: origin, timeZoneID: model.readModel?.profile.timeZoneID ?? TimeZone.current.identifier)
    }
    private var companionEvents: [CompanionEvent] {
        [model.companionCaptureEvent, model.companionHabitEvent, model.companionReviewEvent, coach.companionCaptureEvent, coach.companionPhotoEvent].compactMap { $0 }
    }
    private var companionSubmissions: [CompanionSubmission] { [coach.companionSubmission].compactMap { $0 } }
    private var selectedCompanionSurface: CompanionSurface? {
        selectedTab == "today" ? .today : selectedTab == "coach" ? .coach : nil
    }
    private func output(for surface: CompanionSurface) -> CompanionOutput {
        guard selectedCompanionSurface == surface, companionContext.surface == surface else {
            return CompanionOutput(pose: .resting, playback: .hidden, reactionID: nil, nextDeadline: nil)
        }
        return companionOutput
    }
    private func updateCompanionContext(_ context: CompanionContext) {
        guard let surface = context.surface, surface == selectedCompanionSurface else { return }
        companionContext = context
        refreshCompanion()
    }
    private func resetCompanionProfile() {
        companionRuntime.stop()
        companion.enterBackground()
        attachCompanion()
        refreshCompanion()
    }
    private func attachCompanion() {
        let profileID = model.isChangingProfile ? nil : model.readModel?.profile.id
        lastActive.attach(companion, profileID: profileID, existingEvents: companionEvents,
                          existingSubmissions: companionSubmissions, now: Date())
    }
    private func touchCompanion(_ touch: CompanionTouch) {
        if !companion.touch(touch, now: Date()) { companionRuntime.earTwitch() }
        refreshCompanion()
    }
    private func receiveCompanionEvent(_ event: CompanionEvent?) {
        guard phase == .active, !model.isChangingProfile, let event, event.profileID == model.readModel?.profile.id else { return }
        // Observation may coalesce a fast write; acceptance must reach the presenter first.
        receiveCompanionSubmission()
        companion.receive(event, now: Date())
        refreshCompanion()
    }
    /// A save is the happy moment; wait past Pip's reaction and skip (without recording) when anything else is going on.
    private func considerRating(after event: CompanionEvent?) {
        guard let event, event.kind == .saved, !model.sampleMode, !DiaryLaunch.isUITest else { return }
        Task {
            try? await Task.sleep(for: .seconds(1))
            guard phase == .active, !model.isChangingProfile, event.profileID == model.readModel?.profile.id, !coach.isSending,
                  selectedCompanionSurface != nil,
                  let days = try? await model.store.loggedDayCount(expectedProfileID: event.profileID) else { return }
            let rating = RatingPrompt(defaults: DiaryLaunch.defaults)
            // Checked last: any sheet or cover, including ones Today's subviews own, may have opened during the wait.
            let presenting = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController?.presentedViewController
            guard presenting == nil, rating.shouldAsk(loggedDays: days) else { return }
            rating.recordAsk(loggedDays: days)
            requestReview()
        }
    }
    private func receiveCompanionSubmission() {
        guard phase == .active, !model.isChangingProfile, let submission = coach.companionSubmission,
              submission.profileID == model.readModel?.profile.id else { return }
        guard companion.receive(submission, now: Date()) else { return }
        if companionContext.surface == .coach, coach.isSending || !coach.draft.isValid {
            companionContext.isTyping = false
        }
        refreshCompanion()
    }
    private func refreshCompanion() {
        var context = companionContext
        if context.surface == .coach {
            context.needsRecovery = coach.companionNeedsRecovery
            context.isProcessing = coach.companionIsProcessing
            if coach.isSending { context.isTyping = false }
        }
        context.playback = MotionPolicy.playback(
            reduceMotion: reduceMotion, thermalState: thermalState,
            sceneActive: phase == .active && hasLoaded && model.readModel != nil && !model.isChangingProfile,
            selected: context.surface != nil && context.surface == selectedCompanionSurface,
            visible: context.playback != .hidden, covered: routes.route != nil || coachHistory != nil || coachFoodEditor.active != nil || showOnboarding || model.errorMessage != nil)
        let output = companion.resolve(context: context, now: Date())
        if companionOutput.playback == .animated && output.playback != .animated { companionRuntime.stop() }
        #if DEBUG
        if DiaryLaunch.isUITest, output.pose != companionOutput.pose || poseTrail.isEmpty { poseTrail += "[\(String(describing: output.pose))]" }
        #endif
        companionOutput = output
        #if DEBUG
        observeCompanionOutput?(output)
        #endif
    }
    /// What `.task(id:)` watches: any change here re-applies the output to the runtime.
    struct RuntimeUpdate: Hashable {
        let surface: CompanionSurface?
        let characterID: String
        let pose: Int
        let playback: MotionPolicy.Playback
        let reactionID: UUID?
        /// The draft grows while the pose stays attentive; the eyes follow it.
        let typing: Double
        let darkMode: Bool
        let loaded: Bool
        // Loading can outlive its requesting task; readiness reconciles the latest output.
        let ready: Bool
        // Covered and uncovered within one update, he is stopped while the output looks unchanged.
        let stops: Int

        init(output: CompanionOutput, surface: CompanionSurface?, characterID: String, darkMode: Bool, loaded: Bool, ready: Bool, stops: Int) {
            self.surface = surface; self.characterID = characterID; pose = output.pose.rawValue
            playback = output.playback; reactionID = output.reactionID; typing = output.typingProgress
            self.darkMode = darkMode; self.loaded = loaded; self.ready = ready; self.stops = stops
        }
    }
    private var runtimeUpdate: RuntimeUpdate {
        RuntimeUpdate(output: companionOutput, surface: selectedCompanionSurface, characterID: companionSelection.selectedCharacterID,
                      darkMode: colorScheme == .dark, loaded: hasLoaded, ready: companionRuntime.isReady, stops: companionRuntime.stopCount)
    }
    private var profileControl: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            Button { routes.route = SettingsRoute(destination: nil) } label: {
                Image(systemName: "person.crop.circle").font(.title3).frame(minWidth: 44, minHeight: 44)
            }
            .accessibilityLabel("Profile and settings")
            .accessibilityIdentifier("profileSettings")
        }
    }
    private func continueInBackground() { services.continueCoachInBackground() }
    private func drainSiriPrompts() async {
        coach.loadQueuedSiri()
        guard !coach.queuedSiri.isEmpty else { return }
        await MealNotification.requestPermissionIfNeeded()
    }
    private func endBackgroundLease() { services.endCoachBackground() }

}

struct TodayView: View {
    @Bindable var model: DiaryViewModel
    let companionOutput: CompanionOutput
    let companionRuntime: CompanionRuntime
    let onCompanionContextChanged: (CompanionContext) -> Void
    var onCompanionTouch: (CompanionTouch) -> Void = { _ in }
    /// Shown beside Coach: no capture bar, and the meal Coach just added or corrected lights up.
    var isLiveDay = false
    /// Saves a description into Coach and opens it; nil when no model can analyze it.
    var askPip: ((String, UUID) async -> Bool)? = nil
    /// False for the on-device model, which cannot answer Pip's offers.
    var canSuggest = true
    /// Briefly set after a Snap It photo logs; shown above the capture bar so it never covers Snap It or Chat with Pip.
    var loggedMealID: UUID? = nil
    var quickLogAnalyzing = false
    var onAddQuickLogNote: ((UUID) -> Void)? = nil
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openDiaryCoach) private var openChat
    @State private var mealRevisions: [UUID: Int]?
    @State private var changedMealID: UUID?
    @State private var showManualNutrition = false
    @State private var snapAfterManual = false
    @State private var companionVisible = false
    @State private var surfaceVisible = false
    @State private var showingDetail = false
    @State private var showComposer = false
    @State private var showWeight = false
    @State private var showGoals = false
    @State private var showSnapItShortcuts = false
    private let snapItTip = SnapItTip()
    /// The usual meal one tap just logged, while its toast offers Undo.
    @State private var loggedUsual: (meal: UsualMeal, receipt: CoachReceipt, at: Date)?
    /// The offer the person put away, with its day.
    @AppStorage("usualMealHidden", store: DiaryLaunch.defaults) private var hiddenUsual = ""
    @State private var clock = Date()
    private var offeredUsual: UsualMeal? {
        _ = clock // re-evaluates every minute
        guard pipNoticesOn, !showsUsualToast, let usual = model.usualMeal(), hiddenUsual != model.hiddenKey(usual) else { return nil }
        return usual
    }
    /// Gone once the meal is undone or edited elsewhere, when this Undo no longer fits.
    private var showsUsualToast: Bool { model.todaysMeals.contains { $0.id == loggedUsual?.receipt.mealID && $0.revision == 1 } }
    private func usualCard(_ usual: UsualMeal) -> some View {
        UsualMealCard(usual: usual, model: model, log: { logUsual(usual) }) { withAnimation { hiddenUsual = model.hiddenKey(usual) } }
            .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
    }
    @State private var savedMealID: UUID?
    @State private var choosingZone = false
    @AppStorage("morningCardDismissedDay") private var dismissedMorningDay = ""
    @Environment(\.portionPlan) private var dayPlan
    @AppStorage("portionsShowGrams", store: DiaryLaunch.defaults) private var showGrams = false
    /// Read here so turning Pip's observations off in Settings redraws Today at once.
    @AppStorage(PipNoticeStore.enabledKey, store: DiaryLaunch.defaults) private var pipNoticesOn = true
    @State private var pipOfferID = UUID()
    @State private var openLetter: WeeklyLetter?
    private let update = AppUpdate.shared
    private let whatsNew = WhatsNew.shared
    @State private var updateCardHidden = false
    private var showsMorningCard: Bool {
        guard let day = model.activeDay, model.morningRecap != nil, model.todaysMeals.isEmpty else { return false }
        return dismissedMorningDay != day.id.uuidString
    }
    @Environment(\.isWideLayout) private var isWide
    @State private var scrollMemory = DuoScrollMemory()
    @State private var windowHeight: CGFloat = 0
    /// The closed Duo and other short phones: what is left today and the meals come first, the rest gets compact.
    private var isShort: Bool { !isWide && DuoLayout.isShort(height: windowHeight) }
    private var scrollOrder: [String] { ["summary"] + model.todaysMeals.map(\.id.uuidString) + ["weight"] }
    // Sideways on the Duo, the summary and the meals sit in two columns; otherwise one list, unchanged order.
    @ViewBuilder private var leadingSections: some View {
        if model.sampleMode { Section { SampleBanner().listRowInsets(EdgeInsets()).listRowBackground(Color.clear) } }
        if let snapshot = model.readModel {
            // At the largest text the bar has no room for it, so it scrolls with the day.
            if typeSize.isAccessibilitySize, !isLiveDay, let usual = offeredUsual {
                Section { usualCard(usual).diaryCardRow() }
            }
            if let savedMealID, let meal = model.meal(savedMealID) {
                Section {
                    let lateDay = lateMealDay(meal)
                    NavigationLink(value: savedMealID) {
                        Label(lateDay.map { String(localized: "Added to \(wakingDayTitle($0.localDate))") } ?? String(localized: "Saved on this iPhone"), systemImage: "checkmark.circle")
                            .font(.subheadline).foregroundStyle(Color.diarySuccess).frame(minHeight: 44)
                    }.accessibilityIdentifier("savedMealReceipt")
                    // Moving opens today's calendar date, so offer it only while that is still the meal's date.
                    if lateDay != nil, diaryDateLabel(meal.capturedAt, zone: snapshot.profile.timeZoneID) == diaryDateLabel(Date(), zone: snapshot.profile.timeZoneID) {
                        Button("Move to \(wakingDayTitle(diaryDateLabel(meal.capturedAt, zone: snapshot.profile.timeZoneID)))", systemImage: "arrow.uturn.forward") {
                            Task { await moveToCalendarDay(meal) }
                        }.font(.subheadline).frame(minHeight: 44).accessibilityIdentifier("moveLateMeal")
                    }
                }
            }
            // One prompt at a time: the morning check-in, then What's New, then the update card.
            if showsMorningCard, let day = model.activeDay, let recap = model.morningRecap {
                Section {
                    MorningCheckInCard(model: model, day: day, previous: recap.previous, previousTarget: recap.target, todayWeight: snapshot.weight,
                                       notice: pipNoticesOn ? model.visiblePipNotice : nil, onOffer: !canSuggest ? nil : askPip.map { ask in { message in
                        // One ID per offer, so a retry after an uncertain save reconciles instead of asking twice.
                        Task { if await ask(message, pipOfferID) { model.markPipOfferTapped(); pipOfferID = UUID() } }
                    } }, letter: pipNoticesOn && model.weeklyLetterInMorning ? model.weeklyLetter : nil,
                                       onLetter: { openLetter = model.weeklyLetter; model.markWeeklyLetterOpened() }) {
                        withAnimation(.snappy) { dismissedMorningDay = day.id.uuidString }
                    }
                }.transition(.opacity)
            } else if let lines = whatsNew.pending {
                Section {
                    WhatsNewCard(version: whatsNew.version, lines: lines) { withAnimation(.snappy) { whatsNew.markSeen() } }
                }.transition(.opacity)
            }
            Section {
                VStack(alignment: .leading, spacing: isShort ? 6 : 16) {
                    if let zones = model.pinnedZones {
                        // Beside the date, or under it when large text leaves no room.
                        ViewThatFits(in: .horizontal) {
                            HStack { summaryDate; Spacer(minLength: 8); pinnedZoneTag(zones) }
                            VStack(alignment: .leading, spacing: 0) { summaryDate; pinnedZoneTag(zones) }
                        }
                    } else { summaryDate }
                    if let day = model.activeDay {
                        intakeHero(totals: snapshot.todayTotals, day: day, items: snapshot.meals.filter(\.isSaved).flatMap(\.items))
                        if snapshot.activeGoal != nil, !isShort {
                            todayGoal(snapshot: snapshot, day: day)
                        }
                    } else {
                        intakeHero(totals: nutritionTotals([]).zeroIfEmpty, day: nil)
                    }
                }.diarySummaryCard(padding: isShort ? 12 : 20, verticalInset: isShort ? 4 : 8).duoScrollAnchor("summary", in: scrollMemory).diaryCardRow(verticalInset: isShort ? 4 : 8)
            }
            if !showsMorningCard, whatsNew.pending == nil, !updateCardHidden, update.showsCard(), let version = update.available {
                Section {
                    UpdateCard(version: version) { withAnimation(.snappy) { update.dismissCard(); updateCardHidden = true } }
                }.transition(.opacity)
            }
        } else {
            Section { Text("Choose a private local profile in Settings to open your diary.").foregroundStyle(Color.diarySecondary) }
        }
    }
    @ViewBuilder private var mealSections: some View {
        if model.readModel != nil {
            Section {
                if model.todaysMeals.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Label("Your first meal starts here", systemImage: "fork.knife").font(.headline)
                        Text("Snap a photo, or chat with Pip to describe it.").foregroundStyle(Color.diarySecondary)
                    }.diarySummaryCard()
                }
                ForEach(model.todaysMeals, id: \.id) { meal in
                    let justChanged = meal.id == changedMealID
                    NavigationLink(value: meal.id) { MealRow(meal: meal, prominent: true, model: model) }
                        .diarySummaryCard(padding: isShort ? 12 : 20, verticalInset: isShort ? 4 : 8)
                        .overlay { if justChanged { RoundedRectangle(cornerRadius: 24).inset(by: 8).stroke(Color.diaryAccent, lineWidth: 2) } }
                        .accessibilityIdentifier(justChanged ? "justChangedMeal" : "mealRow")
                        .accessibilityHint(justChanged ? "Just updated" : "") // A value here would hide MealRow's "Needs review".
                        .modifier(MealRowDeletion(meal: meal, model: model))
                        .duoScrollAnchor(meal.id.uuidString, in: scrollMemory)
                        .diaryCardRow(verticalInset: isShort ? 4 : 8)
                }
                .animation(reduceMotion ? nil : .snappy, value: changedMealID)
            } header: { DiarySectionHeader(title: "Meals") }
        }
    }
    @ViewBuilder private var trailingSections: some View {
        if let snapshot = model.readModel {
            // Short screens show what is left in the summary, so the goal's details wait below the meals.
            if let day = model.activeDay, snapshot.activeGoal == nil || isShort {
                Section { todayGoal(snapshot: snapshot, day: day).diarySummaryCard() }
            }
            Section {
                Button { showWeight = true } label: {
                    HStack {
                        Label { Text("Morning weight") } icon: { Image(systemName: "scalemass").foregroundStyle(Color.diaryWeight) }
                        Spacer()
                        if let entry = snapshot.weight {
                            Text("\(entry.value.formatted(.number.precision(.fractionLength(1)))) \(entry.shownUnit)").monospacedDigit()
                        } else { Text("Log weight").foregroundStyle(Color.diarySecondary) }
                    }.frame(minHeight: 44)
                }.accessibilityIdentifier("logWeight").diarySummaryCard().duoScrollAnchor("weight", in: scrollMemory).diaryCardRow()
            }
        }
    }
    private var currentRevisions: [UUID: Int] { Dictionary(uniqueKeysWithValues: model.todaysMeals.map { ($0.id, $0.revision) }) }
    private func todayList(@ViewBuilder _ content: () -> some View) -> some View {
        List { content() }
        .listStyle(.plain)
        .listRowSpacing(0)
        .listSectionSpacing(isShort ? 4 : 12)
        .contentMargins(.top, 0, for: .scrollContent)
        .environment(\.defaultMinListRowHeight, 56)
        .listRowInsets(EdgeInsets(top: isShort ? 4 : 8, leading: 20, bottom: isShort ? 4 : 8, trailing: 20))
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .scrollEdgeEffectStyle(.soft, for: .bottom)
        .scrollIndicatorsFlash(onAppear: true) // the action bar can hide the rest of the day; show it scrolls
        .duoRestoresScroll(scrollMemory)
    }
    @ViewBuilder private var captureActions: some View {
        if model.readModel != nil, !isLiveDay {
            VStack(spacing: isShort ? 0 : 8) {
                // One message above the buttons at a time.
                if let id = loggedMealID {
                    quickLogToast(id).padding(.bottom, isShort ? 8 : 0)
                } else if let loggedUsual, showsUsualToast {
                    usualLoggedToast(loggedUsual.meal, loggedUsual.receipt, at: loggedUsual.at).padding(.bottom, isShort ? 8 : 0)
                } else if let usual = offeredUsual {
                    if !typeSize.isAccessibilitySize { usualCard(usual).padding(.bottom, isShort ? 8 : 0) }
                } else {
                    // Inline, not a popover: a popover still closing left Today deaf to taps once the steps sheet was dismissed.
                    // No arrow: Snap It shares its row, so a centred arrow would point between two buttons.
                    TipView(snapItTip, arrowEdge: nil) { _ in snapItTip.invalidate(reason: .actionPerformed); showSnapItShortcuts = true }
                        .tipBackground(Color.diarySurface).tipViewStyle(SnapItTipStyle())
                }
                // Side by side keeps the bar short; stacked only when the labels no longer fit.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) { primaryCaptureActions }
                    VStack(spacing: 8) { primaryCaptureActions }
                }
                if !model.sampleMode {
                    // Logging is text and photos first; typed numbers stay a quiet link.
                    Button { showManualNutrition = true } label: {
                        Text("Add manually").font(.subheadline.weight(.medium)).foregroundStyle(Color.diaryAccent)
                            .frame(minWidth: 44, minHeight: 44).contentShape(.rect)
                    }
                        .dynamicTypeSize(...DynamicTypeSize.accessibility2)
                        .accessibilityHint("Opens a form to type in nutrition.")
                        .accessibilityIdentifier("addManually")
                }
            }
            .animation(reduceMotion ? nil : .default, value: loggedMealID)
            .animation(reduceMotion ? nil : .snappy, value: offeredUsual?.meal.id)
            .onReceive(Timer.publish(every: 60, on: .main, in: .common).autoconnect()) { clock = $0 }
            .task(id: loggedUsual?.receipt.operationKey) {
                guard loggedUsual != nil else { return }
                try? await Task.sleep(for: .seconds(UIAccessibility.isVoiceOverRunning ? 10 : 5))
                if !Task.isCancelled { withAnimation { loggedUsual = nil } }
            }
            .padding(.horizontal, 20).padding(.top, isShort ? 6 : 24).padding(.bottom, isShort ? 0 : 8)
            .frame(maxWidth: .infinity)
            // A bar, not an inset: the day fades in above the buttons so it reads as scrollable, while text never shows through them.
            .background {
                VStack(spacing: 0) {
                    LinearGradient(colors: [Color.diaryCanvas.opacity(0), Color.diaryCanvas], startPoint: .top, endPoint: .bottom).frame(height: 24)
                    Color.diaryCanvas
                }
            }
        }
    }
    private func quickLogToast(_ id: UUID) -> some View {
        loggedToast(detail: quickLogAnalyzing ? String(localized: "Analyzing your photo") : String(localized: "Analyzes when ChatGPT is connected"),
                    button: String(localized: "Add Note"), buttonID: "quickLogAddNote") { onAddQuickLogNote?(id) }
            .accessibilityIdentifier("quickLogToast")
    }
    private func usualLoggedToast(_ usual: UsualMeal, _ receipt: CoachReceipt, at: Date) -> some View {
        loggedToast(detail: String(localized: "\(usual.title) · \(usual.kcal) kcal"), button: String(localized: "Undo"), buttonID: "usualMealUndo") {
            // Undo lands where Log was, so the second half of a double tap must not take the meal back.
            guard Date().timeIntervalSince(at) > 1, let owner = model.readModel?.profile.id else { return }
            withAnimation { loggedUsual = nil } // first, so a second tap has nothing to undo
            Task { await model.change { try await model.store.undoCoachChange(operationKey: receipt.operationKey, expectedProfileID: owner) } }
        }
        .accessibilityIdentifier("usualMealToast")
    }
    private func logUsual(_ usual: UsualMeal) {
        Task {
            guard let receipt = await model.logUsualMeal(usual) else { return }
            withAnimation { loggedUsual = (usual, receipt, Date()) }
            AccessibilityNotification.Announcement(String(localized: "Meal logged")).post()
        }
    }
    private func loggedToast(detail: String, button: String, buttonID: String, action: @escaping () -> Void) -> some View {
        let icon = Image(systemName: "checkmark.circle.fill").foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
        let copy = VStack(alignment: .leading, spacing: 2) {
            Text("Meal logged").font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryText)
            Text(detail).font(.caption).foregroundStyle(Color.diarySecondary)
        }
        let trailing = Button(action: action) {
            Text(button).font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryAccent)
                .frame(minWidth: 44, minHeight: 44).contentShape(.rect)
        }.accessibilityIdentifier(buttonID)
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) { icon; copy.fixedSize(); Spacer(minLength: 8); trailing.fixedSize() }
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline, spacing: 12) { icon; copy }
                trailing
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.leading, 16).padding(.trailing, 12).padding(.vertical, 6)
        // Solid, not glass: the toast sits over busy meal rows and must stay readable.
        .background(Color.diarySurface, in: .rect(cornerRadius: 28, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 28, style: .continuous).strokeBorder(Color.diaryRule))
        .shadow(color: .black.opacity(0.15), radius: 12, y: 4)
        .dynamicTypeSize(...DynamicTypeSize.accessibility2) // the bar must leave room for the day
        .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
        .accessibilityElement(children: .contain)
    }
    @ViewBuilder private var primaryCaptureActions: some View {
        // Reuses the Shortcuts camera; disabled when it couldn't open now, so a tap never fires later.
        DiaryCaptureAction { QuickLogRequest.shared.pending = true }
            .disabled(model.selection == nil || model.isChangingProfile)
        if model.sampleMode { DiaryManualAction(title: "Log meal", systemImage: "plus.circle.fill", identifier: "logMeal") { showComposer = true } }
        else { // shortcut: sample mode keeps MealComposerView because Coach has no sample analyzer, delete when sample mode goes or Coach gains one
            DiaryManualAction(title: "Chat with Pip", systemImage: "bubble.left.fill", identifier: "logMeal") {
                if let selection = model.selection { openChat(nil, expectedSelection: selection) }
            }
            .disabled(model.selection == nil || model.isChangingProfile)
            .dynamicTypeSize(...DynamicTypeSize.accessibility2) // the bar must leave room for the day
            .accessibilityHint("Opens a chat where you can add photos and notes.")
        }
    }
    var body: some View {
        Group {
            if isWide {
                DuoSplit {
                    todayList { leadingSections; trailingSections }.accessibilityIdentifier("todaySummaryColumn")
                } secondary: {
                    todayList { mealSections }
                        .accessibilityIdentifier("todayMealsColumn")
                        .safeAreaBar(edge: .bottom) { captureActions }
                }
            } else if isLiveDay {
                // Meals first, so the meal Coach just changed shows above the keyboard.
                todayList { mealSections; leadingSections; trailingSections }
            } else {
                todayList { leadingSections; mealSections; trailingSections }
                    .safeAreaBar(edge: .bottom) { captureActions }
            }
        }
        .onChange(of: isWide) { scrollMemory.layoutChanged(order: scrollOrder) }
        .background { Color.clear.onGeometryChange(for: CGFloat.self, of: \.size.height) { windowHeight = $0 }.ignoresSafeArea() }
        .task(id: isLiveDay ? currentRevisions : nil) {
            guard isLiveDay else { return }
            let changed = DuoLayout.changedMeal(previous: mealRevisions, current: currentRevisions)
            mealRevisions = currentRevisions
            // Set even when nil: a cancelled wait below never cleared the last highlight.
            changedMealID = changed
            guard changed != nil, (try? await Task.sleep(for: .seconds(3))) != nil else { return }
            changedMealID = nil
        }
        .navigationDestination(for: UUID.self) {
            MealDetailView(model: model, mealID: $0)
                .onAppear { showingDetail = true; reportCompanionContext() }
                .onDisappear { showingDetail = false; reportCompanionContext() }
        }
        .navigationTitle("Today")
        .toolbarTitleDisplayMode(.inlineLarge)
        .sheet(isPresented: $showComposer) { MealComposerView(model: model, onSaved: { savedMealID = $0 }) }
        .sheet(isPresented: $showManualNutrition, onDismiss: {
            // The camera opens only once the form has gone, so the two never stack.
            if snapAfterManual { snapAfterManual = false; QuickLogRequest.shared.pending = true }
        }) {
            ManualNutritionView(model: model, askPip: askPip, onSnapIt: { snapAfterManual = true; showManualNutrition = false }) { savedMealID = $0 }
        }
        .task(id: "\(model.activeDay?.id.uuidString ?? "")\(model.changeGeneration)") {
            // Coach may move the saved meal to the night before; keep its receipt readable once it leaves today.
            if let savedMealID, model.readModel?.meals.contains(where: { $0.id == savedMealID }) == false { await model.loadMeal(savedMealID) }
        }
        // The letter shows here only inside the morning card, so nothing is read on a day with meals or with the card closed.
        .task(id: "\(surfaceVisible && showsMorningCard)\(model.activeDay?.id.uuidString ?? "")\(model.changeGeneration)\(pipNoticesOn)") {
            if surfaceVisible, showsMorningCard { await model.loadWeeklyLetter(morning: true) }
        }
        .onChange(of: model.readModel?.profile.id) { _, _ in savedMealID = nil; openLetter = nil }
        .sheet(item: $openLetter) { WeeklyLetterSheet(letter: $0) }
        .sheet(isPresented: $showWeight) { MorningWeightEditorView(model: model) }
        .sheet(isPresented: $showGoals) { GoalEditorView(model: model) }
        .sheet(isPresented: $showSnapItShortcuts) { SnapItShortcutsView() }
        .onAppear { surfaceVisible = true; reportCompanionContext() }
        .onDisappear { surfaceVisible = false; reportCompanionContext() }
        .onChange(of: [companionVisible, showComposer, showManualNutrition, showWeight, showGoals, showingDetail]) { _, _ in reportCompanionContext() }
    }

    /// A meal logged after midnight that counts for the waking day before: before the cutoff, or because Coach judged it late-night food.
    private func lateMealDay(_ meal: MealReadModel) -> TrackingDay? {
        guard let day = model.day(meal.dayID), day.localDate < diaryDateLabel(meal.capturedAt, zone: day.timeZoneID) else { return nil }
        return day
    }
    private func moveToCalendarDay(_ meal: MealReadModel) async {
        guard let owner = model.readModel?.profile.id else { return }
        await model.change {
            // Starting before the cutoff opens the calendar date, because the waking day is already active.
            let day = try await model.store.startDay(at: Date(), expectedProfileID: owner)
            try await model.store.moveMeal(meal.id, to: day.id, expectedRevision: meal.revision, expectedDayID: meal.dayID, expectedProfileID: owner)
        }
    }
    private var covered: Bool { showComposer || showManualNutrition || showWeight || showGoals || showingDetail }
    private func reportCompanionContext() {
        // Foreground capture is covered by its sheet. Background persistence is not a character action.
        onCompanionContextChanged(CompanionContext(surface: .today, isTyping: false,
            isProcessing: false, needsRecovery: false,
            playback: surfaceVisible && companionVisible && !covered ? .animated : .hidden))
    }
    private var summaryDate: some View {
        Menu {
            // No confirmation: a repeated start reuses the open day, and meals can be moved back.
            Button("Start new day", systemImage: "sunrise") {
                guard let owner = model.readModel?.profile.id else { return }
                Task { await model.change { _ = try await model.store.startDay(expectedProfileID: owner) } }
            }.accessibilityIdentifier("startNewDay")
        } label: {
            HStack(spacing: 6) {
                Text(displayDate).font(.subheadline)
                Image(systemName: "chevron.down").font(.caption2.weight(.semibold))
            }.foregroundStyle(Color.diarySecondary).frame(minHeight: 44)
        }.accessibilityLabel("Day actions, \(displayDate)").accessibilityIdentifier("todayDayActions")
    }
    private func pinnedZoneTag(_ zones: (profile: String, device: String)) -> some View {
        Button { choosingZone = true } label: {
            HStack(spacing: 4) {
                Text("\(TimeZoneSync.city(zones.profile)) time").font(.subheadline)
                Image(systemName: "chevron.forward").font(.caption2.weight(.semibold)).accessibilityHidden(true)
            }.foregroundStyle(Color.diaryAccent).frame(minHeight: 44)
        }
        .accessibilityIdentifier("pinnedZoneTag")
        .confirmationDialog("Time zone", isPresented: $choosingZone, titleVisibility: .visible) {
            Button("Use \(TimeZoneSync.city(zones.device)) time") { Task { await model.useDeviceTimeZone() } }
        } message: { Text("Your diary stays on \(TimeZoneSync.city(zones.profile)) time until you switch.") }
    }
    private var displayDate: String {
        guard let value = model.activeDay?.localDate else { return String(localized: "Your waking day") }
        let parts = value.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3, let date = Calendar.gregorianUTC.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12)) else { return value }
        return date.formatted(Date.FormatStyle(calendar: .gregorianUTC, timeZone: .gmt).weekday(.wide).month(.wide).day())
    }
    /// Beside Coach his own Pip is right there and the one rig is his, so a second, still Pip is left out.
    @ViewBuilder private var companionArt: some View {
        if !isLiveDay { companion }
    }
    private var companion: some View {
        // 186 keeps the hero's old height; taller pushes the first meal row under the floating Log meal bar.
        CompanionView(presentation: companionOutput, darkMode: colorScheme == .dark,
                      size: typeSize.isAccessibilitySize ? (isShort ? 68 : 144) : isShort ? 120 : 186, runtime: companionRuntime, onTouch: onCompanionTouch)
            .onScrollVisibilityChange(threshold: 0.5) { visible in
                companionVisible = visible; reportCompanionContext()
            }
    }
    /// Flips Today and the meal screens between portions and exact grams; it never changes the plan.
    @ViewBuilder private var portionSwitch: some View {
        if dayPlan != nil { PortionSwitch(showGrams: $showGrams) }
    }

    @ViewBuilder private func intakeHero(totals: NutritionTotals, day: TrackingDay?, items: [FoodItem] = []) -> some View {
        let used = dayPlan.flatMap { showGrams ? nil : Portions.used(items, sizes: $0.sizes) }
        let left = isShort && day != nil ? model.readModel.flatMap(leftToday) : nil
        TodayIntakeHero(totals: totals, hasDay: day != nil, isShort: isShort, leftToday: left,
                        used: used, budget: dayPlan?.budget, animateNumeric: companionOutput.playback == .animated,
                        companionArt: companionArt, portionSwitch: portionSwitch)
    }

    @ViewBuilder private func todayGoal(snapshot: DiaryReadModel, day: TrackingDay) -> some View {
        let report = ProgressAnalytics.daily(readModel: snapshot), covered = ExerciseCredit.daily(snapshot.workouts).coveredBy
        if let target = report.goal?.targets.kcal {
            VStack(alignment: .leading, spacing: 8) {
                ViewThatFits(in: .horizontal) {
                    HStack {
                        Text("\(target.formatted(.number.precision(.fractionLength(0)))) kcal goal")
                        Spacer(minLength: 12)
                        remaining(report.remainingFromRecorded.kcal)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(target.formatted(.number.precision(.fractionLength(0)))) kcal goal")
                        remaining(report.remainingFromRecorded.kcal)
                    }
                }.font(.subheadline).monospacedDigit()
                if let recorded = report.foodTotals?.kcal, target > 0 {
                    ProgressView(value: min(recorded / target, 1))
                        .accessibilityLabel("Recorded intake toward your goal")
                        .accessibilityValue("\(recorded.formatted(.number.precision(.fractionLength(0)))) of \(target.formatted(.number.precision(.fractionLength(0)))) kilocalories")
                }
                if report.goal?.exerciseCreditEnabled == true, let adjusted = report.exerciseAdjustedKcalRemaining {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Exercise-adjusted remaining: \(adjusted.formatted(.number.precision(.fractionLength(0)))) kcal")
                        if let health = report.healthBurnKcal, health > 0 {
                            Text("Includes \(health.formatted(.number.precision(.fractionLength(0)))) kcal from Apple Health")
                        }
                        if report.uncountedWorkoutCount > 0 {
                            Text("\(report.uncountedWorkoutCount) workouts without calories")
                        }
                    }
                    .font(.caption).foregroundStyle(Color.diarySecondary)
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("todayHealthCredit")
                }
                ForEach(snapshot.workouts.filter { covered[$0.id] != nil }) { workout in
                    WorkoutOverlapWarning(model: model, workout: workout, coveredBy: covered[workout.id]!)
                }
            }.accessibilityIdentifier("todayGoalSummary")
        } else {
            Button { showGoals = true } label: {
                Label(report.goal == nil ? "Set a goal" : "Edit goals", systemImage: "target").font(.subheadline).frame(minHeight: 44)
            }.accessibilityIdentifier("todayGoalSummary")
        }
    }

    @ViewBuilder private func remaining(_ value: Double?) -> some View {
        if let value {
            let amount = abs(value).formatted(.number.precision(.fractionLength(0)))
            value < 0 ? Text("\(amount) above goal", comment: "Calories eaten past the day's goal, on Today") : Text("\(amount) to goal", comment: "Calories left before the day's goal, on Today")
        } else { Text("Not estimated yet").foregroundStyle(Color.diarySecondary) }
    }
}

private extension View {
    /// An inset, not an overlay: each tab makes room above its tab bar, so no control sits under the toast.
    func zoneToastInset(model: DiaryViewModel, toast: @escaping (TimeZoneSwitch) -> some View) -> some View {
        safeAreaInset(edge: .bottom) { if let notice = model.timeZoneNotice { toast(notice) } }
            .animation(.default, value: model.timeZoneNotice)
    }
}

/// Today's intake hero; keeps remaining energy and protein visible and wrapping on short screens even at accessibility text sizes.
struct TodayIntakeHero<CompanionArt: View, PortionToggle: View>: View {
    let totals: NutritionTotals
    let hasDay: Bool
    let isShort: Bool
    let leftToday: String?
    let used: PortionValues?
    let budget: PortionValues?
    let animateNumeric: Bool
    let companionArt: CompanionArt
    let portionSwitch: PortionToggle
    @Environment(\.dynamicTypeSize) private var typeSize

    @ViewBuilder private var leftLine: some View {
        if isShort, hasDay, let leftToday {
            Text(leftToday)
                .font(.footnote.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(Color.diaryAccent)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("todayLeft")
        }
    }

    var body: some View {
        if typeSize.isAccessibilitySize {
            companionArt
            leftLine
            portionSwitch
            NutritionSummary(totals: totals, used: used, budget: budget)
        } else {
            HStack(alignment: .center, spacing: 8) {
                companionArt
                VStack(alignment: .leading, spacing: isShort ? 4 : 16) {
                    if isShort {
                        // One baseline keeps the hero compact on the closed Duo so the first meal clears the capture bar.
                        HStack(alignment: .firstTextBaseline, spacing: 5) {
                            Text(totals.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—")
                                .font(.system(size: 36, weight: .bold)).tracking(-1.5).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)
                                .foregroundStyle(Color.diaryText)
                                .contentTransition(.numericText())
                                .animation(animateNumeric ? .snappy(duration: MivuMotion.numeric) : nil, value: totals.kcal)
                            Text("kcal recorded").font(.footnote).foregroundStyle(Color.diarySecondary).lineLimit(1)
                        }
                    } else {
                        VStack(alignment: .leading, spacing: 0) {
                            Text(totals.kcal.map { $0.formatted(.number.precision(.fractionLength(0))) } ?? "—")
                                .font(.system(size: 52, weight: .bold)).tracking(-2).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)
                                .foregroundStyle(Color.diaryText)
                                .contentTransition(.numericText())
                                .animation(animateNumeric ? .snappy(duration: MivuMotion.numeric) : nil, value: totals.kcal)
                            Text("kcal recorded").font(.subheadline).foregroundStyle(Color.diaryText)
                        }
                    }
                    leftLine
                    if !hasDay { Text("No meals recorded").font(.caption).foregroundStyle(Color.diarySecondary) }
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
            portionSwitch
            if let used { PortionTiles(used: used, budget: budget) }
            else { DiaryMacroRow(protein: totals.protein, carbs: totals.carbs, fat: totals.fat) }
            if totals.unknownItemCount > 0 {
                Text("Some nutrients are unknown. Recorded totals may be incomplete.")
                    .font(.caption).foregroundStyle(Color.diarySecondary)
            }
        }
    }
}

/// Energy and protein still to go today, as Today's goal card counts them; nil without a goal.
func leftToday(_ snapshot: DiaryReadModel) -> String? {
    guard snapshot.activeGoal != nil else { return nil }
    let left = ProgressAnalytics.daily(readModel: snapshot).remainingFromRecorded
    func amount(_ value: Double) -> String { abs(value).formatted(.number.precision(.fractionLength(0))) }
    let parts = [left.kcal.map { $0 < 0 ? String(localized: "\(amount($0)) kcal over", comment: "Calories eaten past today's goal, in the compact summary") : String(localized: "\(amount($0)) kcal left", comment: "Calories still to go before today's goal, in the compact summary") },
                 left.protein.map { $0 < 0 ? String(localized: "\(amount($0)) g protein over") : String(localized: "\(amount($0)) g protein left") }]
    let shown = parts.compactMap { $0 }
    return shown.isEmpty ? nil : shown.joined(separator: " · ")
}
