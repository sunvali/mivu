import Charts
import SwiftUI

struct DiaryProgressView: View {
    @Bindable var model: DiaryViewModel
    let openDiary: () -> Void
    /// False beside the Coach chat, where Coach's own Pip is the only rig allowed to run.
    var showsCompanion = true
    @Environment(\.isWideLayout) private var isWide
    @Environment(\.duoPosture) private var posture
    @State private var range = ProgressRange.week
    @State private var showGoals = false
    @State private var showWeight = false
    @State private var showWorkout = false
    @State private var editingWeight: WeightEntry?
    @State private var openLetter: WeeklyLetter?
    /// Read here so turning Pip's observations off in Settings takes the letter away at once.
    @AppStorage(PipNoticeStore.enabledKey, store: DiaryLaunch.defaults) private var pipNoticesOn = true
    private var letter: WeeklyLetter? { pipNoticesOn ? model.weeklyLetter : nil }
    private func open(_ letter: WeeklyLetter) { openLetter = letter; model.markWeeklyLetterOpened() }
    @State private var selectedWeightDate: Date?
    /// The day picked on the calorie chart; it stays picked as the phone turns or folds.
    @State private var selectedDay: Date?
    @State private var scrollMemory = DuoScrollMemory()
    @State private var companionRuntime = CompanionRuntime(surface: .progress)
    @State private var companionVisible = false
    @State private var pipOnScreen = true
    @State private var thermalState = ProcessInfo.processInfo.thermalState
    @State private var pipEntered = false
    @State private var pipReaction: PipReaction?
    /// A requested one-shot; a fresh id replays the same pose (two taps in a row).
    private struct PipReaction: Equatable { let pose: CompanionPose; var level = 0; var id = UUID() }
    @State private var pipTaps = 0
    private struct PipRequest: Equatable {
        let celebrates: Bool?, playback: MotionPolicy.Playback, dark: Bool, reaction: PipReaction?
    }
    private static func lifetime(of pose: CompanionPose) -> TimeInterval {
        switch pose {
        case .progressRange: MivuMotion.progressRange
        case .progressTap: MivuMotion.progressTap
        default: MivuMotion.progressEntrance
        }
    }
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.openDiaryCoach) private var openChat

    struct ReportRequest: Equatable {
        let ownership: DiarySelectionOwnership?
        let generation: UInt64
        let date: String
        let range: ProgressRange
    }
    private struct LedgerRequest: Equatable {
        let ownership: DiarySelectionOwnership?
        let generation: UInt64
        let before: Int?
    }
    @State private var progress: CoachProgress?
    @State private var foods: [TopFood] = []
    @State private var loadedReport: ReportRequest?
    @State private var loadedSnapshot: ProgressSnapshot?
    @State private var reportRequestID = UUID()
    @State private var loadError: String?
    @State private var weightPage: DiaryRecordPage<WeightEntry>?
    @State private var weightBefore: Int?
    @State private var loadedWeights: LedgerRequest?
    @State private var weightRequestID = UUID()
    @State private var weightDates: [UUID: String] = [:]
    @State private var weightError: String?
    @State private var workoutPage: DiaryRecordPage<WorkoutSession>?
    @State private var workoutBefore: Int?
    @State private var loadedWorkouts: LedgerRequest?
    @State private var workoutRequestID = UUID()
    @State private var workoutDates: [UUID: String] = [:]
    @State private var workoutError: String?
    private var reportRequest: ReportRequest {
        ReportRequest(ownership: model.selection, generation: model.changeGeneration, date: today, range: range)
    }
    private var weightRequest: LedgerRequest { LedgerRequest(ownership: model.selection, generation: model.changeGeneration, before: weightBefore) }
    private var workoutRequest: LedgerRequest { LedgerRequest(ownership: model.selection, generation: model.changeGeneration, before: workoutBefore) }
    private var visibleProgress: CoachProgress? { Self.shows(loaded: loadedReport, for: reportRequest) ? progress : nil }
    /// The cards follow the range of the data they show, so a range switch keeps the last report until the new one lands.
    private var shownRange: ProgressRange { loadedReport?.range ?? range }
    /// A range or edit change keeps the last report on screen while the next loads; a new profile or day never shows the old one.
    static func shows(loaded: ReportRequest?, for request: ReportRequest) -> Bool {
        guard let loaded else { return false }
        return loaded.ownership == request.ownership && loaded.date == request.date
    }
    private var visibleWeights: [WeightEntry] { loadedWeights == weightRequest ? weightPage?.values ?? [] : [] }
    private var visibleWorkouts: [WorkoutSession] { loadedWorkouts == workoutRequest ? workoutPage?.values ?? [] : [] }
    struct WeightObservation: Identifiable {
        let label: String
        let date: Date
        let value: Double
        var id: String { label }
    }

    private var readModel: DiaryReadModel? { model.readModel }
    private var zone: String { readModel?.profile.timeZoneID ?? TimeZone.current.identifier }
    private var today: String {
        model.activeDay?.localDate ?? ProgressDate.label(Date(), zone: zone)
    }
    private var weightReport: WeightProgress? { visibleProgress?.weight }
    /// Built once per load, not per draw: Pip's taps and reactions redraw this view often.
    private var snapshot: ProgressSnapshot? { visibleProgress == nil ? nil : loadedSnapshot }
    var weights: [WeightObservation] {
        Self.weightObservations(progress: visibleProgress, zone: readModel?.profile.timeZoneID ?? TimeZone.current.identifier)
    }
    static func weightObservations(progress: CoachProgress?, zone: String) -> [WeightObservation] {
        (progress?.displayWeights ?? []).sorted { $0.localDate < $1.localDate }.compactMap { reference in
            guard let date = ProgressDate.date(reference.localDate, zone: zone) else { return nil }
            let entry = reference.record
            return WeightObservation(label: reference.localDate, date: date,
                                     value: entry.unit == "lb" ? entry.value * 0.45359237 : entry.value)
        }
    }
    nonisolated static func placesDayPanelInSecondary(splitAxis: Axis?) -> Bool { splitAxis != nil }
    private var splitAxis: Axis? { isWide ? .horizontal : posture == .table ? .vertical : nil }
    private func pane(scrollToDayOnPick: Bool = false, @ViewBuilder _ content: () -> some View) -> some View {
        let body = content()
        return ScrollViewReader { proxy in
            ScrollView { VStack(spacing: 12) { body }.padding(.horizontal, 20).padding(.bottom, 24) }
                .duoRestoresScroll(scrollMemory)
                .onChange(of: selectedDay) { _, picked in
                    guard scrollToDayOnPick, picked != nil else { return }
                    if reduceMotion { proxy.scrollTo("day", anchor: .top) }
                    else { withAnimation { proxy.scrollTo("day", anchor: .top) } }
                }
        }
    }
    @ViewBuilder private func primaryCards(_ snapshot: ProgressSnapshot, _ progress: CoachProgress) -> some View {
        // Unread, Pip's letter leads the screen; once opened it waits under More.
        if let letter, model.weeklyLetterUnread {
            WeeklyLetterRow(letter: letter) { open(letter) }.diaryProgressCard()
        }
        Picker("Range", selection: $range) {
            ForEach(ProgressRange.allCases) { Text($0.title).tag($0) }
        }
        .pickerStyle(.segmented)
        .accessibilityIdentifier("progressRange")
        // The last report stays on screen during a range switch, so a failed switch must still say so.
        if let loadError { loadFailure(loadError) }
        ProgressHeadlineCard(snapshot: snapshot, dates: dates(progress), companion: showsCompanion ? companion(snapshot.headline) : nil, onCompanionVisible: { pipOnScreen = $0 }, openDiary: openDiary,
                             selectedDate: $selectedDay)
            .duoScrollAnchor("headline", in: scrollMemory)
        // Single-column puts the day right under its chart; sideways and table splits lead the secondary pane with it.
        if !Self.placesDayPanelInSecondary(splitAxis: splitAxis) { dayPanel(snapshot, progress) }
        sectionTitle("Weight")
        NavigationLink { weightDetail } label: { ProgressWeightCard(snapshot: snapshot) }
            .buttonStyle(.plain).accessibilityIdentifier("openWeight").duoScrollAnchor("weight", in: scrollMemory)
    }
    private func dayPanel(_ snapshot: ProgressSnapshot, _ progress: CoachProgress) -> some View {
        ProgressDayPanel(model: model, snapshot: snapshot, weights: progress.displayWeights ?? [], selectedDate: $selectedDay)
            .duoScrollAnchor("day", in: scrollMemory)
    }
    @ViewBuilder private func secondaryCards(_ snapshot: ProgressSnapshot, _ progress: CoachProgress) -> some View {
        if Self.placesDayPanelInSecondary(splitAxis: splitAxis) { dayPanel(snapshot, progress) }
        sectionTitle("Average day")
        detail("progressMacros", String(localized: "Macros"), content: { snapshot, _ in ProgressDetails.macros(snapshot) }) { ProgressMacrosCard(snapshot: snapshot) }
            .duoScrollAnchor("macros", in: scrollMemory)
        sectionTitle("More")
        more(snapshot, progress).duoScrollAnchor("more", in: scrollMemory)
    }
    private var selectedWeight: WeightObservation? {
        guard let selectedWeightDate else { return nil }
        return weights.min {
            abs($0.date.timeIntervalSince(selectedWeightDate)) < abs($1.date.timeIntervalSince(selectedWeightDate))
        }
    }
    private var weightAxisDates: [Date] {
        let dates = weights.map(\.date)
        guard dates.count > 5 else { return dates }
        let last = dates.count - 1
        return [0, last / 4, last / 2, last * 3 / 4, last].map { dates[$0] }
    }

    var body: some View {
        Group {
            // Sideways the cards sit in two columns; on a table the chart stands above the details. Each pane scrolls alone.
            if let axis = splitAxis, readModel != nil, let snapshot, let progress = visibleProgress {
                DuoSplit(axis: axis) {
                    pane { primaryCards(snapshot, progress) }.accessibilityIdentifier("progressPrimaryColumn")
                } secondary: {
                    pane(scrollToDayOnPick: true) { secondaryCards(snapshot, progress) }.accessibilityIdentifier("progressSecondaryColumn")
                }
            } else {
                // A plain stack, not a List: List kept stale row heights after a range change and let cards overlap.
                pane {
                    if readModel != nil, let snapshot, let progress = visibleProgress {
                        primaryCards(snapshot, progress)
                        secondaryCards(snapshot, progress)
                    } else if model.selection != nil {
                        if let loadError { loadFailure(loadError) } else { ProgressView("Loading progress…").padding(.top, 40) }
                    } else {
                        ContentUnavailableView("Choose your diary", systemImage: "person.crop.circle")
                    }
                }
                .accessibilityIdentifier("progressList")
            }
        }
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle("Progress")
        .sheet(isPresented: $showWorkout) { WorkoutEditorView(model: model, localDate: today) }
        .sheet(isPresented: $showGoals) { GoalEditorView(model: model) }
        .sheet(isPresented: $showWeight) { MorningWeightEditorView(model: model) }
        .sheet(item: $editingWeight) { WeightCorrectionView(model: model, entry: $0, localDate: weightDate($0)) }
        .sheet(item: $openLetter) { WeeklyLetterSheet(letter: $0) }
        // The letter first: its card leads the screen, so it must not push the cards down after they show.
        .task(id: reportRequest) { await model.loadWeeklyLetter(); await reloadProgress() }
        // Keyed on visibility too: leaving the tab stops Pip, and coming back must start the rig again.
        .task(id: PipRequest(celebrates: snapshot?.headline.celebrates, playback: playback, dark: colorScheme == .dark, reaction: pipReaction)) {
            guard showsCompanion, let snapshot else { return }
            // Scrolled away or under a sheet, he must not keep drawing.
            guard playback != .hidden else { companionRuntime.stop(); pipReaction = nil; return }
            await companionRuntime.select(CharacterCatalog.bundled.resolve("pip"))
            await companionRuntime.attach(eligible: true)
            // A one-shot first (entrance, range switch, tap), then back to holding the chart.
            let reaction = pipReaction?.pose ?? (pipEntered ? nil : (snapshot.headline.celebrates ? .progressEntranceCheer : .progressEntrance))
            pipEntered = true
            if let reaction, playback == .animated {
                var output = CompanionOutput(pose: reaction, playback: .animated, reactionID: UUID(), nextDeadline: nil)
                output.tapLevel = pipReaction?.level ?? 0
                await companionRuntime.apply(output, darkMode: colorScheme == .dark, surface: .progress)
                try? await Task.sleep(for: .seconds(Self.lifetime(of: reaction)))
                guard !Task.isCancelled else { return }
                // Clearing the request reruns this task, which settles Pip back into holding the chart.
                if pipReaction != nil { pipReaction = nil; return }
            }
            await companionRuntime.apply(companionOutput(snapshot.headline), darkMode: colorScheme == .dark, surface: .progress)
        }
        .onChange(of: splitAxis) { scrollMemory.layoutChanged(order: ["headline", "day", "weight", "macros", "more"]) }
        .onChange(of: range) { _, _ in pipReaction = PipReaction(pose: .progressRange); selectedDay = nil }
        .onAppear { companionVisible = showsCompanion }
        .onReceive(NotificationCenter.default.publisher(for: ProcessInfo.thermalStateDidChangeNotification).receive(on: RunLoop.main)) { _ in
            thermalState = ProcessInfo.processInfo.thermalState
        }
        .onChange(of: scenePhase) { _, phase in
            // A suspended app misses thermal notifications.
            if phase == .active { thermalState = ProcessInfo.processInfo.thermalState }
        }
        .onDisappear { companionVisible = false; pipEntered = false; if showsCompanion { companionRuntime.stop() } }
        .onChange(of: model.selection) { _, _ in
            selectedWeightDate = nil; selectedDay = nil
            weightBefore = nil; workoutBefore = nil; editingWeight = nil; openLetter = nil
            showGoals = false; showWeight = false; showWorkout = false
        }
    }

    /// Today's "Meals" heading style.
    private func sectionTitle(_ title: LocalizedStringKey) -> some View {
        Text(title).font(.title3.weight(.bold)).foregroundStyle(Color.diaryText)
            .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 12)
            .accessibilityAddTraits(.isHeader)
    }

    /// Everything else, one line each, a tap deeper.
    private func more(_ snapshot: ProgressSnapshot, _ progress: CoachProgress) -> some View {
        VStack(spacing: 0) {
            moreLink("progressCalendar", String(localized: "Calendar"), "calendar", value: String(localized: "\(snapshot.loggedDays) of \(snapshot.days.count) days logged")) {
                ProgressDetail(title: String(localized: "Calendar"), model: model, range: range, today: today) { snapshot, _ in ProgressDetails.calendar(snapshot) }
            }
            Divider()
            moreLink("progressCalories", String(localized: "Calories"), "flame", value: snapshot.averageKcal.map { String(localized: "avg \(kcal($0))") } ?? String(localized: "No complete days")) {
                ProgressDetail(title: String(localized: "Calories"), model: model, range: range, today: today) { snapshot, _ in ProgressDetails.calories(snapshot) }
            }
            Divider()
            moreLink("progressBurn", String(localized: "Estimated burn"), "bolt.heart", value: snapshot.burnSummary) {
                ProgressDetail(title: String(localized: "Estimated burn"), model: model, range: range, today: today) { snapshot, _ in ProgressDetails.burn(snapshot) }
            }
            Divider()
            moreLink("progressTopFoods", String(localized: "Top foods"), "fork.knife", value: foods.first?.name ?? String(localized: "None yet")) {
                ProgressDetail(title: String(localized: "Top foods"), model: model, range: range, today: today, foodLimit: 200) { _, foods in ProgressDetails.foods(foods) }
            }
            let exposures = (progress.exposures ?? []).filter { $0.localDate >= ProgressSnapshot.rangeStart(progress, range) }
            ForEach(FoodWatch.exposureSubjects(tags: model.readModel?.profile.dietTags ?? [], exposures: exposures), id: \.self) { subject in
                let marked = exposures.filter { $0.check.about == subject }, dayCount = Set(marked.map(\.localDate)).count
                Divider()
                moreLink("progressExposure-" + subject, FoodWatch.exposureTitle(subject), "exclamationmark.triangle",
                         // Not "None yet": unmarked foods are not gluten-free days.
                         value: dayCount == 0 ? String(localized: "No marked foods") : String(localized: "Days: \(dayCount)")) {
                    FoodExposureDetail(title: FoodWatch.exposureTitle(subject), exposures: marked)
                }
            }
            Divider()
            moreLink("openWorkouts", String(localized: "Workouts"), "figure.run", value: String(localized: "\(progress.workoutTotal ?? 0) recorded")) { workoutList }
            if let letter, !model.weeklyLetterUnread {
                Divider()
                Button { open(letter) } label: { moreRow(String(localized: "Pip’s letter"), "envelope", value: letter.dates) }
                    .buttonStyle(.plain).accessibilityIdentifier("progressPipLetter")
            }
            Divider()
            Button { showGoals = true } label: { moreRow(String(localized: "Goals"), "target", value: String(localized: "Manage")) }
                .buttonStyle(.plain).accessibilityIdentifier("progressGoals")  // Settings owns "editGoals"; this stack keeps every row on screen
        }
        .padding(.horizontal, 16).padding(.vertical, 4)
        .background(Color.diarySurface, in: RoundedRectangle(cornerRadius: 24))
    }

    private func moreLink<Destination: View>(_ id: String, _ title: String, _ symbol: String, value: String,
                                             @ViewBuilder destination: () -> Destination) -> some View {
        NavigationLink(destination: destination) { moreRow(title, symbol, value: value) }
            .buttonStyle(.plain).accessibilityIdentifier(id)
    }

    private func moreRow(_ title: String, _ symbol: String, value: String) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).foregroundStyle(Color.diaryAccent).frame(width: 24).accessibilityHidden(true)
            Text(title).foregroundStyle(Color.diaryText)
            Spacer(minLength: 8)
            Text(value).foregroundStyle(Color.diarySecondary).lineLimit(1)
            Image(systemName: "chevron.forward").font(.caption.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
        }
        .frame(minHeight: 52).contentShape(Rectangle())
    }

    private func detail<Card: View, Content: View>(_ id: String, _ title: String, foodLimit: Int = 0,
                                                   @ViewBuilder content: @escaping (ProgressSnapshot, [TopFood]) -> Content,
                                                   @ViewBuilder card: () -> Card) -> some View {
        NavigationLink {
            ProgressDetail(title: title, model: model, range: range, today: today, foodLimit: foodLimit, content: content)
        } label: { card() }
            .buttonStyle(.plain).accessibilityIdentifier(id)
    }

    private var playback: MotionPolicy.Playback {
        MotionPolicy.playback(reduceMotion: reduceMotion, thermalState: thermalState, sceneActive: scenePhase == .active, selected: companionVisible,
                              visible: pipOnScreen, covered: showWorkout || showGoals || showWeight || editingWeight != nil || openLetter != nil)
    }
    /// Pip leans in over the chart: excited on a good period, a calm smile otherwise; never a sad pose.
    private func companionOutput(_ headline: ProgressHeadline) -> CompanionOutput {
        CompanionOutput(pose: headline.celebrates ? .presentingCheer : .presentingCalm, playback: playback == .animated ? .animated : .staticPose, reactionID: nil, nextDeadline: nil)
    }
    private func companion(_ headline: ProgressHeadline) -> CompanionView {
        CompanionView(presentation: companionOutput(headline), darkMode: colorScheme == .dark, size: typeSize.isAccessibilitySize ? 120 : 150,
                      runtime: companionRuntime, surface: .progress) { _ in
            // Each tap plays the next silly gesture.
            pipReaction = PipReaction(pose: .progressTap, level: pipTaps); pipTaps += 1
        }
    }
    @ViewBuilder private func loadFailure(_ message: String) -> some View {
        Text(message).foregroundStyle(Color.diaryError)
        Button("Retry loading progress") { Task { await reloadProgress() } }.frame(minHeight: 44)
    }
    private func dates(_ progress: CoachProgress) -> String {
        let format = shownRange.days > 30 ? "MMM d, yyyy" : "MMM d"
        return "\(DiaryWeek.format(ProgressSnapshot.rangeStart(progress, shownRange), format)) – \(DiaryWeek.format(progress.endLocalDate, format))"
    }
    private var weightDetail: some View {
        List {
            if let latest = visibleProgress?.latestWeight?.record {
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Latest measurement").font(.subheadline).foregroundStyle(Color.diarySecondary)
                        Text("\(latest.value.formatted()) \(latest.shownUnit)").font(.largeTitle.weight(.semibold)).monospacedDigit().foregroundStyle(Color.diaryWeight)
                        Text(weightDate(latest)).font(.subheadline).foregroundStyle(Color.diarySecondary)
                    }.padding(.vertical, 8)
                }.listRowBackground(Color.diarySummarySurface)
            }
                Section {
                    if weights.isEmpty {
                        Text("Insufficient measurements for a weight trend.")
                    } else {
                        Chart(weights) { point in
                            if weights.count >= 2 {
                                LineMark(x: .value("Date", point.date, unit: .day), y: .value("Weight kg", point.value))
                                    .foregroundStyle(Color.diaryWeight)
                            }
                            PointMark(x: .value("Date", point.date, unit: .day), y: .value("Weight kg", point.value))
                                .foregroundStyle(Color.diaryWeight)
                        }
                        .environment(\.layoutDirection, .leftToRight)
                        .chartXSelection(value: $selectedWeightDate)
                        .chartGesture { proxy in
                            SpatialTapGesture()
                                .onEnded { proxy.selectXValue(at: $0.location.x) }
                        }
                        .chartXAxis {
                            AxisMarks(values: weightAxisDates) { axis in
                                AxisGridLine()
                                AxisTick()
                                if let date = axis.as(Date.self),
                                   let point = weights.first(where: { $0.date == date }) {
                                    AxisValueLabel { Text(String(point.label.suffix(5))) }
                                }
                            }
                        }
                        .frame(height: 180)
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("weightChart")
                        if weights.count < 2 { Text("One measurement; a trend needs another date.") }
                        if let selectedWeight {
                            Text("Selected \(selectedWeight.label): \(selectedWeight.value.formatted(.number.precision(.fractionLength(1)))) kg")
                                .accessibilityIdentifier("selectedWeight")
                        }
                    }
                    Text(weightSummary).font(.subheadline).foregroundStyle(Color.diarySecondary)
                        .accessibilityIdentifier("weightChartSummary")

                } header: {
                    Label { Text("Measurements · \(range.title)") } icon: { Image(systemName: "chart.xyaxis.line").foregroundStyle(Color.diaryWeight) }
                }
                .listRowBackground(Color.diaryChartSurface)

            Section("Measurement ledger") {
                    if let weightError {
                        Text(weightError).foregroundStyle(Color.diaryError)
                        Button("Retry loading measurements") { Task { await loadWeights() } }.frame(minHeight: 44)
                    } else if loadedWeights != weightRequest { ProgressView("Loading measurements…") }
                    ForEach(visibleWeights.sorted { $0.measuredAt > $1.measuredAt }) { entry in
                        Button { editingWeight = entry } label: {
                            LabeledContent(weightDate(entry), value: "\(entry.value.formatted()) \(entry.shownUnit)")
                                .foregroundStyle(Color.diaryText).monospacedDigit().frame(minHeight: 44)
                        }.accessibilityIdentifier("editWeight")
                        .contextMenu { askPipButton("askPipWeight", weightPrompt(entry)) }
                        .swipeActions(edge: .leading) { askPipButton("askPipWeight", weightPrompt(entry)).tint(.diaryAccent) }
                        .accessibilityAction(named: "Ask Pip", weightPrompt(entry))
                    }
                    if loadedWeights == weightRequest, weightPage?.hasMore == true {
                        Button("Older measurements") { weightBefore = weightPage?.cursor }.frame(minHeight: 44)
                    }
                    if weightBefore != nil {
                        Button("Latest measurements") { weightBefore = nil }.frame(minHeight: 44)
                    }
                }
            Section {
                Button { showWeight = true } label: { Label("Add weight manually", systemImage: "plus").frame(minHeight: 44) }
                    .accessibilityIdentifier("logWeight")
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle("Weight").navigationBarTitleDisplayMode(.inline)
        .task(id: weightRequest) { await loadWeights() }
        .toolbar(.hidden, for: .tabBar)
    }

    private var workoutList: some View {
        List {
                Section {
                    Button("Add workout manually") { showWorkout = true }
                        .frame(minHeight: 44).accessibilityIdentifier("logWorkout")
                    if let workoutError {
                        Text(workoutError).foregroundStyle(Color.diaryError)
                        Button("Retry loading workouts") { Task { await loadWorkouts() } }.frame(minHeight: 44)
                    } else if loadedWorkouts != workoutRequest { ProgressView("Loading workouts…") }
                    else if visibleWorkouts.isEmpty {
                        Text("No workouts recorded yet.").foregroundStyle(Color.diarySecondary)
                    }
                    ForEach(visibleWorkouts.sorted { $0.performedAt > $1.performedAt }) { session in
                        NavigationLink {
                            WorkoutDetailView(model: model, sessionID: session.id)
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(session.kind.title).font(.headline)
                                Text("\(workoutDate(session)) · \(session.durationMinutes) minutes")
                                    .font(.subheadline).foregroundStyle(Color.diarySecondary)
                                if let source = WorkoutDetailPresentation(session: session).sourceLine {
                                    Text(source).font(.subheadline).foregroundStyle(Color.diarySecondary)
                                }
                            }
                            .frame(minHeight: 44, alignment: .leading)
                        }
                        .accessibilityIdentifier("workoutRow")
                        // Health workouts never go to Coach, so they offer no Ask Pip.
                        .contextMenu { if !session.isFromHealth { askPipButton("askPipWorkout", workoutPrompt(session)) } }
                        .swipeActions(edge: .leading) { if !session.isFromHealth { askPipButton("askPipWorkout", workoutPrompt(session)).tint(.diaryAccent) } }
                        .accessibilityActions { if !session.isFromHealth { Button("Ask Pip", action: workoutPrompt(session)) } }
                    }
                    if loadedWorkouts == workoutRequest, workoutPage?.hasMore == true {
                        Button("Older workouts") { workoutBefore = workoutPage?.cursor }.frame(minHeight: 44)
                    }
                    if workoutBefore != nil {
                        Button("Latest workouts") { workoutBefore = nil }.frame(minHeight: 44)
                    }
                } header: {
                    Label { Text("Workouts") } icon: { Image(systemName: "figure.run").foregroundStyle(Color.diaryWorkout) }
                }

        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle("Workouts").navigationBarTitleDisplayMode(.inline)
        .task(id: workoutRequest) { await loadWorkouts() }
        .toolbar(.hidden, for: .tabBar)
    }

    private func weightDate(_ entry: WeightEntry) -> String {
        entry.dayID.flatMap { weightDates[$0] }
            ?? (visibleProgress?.latestWeight?.record.id == entry.id ? visibleProgress?.latestWeight?.localDate : nil)
            ?? ProgressDate.label(entry.measuredAt, zone: readModel?.profile.timeZoneID ?? TimeZone.current.identifier)
    }

    private var weightSummary: String {
        let samples = weights.map { String(localized: "\($0.label): \($0.value.formatted(.number.precision(.fractionLength(1)))) kg") }
        let average = weightReport?.currentSevenDayAverageKg.map { String(localized: "Seven-day average \($0.formatted(.number.precision(.fractionLength(1)))) kg from \(weightReport!.currentSevenDayObservedCount) dates.") }
            ?? String(localized: "Seven-day average: insufficient data.")
        let change = weightReport?.changeFromSevenDaysAgoKg.map { String(localized: "Seven-day change \($0.formatted(.number.precision(.fractionLength(1)))) kg.") }
            ?? String(localized: "Seven-day change: insufficient data.")
        return String(localized: "Weight chart: \(weights.count) measured dates.") + " " + average + " " + change + " " + samples.joined(separator: "; ")
    }
    private func askPipButton(_ id: String, _ action: @escaping () -> Void) -> some View {
        Button("Ask Pip", systemImage: "sparkles", action: action).accessibilityIdentifier(id)
    }
    private func weightPrompt(_ entry: WeightEntry) -> () -> Void {
        let text = String(localized: "Weight · \(entry.value.formatted()) \(entry.shownUnit) · \(DiaryWeek.format(weightDate(entry), "EEE d MMM"))")
        return { askPip(.weight(weightID: entry.id), text, day: entry.dayID) }
    }
    private func workoutPrompt(_ session: WorkoutSession) -> () -> Void {
        let text = String(localized: "\(session.kind.title) · \(session.durationMinutes) min · \(DiaryWeek.format(workoutDate(session), "EEE d MMM"))")
        return { askPip(.workout(workoutID: session.id), text, day: session.dayID) }
    }
    private func askPip(_ target: CoachReply.Target, _ excerpt: String, day: UUID?) {
        guard let selection = model.selection else { return }
        openChat(day.map { .day($0) }, reply: CoachReply(target: target, excerpt: String(excerpt.prefix(280))), expectedSelection: selection)
    }

    private func workoutDate(_ session: WorkoutSession) -> String {
        workoutDates[session.dayID]
            ?? ProgressDate.label(session.performedAt, zone: readModel?.profile.timeZoneID ?? TimeZone.current.identifier)
    }

    private func reloadProgress() async {
        let key = reportRequest, requestID = UUID()
        guard let ownership = key.ownership, model.selection == ownership else { return }
        reportRequestID = requestID; loadError = nil
        do {
            let value = try await Self.loadProgress(model: model, endingOn: key.date, days: ProgressSnapshot.loadDays(key.range))
            let top = try await model.store.topFoods(from: ProgressSnapshot.rangeStart(value, key.range), through: value.endLocalDate, limit: 4, expectedProfileID: ownership.identity.profileID)
            guard !Task.isCancelled, model.selection == ownership, reportRequest == key, reportRequestID == requestID else { return }
            loadedSnapshot = ProgressSnapshot(progress: value, range: key.range, zone: zone, today: key.date)
            progress = value; foods = top; loadedReport = key
        } catch {
            guard !Task.isCancelled, model.selection == ownership, reportRequest == key, reportRequestID == requestID else { return }
            loadError = String(localized: "Could not load progress. Your diary is preserved."); return
        }
    }

    static func loadProgress(model: DiaryViewModel, endingOn: String, days: Int) async throws -> CoachProgress {
        guard let ownership = model.selection else { throw DiaryError.wrongOwner }
        let generation = model.changeGeneration
        let report = try await model.store.progressForDisplay(endingOn: endingOn, days: days, expectedProfileID: ownership.identity.profileID)
        guard !Task.isCancelled, model.selection == ownership else { throw DiaryError.wrongOwner }
        guard model.changeGeneration == generation else { throw DiaryError.staleRevision }
        return report
    }

    private func loadWeights() async {
        let key = weightRequest, requestID = UUID()
        guard let ownership = key.ownership, model.selection == ownership else { return }
        weightRequestID = requestID; weightError = nil
        do {
            let page = try await model.store.weightHistory(before: key.before, expectedProfileID: ownership.identity.profileID)
            var dates: [UUID: String] = [:]
            for id in Set(page.values.compactMap(\.dayID)) {
                guard !Task.isCancelled, model.selection == ownership, weightRequest == key, weightRequestID == requestID else { return }
                dates[id] = try await model.store.trackingDay(id: id, expectedProfileID: ownership.identity.profileID).localDate
            }
            guard !Task.isCancelled, model.selection == ownership, weightRequest == key, weightRequestID == requestID else { return }
            weightPage = page; weightDates = dates; loadedWeights = key
        } catch {
            guard !Task.isCancelled, model.selection == ownership, weightRequest == key, weightRequestID == requestID else { return }
            weightError = String(localized: "Could not load measurements. Your diary is preserved.")
        }
    }

    private func loadWorkouts() async {
        let key = workoutRequest, requestID = UUID()
        guard let ownership = key.ownership, model.selection == ownership else { return }
        workoutRequestID = requestID; workoutError = nil
        do {
            let page = try await model.store.workoutHistory(before: key.before, expectedProfileID: ownership.identity.profileID)
            var dates: [UUID: String] = [:]
            for id in Set(page.values.map(\.dayID)) {
                guard !Task.isCancelled, model.selection == ownership, workoutRequest == key, workoutRequestID == requestID else { return }
                dates[id] = try await model.store.trackingDay(id: id, expectedProfileID: ownership.identity.profileID).localDate
            }
            guard !Task.isCancelled, model.selection == ownership, workoutRequest == key, workoutRequestID == requestID else { return }
            workoutPage = page; workoutDates = dates; loadedWorkouts = key
        } catch {
            guard !Task.isCancelled, model.selection == ownership, workoutRequest == key, workoutRequestID == requestID else { return }
            workoutError = String(localized: "Could not load workouts. Your diary is preserved.")
        }
    }
}

