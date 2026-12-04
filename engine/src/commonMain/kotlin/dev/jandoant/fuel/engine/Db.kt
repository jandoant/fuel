package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.domain.EntryKind
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.GarminDay
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.Measurement
import dev.jandoant.fuel.core.domain.MeasurementType
import dev.jandoant.fuel.core.domain.Phase
import dev.jandoant.fuel.core.domain.PlanEntry
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.domain.PortionKey
import dev.jandoant.fuel.core.domain.RecipeTag
import dev.jandoant.fuel.core.domain.RecipeTemplate
import dev.jandoant.fuel.core.food.BuiltInFoods
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.UnitSource
import dev.jandoant.fuel.core.sync.Ids
import dev.jandoant.fuel.core.time.epochDay
import dev.jandoant.fuel.core.time.minusDays
import dev.jandoant.fuel.core.time.toEpochDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt
import kotlin.time.Instant

/** A food at an amount before it is stored (add sheet, recipe editor). */
@Serializable
data class PortionDraft(val foodId: String, val unitId: String, val amount: Double)

/** A serving unit as the editor sends it. */
@Serializable
data class UnitEdit(val id: String? = null, val name: String, val grams: Double, val step: Double? = null, val min: Double? = null, val max: Double? = null)

/**
 * Every synced row the browser knows, keyed by table and id (tombstones included, so an older copy cannot come
 * back), plus the domain view the screens use. Immutable: [apply] returns a new [Db].
 * The mapping and every change mirror the phone's repositories (core-data FoodRepository / PlanRepository /
 * RecipeRepository / ModelRepository), so a row written here looks exactly like one the phone writes.
 */
class Db(val tables: Map<String, Map<String, Row>> = emptyMap()) {

    fun row(tbl: String, id: String): Row? = tables[tbl]?.get(id)
    fun live(tbl: String): List<Row> = tables[tbl]?.values?.filter { !it.deleted }.orEmpty()
    private fun liveRow(tbl: String, id: String): Row? = row(tbl, id)?.takeIf { !it.deleted }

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

    val rowCount: Int get() = tables.values.sumOf { t -> t.values.count { !it.deleted } }
    val maxStamp: Long by lazy { tables.values.maxOfOrNull { t -> t.values.maxOfOrNull { it.updatedAt } ?: 0L } ?: 0L }

    // --- Domain view ---------------------------------------------------------------------------------------------

    /**
     * Every food including hidden ones: entries and recipes resolve their foods here. Built-in basic foods that were
     * never used are in it too (decision #62), so they can be looked at and weighed before a row exists; their rows
     * are written when they are first used ([builtInDrafts]).
     */
    val catalog: Map<String, Food> by lazy {
        val units = live(Tables.UNIT).groupBy { it.data.str("foodId").orEmpty() }
        BUILT_IN_CATALOG + live(Tables.FOOD).associate { r -> r.id to foodOf(r, units[r.id].orEmpty()) }
    }

    /** Hidden from lists; an unknown id counts as hidden, an unused built-in food does not. */
    fun isHidden(foodId: String): Boolean =
        liveRow(Tables.FOOD, foodId)?.data?.bool("hidden") ?: !BuiltInFoods.isBuiltInId(foodId)

    /** A built-in food that is stored and not hidden (it shows up in the user's own lists then). */
    fun isStoredVisible(foodId: String): Boolean = liveRow(Tables.FOOD, foodId)?.data?.bool("hidden") == false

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

    fun recipe(id: String): RecipeTemplate? = recipes.firstOrNull { it.id == id }

    /** All slots incl. the disabled Extra slot (sections show it on days that have entries in it). */
    val allSlots: List<MealSlot> by lazy {
        val stored = live(Tables.SLOT).map { r ->
            MealSlot(r.id, r.data.str("name").orEmpty(), r.data.int("displayOrder") ?: 0, r.data.bool("enabled"), r.data.bool("isExtra"))
        }
        val byId = stored.associateBy { it.id }
        (MealSlot.DEFAULTS.map { byId[it.id] ?: it } + stored.filter { s -> MealSlot.DEFAULTS.none { it.id == s.id } }).sortedBy { it.order }
    }

    val slots: List<MealSlot> get() = allSlots.filter { it.enabled }

