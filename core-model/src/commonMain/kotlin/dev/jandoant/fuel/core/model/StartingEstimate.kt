package dev.jandoant.fuel.core.model

import kotlin.math.sqrt

enum class Sex { MALE, FEMALE }

/**
 * Activity level of one kind of week, as a physical activity level (PAL) multiplier on BMR.
 * Labels describe a whole week: daily life plus training.
 */
enum class ActivityLevel(val factor: Double) {
    /** Desk job, little walking, no training. */
    SEDENTARY(1.2),
    /** Desk job with daily walks or 1–2 easy sessions. */
    LIGHT(1.375),
    /** On your feet part of the day or 3–4 sessions. */
    MODERATE(1.55),
    /** Physical job or 5–6 hard sessions. */
    VERY(1.725),
    /** Physical job plus daily hard training. */
    EXTRA(1.9),
}

data class StartingAnswers(
    val sex: Sex,
    val ageYears: Int,
    val heightCm: Double,
    val weightKg: Double,
    val aWeek: ActivityLevel,
    val bWeek: ActivityLevel,
)

enum class StartingMethod { MIFFLIN_ST_JEOR, HARRIS_BENEDICT, OWN_DATA }

data class MethodEstimate(val method: StartingMethod, val kcal: Double, val sd: Double)

data class StartingEstimate(
    val methods: List<MethodEstimate>,
    /** Average of the formula methods (A/B activity averaged). */
    val formulaAverageKcal: Double,
    /** What the questionnaire suggests: the formula average, combined with own data by inverse variance if available. */
    val suggestedKcal: Double,
    val suggestedSd: Double,
    val activityFactor: Double,
)

/**
 * Decision #41: formulas may seed the **starting maintenance** of a phase, nothing else. Scale body fat and Garmin
 * are not used (CLAUDE.md hard rules).
 */
object StartingEstimateModel {
    /** CHOICE: typical error of BMR × activity predictions for one person (1 sd). */
    const val FORMULA_SD = 300.0

    /** Mifflin-St Jeor (1990). */
    fun mifflinStJeor(a: StartingAnswers): Double =
        10 * a.weightKg + 6.25 * a.heightCm - 5 * a.ageYears + if (a.sex == Sex.MALE) 5.0 else -161.0

    /** Harris-Benedict, revised by Roza & Shizgal (1984). */
    fun harrisBenedict(a: StartingAnswers): Double = when (a.sex) {
        Sex.MALE -> 88.362 + 13.397 * a.weightKg + 4.799 * a.heightCm - 5.677 * a.ageYears
        Sex.FEMALE -> 447.593 + 9.247 * a.weightKg + 3.098 * a.heightCm - 4.330 * a.ageYears
    }

    /** A and B weeks alternate, so a cycle burns the average of both. */
    fun activityFactor(a: StartingAnswers): Double = (a.aWeek.factor + a.bWeek.factor) / 2

    /**
     * @param ownData maintenance measured in a previous phase (estimate + sd), if there is one.
     */
    fun estimate(a: StartingAnswers, ownData: MaintenanceEstimate? = null): StartingEstimate {
        require(a.ageYears in 14..100 && a.heightCm in 120.0..230.0 && a.weightKg in 30.0..300.0) { "answers out of range" }
        val pal = activityFactor(a)
        val formulas = listOf(
            MethodEstimate(StartingMethod.MIFFLIN_ST_JEOR, mifflinStJeor(a) * pal, FORMULA_SD),
            MethodEstimate(StartingMethod.HARRIS_BENEDICT, harrisBenedict(a) * pal, FORMULA_SD),
        )
        val avg = formulas.map { it.kcal }.average()
        val methods = formulas + listOfNotNull(ownData?.let { MethodEstimate(StartingMethod.OWN_DATA, it.kcal, it.sd) })
        if (ownData == null) return StartingEstimate(methods, avg, avg, FORMULA_SD, pal)
        // The two formulas share most of their error, so their average counts as one source of ±FORMULA_SD.
        val wf = 1 / (FORMULA_SD * FORMULA_SD)
        val wd = 1 / (ownData.sd * ownData.sd)
        val combined = (avg * wf + ownData.kcal * wd) / (wf + wd)
        return StartingEstimate(methods, avg, combined, sqrt(1 / (wf + wd)), pal)
    }
}
