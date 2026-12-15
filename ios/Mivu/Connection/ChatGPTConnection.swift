import Foundation
import FoundationModels
import Observation
import UIKit

struct ProbeResult: Equatable, Sendable {
    let model: String
    let outputText: String
}

enum ProofState: Equatable {
    case disconnected, connecting, connected, planPermissionMissing, planNotEligible
    case quotaReached, unavailable, queued, analyzing, completed, needsRetry
}

enum KeyConnectionError: Error, Equatable { case consentRequired, invalidKey, rejected, unavailable, storage }

enum ConnectionNotice: String {
    case cancelled = "Connection cancelled"
    case denied = "Connection permission declined"
    case unavailable = "Connection unavailable. Try again."
    case saveFailed = "Sample could not be saved. No request sent."
    case storageFailed = "Local sample storage unavailable"
    case retry = "Analysis paused. Retry when ready."
    case quota = "ChatGPT usage limit reached. Open Manage usage in Settings, then retry when usage is available."
    case permission = "You’re signed in. Allow Mivu to use your ChatGPT plan for analysis."
    case revoked = "Reconnect to authorize plan usage."
    case disconnected = "Local credentials removed"
    case unconfirmed = "Local credentials removed. Remote revocation unconfirmed."
    case keyRejected = "This key was rejected. Replace it in Settings → Coach AI."
    case keyQuota = "Your AI service is out of credit or over its limit. Check its usage page, then try again."
}

/// A model change shown once in Coach; it is never saved to the diary.
struct ModelNotice: Equatable {
    enum Kind { case changed, upgraded, reanswering }
    let kind: Kind
    let from: String
    let to: String
    /// The ChatGPT model Undo returns to; nil when there is nothing to undo.
    let undoSlug: String?
}

@Observable @MainActor
final class ChatGPTConnection {
    private(set) var accountState: ProofState = .disconnected
    private(set) var inferenceState: ProofState?
    private(set) var lastCompletedProbe: ProbeResult?
    private(set) var models: [AvailableModel] = []
    var selectedModel = ""
    private(set) var modelNotice: ModelNotice?
    var selectedModelName: String? { models.first { $0.slug == selectedModel }?.displayName }
    private(set) var job: ProbeJob?
    private var requestNotice: ConnectionNotice?
    private(set) var notice: ConnectionNotice? {
        get { requestNotice ?? (accountState == .planPermissionMissing ? .permission : nil) }
        set { requestNotice = newValue }
    }
    private(set) var failureDiagnostic: ResponseFailureDiagnostic?
    private(set) var isConnecting = false
    private(set) var isLoadingModels = false
    private(set) var isAnalyzing = false
    private(set) var isDisconnecting = false
    private(set) var isStorageUnavailable = false
    private(set) var activeRegistrationID: String?
    var state: ProofState { inferenceState ?? accountState }
    var planAuthorized: Bool { accountState == .connected }
    /// Signed in, but OpenAI says this account's plan can't be used in other apps.
    var planNotEligible: Bool { accountState == .planNotEligible }
    private(set) var planScopeGranted = false
    private(set) var isCheckingEligibility = false
    var canCapture: Bool { isForeground && planAuthorized && !isStorageUnavailable && models.contains(where: { $0.slug == selectedModel }) && job == nil && !isConnecting && !isLoadingModels && !isDisconnecting }
    var canRetry: Bool {
        isForeground && planAuthorized && !isStorageUnavailable && job?.registrationID == activeRegistrationID && job?.state != .completed
            && models.contains(where: { $0.slug == job?.model }) && !isAnalyzing && !isConnecting && !isLoadingModels && !isDisconnecting
    }

    @ObservationIgnored private let auth: AuthSession
    @ObservationIgnored private let client: ResponsesClient
    @ObservationIgnored private let jobStore: ProbeJobStore
    @ObservationIgnored private let preferences: UserDefaults
    @ObservationIgnored private let runner: ProbeRunner
    @ObservationIgnored private var connectionTask: Task<Void, Never>?
    @ObservationIgnored private var probeTask: Task<Void, Never>?
    @ObservationIgnored private var listener: LoopbackCallback?
    private var generation = 0
    @ObservationIgnored private var isForeground = true
    @ObservationIgnored private var lastEligibilityCheck: Date?

    @ObservationIgnored private let appleModelAvailable: @Sendable () -> Bool
    @ObservationIgnored private let appleModelSupported: @Sendable () -> Bool
    @ObservationIgnored private let keyStore: AIKeyStore
    @ObservationIgnored private let keyClient: KeyServiceClient
    /// Services with a saved key. Each keeps its own key, model list and chosen model, so switching loses nothing.
    private(set) var connectedServices: Set<KeyService> = []
    private(set) var serviceModels: [KeyService: [AvailableModel]] = [:]
    private var chosenModels: [KeyService: String] = [:]
    private(set) var isCheckingKey = false
    /// Moves when a key is saved or removed. Kept apart from `generation`, which guards ChatGPT sign-in and its flags.
    private var keyRevision = 0