struct WorkoutDetailView: View {
    @Bindable var model: DiaryViewModel
    let sessionID: UUID
    private struct WorkoutEdit: Identifiable {
        let session: WorkoutSession
        let localDate: String
        var id: UUID { session.id }
    }
    @State private var editingWorkout: WorkoutEdit?
    @State private var pendingDeletion: WorkoutSession?
    @State private var ownership: DiarySelectionOwnership?
    @State private var session: WorkoutSession?
    @State private var day: TrackingDay?
    @State private var loadedGeneration: UInt64?
    @State private var requestID = UUID()
    @State private var loadError: String?
    @State private var loading = true
    @State private var deleting = false
    @Environment(\.dismiss) private var dismiss

    init(model: DiaryViewModel, sessionID: UUID) {
        self.model = model; self.sessionID = sessionID
        _ownership = State(initialValue: model.selection)
    }

    private var currentSession: WorkoutSession? {
        model.selection == ownership && loadedGeneration == model.changeGeneration ? session : nil
    }

    var body: some View {
        List {
            if let session = currentSession {
                Section {
                    Text(session.kind.title).font(.title2.weight(.semibold))
                    Text("\(session.durationMinutes) minutes")
                    Text(session.timePrecision == .dateOnly ? String(localized: "Time unspecified") : session.performedAt.formatted(date: .omitted, time: .shortened))
                    Text(WorkoutDetailPresentation(session: session).burnLine)
                    if let source = WorkoutDetailPresentation(session: session).sourceLine { Text(source).foregroundStyle(Color.diarySecondary) }
                    // shortcut: only today's workouts are checked for overlap; upgrade if past-day receipts need the warning.
                    if let cover = ExerciseCredit.daily(model.readModel?.workouts ?? []).coveredBy[session.id] {
                        WorkoutOverlapWarning(model: model, workout: session, coveredBy: cover)
                    }
                }
                Section {
                    if session.exercises.isEmpty { Text("No exercise details recorded.") }
                    ForEach(session.exercises.indices, id: \.self) { exerciseIndex in
                        let exercise = session.exercises[exerciseIndex]
                        VStack(alignment: .leading) {
                            Text(exercise.name).font(.headline).directionFromContent(exercise.name)
                            ForEach(exercise.sets.indices, id: \.self) { index in
                                let set = exercise.sets[index]
                                Text(set.line(number: index + 1))
                            }
                        }
                    }
                } header: {
                    Label { Text("Exercises") } icon: { Image(systemName: "dumbbell").foregroundStyle(Color.diaryWorkout) }
                }
                Section {
                    if WorkoutDetailPresentation(session: session).canEdit {
                        Button("Edit workout") {
                            guard let day else { return }
                            editingWorkout = WorkoutEdit(session: session, localDate: day.localDate)
                        }.frame(minHeight: 44)
                            .accessibilityIdentifier("editWorkout")
                    }
                    Button("Delete workout", role: .destructive) {
                        pendingDeletion = session
                    }.frame(minHeight: 44).accessibilityIdentifier("deleteWorkout")
                }
                if let message = model.errorMessage {
                    Section { Label(LocalizedStringKey(message), systemImage: "exclamationmark.circle").foregroundStyle(Color.diaryError) }
                }
            } else if loading { ProgressView("Loading workout…") }
            else {
                ContentUnavailableView(loadError ?? String(localized: "Workout unavailable"), systemImage: "figure.run")
                Button("Reload workout") { Task { await loadSession() } }.frame(minHeight: 44)
            }
        }
        .disabled(deleting)
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .listStyle(.plain)
        .navigationTitle("Workout")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
        .alert(deletionTitle, isPresented: Binding(get: { pendingDeletion != nil }, set: { if !$0 { pendingDeletion = nil } }), presenting: pendingDeletion) { session in
            Button("Delete workout", role: .destructive) {
                guard let ownership, model.selection == ownership, !deleting else { return }
                let owner = ownership.identity.profileID
                deleting = true
                Task {
                    guard model.selection == ownership else { deleting = false; return }
                    let success = await model.change {
                        try await model.store.deleteWorkout(id: session.id, expectedRevision: session.revision, expectedProfileID: owner)
                    }
                    deleting = false
                    if success && model.selection == ownership { dismiss() }
                }
            }
            Button("Cancel", role: .cancel) { pendingDeletion = nil }
        } message: { session in
            if session.isFromHealth {
                Text("This removes only this workout and its exercise details. Meals, weights and other workouts are preserved. It won't be imported again.")
            } else {
                Text("This removes only this workout and its exercise details. Meals, weights and other workouts are preserved.")
            }
        }
        .task(id: model.changeGeneration) { await loadSession() }
        .onChange(of: model.selection) { _, selected in
            pendingDeletion = nil; editingWorkout = nil
            if selected != ownership { dismiss() }
        }
        .sheet(item: $editingWorkout) { edit in
            WorkoutEditorView(model: model, localDate: edit.localDate, session: edit.session)
        }
    }

