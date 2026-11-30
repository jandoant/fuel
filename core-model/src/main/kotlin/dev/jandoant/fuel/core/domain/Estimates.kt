package dev.jandoant.fuel.core.domain

/**
 * Entries marked as estimates (decision #43), e.g. a meal eaten out whose amount or ingredients are a guess.
 * Their kcal still count in full; the mark only says how sure the number is.
 */
object Estimates {
    /**
     * 1 sd (kcal) of the eaten energy of [entries] that comes from estimates. Errors of guesses on the same day are
     * treated as correlated (they tend to go the same way), so the sds add up linearly.
     */
    fun eatenSd(entries: List<PlanEntry>): Double =
        entries.filter { it.eaten && it.estimate }.sumOf { it.numbers.kcal * it.uncertaintyFraction }

    /** True when the day's numbers are approximate (some entry of the given set is an estimate). */
    fun anyEstimate(entries: List<PlanEntry>): Boolean = entries.any { it.estimate }

    /** "about" range in kcal for a total: ± [sd] rounded to 10 kcal (0 = exact). */
    fun roundedRange(sd: Double): Int = (Math.round(sd / 10.0) * 10).toInt()
}