    /// `apple` is the on-device model, a no-account fallback for logging; ChatGPT is the main Coach.
    /// The others run on the person's own key.
    enum Provider: String, CaseIterable {
        case apple, chatGPT, claude, openAI, gemini, grok, openRouter
        var keyService: KeyService? { KeyService(rawValue: rawValue) }
    }

    nonisolated static let appleIntelligenceAvailable: @Sendable () -> Bool = {
        if #available(iOS 27.0, *) { SystemLanguageModel.default.isAvailable } else { false }
    }

    /// False only on hardware that can never run Apple's model; switched off or still downloading still counts.
    nonisolated static let appleIntelligenceSupported: @Sendable () -> Bool = {
        if #available(iOS 27.0, *) { appleSupported(SystemLanguageModel.default.availability) } else { false }
    }

    @available(iOS 27.0, *)
    nonisolated static func appleSupported(_ availability: SystemLanguageModel.Availability) -> Bool {
        if case .unavailable(.deviceNotEligible) = availability { false } else { true }
    }

    /// The person's choice while it can answer; otherwise Apple when this iPhone can run it, then ChatGPT.
    var provider: Provider {
        get {
            access(keyPath: \.provider)
            let stored = preferences.string(forKey: "aiProvider").flatMap(Provider.init)
            if let stored, available(stored) || (stored == .chatGPT && !planNotEligible) { return stored }
            // Someone with a saved ChatGPT connection keeps it until they pick Apple, also while it restores at launch.
            // Also where a key service lands once its key is removed.
            if !planNotEligible, planAuthorized || preferences.string(forKey: "selectedRegistrationID") != nil { return .chatGPT }
            return appleModelAvailable() ? .apple : .chatGPT
        }
        set { withMutation(keyPath: \.provider) { preferences.set(newValue.rawValue, forKey: "aiProvider") } }
    }

    func available(_ provider: Provider) -> Bool {
        if let service = provider.keyService { return connectedServices.contains(service) && consented(to: service) }
        return provider == .apple ? appleModelAvailable() : planAuthorized
    }
    var activeName: String { provider.keyService?.name ?? (provider == .apple ? "Apple Intelligence" : "ChatGPT") }
    var appleAvailable: Bool { appleModelAvailable() }
    var appleSupported: Bool { appleModelSupported() }
    /// The models Coach may list: only the Coach AI chosen in Settings, never the other provider's.
    var coachModels: [AvailableModel] { provider == .chatGPT && planAuthorized ? models : [] }
    var canInfer: Bool { available(provider) }
    /// Cloud models tune onboarding targets; the formula estimate beats the on-device model there.
    var tunesTargets: Bool { provider != .apple && available(provider) }

    init(auth: AuthSession = AuthSession(), client: ResponsesClient = ResponsesClient(),
         jobStore: ProbeJobStore? = nil, preferences: UserDefaults = .standard,
         appleModelAvailable: @escaping @Sendable () -> Bool = ChatGPTConnection.appleIntelligenceAvailable,
         appleModelSupported: @escaping @Sendable () -> Bool = ChatGPTConnection.appleIntelligenceSupported,
         keyStore: AIKeyStore? = nil, keyClient: KeyServiceClient = KeyServiceClient()) {
        self.appleModelAvailable = appleModelAvailable
        self.appleModelSupported = appleModelSupported
        let keys = keyStore ?? .local
        self.keyStore = keys
        self.keyClient = keyClient
        self.auth = auth
        self.client = client
        self.preferences = preferences
        planWelcomeSeen = preferences.bool(forKey: "chatGPTPlanWelcomeSeen")
        let store = jobStore ?? ProbeJobStore(directory: URL.applicationSupportDirectory.appendingPathComponent("Mivu/ConnectionProof", isDirectory: true))
        self.jobStore = store
        runner = ProbeRunner(store: store, client: client,
            accessToken: { try await auth.accessToken(expectedRegistrationID: $0) },
            activeRegistrationID: { await auth.snapshot()?.registrationID })
        // Read here, not in restore(), so the active AI is right from the first frame.
        for service in KeyService.allCases where (try? keys.load(service)) != nil {
            connectedServices.insert(service)
            chosenModels[service] = preferences.string(forKey: "aiModel." + service.rawValue)
        }
    }

