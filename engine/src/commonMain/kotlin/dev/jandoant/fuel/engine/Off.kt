package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.domain.OffRanking
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/** An Open Food Facts product as Fuel needs it. Mineral/vitamin values are converted from OFF's grams to mg / µg. */
data class OffProduct(
    val barcode: String,
    val name: String,
    val brand: String?,
    val per100g: Nutrients,
    val servingGrams: Double?,
    val servingLabel: String?,
    val packageGrams: Double?,
    /** Open Food Facts country tags where the product is sold ("en:germany"). */
    val soldIn: List<String> = emptyList(),
    /** The product has a name in the user's language (not only a fallback name). */
    val localName: Boolean = false,
    /** Number of different people who scanned it; null when unknown. */
    val scans: Int? = null,
) {
    val hasNutrition: Boolean get() = per100g.has(Nutrient.ENERGY)
}

/**
 * Parsing of Open Food Facts products, the same rules as the phone's OpenFoodFactsClient.parseProduct (the browser
 * fetches the JSON itself; this only turns it into nutrients and units).
 */
object Off {
    const val FIELDS = "code,product_name,product_name_de,product_name_en,generic_name,brands,nutriments," +
        "serving_size,serving_quantity,product_quantity,quantity,countries_tags,unique_scans_n"

    fun kjToKcal(kj: Double): Double = kj / 4.184

    private val NUTRIMENTS: List<Triple<String, Nutrient, Double>> = listOf(
        Triple("energy-kcal_100g", Nutrient.ENERGY, 1.0),
        Triple("proteins_100g", Nutrient.PROTEIN, 1.0),
        Triple("fat_100g", Nutrient.FAT, 1.0),
        Triple("saturated-fat_100g", Nutrient.SAT_FAT, 1.0),
        Triple("carbohydrates_100g", Nutrient.CARBS, 1.0),
        Triple("sugars_100g", Nutrient.SUGAR, 1.0),
        Triple("fiber_100g", Nutrient.FIBER, 1.0),
        Triple("salt_100g", Nutrient.SALT, 1.0),
        Triple("potassium_100g", Nutrient.POTASSIUM, 1000.0),
        Triple("calcium_100g", Nutrient.CALCIUM, 1000.0),
        Triple("magnesium_100g", Nutrient.MAGNESIUM, 1000.0),
        Triple("iron_100g", Nutrient.IRON, 1000.0),
        Triple("zinc_100g", Nutrient.ZINC, 1000.0),
        Triple("vitamin-c_100g", Nutrient.VITAMIN_C, 1000.0),
        Triple("vitamin-d_100g", Nutrient.VITAMIN_D, 1_000_000.0),
        Triple("vitamin-b12_100g", Nutrient.VITAMIN_B12, 1_000_000.0),
        Triple("vitamin-b9_100g", Nutrient.FOLATE, 1_000_000.0),
        Triple("folates_100g", Nutrient.FOLATE, 1_000_000.0),
    )

    fun parseProduct(p: JsonObject, country: String = "de"): OffProduct? {
        val code = p.s("code") ?: return null
        val name = listOfNotNull(p.s("product_name_$country"), p.s("product_name"), p.s("product_name_en"), p.s("generic_name"))
            .firstOrNull { it.isNotBlank() } ?: return null
        val n = p["nutriments"] as? JsonObject
        val values = mutableMapOf<Nutrient, Double>()
        if (n != null) {
            for ((key, nutrient, factor) in NUTRIMENTS) {
                if (values.containsKey(nutrient)) continue
                n.num(key)?.let { values[nutrient] = it * factor }
            }
            if (!values.containsKey(Nutrient.ENERGY)) {
                (n.num("energy-kj_100g") ?: n.num("energy_100g"))?.let { values[Nutrient.ENERGY] = kjToKcal(it) }
            }
        }
        return OffProduct(
            barcode = code,
            name = name.trim(),
            brand = ((p["brands"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.content ?: p.s("brands")?.split(',')?.firstOrNull())
                ?.trim()?.substringAfter("xx:")?.takeIf { it.isNotBlank() },
            per100g = Nutrients(values),
            servingGrams = p.num("serving_quantity")?.takeIf { it > 0 },
            servingLabel = p.s("serving_size"),
            packageGrams = p.num("product_quantity")?.takeIf { it > 0 },
            soldIn = (p["countries_tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content },
            localName = p.s("product_name_$country") != null,
            scans = p.num("unique_scans_n")?.toInt(),
        )
    }

    /** Ranking facts for a hit; [per100g] may be the user's corrected values of the same product. */
    fun facts(p: OffProduct, country: String, per100g: Nutrients = p.per100g) = OffRanking.Facts(
        p.barcode, p.name, p.brand, per100g, soldHere = OffRanking.countryTag(country)?.let { it in p.soldIn } ?: false,
        localName = p.localName, scans = p.scans,
    )

    private fun JsonObject.s(k: String): String? = (this[k] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonElement)?.let { e ->
        (e as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.replace(',', '.').toDoubleOrNull() }
    }
}