    private val entriesByDay: Map<Long, List<Row>> by lazy { live(Tables.ENTRY).groupBy { it.data.long("date") ?: Long.MIN_VALUE } }
    private val ingredientsByEntry: Map<String, List<Row>> by lazy { live(Tables.ENTRY_INGREDIENT).groupBy { it.data.str("entryId").orEmpty() } }

    fun entries(date: LocalDate): List<PlanEntry> =
        entriesByDay[date.toEpochDay()].orEmpty().map(::entryOf).sortedWith(compareBy({ it.slotId }, { it.sortOrder }))

    val allEntries: List<PlanEntry> by lazy { live(Tables.ENTRY).map(::entryOf) }

    fun entry(id: String): PlanEntry? = liveRow(Tables.ENTRY, id)?.let(::entryOf)

    /** Days that have at least one entry, as epoch days. */
    val entryDays: Set<Long> get() = entriesByDay.keys

    val measurements: List<Measurement> by lazy {
        live(Tables.MEASUREMENT).mapNotNull { r ->
            val d = r.data
            val type = MeasurementType.entries.firstOrNull { it.name == d.str("type") } ?: return@mapNotNull null
            Measurement(Instant.fromEpochMilliseconds(d.long("time") ?: return@mapNotNull null), type, d.dbl("value") ?: return@mapNotNull null, d.str("origin").orEmpty())
        }.sortedBy { it.time }
    }

    val garmin: List<GarminDay> by lazy {
        live(Tables.GARMIN).mapNotNull { r ->
            val d = r.data
            val day = d.long("date") ?: r.id.toLongOrNull() ?: return@mapNotNull null
            GarminDay(epochDay(day), d.dbl("totalKcal") ?: 0.0, d.dbl("activeKcal") ?: 0.0, d.str("origin").orEmpty())
        }.sortedBy { it.date }
    }

    val phases: List<Phase> by lazy {
        live(Tables.PHASE).map { r ->
            val d = r.data
            Phase(
                r.id, d.str("name").orEmpty(), epochDay(d.long("startDate") ?: 0), d.long("endDate")?.let { epochDay(it) },
                d.dbl("startingMaintenance") ?: 2500.0, d.bool("scaleHistoryOnly"),
            )
        }.sortedBy { it.startDate }
    }

    val settings: WebSettings by lazy { liveRow(Tables.SETTING, WebSettings.ROW_ID)?.let { WebSettings.fromRow(it.data) } ?: WebSettings() }
    val hasSettingsRow: Boolean get() = liveRow(Tables.SETTING, WebSettings.ROW_ID) != null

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

    /**
     * Foods ever added to a day, most recent first, each with the unit and amount it was last added with (the
     * phone's "Recent" tab). Entry-ingredient ids are UUIDv7, so the largest id is the latest addition.
     */
    val lastAdded: List<Portion> by lazy {
        live(Tables.ENTRY_INGREDIENT).groupBy { it.data.str("foodId").orEmpty() }
            .mapNotNull { (foodId, rows) ->
                val food = catalog[foodId]?.takeIf { !isHidden(foodId) } ?: return@mapNotNull null
                val last = rows.maxBy { it.id }
                last.id to Portion(last.id, food, food.unit(last.data.str("unitId").orEmpty()), last.data.dbl("amount") ?: 0.0)
            }
            .sortedByDescending { it.first }.map { it.second }
    }

    // --- Plan changes (each returns the rows to write; the caller stamps and pushes them) ------------------------

    fun addSingle(date: LocalDate, slotId: String, p: PortionDraft, eaten: Boolean, now: Long): Change {
        val food = catalog[p.foodId] ?: return Change.error("Unknown food")
        val unit = food.unit(p.unitId)
        val entryId = Ids.newId(now)
        return Change(listOf(
            Draft(Tables.ENTRY, entryId, columns(
                "id" to entryId, "date" to date.toEpochDay(), "slotId" to slotId, "kind" to EntryKind.SINGLE.name,
                "name" to food.name, "templateId" to null, "eaten" to eaten, "sortOrder" to nextSortOrder(date, slotId),
                "templateSnapshotJson" to null, "updatedAt" to now, "estimate" to false,
            )),
            ingredient(entryId, food.id, unit.id, Amounts.clamp(p.amount, unit), 0, now + 1),
        ) + touch(listOf(food.id), now), entryId)
    }