    // Launch restoration is explicit; constructing the screen never activates saved credentials.
    func restore() async {
        await refreshServiceModels()
        // A connection saved before the sharing consent existed stays unused until the person agrees and reconnects.
        guard !isConnecting, !isDisconnecting, sharingConsented else { return }
        let revision = generation
        guard reloadSavedJob() else { return }
        do {
            guard let selection = preferences.string(forKey: "selectedRegistrationID") else {
                return
            }
            let snapshot = try await auth.restore(registrationID: selection)
            guard revision == generation else { return }
            apply(snapshot)
            updateSavedState()
            if planAuthorized { await loadModels() }
            if planNotEligible { await checkEligibility() }
            guard revision == generation else { return }
            resumePending()
        } catch {
            guard revision == generation else { return }
            notice = .unavailable
        }
    }

    /// Whether the person agreed to send meal and profile data to OpenAI; asked before connecting.
    var sharingConsented: Bool { preferences.bool(forKey: "openAISharingConsent") }
    func recordSharingConsent() { preferences.set(true, forKey: "openAISharingConsent") }

    /// OpenAI's Sign in with ChatGPT guidelines: confirm plan use once, the first time it is enabled.
    private(set) var planWelcomeSeen: Bool
    // Waits for the eligibility check, so a Free account is never welcomed to plan usage first.
    var showsPlanWelcome: Bool { provider == .chatGPT && planAuthorized && !planWelcomeSeen && !isCheckingEligibility }
    func acknowledgePlanWelcome() { planWelcomeSeen = true; preferences.set(true, forKey: "chatGPTPlanWelcomeSeen") }

    /// Explained once per account, and only when no on-device model takes over.
    var showsNotEligibleNotice: Bool {
        access(keyPath: \.showsNotEligibleNotice)
        return planNotEligible && !appleModelAvailable()
            && preferences.string(forKey: "notEligibleNoticeSeenRegistrationID") != activeRegistrationID
    }
    func acknowledgeNotEligibleNotice() {
        withMutation(keyPath: \.showsNotEligibleNotice) { preferences.set(activeRegistrationID, forKey: "notEligibleNoticeSeenRegistrationID") }
    }

    /// Signs in over whichever window is in front, so any screen can start it.
    func connect() async {
        let scene = UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        guard let window = scene?.keyWindow else { notice = .unavailable; return }
        await connect(window: window)
    }

    func connect(window: UIWindow) async {
        let browser = NativeAuthorizationBrowser(window: window)
        await connect { try await browser.open($0) }
    }

    func connect(openBrowser: @escaping @MainActor (URL) async throws -> Void) async {
        // Consent is enforced here, not only by the buttons that call this.
        guard !isConnecting, !isDisconnecting, !isAnalyzing, sharingConsented else { return }
        generation += 1
        failureDiagnostic = nil
        let revision = generation
        isConnecting = true
        isLoadingModels = false
        notice = nil
        let task = Task { await self.authorize(revision: revision, openBrowser: openBrowser) }
        connectionTask = task
        await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
        if revision == generation { connectionTask = nil; isConnecting = false }
    }

    private func authorize(revision: Int, openBrowser: @escaping @MainActor (URL) async throws -> Void) async {
        let callback = LoopbackCallback()
        listener = callback
        defer { callback.stop(); if revision == generation { listener = nil } }
        do {
            let hostID = try await auth.hostID()
            guard revision == generation else { return }
            let registrations = try await auth.registrations()
            guard revision == generation else { return }
            let selection = activeRegistrationID ?? preferences.string(forKey: "selectedRegistrationID")
            let returning = registrations.first { $0.id == selection }
            let redirect = try await callback.start()
            guard revision == generation else { return }
            let askedConsent = returning != nil && (accountState == .planPermissionMissing || planNotEligible)
            var attempt = try OAuthAttempt.make(hostID: hostID, issuedClientID: returning?.issuedClientID,
                callbackURL: redirect, requestPlanConsent: askedConsent)
            var code: AuthorizationCode?
            _ = try await callback.receive(validating: { code = try attempt.consumeCallback($0) },
                openBrowser: openBrowser, browserURL: attempt.authorizationURL)
            guard revision == generation else { return }
            try Task.checkCancellation()
            guard let code else { throw OAuthError.invalidCallback }
            let snapshot = try await auth.establish(code: code, verifier: attempt.verifier, nonce: attempt.nonce,
                returningRegistrationID: returning?.id)
            guard revision == generation else { return }
            preferences.set(snapshot.registrationID, forKey: "selectedRegistrationID")
            if preferences.string(forKey: "pausedRegistrationID") == snapshot.registrationID {
                preferences.removeObject(forKey: "pausedRegistrationID")
            }
            // Asked for plan permission twice and still refused: OpenAI won't share this plan, so stop offering Enable.
            if snapshot.planPermissionGranted { preferences.removeObject(forKey: "notEligibleRegistrationID") }
            else if askedConsent { preferences.set(snapshot.registrationID, forKey: "notEligibleRegistrationID") }
            apply(snapshot)
            models = []; selectedModel = ""
            let storageAvailable = reloadSavedJob()
            if planAuthorized { await loadModels() }
            guard revision == generation else { return }
            if planAuthorized { await checkEligibility(force: true) }
            guard revision == generation else { return }
            if storageAvailable { resumePending() }
        } catch {
            guard revision == generation else { return }
            if error is CancellationError { notice = .cancelled }
            else if error as? OAuthError == .denied { notice = .denied }
            else { notice = .unavailable }
        }
    }

