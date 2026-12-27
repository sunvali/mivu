package com.yakov103.mivu.connection

import android.content.SharedPreferences
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import com.yakov103.mivu.R
import com.yakov103.mivu.analysis.AvailableModel
import com.yakov103.mivu.analysis.EligibilityCheck
import com.yakov103.mivu.coach.CoachTools
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.analysis.FoodTable
import com.yakov103.mivu.analysis.GeminiNano
import com.yakov103.mivu.analysis.OnDeviceInference
import com.yakov103.mivu.analysis.OnDeviceModel
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject

@Suppress("EnumEntryName") // iOS case names
enum class AccountState { disconnected, connected, planPermissionMissing, planNotEligible }

@Suppress("EnumEntryName")
enum class ConnectionNotice(@StringRes val text: Int) {
    cancelled(R.string.connection_cancelled),
    denied(R.string.connection_denied),
    unavailable(R.string.connection_unavailable),
    offline(R.string.connection_offline),
    quota(R.string.connection_quota),
    permission(R.string.connection_permission),
    revoked(R.string.connection_revoked),
    disconnected(R.string.connection_disconnected),
    unconfirmed(R.string.connection_unconfirmed),
    storageFailed(R.string.connection_storage_failed),
}

@Suppress("EnumEntryName") // ML Kit `FeatureStatus`, plus AICore still fetching its configuration
enum class NanoStatus { unavailable, downloadable, downloading, preparing, available }

/** iOS `Provider`: `onDevice` is Gemini Nano, a no-account fallback for logging; ChatGPT is the main Coach. */
@Suppress("EnumEntryName")
enum class CoachProvider { chatGPT, onDevice }

data class ConnectionState(
    val account: AccountState = AccountState.disconnected,
    val registrationID: String? = null,
    val models: List<AvailableModel> = emptyList(),
    val selectedModel: String = "",
    /** The last model change, until it is undone, dismissed or the next message goes. */
    val modelNotice: ModelNotice? = null,
    val isConnecting: Boolean = false,
    val isDisconnecting: Boolean = false,
    val notice: ConnectionNotice? = null,
    val consented: Boolean = false,
    val planWelcomeSeen: Boolean = false,
    val storedProvider: CoachProvider? = null,
    /** A chosen ChatGPT account is saved, whether or not it restored (iOS reads `selectedRegistrationID`). */
    val savedRegistration: Boolean = false,
    val nano: NanoStatus = NanoStatus.unavailable,
    /** A Nano check has answered; until then [nano] is only the default. */
    val nanoKnown: Boolean = false,
    /** Gemini Nano download progress 0..1 while one runs; it keeps running when the person leaves the screen. */
    val nanoProgress: Float? = null,
    val nanoFailed: Boolean = false,
    /** The saved session carries the plan scopes, so a not-eligible account can be re-checked without signing in again. */
    val planScopeGranted: Boolean = false,
    val notEligibleNoticeSeen: Boolean = false,
    val isCheckingEligibility: Boolean = false,
) {
    val planAuthorized get() = account == AccountState.connected && !isConnecting && !isDisconnecting && models.any { it.slug == selectedModel }

    /**
     * The person's choice, always: a stored on-device choice never switches to ChatGPT on its own, so meals stay on the
     * phone until the person picks ChatGPT. Without a choice, on-device when this phone can run it, then ChatGPT.
     */
    val provider get() = when {
        // A plan that can't be used in other apps hands ChatGPT's role to on-device AI while it is available.
        account == AccountState.planNotEligible && nano == NanoStatus.available && storedProvider != CoachProvider.onDevice -> CoachProvider.onDevice
        storedProvider != null -> storedProvider
        // Someone with a saved ChatGPT connection keeps it until they pick on-device, also while it restores at launch.
        planAuthorized || registrationID != null || savedRegistration -> CoachProvider.chatGPT
        nano == NanoStatus.available -> CoachProvider.onDevice
        else -> CoachProvider.chatGPT
    }
    /** The plan can't be used and nothing else can answer, so the person is told once. */
    val showsNotEligibleNotice get() = account == AccountState.planNotEligible && nanoKnown && nano != NanoStatus.available && !notEligibleNoticeSeen
    /** On-device is chosen but a Nano check says the model cannot answer; Pip points to Settings. */
    val nanoMissing get() = provider == CoachProvider.onDevice && nanoKnown && nano != NanoStatus.available
    /** Whether the current provider can answer a Coach turn now. */
    val canInfer get() = if (provider == CoachProvider.onDevice) nano == NanoStatus.available else planAuthorized
    /** The models Coach may list: only the Coach AI chosen in Settings, never the other provider's. */
    val coachModels get() = if (provider == CoachProvider.chatGPT && planAuthorized) models else emptyList()
    /** Only ChatGPT tunes onboarding targets; the formula estimate beats the on-device model there. */
    val tunesTargets get() = provider == CoachProvider.chatGPT && planAuthorized
    val showsPlanWelcome get() = account == AccountState.connected && !planWelcomeSeen && !isConnecting && !isCheckingEligibility

    /** iOS `ChatGPTConnectButton.defaultTitle`. */
    @get:StringRes val buttonTitle get() = when {
        account == AccountState.planPermissionMissing -> R.string.enable_chatgpt_plan_usage
        registrationID == null -> R.string.connection_continue
        else -> R.string.connection_reauthorize
    }
}

