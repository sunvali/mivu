import AVFoundation
import SwiftUI

struct CoachView: View {
    @Bindable var coach: CoachViewModel
    let companionOutput: CompanionOutput
    let companionRuntime: CompanionRuntime
    let onCompanionContextChanged: (CompanionContext) -> Void
    var onCompanionTouch: (CompanionTouch) -> Void = { _ in }
    var navigationRequest: CoachNavigationRequest? = nil
    var onNavigationConsumed: (UUID) -> Void = { _ in }
    var openHistory: () -> Void = {}
    var openToday: () -> Void = {}
    /// Shared with the side pane: sideways it shows this beside the chat, upright it is pushed over the chat.
    @Binding var pane: CoachPane?
    /// True while the chat takes the whole sideways screen and the side pane is put away.
    @Binding var chatExpanded: Bool
    /// Keeps the directly opened meal's food editor above the Coach split; nested pushes keep their own.
    var foodEditor: FoodItemEditHost? = nil
    let openDestination: (CoachDestination) -> Void
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var surfaceVisible = false
    @State private var showingDetail = false
    @State private var showPhotos = false
    @State private var reportContext: FeedbackContext?
    @State private var sentWithPhotos = false
    @State private var composerHeight: CGFloat = 0
    @State private var textWidth: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.isWideLayout) private var isWide
    @Environment(\.duoPosture) private var posture
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var scenePhase
    @State private var voice = CoachVoiceInput()
    /// Languages the mic can listen in, and this session's choice; each launch starts in the app language.
    @State private var voiceLanguages: [Locale] = []
    @State private var voiceLanguage: Locale?
    @State private var cameraPresentationID: UUID?
    @State private var retakingPhotoID: UUID?
    @State private var restoreKeyboard = false
    @State private var refreshViewport: (@MainActor () -> Void)?
    @State private var requestAccessibilityPage: CoachTimelineView.AccessibilityPageRequest?
    @State private var diagnostics = CoachTimelineDiagnostics()
    @AppStorage("morningCardDismissedDay") private var dismissedMorningDay = ""
    @AppStorage("morningWeightSkippedDay") private var skippedWeightDay = ""
    @AppStorage("coachSuggestionsEnabled", store: DiaryLaunch.defaults) private var suggestionsEnabled = true
    @AppStorage("coachSuggestionsCollapsed", store: DiaryLaunch.defaults) private var suggestionsCollapsed = false
    /// Comma-joined chip IDs the person chose to hide.
    @AppStorage("coachHiddenSuggestions", store: DiaryLaunch.defaults) private var hiddenSuggestions = ""
    /// Read here so turning Pip's observations off in Settings redraws Coach at once.
    @AppStorage(PipNoticeStore.enabledKey, store: DiaryLaunch.defaults) private var pipNoticesOn = true
    /// Coach visits left on which Pip still mentions swipe-to-reply; zero once the user has replied.
    @AppStorage("coachReplyTipLeft", store: DiaryLaunch.defaults) private var replyTipLeft = 3
    @State private var replyTip: Bool?
    @State private var replyTipSeen = false
    @State private var clock = Date()
    @State private var windowHeight: CGFloat = 0
    @State private var promptsOverflow = false
    @State private var fillTaps = 0
    @State private var sendTaps = 0
    @FocusState private var editing: Bool
    /// When typing last stopped: moving the composer to or from the flat half drops focus, and this brings it back.
    @State private var stoppedTypingAt: Date?
    @ScaledMetric(relativeTo: .subheadline) private var dayRowHeight: CGFloat = 36
    /// Upright, a record or day is pushed over the chat. Progress keeps its own tab there, and sideways
    /// the pane shows everything, so leaving upright must not clear what the pane will show.
    /// A cleared push only clears the pane once the record was on screen: a pop from before a fold or turn can land late.
    private var pushed: Binding<CoachPane?> {
        Binding(get: { isWide || pane == .progress ? nil : pane }, set: { if $0 == nil, !isWide, showingDetail { pane = nil } })
    }

    private struct ReceiptRefreshKey: Equatable {
        var selection: DiarySelectionOwnership?
        var timelineRevision: Int?
        var diaryGeneration: UInt64
    }
    private var receiptRefreshKey: ReceiptRefreshKey {
        ReceiptRefreshKey(selection: coach.diary.selection, timelineRevision: coach.timeline?.revision,
            diaryGeneration: coach.diary.changeGeneration)
    }

    private var atTable: Bool { posture == .table && coach.diary.readModel != nil }
    private var conversationInset: CGFloat { atTable ? 0 : composerHeight }
    private var composerStack: some View {
        VStack(spacing: 8) { AnyView(modelNoticeBar); queuedSiri; AnyView(composer) }.fixedSize(horizontal: false, vertical: true)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.2), value: coach.connection.modelNotice)
    }
    private var conversation: some View {
        VStack(spacing: 0) {
            if let timeline = coach.timeline, coach.diary.readModel != nil {
                #if DEBUG
                if DiaryLaunch.isCoachHistoryFixture { diagnosticControls }
                #endif
                CoachTimelineView(timeline: timeline, rows: timelineRows(timeline), diagnostics: fixtureDiagnostics,
                    jumpToLatest: jumpToLatestAction(timeline), bottomInset: conversationInset, onViewportRefreshReady: { refreshViewport = $0 },
                    onAccessibilityPageRequestReady: { requestAccessibilityPage = $0 },
                    onReply: { turn in reply(to: turn, fromPip: turn.assistantText != nil) },
                    dismissKeyboard: editing ? { editing = false } : nil) { row in
                    AnyView(timelineContent(row))
                }
                .dynamicTypeSize(diagnostics.largeText ? .accessibility2 : typeSize)
                .overlay {
                    if timeline.exchanges.isEmpty, timeline.error == nil {
                        // A short window (the closed Duo sideways with the keyboard up) hides it rather than drawing it over the day row, the bar or Pip.
                        // Plain views: a hidden ContentUnavailableView ignored accessibilityHidden and stayed in VoiceOver.
                        ShownIfItFits {
                            VStack(spacing: 8) {
                                Image(systemName: "text.bubble").font(.largeTitle).foregroundStyle(Color.diarySecondary).padding(.bottom, 8).accessibilityHidden(true)
                                Text("What would you like to record?").font(.headline).accessibilityAddTraits(.isHeader)
                                Text("Describe a meal, add a photo, or record a weigh-in or workout. You can review and correct every estimate. Coach gives estimates, not medical advice.")
                                    .foregroundStyle(Color.diarySecondary)
                            }
                            .multilineTextAlignment(.center).padding(.horizontal, 32)
                        }
                        .allowsHitTesting(false).padding(.top, dayRowHeight).padding(.bottom, conversationInset)
                    }
                }
                .overlay(alignment: .top) { edge(.earlier, timeline: timeline) }
                .overlay(alignment: .bottom) { edge(.later, timeline: timeline).padding(.bottom, conversationInset) }
            } else if coach.diary.readModel == nil {
                ContentUnavailableView("Choose your diary", systemImage: "person.crop.circle", description: Text("Open Settings to choose a private local profile."))
            } else { ProgressView("Loading conversation").frame(maxWidth: .infinity, maxHeight: .infinity) }
        }
    }

    var body: some View {
        // Propped on a table, the conversation keeps the standing half and the controls move to the flat half.
        DuoSplit(axis: .vertical, showsSecondary: atTable, followsCrease: !editing) {
            conversation
                // At the kitchen table, the meal being made and what is left today stand above Pip's latest reply.
                .safeAreaInset(edge: .top, spacing: 0) {
                    if atTable, !editing, kitchenMeal != nil || kitchenNutrition != nil { AnyView(kitchenSummary) }
                }
                // The conversation scrolls behind Pip and the composer; the table insets its content by the composer's height.
                .overlay(alignment: .bottom) {
                    if coach.diary.readModel != nil, !atTable {
                        composerStack.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { composerHeight = $0 }
                    }
                }
        } secondary: {
            // Accessibility text can make the controls taller than the flat half: there they scroll rather than spill over the crease.
            if typeSize.isAccessibilitySize {
                ScrollView { tableControls }.defaultScrollAnchor(.bottom).scrollBounceBehavior(.basedOnSize)
                    .accessibilityIdentifier("coachTableControls")
            } else {
                tableControls.frame(minHeight: 0, maxHeight: .infinity, alignment: .bottom)
            }
        }
        // Also behind the keyboard: on the Duo it can sit lower than the inset it reports, leaving a bare window band.
        .background { Color.diaryCanvas.ignoresSafeArea() }
        .navigationTitle("Coach").toolbarTitleDisplayMode(.inlineLarge)
        .toolbar {
            // The large title itself cannot open a menu, so the model sits under it as its own control.
            if !modelSubtitle.isEmpty { ToolbarItem(placement: .largeSubtitle) { AnyView(modelControl) } }
            ToolbarItem(placement: .topBarLeading) {
                Button("Chat history", systemImage: "clock.arrow.circlepath", action: openHistory)
                    .frame(minWidth: 44, minHeight: 44).accessibilityIdentifier("coachHistory")
                    .accessibilityActions {
                        if let timeline = coach.timeline {
                            accessibilityPageAction(.earlier, timeline: timeline)
                            accessibilityPageAction(.later, timeline: timeline)
                        }
                    }
            }
            // Expanded, this view is told it is not wide (see `DuoBeside`), so the flag keeps the control in reach.
            if (isWide && posture == .flat) || chatExpanded {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(chatExpanded ? String(localized: "Show side by side") : String(localized: "Expand chat"),
                           systemImage: chatExpanded ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right") {
                        // What the pane held is put away with it; otherwise it would be pushed over the chat being expanded.
                        if !chatExpanded { pane = nil }
                        withAnimation(reduceMotion ? nil : .smooth(duration: 0.35)) { chatExpanded.toggle() }
                    }
                        .frame(minWidth: 44, minHeight: 44).accessibilityIdentifier("coachExpand")
                }
            }
        }
        .navigationDestination(item: pushed) { record in
            Group {
                switch record {
                case .meal(let id): MealDetailView(model: coach.diary, mealID: id).environment(\.foodItemEditHost, foodEditor)
                case .workout(let id): WorkoutDetailView(model: coach.diary, sessionID: id)
                case .day(let date): HistoryView(model: coach.diary, startDate: date)
                case .progress: EmptyView()
                }
            }
            .onAppear { showingDetail = true; reportCompanionContext() }
        }
        // A day also disappears when it pushes a meal. Keep the push active until
        // the route clears or moves sideways, so Back can pop both levels at once.
        .onChange(of: pushed.wrappedValue) { _, destination in
            if destination == nil { showingDetail = false }
        }
        .sheet(item: $reportContext) { context in
            NavigationStack {
                FeedbackView(kind: .bug, context: context)
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { reportContext = nil } } }
            }
        }
        .fullScreenCover(isPresented: $showPhotos, onDismiss: {
            if let id = cameraPresentationID { Task { try? await coach.attachmentDraft.endPresentation(id) } }
            cameraPresentationID = nil; retakingPhotoID = nil
            if restoreKeyboard, coach.diary.selection == coach.attachmentDraft.ownership { editing = true }
            restoreKeyboard = false
        }) {
            if let id = cameraPresentationID {
                CoachCameraView(draft: coach.attachmentDraft, presentationID: id, retaking: retakingPhotoID)
            }
        }
        .sensoryFeedback(.success, trigger: coach.captureReceipt)
        .onAppear {
            surfaceVisible = true; coach.synchronizeDraftOwnership(); reportCompanionContext()
            #if DEBUG
            if DiaryLaunch.isCoachHistoryFixture {
                let diagnosticCoach = coach
                diagnostics.navigationSnapshot = { [weak diagnosticCoach] in diagnosticCoach?.historyNavigationSnapshot ?? [:] }
                diagnostics.focusReplyAction = {
                    guard let owner = coach.diary.selection else { return nil }
                    let reply = "Off-viewport asynchronous reply completed."
                    do {
                        try await coach.diary.store.completeCoachTurn(turnID: CoachUITestInference.historyID(140), assistantText: reply, expectedProfileID: owner.identity.profileID)
                        return reply
                    } catch { return nil }
                }
            }
            #endif
        }
        // Offered once per visit, when there are messages to reply to. A visit is spent only when Pip is free to say it,
        // never behind a status or error line. VoiceOver replies from the message's actions instead.
        .onChange(of: canTeachReply && pipLine(tip: true) == PipLine.replyTip, initial: true) { _, free in
            guard free, replyTip == nil, replyTipLeft > 0,
                  !DiaryLaunch.isUITest || CommandLine.arguments.contains("--coach-reply-tip") else { return }
            replyTip = true
        }
        // A visit counts once the tip has been on screen long enough to read, not when Coach was only passed through.
        .task(id: pipLine == PipLine.replyTip) {
            guard pipLine == PipLine.replyTip, !replyTipSeen, (try? await Task.sleep(for: .seconds(1.5))) != nil else { return }
            replyTipSeen = true; replyTipLeft -= 1
        }
        .onChange(of: coach.isSending) { _, sending in if sending, replyTip == true { replyTip = false } }
        .task(id: coach.diary.selection) { await coach.connectTimeline() }
        .task(id: receiptRefreshKey) { await coach.refreshLinks() }
        .task(id: navigationRequest?.requestID) {
            guard let request = navigationRequest else { return }
            guard await coach.follow(request) else { return }
            // The quote goes first: startReply refuses a composer that already has text.
            if let reply = request.reply, !Task.isCancelled, coach.startReply(reply) { editing = true }
            if let draft = request.draft, !Task.isCancelled { coach.prefill(draft) }
            guard !Task.isCancelled, navigationRequest?.requestID == request.requestID else { return }
            onNavigationConsumed(request.requestID)
        }
        .onDisappear { surfaceVisible = false; diagnostics.stop(); stopListening(); reportCompanionContext() }
        .onChange(of: answersPipOffer, initial: true) { _, answered in if answered { coach.diary.markPipOfferTapped() } }
        .onChange(of: coach.captureReceipt) { _, id in
            if let id, fixtureDiagnostics != nil { diagnostics.expectReply(id, alreadyCompleted: coach.historyFixtureLatest?.id == id && coach.historyFixtureLatest?.state == .completed && coach.historyFixtureLatest?.assistantText != nil) }
        }
        .onChange(of: coach.historyFixtureLatest) { _, turn in
            if let turn, turn.state == .completed, turn.assistantText != nil { diagnostics.replyDidComplete(turn.id) }
        }
        .onReceive(NotificationCenter.default.publisher(for: .coachThumbnailDidPublish)) { event in
            if let id = event.userInfo?["photoID"] as? UUID { diagnostics.thumbnailDidPublish(id) }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIAccessibility.elementFocusedNotification)) { event in
            diagnostics.observeFocusNotification(event)
        }
        .onChange(of: [editing, showPhotos, showingDetail, companionProcessing, companionRecovery, listening]) { _, _ in reportCompanionContext() }
        .onChange(of: editing) { _, typing in if typing { stopListening() }; stoppedTypingAt = typing ? nil : .now } // typed edits must not be overwritten by later speech
        // Folding to or from the table moves the field between halves; the keyboard follows it rather than closing.
        .onChange(of: atTable) {
            guard editing || stoppedTypingAt.map({ Date.now.timeIntervalSince($0) < 0.5 }) == true else { return }
            Task { try? await Task.sleep(for: .milliseconds(150)); editing = true }
        }
        // Only background stops listening: permission alerts briefly make the scene inactive.
        .onChange(of: scenePhase) { _, phase in if phase == .background { stopListening() } }
        .onReceive(NotificationCenter.default.publisher(for: AVAudioSession.interruptionNotification)) { _ in stopListening() }
        // A route change (headphones, Bluetooth) stops the audio engine underneath us.
        .onReceive(NotificationCenter.default.publisher(for: .AVAudioEngineConfigurationChange)) { _ in stopListening() }
        .sensoryFeedback(trigger: listening) { _, on in on ? .start : .stop }
        .onChange(of: caretSignal) { _, _ in reportCompanionContext() }
        .onChange(of: coach.diary.selection) { _, _ in
            coach.synchronizeDraftOwnership(); restoreKeyboard = false; showPhotos = false; editing = false; pane = nil
            stopListening()
        }
        // Quick prompts follow the diary and the clock.
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(60)); clock = .now
            }
        }
        .onChange(of: scenePhase) { _, phase in if phase == .active { clock = .now } }
        // The whole window, keyboard included: a short one (the closed Duo) keeps the row to two chips.
        .background { Color.clear.onGeometryChange(for: CGFloat.self, of: \.size.height) { windowHeight = $0 }.ignoresSafeArea() }
        .sensoryFeedback(.selection, trigger: fillTaps)
        .sensoryFeedback(.impact(weight: .light), trigger: sendTaps)
    }

    @ViewBuilder private func accessibilityPageAction(_ direction: CoachPageDirection, timeline: CoachTimelineViewModel) -> some View {
        switch timeline.window.edgeState(direction) {
        case .available:
            Button(direction == .earlier ? String(localized: "Load earlier messages") : String(localized: "Load later messages")) {
                _ = requestAccessibilityPage?(direction)
            }
        case .failed:
            Button(direction == .earlier ? String(localized: "Retry earlier messages") : String(localized: "Retry later messages")) {
                _ = requestAccessibilityPage?(direction)
            }
        case .loading, .exhausted: EmptyView()
        }
    }
    private func jumpToLatestAction(_ timeline: CoachTimelineViewModel) -> (@MainActor @Sendable () -> Void)? {
        guard showsLatestAction(timeline) else { return nil }
        let action: @MainActor @Sendable () -> Void = { _ = Task { await timeline.jumpToLatest() } }
        return action
    }
    private func showsLatestAction(_ timeline: CoachTimelineViewModel) -> Bool {
        if case .latest = timeline.window.viewport { return timeline.window.pages.last?.hasLater == true }
        return true
    }
    private var fixtureDiagnostics: CoachTimelineDiagnostics? {
        #if DEBUG
        DiaryLaunch.isCoachHistoryFixture ? diagnostics : nil
        #else
        nil
        #endif
    }
    #if DEBUG
    private var diagnosticControls: some View {
        VStack(spacing: 0) {
            if CoachCorrectionUITestFixture.isEnabled { CoachCorrectionFixtureControls(coach: coach) }
            HStack {
                Button("Earlier", action: diagnostics.earlier).accessibilityIdentifier("historyMeasureEarlier")
                Button("Later", action: diagnostics.later).accessibilityIdentifier("historyMeasureLater")
                Button("Start") { diagnostics.reveal(false) }.accessibilityIdentifier("historyMeasureStart")
                Button("End") { diagnostics.reveal(true) }.accessibilityIdentifier("historyMeasureEnd")
                Button("Text", action: diagnostics.reflow).accessibilityIdentifier("historyMeasureType")
                Button("Photo row", action: diagnostics.revealPhoto).accessibilityIdentifier("historyMeasurePhotoRow")
                Button("Photo") { diagnostics.beginPhoto(); Task { await CoachHistoryPhotoGate.shared.release() } }
                    .accessibilityIdentifier("historyMeasurePhoto")
                Button("Focus", action: diagnostics.armFocus).accessibilityIdentifier("historyMeasureFocus")
            }.buttonStyle(.borderless).font(.caption).frame(minHeight: 44)
            Text("Fixture facts").font(.caption2).accessibilityIdentifier("historyFixtureFacts").accessibilityValue(coach.historyFixtureFacts)
            Text("Measurements").font(.caption2).accessibilityIdentifier("historyMetrics").accessibilityValue(diagnostics.metrics)
        }
    }
    #endif
    private func navigationError(_ value: CoachQueryError?) -> String {
        switch value {
        case .noChatForDay: String(localized: "No conversation for this diary day.")
        case .missingTurn: String(localized: "This source message is unavailable.")
        default: String(localized: "Could not load this conversation. Try again.")
        }
    }
    @ViewBuilder private func edge(_ direction: CoachPageDirection, timeline: CoachTimelineViewModel) -> some View {
        switch timeline.window.edgeState(direction) {
        case .loading:
            ProgressView(direction == .earlier ? String(localized: "Loading earlier messages") : String(localized: "Loading later messages"))
                .font(.subheadline).padding(.vertical, 4).allowsHitTesting(false)
        case .failed:
            Button(direction == .earlier ? String(localized: "Retry earlier messages") : String(localized: "Retry later messages")) {
                refreshViewport?()
                if direction == .earlier { timeline.loadEarlier(anchor: timeline.window.viewportAnchor) }
                else { timeline.loadLater(anchor: timeline.window.viewportAnchor) }
            }
            .font(.subheadline).frame(minHeight: 44).buttonStyle(.glass)
            .accessibilityIdentifier("coachPageRetry")
        case .available, .exhausted: EmptyView()
        }
    }
    private func timelineRows(_ timeline: CoachTimelineViewModel) -> [CoachTimelineRow] {
        var result: [CoachTimelineRow] = []
        var segment = timeline.window.pages.first?.earlierSegment?.segmentID
        let watching = !FoodWatch.active(coach.diary.readModel?.profile.dietTags ?? []).isEmpty
        for turn in timeline.exchanges {
            if segment != turn.segmentID {
                result.append(CoachTimelineRow(id: .segment(turn.segmentID), date: turn.displayLocalDate))
                segment = turn.segmentID
            }
            result.append(CoachTimelineRow(id: .exchange(turn.id), exchange: turn,
                targets: turn.receipts.map(coach.receiptTarget), undo: turn.receipts.map(coach.undoState), questionMeals: coach.linkedMeals(turn), activity: coach.activityTurnID == turn.id ? coach.activity : nil,
                fixtureBanner: DiaryLaunch.isCoachInferenceFixture && turn.id == timeline.exchanges.first?.id,
                isHighlighted: coach.highlightedTurnID == turn.id, isLatest: timeline.window.isLatest(turn.id),
                watching: turn.picks != nil && watching))
        }
        if let empty = timeline.window.latestEmptySegment {
            result.append(CoachTimelineRow(id: .segment(empty.segmentID), date: empty.displayLocalDate))
        }
        return result
    }
    @ViewBuilder private func timelineContent(_ row: CoachTimelineRow) -> some View {
        if let turn = row.exchange {
            VStack(alignment: .leading, spacing: 20) {
                if row.fixtureBanner { Text("Native test fixture — no provider request").font(.caption).foregroundStyle(Color.diaryLeaf).accessibilityIdentifier("coachFixtureBanner") }
                inputBubble(turn)
                VStack(alignment: .leading, spacing: 12) {
                    if let answer = turn.assistantText, case let prose = replyParts(turn).prose, !prose.isEmpty {
                        Text(CoachReplyLines.attributed(prose)).font(.body).directionFromContent(prose)
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 12))
                            .contextMenu { messageActions(turn, fromPip: true) }
                            .accessibilityAction(named: "Reply") { reply(to: turn, fromPip: true) }
                            .accessibilityAction(named: "Report Reply") { openURL(MivuLinks.reportReply(CoachReplyLines.plain(answer))) }
                            .accessibilityIdentifier("coachReply")
                    }
                    turnActions(turn, watching: row.watching)
                }
            }
            .padding(.vertical, 12)
            .padding(row.isHighlighted ? 8 : 0)
            .overlay {
                if row.isHighlighted {
                    RoundedRectangle(cornerRadius: 12).stroke(Color.diaryAccent, lineWidth: 2)
                        .allowsHitTesting(false)
                }
            }
            .accessibilityElement(children: .contain).accessibilityIdentifier("coachExchange-" + turn.id.uuidString)
            .accessibilityValue(row.isHighlighted ? String(localized: "Selected source message") : "")
        } else if let date = row.date {
            let label = CoachReplyLines.dayTitle(date, zone: coach.diary.readModel?.profile.timeZoneID ?? TimeZone.current.identifier)
            HStack { Rectangle().frame(height: 0.5); Text(label).font(.subheadline).fixedSize(); Rectangle().frame(height: 0.5) }
                .foregroundStyle(Color.diarySecondary).padding(.vertical, 8)
                .accessibilityElement(children: .ignore).accessibilityLabel(label).accessibilityAddTraits(.isHeader)
        }
    }
    private var companionRecovery: Bool { coach.companionNeedsRecovery }
    private var companionProcessing: Bool { coach.companionIsProcessing }
    private func reportCompanionContext() {
        onCompanionContextChanged(CompanionContext(surface: .coach, isTyping: (editing || listening) && !coach.isSending,
            isProcessing: companionProcessing, needsRecovery: companionRecovery,
            playback: surfaceVisible && !showPhotos && !showingDetail ? .animated : .hidden,
            draftLength: caretSignal))
    }
    /// Pip's eyes follow the caret across the field, back to the left when the draft wraps.
    private var caretSignal: Int {
        CompanionContext.caretSignal(coach.attachmentDraft.text, width: textWidth, font: .preferredFont(forTextStyle: .body))
    }
    private var companionStrip: some View {
        HStack(alignment: .bottom, spacing: 12) {
            // Pip peeks over the composer (character sheet): the crop's bottom is the bar line his paws rest on.
            CompanionView(presentation: companionOutput, darkMode: colorScheme == .dark,
                          size: typeSize.isAccessibilitySize ? 76 : isShortWindow ? 88 : 112, runtime: companionRuntime, surface: .coach,
                          onTouch: onCompanionTouch)
                .padding(.leading, 18) // past the composer's rounded corner, so the bar hides all of his cut edge
            // The chip's 44-point tap area already pads it, so the stack itself adds no gap.
            VStack(alignment: .leading, spacing: 0) {
                if let line = pipLine { pipBubble(line).transition(.opacity) }
                if let model = coach.diary.readModel, let day = model.activeDay {
                    let chip = coachDayChip(localDate: day.localDate, today: ProgressAnalytics.dateLabel(Date(), zone: model.profile.timeZoneID),
                                            kcal: model.totals.kcal, kcalPartial: model.meals.filter(\.isSaved).flatMap(\.items).contains { $0.nutrition.kcal == nil },
                                            mealsLogged: !model.meals.isEmpty, goal: model.activeGoal?.targets.kcal)
                    Button(action: openToday) {
                        Text(chip.text).font(.footnote.weight(.medium)).monospacedDigit().foregroundStyle(Color.diaryAccent)
                            .padding(.horizontal, 12).padding(.vertical, 6)
                            .background(Color.diarySummarySurface, in: .capsule)
                            .frame(minHeight: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(chip.spoken)
                    .accessibilityHint("Opens Today").accessibilityIdentifier("coachDate")
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: pipLine)
        }
        // shortcut: the photo wording only knows this view's last send; a retried or relaunched turn reads "Counting that up…".
        .onChange(of: companionProcessing) { _, working in if !working { sentWithPhotos = false } }
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachCompanionStrip")
    }
    private var pipLine: PipLine? { pipLine(tip: replyTip == true && canTeachReply) }
    /// Checked while the tip shows too, so it never outlives a profile switch to an empty chat.
    private var canTeachReply: Bool { (coach.timeline?.exchanges.count ?? 0) >= 3 && !UIAccessibility.isVoiceOverRunning }
    /// At accessibility sizes the bubble hides what Pip says, so his offer chip goes with it; the morning card still shows both.
    /// Not connected, Pip asks to connect instead and nobody could answer the offer, so it waits too.
    private var pipNotice: PipNotice? {
        pipNoticesOn && !typeSize.isAccessibilitySize && (coach.connection.canInfer || DiaryLaunch.isCoachInferenceFixture) ? coach.diary.visiblePipNotice : nil
    }
    private func pipLine(tip: Bool) -> PipLine? {
        let line = PipLine.current(hour: Calendar.current.component(.hour, from: .now), mealsLogged: !coach.diary.todaysMeals.isEmpty,
                                   typing: editing, connected: coach.connection.canInfer || DiaryLaunch.isCoachInferenceFixture,
                                   processing: companionProcessing, withPhotos: sentWithPhotos, recovery: companionRecovery,
                                   error: coach.errorMessage, turnState: coach.companionTurn?.state, chips: showsQuickPromptRow && !suggestionsCollapsed, tip: tip, notice: pipNotice?.text)
        // At accessibility sizes the greeting would crowd the conversation; status and errors still show.
        if typeSize.isAccessibilitySize, case .say = line { return nil }
        return line
    }
    private func pipBubble(_ line: PipLine) -> some View {
        // The corner nearest Pip stays tight so the bubble reads as his speech.
        let shape = UnevenRoundedRectangle(cornerRadii: .init(topLeading: 18, bottomLeading: 6, bottomTrailing: 18, topTrailing: 18))
        return VStack(alignment: .leading, spacing: 4) {
            switch line {
            case .say(let text): Text(text)
            case .working(let text):
                HStack(spacing: 8) {
                    if reduceMotion { Image(systemName: "circle.dotted").foregroundStyle(Color.diaryAccent).accessibilityHidden(true) }
                    else { ProgressView().controlSize(.small).tint(Color.diaryAccent) }
                    Text(text)
                }
            case .problem(let text, let detail, let canRetry):
                Text(text).accessibilityIdentifier("coachError")
                if let detail { Text(detail).font(.footnote).foregroundStyle(Color.diarySecondary) }
                if canRetry, let turn = coach.companionTurn {
                    Button("Try again") { Task { await coach.retry(turn.id) } }.modifier(BubbleAction()).disabled(coach.isWorking)
                    if turn.state == .needsRetry { reportProblem(turn.state).modifier(BubbleAction()) }
                }
            case .connect where coach.connection.planNotEligible:
                Text("Your ChatGPT plan can’t be used in other apps.")
                Link("Learn more", destination: MivuLinks.chatGPTPlanHelp).modifier(BubbleAction())
            case .connect:
                if coach.connection.accountState != .planPermissionMissing { Text("Connect ChatGPT so I can count for you") }
                ChatGPTPlanHint(connection: coach.connection)
                ChatGPTConnectButton(connection: coach.connection, title: String(localized: "Connect")).modifier(BubbleAction())
            }
        }
        .font(.subheadline).foregroundStyle(Color.diaryText).fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, 14).padding(.vertical, 10)
        .background(Color.diarySurface, in: shape)
        .overlay { shape.strokeBorder(Color.diaryRule.opacity(0.5), lineWidth: 0.5) }
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachPipLine")
    }
    private struct BubbleAction: ViewModifier {
        func body(content: Content) -> some View {
            content.font(.subheadline.weight(.semibold)).tint(Color.diaryAccent)
                .frame(minHeight: 44, alignment: .leading).contentShape(.rect)
        }
    }
    /// One Siri message saved while locked; it reaches the Coach only on Send.
    /// Who answers: Apple on this iPhone or the chosen ChatGPT model. Empty when neither can.
    private var modelSubtitle: String {
        let connection = coach.connection
        if connection.provider == .apple, connection.appleAvailable { return ChatGPTConnection.appleName }
        if connection.planAuthorized, let name = connection.selectedModelName { return name }
        return ""
    }

    /// Only a real choice gets a menu; a one-model plan just shows its name.
    @ViewBuilder private var modelControl: some View {
        let connection = coach.connection
        let subtitle = modelSubtitle
        let choices = connection.coachModels.count
        if choices > 1 {
            Menu { modelMenu } label: {
                HStack(spacing: 4) {
                    Text(subtitle)
                    Image(systemName: "chevron.down").font(.caption.weight(.semibold)).accessibilityHidden(true)
                }
                .font(.subheadline.weight(.medium)).foregroundStyle(Color.diaryAccent)
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .accessibilityLabel(String(localized: "Coach model, \(subtitle)"))
            .accessibilityIdentifier("coachModelMenu")
            .sensoryFeedback(.selection, trigger: subtitle)
        } else {
            Text(subtitle).font(.subheadline).foregroundStyle(Color.diarySecondary)
                .accessibilityLabel(String(localized: "Coach model, \(subtitle)"))
        }
    }

    /// A picker keeps the checkmark column, so checked and unchecked rows line up.
    /// Apple and ChatGPT are chosen in Settings; this lists only the chosen ChatGPT plan's models.
    @ViewBuilder private var modelMenu: some View {
        let connection = coach.connection
        Picker("Coach model", selection: Binding(
            get: { connection.selectedModel },
            set: { pick in
                // A reply under way is answered again with the new model.
                let reanswering = coach.isWorking && pick != connection.selectedModel
                connection.choose(pick)
                if reanswering { connection.noteReanswering() }
            })) {
            Section("ChatGPT") { ForEach(connection.coachModels, id: \.slug) { Text($0.displayName).tag($0.slug) } }
        }
        .pickerStyle(.inline).labelsHidden()
    }

    @ViewBuilder private var modelNoticeBar: some View {
        if let notice = coach.connection.modelNotice {
            let text = switch notice.kind {
            case .changed, .upgraded: String(localized: "Now using \(notice.to) (was \(notice.from))")
            case .reanswering: String(localized: "Switched to \(notice.to) · answering again")
            }
            HStack(spacing: 4) {
                Text(text).font(.subheadline).frame(maxWidth: .infinity, alignment: .leading)
                if notice.undoSlug != nil {
                    Button("Undo") { coach.connection.undoModelChange() }
                        .fontWeight(.semibold).frame(minWidth: 44, minHeight: 44).accessibilityIdentifier("modelNoticeUndo")
                }
                Button("Dismiss", systemImage: "xmark") { coach.connection.dismissModelNotice() }
                    .labelStyle(.iconOnly).foregroundStyle(Color.diarySecondary).frame(minWidth: 44, minHeight: 44)
            }
            .padding(.leading, 16).padding(.trailing, 4)
            .background(RoundedRectangle(cornerRadius: 22).fill(Color.diarySummarySurface))
            .padding(.horizontal, 16)
            .transition(.opacity)
            .accessibilityElement(children: .contain).accessibilityIdentifier("modelNotice")
            .onChange(of: notice, initial: true) { AccessibilityNotification.Announcement(text).post() }
        }
    }

    @ViewBuilder private var queuedSiri: some View {
        if let entry = coach.queuedSiri.first {
            VStack(alignment: .leading, spacing: 8) {
                Text(coach.queuedSiri.count > 1 ? String(localized: "From Siri while locked · \(coach.queuedSiri.count) waiting") : String(localized: "From Siri while locked"))
                    .font(.caption.weight(.semibold)).foregroundStyle(Color.diarySecondary)
                Text("“\(entry.text)”").lineLimit(4)
                Text(entry.capturedAt.formatted(Date.FormatStyle(date: .abbreviated, time: .shortened, calendar: Calendar(identifier: .gregorian)))).font(.caption).foregroundStyle(Color.diarySecondary)
                HStack {
                    Spacer()
                    Button(role: .destructive) { coach.discardQueued(entry) } label: { Text("Discard").frame(minWidth: 44, minHeight: 44) }
                        .accessibilityIdentifier("discardQueuedSiri")
                    Button { Task { await coach.sendQueued(entry) } } label: { Text("Send").frame(minWidth: 44, minHeight: 36) }
                        .buttonStyle(.borderedProminent).accessibilityIdentifier("sendQueuedSiri")
                }
            }
            .padding(14).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16).fill(Color.diarySummarySurface))
            .padding(.horizontal, 16)
            .accessibilityElement(children: .contain).accessibilityIdentifier("queuedSiri")
        }
    }
    // The parts are type-erased on purpose. Inlined, the composer was one generic type nested so deeply that the Swift
    // runtime overflowed the iPhone's 1 MB main-thread stack while building it and Coach crashed on open. The simulator's
    // stack is larger, so only a real phone shows it.
    /// The meal on the counter: the one Coach just logged or changed today, else today's latest.
    private var kitchenMeal: MealReadModel? {
        let meals = coach.diary.todaysMeals.filter(\.isSaved)
        if case .meal(let id, _, _) = latestForQuickPrompts, let meal = meals.first(where: { $0.id == id }) { return meal }
        return meals.first
    }
    private var tableControls: some View {
        VStack(spacing: 0) {
            if !kitchenPrompts.isEmpty { AnyView(kitchenRow) }
            composerStack
        }
    }
    private var kitchenPrompts: [QuickPrompt] {
        guard atTable, coach.attachmentDraft.text.isEmpty, coach.attachmentDraft.reply == nil, voice.phase == .idle, !coach.isSending,
              let zone = coach.diary.readModel?.profile.timeZoneID else { return [] }
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: zone) ?? .current
        return QuickPrompts.kitchen(for: kitchenMeal, calendar: calendar)
    }
    private var kitchenRow: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) { ForEach(kitchenPrompts, id: \.id) { quickPromptChip($0, hideable: false) } }.fixedSize()
            VStack(alignment: .leading, spacing: 4) { ForEach(kitchenPrompts, id: \.id) { quickPromptChip($0, wraps: true, hideable: false) } }
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 20)
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachKitchenPrompts")
    }
    /// What is left today, and the meal in progress, which opens like any record.
    /// Nil with nothing to say, such as a weight-only goal before anything is logged.
    private var kitchenNutrition: String? {
        let model = coach.diary.readModel
        return model.flatMap(leftToday) ?? model?.totals.kcal.map { String(localized: "\(kcal($0)) recorded", comment: "Calories logged today, e.g. '1,240 kcal recorded', when there is no goal") }
    }
    private var kitchenSummary: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let nutrition = kitchenNutrition {
                Text(nutrition).font(.subheadline.weight(.semibold)).monospacedDigit()
                    .accessibilityIdentifier("coachKitchenNutrition")
            }
            if let meal = kitchenMeal {
                Button { pane = .meal(meal.id) } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "fork.knife").foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
                        Text(meal.displayTitle).lineLimit(1)
                        Text(meal.totals.kcal.map(kcal) ?? "—").foregroundStyle(Color.diarySecondary).monospacedDigit()
                        Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
                    }.font(.subheadline).frame(minHeight: 44).contentShape(.rect)
                }.buttonStyle(.plain).accessibilityHint("Opens the meal").accessibilityIdentifier("coachKitchenMeal")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 20).padding(.vertical, 8)
        .background(Color.diarySummarySurface)
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachKitchenSummary")
    }
    private var composer: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let timeline = coach.timeline, timeline.error != nil {
                HStack {
                    Text(navigationError(timeline.queryError)).font(.caption).foregroundStyle(Color.diaryError)
                        .accessibilityIdentifier("coachTimelineError")
                    if timeline.queryError == nil {
                        Button("Try again") { Task { await timeline.jumpToLatest() } }.frame(minWidth: 44, minHeight: 44)
                    }
                }
            }
            if showsMorningCard, let day = coach.diary.activeDay, let recap = coach.diary.morningRecap {
                MorningCheckInCard(model: coach.diary, day: day, previous: recap.previous, previousTarget: recap.target,
                                   todayWeight: coach.diary.readModel?.weight, compact: true,
                                   onTellCoach: { coach.attachmentDraft.text = String(localized: "My weight this morning is "); editing = true }) {
                    withAnimation(.snappy) { dismissedMorningDay = day.id.uuidString }
                }.transition(.opacity)
            }
            // Pip stands on the left of the field's flat top edge, never on the round button; his bubble and chip
            // may run over the button's column so short lines do not wrap.
            VStack(alignment: .leading, spacing: 0) {
                AnyView(companionStrip)
                // One tray holds the quick prompts and the field, so the shortcuts read as part of the input.
                VStack(alignment: .leading, spacing: 8) {
                    if showsQuickPromptRow && !suggestionsCollapsed { AnyView(quickPromptRow) }
                    HStack(alignment: .bottom, spacing: 8) {
                        // Collapsed, the arrow sits beside the field so the tray shrinks to the field alone.
                        if showsQuickPromptRow && suggestionsCollapsed { suggestionsToggle.transition(.opacity) }
                        AnyView(composerInput)
                        // One round action: the mic while the draft is empty, Send once there is something to send.
                        Group { if showsSend { AnyView(send) } else { AnyView(voiceAction) } }.transition(.opacity)
                    }
                    .animation(reduceMotion ? nil : .snappy, value: showsSend)
                }
                .padding(8)
                .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 30, style: .continuous))
                .overlay { RoundedRectangle(cornerRadius: 30, style: .continuous).strokeBorder(Color.diaryRule.opacity(0.5), lineWidth: 0.5) }
            }
            if let note = voice.note {
                Text(note).font(.caption).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachVoiceNote")
            }
            // Without a model, Pip's bubble offers the connection instead of a footer line. On a short screen
            // the keyboard leaves little room, so the footer steps aside while typing to keep the field and Pip clear.
            if coach.connection.canInfer || DiaryLaunch.isCoachInferenceFixture, !(isShortWindow && editing) {
                if coach.connection.provider == .apple, coach.connection.planNotEligible {
                    HStack(spacing: 4) {
                        Text("Using on-device AI. Your ChatGPT plan can’t be used in other apps.").foregroundStyle(Color.diarySecondary)
                        Link("Learn more", destination: MivuLinks.chatGPTPlanHelp)
                            .fontWeight(.semibold).foregroundStyle(Color.diaryAccent).frame(minHeight: 44)
                    }
                    .font(.caption).accessibilityIdentifier("coachAppleLimits")
                } else if coach.connection.provider == .apple {
                    Text("Apple Intelligence on iPhone only logs meals and makes simple fixes, with lower accuracy. Choose ChatGPT in Settings → Coach AI for more.")
                        .font(.caption).foregroundStyle(Color.diarySecondary).accessibilityIdentifier("coachAppleLimits")
                } else if coach.connection.planAuthorized {
                    HStack(spacing: 4) {
                        Text("Using ChatGPT plan").foregroundStyle(Color.diarySecondary)
                        Link("Manage usage", destination: MivuLinks.chatGPTUsage)
                            .fontWeight(.semibold).foregroundStyle(Color.diaryAccent).frame(minHeight: 44)
                    }
                    .font(.caption).accessibilityIdentifier("coachPlanUsage")
                }
            }
        }
        .padding(.horizontal, 20).padding(.top, 4).padding(.bottom, 8)
        .animation(reduceMotion ? nil : .snappy, value: coach.attachmentDraft.reply)
        .sensoryFeedback(.selection, trigger: coach.attachmentDraft.reply) { $1 != nil }
        .background {
            // Messages fade out behind Pip's head instead of meeting a hard band edge.
            VStack(spacing: 0) {
                LinearGradient(colors: [Color.diaryCanvas.opacity(0), Color.diaryCanvas], startPoint: .top, endPoint: .bottom)
                    .frame(height: 56)
                Color.diaryCanvas
            }.allowsHitTesting(false)
        }
        .disabled(coach.isSending || coach.diary.isChangingProfile)
        .animation(reduceMotion ? .easeOut(duration: 0.15) : .snappy(duration: 0.22), value: showsQuickPromptRow)
        .animation(reduceMotion ? .easeOut(duration: 0.15) : .snappy(duration: 0.22), value: suggestionsCollapsed)
    }
    private var composerInput: some View {
        // A reply quote sits inside the field's top, as in Messages; the camera sits at its trailing edge.
        VStack(alignment: .leading, spacing: 0) {
            if let reply = coach.attachmentDraft.reply { replyBar(reply) }
            if !coach.attachmentDraft.attachments.isEmpty || coach.attachmentDraft.isPreparing { AnyView(draftPhotos) }
            HStack(alignment: .bottom, spacing: 0) {
                // Stacked, not overlaid, so the field grows to fit the words plus the wave while listening.
                ZStack(alignment: .topLeading) {
                    // `placeholder` draws the prompt: the field's own keeps to one line and cuts longer translations at large text.
                    // Behind the field, so the field keeps its own touches (long-press Paste) and only a wrapped line below it falls through.
                    if !listening && coach.attachmentDraft.text.isEmpty { placeholder }
                    TextField("Describe a meal…", text: Binding(get: { coach.attachmentDraft.text }, set: { coach.attachmentDraft.text = $0 }),
                              prompt: Text(""), axis: .vertical)
                        // Grows to four lines (three at accessibility sizes), then scrolls inside the field.
                        .lineLimit(1...(typeSize.isAccessibilitySize ? 3 : 4)).focused($editing)
                        .accessibilityIdentifier("coachInput")
                        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { textWidth = $0 }
                        .padding(.leading, 16).padding(.vertical, 10)
                        // Hide only the text while listening; a transparent field would stop receiving the tap that switches to typing.
                        .foregroundStyle(listening ? Color.clear : Color.primary)
                    if listening { listeningText }
                }
                .frame(minHeight: 48)
                camera.padding(.trailing, 2).padding(.bottom, 2)
            }
        }
        .background(Color.diarySurface, in: RoundedRectangle(cornerRadius: 24))
        .overlay { RoundedRectangle(cornerRadius: 24).strokeBorder(Color.diaryRule.opacity(0.5), lineWidth: 0.5) }
    }
    private var camera: some View {
        Button { openCamera() } label: {
            Image(systemName: "camera.fill").font(.system(size: 17, weight: .medium)).foregroundStyle(Color.diarySecondary)
                .frame(width: 44, height: 44).contentShape(.circle)
        }.buttonStyle(.plain).accessibilityLabel("Add photos").accessibilityIdentifier("coachPhotos")
            .disabled(coach.attachmentDraft.attachments.count + coach.attachmentDraft.reservedAttachmentCount >= 8)
    }
    private var listening: Bool { voice.phase == .listening }
    private var showsSend: Bool { voice.phase == .idle && (coach.isSending || coach.attachmentDraft.isValid) }
    /// Matches the compact card, which shows only while it still asks for today's weight.
    private var showsMorningCard: Bool {
        guard !editing, let day = coach.diary.activeDay, coach.diary.morningRecap != nil, coach.diary.todaysMeals.isEmpty,
              // The pinned check-in would cover the list of days someone back from a break came to settle.
              coach.diary.readModel?.weight == nil, !showsDayReview else { return false }
        return dismissedMorningDay != day.id.uuidString && skippedWeightDay != day.id.uuidString
    }
    /// The newest reply is from today and carries the card of missed days.
    private var showsDayReview: Bool {
        guard let last = coach.timeline?.exchanges.last, last.dayReview != nil else { return false }
        return last.displayLocalDate == coach.diary.activeDay?.localDate
    }
    /// Asked for in words, the list answers Pip's offer as a tap would, so Today and Coach stop repeating it.
    private var answersPipOffer: Bool { showsDayReview && ["welcomeBack", "halfLogged"].contains(coach.diary.visiblePipNotice?.kind) }
    /// The closed Duo's outer screen and other short windows, keyboard excluded.
    private var isShortWindow: Bool { DuoLayout.isShort(height: windowHeight) }
    /// The row steps aside while the person composes, records, attaches, replies, sends, or answers Pip's question,
    /// and on a short upright screen (the closed Duo) while the check-in card already asks something.
    private var showsQuickPromptRow: Bool {
        guard suggestionsEnabled, coach.attachmentDraft.text.isEmpty, coach.attachmentDraft.attachments.isEmpty,
              coach.attachmentDraft.reply == nil, voice.phase == .idle, !coach.isSending, !hasOpenQuestion,
              !(isShortWindow && !isWide && showsMorningCard) else { return false }
        return suggestionsCollapsed || !quickPrompts.isEmpty
    }
    private var hasOpenQuestion: Bool {
        guard let turn = coach.timeline?.exchanges.last, coach.timeline?.window.isLatest(turn.id) == true, let question = turn.question else { return false }
        return question.options != nil || question.picksRecord
    }
    private var quickPrompts: [QuickPrompt] {
        guard let model = coach.diary.readModel else { return [] }
        // Before the morning starts a day, today's date still drives the chips.
        let today = model.activeDay?.localDate ?? ProgressAnalytics.dateLabel(.now, zone: model.profile.timeZoneID)
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = TimeZone(identifier: model.profile.timeZoneID) ?? .current
        _ = clock // re-evaluates every minute
        var hour = calendar.component(.hour, from: .now)
        #if DEBUG
        if let fixed = QuickPromptsUITestFixture.hour { hour = fixed }
        #endif
        let saved = model.meals.filter(\.isSaved), totals = nutritionTotals(saved.flatMap(\.items))
        return QuickPrompts.choose(QuickPromptInput(
            hour: hour, today: today,
            yesterday: ProgressAnalytics.window(endingOn: today, days: 1, offset: 1, zone: model.profile.timeZoneID).first ?? "",
            calendar: calendar, todaysMeals: saved, recent: coach.diary.recentMeals, usual: coach.diary.usualMeal(),
            kcalEaten: totals.kcal, kcalTarget: model.activeGoal?.targets.kcal,
            proteinEaten: totals.protein, proteinTarget: model.activeGoal?.targets.protein,
            weighedToday: model.weight != nil, morningCardShowing: showsMorningCard, latest: latestForQuickPrompts,
            limit: isWide || isShortWindow || typeSize >= .accessibility3 ? 2 : 4, wide: isWide,
            hidden: Set(hiddenSuggestions.split(separator: ",").map(String.init)), notice: pipNotice,
            canSuggest: coach.connection.provider != .apple, kitchenPromptsShowing: !kitchenPrompts.isEmpty))
    }
    private var latestForQuickPrompts: QuickPromptLatest? {
        guard let turn = coach.timeline?.exchanges.last, coach.timeline?.window.isLatest(turn.id) == true,
              let receipt = turn.receipts.last(where: { ($0.mealID != nil || $0.weightID != nil || $0.workoutID != nil) && !$0.operationKey.contains("/delete_") })
        else { return nil }
        if let id = receipt.mealID { return .meal(id: id, items: receipt.items, localDate: turn.displayLocalDate) }
        return receipt.weightID != nil ? .weight(localDate: turn.displayLocalDate) : .workout(localDate: turn.displayLocalDate)
    }
    private var quickPromptRow: some View {
        HStack(spacing: 4) {
            suggestionsToggle
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(Array(quickPrompts.enumerated()), id: \.element.id) { index, prompt in
                        quickPromptChip(prompt)
                            // A chip that would peek as a sliver (a stray glyph) stays out of sight until scrolled in.
                            .visualEffect { content, proxy in
                                let shown = proxy.bounds(of: .scrollView(axis: .horizontal))
                                    .map { $0.intersection(CGRect(origin: .zero, size: proxy.size)).width } ?? proxy.size.width
                                return content.opacity(shown >= min(48, proxy.size.width - 1) ? 1 : 0)
                            }
                            .transition(reduceMotion ? .opacity : .opacity.combined(with: .offset(y: 6)))
                            .animation(reduceMotion ? .easeOut(duration: 0.15) : .snappy(duration: 0.22).delay(Double(index) * 0.03), value: prompt.id)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned).scrollIndicators(.hidden)
            // Only a row with more to scroll fades at its end, so it reads as more; chips that fit stay whole.
            // A width, not a Bool: SwiftUI skipped the final Bool change, leaving a hard cut where the row overflowed.
            .onScrollGeometryChange(for: CGFloat.self) { $0.contentSize.width - $0.containerSize.width - $0.contentOffset.x } action: { _, hidden in promptsOverflow = hidden > 1 }
            .mask {
                HStack(spacing: 0) {
                    Color.black
                    if promptsOverflow { LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 48) }
                }
            }
            .accessibilityElement(children: .contain).accessibilityIdentifier("coachQuickPrompts")
        }
        .padding(.bottom, -4).transition(.opacity)
    }
    private var suggestionsToggle: some View {
        Button { suggestionsCollapsed.toggle() } label: {
            // A bare glyph, so it reads as a control rather than another chip; the tap area reaches 44 points.
            Image(systemName: suggestionsCollapsed ? "chevron.up" : "chevron.down").font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Color.diarySecondary)
                .frame(width: 32, height: 44).contentShape(.rect.inset(by: -6))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(suggestionsCollapsed ? String(localized: "Show suggestions") : String(localized: "Hide suggestions"))
        .accessibilityIdentifier(suggestionsCollapsed ? "coachQuickPromptsExpand" : "coachQuickPromptsCollapse")
    }
    /// `hideable` is false for the kitchen row, which does not honour hidden suggestions.
    private func quickPromptChip(_ prompt: QuickPrompt, wraps: Bool = false, hideable: Bool = true) -> some View {
        let shape = RoundedRectangle(cornerRadius: 17, style: .continuous)
        return Button { use(prompt) } label: {
            // Footnote-sized (owner, 2026-11-17) so two whole chips fit on an iPhone and the closed Duo.
            HStack(spacing: prompt.kcal == nil ? 5 : 7) {
                if prompt.kcal != nil { quickPromptThumbnail(prompt) }
                // A question's arrow disc already marks it, so only fill chips lead with a symbol.
                else if let symbol = prompt.symbol, !prompt.sends {
                    Image(systemName: symbol).font(.footnote.weight(.medium)).foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
                }
                Text(prompt.title).font(.footnote.weight(.medium)).foregroundStyle(Color.diaryText)
                    .lineLimit(wraps ? nil : 1)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: wraps)
                if let kcal = prompt.kcal { Text(kcal, format: .number).font(.caption).foregroundStyle(Color.diarySecondary).monospacedDigit() }
                if prompt.logs {
                    // Unlike "Same breakfast", this one saves right away.
                    Image(systemName: "plus.circle.fill").font(.system(size: 18, weight: .semibold)).foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
                }
                if prompt.sends {
                    // Echoes the Send button: this chip asks right away.
                    Image(systemName: "arrow.up").font(.system(size: 10, weight: .bold)).foregroundStyle(Color.diaryActionText)
                        .frame(width: 18, height: 18).background(Color.diaryAccent, in: .circle).accessibilityHidden(true)
                }
            }
            .padding(.leading, prompt.kcal != nil ? 3 : prompt.sends ? 12 : 10).padding(.trailing, prompt.sends || prompt.logs ? 7 : 12)
            .padding(.vertical, wraps ? 6 : 0)
            .frame(minHeight: 34)
            .background {
                if wraps {
                    shape.fill(Color.diarySurface)
                        .overlay { if prompt.kcal != nil || prompt.id == QuickPrompts.pipNoticeID { shape.fill(Color.diaryAccent.opacity(colorScheme == .dark ? 0.22 : 0.09)) } }
                } else {
                    Capsule().fill(Color.diarySurface)
                        // Tinted like a re-log chip, so Pip's offer reads as part of what he just said.
                        .overlay { if prompt.kcal != nil || prompt.id == QuickPrompts.pipNoticeID { Capsule().fill(Color.diaryAccent.opacity(colorScheme == .dark ? 0.22 : 0.09)) } }
                }
            }
            .overlay {
                if prompt.kcal == nil {
                    if wraps {
                        shape.strokeBorder(colorScheme == .dark ? Color.white.opacity(0.16) : Color.diaryRule.opacity(0.6), lineWidth: 0.5)
                    } else {
                        Capsule().strokeBorder(colorScheme == .dark ? Color.white.opacity(0.16) : Color.diaryRule.opacity(0.6), lineWidth: 0.5)
                    }
                }
            }
            .frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .contextMenu {
            if hideable, prompt.id != QuickPrompts.pipNoticeID {
                Button(String(localized: "Hide this suggestion"), systemImage: "eye.slash") {
                    hiddenSuggestions = (hiddenSuggestions.split(separator: ",").map(String.init) + [prompt.id]).joined(separator: ",")
                }
            }
        }
        .accessibilityLabel(prompt.kcal.map { String(localized: "\(prompt.title), \($0) calories") } ?? prompt.title)
        .accessibilityHint(prompt.action.opensCamera ? String(localized: "Opens the camera") : prompt.sends ? String(localized: "Sends to Coach") : prompt.logs ? String(localized: "Logs this meal now") : String(localized: "Fills the message"))
        .accessibilityIdentifier("coachQuickPrompt-" + prompt.id)
    }
    private func quickPromptThumbnail(_ prompt: QuickPrompt) -> some View {
        Group { if let meal = prompt.meal { MealThumbnail(meal: meal, model: coach.diary, size: 28) } }
            .clipShape(.circle).accessibilityHidden(true)
    }
    /// Fill and "Same" chips only write the draft; nothing is sent until the person taps Send. A usual meal logs at once, with undo on its receipt.
    private func use(_ prompt: QuickPrompt) {
        switch prompt.action {
        case .fill(let text):
            coach.attachmentDraft.text = text; editing = true; fillTaps += 1
        case .camera(let text):
            // The question waits in the box beside the photo; closing the camera without one leaves it to send as it is.
            coach.attachmentDraft.text = text; fillTaps += 1; openCamera()
        case .relog(let mealID, let text, let excerpt):
            coach.attachmentDraft.text = text
            coach.attachmentDraft.reply = CoachReply(target: .meal(mealID: mealID), excerpt: excerpt)
            editing = true; fillTaps += 1
        case .log(let usual):
            Task { if await coach.diary.logUsualMeal(usual) != nil { await coach.timeline?.jumpToLatest() } }
        case .send(let text):
            coach.attachmentDraft.text = text; sendTaps += 1
            // Pip's offer is used up only once its message is really on its way.
            Task { if await coach.send(), prompt.id == QuickPrompts.pipNoticeID { coach.diary.markPipOfferTapped() } }
        }
    }
    private var placeholder: some View {
        // With photos attached the prompt says what is left to do, so they read as waiting to be sent.
        Text(coach.attachmentDraft.attachments.isEmpty ? "Describe a meal…" : "Add a note or send").foregroundStyle(Color(uiColor: .placeholderText))
            .lineLimit(typeSize.isAccessibilitySize ? 3 : 4)
            .padding(.leading, 16).padding(.vertical, 10)
            // A wrapped prompt reaches below the one-line field, so taps there start typing too.
            .contentShape(.rect).onTapGesture { editing = true }.accessibilityHidden(true)
    }
    /// While listening, the words stream in with a three-line sound wave as their cursor.
    /// Taps fall through to the hidden field, so tapping to type stops listening.
    private var listeningText: some View {
        // The wave sits below the baseline so its middle lines up with the middle of the letters.
        Text("\(coach.attachmentDraft.text) \(Text(waveImage(voice.levels)).baselineOffset(-3))")
            .lineLimit(typeSize.isAccessibilitySize ? 3 : 4).truncationMode(.head)
            .padding(.leading, 16).padding(.vertical, 10)
            .allowsHitTesting(false).accessibilityHidden(true)
    }
    private func waveImage(_ levels: [Float]) -> Image {
        let size = CGSize(width: 15, height: 16)
        let image = UIGraphicsImageRenderer(size: size).image { _ in
            UIColor(Color.diaryAccent).resolvedColor(with: UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)).setFill()
            for (index, level) in levels.enumerated() {
                let height = 4 + CGFloat(reduceMotion ? 0.5 : level) * (size.height - 4)
                UIBezierPath(roundedRect: CGRect(x: CGFloat(index) * 6, y: (size.height - height) / 2, width: 3, height: height),
                             cornerRadius: 1.5).fill()
            }
        }
        return Image(decorative: image.cgImage!, scale: image.scale)
    }
    private var voiceAction: some View {
        Button {
            if voice.phase == .idle {
                coach.synchronizeDraftOwnership(); editing = false
                let owner = coach.attachmentDraft.ownership
                Task {
                    await voice.start(appendingTo: coach.attachmentDraft.text, language: voiceLanguage ?? voiceLanguages.first ?? CoachVoiceLanguages.app) { text in
                        // Final words can arrive after a profile switch; they belong only to the draft they started in.
                        // Once the person is typing, late final words must not overwrite what they type.
                        if coach.attachmentDraft.ownership == owner, !editing { coach.attachmentDraft.text = text }
                    }
                }
            } else { stopListening() }
        } label: {
            Group {
                if voice.phase == .preparing { ProgressView() }
                else {
                    Image(systemName: listening ? "stop.fill" : "mic.fill").font(.system(size: 19, weight: .medium))
                        .symbolEffect(.pulse, isActive: listening && !reduceMotion)
                }
            }
            .frame(width: 48, height: 48)
            .glassEffect(.regular.interactive(), in: .circle)
            .contentShape(.circle)
        }
        .accessibilityLabel(voice.phase == .idle ? "Speak your meal" : "Stop listening").accessibilityIdentifier("coachVoice")
        .buttonStyle(.plain).foregroundStyle(listening ? Color.diaryError : Color.diaryAccent)
        // A long press switches the listening language when the person has more than one that speech supports.
        .contextMenu {
            // An empty menu shows nothing, so one language keeps the plain button.
            if voiceLanguages.count > 1, voice.phase == .idle {
                let current = voiceLanguage ?? voiceLanguages[0]
                ForEach(voiceLanguages, id: \.identifier) { option in
                    Button { voiceLanguage = option } label: {
                        if option == current { Label(CoachVoiceLanguages.name(option), systemImage: "checkmark") } else { Text(CoachVoiceLanguages.name(option)) }
                    }
                }
            }
        }
        .accessibilityValue(voiceLanguages.count > 1 ? String(localized: "Listening language, \(CoachVoiceLanguages.name(voiceLanguage ?? voiceLanguages[0]))") : "")
        .task { voiceLanguages = await CoachVoiceLanguages.available() }
    }
    private func stopListening() { Task { await voice.stop() } }
    private var send: some View {
        Button {
            editing = false; sentWithPhotos = !coach.attachmentDraft.attachments.isEmpty
            Task { await voice.stop(); _ = await coach.send() }
        } label: {
            Group {
                if coach.isSending { ProgressView().tint(.white) }
                else { Image(systemName: "arrow.up").font(.system(size: 20, weight: .semibold)).foregroundStyle(.white) }
            }
            .frame(width: 48, height: 48)
            .glassEffect(.regular.tint(Color.diaryAccent).interactive(), in: .circle)
            .contentShape(.circle)
        }
        .buttonStyle(.plain).opacity(coach.canSend || coach.isSending ? 1 : 0.4)
        .disabled(!coach.canSend)
        .accessibilityLabel("Send").accessibilityIdentifier("coachSend")
    }
    /// Unsent photos sit inside the field with a remove badge, as in Messages, so they read as part of the draft.
    private var draftPhotos: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 0) {
                ForEach(Array(coach.attachmentDraft.attachments.enumerated()), id: \.element.id) { index, photo in
                    let remove = { _ = Task { try? await coach.attachmentDraft.remove(photo.id) } }
                    ZStack(alignment: .topTrailing) {
                        Button { openCamera(replacing: photo.id) } label: { CoachDraftThumbnail(id: photo.id, data: photo.data, limiter: coach.diary.photoWorkLimiter) }
                        .padding(.top, 8).padding(.trailing, 20)
                        .contextMenu {
                            Button("Retake", systemImage: "camera") { openCamera(replacing: photo.id) }
                            Button("Remove", systemImage: "trash", role: .destructive, action: remove)
                        }
                        .accessibilityLabel("Retake photo \(index + 1)").accessibilitySortPriority(1)
                        // The badge looks small; its target is the full 44 points, reaching out past the tile so the photo's middle stays free. A fixed size keeps it on the tile's corner at large text.
                        Button(action: remove) {
                            Image(systemName: "xmark.circle.fill").font(.system(size: 22)).symbolRenderingMode(.palette)
                                .foregroundStyle(.white, .black.opacity(0.6))
                                .padding(.trailing, 12).frame(width: 44, height: 44, alignment: .topTrailing).contentShape(.rect)
                        }
                        .accessibilityLabel("Remove photo \(index + 1)")
                    }
                    .buttonStyle(.plain)
                }
                if coach.attachmentDraft.isPreparing {
                    ProgressView().frame(width: 60, height: 60)
                        .background(Color.diaryRule.opacity(0.3), in: RoundedRectangle(cornerRadius: 12))
                        .padding(.top, 8).accessibilityLabel("Preparing photos")
                }
            }
            .padding(.leading, 12).padding(.top, 4)
        }
        .scrollIndicators(.hidden).padding(.bottom, -6)
    }
    @ViewBuilder private func messageActions(_ turn: CoachExchangeSummary, fromPip: Bool) -> some View {
        Button("Reply", systemImage: "arrowshape.turn.up.left") { reply(to: turn, fromPip: fromPip) }
        let text = fromPip ? CoachReplyLines.plain(turn.assistantText ?? "") : turn.text
        if !text.isEmpty { Button("Copy", systemImage: "doc.on.doc") { UIPasteboard.general.string = text } }
        if fromPip, !text.isEmpty {
            Button("Report Reply", systemImage: "exclamationmark.bubble") { openURL(MivuLinks.reportReply(text)) }
        }
    }
    private func reply(to turn: CoachExchangeSummary, fromPip: Bool) {
        coach.reply(to: turn, fromPip: fromPip); editing = true
        // Someone who has replied by swipe or menu needs no tip; Coach's own quotes do not count.
        replyTip = false; replyTipLeft = 0
    }
    private func replyBar(_ reply: CoachReply) -> some View {
        HStack(spacing: 4) {
            CoachReplyQuote(reply: reply, title: reply.composerTitle)
            Button { coach.attachmentDraft.reply = nil } label: {
                Image(systemName: "xmark.circle.fill").font(.title3).symbolRenderingMode(.hierarchical)
                    .foregroundStyle(Color.diarySecondary)
                    .frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.borderless).accessibilityLabel("Cancel reply").accessibilityIdentifier("coachReplyCancel")
        }
        .padding(.leading, 10).padding(.vertical, 2)
        .background(Color.diaryAccent.opacity(0.07), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .padding([.horizontal, .top], 5)
        .accessibilityElement(children: .contain).accessibilityIdentifier("coachReplyBar")
        .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
    }
    /// Sideways the past day opens beside the chat; upright it is pushed over the chat.
    private func open(_ followUp: CoachReplyLines.FollowUp) { pane = followUp.pane }
    private func title(_ followUp: CoachReplyLines.FollowUp) -> String {
        switch followUp { case .day(let date): String(localized: "See \(CoachReplyLines.shortDate(date))") }
    }
    private func openQuote(_ reply: CoachReply) {
        let target: CoachSeekTarget
        switch reply.target {
        case .meal(let id), .item(let id, _): pane = .meal(id); return
        case .message(let id, _): target = .turn(id)
        case .day(let id): target = .day(id)
        case .workout(let id): pane = .workout(id); return
        case .weight: return // shortcut: weight quotes render non-interactive (no record route yet), seek the record's day once Progress has one
        }
        guard let identity = coach.diary.selection?.identity else { return }
        Task { _ = await coach.seek(CoachNavigationRequest(identity: identity, target: target, requestID: UUID())) }
    }
    private func openCamera(replacing id: UUID? = nil) {
        coach.synchronizeDraftOwnership()
        do {
            cameraPresentationID = try coach.attachmentDraft.beginPresentation()
            retakingPhotoID = id; restoreKeyboard = editing; editing = false; showPhotos = true
        } catch { coach.errorMessage = String(localized: "Choose your diary before adding photos.") }
    }
    private func inputBubble(_ turn: CoachExchangeSummary) -> some View {
        VStack(alignment: .trailing, spacing: 8) {
            VStack(alignment: .leading, spacing: 8) {
                if let reply = turn.reply {
                    let quote = CoachReplyQuote(reply: reply, title: reply.author, inMessage: true)
                        .padding(.horizontal, 10).padding(.vertical, 7).frame(minHeight: 44)
                        .background(Color.black.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    if case .weight = reply.target { quote.accessibilityIdentifier("coachQuote-" + turn.id.uuidString) }
                    else {
                        Button { openQuote(reply) } label: { quote }
                            .buttonStyle(.plain).accessibilityHint("Shows the original")
                            .accessibilityIdentifier("coachQuote-" + turn.id.uuidString)
                    }
                }
                if !turn.text.isEmpty { Text(turn.text).font(.body).directionFromContent(turn.text).accessibilityIdentifier("coachText-" + turn.id.uuidString) }
                if !turn.photos.isEmpty {
                    Label("\(turn.photos.count) photos", systemImage: "photo").font(.caption)
                    ForEach(turn.photos) { photo in DiaryPhotoPreview(model: coach.diary, reference: photo, height: 140) }
                }
            }
            .padding(16).foregroundStyle(Color.white)
            .background(Color.diaryMessage, in: RoundedRectangle(cornerRadius: 20))
            .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 20))
            .contextMenu { messageActions(turn, fromPip: false) }
            .accessibilityAction(named: "Reply") { reply(to: turn, fromPip: false) }
            // A reply or card already shows the message landed; the save note matters only until then.
            if turn.state != .completed {
                Label("Saved on this iPhone", systemImage: "checkmark.circle")
                    .font(.caption).foregroundStyle(Color.diarySecondary)
            }
        }.frame(maxWidth: .infinity, alignment: .trailing)
    }
    /// The engine ends a reply with Pip's question; with answer options it moves under the card, beside them.
    private func replyParts(_ turn: CoachExchangeSummary) -> (prose: String, question: String?) {
        let text = turn.assistantText ?? ""
        guard turn.question?.options != nil else { return (text, nil) }
        guard let cut = text.lastIndex(of: "\n") else { return ("", text) }
        return (String(text[..<cut]), String(text[text.index(after: cut)...]))
    }
    private func optionChips(_ options: [String], turn: CoachExchangeSummary) -> some View {
        ForEach(options, id: \.self) { option in
            Button { Task { await coach.answer(.message(turnID: turn.id, fromPip: true), label: option, excerpt: turn.assistantText) } } label: {
                Text(option).directionFromContent(option).frame(minHeight: 44)
            }
            .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(.diaryAccent)
            .accessibilityHint("Logs this food").accessibilityIdentifier("coachOptionChip")
        }
    }
    private func turnActions(_ turn: CoachExchangeSummary, watching: Bool) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            if let question = turn.question, question.picksRecord, coach.timeline?.window.isLatest(turn.id) == true {
                CoachQuestionChips(question: question, meals: coach.linkedMeals(turn), model: coach.diary) { target, label, excerpt in
                    Task { await coach.answer(target, label: label, excerpt: excerpt) }
                }.disabled(coach.isWorking)
            }
            if turn.state != .completed {
                if let activity = coach.activity, coach.activityTurnID == turn.id, turn.receipts.isEmpty {
                    CoachActivityView(activity: activity)
                } else {
                    Label(status(turn.state), systemImage: turn.state == .analyzing ? "hourglass" : "clock").font(.subheadline).foregroundStyle(turn.state == .needsRetry ? Color.diaryError : turn.state == .analyzing ? Color.diaryAccent : Color.diaryWarning)
                }
                if turn.needsDayChoice {
                    if let date = coach.previousDayDate(turn) {
                        Button("Log to \(CoachReplyLines.shortDate(date))") { Task { await coach.chooseDay(turn.id, usePrevious: true) } }.frame(minHeight: 44).disabled(coach.isWorking)
                    }
                    Button("Log to \(CoachReplyLines.shortDate(coach.captureDate(turn)))") { Task { await coach.chooseDay(turn.id, usePrevious: false) } }.frame(minHeight: 44).disabled(coach.isWorking)
                } else if [.waitingForConnection, .waitingForNetwork, .needsRetry, .needsClarification].contains(turn.state) {
                    Button("Try again") { Task { await coach.retry(turn.id) } }.frame(minHeight: 44).disabled(coach.isWorking).accessibilityIdentifier("coachRetry")
                    if turn.state == .needsRetry { reportProblem(turn.state).frame(minHeight: 44) }
                }
            }
            ForEach(turn.receipts.filter(CoachReceiptPresentation.showsCard), id: \.operationKey) { receipt in
                CoachReceiptView(receipt: receipt, target: coach.receiptTarget(receipt), undoState: coach.undoState(receipt),
                                 undo: { Task { await coach.undo(receipt) } }, diary: coach.timeline?.window.isLatest(turn.id) == true ? coach.diary : nil) {
                    if let id = receipt.mealID { pane = .meal(id) }
                    else if let id = receipt.workoutID { pane = .workout(id) }
                }
            }
            if let picks = turn.picks {
                // Logging goes through Coach as a reply to this message, so the option's numbers stay in context.
                // Never disabled while Coach works: a row is not redrawn when that ends, and a tap then only queues the message.
                CoachPicksView(picks: picks, dayID: turn.trackingDayID, watching: watching,
                               had: coach.timeline?.window.isLatest(turn.id) != true ? nil : { pick in
                    Task { await coach.answer(.message(turnID: turn.id, fromPip: true), label: String(localized: "I had \(pick.name)", comment: "Message sent when the person taps I had this on a dish Pip suggested; the placeholder is the dish"), excerpt: turn.assistantText)
                           // The first card can sit a screen above the end, so show what the tap logged.
                           await coach.timeline?.jumpToLatest() }
                })
            }
            if let review = turn.dayReview { CoachDayReviewView(review: review, turnID: turn.id, coach: coach) }
            if let options = turn.question?.options {
                let isLatest = coach.timeline?.window.isLatest(turn.id) == true
                VStack(alignment: .leading, spacing: 8) {
                    if let question = replyParts(turn).question {
                        Text(CoachReplyLines.attributed(question)).font(.subheadline.weight(.semibold)).directionFromContent(question)
                            .fixedSize(horizontal: false, vertical: true)
                            .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 12))
                            .contextMenu { messageActions(turn, fromPip: true) }
                            .accessibilityAction(named: "Reply") { reply(to: turn, fromPip: true) }
                            .accessibilityAddTraits(.isHeader).accessibilityIdentifier("coachOptionQuestion")
                    }
                    if isLatest {
                        // Each option answers Pip's question as a reply, so the original amount and meal stay in context.
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: 8) { optionChips(options, turn: turn) }.fixedSize()
                            VStack(alignment: .leading, spacing: 8) { optionChips(options, turn: turn) }
                        }
                        Button { reply(to: turn, fromPip: true) } label: {
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Image(systemName: "pencil").accessibilityHidden(true)
                                Text("Something else? Type it").multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
                            }
                            .frame(minHeight: 44)
                        }
                        .buttonStyle(.borderless).foregroundStyle(Color.diaryAccent)
                        .accessibilityHint("Opens a reply to type what it was")
                        .accessibilityIdentifier("coachOptionOther")
                    }
                }
                .font(.subheadline).disabled(coach.isWorking)
                .padding(isLatest ? 12 : 0)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(isLatest ? Color.diaryAccent.opacity(0.07) : .clear, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            ForEach(turn.receipts.filter { $0.weightID != nil }, id: \.operationKey) { receipt in
                if let label = CoachReceiptPresentation(receipt: receipt, target: .loading).weightLabel {
                    Label(label, systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.medium)).foregroundStyle(Color.diaryWeight)
                        .padding(.horizontal, 14).frame(minHeight: 44)
                        .background(Color.diaryWeight.opacity(0.12), in: Capsule())
                        .accessibilityIdentifier("coachWeightChip")
                }
            }
            if coach.timeline?.window.isLatest(turn.id) == true {
                let followUps = CoachReplyLines.followUps(for: turn, consulted: coach.consulted(turn.id), today: coach.diary.activeDay?.localDate)
                if !followUps.isEmpty {
                    HStack(spacing: 8) {
                        ForEach(followUps, id: \.self) { followUp in
                            Button { open(followUp) } label: { Text(title(followUp)).frame(minHeight: 36) }
                                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(.diaryAccent)
                                .accessibilityIdentifier("coachFollowUp-day")
                        }
                    }
                }
            }
            if turn.incomplete == true {
                Text("Couldn't finish the rest").font(.subheadline).foregroundStyle(Color.diarySecondary)
                Button("Retry") { Task { await coach.finishRest(of: turn) } }.frame(minHeight: 44).disabled(coach.isWorking).accessibilityIdentifier("coachFinishRest")
            }
            if let pendingID = turn.pendingMealID, !turn.receipts.contains(where: { $0.mealID == pendingID }),
               let meal = coach.linkedMeals(turn).first(where: { $0.id == pendingID }) {
                Button { pane = .meal(meal.id) } label: {
                    Label(meal.state == .awaitingReview ? "Needs review" : "Review captured meal", systemImage: "square.and.pencil").frame(minHeight: 44)
                }.accessibilityIdentifier("coachMealLink")
            }
            ForEach(CoachDestination.allCases.filter { destination in turn.receipts.contains { $0.destination == destination } }, id: \.self) { destination in
                Button { openDestination(destination) } label: {
                    Label(destination.linkTitle, systemImage: "gearshape").frame(minHeight: 44)
                }
                .accessibilityIdentifier("coachSettingsLink")
            }
        }
    }
    /// Only after a failure Mivu could not recover from; waiting for network or sign-in is not a bug to report.
    private func reportProblem(_ state: CoachTurnState) -> some View {
        Button("Report this problem") { reportContext = FeedbackContext(state) }.accessibilityIdentifier("coachReportProblem")
    }
    private func status(_ state: CoachTurnState) -> String {
        switch state {
        case .captured: String(localized: "Waiting to start")
        case .analyzing: String(localized: "Thinking…")
        case .waitingForConnection: coach.connection.planNotEligible ? String(localized: "Your ChatGPT plan can’t be used in other apps.")
            : coach.connection.accountState == .planPermissionMissing ? String(localized: "Enable ChatGPT plan usage")
            : String(localized: "Connect ChatGPT in Settings to continue")
        case .waitingForNetwork: String(localized: "Offline. I'll reply when you're back online.")
        case .needsRetry: String(localized: "Couldn't finish. Your message is saved.")
        case .needsClarification: String(localized: "I need a little more detail. Reply with it, or edit the record.")
        case .completed: String(localized: "Completed")
        }
    }
}

