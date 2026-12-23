package com.yakov103.mivu.connection

import com.sun.net.httpserver.HttpServer
import com.yakov103.mivu.TestResources
import com.yakov103.mivu.analysis.EligibilityCheck
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachTools
import java.net.InetSocketAddress
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGPTConnectionTest {
    private val identity = SyntheticIdentity()
    private val auth = FakeAuthServer()
    private val store = MemoryCredentialStore()
    private val prefs = MemoryPreferences()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val planScopes = "openid offline_access resource.invoke chatgpt.tokens.use.direct"
    @Volatile private var grantedScopes = planScopes
    private val tokenPath = "/api/accounts/oauth/token"
    private val registration = AccountRegistration(VerifiedIdentity("https://auth.openai.com", "synthetic-account"), identity.clientID)
    @Volatile private var nonce = ""
    @Volatile private var subject = "synthetic-account"

    // Synthetic Responses host: two listed models; `/v1/responses` replies with [status] after [release] opens.
    private val apiPaths = CopyOnWriteArrayList<String>()
    @Volatile private var catalog = listOf("synthetic-model-a", "synthetic-model-b")
    @Volatile private var names = emptyMap<String, String>()
    @Volatile private var status = 200
    @Volatile private var release = CountDownLatch(0)
    @Volatile private var errorBody = ""
    @Volatile private var dropResponses = false
    private val responseBodies = CopyOnWriteArrayList<String>()
    private val api = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = java.util.concurrent.Executors.newCachedThreadPool()
        createContext("/") { ex ->
            val sent = ex.requestBody.readBytes().decodeToString()
            apiPaths += ex.requestURI.path
            val models = ex.requestURI.path == "/v1/models"
            if (!models) { responseBodies += sent; release.await(5, TimeUnit.SECONDS) }
            if (!models && dropResponses) { ex.close(); return@createContext }
            val code = if (models) 200 else status
            val body = if (code != 200) errorBody else if (models) JSONObject().put("models", catalog.map {
                mapOf("slug" to it, "display_name" to (names[it] ?: it), "visibility" to "list")
            }).toString() else "data: $COMPLETED\n\n"
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) }
            ex.close()
        }
        start()
    }

    init {
        auth.respond = { request ->
            when (request.path) {
                "/.well-known/jwks.json" -> 200 to identity.jwks
                tokenPath -> 200 to tokenReply()
                else -> 200 to ""
            }
        }
    }

    @After fun stop() {
        scope.cancel()
        auth.close()
        api.stop(0)
    }

    private fun connection() = ChatGPTConnection(store, AuthSession(store, auth.endpoints),
        ResponsesClient("http://127.0.0.1:${api.address.port}/v1/"), prefs, scope)

    @Test fun nanoDownloadOutlivesTheScreenAndRefreshesStatus() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        var starts = 0
        val c = connection()
        c.downloadForTest = { starts++; flow { emit(0.5f); gate.await(); emit(1f) } }
        c.statusForTest = { NanoStatus.available }
        val job = c.startNanoDownload()!!
        assertSame(job, c.startNanoDownload()) // idempotent while running
        withTimeout(5_000) { c.state.first { it.nanoProgress == 0.5f } }
        gate.complete(Unit) // no screen collects anything: the app-scope job finishes alone
        job.join()
        withTimeout(5_000) { c.state.first { it.nano == NanoStatus.available } }
        assertNull(c.state.value.nanoProgress)
        assertEquals(false, c.state.value.nanoFailed)
        assertEquals(1, starts)
    }

    @Test fun failedNanoDownloadIsFlaggedAndRetryable() = runBlocking {
        val c = connection()
        c.downloadForTest = { flow { throw java.io.IOException("synthetic") } }
        c.statusForTest = { NanoStatus.downloadable }
        c.startNanoDownload()!!.join()
        assertEquals(true, c.state.value.nanoFailed)
        assertNull(c.state.value.nanoProgress)
        c.downloadForTest = { flow { emit(1f) } }
        c.startNanoDownload()!!.join()
        assertEquals(false, c.state.value.nanoFailed)
    }

    private fun now() = System.currentTimeMillis() / 1000

    private fun tokenReply() = JSONObject(mapOf("access_token" to "synthetic-access", "refresh_token" to "synthetic-refresh",
        "id_token" to identity.token(mapOf("nonce" to nonce, "sub" to subject, "iat" to now() - 10, "exp" to now() + 300)),
        "token_type" to "Bearer", "expires_in" to 3600, "scope" to grantedScopes)).toString()

    private fun consent() { prefs.edit().putBoolean("openAISharingConsent", true).commit() }

    /** A session saved by an earlier sign-in: its credentials and the chosen registration. */
    private fun saved(expiresAt: Long = now() + 3600) {
        store.replace(Credentials(registration, "synthetic-access", "synthetic-refresh", "synthetic-id-token",
            planScopes.split(" ").toSet(), expiresAt))
        prefs.edit().putString("selectedRegistrationID", registration.id).commit()
    }

    private fun restored() = connection().also { runBlocking { it.restore() } }

    /** A synthetic browser: reads `state` and `nonce` from the authorization URL and follows the loopback redirect. */
    private fun browser(error: String? = null): (String) -> Unit = { url ->
        val query = URI(url).rawQuery.split("&").associate {
            it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
        }
        nonce = query.getValue("nonce")
        val result = if (error != null) "error=$error" else "code=synthetic-code&client_id=${identity.clientID}"
        runCatching { URL("${query.getValue("redirect_uri")}?state=${query.getValue("state")}&$result").readBytes() }
    }

    private fun connect(c: ChatGPTConnection, open: (String) -> Unit = browser()) = runBlocking { c.connect(open).join() }

    private val input = listOf(CoachInferenceInput.Message(CoachInferenceInput.Role.user, "two boiled eggs and a slice of toast"))

    private fun respond(c: ChatGPTConnection): Result<*> = runBlocking { runCatching { c.inference()(input, CoachTools.declarations()) } }

    private fun awaitResponseRequest() {
        val deadline = System.currentTimeMillis() + 5_000
        while ("/v1/responses" !in apiPaths) {
            check(System.currentTimeMillis() < deadline) { "no responses request" }
            Thread.sleep(5)
        }
    }

    @Test fun restoreWithoutConsentStaysDisconnected() {
        saved()
        val c = restored()
        assertEquals(AccountState.disconnected, c.state.value.account)
        assertFalse(c.state.value.planAuthorized)
        assertTrue(apiPaths.isEmpty())
    }

    @Test fun restoreWithConsentLoadsModelsAndSelectsFirst() {
        consent(); saved()
        val state = restored().state.value
        assertEquals(AccountState.connected, state.account)
        assertEquals(registration.id, state.registrationID)
        assertEquals(catalog, state.models.map { it.slug })
        assertEquals("synthetic-model-a", state.selectedModel)
        assertTrue(state.planAuthorized)
    }

    @Test fun connectRequiresConsent() {
        var opened = false
        val c = connection()
        connect(c) { opened = true }
        assertFalse(opened)
        assertTrue(auth.requests.isEmpty())
        assertEquals(AccountState.disconnected, c.state.value.account)
    }

    @Test fun connectSuccessConnectsAndKeepsSelectionInCatalog() {
        consent()
        val c = connection()
        assertEquals("Continue with ChatGPT", TestResources.english.getString(c.state.value.buttonTitle))
        connect(c)
        val state = c.state.value
        assertEquals(AccountState.connected, state.account)
        assertEquals(store.registrations().single().id, state.registrationID)
        assertFalse(state.isConnecting)
        assertEquals("synthetic-model-a", state.selectedModel)
        assertEquals("Reauthorize ChatGPT", TestResources.english.getString(state.buttonTitle))
        c.selectModel("synthetic-model-b")
        c.selectModel("not-in-catalog")
        assertEquals("synthetic-model-b", c.state.value.selectedModel)
        assertTrue(c.state.value.planAuthorized)
    }

    @Test fun modelAskedForInChatSwitchesOnlyAfterTheTurn() {
        consent(); saved()
        val c = restored()
        assertEquals("""{"applies":"next message","changed":true,"model":"synthetic-model-b"}""", c.requestModel("Synthetic-Model-B"))
        assertEquals("the turn keeps its model", "synthetic-model-a", c.state.value.selectedModel)
        c.finishModelRequest(applied = true)
        assertEquals("synthetic-model-b", c.state.value.selectedModel)
        assertEquals(ModelNotice(ModelNotice.Kind.Changed, "synthetic-model-a", "synthetic-model-b", "synthetic-model-a"), c.state.value.modelNotice)
        assertEquals("""{"available":["synthetic-model-a","synthetic-model-b"],"changed":false}""", c.requestModel("the smarter one"))
        c.requestModel("synthetic-model-a")
        c.finishModelRequest(applied = false) // a failed turn drops the request
        c.finishModelRequest(applied = true)
        assertEquals("synthetic-model-b", c.state.value.selectedModel)
    }

    @Test fun modelRequestNeverCrossesToOnDeviceOrAnotherAccount() {
        consent(); saved()
        val c = restored()
        c.choose(CoachProvider.onDevice)
        assertEquals("""{"changed":false,"reason":"Coach AI is switched in Settings"}""", c.requestModel("synthetic-model-b"))
        assertTrue(c.state.value.coachModels.isEmpty())
        c.choose(CoachProvider.chatGPT)
        assertEquals(catalog, c.state.value.coachModels.map { it.slug })
        c.requestModel("synthetic-model-b")
        runBlocking { c.disconnect() }
        c.finishModelRequest(applied = true) // the account it was asked under is gone
        assertEquals("", c.state.value.selectedModel)
    }

    @Test fun networkFailureShowsOfflineNotice() {
        consent()
        auth.delayMs = 1_000 // past the 300 ms client timeout: the token host is unreachable
        val c = connection()
        connect(c)
        assertEquals(ConnectionNotice.offline, c.state.value.notice)
        assertEquals(AccountState.disconnected, c.state.value.account)
        assertFalse(c.state.value.isConnecting)
        assertTrue(store.records.isEmpty())
        auth.delayMs = 0
        connect(c)
        assertEquals(AccountState.connected, c.state.value.account)
        assertNull(c.state.value.notice)
    }

    @Test fun anExpiredSessionLetsAnyAccountSignIn() {
        consent(); saved(expiresAt = 0)
        prefs.edit().putString("notEligibleRegistrationID", registration.id).putString("notEligibleNoticeSeenRegistrationID", registration.id).commit()
        auth.respond = { if (it.path == tokenPath) 400 to """{"error":"invalid_grant"}""" else 200 to identity.jwks }
        val c = restored()
        assertEquals(AccountState.disconnected, c.state.value.account)
        assertEquals(ConnectionNotice.revoked, c.state.value.notice)
        assertFalse(c.state.value.savedRegistration)
        for (key in listOf("selectedRegistrationID", "notEligibleRegistrationID", "notEligibleNoticeSeenRegistrationID")) assertNull(key, prefs.getString(key, null))
        auth.respond = { if (it.path == "/.well-known/jwks.json") 200 to identity.jwks else 200 to tokenReply() }
        subject = "another-account"
        connect(c)
        assertEquals(AccountState.connected, c.state.value.account)
    }

    @Test fun deniedShowsDeniedNotice() {
        consent()
        val c = connection()
        connect(c, browser(error = "access_denied"))
        assertEquals(ConnectionNotice.denied, c.state.value.notice)
        assertTrue(auth.requests.isEmpty())
    }

    @Test fun cancelShowsCancelled() {
        consent()
        val c = connection()
        val opened = CompletableDeferred<Unit>()
        runBlocking {
            val job = c.connect { opened.complete(Unit) }
            withTimeout(5_000) { opened.await() }
            assertTrue(c.state.value.isConnecting)
            c.cancelConnection()
            job.join()
        }
        assertEquals(ConnectionNotice.cancelled, c.state.value.notice)
        assertFalse(c.state.value.isConnecting)
        assertTrue(auth.requests.isEmpty())
    }

    @Test fun disconnectClearsStateAndReportsOutcome() {
        consent()
        for ((revokeStatus, notice) in listOf(200 to ConnectionNotice.disconnected, 500 to ConnectionNotice.unconfirmed)) {
            auth.respond = { (if (it.path.endsWith("/revoke")) revokeStatus else 200) to "" }
            saved()
            val c = restored()
            runBlocking { c.disconnect() }
            val state = c.state.value
            assertTrue(store.records.isEmpty())
            assertEquals(notice, state.notice)
            assertEquals(AccountState.disconnected, state.account)
            assertNull(state.registrationID)
            assertTrue(state.models.isEmpty())
            assertFalse(state.isDisconnecting)
        }
    }

    @Test fun disconnectDuringRespondThrowsSessionChanged() {
        consent(); saved()
        val c = restored()
        release = CountDownLatch(1)
        val result = runBlocking {
            val pending = async(Dispatchers.IO) { respond(c) }
            awaitResponseRequest()
            c.disconnect()
            release.countDown()
            pending.await()
        }
        assertEquals(SessionError.SessionChanged, result.exceptionOrNull())
        assertTrue(store.records.isEmpty())
    }

    @Test fun selectModelChangeDuringRespondThrowsSessionChanged() {
        consent(); saved()
        val c = restored()
        release = CountDownLatch(1)
        val result = runBlocking {
            val pending = async(Dispatchers.IO) { respond(c) }
            awaitResponseRequest()
            c.selectModel("synthetic-model-b")
            release.countDown()
            pending.await()
        }
        assertEquals(SessionError.SessionChanged, result.exceptionOrNull())
        assertEquals(AccountState.connected, c.state.value.account)
    }

    @Test fun restoreBringsBackOnlyTheChosenAccount() {
        consent()
        // Account A's credentials remain from before consent; the person connects B, then disconnects it.
        store.replace(Credentials(registration, "synthetic-access", "synthetic-refresh", "synthetic-id-token",
            planScopes.split(" ").toSet(), now() + 3600))
        subject = "synthetic-account-b"
        val c = connection()
        connect(c)
        assertEquals(AccountState.connected, c.state.value.account)
        assertTrue(c.state.value.registrationID != registration.id)
        runBlocking { c.disconnect() }
        val relaunched = restored()
        assertEquals(AccountState.disconnected, relaunched.state.value.account)
        assertNull(relaunched.state.value.registrationID)
        assertNull(relaunched.auth.snapshot())
    }

    @Test fun modelChangeMidTurnEndsTheTurn() {
        consent(); saved()
        val c = restored()
        val turn = c.inference()
        runBlocking { turn(input, CoachTools.declarations()) }
        c.selectModel("synthetic-model-b")
        val next = runBlocking { runCatching { turn(input, CoachTools.declarations()) } }
        assertEquals(SessionError.SessionChanged, next.exceptionOrNull())
        assertEquals(1, apiPaths.count { it == "/v1/responses" })
    }

    @Test fun offlineRefreshShowsOfflineNotice() {
        consent(); saved(expiresAt = now())
        auth.delayMs = 1_000
        assertEquals(ConnectionNotice.offline, restored().state.value.notice)
    }

    /** The sign-in still works but the reply's host does not answer: offline. A host that answers with an error is not. */
    @Test fun unreachableResponsesHostShowsOfflineNotice() {
        consent(); saved()
        val c = restored()
        status = 503
        respond(c)
        assertEquals(ConnectionNotice.unavailable, c.state.value.notice)
        api.stop(0)
        respond(c)
        assertEquals(ConnectionNotice.offline, c.state.value.notice)
    }

    @Test fun respondReturnsTheModelReply() {
        consent(); saved()
        assertEquals("Synthetic reply", (respond(restored()).getOrThrow() as com.yakov103.mivu.coach.CoachInferenceResult).text)
    }

    @Test fun unauthorizedPausesPlanPermission() {
        consent(); saved()
        val c = restored()
        status = 401
        assertEquals(ResponsesClient.Failure.Unauthorized, respond(c).exceptionOrNull())
        val state = c.state.value
        assertEquals(AccountState.planPermissionMissing, state.account)
        assertEquals(ConnectionNotice.revoked, state.notice)
        assertEquals("Enable ChatGPT plan usage", TestResources.english.getString(state.buttonTitle))
        assertFalse(state.planAuthorized)
        val modelRequests = apiPaths.count { it == "/v1/models" }
        val relaunched = restored()
        assertEquals(AccountState.planPermissionMissing, relaunched.state.value.account)
        assertEquals(modelRequests, apiPaths.count { it == "/v1/models" })
    }

    @Test fun quotaSetsQuotaNotice() {
        consent(); saved()
        val c = restored()
        status = 429
        assertEquals(ResponsesClient.Failure.QuotaReached, respond(c).exceptionOrNull())
        assertEquals(ConnectionNotice.quota, c.state.value.notice)
        assertEquals(AccountState.connected, c.state.value.account)
    }

    @Test fun disconnectLeavesNanoAsTheDefault() {
        consent(); saved()
        val c = restored()
        c.onDeviceForTest = fakeNano
        assertEquals(CoachProvider.chatGPT, c.state.value.provider)
        runBlocking { c.disconnect() }
        assertFalse(c.state.value.savedRegistration)
        assertEquals(CoachProvider.onDevice, c.state.value.provider)
    }

    @Test fun planUnauthorizedWithoutModels() {
        consent(); saved()
        catalog = emptyList()
        val c = restored()
        assertEquals(AccountState.connected, c.state.value.account)
        assertFalse(c.state.value.planAuthorized)
        assertEquals(SessionError.NoActiveSession, respond(c).exceptionOrNull())
        assertFalse("/v1/responses" in apiPaths)
    }

    private val fakeNano = object : com.yakov103.mivu.analysis.OnDeviceModel {
        override suspend fun turn(text: String, images: List<ByteArray>) = error("unused")
        override suspend fun pick(phrase: String, options: List<com.yakov103.mivu.analysis.NutritionTable.Food>) = 0
    }

    private fun eligibilityRequests() = responseBodies.count { EligibilityCheck.PROMPT in it }

    /** A saved paid session whose first Coach request comes back as the not-eligible 403. */
    private fun notEligible(): ChatGPTConnection {
        consent(); saved()
        val c = restored()
        status = 403; errorBody = NOT_ELIGIBLE
        assertEquals(ResponsesClient.Failure.NotEligible, respond(c).exceptionOrNull())
        return c
    }

    @Test fun notEligibleMarksStateNotPermission() {
        val c = notEligible()
        assertEquals(AccountState.planNotEligible, c.state.value.account)
        assertNull(c.state.value.notice)
        assertNull(prefs.getString("pausedRegistrationID", null))
        assertEquals(registration.id, prefs.getString("notEligibleRegistrationID", null))
    }

    @Test fun notEligibleSurvivesRestore() {
        notEligible()
        val relaunched = restored()
        assertEquals(AccountState.planNotEligible, relaunched.state.value.account)
        assertEquals(registration.id, relaunched.state.value.registrationID)
        assertFalse(relaunched.state.value.canInfer)
    }

    @Test fun notEligibleFallsBackToNano() {
        val c = notEligible()
        c.choose(CoachProvider.chatGPT)
        // Until the phone has said whether on-device AI can answer, the notice waits: it is shown once and kept for good.
        assertFalse(c.state.value.showsNotEligibleNotice)
        c.statusForTest = { NanoStatus.unavailable }
        runBlocking { c.refreshNano()!!.join() }
        assertTrue(c.state.value.showsNotEligibleNotice)
        c.acknowledgeNotEligibleNotice()
        assertFalse(c.state.value.showsNotEligibleNotice)
        c.onDeviceForTest = fakeNano
        assertEquals(CoachProvider.onDevice, c.state.value.provider)
        assertTrue(c.state.value.canInfer)
        assertFalse(c.state.value.showsNotEligibleNotice)
        c.choose(CoachProvider.onDevice)
        assertEquals(CoachProvider.onDevice, c.state.value.provider)
    }

    @Test fun noticeIsShownUntilAcknowledgedAndSurvivesRestore() {
        notEligible().acknowledgeNotEligibleNotice()
        assertFalse(restored().state.value.showsNotEligibleNotice)
    }

    @Test fun paidSignInSendsOneEligibilityCheck() {
        consent()
        val c = connection()
        connect(c)
        assertEquals(1, eligibilityRequests())
        assertEquals(1, responseBodies.size)
        assertEquals(AccountState.connected, c.state.value.account)
        assertTrue(c.state.value.planAuthorized)
    }

    @Test fun freeSignInIsMarkedNotEligible() {
        consent()
        status = 403; errorBody = NOT_ELIGIBLE
        val c = connection()
        connect(c)
        assertEquals(AccountState.planNotEligible, c.state.value.account)
        assertEquals(c.state.value.registrationID, prefs.getString("notEligibleRegistrationID", null))
        assertNull(prefs.getString("pausedRegistrationID", null))
        assertTrue(c.state.value.models.isEmpty())
    }

    @Test fun transientEligibilityFailureLocksNothing() {
        consent()
        status = 503; errorBody = """{"error":{"code":"subscription_sharing_usage_unavailable"}}"""
        val c = connection()
        connect(c)
        assertEquals(AccountState.connected, c.state.value.account)
        assertNull(prefs.getString("notEligibleRegistrationID", null))
        status = 200; dropResponses = true // the host hangs up
        connect(c)
        assertEquals(AccountState.connected, c.state.value.account)
        assertNull(prefs.getString("notEligibleRegistrationID", null))
        assertTrue(c.state.value.planAuthorized)
    }

    @Test fun recheckSuccessRestoresChatGPT() {
        val c = notEligible()
        status = 200
        runBlocking { c.checkEligibility(force = true) }
        assertEquals(AccountState.connected, c.state.value.account)
        assertNull(prefs.getString("notEligibleRegistrationID", null))
        assertTrue(c.state.value.planAuthorized)
    }

    @Test fun recheckDoesNotRefetchTheCatalog() {
        val c = notEligible()
        val before = apiPaths.count { it == "/v1/models" }
        runBlocking { c.checkEligibility(force = true); c.checkEligibility(force = true) }
        assertEquals(before, apiPaths.count { it == "/v1/models" })
    }

    @Test fun revokedTokenDuringRecheckIsRevoked() {
        val c = notEligible()
        status = 401
        runBlocking { c.checkEligibility(force = true) }
        assertEquals(AccountState.planPermissionMissing, c.state.value.account)
        assertEquals(ConnectionNotice.revoked, c.state.value.notice)
        assertEquals(AccountState.planPermissionMissing, restored().state.value.account)
    }

    @Test fun recheckFinishingAfterDisconnectChangesNothing() {
        val c = notEligible()
        status = 200
        release = CountDownLatch(1)
        runBlocking {
            val pending = async(Dispatchers.IO) { c.checkEligibility(force = true) }
            val seen = responseBodies.size
            val deadline = System.currentTimeMillis() + 5_000
            while (responseBodies.size == seen) { check(System.currentTimeMillis() < deadline); Thread.sleep(5) }
            c.disconnect()
            release.countDown()
            pending.await()
        }
        assertEquals(AccountState.disconnected, c.state.value.account)
        assertNull(c.state.value.registrationID)
    }

    @Test fun secondConsentWithoutScopeIsNotEligible() {
        consent(); saved()
        prefs.edit().putString("pausedRegistrationID", registration.id).commit()
        val c = restored()
        assertEquals(AccountState.planPermissionMissing, c.state.value.account)
        grantedScopes = "openid offline_access"
        connect(c)
        assertEquals(AccountState.planNotEligible, c.state.value.account)
        assertFalse(c.state.value.planScopeGranted)
        assertTrue("Enable ChatGPT plan usage" != TestResources.english.getString(c.state.value.buttonTitle))
    }

    @Test fun signInWithoutPlanPermissionExplainsWhyAnalysisIsUnavailable() {
        consent()
        grantedScopes = "openid offline_access"
        val c = connection()
        connect(c)
        assertTrue(c.state.value.registrationID != null)
        assertEquals(AccountState.planPermissionMissing, c.state.value.account)
        assertEquals(ConnectionNotice.permission, c.state.value.notice)
        assertEquals(0, eligibilityRequests())
        assertEquals(ConnectionNotice.permission, restored().state.value.notice)
    }

    @Test fun disconnectClearsNotEligibleKeys() {
        val c = notEligible()
        c.acknowledgeNotEligibleNotice()
        assertEquals(registration.id, prefs.getString("notEligibleNoticeSeenRegistrationID", null))
        runBlocking { c.disconnect() }
        assertNull(prefs.getString("notEligibleRegistrationID", null))
        assertNull(prefs.getString("notEligibleNoticeSeenRegistrationID", null))
    }

    @Test fun restoreRechecksNotEligibleAccount() {
        notEligible()
        val before = eligibilityRequests()
        status = 200
        val relaunched = restored()
        assertEquals(before + 1, eligibilityRequests())
        assertEquals(AccountState.connected, relaunched.state.value.account)
    }

    @Test fun startRecheckIsThrottled() {
        val c = notEligible()
        val before = eligibilityRequests()
        runBlocking { c.checkEligibility(); c.checkEligibility() }
        assertEquals(before + 1, eligibilityRequests())
    }

    @Test fun connectedAccountIsNotRecheckedOnOpen() {
        consent(); saved()
        restored()
        assertTrue(responseBodies.isEmpty())
    }

    private companion object {
        const val NOT_ELIGIBLE = """{"error":{"code":"subscription_sharing_user_not_eligible"}}"""
        const val COMPLETED = """{"type":"response.completed","response":{"status":"completed","model":"synthetic-model-a","output":[""" +
            """{"type":"message","id":"msg_1","role":"assistant","status":"completed","content":[{"type":"output_text","text":"Synthetic reply"}]}]}}"""
    }

    @Test fun modelChoiceIsRememberedPerAccountAndAnUpgradeCanBeUndone() {
        consent(); saved()
        names = mapOf("sol-1" to "GPT-6.1 Sol", "sol-2" to "GPT-6.2 Sol", "astra" to "GPT-6.2 Astra")
        catalog = listOf("astra", "sol-1")
        val c = restored()
        assertEquals("astra", c.state.value.selectedModel)
        c.selectModel("sol-1")
        assertNull("a pick from the menu needs no notice", c.state.value.modelNotice)
        assertEquals("sol-1", restored().state.value.selectedModel)

        catalog = listOf("astra", "sol-1", "sol-2")
        val upgraded = restored()
        assertEquals("sol-2", upgraded.state.value.selectedModel)
        assertEquals(ModelNotice(ModelNotice.Kind.Upgraded, "GPT-6.1 Sol", "GPT-6.2 Sol", "sol-1"), upgraded.state.value.modelNotice)
        upgraded.undoModelChange()
        assertEquals("sol-1", upgraded.state.value.selectedModel)
        assertNull(upgraded.state.value.modelNotice)
        assertEquals("the declined version is not offered again", "sol-1", restored().state.value.selectedModel)
    }

    @Test fun aSwitchUnderAReplySaysItIsAnsweringAgain() {
        consent(); saved()
        val c = restored()
        c.selectModel("synthetic-model-b")
        c.noteReanswering()
        assertEquals(ModelNotice(ModelNotice.Kind.Reanswering, "synthetic-model-b", "synthetic-model-b", null), c.state.value.modelNotice)
        c.dismissModelNotice()
        assertNull(c.state.value.modelNotice)
    }
}
