package com.yakov103.mivu.coach

import android.content.Context
import com.yakov103.mivu.diary.finishCoachTurn
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.diary.CoachReply
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.analysis.OnDeviceInference
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DayReview
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.goal
import com.yakov103.mivu.diary.MealPhoto
import com.yakov103.mivu.diary.PhotoRole
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.progressRange
import com.yakov103.mivu.diary.swift
import com.yakov103.mivu.diary.applyCoachWrites
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.failCoachTurn
import com.yakov103.mivu.diary.startDay
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Synthetic diaries and scripted inference only; ports the iOS CoachEngine.run rules. */
class CoachEngineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "UTC", "")
    private lateinit var db: DiaryDatabase
    private val at = Instant.parse("2026-10-24T12:00:00Z")
    private val today = "2026-10-24"

    @Before fun open() {
        File(context.filesDir, "profiles").deleteRecursively()
        db = DiaryDatabase.create(context, profile)
        db.startDay(at, db.head().revision)
    }

    @After fun close() {
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    /** Scripted rounds; each input item must serialize as the transport would send it. */
    private class Script(vararg rounds: () -> CoachInferenceResult) {
        val rounds = rounds.toMutableList()
        val inputs = mutableListOf<List<CoachInferenceInput>>()
        var tools = ""
        suspend fun infer(input: List<CoachInferenceInput>, tools: JsonObject): CoachInferenceResult {
            input.forEach { it.json() }
            assertEquals("namespace", tools["type"].toString().trim('"'))
            inputs += input
            this.tools = tools.toString()
            // As on iOS, a script that runs out fails like a model that never finishes.
            return (rounds.removeFirstOrNull() ?: throw CoachError.LimitExceeded)()
        }
    }

    private fun call(name: String, arguments: String, id: String = name) = CoachToolCall("fc_$id", "call_$id", name, "mivu", arguments)
    private fun result(vararg calls: CoachToolCall, text: String = ""): () -> CoachInferenceResult = {
        CoachInferenceResult("fixture-model", text, calls.toList(), calls.map { c ->
            buildJsonObject { put("type", "function_call"); put("id", c.id); put("call_id", c.callID); put("name", c.name)
                put("namespace", "mivu"); put("arguments", c.arguments); put("status", "completed") }.toString()
        })
    }
    private fun resultBy(model: String, text: String): () -> CoachInferenceResult = { CoachInferenceResult(model, text, emptyList(), emptyList()) }
    private fun failing(error: Throwable): () -> CoachInferenceResult = { throw error }
    private val logFood = """{"target_local_date":"$today","items":[{"name":"Synthetic sandwich","quantity":1,"unit":"piece","kcal":300,"carbs":null,"protein":null,"fat":null}]}"""

    private fun turn(text: String = "I had a synthetic sandwich", photos: List<MealPhoto> = emptyList()): CoachTurn {
        val h = db.head()
        return db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, photos,
            CoachCaptureContext(at, "UTC", h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }
    private fun stored(id: UUID) = db.read { it.coachTurnWithoutPhotos(id) }!!
    private fun run(script: Script, id: UUID) = runBlocking { CoachEngine(db, context.resources, script::infer).run(id) }
    private fun failure(script: Script, id: UUID): Throwable = try { run(script, id); fail("expected failure"); throw AssertionError() } catch (e: Throwable) { e }

    @Test fun lostStateWriteKeepsTheSharedErrorClean() {
        // Shared error objects outlive the turn: a failed state write must not attach to them, even when it is the same object.
        val error = ResponsesClient.Failure.UsageUnavailable
        var armed = false
        var lost: Exception = error
        db.beforeCommit = { if (armed) throw lost }
        try {
            repeat(2) {
                armed = false
                if (it == 1) lost = android.database.SQLException("synthetic lost write")
                val t = turn("Synthetic soup $it")
                assertSame(error, failure(Script({ armed = true; throw error }), t.id))
                assertEquals("the state write is lost", CoachTurnState.analyzing, stored(t.id).state)
            }
        } finally {
            db.beforeCommit = null
        }
        assertEquals(0, error.suppressed.size)
    }

    @Test fun textOnlyMealLogsAndCompletes() {
        val t = turn()
        val script = Script(result(call("log_food", logFood)), result(text = " Logged — **300** kcal so far today. "))
        val done = run(script, t.id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals("Logged — **300** kcal so far today.", done.assistantText)
        assertEquals(1, done.receipts.size)
        val meal = db.snapshot().meals.single()
        assertEquals(listOf("fixture-model"), meal.items.map { it.estimatedBy })
        val first = script.inputs[0]
        assertEquals(CoachInferenceInput.Message(CoachInferenceInput.Role.developer, CoachEngine.STABLE_RULES + DayReview.INSTRUCTION + CoachPicks.INSTRUCTION), first[0])
        assertTrue((first[1] as CoachInferenceInput.Message).text.startsWith("The app language is English. The captured local clock is "))
        assertEquals(CoachInferenceInput.Message(CoachInferenceInput.Role.user, t.text), first.last())
        // The next round replays the call and answers it with the receipt.
        val second = script.inputs[1]
        assertEquals(first.size + 2, second.size)
        assertTrue(second[first.size] is CoachInferenceInput.PriorOutput)
        assertEquals(CoachInferenceInput.FunctionOutput("call_log_food", done.receipts[0].resultJSON), second.last())
    }

    /** Pip's note rides in the tail message, and its app-computed numbers may be repeated in the reply. */
    @Test fun pipsNoteReachesCoachAsVerifiedContext() {
        val note = "Protein came in short on 9 of your last 12 logged days."
        val t = turn("What did you notice?")
        val script = Script(result(text = "Protein was short on 9 of your last 12 logged days."))
        val done = runBlocking { CoachEngine(db, context.resources, script::infer, pipNotice = { note }).run(t.id) }
        assertEquals("Protein was short on 9 of your last 12 logged days.", done.assistantText)
        val messages = script.inputs[0].filterIsInstance<CoachInferenceInput.Message>()
        assertEquals("The leading rules stay cacheable", CoachEngine.STABLE_RULES + DayReview.INSTRUCTION + CoachPicks.INSTRUCTION, messages[0].text)
        assertTrue(messages[1].text.contains("Pip's note for the person today: \"$note\" The app computed it from their diary; they may not have seen it. Context: "))
        // Without one the message is exactly what it was.
        val plain = Script(result(text = "Nothing yet."))
        run(plain, turn("And now?").id)
        assertTrue(plain.inputs[0].filterIsInstance<CoachInferenceInput.Message>().none { "Pip's note" in it.text })
    }

    @Test fun replayModeSendsNoPhotosAndNoDuplicateWrites() {
        val jpeg = byteArrayOf(-1, -40, -1, -32, 1, 2, 3)
        val t = turn(photos = listOf(MealPhoto(UUID.randomUUID(), jpeg, at, PhotoRole.unspecified)))
        val write = (CoachTools.parse(call("log_food", logFood), emptyList(), emptyList()).estimatedBy("fixture-model") as CoachCommand.Write).write
        val prior = db.applyCoachWrites(t.id, listOf(write), at = at)
        val script = Script(result(call("log_food", logFood)), result(text = "Logged **300** kcal."))
        val done = run(script, t.id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(prior, done.receipts)
        assertEquals(1, db.snapshot().meals.size)
        assertTrue(script.inputs.flatten().none { it is CoachInferenceInput.Message && it.images.isNotEmpty() })
        // A new write is refused on replay; the committed food still completes the turn, marked incomplete.
        val other = turn("Synthetic second")
        db.applyCoachWrites(other.id, listOf(write), at = at)
        val weight = """{"local_date":"$today","value":70,"unit":"kg"}"""
        val refused = run(Script(result(call("log_weight", weight))), other.id)
        assertEquals(true, refused.incomplete)
        assertEquals(2, db.snapshot().meals.size)
        assertTrue(db.snapshot().weights.isEmpty())
    }

    @Test fun ungroundedSaveClaimRejected() {
        val t = turn()
        assertEquals(CoachError.UngroundedConfirmation, failure(Script(result(text = "I've logged your sandwich.")), t.id))
        assertEquals(CoachTurnState.needsClarification, stored(t.id).state)
        assertTrue(db.snapshot().meals.isEmpty())
    }

    @Test fun clarificationMustBeOnlyCall() {
        val t = turn()
        val ask = call("ask_clarification", """{"kind":"portion"}""")
        // The model is told the batch was rejected; this script then runs out.
        val rejected = Script(result(ask, call("log_food", logFood)))
        assertEquals(CoachError.LimitExceeded, failure(rejected, t.id))
        assertTrue((rejected.inputs[1].last() as CoachInferenceInput.FunctionOutput).output.startsWith("""{"saved":false,"error":""""))
        assertEquals(CoachTurnState.needsRetry, stored(t.id).state)
        assertTrue(db.snapshot().meals.isEmpty())
        val done = run(Script(result(ask)), t.id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals("How much did you eat? Give grams, a serving size, or a container size.", done.assistantText)
        assertEquals(CoachClarification.portion, done.question?.kind)
    }

    @Test fun partialSuccessMarksIncomplete() {
        val t = turn()
        val done = run(Script(result(call("log_food", logFood)), failing(ResponsesClient.Failure.Http(500))), t.id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(true, done.incomplete)
        assertEquals("Saved — about **300** kcal.", done.assistantText)
    }

    @Test fun unauthorizedWaitsForConnection() {
        val t = turn()
        assertEquals(ResponsesClient.Failure.Unauthorized, failure(Script(failing(ResponsesClient.Failure.Unauthorized)), t.id))
        assertEquals(CoachTurnState.waitingForConnection, stored(t.id).state)
    }

    @Test fun notEligibleTurnWaitsForConnection() {
        val t = turn()
        assertEquals(ResponsesClient.Failure.NotEligible, failure(Script(failing(ResponsesClient.Failure.NotEligible)), t.id))
        assertEquals(CoachTurnState.waitingForConnection, stored(t.id).state)
        assertEquals("ResponsesClient.Failure.NotEligible", stored(t.id).failureReason)
    }

    @Test fun usageUnavailableNeedsRetry() {
        val t = turn()
        assertEquals(ResponsesClient.Failure.UsageUnavailable, failure(Script(failing(ResponsesClient.Failure.UsageUnavailable)), t.id))
        assertEquals(CoachTurnState.needsRetry, stored(t.id).state)
    }

    @Test fun transientWaitsForNetwork() {
        val t = turn()
        assertTrue(failure(Script(failing(SocketTimeoutException())), t.id) is SocketTimeoutException)
        assertEquals(CoachTurnState.waitingForNetwork, stored(t.id).state)
        // The service answered, so the phone is online: waiting for the network would never end.
        failure(Script(failing(ResponsesClient.Failure.Http(503))), t.id)
        assertEquals(CoachTurnState.needsRetry, stored(t.id).state)
    }

    @Test fun droppedConnectionIsTransient() {
        // iOS URLError.networkConnectionLost; a refused certificate is not retried.
        listOf(java.io.EOFException(), javax.net.ssl.SSLException("synthetic"), java.net.ProtocolException()).forEach {
            assertTrue(CoachEngine.isTransient(it))
        }
        assertEquals(false, CoachEngine.isTransient(javax.net.ssl.SSLHandshakeException("synthetic")))
        assertEquals(false, CoachEngine.isTransient(javax.net.ssl.SSLPeerUnverifiedException("synthetic")))
        assertEquals(false, CoachEngine.isTransient(javax.net.ssl.SSLKeyException("synthetic")))
    }

    @Test fun roundLimitStops() {
        val t = turn()
        val script = Script(*Array(8) { result(call("get_context", "{}", "context$it")) })
        assertEquals(CoachError.LimitExceeded, failure(script, t.id))
        assertEquals(8, script.inputs.size)
        assertEquals(CoachTurnState.needsRetry, stored(t.id).state)
    }

    @Test fun photoTurnReportsPreparingThenThinking() {
        val t = turn(photos = listOf(MealPhoto(UUID.randomUUID(), byteArrayOf(-1, -40, -1, -32, 1, 2, 3), at, PhotoRole.unspecified)))
        val script = Script(result(call("log_food", logFood)), result(text = "Logged **300** kcal."))
        val phases = mutableListOf<CoachActivity>()
        runBlocking { CoachEngine(db, context.resources, script::infer, onActivity = { phases += it }).run(t.id) }
        assertEquals(listOf(CoachActivity.preparingPhotos, CoachActivity.thinking, CoachActivity.saving, CoachActivity.thinking), phases)
    }

    @Test fun rejectedCallIsReturnedToModelToCorrect() {
        val t = turn()
        val fabricated = """{"meal_id":"${UUID.randomUUID()}","item_id":"${UUID.randomUUID()}","expected_revision":1,"quantity":0.5}"""
        val toast = logFood.replace("Synthetic sandwich", "Synthetic toast")
        var receiptsAfterFirst = -1
        val script = Script(result(call("correct_item", fabricated), call("log_food", logFood)),
            { receiptsAfterFirst = stored(t.id).receipts.size; result(call("log_food", toast, "fixed"))() }, result(text = "Logged."))
        val done = run(script, t.id)
        assertEquals(0, receiptsAfterFirst)
        val feedback = script.inputs[1].filterIsInstance<CoachInferenceInput.FunctionOutput>()
        assertEquals(listOf("call_correct_item", "call_log_food"), feedback.map { it.callID })
        feedback.forEach { assertTrue(it.output, it.output.startsWith("""{"saved":false,"error":"""")) }
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(1, done.receipts.size)
        assertEquals(listOf("Synthetic toast"), db.snapshot().meals.single().items.map { it.name })
    }

    /** An unknown tool is refused; nothing in its batch saves. */
    @Test fun unknownToolIsReturnedForCorrection() {
        val t = turn()
        val script = Script(result(call("synthetic_tool", "{}"), call("log_food", logFood)),
            { assertEquals(0, stored(t.id).receipts.size); result(call("log_food", logFood, "fixed"))() }, result(text = "Logged."))
        val done = run(script, t.id)
        assertEquals(listOf("""{"saved":false,"error":"CoachError.InvalidTool"""", """{"saved":false,"error":"CoachError.InvalidTool""""),
            script.inputs[1].filterIsInstance<CoachInferenceInput.FunctionOutput>().map { it.output.substringBefore(",\"detail") })
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(1, db.snapshot().meals.size)
    }

    @Test fun missingRecordReadIsOneCallsAnswer() {
        val t = turn("Synthetic question")
        val script = Script(result(call("get_meal", """{"meal_id":"${UUID.randomUUID()}"}""")), result(text = "Nutrition remains uncertain."))
        assertEquals(CoachTurnState.completed, run(script, t.id).state)
        assertEquals("""{"available":false,"error":"DiaryError.NotFound"}""",
            script.inputs[1].filterIsInstance<CoachInferenceInput.FunctionOutput>().single().output)
    }

    /** Two writes valid alone go stale together on one meal: the batch rolls back and the model hears why. */
    @Test fun writesStaleTogetherAreReturnedForCorrection() {
        run(Script(result(call("log_food", logFood)), result(text = "Logged.")), turn().id)
        fun meal() = db.snapshot().meals.single()
        fun read() = result(call("get_meal", """{"meal_id":"${meal().id}"}"""))
        fun scale(quantity: Int) = call("correct_item",
            """{"meal_id":"${meal().id}","item_id":"${meal().items.single().id}","expected_revision":${meal().revision},"quantity":$quantity}""")
        val doubled = run(Script(read(), result(scale(2)), result(text = "Nutrition remains uncertain.")), turn("Synthetic edit").id)
        val before = meal()
        val undo = """{"operation_key":"${doubled.receipts.single().operationKey}"}"""
        val script = Script(read(), result(scale(3), call("undo_change", undo)), result(text = "Nutrition remains uncertain."))
        val done = run(script, turn("Synthetic edits").id)
        val outputs = script.inputs[2].filterIsInstance<CoachInferenceInput.FunctionOutput>().drop(1)
        assertEquals(2, outputs.size)
        outputs.forEach { assertTrue(it.output, "\"error\":\"DiaryError.StaleRevision\"" in it.output) }
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(before, meal())
    }

    @Test fun modelOutputFailureRetriesOnceWithoutShowingIt() {
        val t = turn()
        val states = mutableListOf<CoachTurnState>()
        val script = Script(failing(ResponsesClient.Failure.Malformed("x")), result(text = "Nutrition remains uncertain."))
        val done = runBlocking { CoachEngine(db, context.resources, { input, tools -> states += stored(t.id).state; script.infer(input, tools) }).run(t.id) }
        assertEquals(listOf(CoachTurnState.analyzing, CoachTurnState.analyzing), states)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(null, done.failureReason)
    }

    @Test fun onlyModelOutputFailuresRetryAndOnlyOnce() {
        val malformed = turn()
        val twice = Script(failing(ResponsesClient.Failure.Malformed("x")), failing(ResponsesClient.Failure.Malformed("y")))
        assertTrue(failure(twice, malformed.id) is ResponsesClient.Failure.Malformed)
        assertEquals(2, twice.inputs.size)
        assertEquals(CoachTurnState.needsRetry, stored(malformed.id).state)
        assertEquals("ResponsesClient.Failure.Malformed", stored(malformed.id).failureReason)
        val looping = turn("Synthetic loop")
        val reads = Script(*Array(9) { result(call("get_context", "{}", "context$it")) })
        assertEquals(CoachError.LimitExceeded, failure(reads, looping.id))
        assertEquals(8, reads.inputs.size)
        val unauthorized = turn("Synthetic auth")
        val once = Script(failing(ResponsesClient.Failure.Unauthorized), result(text = "unused"))
        assertEquals(ResponsesClient.Failure.Unauthorized, failure(once, unauthorized.id))
        assertEquals(1, once.inputs.size)
        assertEquals(CoachTurnState.waitingForConnection, stored(unauthorized.id).state)
    }

    @Test fun retryAfterASavedWriteKeepsOneReceipt() {
        val t = turn()
        val script = Script(result(call("log_food", logFood)), failing(ResponsesClient.Failure.Malformed("x")),
            result(call("log_food", logFood)), result(text = "Logged **300** kcal."))
        val done = run(script, t.id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(1, done.receipts.size)
        assertEquals(1, db.snapshot().meals.size)
        assertEquals(4, script.inputs.size)
    }

    @Test fun failedTurnKeepsOnlyItsFailureCode() {
        val t = turn()
        failure(Script(failing(ResponsesClient.Failure.Http(503))), t.id)
        assertEquals("ResponsesClient.Failure.Http(503)", stored(t.id).failureReason)
        run(Script(result(text = "Nutrition remains uncertain.")), t.id)
        assertEquals(null, stored(t.id).failureReason)
    }

    @Test fun failureReasonIsCappedOnWholeCodePoints() {
        val t = turn()
        db.transaction(null) { it.failCoachTurn(t.id, CoachTurnState.needsRetry, failureReason = "a" + "😀".repeat(100)) }
        val stored = stored(t.id).failureReason!!
        assertEquals("a" + "😀".repeat(49), stored) // 197 bytes; one more emoji would be 201
    }

    @Test fun markerNeverReachesStoredTextAndEnglishClaimsStillNeedAReceipt() {
        val done = run(Script(result(call("log_food", logFood)), result(text = "Logged **300** kcal.\n<saved/>")), turn().id)
        assertEquals("Logged **300** kcal.", done.assistantText)
        assertEquals(CoachError.UngroundedConfirmation, failure(Script(result(text = "I've saved your lunch.")), turn("Synthetic lunch").id))
        assertEquals(CoachError.UngroundedConfirmation, failure(Script(result(text = "Hecho.\n<saved/>")), turn("Synthetic dinner").id))
        val weight = """{"local_date":"$today","value":70,"unit":"kg","weight_id":null,"expected_revision":null,"measured_at":null}"""
        val marked = run(Script(result(call("log_weight", weight)), result(text = "Logged 70 kg, nice and steady.\n<saved/>")), turn("Synthetic weigh-in").id)
        assertEquals("Logged 70 kg, nice and steady.", marked.assistantText)
    }

    @Test fun planFoodQuestionKeepsGeneralFacts() {
        val prose = "Plain Greek yogurt has about 10 g protein per 100 g. A pot of around 170 g makes an easy snack."
        val done = run(Script(result(text = prose)), turn("How much protein is in Greek yogurt?").id)
        assertEquals(prose, done.assistantText)
        assertTrue(done.receipts.isEmpty())
    }

    @Test fun planQuestionRephrasesOnceAfterAnInventedDiaryNumber() {
        val prose = "Grilled fish with salad is a light pick, about 400 kcal."
        val script = Script(result(text = "You have about 600 kcal left, so try fish."), result(text = prose))
        assertEquals(prose, run(script, turn("What should I eat tonight?").id).assistantText)
        assertEquals(2, script.inputs.size)
        assertTrue((script.inputs[1].last() as CoachInferenceInput.Message).text.startsWith("That reply was not shown because a number in it could not be verified."))
        // A second invented number falls back to the fact line.
        val twice = Script(result(text = "9999 remaining"), result(text = "Still 9999 remaining"))
        assertTrue(run(twice, turn("What is my remaining budget?").id).assistantText!!.contains("9999").not())
        assertEquals(2, twice.inputs.size)
    }

    @Test fun unclearEatingQuestionAnswersAndLeavesTheFoodInReview() {
        val food = """{"target_local_date":"$today","review_first":true,"items":[{"name":"Synthetic pizza","quantity":1,"unit":"slice","kcal":285,"carbs":36,"protein":12,"fat":10}]}"""
        val prose = "Sure, a slice is typically about 280 kcal, fine as a treat."
        val done = run(Script(result(call("log_food", food)), result(text = prose)), turn("About to have a slice of pizza, is that ok?").id)
        assertEquals(prose + "\nYour estimate is ready for review.", done.assistantText)
        assertEquals(SubmissionState.awaitingReview, coachCommittedReceipt(done.receipts.single()).submissionState)
    }

    @Test fun onDeviceFoodQuestionStaysStrict() {
        val script = Script(resultBy(OnDeviceInference.MODEL, "Greek yogurt has about 10 g protein per 100 g."))
        val done = run(script, turn("How much protein is in Greek yogurt?").id)
        assertTrue(done.assistantText!!.contains("Greek yogurt").not())
        assertEquals(1, script.inputs.size)
    }

    @Test fun clearFoodsAreSavedBeforeTheUnclearOneIsAskedAbout() {
        val ask = """{"kind":"food","candidates":null,"about":"hummos","options":["Hummus","Hamas dip"]}"""
        val script = Script(result(call("log_food", logFood)), result(call("ask_clarification", ask, "q")))
        val done = run(script, turn("a sandwich and some hummos").id)
        assertEquals(CoachTurnState.completed, done.state)
        assertEquals(1, done.receipts.size)
        assertTrue(done.assistantText!!.endsWith("\nWhat is \u201chummos\u201d?"))
        assertEquals(CoachClarification.food, done.question?.kind)
        assertEquals(listOf("Hummus", "Hamas dip"), done.question?.options)
        // A question with no options stores none, and a portion question about a record still asks how much.
        val plain = run(Script(result(call("ask_clarification", """{"kind":"food"}"""))), turn("Synthetic mystery").id)
        assertEquals("What food did you eat?", plain.assistantText)
        assertEquals(null, plain.question?.options)
        val meal = done.receipts.single().mealID!!
        val item = db.snapshot().meals.single().items.single().id
        val portion = run(Script(result(call("ask_clarification", """{"kind":"portion","candidates":[{"meal_id":"${meal.swift}","item_id":"${item.swift}"}]}"""))), turn("This was full").id)
        assertEquals("How much did you eat? Give grams, a serving size, or a container size.", portion.assistantText)
        assertEquals(false, portion.question?.picksRecord)
    }

    @Test fun modelAskedForInChatIsQueuedAndReported() {
        val asked = mutableListOf<String>()
        val reply = """{"changed":true,"model":"GPT-6.2 Astra","applies":"next message"}"""
        val script = Script(result(call("set_model", """{"model":"Astra"}""")), result(text = "Done. I'll use GPT-6.2 Astra from your next message."))
        val done = runBlocking { CoachEngine(db, context.resources, script::infer, chooseModel = { asked += it; reply }).run(turn("Use Astra from now on").id) }
        assertEquals(listOf("Astra"), asked)
        assertEquals("Done. I'll use GPT-6.2 Astra from your next message.", done.assistantText)
        assertEquals(reply, (script.inputs[1].last() as CoachInferenceInput.FunctionOutput).output)
        assertEquals(null, db.read { it.coachTurnWithoutPhotos(done.id) }!!.question)
        // Without a chooser the tool answers that it is unavailable.
        val bare = Script(result(call("set_model", """{"model":"Astra"}""")), result(text = "I can't switch models here."))
        run(bare, turn("Use Astra").id)
        assertEquals("""{"changed":false,"reason":"unavailable"}""", (bare.inputs[1].last() as CoachInferenceInput.FunctionOutput).output)
    }

    @Test fun tellingPipSwitchesTheChipThenFoodsCarryChecks() {
        fun rules(script: Script) = script.inputs[0].filterIsInstance<CoachInferenceInput.Message>().filter { it.text.startsWith("Food checks:") }
        val said = turn("I have celiac")
        val switching = Script({ result(call("update_preferences", """{"expected_diary_revision":${db.head().revision},"diet_on":["Celiac"]}"""))() }, result(text = "Done."))
        run(switching, said.id)
        assertEquals(listOf("Celiac"), db.head().profile.dietTags)
        assertTrue("no food check rules before the chip is on", rules(switching).isEmpty() && "\"checks\"" !in switching.tools)

        val logging = Script(result(call("log_food", """{"target_local_date":"$today","items":[""" +
            """{"name":"Synthetic toast","quantity":2,"unit":"slice","kcal":160,"carbs":30,"protein":6,"fat":2,"checks":[{"about":"gluten","level":"contains","reason":"Toast is usually wheat bread."}]},""" +
            """{"name":"Synthetic soy sauce","quantity":10,"unit":"ml","kcal":5,"carbs":1,"protein":1,"fat":0,"checks":[{"about":"gluten","level":"may","reason":"Often brewed with wheat."}]}]}""")), result(text = "Logged."))
        val done = run(logging, turn("Synthetic toast with soy sauce").id)
        assertTrue("for celiac disease, strict" in rules(logging).single().text && "\"checks\"" in logging.tools)
        val levels = listOf(FoodCheck.Level.contains, FoodCheck.Level.may)
        val snapshot = db.snapshot()
        assertEquals(levels, snapshot.meals.single().items.map { it.checks!!.single().level })
        assertEquals(levels, coachCommittedReceipt(done.receipts.single()).items.map { it.checks!!.single().level })
        val archive = ByteArrayOutputStream().also { DiaryArchive.encode(snapshot, it) }.toByteArray()
        assertEquals("checks and chips survive a backup", snapshot, DiaryArchive.decode(archive.inputStream(), profile.id))
        assertEquals(listOf("Synthetic toast", "Synthetic soy sauce"), db.progressRange(today, 7).exposures!!.map { it.name })
    }

    @Test fun aPortionsPlanKeepsGramTargetsCarriesForwardAndReturns() {
        val later = LocalDate.parse(today).plusDays(5).toString()
        fun goals(date: String, revision: Int?, rest: String): GoalRecord {
            run(Script(result(call("set_goals", """{"effective_local_date":"$date","expected_revision":$revision,$rest}""")), result(text = "Done.")), turn("Set my goals").id)
            return db.goal(date, exact = true)!!
        }
        val targets = """"targets":[{"nutrient":"kcal","value":1800},{"nutrient":"carbs","value":90},{"nutrient":"protein","value":65},{"nutrient":"fat","value":15}]"""
        assertNull(goals(today, null, targets).plan)
        val first = goals(today, 1, """"targets":[],"plan":{"kind":"portions"}""")
        assertEquals("suggested from the calorie goal", TrackingPlan("portions", PortionValues(10.0, 5.0, 6.0)), first.plan)
        assertEquals("the plan never rewrites gram targets", NutritionValues(1800.0, 90.0, 65.0, 15.0), first.targets)
        assertEquals("a calorie-only edit keeps the plan in effect", first.plan, goals(later, null, """"targets":[{"nutrient":"kcal","value":2000}]""").plan)
        assertEquals("switching off keeps the budget", first.plan!!.copy(kind = "calories"), goals(later, 1, """"targets":[],"plan":{"kind":"calories"}""").plan)
        val again = goals(later, 2, """"targets":[],"plan":{"kind":"portions","budget":[{"group":"carb","value":4}],"sizes":[{"group":"protein","value":7}]}""")
        assertEquals(TrackingPlan("portions", PortionValues(4.0, 5.0, 6.0), PortionValues(15.0, 7.0, 5.0)), again.plan)
    }

    @Test fun loggingUnderAPortionsPlanReturnsWhatIsLeft() {
        fun rules(script: Script) = script.inputs[0].filterIsInstance<CoachInferenceInput.Message>().filter { it.text.startsWith("Portions:") }
        val switching = Script(result(call("set_goals", """{"effective_local_date":"$today","targets":[],"plan":{"kind":"portions","budget":[{"group":"carb","value":6},{"group":"protein","value":5}]}}""")), result(text = "Done."))
        run(switching, turn("Here is the plan from my dietitian", listOf(MealPhoto(UUID.randomUUID(), byteArrayOf(-1, -40, -1, -32), Instant.now(), PhotoRole.unspecified))).id)
        assertTrue("no portion rules before the plan is on", rules(switching).isEmpty() && "\"groups\"" !in switching.tools)
        assertTrue("a photo of a plan is not a meal", db.snapshot().meals.isEmpty())

        val logging = Script(result(call("log_food", """{"target_local_date":"$today","items":[""" +
            """{"name":"Synthetic eggs","quantity":2,"unit":"piece","kcal":143,"carbs":1,"protein":13,"fat":10,"groups":["protein"]},""" +
            """{"name":"Synthetic toast","quantity":1,"unit":"slice","kcal":80,"carbs":15,"protein":3,"fat":1,"groups":["carb"]}]}""")), result(text = "Logged."))
        val done = run(logging, turn("Two eggs and toast").id)
        assertTrue(rules(logging).size == 1 && "\"groups\"" in logging.tools)
        assertEquals(CoachPortions(PortionValues(1.0, 1.0, 0.0), PortionValues(1.0, 1.0, 0.0), PortionValues(5.0, 4.0)),
            SwiftJson.decodeFromString(CoachContext.Meal.serializer(), done.receipts.single().resultJSON).portions)
        assertEquals(listOf(listOf("protein"), listOf("carb")), coachCommittedReceipt(done.receipts.single()).items.map { it.groups })

        val asking = Script(result(text = "You have 4 protein left."))
        run(asking, turn("What is left?").id)
        assertTrue("the context carries what is left today", "\"dayLeft\":{\"carb\":5" in asking.inputs[0].filterIsInstance<CoachInferenceInput.Message>().joinToString { it.text })
    }

    private val salmon = """{"name":"Grilled salmon","reason":"High in protein and light.","kcal":520,"carbs":20,"protein":38,"fat":30}"""
    private val salad = """{"name":"Caesar salad","reason":"Lighter, leaves room for dinner.","kcal":350,"carbs":14,"protein":12,"fat":27}"""

    /** iOS picksAreStoredEchoedAndGroundTheReply, aLaterTurnReadsThePicksFromHistoryAndFromAReply, completedTurnKeepsItsPicksAndARetryClearsThem. */
    @Test fun picksAreStoredGroundTheReplyAndReachLaterTurns() {
        val asked = turn("What should I order?")
        // 520 appears nowhere but in the echoed options, so the reply shows only if the echo grounds it.
        val script = Script(result(call("suggest_options", """{"options":[$salmon,$salad]}""")), result(text = "Go for the salmon at 520 kcal."))
        val done = run(script, asked.id)
        assertTrue("\"suggest_options\"" in script.tools)
        assertEquals("Go for the salmon at 520 kcal.", done.assistantText)
        assertEquals(listOf("Grilled salmon", "Caesar salad"), done.picks!!.map { it.name })
        assertTrue("nothing was eaten", done.receipts.isEmpty() && db.snapshot().meals.isEmpty())
        assertTrue("\"logged\":false" in script.inputs[1].last().json().toString().replace("\\", ""))

        val line = "[picks Grilled salmon | kcal 520 carbs 20 protein 38 fat 30; Caesar salad | kcal 350 carbs 14 protein 12 fat 27]"
        val h = db.head()
        val tapped = db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "I had Grilled salmon", emptyList(),
            CoachCaptureContext(at, "UTC", h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID),
            reply = CoachReply(CoachReply.Target.Message(asked.id, fromPip = true), "Go for the salmon.")), h.revision)
        val context = db.coachInferenceContext(tapped.id)
        assertEquals(line, context.recentTurns.last().receipts)
        assertEquals(line, context.replyTo?.turn?.receipts)

        val snapshot = db.snapshot()
        val archive = ByteArrayOutputStream().also { DiaryArchive.encode(snapshot, it) }.toByteArray()
        assertEquals("the cards survive a backup", snapshot, DiaryArchive.decode(archive.inputStream(), profile.id))
        db.transaction(null) { it.finishCoachTurn(asked.id, "Completed again") }
        assertEquals("completing again keeps the cards", 2, stored(asked.id).picks?.size)
        db.transaction(null) { it.failCoachTurn(asked.id, CoachTurnState.needsRetry) }
        assertNull("a retry starts clean", stored(asked.id).picks)
    }

    @Test fun anUnmarkedOptionIsAskedForAgainWhenGlutenIsWatched() {
        db.head().profile.let { db.updateProfile(it.withDietTags(listOf("Celiac")), it) }
        fun marked(option: String) = option.dropLast(1) + ""","checks":[{"about":"gluten","level":"may","reason":"The kitchen is unknown."}]}"""
        val script = Script(result(call("suggest_options", """{"options":[$salmon,${marked(salad)}]}""")),
            result(call("suggest_options", """{"options":[${marked(salmon)},${marked(salad)}]}""", id = "again")), result(text = "Go for the salmon."))
        val done = run(script, turn("What should I order?").id)
        assertEquals(3, script.inputs.size)
        assertTrue(done.picks!!.all { it.checks!!.single().level == FoodCheck.Level.may })
    }
}
