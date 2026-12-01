package dev.jandoant.fuel.web

import dev.jandoant.fuel.core.domain.EntryKind
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.domain.PortionKey
import dev.jandoant.fuel.core.domain.RecipeTag
import dev.jandoant.fuel.core.domain.RecipeTemplate
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.UnitSource
import dev.jandoant.fuel.core.sync.Ids
import dev.jandoant.fuel.core.time.epochDay
import dev.jandoant.fuel.core.time.toEpochDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * Every synced row the browser knows, keyed by table and id (tombstones included, so an older copy cannot come
 * back), plus the domain view the screens use. Immutable: [apply] returns a new [Db].
 * The mapping mirrors the phone's repositories (core-data FoodRepository / PlanRepository / RecipeRepository).
 */
class Db(val tables: Map<String, Map<String, Row>> = emptyMap()) {

    fun row(tbl: String, id: String): Row? = tables[tbl]?.get(id)
    fun live(tbl: String): List<Row> = tables[tbl]?.values?.filter { !it.deleted }.orEmpty()

    /** Rows newer than what is held replace it (last write wins). */
    fun apply(rows: Collection<Row>): Db {
        if (rows.isEmpty()) return this
        val out = tables.mapValues { it.value.toMutableMap() }.toMutableMap()
        for (r in rows) {
            val t = out.getOrPut(r.tbl) { mutableMapOf() }
            if (r.isNewerThan(t[r.id])) t[r.id] = r
        }
        return Db(out)
    }

    val maxStamp: Long by lazy { tables.values.maxOfOrNull { t -> t.values.maxOfOrNull { it.updatedAt } ?: 0L } ?: 0L }

    // --- Domain view ---------------------------------------------------------------------------------------------

    /** Every food including hidden ones: entries and recipes resolve their foods here. */
    val catalog: Map<String, Food> by lazy {
        val units = live(Tables.UNIT).groupBy { it.data.str("foodId").orEmpty() }
        live(Tables.FOOD).associate { r -> r.id to foodOf(r, units[r.id].orEmpty()) }
    }

    val visibleFoods: List<Food> by lazy {
        live(Tables.FOOD).filter { !it.data.bool("hidden") }.mapNotNull { catalog[it.id] }
            .sortedWith(compareByDescending<Food> { it.lastUsed ?: Instant.fromEpochMilliseconds(0) }.thenBy { it.name.lowercase() })
    }

    val recipes: List<RecipeTemplate> by lazy {
        val ingredients = live(Tables.RECIPE_INGREDIENT).groupBy { it.data.str("recipeId").orEmpty() }
        val usage = live(Tables.ENTRY).mapNotNull { it.data.str("templateId") }.groupingBy { it }.eachCount()
        live(Tables.RECIPE).map { r ->
            RecipeTemplate(
                id = r.id,
                name = r.data.str("name").orEmpty(),
                tags = r.data.str("tags").orEmpty().split(',').mapNotNull { t -> RecipeTag.entries.firstOrNull { it.name == t.trim() } }.toSet(),
                favourite = r.data.bool("favourite"),
                ingredients = portionsOf(ingredients[r.id].orEmpty()),
                usageCount = usage[r.id] ?: 0,
            )
        }.sortedBy { it.name.lowercase() }
    }

    val slots: List<MealSlot> by lazy {
        val stored = live(Tables.SLOT).map { r ->
            MealSlot(r.id, r.data.str("name").orEmpty(), r.data.int("displayOrder") ?: 0, r.data.bool("enabled"), r.data.bool("isExtra"))
        }
        val byId = stored.associateBy { it.id }
        (MealSlot.DEFAULTS.map { byId[it.id] ?: it } + stored.filter { s -> MealSlot.DEFAULTS.none { it.id == s.id } })
            .filter { it.enabled }.sortedBy { it.order }
    }

    private val entriesByDay: Map<Long, List<Row>> by lazy { live(Tables.ENTRY).groupBy { it.data.long("date") ?: Long.MIN_VALUE } }
    private val ingredientsByEntry: Map<String, List<Row>> by lazy { live(Tables.ENTRY_INGREDIENT).groupBy { it.data.str("entryId").orEmpty() } }

