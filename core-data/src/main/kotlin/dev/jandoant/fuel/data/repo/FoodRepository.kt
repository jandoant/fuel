package dev.jandoant.fuel.data.repo

import dev.jandoant.fuel.core.time.*
import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FoodSource
import dev.jandoant.fuel.core.domain.LocalFoodSearch
import dev.jandoant.fuel.core.food.BuiltInFoods
import dev.jandoant.fuel.core.domain.Portion
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ServingUnit
import dev.jandoant.fuel.core.model.UnitSource
import dev.jandoant.fuel.data.db.DbJson
import dev.jandoant.fuel.data.db.FoodEntity
import dev.jandoant.fuel.data.db.FuelDatabase
import dev.jandoant.fuel.data.db.ServingUnitEntity
import dev.jandoant.fuel.data.off.OffProduct
import dev.jandoant.fuel.data.off.OffResult
import dev.jandoant.fuel.data.off.OpenFoodFactsClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

fun ServingUnitEntity.toDomain() = ServingUnit(id, name, grams, step, min, max, isDefault, UnitSource.entries.firstOrNull { it.name == source } ?: UnitSource.USER)

fun FoodEntity.toDomain(units: List<ServingUnitEntity>) = Food(
    id = id,
    name = name,
    brand = brand,
    barcode = barcode,
    source = FoodSource.of(source),
    sourcePer100g = DbJson.decode(nutrientsJson),
    overrides = DbJson.decode(overridesJson),
    favourite = favourite,
    units = units.sortedBy { it.sortOrder }.map { it.toDomain() }.ifEmpty { listOf(ServingUnit.grams(isDefault = true)) },
    lastUsed = lastUsedAt?.let { kotlin.time.Instant.fromEpochMilliseconds(it) },
    createdAt = kotlin.time.Instant.fromEpochMilliseconds(createdAt),
    verified = verified,
)

/** A unit draft before it has an id (creating foods, adding units). */
data class UnitDraft(val name: String, val grams: Double, val step: Double, val min: Double, val max: Double?, val isDefault: Boolean, val source: UnitSource)