    /**
     * Plans a recipe: the entry gets its **own copy** of the ingredients ([portions], possibly adjusted in the add
     * sheet; the template's otherwise). The template itself is never touched (hard rule).
     */
    fun addRecipe(date: LocalDate, slotId: String, templateId: String, portions: List<PortionDraft>?, eaten: Boolean, now: Long): Change {
        val template = recipe(templateId) ?: return Change.error("Unknown recipe")
        val parts = portions ?: template.ingredients.map { PortionDraft(it.food.id, it.unit.id, it.amount) }
        val entryId = Ids.newId(now)
        val entry = Draft(Tables.ENTRY, entryId, columns(
            "id" to entryId, "date" to date.toEpochDay(), "slotId" to slotId, "kind" to EntryKind.RECIPE.name,
            "name" to template.name, "templateId" to template.id, "eaten" to eaten, "sortOrder" to nextSortOrder(date, slotId),
            "templateSnapshotJson" to encodeKeys(template.ingredients.map { it.key }), "updatedAt" to now, "estimate" to false,
        ))
        val ingredients = parts.mapIndexed { i, p -> ingredient(entryId, p.foodId, p.unitId, clampFor(p), i, now + 1 + i) }
        return Change(listOf(entry) + ingredients + touch(parts.map { it.foodId }, now), entryId)
    }

    fun setEaten(entryId: String, eaten: Boolean, now: Long): Change = editEntry(entryId) { it.with("eaten" to eaten, "updatedAt" to now) }

    /** Sets or clears the "Uncertain" tag (decision #43). */
    fun setEstimate(entryId: String, estimate: Boolean, now: Long): Change = editEntry(entryId) { it.with("estimate" to estimate, "updatedAt" to now) }

    private fun editEntry(entryId: String, f: (JsonObject) -> JsonObject): Change {
        val r = liveRow(Tables.ENTRY, entryId) ?: return Change.error("This entry no longer exists")
        return Change(listOf(Draft(Tables.ENTRY, entryId, f(r.data))), entryId)
    }

    /** Changes one ingredient's unit and amount (clamped to the unit's range, as on the phone). */
    fun updatePortion(entryId: String, ingredientId: String, unitId: String, amount: Double, now: Long): Change {
        val e = liveRow(Tables.ENTRY, entryId) ?: return Change.error("This entry no longer exists")
        val i = liveRow(Tables.ENTRY_INGREDIENT, ingredientId) ?: return Change.error("This ingredient no longer exists")
        val food = catalog[i.data.str("foodId")] ?: return Change.error("Unknown food")
        val unit = food.unit(unitId)
        return Change(listOf(
            Draft(Tables.ENTRY_INGREDIENT, ingredientId, i.data.with("unitId" to unit.id, "amount" to Amounts.clamp(amount, unit))),
            Draft(Tables.ENTRY, entryId, e.data.with("updatedAt" to now)),
        ), entryId)
    }

    fun addIngredient(entryId: String, p: PortionDraft, now: Long): Change {
        val e = liveRow(Tables.ENTRY, entryId) ?: return Change.error("This entry no longer exists")
        val order = (ingredientsByEntry[entryId].orEmpty().maxOfOrNull { it.data.int("sortOrder") ?: 0 } ?: -1) + 1
        return Change(listOf(
            ingredient(entryId, p.foodId, p.unitId, clampFor(p), order, now),
            Draft(Tables.ENTRY, entryId, e.data.with("updatedAt" to now)),
        ) + touch(listOf(p.foodId), now), entryId)
    }

    /** Removing the last ingredient deletes the entry (as on the phone). */
    fun removeIngredient(entryId: String, ingredientId: String, now: Long): Change {
        val e = liveRow(Tables.ENTRY, entryId) ?: return Change.error("This entry no longer exists")
        val remaining = ingredientsByEntry[entryId].orEmpty().filter { it.id != ingredientId }
        if (remaining.isEmpty()) return deleteEntry(entryId)
        return Change(listOf(Draft(Tables.ENTRY_INGREDIENT, ingredientId, null), Draft(Tables.ENTRY, entryId, e.data.with("updatedAt" to now))), entryId)
    }

    /** Deletes an entry and its ingredients (the phone's foreign key cascade does the same and sends tombstones). */
    fun deleteEntry(entryId: String): Change =
        Change(listOf(Draft(Tables.ENTRY, entryId, null)) + ingredientsByEntry[entryId].orEmpty().map { Draft(Tables.ENTRY_INGREDIENT, it.id, null) })

    fun deleteEntries(ids: List<String>): Change = Change(ids.flatMap { deleteEntry(it).drafts })