    fun entries(date: LocalDate): List<PlanEntry> =
        entriesByDay[date.toEpochDay()].orEmpty().map(::entryOf).sortedWith(compareBy({ it.slotId }, { it.sortOrder }))

    fun entry(id: String): PlanEntry? = row(Tables.ENTRY, id)?.takeIf { !it.deleted }?.let(::entryOf)

    private fun entryOf(r: Row): PlanEntry {
        val d = r.data
        return PlanEntry(
            id = r.id,
            date = epochDay(d.long("date") ?: 0),
            slotId = d.str("slotId").orEmpty(),
            kind = EntryKind.entries.firstOrNull { it.name == d.str("kind") } ?: EntryKind.SINGLE,
            name = d.str("name").orEmpty(),
            templateId = d.str("templateId"),
            portions = portionsOf(ingredientsByEntry[r.id].orEmpty()),
            eaten = d.bool("eaten"),
            sortOrder = d.int("sortOrder") ?: 0,
            templateSnapshot = d.str("templateSnapshotJson")?.let(::decodeKeys),
            estimate = d.bool("estimate"),
        )
    }

    private fun portionsOf(rows: List<Row>): List<Portion> =
        rows.sortedBy { it.data.int("sortOrder") ?: 0 }.mapNotNull { i ->
            val food = catalog[i.data.str("foodId")] ?: return@mapNotNull null
            Portion(i.id, food, food.unit(i.data.str("unitId").orEmpty()), i.data.dbl("amount") ?: 0.0)
        }

    // --- Changes (each returns the rows to write; the caller stamps and pushes them) ------------------------------

    fun addSingle(date: LocalDate, slotId: String, food: Food, unit: ServingUnit, amount: Double, eaten: Boolean, now: Long): List<Draft> {
        val entryId = Ids.newId(now)
        return listOf(
            Draft(Tables.ENTRY, entryId, columns(
                "id" to entryId, "date" to date.toEpochDay(), "slotId" to slotId, "kind" to EntryKind.SINGLE.name,
                "name" to food.name, "templateId" to null, "eaten" to eaten, "sortOrder" to nextSortOrder(date, slotId),
                "templateSnapshotJson" to null, "updatedAt" to now, "estimate" to false,
            )),
            ingredient(entryId, food.id, unit.id, Amounts.clamp(amount, unit), 0, now),
        ) + touch(listOf(food.id), now)
    }

    /** Plans a recipe as an independent copy of its ingredients; the template is never touched (hard rule). */
    fun addRecipe(date: LocalDate, slotId: String, template: RecipeTemplate, eaten: Boolean, now: Long): List<Draft> {
        val entryId = Ids.newId(now)
        val entry = Draft(Tables.ENTRY, entryId, columns(
            "id" to entryId, "date" to date.toEpochDay(), "slotId" to slotId, "kind" to EntryKind.RECIPE.name,
            "name" to template.name, "templateId" to template.id, "eaten" to eaten, "sortOrder" to nextSortOrder(date, slotId),
            "templateSnapshotJson" to encodeKeys(template.ingredients.map { it.key }), "updatedAt" to now, "estimate" to false,
        ))
        val ingredients = template.ingredients.mapIndexed { i, p -> ingredient(entryId, p.food.id, p.unit.id, p.amount, i, now + 1 + i) }
        return listOf(entry) + ingredients + touch(template.ingredients.map { it.food.id }, now)
    }

    fun setEaten(entryId: String, eaten: Boolean, now: Long): List<Draft> {
        val r = row(Tables.ENTRY, entryId)?.takeIf { !it.deleted } ?: return emptyList()
        return listOf(Draft(Tables.ENTRY, entryId, r.data.with("eaten" to eaten, "updatedAt" to now)))
    }

