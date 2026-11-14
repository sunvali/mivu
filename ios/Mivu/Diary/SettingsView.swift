import SwiftUI

struct SettingsView: View {
    @Bindable var model: DiaryViewModel
    @Bindable var connection: ChatGPTConnection
    let nutritionKeys: NutritionAPIKeyStore
    let destination: CoachDestination?
    @Binding var companionSelection: CompanionSelection
    @State private var nutritionDraft = NutritionKeyDraft()
    @AppStorage("coachSuggestionsEnabled", store: DiaryLaunch.defaults) private var suggestionsEnabled = true
    @AppStorage("coachSuggestionsCollapsed", store: DiaryLaunch.defaults) private var suggestionsCollapsed = false
    @AppStorage("coachHiddenSuggestions", store: DiaryLaunch.defaults) private var hiddenSuggestions = ""
    @State private var nutritionConfigured = false
    @State private var profileName = ""
    @State private var creatingProfile = false
    @State private var pendingDeletion: DiaryProfile?
    @State private var pendingRowDeletion: DiaryProfile?
    @State private var showDiagnostic = false
    @State private var showConnectionDiagnostic = false
    @State private var replacingKey: KeyService?
    @State private var removingKey: KeyService?
    @State private var showGoals = false
    @State private var showPipStickers = false
    @State private var sharingMivu = false
    @State private var showSnapItShortcuts = false
    @State private var showOnboarding = false
    @State private var fields = DiaryPreferencesDraft()
    @State private var linkedSection: SettingsSection?
    @State private var openedInitialDestination = false
    @Environment(\.dismiss) private var dismiss
    @State private var showDiscard = false
    private var hasUnsavedChanges: Bool { fields.isDirty || !nutritionDraft.text.isEmpty }

