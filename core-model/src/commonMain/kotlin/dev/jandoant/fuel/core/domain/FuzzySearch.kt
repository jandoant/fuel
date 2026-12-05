package dev.jandoant.fuel.core.domain

/**
 * Small, typo-tolerant search for local lists (My foods tabs). Pure Kotlin, no Android types.
 *
 * Every word of the query must match some word of the text, in any order. A word matches, best first, when:
 * it starts a word of the text; it appears inside the text; it is within a small edit distance of a word (or of the
 * beginning of such a word, so a typo while still typing counts); or its letters appear in order inside one word
 * ("chkn"). Typo and in-order matches need the same first letter, which keeps "gurke" from matching "Turkey".
 * When any item matches every query word exactly, as a prefix or inside the text, items that only match through a
 * typo or letters in order are left out: they are noise next to real hits (decision #66).
 * Case, accents and umlauts are ignored ("musli" finds "Müsli", "joghurt" finds "Jogurt").
 */
object FuzzySearch {

    /** Items that match [query], best match first; equal scores keep their original order. Blank query → all. */
    fun <T> filter(items: List<T>, query: String, text: (T) -> String): List<T> {
        val q = words(query)
        if (q.isEmpty()) return items
        val hits = items.mapIndexedNotNull { i, item -> match(q, text(item))?.let { Hit(item, it, i) } }
        val strongOnly = if (hits.any { it.match.strong }) hits.filter { it.match.strong } else hits
        return strongOnly.sortedWith(compareByDescending<Hit<T>> { it.match.total }.thenBy { it.index }).map { it.item }
    }

    private class Hit<T>(val item: T, val match: Match, val index: Int)

    /** [total] ranks; [strong] = every query word matched exactly, as a prefix or inside the text (no typo). */
    private class Match(val total: Int, val strong: Boolean)

    /** Match score of [query] against [text], or null when it does not match. Higher is better. */
    fun score(query: String, text: String): Int? = match(words(query), text)?.total

    private fun match(queryWords: List<String>, text: String): Match? {
        if (queryWords.isEmpty()) return Match(0, true)
        val textWords = words(text)
        if (textWords.isEmpty()) return null
        val joined = textWords.joinToString(" ")
        var total = 0
        var weakest = Int.MAX_VALUE
        for (q in queryWords) {
            val s = wordScore(q, textWords, joined) ?: return null
            total += s
            weakest = minOf(weakest, s)
        }
        // A text that is, or starts with, the query as typed ranks first.
        val typed = queryWords.joinToString(" ")
        if (joined == typed) total += 50 else if (joined.startsWith(typed)) total += 20
        return Match(total, weakest >= SUBSTRING)
    }

    private const val SUBSTRING = 70

    private fun wordScore(q: String, textWords: List<String>, joined: String): Int? {
        if (textWords.any { it == q }) return 110
        if (textWords.any { it.startsWith(q) }) return 100
        if (joined.contains(q)) return SUBSTRING
        val allowed = allowedTypos(q.length)
        val sameStart = textWords.filter { it.first() == q.first() }
        if (allowed > 0 && sameStart.isNotEmpty()) {
            val d = sameStart.minOf { w -> minOf(distance(q, w), distance(q, w.take(q.length))) }
            if (d <= allowed) return 50 - 10 * d
        }
        if (q.length >= 3 && textWords.any { it.first() == q.first() && isSubsequence(q, it) }) return 20
        return null
    }

    private fun allowedTypos(length: Int) = when {
        length >= 8 -> 2
        length >= 4 -> 1
        else -> 0
    }

    /** Lower case, accents and umlauts folded ("Müsli" → "musli", "ß" → "ss"), split on anything but letters/digits. */
    internal fun words(s: String): List<String> {
        val folded = buildString {
            for (c in s.lowercase()) {
                when {
                    c == 'ß' -> append("ss")
                    c in ACCENTS -> append(ACCENTS[c])
                    c.isLetterOrDigit() -> append(c)
                    else -> append(' ')
                }
            }
        }
        return folded.split(' ').filter { it.isNotEmpty() }
    }

    /** Accented Latin letters folded to their base letter (replaces java.text.Normalizer, which is JVM-only). */
    private val ACCENTS: Map<Char, Char> = buildMap {
        fun map(base: Char, accented: String) = accented.forEach { put(it, base) }
        map('a', "àáâãäåāăą")
        map('c', "çćĉċč")
        map('d', "ďđ")
        map('e', "èéêëēĕėęě")
        map('g', "ĝğġģ")
        map('i', "ìíîïĩīĭįı")
        map('l', "ĺļľŀł")
        map('n', "ñńņňŉ")
        map('o', "òóôõöøōŏő")
        map('r', "ŕŗř")
        map('s', "śŝşš")
        map('t', "ţťŧ")
        map('u', "ùúûüũūŭůűų")
        map('y', "ýÿŷ")
        map('z', "źżž")
    }

    private fun isSubsequence(q: String, w: String): Boolean {
        var i = 0
        for (c in w) if (i < q.length && q[i] == c) i++
        return i == q.length
    }

    /** Optimal string alignment distance (Levenshtein plus swapped neighbours). */
    internal fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
