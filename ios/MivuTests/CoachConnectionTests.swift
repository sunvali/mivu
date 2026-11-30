import Foundation
import Testing
@testable import Mivu

@Suite @MainActor struct CoachConnectionTests {
    @Test(arguments: [false, true])
    func clearsEarlierResponseDiagnosticAfterCatalogFailureOrDisconnect(disconnect: Bool) async throws {
        let fixture = try CoachConnectionFixture(catalogStatusAfterResponse: 401, response: {
            SessionReply(status: 400, data: Data(#"{"error":{"code":"subscription_sharing_unsupported_capability","param":"input"}}"#.utf8))
        })
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        await #expect(throws: ResponsesClient.Failure.http(status: 400)) {
            try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        }
        #expect(fixture.connection.failureDiagnostic?.providerCode == "subscription_sharing_unsupported_capability")
        if disconnect {
            await fixture.connection.disconnect()
            #expect(fixture.connection.failureDiagnostic == nil)
        } else {
            await fixture.connection.loadModels()
            #expect(fixture.connection.failureDiagnostic?.classification == "unauthorized")
            #expect(fixture.connection.failureDiagnostic?.providerCode == nil)
            #expect(fixture.connection.notice == .revoked)
        }
    }

    @Test func providerDiagnosticPreservesAuthorizedSessionAndOriginalFailure() async throws {
        let fixture = try CoachConnectionFixture(response: {
            SessionReply(status: 400, data: Data(#"{"error":{"code":"subscription_sharing_unsupported_capability","param":"input","message":"private synthetic content"}}"#.utf8))
        })
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        await #expect(throws: ResponsesClient.Failure.http(status: 400)) {
            try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        }
        #expect(fixture.connection.planAuthorized)
        #expect(fixture.connection.notice == .unavailable)
        #expect(fixture.connection.failureDiagnostic?.httpStatus == 400)
        #expect(fixture.connection.failureDiagnostic?.providerCode == "subscription_sharing_unsupported_capability")
        #expect(fixture.connection.failureDiagnostic?.summary.contains("private") == false)
        #expect(fixture.preferences.string(forKey: "pausedRegistrationID") == nil)
    }

    @Test func connectedChatGPTStaysTheDefaultWhenAppleIsAvailable() async throws {
        let fixture = try CoachConnectionFixture(appleAvailable: true)
        defer { fixture.cleanup() }
        // Before the saved session restores, a captured meal must wait for ChatGPT rather than go on-device.
        #expect(fixture.connection.provider == .chatGPT && !fixture.connection.canInfer)
        #expect(throws: SessionError.noActiveSession) { try fixture.connection.coachInference() }
        await fixture.connection.restore()
        #expect(fixture.connection.planAuthorized && fixture.connection.provider == .chatGPT)
        let infer = try fixture.connection.coachInference()
        _ = try await infer([.message(role: .user, text: "Synthetic meal")], try CoachTools.declarations())
        #expect(fixture.requests.count == 1, "A connected plan keeps sending Coach requests to ChatGPT")
        #expect(fixture.connection.tunesTargets)
        fixture.connection.provider = .apple
        #expect(fixture.connection.provider == .apple, "An explicit Apple choice still wins")
        // The formula estimate beats the on-device model for daily targets, so Apple never tunes them.
        #expect(!fixture.connection.tunesTargets)
        #expect(!fixture.connection.showsPlanWelcome, "On-device Coach does not use the ChatGPT plan")
        fixture.connection.provider = .chatGPT
        #expect(fixture.connection.showsPlanWelcome, "Welcome waits until ChatGPT is the Coach")
    }

    @Test func disconnectedDoesNotCreateInferenceOrSendRequests() async throws {
        let fixture = try CoachConnectionFixture()
        defer { fixture.cleanup() }
        #expect(throws: SessionError.noActiveSession) { try fixture.connection.coachInference() }
        #expect(fixture.requests.count == 0)
    }

    @Test func structuredResponseUsesSharedSelectedAccountAndModel() async throws {
        let fixture = try CoachConnectionFixture()
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        let result = try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        #expect(result.text == "Synthetic guidance")
        #expect(result.calls.first?.namespace == "mivu")
        #expect(result.calls.first?.name == "get_context")
        #expect(fixture.requests.count == 1)
        #expect(fixture.connection.job == nil)
    }

    @Test func selectedModelChangeRejectsBoundInferenceBeforeTransport() async throws {
        let fixture = try CoachConnectionFixture()
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        fixture.connection.selectedModel = "second-model"
        await #expect(throws: SessionError.sessionChanged) {
            try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        }
        #expect(fixture.requests.count == 0)
    }

    @Test(arguments: [false, true]) func delayedResponseCannotCrossModelOrAccountChange(disconnect: Bool) async throws {
        let release = DispatchSemaphore(value: 0)
        let fixture = try CoachConnectionFixture(response: {
            guard release.wait(timeout: .now() + 5) == .success else { throw URLError(.timedOut) }
            return coachConnectionCompletion()
        })
        defer { release.signal(); fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        let task = Task { try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace) }
        try await waitForCoachRequest(fixture.requests)
        let revision = fixture.connection.sessionRevision
        if disconnect {
            await fixture.connection.disconnect()
            #expect(fixture.connection.sessionRevision != revision)
        } else { fixture.connection.selectedModel = "second-model" }
        release.signal()
        await #expect(throws: SessionError.sessionChanged) { try await task.value }
        #expect(fixture.connection.lastCompletedProbe == nil)
    }

    @Test func permissionFailureUpdatesSharedSettingsSession() async throws {
        let fixture = try CoachConnectionFixture(response: { SessionReply(status: 403, data: Data()) })
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        await #expect(throws: ResponsesClient.Failure.forbidden) {
            try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        }
        #expect(fixture.connection.accountState == .planPermissionMissing)
        #expect(fixture.connection.models.isEmpty)
        #expect(fixture.connection.notice == .permission)
    }

