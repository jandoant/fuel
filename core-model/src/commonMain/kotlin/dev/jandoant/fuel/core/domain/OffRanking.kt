package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.model.FoodQuality
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ValueIssue
import kotlin.math.log10
import kotlin.math.min

/**
 * Ordering of Open Food Facts search hits (decision #61). Open Food Facts is a wiki: the same product appears several
 * times, entries miss values or carry wrong ones. Fuel therefore
 *  - hides hits without energy, protein, fat or carbohydrates (the UI can still show them on request),
 *  - merges duplicates (same barcode, or same name and brand) and keeps the most trustworthy copy,
 *  - ranks plausible values (see [FoodQuality]), products sold in the user's country, names in their language,
 *    often-scanned products and fuller nutrition tables first, while keeping Open Food Facts' own relevance order as
 *    a tie-breaker.
 */
object OffRanking {
    /** What the ranking needs to know about one hit. */
    data class Facts(
        val barcode: String,
        val name: String,
        val brand: String?,
        val per100g: Nutrients,
        /** Open Food Facts lists the product as sold in the user's country. */
        val soldHere: Boolean = false,
        /** The product has a name in the user's language. */
        val localName: Boolean = false,
        /** How many different people scanned it (a popularity signal); null when unknown. */
        val scans: Int? = null,
    )

    class Ranked<T>(
        val item: T,
        val score: Double,
        val complete: Boolean,
        val issues: List<ValueIssue>,
        /** Number of duplicate hits merged into this one. */
        val merged: Int,
    )

    data class Result<T>(val shown: List<Ranked<T>>, val hidden: List<Ranked<T>>)

    const val PLAUSIBLE = 3.0
    const val IMPLAUSIBLE = -3.0
    const val SOLD_HERE = 2.0
    const val LOCAL_NAME = 1.0
    const val MAX_POPULARITY = 1.5
    const val FULL_TABLE = 0.5
    const val PER_POSITION = 0.1

    /** Open Food Facts country tag for Fuel's country setting ("de" → "en:germany"); null for "world" or unknown. */
    fun countryTag(country: String): String? = COUNTRY_TAGS[country.lowercase()]

    fun score(f: Facts, position: Int): Double {
        val issues = FoodQuality.issues(f.per100g)
        var s = if (issues.isEmpty()) PLAUSIBLE else IMPLAUSIBLE
        if (f.soldHere) s += SOLD_HERE
        if (f.localName) s += LOCAL_NAME
        f.scans?.takeIf { it > 0 }?.let { s += min(MAX_POPULARITY, 0.75 * log10(1.0 + it)) }
        if (f.per100g.has(Nutrient.FIBER) && f.per100g.has(Nutrient.SUGAR)) s += FULL_TABLE
        return s - PER_POSITION * position
    }

    fun <T> rank(items: List<T>, facts: (T) -> Facts): Result<T> {
        val all = items.mapIndexed { i, it ->
            val f = facts(it)
            Entry(f, Ranked(it, score(f, i), FoodQuality.isComplete(f.per100g), FoodQuality.issues(f.per100g), 0))
        }
        val unique = merge(merge(all) { barcodeKey(it.barcode) }) { nameKey(it) }
        val sorted = unique.map { it.ranked }.sortedByDescending { it.score }
        return Result(sorted.filter { it.complete }, sorted.filterNot { it.complete })
    }

    private class Entry<T>(val facts: Facts, val ranked: Ranked<T>)

    /** Keeps the best entry per key (complete before incomplete, then higher score), in the original order. */
    private fun <T> merge(entries: List<Entry<T>>, key: (Facts) -> String?): List<Entry<T>> {
        val best = LinkedHashMap<String, Entry<T>>()
        val loose = mutableListOf<Pair<Int, Entry<T>>>()
        entries.forEachIndexed { i, e ->
            val k = key(e.facts)
            if (k == null) { loose += i to e; return@forEachIndexed }
            val old = best[k]
            best[k] = if (old == null) e else {
                val (win, lose) = if (better(e.ranked, old.ranked)) e to old else old to e
                Entry(win.facts, Ranked(win.ranked.item, win.ranked.score, win.ranked.complete, win.ranked.issues,
                    win.ranked.merged + lose.ranked.merged + 1))
            }
        }
        return best.values.toList() + loose.map { it.second }
    }

    private fun better(a: Ranked<*>, b: Ranked<*>): Boolean =
        if (a.complete != b.complete) a.complete else a.score > b.score

    /** EAN-13 and UPC-A spellings of the same code differ only by leading zeros. */
    internal fun barcodeKey(barcode: String): String? = barcode.trim().trimStart('0').takeIf { it.length >= 6 }

    internal fun nameKey(f: Facts): String? {
        val name = FuzzySearch.words(f.name).joinToString(" ").takeIf { it.isNotEmpty() } ?: return null
        return name + "|" + FuzzySearch.words(f.brand.orEmpty()).joinToString(" ")
    }

    private val COUNTRY_TAGS = mapOf(
        "de" to "en:germany", "at" to "en:austria", "ch" to "en:switzerland", "fr" to "en:france",
        "nl" to "en:netherlands", "be" to "en:belgium", "it" to "en:italy", "es" to "en:spain",
        "uk" to "en:united-kingdom", "gb" to "en:united-kingdom", "us" to "en:united-states", "pl" to "en:poland",
        "dk" to "en:denmark", "se" to "en:sweden",
    )
}
