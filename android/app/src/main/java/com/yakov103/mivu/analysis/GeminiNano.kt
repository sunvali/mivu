package com.yakov103.mivu.analysis

import android.graphics.BitmapFactory
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.GenAiException.ErrorCode
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.content
import com.google.mlkit.genai.prompt.generateContentRequest
import com.yakov103.mivu.connection.NanoStatus
import com.yakov103.mivu.diary.FoodItem
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Why an on-device request failed, in the terms the Coach worker retries or reports. */
sealed class OnDeviceFailure : Exception() {
    data object Busy : OnDeviceFailure()
    /** Inference runs only while Mivu is the top foreground app. */
    data object Paused : OnDeviceFailure()
    data object BatteryQuota : OnDeviceFailure()
    data object ImagesUnsupported : OnDeviceFailure()
    data object Unavailable : OnDeviceFailure()
}

/**
 * Gemini Nano through the ML Kit GenAI Prompt API: plain JSON text checked by [OnDeviceInference]'s strict parsers
 * (structured output is Alpha). Prompts port iOS `generateOnDevice` and `pickOnDevice` with their `@Guide` text.
 */
class GeminiNano : OnDeviceModel {
    private val client by lazy { Generation.getClient() }

    /** The model's status, or null when the check failed: only a returned UNAVAILABLE says the model is gone. */
    suspend fun status(): NanoStatus? = status { client.checkStatus() }

    /** Download progress 0..1; a failed download ends the flow with its error. */
    fun download(): Flow<Float> = flow {
        var total = 0L
        client.download().collect { status ->
            when (status) {
                is DownloadStatus.DownloadStarted -> { total = status.bytesToDownload; emit(0f) }
                is DownloadStatus.DownloadProgress -> if (total > 0) emit((status.totalBytesDownloaded.toFloat() / total).coerceIn(0f, 1f))
                is DownloadStatus.DownloadCompleted -> emit(1f)
                is DownloadStatus.DownloadFailed -> throw status.e
                else -> {}
            }
        }
    }

    override suspend fun turn(text: String, images: List<ByteArray>): LocalTurn =
        OnDeviceInference.parseTurn(generate(TURN + text, images))

    override suspend fun pick(phrase: String, options: List<NutritionTable.Food>): Int {
        val list = options.withIndex().joinToString("\n") { "${it.index + 1}. ${it.value.description}" }
        return OnDeviceInference.parsePick(generate("$PICK\nFood: $phrase\nOptions:\n$list", emptyList()))
    }

    override suspend fun fix(item: FoodItem, message: String): LocalFix =
        OnDeviceInference.parseFix(generate("$FIX\nSaved food: ${item.name}, counted in ${item.unit}\nMessage: $message", emptyList()))

    private suspend fun generate(prompt: String, images: List<ByteArray>): String {
        val request = generateContentRequest(content {
            for (image in images) image(BitmapFactory.decodeByteArray(image, 0, image.size) ?: throw OnDeviceFailure.ImagesUnsupported)
            text(prompt)
        }) { temperature = 0f; topK = 1; maxOutputTokens = MAX_OUTPUT_TOKENS }
        val response = try {
            client.generateContent(request)
        } catch (e: GenAiException) {
            throw failure(e.errorCode, images.isNotEmpty())
        }
        return response.candidates.firstOrNull().let { reply(it?.text, it?.finishReason) }
    }