    func cancelConnection() {
        let wasConnecting = isConnecting
        generation += 1
        failureDiagnostic = nil
        connectionTask?.cancel()
        listener?.stop()
        connectionTask = nil; listener = nil; isConnecting = false; isLoadingModels = false
        if wasConnecting { notice = .cancelled }
    }

    func loadModels() async {
        guard planAuthorized, let owner = activeRegistrationID, !isLoadingModels, !isDisconnecting else { return }
        let revision = generation
        failureDiagnostic = nil
        isLoadingModels = true
        defer { if revision == generation { isLoadingModels = false } }
        do {
            let token = try await auth.accessToken(expectedRegistrationID: owner)
            guard revision == generation else { return }
            let catalog = try await client.models(accessToken: token)
            guard revision == generation else { return }
            adopt(catalog)
        } catch {
            guard revision == generation else { return }
            await reflectFailure(error, revision: revision)
        }
    }

    /// The person's ChatGPT pick: remembered for this account and followed to newer versions of its family.
    /// Apple versus ChatGPT stays the Settings choice, so this never changes the provider.
    func choose(_ slug: String, announce: Bool = false) {
        guard let model = models.first(where: { $0.slug == slug }) else { return }
        let previous = models.first { $0.slug == selectedModel }
        remember(ModelChoice(slug: slug, family: ModelFamily.parse(model.displayName)?.family))
        selectedModel = slug
        modelNotice = announce ? previous.flatMap {
            $0.slug == slug ? nil : ModelNotice(kind: .changed, from: $0.displayName, to: model.displayName, undoSlug: $0.slug)
        } : nil
    }

    static let appleName = String(localized: "Apple · on this iPhone")

    /// After an upgrade, Undo holds the older version until a newer one than the declined appears.
    func undoModelChange() {
        defer { modelNotice = nil }
        guard let notice = modelNotice, let slug = notice.undoSlug, let model = models.first(where: { $0.slug == slug }) else { return }
        remember(ModelChoice(slug: slug, family: ModelFamily.parse(model.displayName)?.family,
                             declinedSlug: notice.kind == .upgraded ? selectedModel : nil))
        selectedModel = slug
    }

    func noteReanswering() {
        if let name = selectedModelName { modelNotice = ModelNotice(kind: .reanswering, from: name, to: name, undoSlug: nil) }
    }

    func dismissModelNotice() { modelNotice = nil }

    private var choiceKey: String? { activeRegistrationID.map { "modelChoice." + $0 } }

    private func remember(_ choice: ModelChoice?) {
        guard let choiceKey else { return }
        if let choice, let data = try? JSONEncoder().encode(choice) { preferences.set(data, forKey: choiceKey) }
        else { preferences.removeObject(forKey: choiceKey) }
    }

    /// shortcut: an upgrade found while Coach is answering re-answers like any switch; catalogs load at connect and launch, so it is rare.
    private func adopt(_ catalog: [AvailableModel]) {
        models = catalog
        let saved = choiceKey.flatMap { preferences.data(forKey: $0) }.flatMap { try? JSONDecoder().decode(ModelChoice.self, from: $0) }
        let result = ModelFamily.resolve(catalog, remembered: saved, defaultFamily: preferences.string(forKey: "coachModelFamily"))
        if saved != nil { remember(result.choice) }
        if provider == .chatGPT, let from = result.upgradedFrom, let old = catalog.first(where: { $0.slug == from }), let new = catalog.first(where: { $0.slug == result.slug }) {
            modelNotice = ModelNotice(kind: .upgraded, from: old.displayName, to: new.displayName, undoSlug: from)
        }
        selectedModel = result.slug
    }