    /** The current rows of entries and their ingredients, written back as they are for Undo after a delete. */
    fun snapshotEntries(ids: List<String>): Change = Change(ids.flatMap { id ->
        listOfNotNull(liveRow(Tables.ENTRY, id)?.let { Draft(Tables.ENTRY, id, it.data) }) +
            ingredientsByEntry[id].orEmpty().map { Draft(Tables.ENTRY_INGREDIENT, it.id, it.data) }
    })

    fun moveEntry(entryId: String, date: LocalDate, slotId: String, now: Long): Change =
        editEntry(entryId) { it.with("date" to date.toEpochDay(), "slotId" to slotId, "sortOrder" to nextSortOrder(date, slotId), "updatedAt" to now) }

    /**
     * Copies entries to [toDate] as new, planned (not eaten) entries with their own ingredient copies. They keep
     * their meal slot unless [toSlot] is given. [Change.ids] are the new entries (for Undo).
     */
    /**
     * Copies entries as new entries with their own ingredient copies. For a single entry, [portions] replaces the
     * copied amounts (the copy preview, decision #65; amounts of 0 are left out) and [eaten] can log it at once.
     */
    fun copyEntries(entryIds: List<String>, toDate: LocalDate, toSlot: String?, now: Long, portions: List<PortionDraft>? = null, eaten: Boolean = false): Change {
        val override = portions?.takeIf { entryIds.size == 1 }?.filter { it.amount > 0 }
        if (override != null && override.isEmpty()) return Change.error("Nothing left to copy")
        val drafts = mutableListOf<Draft>()
        val ids = mutableListOf<String>()
        val nextOrder = mutableMapOf<String, Int>()
        var t = now
        for (e in entryIds.mapNotNull { entry(it) }) {
            val slot = toSlot ?: e.slotId
            val order = nextOrder[slot] ?: nextSortOrder(toDate, slot)
            nextOrder[slot] = order + 1
            val id = Ids.newId(t++)
            ids += id
            drafts += Draft(Tables.ENTRY, id, columns(
                "id" to id, "date" to toDate.toEpochDay(), "slotId" to slot, "kind" to e.kind.name, "name" to e.name,
                "templateId" to e.templateId, "eaten" to (eaten && override != null), "sortOrder" to order,
                "templateSnapshotJson" to e.templateSnapshot?.let { encodeKeys(it) }, "updatedAt" to now, "estimate" to e.estimate,
            ))
            if (override != null) override.forEachIndexed { i, p -> drafts += ingredient(id, p.foodId, p.unitId, p.amount, i, t++) }
            else e.portions.forEachIndexed { i, p -> drafts += ingredient(id, p.food.id, p.unit.id, p.amount, i, t++) }
        }
        return Change(drafts, ids.firstOrNull(), ids)
    }

    /**
     * "Save changes to template…": the template takes this entry's ingredients. Other planned entries keep their
     * own copies. This entry's snapshot is refreshed so it no longer shows "edited".
     */
    fun saveEntryToTemplate(entryId: String, now: Long): Change {
        val e = entry(entryId) ?: return Change.error("This entry no longer exists")
        val templateId = e.templateId ?: return Change.error("This entry is not a recipe")
        if (liveRow(Tables.RECIPE, templateId) == null) return Change.error("The recipe template was deleted")
        val drafts = replaceRecipeIngredients(templateId, e.portions.map { PortionDraft(it.food.id, it.unit.id, it.amount) }, now).toMutableList()
        val r = liveRow(Tables.ENTRY, entryId)!!
        drafts += Draft(Tables.ENTRY, entryId, r.data.with("templateSnapshotJson" to encodeKeys(e.portions.map { it.key }), "updatedAt" to now))
        return Change(drafts, templateId)
    }

    // --- Foods ---------------------------------------------------------------------------------------------------