/**
 * Port of iOS `ChatGPTConnection` without the sample probe: the account, OpenAI sharing consent, the plan-permission
 * pause, models, the selected model and notices. It holds state only; tokens stay in [auth] and its store.
 */
class ChatGPTConnection(
    private val store: CredentialStoring,
    /** The process's one session; read directly only by the debug proof screen. */
    val auth: AuthSession,
    private val client: ResponsesClient,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val nano: GeminiNano? = null,
    /** The process's one FNDDS table, opened on the first on-device turn. */
    private val table: Lazy<FoodTable>? = null,
    /** Current app resources, read per turn so a language switch reaches on-device replies immediately. */
    private val resources: (() -> Resources)? = null,
) {
    private val _state = MutableStateFlow(ConnectionState(consented = prefs.getBoolean(CONSENT, false),
        planWelcomeSeen = prefs.getBoolean(WELCOME, false), savedRegistration = prefs.getString(SELECTED, null) != null,
        storedProvider = prefs.getString(PROVIDER, null)?.let { name -> CoachProvider.entries.firstOrNull { it.name == name } }))
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    /** Replaces Gemini Nano in instrumented tests and reports it available. */
    @VisibleForTesting internal var onDeviceForTest: OnDeviceModel? = null
        set(value) {
            field = value
            _state.update { it.copy(nano = if (value != null) NanoStatus.available else NanoStatus.unavailable, nanoKnown = value != null) }
        }

    // Guards generation and every state change that depends on it; nothing suspends while it is held.
    private val lock = Any()
    private var generation = 0
    private var connecting: Job? = null
    private var lastEligibilityCheck: Long? = null
    // Checks in flight; a stale one finishing must not hide a newer one's "Checking".
    private var eligibilityChecks = 0
    // The catalog of the signed-in account, so re-checks send one tiny request and nothing else.
    private var catalog: List<AvailableModel>? = null
    // A sign-in waits for launch restoration so a late restore cannot replace the new session.
    private val restoring = Mutex()

    /** Launch restoration; a session saved before consent stays unused until the person agrees. */
    suspend fun restore() {
        val s = state.value
        if (s.isConnecting || s.isDisconnecting || !s.consented) return
        val revision = synchronized(lock) { generation }
        try {
            // Only the account the person chose; other saved credentials stay unused (iOS `selectedRegistrationID`).
            val selection = prefs.getString(SELECTED, null) ?: return
            restoring.withLock { auth.restore(selection) }
            if (!ifCurrent(revision) { apply(auth.snapshot()) }) return
            if (state.value.account == AccountState.connected) loadModels(revision)
            else if (state.value.account == AccountState.planNotEligible) checkEligibility()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ifCurrent(revision) { _state.update { it.copy(notice = ConnectionNotice.unavailable) } }
        }
    }

    /** Only the person's "Agree and Continue" calls this. */
    fun recordConsent() {
        prefs.edit().putBoolean(CONSENT, true).apply()
        _state.update { it.copy(consented = true) }
    }

    fun acknowledgeNotEligibleNotice() {
        val owner = _state.value.registrationID ?: return
        prefs.edit().putString(NOT_ELIGIBLE_SEEN, owner).apply()
        _state.update { it.copy(notEligibleNoticeSeen = true) }
    }

    fun acknowledgePlanWelcome() {
        prefs.edit().putBoolean(WELCOME, true).apply()
        _state.update { it.copy(planWelcomeSeen = true) }
    }

    fun choose(provider: CoachProvider) {
        prefs.edit().putString(PROVIDER, provider.name).apply()
        _state.update { it.copy(storedProvider = provider) }
    }

    @VisibleForTesting internal var statusForTest: (suspend () -> NanoStatus?)? = null
    @VisibleForTesting internal var downloadForTest: (() -> Flow<Float>)? = null
    private var nanoDownload: Job? = null

    /** Re-reads whether Gemini Nano can run on this phone, off the caller's thread; launch and each return call it. A failed check keeps what is known. */
    fun refreshNano(): Job? {
        val read = statusForTest ?: nano?.let { it::status } ?: return null
        return scope.launch {
            val status = read() ?: return@launch
            if (onDeviceForTest == null) _state.update { it.copy(nano = status, nanoKnown = true) }
        }
    }

    /** Downloads Gemini Nano in the app's scope, so leaving a screen does not stop it; one at a time, then re-reads its status. */
    fun startNanoDownload(): Job? = synchronized(lock) {
        nanoDownload?.takeIf { it.isActive }?.let { return it }
        val download = downloadForTest?.invoke() ?: nano?.download() ?: return null
        _state.update { it.copy(nanoProgress = 0f, nanoFailed = false) }
        scope.launch {
            try {
                download.collect { progress -> _state.update { it.copy(nanoProgress = progress) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(nanoFailed = true) }
            } finally {
                _state.update { it.copy(nanoProgress = null) }
            }
            refreshNano()
        }.also { nanoDownload = it }
    }

    /** Starts a sign-in that [open]s the authorization URL in a browser; does nothing without consent or while busy. */
    fun connect(open: (String) -> Unit): Job = synchronized(lock) {
        val s = _state.value
        if (!s.consented || s.isConnecting || s.isDisconnecting) return Job().apply { complete() }
        val revision = ++generation
        _state.update { it.copy(isConnecting = true, notice = null) }
        scope.launch { authorize(revision, open) }.also { job ->
            connecting = job
            job.invokeOnCompletion {
                ifCurrent(revision) { connecting = null; _state.update { it.copy(isConnecting = false) } }
            }
        }
    }

    private suspend fun authorize(revision: Int, open: (String) -> Unit) {
        val loop = LoopbackCallback()
        try {
            restoring.withLock {}
            val current = state.value
            val selection = current.registrationID ?: prefs.getString(SELECTED, null)
            val returning = store.registrations().firstOrNull { it.id == selection }
            // The second consent: a signed-in account that still lacks plan permission or was refused is asked once more.
            val askedConsent = returning != null && current.account in listOf(AccountState.planPermissionMissing, AccountState.planNotEligible)
            val attempt = OAuthAttempt.make(store.hostID(), returning?.issuedClientID, loop.start(), requestPlanConsent = askedConsent)
            if (!ifCurrent(revision) {}) return
            open(attempt.authorizationUrl)
            val code = attempt.consumeCallback(withTimeout(5 * 60_000L) { loop.await() })
            val session = auth.establish(code, attempt.verifier, attempt.nonce, returning?.id)
            val applied = ifCurrent(revision) {
                prefs.edit().putString(SELECTED, session.registration.id).apply()
                _state.update { it.copy(savedRegistration = true) }
                if (prefs.getString(PAUSED, null) == session.registration.id) prefs.edit().remove(PAUSED).apply()
                _state.update { it.copy(models = emptyList(), selectedModel = "") }
                catalog = null
                val snapshot = auth.snapshot()
                // Asked twice and still no plan scope: OpenAI doesn't offer this plan to other apps.
                if (snapshot?.planPermissionGranted == true) prefs.edit().remove(NOT_ELIGIBLE).remove(NOT_ELIGIBLE_SEEN).apply()
                else if (askedConsent) prefs.edit().putString(NOT_ELIGIBLE, session.registration.id).apply()
                apply(snapshot)
            }
            if (applied && state.value.account == AccountState.connected) {
                loadModels(revision)
                checkEligibility(force = true)
            }
        } catch (e: Exception) {
            val notice = when (e) {
                is CancellationException -> ConnectionNotice.cancelled // includes the five-minute timeout
                OAuthError.Denied -> ConnectionNotice.denied
                SessionError.NetworkUnavailable -> ConnectionNotice.offline
                else -> ConnectionNotice.unavailable
            }
            ifCurrent(revision) { _state.update { it.copy(notice = notice) } }
        } finally {
            loop.close()
        }
    }

    fun cancelConnection(): Unit = synchronized(lock) {
        val wasConnecting = _state.value.isConnecting
        generation++
        connecting?.cancel()
        connecting = null
        _state.update { it.copy(isConnecting = false, notice = if (wasConnecting) ConnectionNotice.cancelled else it.notice) }
    }

    /** iOS `choose`: uses [slug] and remembers it for this account. Only a switch asked for in chat is [announce]d. */
    fun selectModel(slug: String, announce: Boolean = false): Unit = synchronized(lock) {
        val s = _state.value
        val model = s.models.firstOrNull { it.slug == slug } ?: return
        val previous = s.models.firstOrNull { it.slug == s.selectedModel }?.takeIf { announce && it.slug != slug }
        remember(ModelChoice(slug, ModelFamily.parse(model.displayName)?.first))
        _state.update {
            it.copy(selectedModel = slug,
                modelNotice = previous?.let { old -> ModelNotice(ModelNotice.Kind.Changed, old.displayName, model.displayName, old.slug) })
        }
    }

    /** After an upgrade, Undo holds the older version until a newer one than the declined appears. */
    fun undoModelChange(): Unit = synchronized(lock) {
        val s = _state.value
        val notice = s.modelNotice
        val model = s.models.firstOrNull { it.slug == notice?.undoSlug } ?: return dismissModelNotice()
        remember(ModelChoice(model.slug, ModelFamily.parse(model.displayName)?.first,
            s.selectedModel.takeIf { notice?.kind == ModelNotice.Kind.Upgraded }))
        _state.update { it.copy(selectedModel = model.slug, modelNotice = null) }
    }

    /** The model was switched under a reply, which starts again with the new one. */
    fun noteReanswering() = _state.update { s ->
        val name = s.models.firstOrNull { it.slug == s.selectedModel }?.displayName ?: return@update s
        s.copy(modelNotice = ModelNotice(ModelNotice.Kind.Reanswering, name, name, null))
    }

    fun dismissModelNotice() = _state.update { it.copy(modelNotice = null) }

    private val choiceKey: String? get() = _state.value.registrationID?.let { "modelChoice.$it" }

    private fun remember(choice: ModelChoice?) {
        val key = choiceKey ?: return
        prefs.edit().putString(key, choice?.let { SwiftJson.encodeToString(ModelChoice.serializer(), it) }).apply() // null removes
    }

    // A switch asked for in chat: its slug and the account it was asked under, applied once that turn finishes.
    private var queuedModel: Pair<String, String?>? = null

    /**
     * iOS `CoachViewModel.requestModel`: matches what the person named against this plan's models and queues the switch;
     * nothing changes until [finishModelRequest]. Apple versus ChatGPT is a Settings choice, so chat never crosses it.
     */
    fun requestModel(name: String): String {
        val s = _state.value
        fun json(vararg fields: Pair<String, Any>) = JsonObject(fields.associate { (key, value) -> key to CoachTools.json(value) }).toString()
        val available = s.coachModels
        if (available.isEmpty()) return json("changed" to false, "reason" to "Coach AI is switched in Settings") // not shown: the model reads it
        val model = ModelFamily.match(name, available) ?: return json("available" to available.map { it.displayName }, "changed" to false)
        synchronized(lock) { queuedModel = model.slug to s.registrationID }
        return json("applies" to "next message", "changed" to true, "model" to model.displayName) // not shown: the model reads it
    }

    /** Applies the queued switch when the turn completed, and always forgets it. A switch asked under one account never lands on another. */
    fun finishModelRequest(applied: Boolean) {
        val queued = synchronized(lock) { queuedModel.also { queuedModel = null } } ?: return
        if (applied && queued.second == _state.value.registrationID) selectModel(queued.first, announce = true)
    }

    /** iOS `disconnect`: state clears first, then the session is deleted and revoked. */
    suspend fun disconnect() {
        val (revision, previous) = synchronized(lock) {
            if (_state.value.isDisconnecting) return
            val previous = _state.value
            cancelConnection()
            _state.update {
                it.copy(isDisconnecting = true, account = AccountState.disconnected, registrationID = null,
                    models = emptyList(), selectedModel = "", modelNotice = null)
            }
            generation to previous
        }
        try {
            val outcome = try { auth.disconnect() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            ifCurrent(revision) {
                if (outcome != null) {
                    if (prefs.getString(SELECTED, null) == previous.registrationID) prefs.edit().remove(SELECTED).apply()
                    prefs.edit().remove(NOT_ELIGIBLE).remove(NOT_ELIGIBLE_SEEN).apply()
                    catalog = null
                    _state.update { it.copy(savedRegistration = prefs.getString(SELECTED, null) != null) }
                    val notice = if (outcome == RevocationOutcome.Confirmed) ConnectionNotice.disconnected else ConnectionNotice.unconfirmed
                    _state.update { it.copy(notice = notice) }
                } else {
                    // The store refused the delete; the session is still active.
                    val retained = auth.snapshot()
                    apply(retained)
                    if (retained != null && retained.registrationID == previous.registrationID) {
                        prefs.edit().putString(SELECTED, retained.registrationID).apply()
                        _state.update { it.copy(savedRegistration = true) }
                        _state.update { it.copy(models = previous.models, selectedModel = previous.selectedModel) }
                    }
                    _state.update { it.copy(notice = ConnectionNotice.storageFailed) }
                }
            }
        } finally {
            _state.update { it.copy(isDisconnecting = false) }
        }
    }

    private data class Binding(val generation: Int, val owner: String?, val model: String)

    /**
     * iOS `inference()`: binds one Coach turn to the session, account and model current now. Every round and retry of
     * that turn goes through the returned function and ends with [SessionError.SessionChanged] once any of them changes.
     */
    fun inference(): suspend (List<CoachInferenceInput>, JsonObject?) -> CoachInferenceResult {
        val s = _state.value
        if (s.provider == CoachProvider.onDevice) {
            val model = onDeviceForTest ?: nano
            val table = table
            val res = resources?.invoke()
            if (!s.canInfer || model == null || table == null || res == null) return { _, _ -> throw SessionError.NoActiveSession }
            return { input, tools -> OnDeviceInference.respond(input, tools, model, table.value, res) }
        }
        val binding = synchronized(lock) {
            val current = _state.value
            if (current.planAuthorized) Binding(generation, current.registrationID, current.selectedModel) else null
        } ?: return { _, _ -> throw SessionError.NoActiveSession }
        return { input, tools -> respond(binding, input, tools) }
    }

    /** iOS `respondForCoach`. */
    private suspend fun respond(binding: Binding, input: List<CoachInferenceInput>, tools: JsonObject?): CoachInferenceResult {
        val (revision, owner, model) = binding
        suspend fun validate() {
            currentCoroutineContext().ensureActive()
            synchronized(lock) {
                val s = _state.value
                if (generation != revision || s.registrationID != owner || s.selectedModel != model || !s.planAuthorized) {
                    throw SessionError.SessionChanged
                }
            }
        }
        validate()
        try {
            val token = auth.accessToken(expectedRegistrationID = owner)
            validate()
            val result = client.respond(model, input, tools, token)
            validate()
            return result
        } catch (e: Exception) {
            validate()
            if (e !is CancellationException) reflectFailure(e, revision)
            throw e
        }
    }

    private suspend fun loadModels(revision: Int) {
        val owner = state.value.registrationID ?: return
        try {
            val token = auth.accessToken(expectedRegistrationID = owner)
            if (!ifCurrent(revision) {}) return
            val fetched = client.models(token)
            ifCurrent(revision) { adopt(fetched) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reflectFailure(e, revision)
        }
    }

    private fun adopt(fetched: List<AvailableModel>) {
        catalog = fetched
        val saved = choiceKey?.let { prefs.getString(it, null) }
            ?.let { runCatching { SwiftJson.decodeFromString(ModelChoice.serializer(), it) }.getOrNull() }
        val result = ModelFamily.resolve(fetched, saved)
        if (saved != null) remember(result.choice)
        val from = fetched.firstOrNull { it.slug == result.upgradedFrom }
        val to = fetched.firstOrNull { it.slug == result.slug }
        _state.update { s ->
            s.copy(models = fetched, selectedModel = result.slug,
                modelNotice = if (from != null && to != null && s.provider == CoachProvider.chatGPT)
                    ModelNotice(ModelNotice.Kind.Upgraded, from.displayName, to.displayName, from.slug) else s.modelNotice)
        }
    }

    /** One tiny request that tells whether OpenAI lets this account's plan be used here; temporary failures change nothing. */
    suspend fun checkEligibility(force: Boolean = false) {
        val (revision, owner, selected) = synchronized(lock) {
            val s = _state.value
            val owner = s.registrationID
            val now = System.currentTimeMillis()
            if ((s.account != AccountState.connected && s.account != AccountState.planNotEligible) || !s.planScopeGranted ||
                owner == null || s.isDisconnecting || (!force && (eligibilityChecks > 0 || lastEligibilityCheck?.let { now - it < RECHECK_MS } == true))
            ) return
            eligibilityChecks++
            _state.update { it.copy(isCheckingEligibility = true) }
            Triple(generation, owner, s.selectedModel)
        }
        try {
            val token = auth.accessToken(expectedRegistrationID = owner)
            val models = catalog ?: client.models(token)
            val model = models.firstOrNull { it.slug == selected }?.slug ?: models.firstOrNull()?.slug ?: return
            client.run(model, EligibilityCheck.PROMPT, null, null, token)
            answered()
            ifCurrent(revision) {
                if (_state.value.account != AccountState.planNotEligible) return@ifCurrent
                prefs.edit().remove(NOT_ELIGIBLE).remove(NOT_ELIGIBLE_SEEN).apply()
                apply(auth.snapshot())
                if (_state.value.account == AccountState.connected) adopt(models)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (e) {
                ResponsesClient.Failure.NotEligible -> { answered(); ifCurrent(revision) { markNotEligible(auth.snapshot()) } }
                ResponsesClient.Failure.Unauthorized, ResponsesClient.Failure.Forbidden, SessionError.InvalidRefresh -> reflectFailure(e, revision)
            }
        } finally {
            synchronized(lock) { if (--eligibilityChecks == 0) _state.update { it.copy(isCheckingEligibility = false) } }
        }
    }

    /** Only a real answer starts the 15-minute wait; a check that failed on the way is free to run again. */
    private fun answered() = synchronized(lock) { lastEligibilityCheck = System.currentTimeMillis() }

    private fun markNotEligible(snapshot: SessionSnapshot?) {
        if (snapshot == null) return pause(null)
        prefs.edit().putString(NOT_ELIGIBLE, snapshot.registrationID).apply()
        if (prefs.getString(PAUSED, null) == snapshot.registrationID) prefs.edit().remove(PAUSED).apply()
        _state.update { it.copy(account = AccountState.planNotEligible, models = emptyList(), selectedModel = "", notice = null) }
    }

    private fun reflectFailure(error: Exception, revision: Int) {
        ifCurrent(revision) {
            val snapshot = auth.snapshot()
            apply(snapshot)
            val notice = when {
                error == ResponsesClient.Failure.QuotaReached -> ConnectionNotice.quota
                error == ResponsesClient.Failure.NotEligible -> { markNotEligible(snapshot); null }
                error == ResponsesClient.Failure.Forbidden -> { pause(snapshot); if (snapshot == null) ConnectionNotice.revoked else ConnectionNotice.permission }
                error == ResponsesClient.Failure.Unauthorized -> { pause(snapshot); ConnectionNotice.revoked }
                error == SessionError.InvalidRefresh || snapshot == null -> {
                    // The expired session is gone, so the next sign-in may choose any ChatGPT account.
                    if (error == SessionError.InvalidRefresh) {
                        prefs.edit().remove(SELECTED).remove(NOT_ELIGIBLE).remove(NOT_ELIGIBLE_SEEN).apply()
                        _state.update { it.copy(savedRegistration = false) }
                    }
                    _state.update { it.copy(account = AccountState.disconnected, models = emptyList(), selectedModel = "") }
                    ConnectionNotice.revoked
                }
                error == SessionError.PlanPermissionMissing -> {
                    _state.update { it.copy(account = AccountState.planPermissionMissing) }
                    ConnectionNotice.permission
                }
                CoachEngine.isTransient(error) && !CoachEngine.isBusy(error) -> ConnectionNotice.offline
                else -> ConnectionNotice.unavailable
            }
            _state.update { it.copy(notice = notice) }
        }
    }

    private fun pause(snapshot: SessionSnapshot?) {
        // A revoked or refused token no longer says anything about the plan; the next sign-in decides again.
        if (snapshot != null) prefs.edit().putString(PAUSED, snapshot.registrationID).remove(NOT_ELIGIBLE).apply()
        _state.update {
            it.copy(account = if (snapshot == null) AccountState.disconnected else AccountState.planPermissionMissing,
                models = emptyList(), selectedModel = "")
        }
    }

    private fun apply(snapshot: SessionSnapshot?) = _state.update { s ->
        val account = when {
            snapshot == null -> AccountState.disconnected
            prefs.getString(NOT_ELIGIBLE, null) == snapshot.registrationID -> AccountState.planNotEligible
            snapshot.planPermissionGranted && prefs.getString(PAUSED, null) != snapshot.registrationID -> AccountState.connected
            else -> AccountState.planPermissionMissing
        }
        val cleared = if (account == AccountState.connected) s else s.copy(models = emptyList(), selectedModel = "")
        // A sign-in without plan permission keeps explaining itself until permission is given, also after a relaunch.
        val notice = when {
            account == AccountState.planPermissionMissing -> s.notice ?: ConnectionNotice.permission
            s.notice == ConnectionNotice.permission -> null
            else -> s.notice
        }
        cleared.copy(account = account, registrationID = snapshot?.registrationID, notice = notice,
            planScopeGranted = snapshot?.planPermissionGranted ?: false,
            notEligibleNoticeSeen = snapshot != null && prefs.getString(NOT_ELIGIBLE_SEEN, null) == snapshot.registrationID)
    }

    /** Runs [block] under the lock only while [revision] is current; returns whether it ran. */
    private inline fun ifCurrent(revision: Int, block: () -> Unit): Boolean = synchronized(lock) {
        if (generation != revision) return false
        block()
        true
    }

    private companion object {
        const val CONSENT = "openAISharingConsent"
        const val WELCOME = "chatGPTPlanWelcomeSeen"
        const val PAUSED = "pausedRegistrationID"
        const val SELECTED = "selectedRegistrationID"
        const val PROVIDER = "aiProvider"
        const val NOT_ELIGIBLE = "notEligibleRegistrationID"
        const val NOT_ELIGIBLE_SEEN = "notEligibleNoticeSeenRegistrationID"
        const val RECHECK_MS = 900_000L
    }
}