class FoodRepository(
    private val db: FuelDatabase,
    private val off: OpenFoodFactsClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.foodDao()

    /** Every food including hidden ones, keyed by id — plan entries and recipes resolve their foods here. */
    val catalog: Flow<Map<String, Food>> = combine(dao.observeAllIncludingHidden(), dao.observeAllUnits()) { foods, units ->
        val byFood = units.groupBy { it.foodId }
        foods.associate { it.id to it.toDomain(byFood[it.id].orEmpty()) }
    }

    val visible: Flow<List<Food>> = combine(dao.observeAll(), catalog) { list, cat -> list.mapNotNull { cat[it.id] } }

    val recent: Flow<List<Food>> = combine(dao.observeRecent(), catalog) { list, cat -> list.mapNotNull { cat[it.id] } }
    val favourites: Flow<List<Food>> = combine(dao.observeFavourites(), catalog) { list, cat -> list.mapNotNull { cat[it.id] } }
    val custom: Flow<List<Food>> = combine(dao.observeCustom(), catalog) { list, cat -> list.mapNotNull { cat[it.id] } }

    /**
     * Every visible food ever added to a day (as a single entry or inside a planned recipe), most recently added
     * first, each with the unit and amount it was last added with. [Portion.id] is that entry ingredient's id.
     */
    val lastAdded: Flow<List<Portion>> = combine(dao.observeLastAdded(), catalog) { rows, cat ->
        rows.mapNotNull { r -> cat[r.foodId]?.let { f -> Portion(r.ingredientId, f, f.unit(r.unitId), r.amount) } }
    }

    fun observe(id: String): Flow<Food?> = catalog.map { it[id] }

    suspend fun get(id: String): Food? {
        val f = dao.byId(id) ?: return null
        return f.toDomain(dao.unitsFor(listOf(id)))
    }

    /**
     * Own foods plus Fuel's built-in basic foods (decision #62) in one ranking, best match first; on a tie verified
     * foods come first ([LocalFoodSearch], decision #63). A built-in food that was never used is returned as it would be stored ([ensureStored]
     * writes its rows when it is added); one the user already has appears once, as their copy.
     */
    suspend fun searchLocal(q: String): List<Food> {
        val list = dao.search(q.trim())
        val units = dao.unitsFor(list.map { it.id }).groupBy { it.foodId }
        val own = list.map { it.toDomain(units[it.id].orEmpty()) }
        val ownIds = own.map { it.id }.toSet()
        val builtIn = BuiltInFoods.search(q, limit = 25).filter { it.foodId !in ownIds }.map { it.toFood() }
        val ranked = LocalFoodSearch.rank(own, builtIn, q) { BuiltInFoods.byFoodId(it.id)?.searchText ?: it.displayName }
        // The SQL LIKE match can find something the word search does not; keep those at the end.
        return ranked + own.filter { f -> ranked.none { it.id == f.id } }
    }

    /**
     * Writes the rows of built-in foods among [foods] that are not stored yet (fixed ids, so the phone and the web
     * write the same rows) and shows hidden ones again. Other foods are left alone.
     */
    suspend fun ensureStored(foods: Collection<Food>) {
        val builtIn = foods.mapNotNull { BuiltInFoods.byFoodId(it.id) }.distinctBy { it.key }
        if (builtIn.isEmpty()) return
        db.tx {
            for (b in builtIn) {
                val existing = dao.byId(b.foodId)
                if (existing != null) {
                    if (existing.hidden) dao.update(existing.copy(hidden = false))
                    continue
                }
                dao.insert(
                    FoodEntity(
                        id = b.foodId, name = b.name, source = FoodSource.BUILT_IN.name,
                        nutrientsJson = DbJson.encode(b.per100g), createdAt = now(),
                    ),
                )
                dao.insertUnits(b.units.mapIndexed { i, u ->
                    ServingUnitEntity(id = u.id, foodId = b.foodId, name = u.name, grams = u.grams, step = u.step, min = u.min,
                        max = u.max, isDefault = u.isDefault, source = u.source.name, sortOrder = i)
                })
            }
        }
    }

    /** Barcode lookup: local cache first (works offline), then Open Food Facts. */
    suspend fun byBarcode(barcode: String, country: String): OffResult<Food> {
        dao.byBarcode(barcode)?.let { return OffResult.Ok(it.toDomain(dao.unitsFor(listOf(it.id)))) }
        return when (val r = off.product(barcode, country)) {
            is OffResult.Ok -> OffResult.Ok(store(r.value))
            OffResult.NotFound -> OffResult.NotFound
            is OffResult.Error -> r
        }
    }

    /**
     * Re-fetches cached Open Food Facts foods that have no energy value (cached from incomplete search results
     * before 2026-11-27). Entries reference the food, so they show the right numbers afterwards. Returns the count.
     */
    suspend fun repairIncomplete(): Int {
        val broken = dao.all().filter { it.source == FoodSource.OPEN_FOOD_FACTS.name && it.barcode != null && !DbJson.decode(it.nutrientsJson).has(dev.jandoant.fuel.core.model.Nutrient.ENERGY) }
        var fixed = 0
        for (f in broken) {
            val r = off.product(f.barcode!!) as? OffResult.Ok ?: continue
            if (r.value.hasNutrition) { store(r.value); fixed++ }
        }
        return fixed
    }

    suspend fun searchOff(q: String, country: String): OffResult<List<OffProduct>> = off.search(q, country)

    /** Caches a product from Open Food Facts (or returns the cached one with the same barcode). */
    suspend fun cache(p: OffProduct): Food {
        val full = if (p.hasNutrition) p else (off.product(p.barcode) as? OffResult.Ok)?.value ?: p
        return store(full)
    }

    private suspend fun store(p: OffProduct): Food = db.tx {
        val existing = dao.byBarcode(p.barcode)
        val id = if (existing != null) {
            // Refresh source values; local overrides and units stay.
            dao.update(existing.copy(name = p.name, brand = p.brand, nutrientsJson = DbJson.encode(p.per100g), hidden = false))
            existing.id
        } else {
            val newId = dao.insert(
                FoodEntity(
                    name = p.name, brand = p.brand, barcode = p.barcode, source = FoodSource.OPEN_FOOD_FACTS.name,
                    nutrientsJson = DbJson.encode(p.per100g), createdAt = now(),
                ),
            )
            dao.insertUnits(defaultUnitsFor(p).mapIndexed { i, u -> u.toEntity(newId, i) })
            newId
        }
        get(id)!!
    }

    suspend fun createCustom(name: String, brand: String?, per100g: Nutrients, units: List<UnitDraft>, verified: Boolean = false): String = db.tx {
        val id = dao.insert(
            FoodEntity(name = name.trim(), brand = brand?.trim()?.ifBlank { null }, source = FoodSource.CUSTOM.name,
                nutrientsJson = DbJson.encode(per100g), createdAt = now(), verified = verified),
        )
        val all = (listOf(gramsDraft(isDefault = units.none { it.isDefault })) + units.filter { it.grams != 1.0 || it.name != "g" })
        dao.insertUnits(all.mapIndexed { i, u -> u.toEntity(id, i) })
        id
    }

    /** Saves an own food; [verified] null leaves the flag as it is (a verified food stays verified, decision #63). */
    suspend fun updateCustom(id: String, name: String, brand: String?, per100g: Nutrients, verified: Boolean? = null) {
        val f = dao.byId(id) ?: return
        dao.update(f.copy(name = name.trim(), brand = brand?.trim()?.ifBlank { null }, nutrientsJson = DbJson.encode(per100g), verified = verified ?: f.verified))
    }

    /** The user checked the values and marks the food as verified, or takes it back (decision #63). Not for built-in foods. */
    suspend fun setVerified(id: String, verified: Boolean) {
        val f = dao.byId(id) ?: return
        if (f.source == FoodSource.BUILT_IN.name) return
        dao.update(f.copy(verified = verified))
    }

    /** "Fill in": local override for missing or wrong values. */
    suspend fun setOverrides(id: String, overrides: Nutrients) {
        val f = dao.byId(id) ?: return
        dao.update(f.copy(overridesJson = DbJson.encode(overrides)))
    }

    suspend fun setFavourite(id: String, fav: Boolean) = dao.setFavourite(id, fav)

    /** Foods stay in the database (entries reference them) but disappear from lists. */
    suspend fun hide(id: String) = dao.hide(id)

    suspend fun touch(ids: Collection<String>) = dao.touch(ids, now())

    // --- Serving units (PRD §7.3) ---

    suspend fun addUnit(foodId: String, name: String, grams: Double) {
        val existing = dao.unitsFor(listOf(foodId))
        val step = Amounts.suggestedStep(grams)
        dao.insertUnit(
            UnitDraft(name.trim().ifBlank { "unit" }, grams, step, step, null, false, UnitSource.USER)
                .toEntity(foodId, (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1),
        )
    }

    /** Saves edits; the gram unit keeps its name and weight (only step and range are editable). */
    suspend fun updateUnit(unit: ServingUnit, foodId: String) {
        val current = dao.unitsFor(listOf(foodId))
        val row = current.firstOrNull { it.id == unit.id } ?: return
        val locked = row.source == UnitSource.BUILT_IN.name
        val min = unit.min.coerceAtLeast(0.0)
        val max = unit.max?.coerceAtLeast(min)
        dao.updateUnits(
            listOf(
                row.copy(
                    name = if (locked) row.name else unit.name.trim().ifBlank { row.name },
                    grams = if (locked) row.grams else unit.grams.coerceAtLeast(0.01),
                    step = unit.step.coerceAtLeast(0.01),
                    min = min,
                    max = max,
                ),
            ),
        )
    }

    suspend fun setDefaultUnit(foodId: String, unitId: String) {
        val units = dao.unitsFor(listOf(foodId))
        dao.updateUnits(units.map { it.copy(isDefault = it.id == unitId) })
    }

    /** Returns false when the unit cannot be removed (the gram unit, or still used by entries/recipes). */
    suspend fun removeUnit(foodId: String, unitId: String): Boolean = db.tx {
        val units = dao.unitsFor(listOf(foodId))
        val row = units.firstOrNull { it.id == unitId } ?: return@tx false
        if (row.source == UnitSource.BUILT_IN.name) return@tx false
        if (dao.entryUsesOfUnit(unitId) > 0 || dao.recipeUsesOfUnit(unitId) > 0) return@tx false
        dao.deleteUnit(row)
        if (row.isDefault) units.firstOrNull { it.source == UnitSource.BUILT_IN.name }?.let { setDefaultUnit(foodId, it.id) }
        true
    }

    companion object {
        fun gramsDraft(isDefault: Boolean) = UnitDraft("g", 1.0, 10.0, 1.0, 2000.0, isDefault, UnitSource.BUILT_IN)

        /** Gram unit plus serving and package units from Open Food Facts; the serving is the default. */
        fun defaultUnitsFor(p: OffProduct): List<UnitDraft> {
            val out = mutableListOf(gramsDraft(isDefault = p.servingGrams == null))
            p.servingGrams?.let { g ->
                out += UnitDraft("serving (${g.roundToInt()} g)", g, 0.5, 0.5, 10.0, true, UnitSource.OPEN_FOOD_FACTS)
            }
            p.packageGrams?.let { g ->
                if (g != p.servingGrams && g > 1) {
                    out += UnitDraft("package (${g.roundToInt()} g)", g, 0.25, 0.25, 4.0, false, UnitSource.OPEN_FOOD_FACTS)
                }
            }
            return out
        }

        fun UnitDraft.toEntity(foodId: String, order: Int) =
            ServingUnitEntity(foodId = foodId, name = name, grams = grams, step = step, min = min, max = max, isDefault = isDefault, source = source.name, sortOrder = order)
    }
}
