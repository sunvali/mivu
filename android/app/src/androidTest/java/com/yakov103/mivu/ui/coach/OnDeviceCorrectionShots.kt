package com.yakov103.mivu.ui.coach

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.LocaleList
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.analysis.FoodTable
import com.yakov103.mivu.analysis.LocalFix
import com.yakov103.mivu.analysis.LocalTurn
import com.yakov103.mivu.analysis.NutritionTable
import com.yakov103.mivu.analysis.OnDeviceInference
import com.yakov103.mivu.analysis.OnDeviceModel
import com.yakov103.mivu.coach.CoachActivity
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.NanoStatus
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.FixtureSeed
import com.yakov103.mivu.ui.today.TodayFixture
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Screenshots of Android on-device Coach corrections in light, dark and Hebrew, using the fake on-device model.
 * Synthetic data only. Excluded from normal runs; run with `-e class ...OnDeviceCorrectionShots -e shots 1`.
 */
@FixtureSeed
class OnDeviceCorrectionShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private val onDevice = ConnectionState(nano = NanoStatus.available, storedProvider = CoachProvider.onDevice)
    private val emptyTable = object : FoodTable {
        override fun search(phrase: String) = emptyList<NutritionTable.Food>()
        override fun portionGrams(code: Int, unit: String) = null
    }

    @Before fun open() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("shots") != null)
        TodayFixture.wipe(context)
        profileID = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        db().startDay(Instant.now().truncatedTo(ChronoUnit.SECONDS), db().head().revision)
    }

    @After fun close() {
        if (::repository.isInitialized) { db().close(); TodayFixture.wipe(context) }
    }

    private fun db(): DiaryDatabase = repository.database(profileID)

    private fun runTurn(db: DiaryDatabase, res: android.content.res.Resources, model: OnDeviceModel, text: String, reply: CoachReply? = null): UUID {
        val h = db.head()
        val turn = db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(Instant.now().truncatedTo(ChronoUnit.SECONDS), h.profile.timeZoneID, h.activeDayID,
                h.previousDayConfirmedAt, h.activeConversationSegmentID), reply = reply), h.revision)
        runBlocking {
            CoachEngine(db, res, { input, tools -> OnDeviceInference.respond(input, tools, model, emptyTable, res) }).run(turn.id)
        }
        return turn.id
    }

    private fun seedEnglish(includeQuestion: Boolean) {
        val model = object : OnDeviceModel {
            override suspend fun turn(text: String, images: List<ByteArray>): LocalTurn = when {
                "toast with butter" in text -> LocalTurn(LocalTurn.Intent.log, listOf(
                    LocalTurn.Food("Egg", "egg", 2.0, "pieces", kcal = 140.0, protein = 12.0, fat = 10.0),
                    LocalTurn.Food("Toast", "toast", 2.0, "slice", kcal = 43.0, carbs = 8.0, protein = 2.0, fat = 0.5),
                    LocalTurn.Food("Butter", "butter", 1.0, "tablespoon", kcal = 104.0, fat = 11.5),
                ))
                "delete the butter" in text -> LocalTurn(LocalTurn.Intent.edit, editFood = "butter")
                else -> LocalTurn(LocalTurn.Intent.other)
            }
            override suspend fun pick(phrase: String, options: List<NutritionTable.Food>) = 0
            override suspend fun fix(item: FoodItem, message: String): LocalFix = when {
                "2 slices" in message -> LocalFix(LocalFix.Change.total, 2.0, "slice")
                "delete" in message.lowercase() -> LocalFix(LocalFix.Change.remove)
                "rye bread" in message -> LocalFix(LocalFix.Change.differentFood)
                else -> LocalFix(LocalFix.Change.unclear)
            }
        }
        val res = context.resources
        val logID = runTurn(db(), res, model, "Two eggs and toast with butter")
        val mealID = db().read { it.coachTurnWithoutPhotos(logID) }!!.receipts.single().mealID!!
        val toastID = db().read { it.meal(mealID) }!!.items[1].id
        runTurn(db(), res, model, "About the Toast from Sun 27 Dec: 2 slices of toast are about 160 kcal",
            CoachReply(CoachReply.Target.Item(mealID, toastID), "Toast"))
        runTurn(db(), res, model, "delete the butter")
        if (includeQuestion) {
            runTurn(db(), res, model, "About the Toast from Sun 27 Dec: it was rye bread",
                CoachReply(CoachReply.Target.Item(mealID, toastID), "Toast"))
            runTurn(db(), res, model, "Calories left?")
        }
    }

    private fun seedHebrew(res: android.content.res.Resources) {
        val model = object : OnDeviceModel {
            override suspend fun turn(text: String, images: List<ByteArray>): LocalTurn = when {
                "חמאה" in text && "טוסט" in text -> LocalTurn(LocalTurn.Intent.log, listOf(
                    LocalTurn.Food("ביצים", "egg", 2.0, "יחידות", kcal = 140.0, protein = 12.0, fat = 10.0),
                    LocalTurn.Food("טוסט", "toast", 2.0, "פרוסות", kcal = 43.0, carbs = 8.0, protein = 2.0, fat = 0.5),
                    LocalTurn.Food("חמאה", "butter", 1.0, "כף", kcal = 104.0, fat = 11.5),
                ))
                "למחוק את החמאה" in text -> LocalTurn(LocalTurn.Intent.edit, editFood = "חמאה")
                else -> LocalTurn(LocalTurn.Intent.other)
            }
            override suspend fun pick(phrase: String, options: List<NutritionTable.Food>) = 0
            override suspend fun fix(item: FoodItem, message: String): LocalFix = when {
                "למחוק" in message -> LocalFix(LocalFix.Change.remove)
                "שיפון" in message -> LocalFix(LocalFix.Change.differentFood)
                else -> LocalFix(LocalFix.Change.unclear)
            }
        }
        val logID = runTurn(db(), res, model, "2 ביצים, טוסט עם חמאה")
        val mealID = db().read { it.coachTurnWithoutPhotos(logID) }!!.receipts.single().mealID!!
        val toastID = db().read { it.meal(mealID) }!!.items[1].id
        runTurn(db(), res, model, "לגבי טוסט (יום א׳, 27 בדצמ׳): זה 160 קלוריות",
            CoachReply(CoachReply.Target.Item(mealID, toastID), "טוסט"))
        runTurn(db(), res, model, "למחוק את החמאה")
        runTurn(db(), res, model, "לגבי טוסט (יום א׳, 27 בדצמ׳): זה היה לחם שיפון",
            CoachReply(CoachReply.Target.Item(mealID, toastID), "טוסט"))
        runTurn(db(), res, model, "כמה קלוריות נשארו?")
    }

    private fun capture(name: String, dark: Boolean = false, localeTag: String? = null) {
        val localized = if (localeTag != null) {
            context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                setLocales(LocaleList.forLanguageTags(localeTag))
            })
        } else context
        val rtl = localeTag?.startsWith("he") == true || localeTag?.startsWith("iw") == true
        val model = CoachViewModel(repository, profileID, drain = {}, connected = MutableStateFlow(true),
            activity = MutableStateFlow<Pair<UUID, CoachActivity>?>(null), saved = SavedStateHandle())
        compose.setContent {
            val baseConfig = localized.resources.configuration
            val config = Configuration(baseConfig).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val themedResources = localized.createConfigurationContext(config).resources
            CompositionLocalProvider(
                LocalResources provides themedResources,
                LocalConfiguration provides config,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                MivuTheme {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        CoachScreen(model, onOpenMeal = {}, onSeeToday = {}, connection = onDevice)
                    }
                }
            }
        }
        compose.waitUntil(10_000) { model.timeline.value.loaded && model.promptDiary.value != null }
        compose.waitForIdle()
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val dir = File(context.filesDir, "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun lightRemoval() {
        seedEnglish(includeQuestion = false)
        capture("on-device-light-removal", dark = false)
    }

    @Test fun lightQuestion() {
        seedEnglish(includeQuestion = true)
        capture("on-device-light-question", dark = false)
    }

    @Test fun darkQuestion() {
        seedEnglish(includeQuestion = true)
        capture("on-device-dark", dark = true)
    }

    @Test fun hebrewRtl() {
        val heContext = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags("he-IL"))
        })
        seedHebrew(heContext.resources)
        capture("on-device-hebrew", dark = false, localeTag = "he-IL")
    }
}
