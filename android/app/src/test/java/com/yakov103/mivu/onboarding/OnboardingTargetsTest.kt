package com.yakov103.mivu.onboarding

import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.ProfileAbout
import com.yakov103.mivu.diary.ProfileAbout.Activity
import com.yakov103.mivu.diary.ProfileAbout.Pace
import com.yakov103.mivu.diary.ProfileAbout.Sex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Port of ios/MivuTests/OnboardingTargetsTests.swift: the same synthetic answers and expected values. */
class OnboardingTargetsTest {
    private fun answers(sex: Sex, heightCm: Double, weightKg: Double, targetKg: Double, birthYear: Int, pace: Pace = Pace.steady) =
        OnboardingAnswers(ProfileAbout(heightCm, birthYear, sex, pace, emptyList(), ""), weightKg, targetKg)

    private fun with(about: ProfileAbout, weightKg: Double, targetKg: Double) = OnboardingAnswers(about, weightKg, targetKg)

    @Test fun estimateLosesAtTheChosenPace() {
        val targets = answers(Sex.female, 165.0, 70.0, 62.0, 1990).estimate(year = 2026)
        assertEquals(NutritionValues(kcal = 1360.0, carbs = 127.0, protein = 112.0, fat = 45.0), targets)
    }

    @Test fun estimateKeepsWeightWithTheMidpointWhenSexIsSkipped() {
        assertEquals(2330.0, answers(Sex.unspecified, 180.0, 80.0, 80.0, 1996).estimate(year = 2026).kcal)
    }

    @Test fun estimateNeverGoesBelowTheFloor() {
        assertEquals(1200.0, answers(Sex.female, 150.0, 45.0, 40.0, 1950, Pace.faster).estimate(year = 2026).kcal)
    }

    @Test fun losingBelowAHealthyWeightIsNotATarget() {
        assertTrue(answers(Sex.female, 165.0, 70.0, 62.0, 1990).targetIsHealthy)
        assertFalse(answers(Sex.female, 165.0, 55.0, 48.0, 1990).targetIsHealthy)
        assertTrue(answers(Sex.female, 165.0, 45.0, 48.0, 1990).targetIsHealthy)
        assertTrue(answers(Sex.female, 165.0, 48.0, 48.0, 1990).targetIsHealthy)
    }

    @Test fun replyIsAcceptedOnlyWhenTheNumbersHoldTogether() {
        val good = """```json {"kcal":1800,"protein":120,"carbs":200,"fat":60,"explanation":"A steady deficit."} ```"""
        assertEquals(NutritionValues(kcal = 1800.0, carbs = 200.0, protein = 120.0, fat = 60.0), OnboardingTargets.parse(good)?.targets)
        assertEquals("A steady deficit.", OnboardingTargets.parse(good)?.explanation)
        assertNull(OnboardingTargets.parse("""{"kcal":900,"protein":60,"carbs":90,"fat":30,"explanation":"Low."}"""))
        assertNull(OnboardingTargets.parse("""{"kcal":1800,"protein":50,"carbs":50,"fat":20,"explanation":"Off."}"""))
        assertNull(OnboardingTargets.parse("Sorry, I can't help with that."))
    }

    @Test fun inputSendsTheAnswersAsSortedJsonAfterTheDeveloperRules() {
        val a = answers(Sex.female, 165.0, 70.0, 62.0, 1990)
        val input = OnboardingTargets.input(a, a.estimate(2026), 2026)
        assertEquals(CoachInferenceInput.Role.developer, (input[0] as CoachInferenceInput.Message).role)
        assertTrue((input[0] as CoachInferenceInput.Message).text.endsWith("""{"kcal": number, "protein": grams, "carbs": grams, "fat": grams, "explanation": "two or three short, friendly sentences"}"""))
        assertEquals("""{"activity":"unknown, assume light","age":36,"diet":[],"formula_estimate":{"carbs_g":127,"fat_g":45,"kcal":1360,"protein_g":112},""" +
            """"goal":"lose about 0.5 kg a week","height_cm":165,"minimum_kcal":1200,"notes":"","sex":"female","target_weight_kg":62,"weight_kg":70}""",
            (input[1] as CoachInferenceInput.Message).text)
    }