    /** Changes the amount of a single-food entry (clamped to the unit's range, as on the phone). */
    fun updatePortion(entryId: String, ingredientId: String, unit: ServingUnit, amount: Double, now: Long): List<Draft> {
        val e = row(Tables.ENTRY, entryId)?.takeIf { !it.deleted } ?: return emptyList()
        val i = row(Tables.ENTRY_INGREDIENT, ingredientId)?.takeIf { !it.deleted } ?: return emptyList()
        return listOf(
            Draft(Tables.ENTRY_INGREDIENT, ingredientId, i.data.with("unitId" to unit.id, "amount" to Amounts.clamp(amount, unit))),
            Draft(Tables.ENTRY, entryId, e.data.with("updatedAt" to now)),
        )
    }

    /** Deletes an entry and its ingredients (the phone's foreign key cascade does the same and sends tombstones). */
    fun deleteEntry(entryId: String): List<Draft> =
        listOf(Draft(Tables.ENTRY, entryId, null)) + ingredientsByEntry[entryId].orEmpty().map { Draft(Tables.ENTRY_INGREDIENT, it.id, null) }

    /** A new own food with the gram unit and, optionally, one serving unit (which then is the default). */
    fun createFood(name: String, brand: String?, per100g: Nutrients, serving: Pair<String, Double>?, now: Long): List<Draft> {
        val foodId = Ids.newId(now)
        val food = Draft(Tables.FOOD, foodId, columns(
            "id" to foodId, "name" to name.trim(), "brand" to brand?.trim()?.ifBlank { null }, "barcode" to null,
            "source" to FoodSource.CUSTOM.name, "nutrientsJson" to encodeNutrients(per100g), "overridesJson" to "{}",
            "favourite" to false, "createdAt" to now, "lastUsedAt" to null, "hidden" to false,
        ))
        val gramId = Ids.newId(now + 1)
        val units = mutableListOf(unitDraft(gramId, foodId, "g", 1.0, 10.0, 1.0, 2000.0, serving == null, UnitSource.BUILT_IN, 0))
        serving?.let { (unitName, grams) ->
            units += unitDraft(Ids.newId(now + 2), foodId, unitName.trim(), grams, 0.5, 0.5, 10.0, true, UnitSource.USER, 1)
        }
        return listOf(food) + units
    }

    fun updateFood(foodId: String, name: String, brand: String?, per100g: Nutrients): List<Draft> {
        val r = row(Tables.FOOD, foodId)?.takeIf { !it.deleted } ?: return emptyList()
        val custom = r.data.str("source") == FoodSource.CUSTOM.name
        // Open Food Facts values stay as they came; changes to those foods are local overrides ("fill in").
        val data = if (custom) r.data.with("name" to name.trim(), "brand" to brand?.trim()?.ifBlank { null }, "nutrientsJson" to encodeNutrients(per100g))
        else r.data.with("overridesJson" to encodeNutrients(diff(decodeNutrients(r.data.str("nutrientsJson")), per100g)))
        return listOf(Draft(Tables.FOOD, foodId, data))
    }

    fun setFavourite(foodId: String, favourite: Boolean): List<Draft> {
        val r = row(Tables.FOOD, foodId)?.takeIf { !it.deleted } ?: return emptyList()
        return listOf(Draft(Tables.FOOD, foodId, r.data.with("favourite" to favourite)))
    }

    /** Hides a food (it stays for entries and recipes that use it), like the phone's delete. */
    fun hideFood(foodId: String): List<Draft> {
        val r = row(Tables.FOOD, foodId)?.takeIf { !it.deleted } ?: return emptyList()
        return listOf(Draft(Tables.FOOD, foodId, r.data.with("hidden" to true, "favourite" to false)))
    }

    private fun touch(foodIds: Collection<String>, now: Long): List<Draft> = foodIds.distinct().mapNotNull { id ->
        row(Tables.FOOD, id)?.takeIf { !it.deleted }?.let { Draft(Tables.FOOD, id, it.data.with("lastUsedAt" to now)) }
    }

    private fun nextSortOrder(date: LocalDate, slotId: String): Int =
        (entriesByDay[date.toEpochDay()].orEmpty().filter { it.data.str("slotId") == slotId }.maxOfOrNull { it.data.int("sortOrder") ?: 0 } ?: -1) + 1