    /** A new own food with the gram unit plus [units]; the first extra unit is the default (as on the phone). */
    fun createFood(name: String, brand: String?, per100g: Nutrients, units: List<UnitEdit>, now: Long, verified: Boolean = false): Change {
        if (name.isBlank()) return Change.error("Give the food a name")
        val foodId = Ids.newId(now)
        val food = Draft(Tables.FOOD, foodId, columns(
            "id" to foodId, "name" to name.trim(), "brand" to brand?.trim()?.ifBlank { null }, "barcode" to null,
            "source" to FoodSource.CUSTOM.name, "nutrientsJson" to encodeNutrients(per100g), "overridesJson" to "{}",
            "favourite" to false, "createdAt" to now, "lastUsedAt" to null, "hidden" to false, "verified" to verified,
        ))
        val extra = units.filter { it.name.isNotBlank() && it.grams > 0 && !(it.grams == 1.0 && it.name.trim() == "g") }
        val drafts = mutableListOf(food, unitDraft(Ids.newId(now + 1), foodId, "g", 1.0, 10.0, 1.0, 2000.0, extra.isEmpty(), UnitSource.BUILT_IN, 0))
        extra.forEachIndexed { i, u ->
            val step = u.step ?: Amounts.suggestedStep(u.grams)
            drafts += unitDraft(Ids.newId(now + 2 + i), foodId, u.name.trim(), u.grams, step, u.min ?: step, u.max, i == 0, UnitSource.USER, i + 1)
        }
        return Change(drafts, foodId)
    }

    /**
     * Own foods change directly; Open Food Facts values stay as they came and edits become local overrides.
     * [verified] null leaves the flag as it is: a verified food stays verified when edited (decision #63).
     */
    fun updateFood(foodId: String, name: String, brand: String?, per100g: Nutrients, verified: Boolean? = null): Change {
        val r = liveRow(Tables.FOOD, foodId) ?: return Change.error("Unknown food")
        val custom = r.data.str("source") == FoodSource.CUSTOM.name
        var data = if (custom) r.data.with("name" to name.trim().ifBlank { r.data.str("name") }, "brand" to brand?.trim()?.ifBlank { null }, "nutrientsJson" to encodeNutrients(per100g))
        else r.data.with("overridesJson" to encodeNutrients(diff(decodeNutrients(r.data.str("nutrientsJson")), per100g)))
        if (verified != null && r.data.str("source") != FoodSource.BUILT_IN.name) data = data.with("verified" to verified)
        return Change(listOf(Draft(Tables.FOOD, foodId, data)), foodId)
    }

    /** The user checked the values and marks the food as verified, or takes it back (decision #63). */
    fun setVerified(foodId: String, verified: Boolean): Change {
        val r = liveRow(Tables.FOOD, foodId) ?: return Change.error("Unknown food")
        if (r.data.str("source") == FoodSource.BUILT_IN.name) return Change.error("Built-in foods are verified already")
        return Change(listOf(Draft(Tables.FOOD, foodId, r.data.with("verified" to verified))), foodId)
    }

    fun setFavourite(foodId: String, favourite: Boolean): Change {
        val r = liveRow(Tables.FOOD, foodId) ?: return Change.error("Unknown food")
        return Change(listOf(Draft(Tables.FOOD, foodId, r.data.with("favourite" to favourite))), foodId)
    }

    /** Hides a food (it stays for entries and recipes that use it), like the phone's delete. */
    fun hideFood(foodId: String): Change {
        val r = liveRow(Tables.FOOD, foodId) ?: return Change.error("Unknown food")
        return Change(listOf(Draft(Tables.FOOD, foodId, r.data.with("hidden" to true, "favourite" to false))), foodId)
    }

    fun addUnit(foodId: String, name: String, grams: Double, now: Long): Change {
        if (liveRow(Tables.FOOD, foodId) == null) return Change.error("Unknown food")
        if (grams <= 0) return Change.error("A unit needs a weight in grams")
        val order = (live(Tables.UNIT).filter { it.data.str("foodId") == foodId }.maxOfOrNull { it.data.int("sortOrder") ?: 0 } ?: -1) + 1
        val step = Amounts.suggestedStep(grams)
        val id = Ids.newId(now)
        return Change(listOf(unitDraft(id, foodId, name.trim().ifBlank { "unit" }, grams, step, step, null, false, UnitSource.USER, order)), id)
    }

    /** Saves edits; the gram unit keeps its name and weight (only step and range are editable). */
    fun updateUnit(foodId: String, edit: UnitEdit): Change {
        val r = edit.id?.let { liveRow(Tables.UNIT, it) }?.takeIf { it.data.str("foodId") == foodId } ?: return Change.error("Unknown unit")
        val locked = r.data.str("source") == UnitSource.BUILT_IN.name
        val min = (edit.min ?: r.data.dbl("min") ?: 0.0).coerceAtLeast(0.0)
        val max = edit.max?.coerceAtLeast(min)
        return Change(listOf(Draft(Tables.UNIT, r.id, r.data.with(
            "name" to if (locked) r.data.str("name") else edit.name.trim().ifBlank { r.data.str("name") },
            "grams" to if (locked) r.data.dbl("grams") else edit.grams.coerceAtLeast(0.01),
            "step" to (edit.step ?: r.data.dbl("step") ?: 1.0).coerceAtLeast(0.01),
            "min" to min,
            "max" to max,
        ))), r.id)
    }