    /// One tiny request that tells whether OpenAI lets this account's plan be used here; temporary failures change nothing.
    func checkEligibility(force: Bool = false) async {
        guard planNotEligible || accountState == .connected, planScopeGranted, let owner = activeRegistrationID, !isDisconnecting else { return }
        if !force, let last = lastEligibilityCheck, Date.now.timeIntervalSince(last) < 900 { return }
        lastEligibilityCheck = .now
        let revision = generation
        isCheckingEligibility = true
        defer { isCheckingEligibility = false }
        do {
            let token = try await auth.accessToken(expectedRegistrationID: owner)
            let catalog = models.isEmpty ? try await client.models(accessToken: token) : models
            guard let model = catalog.first(where: { $0.slug == selectedModel })?.slug ?? catalog.first?.slug else { return }
            _ = try await client.respond(model: model, input: [.message(role: .user, text: EligibilityCheck.prompt, images: [])],
                                         toolNamespace: nil, accessToken: token)
            guard revision == generation, planNotEligible else { return }
            preferences.removeObject(forKey: "notEligibleRegistrationID")
            apply(await auth.snapshot())
            guard revision == generation, planAuthorized else { return }
            adopt(catalog)
            resumePending()
        } catch ResponsesClient.Failure.notEligible {
            guard revision == generation else { return }
            markNotEligible(await auth.snapshot())
        } catch {}
    }

    @discardableResult
    func captureSample() -> Bool {
        guard canCapture, let owner = activeRegistrationID,
              models.contains(where: { $0.slug == selectedModel }) else { return false }
        let capture = ProbeJob(text: SyntheticConnectionProbe.prompt, image: SyntheticConnectionProbe.image,
            model: selectedModel, registrationID: owner)
        do { try jobStore.save(capture) }
        catch { notice = .saveFailed; return false }
        job = capture
        lastCompletedProbe = nil
        preferences.removeObject(forKey: "quotaJobID")
        notice = nil
        inferenceState = .queued
        resumePending()
        return true
    }

    func retry() {
        guard canRetry, var pending = job, pending.registrationID == activeRegistrationID,
              models.contains(where: { $0.slug == pending.model }) else { return }
        pending.state = .pending
        do { try jobStore.save(pending) }
        catch { markStorageUnavailable(); return }
        job = pending; notice = nil
        preferences.removeObject(forKey: "quotaJobID")
        resumePending()
    }

    private func resumePending() {
        guard isForeground, planAuthorized, !isStorageUnavailable, !isAnalyzing, !isDisconnecting, let pending = job, pending.state == .pending,
              pending.registrationID == activeRegistrationID,
              models.contains(where: { $0.slug == pending.model }) else { return }
        let revision = generation
        isAnalyzing = true
        inferenceState = .analyzing
        failureDiagnostic = nil
        probeTask = Task { [self] in
            do {
                _ = try await runner.run(pending, diagnostic: { [weak self] failure in
                    await self?.recordDiagnostic(failure, revision: revision, model: pending.model)
                })
                guard revision == generation, job?.id == pending.id else { return }
                failureDiagnostic = nil
                _ = reloadSavedJob()
            } catch {
                guard revision == generation, job?.id == pending.id else { return }
                lastCompletedProbe = nil
                if reloadSavedJob(), !(error is CancellationError) { await reflectFailure(error, revision: revision) }
            }
            if revision == generation { isAnalyzing = false; probeTask = nil }
        }
    }

    var sessionRevision: Int { generation &+ keyRevision }

    // MARK: Key services

    func consented(to service: KeyService) -> Bool { preferences.bool(forKey: service.consentKey) }
    func recordConsent(to service: KeyService) { preferences.set(true, forKey: service.consentKey) }

    func selectedModel(for service: KeyService) -> String { chosenModels[service] ?? "" }
    func selectModel(_ slug: String, for service: KeyService) {
        guard serviceModels[service]?.contains(where: { $0.slug == slug }) == true else { return }
        chosenModels[service] = slug
        preferences.set(slug, forKey: "aiModel." + service.rawValue)
    }

    /// Checks the key with the service before keeping it, then makes that service the Coach AI.
    func saveKey(_ raw: String, for service: KeyService) async throws {
        guard consented(to: service) else { throw KeyConnectionError.consentRequired }
        let key = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty, !key.contains(where: { $0.isWhitespace }) else { throw KeyConnectionError.invalidKey }
        guard !isCheckingKey else { throw KeyConnectionError.unavailable }
        isCheckingKey = true
        defer { isCheckingKey = false }
        let listed: [AvailableModel]
        do { listed = try await keyClient.models(service, key: key) }
        catch let failure as ResponsesClient.Failure where failure == .unauthorized || failure == .forbidden { throw KeyConnectionError.rejected }
        catch { throw KeyConnectionError.unavailable }
        guard !listed.isEmpty else { throw KeyConnectionError.unavailable }
        do { try keyStore.save(key, for: service) }
        catch AIKeyStore.Failure.invalidKey { throw KeyConnectionError.invalidKey }
        catch { throw KeyConnectionError.storage }
        keyRevision += 1   // a reply still in flight on the old key must not complete
        connectedServices.insert(service)
        adopt(listed, for: service)
        notice = nil
        provider = Provider(rawValue: service.rawValue)!
    }