    private var deletionTitle: String {
        guard let session = pendingDeletion else { return String(localized: "Delete workout?") }
        return session.kind.deletionTitle(on: day?.localDate)
    }

    private func loadSession() async {
        guard let ownership, model.selection == ownership else { return }
        let generation = model.changeGeneration, request = UUID()
        requestID = request; loading = true; loadError = nil
        do {
            let value = try await model.store.workout(id: sessionID, expectedProfileID: ownership.identity.profileID)
            guard !Task.isCancelled, model.selection == ownership, model.changeGeneration == generation, requestID == request else { return }
            let recordedDay = try await model.store.trackingDay(id: value.dayID, expectedProfileID: ownership.identity.profileID)
            guard !Task.isCancelled, model.selection == ownership, model.changeGeneration == generation, requestID == request else { return }
            session = value; day = recordedDay; loadedGeneration = generation; loading = false
        } catch {
            guard !Task.isCancelled, model.selection == ownership, model.changeGeneration == generation, requestID == request else { return }
            session = nil; day = nil; loading = false
            loadError = String(localized: "Could not load this workout. It may have been removed.")
        }
    }

}

// Whole sentences per kind, so a language can inflect or reorder the kind word.
extension WorkoutKind {
    var title: String {
        switch self {
        case .strength: String(localized: "Strength")
        case .cardio: String(localized: "Cardio")
        case .other: String(localized: "Other")
        }
    }