    fun setDefaultUnit(foodId: String, unitId: String): Change {
        val units = live(Tables.UNIT).filter { it.data.str("foodId") == foodId }
        if (units.none { it.id == unitId }) return Change.error("Unknown unit")
        return Change(units.filter { it.data.bool("isDefault") != (it.id == unitId) }.map { Draft(Tables.UNIT, it.id, it.data.with("isDefault" to (it.id == unitId))) }, unitId)
    }

    /** Refused for the gram unit and for units still used by entries or recipes (as on the phone). */
    fun removeUnit(foodId: String, unitId: String): Change {
        val units = live(Tables.UNIT).filter { it.data.str("foodId") == foodId }
        val r = units.firstOrNull { it.id == unitId } ?: return Change.error("Unknown unit")
        if (r.data.str("source") == UnitSource.BUILT_IN.name) return Change.error("The gram unit can't be removed")
        val used = live(Tables.ENTRY_INGREDIENT).any { it.data.str("unitId") == unitId } || live(Tables.RECIPE_INGREDIENT).any { it.data.str("unitId") == unitId }
        if (used) return Change.error("This unit is used by planned entries or recipes")
        val drafts = mutableListOf(Draft(Tables.UNIT, unitId, null))
        if (r.data.bool("isDefault")) units.firstOrNull { it.data.str("source") == UnitSource.BUILT_IN.name }?.let { g ->
            drafts += Draft(Tables.UNIT, g.id, g.data.with("isDefault" to true))
        }
        return Change(drafts)
    }

    /**
     * Caches an Open Food Facts product (or refreshes the cached one with the same barcode: source values change,
     * local overrides and units stay), like the phone's FoodRepository.store.
     */
    fun storeOffProduct(p: OffProduct, now: Long): Change {
        val existing = live(Tables.FOOD).firstOrNull { it.data.str("barcode") == p.barcode }
        if (existing != null) {
            return Change(listOf(Draft(Tables.FOOD, existing.id, existing.data.with(
                "name" to p.name, "brand" to p.brand, "nutrientsJson" to encodeNutrients(p.per100g), "hidden" to false,
            ))), existing.id)
        }
        val foodId = Ids.newId(now)
        val drafts = mutableListOf(Draft(Tables.FOOD, foodId, columns(
            "id" to foodId, "name" to p.name, "brand" to p.brand, "barcode" to p.barcode, "source" to FoodSource.OPEN_FOOD_FACTS.name,
            "nutrientsJson" to encodeNutrients(p.per100g), "overridesJson" to "{}", "favourite" to false, "createdAt" to now,
            "lastUsedAt" to null, "hidden" to false, "verified" to false,
        )))
        drafts += unitDraft(Ids.newId(now + 1), foodId, "g", 1.0, 10.0, 1.0, 2000.0, p.servingGrams == null, UnitSource.BUILT_IN, 0)
        var order = 1
        p.servingGrams?.let { g ->
            drafts += unitDraft(Ids.newId(now + 2), foodId, "serving (${g.roundToInt()} g)", g, 0.5, 0.5, 10.0, true, UnitSource.OPEN_FOOD_FACTS, order++)
        }
        p.packageGrams?.let { g ->
            if (g != p.servingGrams && g > 1) {
                drafts += unitDraft(Ids.newId(now + 3), foodId, "package (${g.roundToInt()} g)", g, 0.25, 0.25, 4.0, false, UnitSource.OPEN_FOOD_FACTS, order)
            }
        }
        return Change(drafts, foodId)
    }