    /// Signs in to OpenRouter over whichever window is in front.
    func signInOpenRouter() async {
        let scene = UIApplication.shared.connectedScenes.lazy.compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        guard let window = scene?.keyWindow else { notice = .unavailable; return }
        let browser = NativeAuthorizationBrowser(window: window)
        await signInOpenRouter { try await browser.open($0) }
    }

    // shortcut: OpenRouter's acceptance of a 127.0.0.1 callback is unverified, fall back to a pasted key if sign-in cannot return
    func signInOpenRouter(openBrowser: @escaping @MainActor (URL) async throws -> Void) async {
        guard !isConnecting, !isDisconnecting, !isAnalyzing, consented(to: .openRouter) else { return }
        generation += 1
        let revision = generation
        isConnecting = true
        isLoadingModels = false   // as connect(): a model load from before this sign-in no longer clears it
        notice = nil
        let task = Task { await self.authorizeOpenRouter(revision: revision, openBrowser: openBrowser) }
        connectionTask = task
        await withTaskCancellationHandler { await task.value } onCancel: { task.cancel() }
        if revision == generation { connectionTask = nil; isConnecting = false }
    }

    private func authorizeOpenRouter(revision: Int, openBrowser: @escaping @MainActor (URL) async throws -> Void) async {
        let callback = LoopbackCallback()
        listener = callback
        defer { callback.stop(); if listener === callback { listener = nil } }
        do {
            let attempt = try OpenRouterSignIn.make(callbackURL: try await callback.start())
            guard revision == generation else { return }
            var code: String?
            _ = try await callback.receive(validating: { code = try attempt.code(from: $0) },
                                           openBrowser: openBrowser, browserURL: attempt.authorizationURL)
            try Task.checkCancellation()
            guard revision == generation, let code else { return }
            let key = try await keyClient.openRouterKey(attempt.exchange(code: code))
            guard revision == generation else { return }
            try await saveKey(key, for: .openRouter)
        } catch {
            guard revision == generation else { return }
            notice = error is CancellationError ? .cancelled : .unavailable
        }
    }

    func removeKey(for service: KeyService) {
        do { try keyStore.remove(service) } catch { notice = .storageFailed; return }
        // Removing the key withdraws consent (App Review 5.1.1(ii)); OpenAI's is ChatGPT's too, so it stays.
        if service != .openAI { preferences.removeObject(forKey: service.consentKey) }
        keyRevision += 1
        connectedServices.remove(service)
        serviceModels[service] = nil
    }

    /// Keeps the chosen model while the service still lists it; otherwise the service default, then the first listed.
    private func adopt(_ listed: [AvailableModel], for service: KeyService) {
        serviceModels[service] = listed
        guard !listed.contains(where: { $0.slug == chosenModels[service] }) else { return }
        let model = listed.contains { $0.slug == service.defaultModel } ? service.defaultModel : listed[0].slug
        chosenModels[service] = model
        preferences.set(model, forKey: "aiModel." + service.rawValue)
    }

    /// The list only feeds the picker; when it cannot load, the saved model keeps working.
    func refreshServiceModels() async {
        guard let service = provider.keyService, let key = try? keyStore.load(service) else { return }
        let revision = keyRevision
        guard let listed = try? await keyClient.models(service, key: key), !listed.isEmpty, revision == keyRevision else { return }
        adopt(listed, for: service)
    }

    private func respondWithKey(_ service: KeyService, key: String, model: String, revision: Int,
                                input: [CoachInferenceInput], namespace: Data?) async throws -> CoachInferenceResult {
        func validate() throws {
            try Task.checkCancellation()
            guard keyRevision == revision, provider.keyService == service, selectedModel(for: service) == model else { throw SessionError.sessionChanged }
        }
        try validate()
        do {
            let result = try await keyClient.respond(service, model: model, input: input, toolNamespace: namespace, key: key)
            try validate()
            return result
        } catch {
            try validate()
            let failure = error as? ResponsesClient.Failure
            if failure == .unauthorized || failure == .forbidden { notice = .keyRejected }
            else if failure == .quotaReached { notice = .keyQuota }
            // The model is gone: pick one the service still lists, so the retry works without a trip to Settings.
            else if failure == .http(status: 404) { await refreshServiceModels() }
            throw error
        }
    }

    func coachInference() throws -> @Sendable ([CoachInferenceInput], Data) async throws -> CoachInferenceResult {
        let respond = try inference()
        return { input, namespace in try await respond(input, namespace) }
    }