    @Test func temporaryUsageFailurePreservesAccountAndBoundInference() async throws {
        let fixture = try CoachConnectionFixture(usageFailures: 1)
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let infer = try fixture.connection.coachInference()
        let owner = fixture.connection.activeRegistrationID
        let models = fixture.connection.models
        await #expect(throws: ResponsesClient.Failure.usageUnavailable) {
            try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        }
        #expect(fixture.connection.planAuthorized)
        #expect(fixture.connection.activeRegistrationID == owner)
        #expect(fixture.connection.models == models)
        #expect(fixture.preferences.string(forKey: "pausedRegistrationID") == nil)
        #expect(ProbeRunner.isTransient(ResponsesClient.Failure.usageUnavailable))
        _ = try await infer([.message(role: .user, text: "Synthetic lunch")], Self.namespace)
        #expect(fixture.requests.count == 2)
    }

    /// A busy service gets five retries over about 30 seconds before the person is asked to try again.
    @Test(arguments: [3, 6], [200, 503])
    func usageOutageRetriesBoundedRoundAndKeepsSavedInput(failures: Int, status: Int) async throws {
        let fixture = try CoachConnectionFixture(usageFailures: failures, usageFailureStatus: status, response: coachConnectionTextCompletion)
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let store = DiaryStore(directory: fixture.directory.appending(path: "Diary"))
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic usage recovery"))
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        let delays = CoachUsageDelays()
        let coach = CoachViewModel(diary: diary, connection: fixture.connection, sleep: { duration in
            await delays.record(duration)
        })
        coach.draft.text = "Synthetic temporary usage outage"
        let id = coach.draft.submissionID
        #expect(await coach.send())
        await coach.waitForWorker()
        #expect(fixture.requests.count == failures + (failures == 3 ? 1 : 0))
        #expect(await delays.seconds == (failures == 3 ? [1, 2, 4] : [1, 2, 4, 8, 15]))
        #expect(fixture.connection.planAuthorized)
        #expect((try? await diary.store.snapshotForExport())?.coachTurns.count == 1)
        #expect((try? await diary.store.snapshotForExport())?.coachTurns.first?.id == id)
        #expect((try? await diary.store.snapshotForExport())?.coachTurns.first?.text == "Synthetic temporary usage outage")
        #expect((try? await diary.store.snapshotForExport())?.coachTurns.first?.state == (failures == 3 ? .completed : .needsRetry))
        if failures == 6 {
            coach.resume(); await coach.waitForWorker()
            #expect(fixture.requests.count == 6)
            await coach.retry(id)
            await coach.waitForWorker()
            #expect(fixture.requests.count == 7)
            #expect((try? await diary.store.snapshotForExport())?.coachTurns.first?.state == .completed)
        }
    }

    /// The turn keeps its model to the end, so the switch lands after the reply and is announced with Undo.
    @Test func coachAskedSwitchAppliesAfterTheReply() async throws {
        let attempts = CoachConnectionRequests()
        let fixture = try CoachConnectionFixture(response: {
            attempts.append()
            return attempts.count == 1 ? coachConnectionSetModel() : coachConnectionTextCompletion()
        })
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let store = DiaryStore(directory: fixture.directory.appending(path: "Diary"))
        _ = try await store.createProfile(DiaryProfile(name: "Synthetic model switch"))
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: fixture.connection, sleep: { _ in })
        coach.draft.text = "Use the second synthetic model"
        #expect(await coach.send())
        await coach.waitForWorker()
        #expect((try? await diary.store.snapshotForExport())?.coachTurns.first?.state == .completed)
        #expect(fixture.connection.selectedModel == "second-model")
        #expect(fixture.connection.modelNotice == ModelNotice(kind: .changed, from: "Synthetic", to: "Second synthetic", undoSlug: "fixture-model"))
    }

    /// Coach lists only the models of the Coach AI chosen in Settings, never the other provider's.
    @Test func chatGPTCoachNeverSuggestsApple() async throws {
        let fixture = try CoachConnectionFixture(appleAvailable: true, response: coachConnectionTextCompletion)
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        #expect(fixture.connection.provider == .chatGPT)
        #expect(fixture.connection.coachModels.map(\.slug) == ["fixture-model", "second-model"])
        let diary = DiaryViewModel(store: DiaryStore(directory: fixture.directory.appending(path: "Diary")))
        let coach = CoachViewModel(diary: diary, connection: fixture.connection, sleep: { _ in })
        #expect(!coach.requestModel("the smarter one").contains("Apple"))
        #expect(coach.requestModel("Apple").contains(#""changed":false"#))
        #expect(fixture.connection.provider == .chatGPT)
        // Apple chosen in Settings: Coach offers no ChatGPT models, and neither chat nor Settings' model picker leaves Apple.
        fixture.connection.provider = .apple
        #expect(fixture.connection.coachModels.isEmpty)
        #expect(coach.requestModel("Second synthetic").contains(#""changed":false"#))
        fixture.connection.choose("second-model")
        #expect(fixture.connection.provider == .apple)
    }

    @Test func profileChangeDuringUsageRetryDelayStopsBeforeAnotherRequest() async throws {
        let attempts = CoachConnectionRequests()
        let fixture = try CoachConnectionFixture(response: {
            attempts.append()
            return attempts.count == 1 ? SessionReply(status: 503, data: Data()) : coachConnectionTextCompletion()
        })
        defer { fixture.cleanup() }
        await fixture.connection.restore()
        let store = DiaryStore(directory: fixture.directory.appending(path: "Diary"))
        let profile = DiaryProfile(name: "Synthetic original profile")
        _ = try await store.createProfile(profile)
        let diary = DiaryViewModel(store: store)
        await diary.load(createDefaultProfile: false)
        let coach = CoachViewModel(diary: diary, connection: fixture.connection, sleep: { _ in
            await diary.createProfile(name: "Synthetic other profile")
            await diary.switchProfile(profile.id)
        })
        coach.draft.text = "Synthetic profile-fenced retry"
        let id = coach.draft.submissionID
        #expect(await coach.send())
        await coach.waitForWorker()
        #expect(diary.readModel?.profile.id == profile.id)
        #expect(fixture.requests.count == 1)
        let turn = try await exportedTurn(store, turnID: id, expectedProfileID: profile.id)
        #expect(turn.assistantText == nil)
        #expect(turn.text == "Synthetic profile-fenced retry")
    }

    private static var namespace: Data {
        Data(#"{"type":"namespace","name":"mivu","tools":[{"type":"function","name":"get_context","parameters":{"type":"object","properties":{}}}]}"#.utf8)
    }
}