    /**
     * Rows that make the built-in food [foodId] a real food (decision #62): the food with its USDA values and its
     * units, all with fixed ids so every device writes the same rows. A stored but hidden one is shown again when
     * [unhide] is set (the user picked it from search). Empty for any other food.
     */
    fun builtInDrafts(foodId: String, now: Long, unhide: Boolean): List<Draft> {
        val b = BuiltInFoods.byFoodId(foodId) ?: return emptyList()
        liveRow(Tables.FOOD, foodId)?.let { r ->
            return if (unhide && r.data.bool("hidden")) listOf(Draft(Tables.FOOD, foodId, r.data.with("hidden" to false))) else emptyList()
        }
        val food = Draft(Tables.FOOD, foodId, columns(
            "id" to foodId, "name" to b.name, "brand" to null, "barcode" to null, "source" to FoodSource.BUILT_IN.name,
            "nutrientsJson" to encodeNutrients(b.per100g), "overridesJson" to "{}", "favourite" to false, "createdAt" to now,
            "lastUsedAt" to null, "hidden" to false, "verified" to false,
        ))
        return listOf(food) + b.units.mapIndexed { i, u ->
            unitDraft(u.id, foodId, u.name, u.grams, u.step, u.min, u.max, u.isDefault, u.source, i)
        }
    }

    // --- Recipes -------------------------------------------------------------------------------------------------

    fun createRecipe(name: String, tags: Set<RecipeTag>, portions: List<PortionDraft>, now: Long): Change {
        val id = Ids.newId(now)
        val drafts = mutableListOf(Draft(Tables.RECIPE, id, columns(
            "id" to id, "name" to name.trim().ifBlank { "New recipe" }, "tags" to tags.joinToString(",") { it.name },
            "favourite" to false, "createdAt" to now,
        )))
        portions.forEachIndexed { i, p -> drafts += recipeIngredient(id, p, i, now + 1 + i) }
        return Change(drafts + touch(portions.map { it.foodId }, now), id)
    }

    fun updateRecipe(id: String, name: String?, tags: Set<RecipeTag>?, favourite: Boolean?): Change {
        val r = liveRow(Tables.RECIPE, id) ?: return Change.error("Unknown recipe")
        return Change(listOf(Draft(Tables.RECIPE, id, r.data.with(
            "name" to (name?.trim()?.ifBlank { null } ?: r.data.str("name")),
            "tags" to (tags?.joinToString(",") { it.name } ?: r.data.str("tags").orEmpty()),
            "favourite" to (favourite ?: r.data.bool("favourite")),
        ))), id)
    }

    fun setRecipeIngredients(id: String, portions: List<PortionDraft>, now: Long): Change {
        if (liveRow(Tables.RECIPE, id) == null) return Change.error("Unknown recipe")
        return Change(replaceRecipeIngredients(id, portions, now) + touch(portions.map { it.foodId }, now), id)
    }

    /** Deleting a template keeps planned entries (they own their ingredients; templateId stays as a dead reference). */
    fun deleteRecipe(id: String): Change =
        Change(listOf(Draft(Tables.RECIPE, id, null)) + live(Tables.RECIPE_INGREDIENT).filter { it.data.str("recipeId") == id }.map { Draft(Tables.RECIPE_INGREDIENT, it.id, null) })

    /** Rows of the recipe are updated in place where possible, so two devices editing a recipe don't duplicate rows. */
    private fun replaceRecipeIngredients(recipeId: String, portions: List<PortionDraft>, now: Long): List<Draft> {
        val current = live(Tables.RECIPE_INGREDIENT).filter { it.data.str("recipeId") == recipeId }.sortedBy { it.data.int("sortOrder") ?: 0 }
        val out = mutableListOf<Draft>()
        portions.forEachIndexed { i, p ->
            val existing = current.getOrNull(i)
            out += if (existing != null) Draft(Tables.RECIPE_INGREDIENT, existing.id, existing.data.with(
                "foodId" to p.foodId, "unitId" to p.unitId, "amount" to clampFor(p), "sortOrder" to i,
            )) else recipeIngredient(recipeId, p, i, now + 1 + i)
        }
        current.drop(portions.size).forEach { out += Draft(Tables.RECIPE_INGREDIENT, it.id, null) }
        return out
    }

    private fun recipeIngredient(recipeId: String, p: PortionDraft, order: Int, idTime: Long): Draft {
        val id = Ids.newId(idTime)
        return Draft(Tables.RECIPE_INGREDIENT, id, columns(
            "id" to id, "recipeId" to recipeId, "foodId" to p.foodId, "unitId" to p.unitId, "amount" to clampFor(p), "sortOrder" to order,
        ))
    }

    // --- Settings, phases, meal slots ------------------------------------------------------------------------------

    fun saveSettings(s: WebSettings): Change = Change(listOf(Draft(Tables.SETTING, WebSettings.ROW_ID, s.toRow())))

