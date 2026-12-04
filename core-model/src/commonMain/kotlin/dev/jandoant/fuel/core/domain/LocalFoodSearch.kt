package dev.jandoant.fuel.core.domain

/**
 * One ranking for the user's own foods and Fuel's built-in basic foods (decisions #62, #63), used by the phone and
 * the web app alike. Best match first; on a tie, foods you can rely on come first: the user's own verified foods,
 * then built-in foods, then the rest of the user's foods. Open Food Facts results are listed separately, below.
 */
object LocalFoodSearch {

    /**
     * [own] are the user's stored foods (built-in foods they already use are among them, as their copy); [builtIn] are
     * the built-in foods they do not have yet. [text] gives the text a food is matched against.
     */
    fun rank(own: List<Food>, builtIn: List<Food>, query: String, text: (Food) -> String): List<Food> {
        val (verified, unverified) = own.partition { it.isTrusted }
        // FuzzySearch keeps the input order for equal scores, so this order is the tie-break.
        return FuzzySearch.filter(verified + builtIn + unverified, query, text)
    }
}