    companion object {
        // About 90 tokens per food object: eight foods with room for whitespace and a fence; the API allows 4K.
        private const val MAX_OUTPUT_TOKENS = 1536

        /** A candidate's text; one cut off at the token limit is never parsed as a shorter answer. */
        fun reply(text: String?, finishReason: Int?): String = when {
            finishReason == Candidate.FinishReason.MAX_TOKENS -> throw ResponsesClient.Failure.Malformed("truncated")
            else -> text ?: throw ResponsesClient.Failure.Malformed("no candidate")
        }

        /** Maps an ML Kit [ErrorCode]; image codes count only on a request that carried photos. */
        fun failure(code: Int, images: Boolean = false): Exception = when (code) {
            ErrorCode.BUSY -> OnDeviceFailure.Busy
            ErrorCode.BACKGROUND_USE_BLOCKED -> OnDeviceFailure.Paused
            ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> OnDeviceFailure.BatteryQuota
            ErrorCode.INVALID_INPUT_IMAGE, ErrorCode.NOT_SUPPORTED ->
                if (images) OnDeviceFailure.ImagesUnsupported else OnDeviceFailure.Unavailable
            else -> OnDeviceFailure.Unavailable
        }

        /** `checkStatus()` as a [NanoStatus]; a failed check, even BUSY or NOT_AVAILABLE, answers nothing (null) and is retried on return. */
        internal inline fun status(check: () -> Int): NanoStatus? = try {
            when (check()) {
                FeatureStatus.AVAILABLE -> NanoStatus.available
                FeatureStatus.DOWNLOADING -> NanoStatus.downloading
                FeatureStatus.DOWNLOADABLE -> NanoStatus.downloadable
                else -> NanoStatus.unavailable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            // AICore 606 FEATURE_NOT_FOUND: its configuration is still downloading, for minutes to hours.
            if (e.aiCoreErrorCode == 606) NanoStatus.preparing else null
        } catch (_: Exception) {
            null
        }

        private const val TURN = """Read one food diary message and reply with only one JSON object:
{"intent": "log", "foods": [{"name": "", "searchName": "", "quantity": 1, "unit": "", "kcal": 0, "carbs": 0, "protein": 0, "fat": 0, "kcalPer100g": 0, "carbsPer100g": 0, "proteinPer100g": 0, "fatPer100g": 0}], "editFood": null, "editQuantity": null}
intent: log when the message says or implies the person ate or drank something; a message that only names food, like coke zero or 200g chicken, is log. edit when it corrects the amount of something already logged, like make it 3. other for questions, thanks, greetings and anything else. A question is other, even when it mentions food.
foods: for log, each food or drink named in the message with a realistic estimated serving and the total nutrition of that serving; empty otherwise. name: the food as the message names it. searchName: a plain generic name for a nutrition database search, such as diet cola for coke zero. quantity: the amount the message states; 1 when it states none. unit: g or ml when the message gives a weight or volume, otherwise the serving unit such as can, slice or piece. kcal, carbs, protein, fat: totals in kcal and grams for the whole serving. kcalPer100g, carbsPer100g, proteinPer100g, fatPer100g: per 100 g, or per 100 ml for drinks.
editFood: for edit, the food whose amount changes, as named in the message. editQuantity: for edit, the new total amount.
When an amount is missing, estimate a typical serving. Zero, diet and sugar-free drinks, water, black coffee and plain tea have almost no calories or carbs.
Message: """

        private const val PICK = """Match a food to a nutrition database entry. Choose the plainest entry that is the same food and preparation.
Reply with only one JSON object: {"option": n}, where n is the number of the option that is the same food, or 0 when none is."""

        // The saved amount stays out of the prompt: shown it, small models copy it.
        private const val FIX = """Read one message in which a person corrects a food saved in their food diary, and reply with only one JSON object:
{"change": "total", "number": 0, "unit": ""}
change: total when it states the amount really eaten. more when it adds to the saved amount and says so, like another one. share when only part of the saved amount was eaten. remove when it asks to delete the food or says the person did not eat it. differentFood when it names another food, kind or ingredient. unclear for a question, a complaint or a size, without an amount.
number: the number the message states, also when written as a word; 0 when it states none.
unit: the unit the message names; empty when it names none.
Examples:
"five crackers" -> {"change": "total", "number": 5, "unit": "cracker"}
"4 spoons" -> {"change": "total", "number": 4, "unit": "spoon"}
"just the one bowl" -> {"change": "total", "number": 1, "unit": "bowl"}
"another cracker" -> {"change": "more", "number": 1, "unit": "cracker"}
"a quarter of it" -> {"change": "share", "number": 0.25, "unit": ""}
"never had it" -> {"change": "remove", "number": 0, "unit": ""}
"it was sourdough", "with cream too" -> {"change": "differentFood", "number": 0, "unit": ""}
"seems a lot", "this is not right", "a small one" -> {"change": "unclear", "number": 0, "unit": ""}"""
    }
}