    fun setPhaseStart(phaseId: String, start: LocalDate, today: LocalDate): Change {
        val r = liveRow(Tables.PHASE, phaseId) ?: return Change.error("Unknown phase")
        return Change(listOf(Draft(Tables.PHASE, phaseId, r.data.with("startDate" to minOf(start, today).toEpochDay()))), phaseId)
    }

    fun setStartingMaintenance(phaseId: String, kcal: Double): Change {
        val r = liveRow(Tables.PHASE, phaseId) ?: return Change.error("Unknown phase")
        return Change(listOf(Draft(Tables.PHASE, phaseId, r.data.with("startingMaintenance" to kcal.coerceIn(1000.0, 6000.0)))), phaseId)
    }

    /** "Start fresh from today": closes the open phase(s) and opens a new one. Nothing is deleted. */
    fun startFresh(today: LocalDate, startingMaintenance: Double, now: Long): Change {
        val tracking = live(Tables.PHASE).filter { !it.data.bool("scaleHistoryOnly") }
        val drafts = tracking.filter { it.data.long("endDate") == null }
            .map { Draft(Tables.PHASE, it.id, it.data.with("endDate" to today.minusDays(1).toEpochDay())) }.toMutableList()
        val id = Ids.newId(now)
        drafts += Draft(Tables.PHASE, id, columns(
            "id" to id, "name" to "Phase ${tracking.size + 1}", "startDate" to today.toEpochDay(), "endDate" to null,
            "startingMaintenance" to startingMaintenance.coerceIn(1000.0, 6000.0), "scaleHistoryOnly" to false,
        ))
        return Change(drafts, id)
    }

    /** Optional Extra slot: on/off, name and position (placed after [afterSlotId]; null = before Breakfast). */
    fun configureExtraSlot(enabled: Boolean, name: String, afterSlotId: String?): Change {
        val extra = allSlots.firstOrNull { it.isExtra } ?: MealSlot.DEFAULTS.first { it.isExtra }
        val existing = liveRow(Tables.SLOT, extra.id)?.data ?: JsonObject(emptyMap())
        return Change(listOf(Draft(Tables.SLOT, extra.id, existing.with(
            "id" to extra.id, "name" to name.trim().ifBlank { "Extra" }, "displayOrder" to MealSlot.extraOrderAfter(afterSlotId),
            "enabled" to enabled, "isExtra" to true,
        ))), extra.id)
    }

    // --- Helpers -------------------------------------------------------------------------------------------------

    private fun clampFor(p: PortionDraft): Double = catalog[p.foodId]?.let { Amounts.clamp(p.amount, it.unit(p.unitId)) } ?: p.amount

    private fun touch(foodIds: Collection<String>, now: Long): List<Draft> = foodIds.distinct().mapNotNull { id ->
        liveRow(Tables.FOOD, id)?.let { Draft(Tables.FOOD, id, it.data.with("lastUsedAt" to now)) }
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
        private val BUILT_IN_CATALOG: Map<String, Food> by lazy { BuiltInFoods.all.associate { it.foodId to it.toFood() } }

        fun foodOf(r: Row, units: List<Row>): Food {
            val d = r.data
            return Food(
                id = r.id,
                name = d.str("name").orEmpty(),
                brand = d.str("brand"),
                barcode = d.str("barcode"),
                source = FoodSource.of(d.str("source")),
                sourcePer100g = decodeNutrients(d.str("nutrientsJson")),
                overrides = decodeNutrients(d.str("overridesJson")),
                favourite = d.bool("favourite"),
                units = units.filter { !it.deleted }.sortedBy { it.data.int("sortOrder") ?: 0 }.map(::unitOf)
                    .ifEmpty { listOf(ServingUnit.grams(isDefault = true)) },
                lastUsed = d.long("lastUsedAt")?.let { Instant.fromEpochMilliseconds(it) },
                createdAt = d.long("createdAt")?.let { Instant.fromEpochMilliseconds(it) },
                verified = d.bool("verified"),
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
data class Draft(val tbl: String, val id: String, val data: JsonObject?)

/** The rows a change writes, the id of what it created or changed, and a readable error if it was refused. */
data class Change(val drafts: List<Draft>, val id: String? = null, val ids: List<String> = emptyList(), val error: String? = null) {
    companion object {
        fun error(message: String) = Change(emptyList(), error = message)
    }
}