private extension CoachDestination {
    var linkTitle: String {
        switch self {
        case .settings: String(localized: "Open Settings")
        case .profiles: String(localized: "Open local profiles")
        case .connection: String(localized: "Open ChatGPT connection")
        case .nutritionSource: String(localized: "Open nutrition source")
        case .backup: String(localized: "Open backup and Files")
        }
    }
}

/// Shows its content only when its full height fits; unlike `ViewThatFits`, a hidden one stays out of VoiceOver.
private struct ShownIfItFits<Content: View>: View {
    @ViewBuilder var content: Content
    // Starts hidden, so nothing flashes before the first measurement.
    @State private var needs: CGFloat = .infinity
    @State private var room: CGFloat = 0

    var body: some View {
        // Color.clear takes exactly the offered height; a hidden copy measures the content's full height.
        Color.clear
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { room = $0 }
            .background {
                content.fixedSize(horizontal: false, vertical: true).hidden().accessibilityHidden(true)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { needs = $0 }
            }
            .overlay { if needs <= room { content } }
    }
}

/// Decodes a small tile off the main thread once per photo, so typing in the composer never decodes full-size JPEGs.
/// It shares the app's photo permits, so eight tiles never decode beside a photo being prepared all at once.
private struct CoachDraftThumbnail: View {
    let id: UUID
    let data: Data
    let limiter: PhotoWorkLimiter
    @State private var image: CGImage?
    var body: some View {
        // The fill and hairline keep a pale or cut-out photo reading as a tile.
        Color.diaryRule.opacity(0.3)
            .overlay { if let image { Image(decorative: image, scale: 1).resizable().scaledToFill() } }
            .frame(width: 60, height: 60).clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Color.diaryRule, lineWidth: 0.5) }
            // A retake keeps the photo's ID but brings new bytes; the size tells them apart without comparing every byte.
            .task(id: "\(id)-\(data.count)") {
                let data = data
                // The nonisolated permit work runs off the main actor and belongs to this view's task, so leaving cancels it.
                let decoded = try? await limiter.withPermit { try DiaryPhotoLoader.decode(data, pixelSize: 240).image }
                guard !Task.isCancelled else { return }
                image = decoded
            }
    }
}