    private fun ingredient(entryId: String, foodId: String, unitId: String, amount: Double, order: Int, idTime: Long): Draft {
        val id = Ids.newId(idTime)
        return Draft(Tables.ENTRY_INGREDIENT, id, columns(
            "id" to id, "entryId" to entryId, "foodId" to foodId, "unitId" to unitId, "amount" to amount, "sortOrder" to order,
        ))
    }

    private fun unitDraft(id: String, foodId: String, name: String, grams: Double, step: Double, min: Double, max: Double?, isDefault: Boolean, source: UnitSource, order: Int) =
        Draft(Tables.UNIT, id, columns(
            "id" to id, "foodId" to foodId, "name" to name, "grams" to grams, "step" to step, "min" to min, "max" to max,
            "isDefault" to isDefault, "source" to source.name, "sortOrder" to order,
        ))

    companion object {
        fun foodOf(r: Row, units: List<Row>): Food {
            val d = r.data
            return Food(
                id = r.id,
                name = d.str("name").orEmpty(),
                brand = d.str("brand"),
                barcode = d.str("barcode"),
                source = FoodSource.entries.firstOrNull { it.name == d.str("source") } ?: FoodSource.CUSTOM,
                sourcePer100g = decodeNutrients(d.str("nutrientsJson")),
                overrides = decodeNutrients(d.str("overridesJson")),
                favourite = d.bool("favourite"),
                units = units.filter { !it.deleted }.sortedBy { it.data.int("sortOrder") ?: 0 }.map(::unitOf)
                    .ifEmpty { listOf(ServingUnit.grams(isDefault = true)) },
                lastUsed = d.long("lastUsedAt")?.let { Instant.fromEpochMilliseconds(it) },
                createdAt = d.long("createdAt")?.let { Instant.fromEpochMilliseconds(it) },
            )
        }

        fun unitOf(r: Row): ServingUnit {
            val d = r.data
            return ServingUnit(
                id = r.id,
                name = d.str("name").orEmpty(),
                grams = d.dbl("grams") ?: 1.0,
                step = d.dbl("step") ?: 1.0,
                min = d.dbl("min") ?: 0.0,
                max = d.dbl("max"),
                isDefault = d.bool("isDefault"),
                source = UnitSource.entries.firstOrNull { it.name == d.str("source") } ?: UnitSource.USER,
            )
        }

        private val nutrientMap = MapSerializer(String.serializer(), Double.serializer())

        /** Same format as the phone's DbJson: a map keyed by `Nutrient.name`; an absent key means unknown. */
        fun decodeNutrients(s: String?): Nutrients = if (s.isNullOrBlank()) Nutrients() else runCatching {
            Nutrients(LenientJson.decodeFromString(nutrientMap, s).mapNotNull { (k, v) -> Nutrient.fromKey(k)?.let { it to v } }.toMap())
        }.getOrElse { Nutrients() }

        fun encodeNutrients(n: Nutrients): String = WireJson.encodeToString(nutrientMap, n.values.mapKeys { it.key.name })

        /** Values in [edited] that differ from (or are missing in) [source]. */
        fun diff(source: Nutrients, edited: Nutrients): Nutrients =
            Nutrients(edited.values.filter { (k, v) -> source.values[k] != v })

        @Serializable
        private data class Key(val f: String, val u: String, val a: Double)

        private val keys = ListSerializer(Key.serializer())
        fun encodeKeys(k: List<PortionKey>): String = WireJson.encodeToString(keys, k.map { Key(it.foodId, it.unitId, it.amount) })
        fun decodeKeys(s: String): List<PortionKey>? = runCatching {
            LenientJson.decodeFromString(keys, s).map { PortionKey(Ids.normalize(it.f), Ids.normalize(it.u), it.a) }
        }.getOrNull()
    }
}

/** A change before it is stamped: [data] null means delete. */
data class Draft(val tbl: String, val id: String, val data: kotlinx.serialization.json.JsonObject?)