    /// A request on the connected plan, bound to this session; `nil` tools for a plain answer such as onboarding targets.
    func inference() throws -> @Sendable ([CoachInferenceInput], Data?) async throws -> CoachInferenceResult {
        if provider == .apple {
            guard #available(iOS 27.0, *), appleModelAvailable() else { throw SessionError.noActiveSession }
            return { input, namespace in try await AppleInference.respondLocally(input, namespace: namespace) }
        }
        if let service = provider.keyService {
            let model = selectedModel(for: service)
            guard !model.isEmpty, let key = try? keyStore.load(service) else { throw SessionError.noActiveSession }
            let revision = keyRevision
            return { [self] input, namespace in
                try await self.respondWithKey(service, key: key, model: model, revision: revision, input: input, namespace: namespace)
            }
        }
        guard planAuthorized, let owner = activeRegistrationID,
              !isConnecting, !isDisconnecting,
              models.contains(where: { $0.slug == selectedModel }) else {
            throw SessionError.noActiveSession
        }
        let revision = generation, model = selectedModel
        return { [self] input, namespace in
            try await self.respondForCoach(input: input, namespace: namespace,
                                           owner: owner, revision: revision, model: model)
        }
    }

    private func respondForCoach(input: [CoachInferenceInput], namespace: Data?,
                                 owner: String, revision: Int, model: String) async throws -> CoachInferenceResult {
        func validate() throws {
            try Task.checkCancellation()
            guard generation == revision, activeRegistrationID == owner,
                  selectedModel == model, planAuthorized,
                  !isConnecting, !isDisconnecting,
                  models.contains(where: { $0.slug == model }) else { throw SessionError.sessionChanged }
        }
        try validate()
        failureDiagnostic = nil
        do {
            let token = try await auth.accessToken(expectedRegistrationID: owner)
            try validate()
            let result = try await client.respond(model: model, input: input,
                                                  toolNamespace: namespace, accessToken: token, diagnostic: { [weak self] failure in
                await self?.recordDiagnostic(failure, revision: revision, model: model)
            })
            try validate()
            failureDiagnostic = nil
            return result
        } catch {
            try validate()
            if !(error is CancellationError) { await reflectFailure(error, revision: revision) }
            throw error
        }
    }

    func waitForProbe() async { await probeTask?.value }

    func deleteSample() async {
        let task = probeTask
        task?.cancel()
        cancelConnection()
        let deletionRevision = generation
        let id = job?.id
        // Remove first, before awaiting a cancelled transport, so late output cannot resurrect capture.
        do { if let id { try jobStore.remove(id: id) } }
        catch {
            await task?.value
            guard deletionRevision == generation else { return }
            isAnalyzing = false; probeTask = nil
            markStorageUnavailable()
            return
        }
        job = nil; lastCompletedProbe = nil; inferenceState = nil
        isStorageUnavailable = false
        preferences.removeObject(forKey: "quotaJobID")
        await task?.value
        guard deletionRevision == generation else { return }
        isAnalyzing = false; probeTask = nil; isLoadingModels = false; notice = nil
    }

    func disconnect() async {
        guard !isDisconnecting else { return }
        let previousOwner = activeRegistrationID
        let previousModels = models
        let previousModel = selectedModel
        cancelConnection()
        let revision = generation
        isDisconnecting = true
        defer { isDisconnecting = false }
        let task = probeTask
        task?.cancel()
        accountState = .disconnected; activeRegistrationID = nil
        models = []; selectedModel = ""; lastCompletedProbe = nil; inferenceState = nil
        var outcome: RevocationOutcome?
        var retained: SessionSnapshot?
        do { outcome = try await auth.disconnect() }
        catch { retained = await auth.snapshot() }
        if outcome != nil, preferences.string(forKey: "selectedRegistrationID") == previousOwner {
            preferences.removeObject(forKey: "selectedRegistrationID")
        }
        if outcome != nil {
            preferences.removeObject(forKey: "notEligibleRegistrationID")
            preferences.removeObject(forKey: "notEligibleNoticeSeenRegistrationID")
        }
        await task?.value
        // No new probe can start while disconnecting; always settle its running flag.
        probeTask = nil; isAnalyzing = false
        guard revision == generation else { return }
        _ = reloadSavedJob()
        if let outcome {
            notice = outcome == .confirmed ? .disconnected : .unconfirmed
        } else {
            apply(retained)
            if let retained, retained.registrationID == previousOwner {
                preferences.set(retained.registrationID, forKey: "selectedRegistrationID")
                models = previousModels; selectedModel = previousModel
            }
            notice = .storageFailed
        }
    }

    func enterBackground() {
        isForeground = false
        cancelConnection()
        probeTask?.cancel()
        isLoadingModels = false
        lastCompletedProbe = nil
    }

    func enterForeground() async {
        isForeground = true
        let revision = generation
        await probeTask?.value
        guard revision == generation, !isConnecting, !isDisconnecting else { return }
        isAnalyzing = false; probeTask = nil
        let snapshot = await auth.snapshot()
        guard revision == generation else { return }
        apply(snapshot)
        let storageAvailable = reloadSavedJob()
        if planAuthorized, models.isEmpty { await loadModels() }
        if planNotEligible { await checkEligibility() }
        guard revision == generation else { return }
        if storageAvailable { resumePending() }
    }