private actor CoachUsageDelays {
    var seconds: [Int64] = []
    func record(_ duration: Duration) { seconds.append(duration.components.seconds) }
}

private final class CoachConnectionRequests: @unchecked Sendable {
    private let lock = NSLock()
    private var responses = 0
    var count: Int { lock.withLock { responses } }
    func append() { lock.withLock { responses += 1 } }
}

private final class CoachCredentialStore: CredentialStoring, @unchecked Sendable {
    private let lock = NSLock()
    private var credentials: Credentials?
    init() { credentials = savedCredentials(now: .now, expired: false) }
    func hostID() throws -> String { "urn:uuid:00000000-0000-4000-8000-000000000002" }
    func registrations() throws -> [AccountRegistration] { lock.withLock { credentials.map { [$0.registration] } ?? [] } }
    func load(registrationID: String) throws -> Credentials? { lock.withLock { credentials?.registrationID == registrationID ? credentials : nil } }
    func replace(_ value: Credentials) throws { lock.withLock { credentials = value } }
    func delete(registrationID: String) throws { lock.withLock { if credentials?.registrationID == registrationID { credentials = nil } } }
}

@MainActor private struct CoachConnectionFixture {
    let directory = URL.temporaryDirectory.appending(path: "CoachConnection-" + UUID().uuidString)
    let preferencesName = "CoachConnection-" + UUID().uuidString
    let preferences: UserDefaults
    let requests = CoachConnectionRequests()
    let connection: ChatGPTConnection
    init(usageFailures: Int? = nil, usageFailureStatus: Int = 200, catalogStatusAfterResponse: Int? = nil, appleAvailable: Bool = false,
         response: @escaping @Sendable () throws -> SessionReply = coachConnectionCompletion) throws {
        let store = CoachCredentialStore()
        preferences = UserDefaults(suiteName: preferencesName)!
        preferences.set(try store.registrations().first?.id, forKey: "selectedRegistrationID")
        preferences.set(true, forKey: "openAISharingConsent")
        let requests = requests
        let session = syntheticSession { request in
            switch request.url?.path {
            case "/v1/models":
                if let catalogStatusAfterResponse, requests.count > 0 { return SessionReply(status: catalogStatusAfterResponse, data: Data()) }
                return SessionReply(status: 200, data: Data(#"{"models":[{"slug":"fixture-model","display_name":"Synthetic","visibility":"list"},{"slug":"second-model","display_name":"Second synthetic","visibility":"list"}]}"#.utf8))
            case "/v1/responses":
                requests.append()
                let body = try #require(request.httpBody)
                let payload = try #require(JSONSerialization.jsonObject(with: body) as? [String: Any])
                #expect(payload["model"] as? String == "fixture-model")
                #expect(payload["store"] as? Bool == false)
                #expect(payload["tools"] != nil)
                if let usageFailures, requests.count <= usageFailures {
                    if usageFailureStatus == 503 {
                        return SessionReply(status: 503, data: Data(#"{"error":{"code":"subscription_sharing_usage_unavailable","message":"Synthetic temporary outage","type":"server_error","param":null}}"#.utf8))
                    }
                    return SessionReply(status: 200, data: Data("event: response.failed\ndata: {\"type\":\"response.failed\",\"response\":{\"status\":\"failed\",\"model\":\"fixture-model\",\"error\":{\"code\":\"subscription_sharing_usage_unavailable\",\"message\":\"Synthetic temporary outage\",\"param\":null}}}\n\n".utf8))
                }
                return try response()
            case "/api/accounts/oauth/revoke": return SessionReply(status: 200, data: Data())
            default: throw URLError(.badURL)
            }
        }
        connection = ChatGPTConnection(auth: AuthSession(session: session, store: store), client: ResponsesClient(session: session), jobStore: ProbeJobStore(directory: directory), preferences: preferences, appleModelAvailable: { appleAvailable })
    }
    func cleanup() {
        preferences.removePersistentDomain(forName: preferencesName)
        try? FileManager.default.removeItem(at: directory)
    }
}

private func coachConnectionCompletion() -> SessionReply {
    SessionReply(status: 200, data: Data("event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\",\"model\":\"fixture-model\",\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Synthetic guidance\"}]},{\"type\":\"function_call\",\"id\":\"synthetic-id\",\"call_id\":\"synthetic-call\",\"name\":\"get_context\",\"namespace\":\"mivu\",\"arguments\":\"{}\"}]}}\n\n".utf8))
}
private func coachConnectionSetModel() -> SessionReply {
    SessionReply(status: 200, data: Data("event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\",\"model\":\"fixture-model\",\"output\":[{\"type\":\"function_call\",\"id\":\"synthetic-id\",\"call_id\":\"synthetic-call\",\"name\":\"set_model\",\"namespace\":\"mivu\",\"arguments\":\"{\\\"model\\\":\\\"Second synthetic\\\"}\"}]}}\n\n".utf8))
}
private func coachConnectionTextCompletion() -> SessionReply {
    SessionReply(status: 200, data: Data("event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\",\"model\":\"fixture-model\",\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Synthetic guidance\"}]}]}}\n\n".utf8))
}
private func waitForCoachRequest(_ requests: CoachConnectionRequests) async throws {
    for _ in 0..<2_000 {
        if requests.count > 0 { return }
        try await Task.sleep(for: .milliseconds(1))
    }
    throw URLError(.timedOut)
}