    func factLine(minutes: Int) -> String {
        switch self {
        case .strength: String(localized: "Strength, \(minutes) minutes.")
        case .cardio: String(localized: "Cardio, \(minutes) minutes.")
        case .other: String(localized: "Other, \(minutes) minutes.")
        }
    }

    func savedLine(minutes: Int) -> String {
        switch self {
        case .strength: String(localized: "Workout saved: strength, \(minutes) minutes.")
        case .cardio: String(localized: "Workout saved: cardio, \(minutes) minutes.")
        case .other: String(localized: "Workout saved: other, \(minutes) minutes.")
        }
    }

    func deletionTitle(on localDate: String?) -> String {
        guard let localDate else {
            switch self {
            case .strength: return String(localized: "Delete strength workout on its recorded day?")
            case .cardio: return String(localized: "Delete cardio workout on its recorded day?")
            case .other: return String(localized: "Delete other workout on its recorded day?")
            }
        }
        switch self {
        case .strength: return String(localized: "Delete strength workout on \(localDate)?")
        case .cardio: return String(localized: "Delete cardio workout on \(localDate)?")
        case .other: return String(localized: "Delete other workout on \(localDate)?")
        }
    }
}

extension WorkoutSet {
    func line(number: Int) -> String {
        guard let loadKg else { return String(localized: "Set \(number): \(repetitions) repetitions · bodyweight") }
        return String(localized: "Set \(number): \(repetitions) repetitions · \(loadKg.formatted()) kg")
    }
}