    @Test fun activityChangesTheEstimateAndAMissingOneStaysLight() {
        fun kcal(activity: Activity?) =
            with(ProfileAbout(180.0, 1996, Sex.unspecified, Pace.steady, emptyList(), "", activity), 80.0, 80.0).estimate(year = 2026).kcal
        assertEquals(2330.0, kcal(null))
        assertEquals(2330.0, kcal(Activity.some))
        assertEquals(2040.0, kcal(Activity.sitting))
        assertEquals(2630.0, kcal(Activity.active))
    }

    @Test fun theFloorDependsOnSex() {
        assertEquals(1500.0, answers(Sex.male, 160.0, 55.0, 50.0, 1950, Pace.faster).estimate(year = 2026).kcal)
        assertEquals(1350.0, answers(Sex.unspecified, 150.0, 45.0, 40.0, 1950, Pace.faster).estimate(year = 2026).kcal)
    }

    @Test fun fasterIsCappedAtOnePercentOfBodyWeightAWeek() {
        val a = with(ProfileAbout(180.0, 1990, Sex.male, Pace.faster, emptyList(), "", Activity.active), 70.0, 65.0)
        assertEquals(0.7, a.weeklyKg(Pace.faster), 1e-9)
        assertEquals(0.5, a.weeklyKg(Pace.steady), 1e-9)
        // Maintenance 2557.5 kcal less 0.7 kg a week (770 kcal a day), not 0.75 (825).
        assertEquals(1790.0, a.estimate(year = 2026).kcal)
    }

    @Test fun pregnancyKeepsWeightWhateverTheGoal() {
        val pregnant = with(ProfileAbout(165.0, 1990, Sex.female, Pace.faster, listOf(OnboardingAnswers.PREGNANCY_TAG), ""), 70.0, 62.0)
        val keeping = answers(Sex.female, 165.0, 70.0, 70.0, 1990)
        assertTrue(pregnant.holdsWeight)
        assertEquals(keeping.estimate(year = 2026), pregnant.estimate(year = 2026))
        assertNull(pregnant.goalDate(Pace.steady, Instant.EPOCH, 2026))
    }

    @Test fun goalDateFollowsTheRealEnergyGap() {
        val start = Instant.ofEpochSecond(1_800_000_000)
        fun weeks(date: Instant) = (date.epochSecond - start.epochSecond) / (7 * 86_400.0)
        // 8 kg at the steady 0.5 kg a week is 16 weeks.
        assertEquals(16.0, weeks(answers(Sex.female, 165.0, 70.0, 62.0, 1990).goalDate(Pace.steady, start, 2026)!!), 0.2)
        // At the floor the real gap shrinks, so the date moves out instead of promising the chosen pace.
        val floored = answers(Sex.female, 150.0, 52.0, 48.0, 1950, Pace.faster)
        assertTrue(weeks(floored.goalDate(Pace.faster, start, 2026)!!) > 4 / floored.weeklyKg(Pace.faster))
        assertNull(answers(Sex.female, 165.0, 70.0, 70.0, 1990).goalDate(Pace.steady, start, 2026))
        // Maintenance below the floor: eating the floor gains weight, so no loss date can be promised.
        assertNull(with(ProfileAbout(150.0, 1940, Sex.female, Pace.steady, emptyList(), "", Activity.sitting), 45.0, 42.0).goalDate(Pace.steady, start, 2026))
    }

    @Test fun aReplyUnderTheFloorIsRejectedAndThePromptStatesIt() {
        val reply = """{"kcal":1300,"protein":110,"carbs":120,"fat":42,"explanation":"Lean."}"""
        assertNotNull(OnboardingTargets.parse(reply, floor = 1200.0))
        assertNull(OnboardingTargets.parse(reply, floor = 1500.0))
        val about = ProfileAbout(180.0, 1990, Sex.male, Pace.steady, listOf(OnboardingAnswers.PREGNANCY_TAG), "", Activity.active)
        val input = OnboardingTargets.input(with(about, 80.0, 75.0), NutritionValues(kcal = 2500.0), 2026)
        val facts = (input.last() as CoachInferenceInput.Message).text
        assertTrue(facts.contains(""""activity":"very active""""))
        assertTrue(facts.contains(""""minimum_kcal":1500"""))
        assertTrue(facts.contains(""""goal":"keep weight""""))
        assertTrue((input.first() as CoachInferenceInput.Message).text.contains("Never go below minimum_kcal. When pregnant or breastfeeding, keep weight."))
    }
}