    private func apply(_ snapshot: SessionSnapshot?) {
        #if DEBUG
        if isAccountFixture { return }
        #endif
        activeRegistrationID = snapshot?.registrationID
        planScopeGranted = snapshot?.planPermissionGranted ?? false
        accountState = snapshot.map {
            preferences.string(forKey: "notEligibleRegistrationID") == $0.registrationID ? .planNotEligible
                : $0.planPermissionGranted && preferences.string(forKey: "pausedRegistrationID") != $0.registrationID
                ? .connected : .planPermissionMissing
        } ?? .disconnected
        if !planAuthorized { models = []; selectedModel = ""; lastCompletedProbe = nil; inferenceState = nil }
    }

    private func updateSavedState() {
        lastCompletedProbe = nil
        guard let job, job.registrationID == activeRegistrationID, planAuthorized else { inferenceState = nil; return }
        switch job.state {
        case .pending: inferenceState = .queued
        case .analyzing: inferenceState = .analyzing
        case .needsRetry:
            inferenceState = preferences.string(forKey: "quotaJobID") == job.id.uuidString ? .quotaReached : .needsRetry
        case .completed: inferenceState = .completed; lastCompletedProbe = job.result
        }
    }

    @discardableResult
    private func reloadSavedJob() -> Bool {
        do {
            job = try jobStore.load()
            isStorageUnavailable = false
            if notice == .storageFailed { notice = nil }
            updateSavedState()
            return true
        } catch {
            markStorageUnavailable()
            return false
        }
    }

    private func markStorageUnavailable() {
        isStorageUnavailable = true
        lastCompletedProbe = nil
        inferenceState = job == nil ? nil : .needsRetry
        notice = .storageFailed
    }

    private func recordDiagnostic(_ failure: ResponseFailureDiagnostic, revision: Int, model: String) {
        guard revision == generation, selectedModel == model else { return }
        failureDiagnostic = failure
    }

    private func reflectFailure(_ error: any Error, revision: Int) async {
        let snapshot = await auth.snapshot()
        guard revision == generation else { return }
        if failureDiagnostic == nil { failureDiagnostic = ResponseFailureDiagnostic(error: error) }
        apply(snapshot)
        if error as? ResponsesClient.Failure == .quotaReached {
            if let job { preferences.set(job.id.uuidString, forKey: "quotaJobID") }
            inferenceState = .quotaReached; notice = .quota
        }
        else if error as? ResponsesClient.Failure == .notEligible {
            markNotEligible(snapshot)
            notice = nil
        } else if error as? ResponsesClient.Failure == .forbidden {
            pausePermission(snapshot)
            notice = snapshot == nil ? .revoked : .permission
        } else if error as? ResponsesClient.Failure == .unauthorized {
            pausePermission(snapshot)
            notice = .revoked
        } else if error as? SessionError == .invalidRefresh || snapshot == nil {
            accountState = .disconnected; models = []; selectedModel = ""; notice = .revoked
        } else if error as? SessionError == .planPermissionMissing { accountState = .planPermissionMissing; notice = .permission }
        else { notice = job == nil ? .unavailable : .retry }
    }

    #if DEBUG
    /// UI tests only: a fixture account has no saved session, so lifecycle re-applies keep it.
    @ObservationIgnored private var isAccountFixture = false
    func applyPlanAccessFixture(_ state: ProofState) {
        isAccountFixture = true; activeRegistrationID = "fixture-registration"; accountState = state
    }
    /// UI tests only: a connected account offering two synthetic models.
    func applyModelMenuFixture() {
        isAccountFixture = true; activeRegistrationID = "fixture-registration"; accountState = .connected
        models = [AvailableModel(slug: "fixture-sol", displayName: "GPT-6.2 Sol"), AvailableModel(slug: "fixture-astra", displayName: "GPT-6.2 Astra")]
        selectedModel = "fixture-sol"
    }
    #endif

    private func markNotEligible(_ snapshot: SessionSnapshot?) {
        guard let snapshot else { return pausePermission(nil) }
        preferences.set(snapshot.registrationID, forKey: "notEligibleRegistrationID")
        if preferences.string(forKey: "pausedRegistrationID") == snapshot.registrationID { preferences.removeObject(forKey: "pausedRegistrationID") }
        accountState = .planNotEligible
        models = []; selectedModel = ""; lastCompletedProbe = nil; inferenceState = nil
    }

    private func pausePermission(_ snapshot: SessionSnapshot?) {
        if let snapshot { preferences.set(snapshot.registrationID, forKey: "pausedRegistrationID") }
        accountState = snapshot == nil ? .disconnected : .planPermissionMissing
        models = []; selectedModel = ""; lastCompletedProbe = nil; inferenceState = nil
    }
}