    private enum SettingsSection: Hashable {
        case profiles, preferences, backup, connection, nutritionSource, feedback
    }
    var body: some View {
        List {
            Section {
                NavigationLink(value: SettingsSection.profiles) {
                    HStack(spacing: 16) {
                        Image(systemName: "person.crop.circle.fill")
                            .font(.largeTitle).foregroundStyle(Color.diaryProtein).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(model.readModel?.profile.name ?? String(localized: "Local profiles")).font(.title3.weight(.semibold))
                            Text("Private diary on this iPhone").font(.subheadline).foregroundStyle(Color.diarySecondary)
                        }
                    }.frame(minHeight: 72)
                }.accessibilityIdentifier("localProfiles")
            }
            companionSection
            if model.readModel != nil {
                DaySettingsSection(readModel: model.readModel)
                Section("Setup") {
                    Button { showGoals = true } label: { settingsRow(String(localized: "Goals"), symbol: "scope", color: .diaryAccent) }
                        .accessibilityIdentifier("editGoals")
                    Button { showOnboarding = true } label: { settingsRow(String(localized: "Redo setup with Pip"), symbol: "pawprint", color: .diaryProtein) }
                        .accessibilityIdentifier("redoOnboarding")
                    Button { showSnapItShortcuts = true } label: { settingsRow(String(localized: "Snap It shortcuts"), symbol: "camera.fill", color: .diaryAccent) }
                        .accessibilityIdentifier("snapItShortcuts")
                    NavigationLink(value: SettingsSection.preferences) { settingsRow(String(localized: "Diary preferences"), symbol: "list.bullet.rectangle", color: .diaryCarbs) }
                        .accessibilityIdentifier("diaryPreferences")
                    NavigationLink(value: SettingsSection.backup) { settingsRow(String(localized: "Backup & export"), symbol: "square.and.arrow.up", color: .diaryProtein) }
                    NavigationLink(value: SettingsSection.connection) {
<<<<<<< HEAD
                        settingsRow(String(localized: "Coach AI"), symbol: "sparkles", color: .diaryFat,
                                    value: connection.provider == .apple ? String(localized: "Apple Intelligence") : connection.planAuthorized ? String(localized: "ChatGPT")
                                        : connection.planNotEligible ? String(localized: "Plan unavailable") : String(localized: "Connect ChatGPT"))
=======
                        settingsRow("Coach AI", symbol: "sparkles", color: .diaryFat,
                                    value: connection.canInfer ? connection.activeName : "Connect ChatGPT")
>>>>>>> bb7639e1 (feat(settings): add your own AI key from setup and Settings)
                    }
                    NavigationLink(value: SettingsSection.nutritionSource) {
                        settingsRow(String(localized: "Nutrition source"), symbol: "fork.knife", color: .diaryCarbs, value: nutritionConfigured ? String(localized: "Configured") : String(localized: "Optional"))
                    }
                }
                Section {
                    #if DEBUG
                    Button { showDiagnostic = true } label: { settingsRow(String(localized: "Diagnostics"), symbol: "stethoscope", color: .diarySuccess) }
                    #endif
                    if let version = AppUpdate.shared.available {
                        Link(destination: MivuLinks.appStore) { settingsRow(String(localized: "Update available"), symbol: "arrow.down.circle", color: .diaryAccent, value: version) }
                            .accessibilityIdentifier("updateAvailable")
                    }
                    NavigationLink(value: SettingsSection.feedback) { settingsRow(String(localized: "Send feedback"), symbol: "bubble.left.and.exclamationmark.bubble.right", color: .diaryProtein) }
                        .accessibilityIdentifier("sendFeedback")
                    Link(destination: MivuLinks.privacyPolicy) { settingsRow(String(localized: "Privacy Policy"), symbol: "hand.raised", color: .diaryAccent) }
                        .accessibilityIdentifier("privacyPolicy")
                    Link(destination: MivuLinks.writeReview) { settingsRow(String(localized: "Rate Mivu"), symbol: "star", color: .diaryCarbs) }
                        .accessibilityIdentifier("rateMivu")
                    Button { sharingMivu = true } label: { settingsRow(String(localized: "Share Mivu"), symbol: "square.and.arrow.up", color: .diarySuccess) }
                        .accessibilityIdentifier("shareMivu")
                        .sheet(isPresented: $sharingMivu) { ActivitySheet(items: [MivuInvite()]).presentationDetents([.medium, .large]).ignoresSafeArea() }
                    Text("Calorie and nutrition figures are estimates, not medical advice. Check with a doctor or registered dietitian before big changes to how you eat.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    Text("Keep a backup or export before changing phones.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                } header: { Text("Support") }
                Section {
                    Button(role: .destructive) { pendingDeletion = model.readModel?.profile } label: { Label("Delete profile", systemImage: "trash").frame(minHeight: 44) }
                }
            }
            if model.sampleMode { Section { SampleBanner() } }
        }
        .listStyle(.plain)
        .listRowSpacing(0)
        .listRowInsets(EdgeInsets(top: 8, leading: 20, bottom: 8, trailing: 20))
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle("Settings")
        .interactiveDismissDisabled(hasUnsavedChanges)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Done") { if hasUnsavedChanges { showDiscard = true } else { dismiss() } }
                    .accessibilityIdentifier("doneSettings")
                    .alert("Discard unsaved settings?", isPresented: $showDiscard) {
                        Button("Discard changes", role: .destructive) { dismiss() }
                        Button("Keep editing", role: .cancel) {}
                    } message: { Text("Your saved settings stay unchanged. Unsaved preferences and lookup key will be discarded.") }
            }
        }
        .navigationDestination(for: SettingsSection.self) { section in
            settingsDetail(section)
        }
        .task { nutritionConfigured = (try? nutritionKeys.load()) != nil }
        .sheet(isPresented: $showDiagnostic) {
            VStack(spacing: 0) {
                HStack { Spacer(); Button("Done") { showDiagnostic = false }.frame(minHeight: 44) }.padding(.horizontal)
                ConnectionProofView(connection: connection)
            }
        }
        .sheet(isPresented: $showGoals) { GoalEditorView(model: model) }
        .sheet(isPresented: $showPipStickers) { PipStickerSheet() }
        .sheet(isPresented: $showSnapItShortcuts) { SnapItShortcutsView() }
        .fullScreenCover(isPresented: $showOnboarding) { OnboardingView(model: model, connection: connection) { showOnboarding = false } }
        .onChange(of: model.readModel?.profile, initial: true) { _, profile in fields.synchronize(profile, restoreGeneration: model.restoreGeneration) }
        .onChange(of: model.restoreGeneration) { _, _ in fields.synchronize(model.readModel?.profile, restoreGeneration: model.restoreGeneration) }
        .modifier(DeleteProfileDialog(model: model, connection: connection, pending: $pendingDeletion))
        .onAppear {
            guard !openedInitialDestination else { return }
            openedInitialDestination = true
            open(destination)
        }
        .onChange(of: destination) { _, value in open(value) }
        .navigationDestination(isPresented: Binding(get: { linkedSection != nil }, set: { if !$0 { linkedSection = nil } })) {
            if let section = linkedSection { settingsDetail(section) }
        }
    }

    private var companionSection: some View {
        Section("Companion") {
            if companionSelection.catalog.showsChooser {
                ForEach(companionSelection.catalog.characters) { character in
                    Button { companionSelection.select(character.id) } label: {
                        HStack(spacing: 12) {
                            companionPreview(character)
                            Text(LocalizedStringKey(character.displayName)).foregroundStyle(Color.diaryText)
                            Spacer()
                            if character.id == companionSelection.selectedCharacterID {
                                Image(systemName: "checkmark").accessibilityLabel("Selected companion")
                            }
                        }.frame(minHeight: 44)
                    }
                    .accessibilityIdentifier("companionChoice-" + character.id)
                }
            } else {
                HStack(spacing: 12) {
                    companionPreview(companionSelection.selectedCharacter)
                    Text(LocalizedStringKey(companionSelection.selectedCharacter.displayName)).accessibilityIdentifier("companionName")
                }.frame(minHeight: 44)
            }
            Button { showPipStickers = true } label: {
                // Same 40 pt leading slot + 12 pt spacing as the companion row so titles align.
                HStack(spacing: 12) {
                    Image(systemName: "face.smiling").foregroundStyle(Color.diaryProtein).frame(width: 40).accessibilityHidden(true)
                    Text("Pip stickers").foregroundStyle(Color.diaryText)
                    Spacer(minLength: 8)
                }.frame(minHeight: 44)
            }
                .accessibilityIdentifier("pipStickers")
            Toggle(isOn: Binding(get: { suggestionsEnabled }, set: { on in
                // Turning suggestions back on brings back every chip the person hid or collapsed.
                if on { hiddenSuggestions = ""; suggestionsCollapsed = false }
                suggestionsEnabled = on
            })) {
                HStack(spacing: 12) {
                    Image(systemName: "text.bubble").foregroundStyle(Color.diaryAccent).frame(width: 40).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Show suggestions").foregroundStyle(Color.diaryText)
                        Text("Quick prompts above the Coach message box.").font(.footnote).foregroundStyle(Color.diarySecondary)
                    }
                }.frame(minHeight: 44)
            }
            .accessibilityIdentifier("coachSuggestionsToggle")
        }
    }
    private func companionPreview(_ character: CharacterDescriptor) -> some View {
        Image(character.previewAssetName).resizable().scaledToFit().frame(width: 40, height: 40)
            .accessibilityHidden(true)
    }

    @ViewBuilder private func settingsDetail(_ section: SettingsSection) -> some View {
        if section == .feedback { FeedbackView() } else { settingsForm(section) }
    }

    @ViewBuilder private func settingsForm(_ section: SettingsSection) -> some View {
        Form {
            switch section {
            case .feedback: EmptyView() // its own screen, see settingsDetail
            case .profiles:
            Section("Private local profile") {
                if let profile = model.readModel?.profile { Text(profile.name).font(.headline) }
                Text("Profiles are separate private diaries on this iPhone. Keep a backup folder or export before changing phones.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                ForEach(model.profiles) { profile in
                    Button { Task { await model.switchProfile(profile.id) } } label: {
                        HStack { Text(profile.name); Spacer(); if model.readModel?.profile.id == profile.id { Image(systemName: "checkmark").accessibilityLabel("Selected profile") } }
                    }.frame(minHeight: 44)
                    .swipeActions {
                        // No destructive role: it removes the row before the confirmation and the later delete then crashes the list.
                        Button("Delete", systemImage: "trash") { pendingRowDeletion = profile }.tint(Color.diaryError)
                    }
                }
                Button("Create local profile") { creatingProfile = true }.frame(minHeight: 44)
                if model.readModel != nil { Button("Sign out of local profile") { Task { await model.signOut() } }.frame(minHeight: 44) }
            }

            case .preferences:
                if let profile = model.readModel?.profile {
                Section {
                    Toggle("Set automatically", isOn: Binding(get: { model.timeZoneAutomatic },
                                                              set: { on in Task { await model.setTimeZoneMode(automatic: on, zone: nil) } }))
                        .frame(minHeight: 44).accessibilityIdentifier("timeZoneAutomatic")
                    NavigationLink {
                        TimeZonePicker(selected: profile.timeZoneID) { await model.setTimeZoneMode(automatic: false, zone: $0) }
                    } label: {
                        LabeledContent("Time zone", value: TimeZoneSync.city(profile.timeZoneID))
                    }.frame(minHeight: 44).disabled(model.timeZoneAutomatic).accessibilityIdentifier("timeZoneRow")
                } header: { Text("Time zone") } footer: { Text("Earlier meals keep the time where you ate them.") }
                Section("Diary preferences") {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("How you eat").font(.subheadline.weight(.semibold))
                        FlowLayout(spacing: 8) { ForEach(ProfileAbout.dietChoices, id: \.self) { DietChip(tag: $0, tags: $fields.dietTags) } }
                        FoodWatchNote(tags: fields.dietTags)
                    }.padding(.vertical, 4)
                    TextField("Dietary preferences and restrictions", text: $fields.preferences, axis: .vertical).lineLimit(3...6).accessibilityIdentifier("dietaryPreferences")
                    Text("A photo cannot prove that food meets a dietary restriction.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    Button("Save preferences") {
                        Task {
                            do {
                                let latest = try await model.store.diaryHead(expectedProfileID: profile.id).profile
                                guard !fields.conflicts(with: latest) else {
                                    fields.synchronize(latest, restoreGeneration: model.restoreGeneration)
                                    try await model.refresh(profileID: profile.id)
                                    return
                                }
                                let updated = fields.applying(to: latest)
                                await model.change { try await model.store.updateProfile(updated, expectedProfile: latest, expectedProfileID: profile.id) }
                            } catch { model.errorMessage = String(localized: "Could not load the latest profile settings. Try again.") }
                        }
                    }.frame(minHeight: 44).disabled(fields.preferences.count > 10_000 || fields.hasConflict)
                    if fields.hasConflict {
                        Text("These settings changed while you were editing. Your draft is preserved.")
                            .font(.subheadline).foregroundStyle(Color.diarySecondary)
                        Button("Use latest saved settings") { fields.useSaved(model.readModel?.profile) }
                            .frame(minHeight: 44)
                    }
                }

                    Section("Language") {
                        let language = LabeledContent("App language", value: Locale.current.localizedString(forLanguageCode: Bundle.main.preferredLocalizations.first ?? "en") ?? "English")
                        if Self.shipsSeveralLanguages {
                            // iOS keeps the per-app language on Mivu's page in Settings.
                            Button { URL(string: UIApplication.openSettingsURLString).map { UIApplication.shared.open($0) } } label: {
                                HStack(spacing: 8) { language; Image(systemName: "arrow.up.forward").font(.footnote.weight(.semibold)).foregroundStyle(Color.diarySecondary).accessibilityHidden(true) }
                            }
                            .tint(Color.diaryText).frame(minHeight: 44).accessibilityHint("Opens iOS Settings").accessibilityIdentifier("languageSettings")
                            Text("Change the language Mivu uses in iOS Settings.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                        } else {
                            language
                            Text("English is supported for this version. Your stored profile language is preserved.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                        }
                    }
                    // Synthetic diaries never read Apple Health.
                    if !model.sampleMode && !DiaryLaunch.isUITest { HealthSettingsSection(model: model, health: MivuServices.shared.health) }
                }
            case .backup:
                Section("Backup and portability") { DiaryBackupSettings(model: model) }
                if model.readModel != nil { Section("Share a report") { DiaryReportSettings(model: model) } }
            case .connection:
                Section {
<<<<<<< HEAD
                    Picker("Coach AI", selection: $connection.provider) {
                        Text("ChatGPT (recommended)").tag(ChatGPTConnection.Provider.chatGPT)
                        // Hidden on iPhones that can never run it; shown but disabled while it is off or downloading.
                        if connection.appleSupported {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Apple Intelligence on iPhone")
                                Text(connection.appleAvailable ? "No account, but much lower accuracy" : "Turn on Apple Intelligence in iOS Settings, or wait for it to finish downloading")
                                    .font(.caption).foregroundStyle(Color.diarySecondary)
                            }
                            .tag(ChatGPTConnection.Provider.apple).selectionDisabled(!connection.available(.apple))
=======
                    // One tick: tapping a connected AI makes it the Coach; an unconnected key service opens its connect screen.
                    Button { connection.provider = .chatGPT } label: { coachAIRow("ChatGPT (recommended)", provider: .chatGPT) }
                    ForEach(KeyService.allCases) { service in
                        let connected = connection.connectedServices.contains(service)
                        KeyServiceLink(connection: connection, service: service) {
                            coachAIRow(service.name, caption: connected ? "Your key · connected" : nil, provider: .init(rawValue: service.rawValue)!,
                                       action: connected ? nil : service.connectsBySignIn ? "Sign in" : "Add key")
>>>>>>> bb7639e1 (feat(settings): add your own AI key from setup and Settings)
                        }
                    }
                    Button { connection.provider = .apple } label: {
                        coachAIRow("Apple Intelligence on iPhone", caption: "No account, but much lower accuracy", provider: .apple)
                    }
                    .disabled(!connection.available(.apple)).opacity(connection.available(.apple) ? 1 : 0.5)
                } header: { Text("Coach AI") } footer: {
                    switch connection.provider {
                    case .apple:
                        if connection.planNotEligible { Text("Using on-device AI. Your ChatGPT plan can’t be used in other apps.") }
                        else { Text("Runs on this iPhone with no account, but estimates are much less accurate. It only logs meals and changes amounts; connect ChatGPT for accurate estimates, questions and other edits.") }
                    case .chatGPT: Text("Uses your ChatGPT plan. Coach messages and photos you send are shared with OpenAI.")
                    case .claude, .openAI, .gemini, .openRouter:
                        Text("Uses your \(connection.activeName) key. Coach messages and photos you send are shared with \(connection.provider.keyService?.company ?? "").")
                    }
                }
                if let service = connection.provider.keyService {
                    Section(service.name) {
                        if let models = connection.serviceModels[service], !models.isEmpty {
                            Picker("Model", selection: Binding(get: { connection.selectedModel(for: service) },
                                                               set: { connection.selectModel($0, for: service) })) {
                                ForEach(models, id: \.slug) { Text($0.displayName).tag($0.slug) }
                            }
                        } else {
                            LabeledContent("Model", value: connection.selectedModel(for: service))
                        }
                        Link("Manage usage", destination: service.usagePage).frame(minHeight: 44)
                        Button(service.connectsBySignIn ? "Sign in again" : "Replace key") { replacingKey = service }
                            .frame(minHeight: 44).accessibilityIdentifier("replaceKey")
                        Button("Remove \(service.name) key", role: .destructive) { removingKey = service }
                            .frame(minHeight: 44).accessibilityIdentifier("removeKey")
                        if let notice = connection.notice { Text(notice.rawValue).font(.subheadline).foregroundStyle(Color.diarySecondary) }
                    }
                    .task(id: service) { await connection.refreshServiceModels() }   // the list may not have loaded at launch
                    .sheet(item: $replacingKey) { service in
                        ConnectKeyServiceView(connection: connection, service: service) { replacingKey = nil }
                    }
                    .confirmationDialog("Remove this key?", isPresented: Binding(get: { removingKey != nil }, set: { if !$0 { removingKey = nil } }),
                                        titleVisibility: .visible, presenting: removingKey) { service in
                        Button("Remove \(service.name) key", role: .destructive) { connection.removeKey(for: service) }
                    } message: { service in
                        Text("Coach stops using \(service.name) until you add a key again. Your diary is not affected.")
                    }
                }
                if connection.provider == .chatGPT || connection.activeRegistrationID != nil {
                Section("Connection") {
                    if connection.planNotEligible { Label("ChatGPT plan unavailable", systemImage: "person.crop.circle") }
                    else if connection.accountState == .planPermissionMissing { Label("Signed in without plan permission", systemImage: "person.crop.circle") }
                    else { Label(connection.planAuthorized ? "ChatGPT connected" : "Connect for meal analysis", systemImage: "person.crop.circle") }
                    if connection.planNotEligible {
                        Text("You’re signed in, but your ChatGPT plan can’t be used in other apps. You can keep logging meals by hand.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                        if connection.isCheckingEligibility { ProgressView("Checking").frame(minHeight: 44) }
                        else {
                            Button("Check again") {
                                Task { if connection.planScopeGranted { await connection.checkEligibility(force: true) } else { await connection.connect() } }
                            }.frame(minHeight: 44).disabled(connection.isConnecting || connection.isDisconnecting)
                        }
                        Link("Learn more", destination: MivuLinks.chatGPTPlanHelp).frame(minHeight: 44)
                    } else {
                        Text("Coach analysis uses your selected ChatGPT account's plan allowance when eligible and is subject to its usage limits. Captures save locally without a connection.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    }
                    ChatGPTPlanHint(connection: connection)
                    if connection.isConnecting {
                        ProgressView("Connecting")
                        Button("Cancel connection") { connection.cancelConnection() }.frame(minHeight: 44)
                    } else if !connection.planNotEligible {
                        ChatGPTConnectButton(connection: connection).frame(minHeight: 44)
                    }
                    if !connection.models.isEmpty {
                        Picker("Account model", selection: Binding(get: { connection.selectedModel }, set: { connection.choose($0) })) {
                            ForEach(connection.models, id: \.slug) { Text($0.displayName).tag($0.slug) }
                        }
                    }
                    if connection.activeRegistrationID != nil {
                        Button("Disconnect ChatGPT", role: .destructive) { Task { await connection.disconnect() } }.frame(minHeight: 44)
                    }
                    if let notice = connection.notice, notice != .permission {
                        Text(LocalizedStringKey(notice.rawValue)).font(.subheadline).foregroundStyle(Color.diarySecondary)
                    }
                    if !connection.planNotEligible { Link("Manage usage", destination: MivuLinks.chatGPTUsage).frame(minHeight: 44) }
                    #if DEBUG
                    Button("ChatGPT connection diagnostic") { showConnectionDiagnostic = true }.frame(minHeight: 44)
                    #endif
                }
                }

            case .nutritionSource:
                Section("Optional nutrition source") {
                    Label(nutritionConfigured ? "USDA lookup configured" : "USDA lookup not configured", systemImage: "leaf")
                    Text("Food estimates and capture work without a lookup key. Add your own USDA key for retrieved nutrition evidence.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                    SecureField("USDA API key", text: $nutritionDraft.text).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Save lookup key") {
                        if nutritionDraft.save(using: nutritionKeys.save) { nutritionConfigured = true }
                    }.frame(minHeight: 44).disabled(nutritionDraft.text.isEmpty)
                    if nutritionConfigured {
                        Button("Remove lookup key", role: .destructive) {
                            do { try nutritionKeys.remove(); nutritionConfigured = false; nutritionDraft.message = String(localized: "Nutrition lookup key removed.") }
                            catch { nutritionDraft.message = String(localized: "Could not remove the key securely. Try again.") }
                        }.frame(minHeight: 44)
                    }
                    if let message = nutritionDraft.message { Text(message).font(.subheadline).foregroundStyle(Color.diarySecondary) }
                    Text("This key stays in this iPhone's Keychain and is excluded from diary exports and backups.").font(.subheadline).foregroundStyle(Color.diarySecondary)
                }

            }
        }
        .alert("Create local profile", isPresented: $creatingProfile) {
            TextField("Profile name", text: $profileName)
            Button("Create") {
                let name = profileName.trimmingCharacters(in: .whitespacesAndNewlines)
                guard !name.isEmpty else { return }
                let previousProfileID = model.readModel?.profile.id
                Task {
                    await model.createProfile(name: name)
                    guard let profile = model.readModel?.profile,
                          profile.id != previousProfileID,
                          profile.name == name else { return }
                    profileName = ""
                }
            }.disabled(model.isChangingProfile || profileName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            Button("Cancel", role: .cancel) {}
        } message: { Text("This profile is stored privately on this iPhone.") }
        .modifier(DeleteProfileDialog(model: model, connection: connection, pending: $pendingRowDeletion))
        .alert("Settings error", isPresented: Binding(
            get: { model.errorMessage != nil },
            set: { if !$0 { model.errorMessage = nil } }
        )) {
            Button("OK", role: .cancel) { model.errorMessage = nil }
        } message: {
            Text(LocalizedStringKey(model.errorMessage ?? ""))
        }
        .sheet(isPresented: $showConnectionDiagnostic) {
            VStack(spacing: 0) {
                HStack { Spacer(); Button("Done") { showConnectionDiagnostic = false }.frame(minHeight: 44) }.padding(.horizontal)
                ConnectionProofView(connection: connection)
            }
        }
        .disabled(model.isChangingProfile)
        .scrollContentBackground(.hidden).background(Color.diaryCanvas)
        .navigationTitle(title(section))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.hidden, for: .tabBar)
    }

<<<<<<< HEAD
    /// Release builds strip languages that are not shipped yet, so this turns true when one ships.
    static var shipsSeveralLanguages: Bool { Bundle.main.localizations.filter { $0 != "Base" }.count > 1 }
=======
    private func coachAIRow(_ title: String, caption: String? = nil, provider: ChatGPTConnection.Provider, action: String? = nil) -> some View {
        let name = VStack(alignment: .leading, spacing: 2) {
            Text(title).foregroundStyle(Color.diaryText)
            if let caption { Text(caption).font(.caption).foregroundStyle(Color.diarySecondary) }
        }
        let trailing = Group {
            if connection.provider == provider {
                Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(Color.diaryAccent).accessibilityHidden(true)
            } else if let action {
                Text(action).font(.subheadline.weight(.semibold)).foregroundStyle(Color.diaryAccent)
            }
        }
        // Side by side when it fits; stacked at the largest text sizes, where a shared line breaks words apart.
        return ViewThatFits(in: .horizontal) {
            HStack { name; Spacer(minLength: 12); trailing }
            VStack(alignment: .leading, spacing: 4) { name; trailing }.frame(maxWidth: .infinity, alignment: .leading)
        }
        .frame(minHeight: 44).contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(connection.provider == provider ? .isSelected : [])
    }
>>>>>>> bb7639e1 (feat(settings): add your own AI key from setup and Settings)

    private func settingsRow(_ title: String, symbol: String, color: Color, value: String? = nil) -> some View {
        HStack(spacing: 16) {
            Image(systemName: symbol).foregroundStyle(color).frame(width: 28).accessibilityHidden(true)
            Text(title).foregroundStyle(Color.diaryText)
            Spacer(minLength: 8)
            if let value { Text(value).font(.subheadline).foregroundStyle(Color.diarySecondary) }
        }.frame(minHeight: 48)
    }

    private func title(_ section: SettingsSection) -> String {
        switch section {
        case .profiles: String(localized: "Local profiles")
        case .preferences: String(localized: "Diary preferences")
        case .backup: String(localized: "Backup & export")
        case .connection: String(localized: "Coach AI")
        case .nutritionSource: String(localized: "Nutrition source")
        case .feedback: String(localized: "Send feedback")
        }
    }

    private func open(_ destination: CoachDestination?) {
        switch destination {
        case .profiles: linkedSection = .profiles
        case .backup: linkedSection = .backup
        case .connection: linkedSection = .connection
        case .nutritionSource: linkedSection = .nutritionSource
        case .settings, nil: break
        }
    }
}

/// Settings and its pushed Local profiles page each present this, since a covered root cannot.
private struct DeleteProfileDialog: ViewModifier {
    let model: DiaryViewModel
    let connection: ChatGPTConnection
    @Binding var pending: DiaryProfile?

    func body(content: Content) -> some View {
        content.confirmationDialog("Delete \(pending?.name ?? String(localized: "this private local profile"))?", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }), titleVisibility: .visible, presenting: pending) { profile in
            Button("Delete profile", role: .destructive) {
                Task {
                    await model.deleteProfile(profile.id)
                    // The ChatGPT connection is shared by all profiles, so it goes with the last one.
                    if model.profiles.isEmpty, connection.activeRegistrationID != nil { await connection.disconnect() }
                }
            }
            Button("Cancel", role: .cancel) { pending = nil }
        } message: { profile in Text("This removes \(profile.name)'s meals, photos, weights and preferences from this iPhone. Export or save a backup first if you want to keep your records. Other profiles are preserved. Deleting your last profile also disconnects ChatGPT.") }
    }
}
