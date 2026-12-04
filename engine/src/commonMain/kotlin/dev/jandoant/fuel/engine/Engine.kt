package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.domain.Food
import dev.jandoant.fuel.core.domain.FuzzySearch
import dev.jandoant.fuel.core.domain.LocalFoodSearch
import dev.jandoant.fuel.core.food.BuiltInFoods
import dev.jandoant.fuel.core.domain.MealSlot
import dev.jandoant.fuel.core.domain.OffRanking
import dev.jandoant.fuel.core.domain.RecipeTag
import dev.jandoant.fuel.core.domain.SlotForTime
import dev.jandoant.fuel.core.model.ActivityLevel
import dev.jandoant.fuel.core.model.Amounts
import dev.jandoant.fuel.core.model.DaySummaries
import dev.jandoant.fuel.core.model.FoodQuality
import dev.jandoant.fuel.core.model.MacroNumbers
import dev.jandoant.fuel.core.model.MicroReferences
import dev.jandoant.fuel.core.model.MicroScope
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.Sex
import dev.jandoant.fuel.core.model.StartingAnswers
import dev.jandoant.fuel.core.model.StartingEstimateModel
import dev.jandoant.fuel.core.model.VoiceParser
import dev.jandoant.fuel.core.model.VoiceResolver
import dev.jandoant.fuel.core.model.WeekType
import dev.jandoant.fuel.core.time.isBefore
import dev.jandoant.fuel.core.time.plusDays
import dev.jandoant.fuel.core.time.previousOrSame
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * The browser's engine: holds every synced row and answers the React app's questions with JSON. Queries are
 * read-only; mutations return the rows to write, which the app stamps, applies and pushes (same as the old web app).
 */
class Engine {
    var db: Db = Db()
        private set
    var today: LocalDate = LocalDate(2026, 1, 1)
        private set

    private var model: ModelState? = null
    private var modelFor: Pair<Db, LocalDate>? = null

    fun reset() { db = Db(); model = null; modelFor = null }

    fun apply(rows: List<Row>) { db = db.apply(rows) }

    fun setToday(date: LocalDate) { today = date }

    fun model(): ModelState {
        val key = db to today
        if (modelFor?.first !== db || modelFor?.second != today) {
            model = Models.compute(db, today)
            modelFor = key
        }
        return model!!
    }

    // --- Queries ---------------------------------------------------------------------------------------------------

    fun query(name: String, a: JsonObject): JsonElement = when (name) {
        "status" -> buildJsonObject {
            put("rows", db.rowCount); put("maxStamp", db.maxStamp.toDouble()); put("today", today.toString())
            put("hasSettings", db.hasSettingsRow); put("hasPhase", db.phases.any { !it.scaleHistoryOnly })
            put("foods", db.visibleFoods.size); put("entries", db.allEntries.size); put("weighIns", db.measurements.size)
        }
        "day" -> enc(DayDto.serializer(), day(a.date("date") ?: today))
        "week" -> {
            val date = a.date("date") ?: today
            val monday = date.previousOrSame(DayOfWeek.MONDAY)
            enc(ListSerializer(CalendarDayDto.serializer()), InsightViews.calendar(model(), monday, monday.plusDays(6)))
        }
        "calendar" -> enc(ListSerializer(CalendarDayDto.serializer()), InsightViews.calendar(model(), a.date("from")!!, a.date("to")!!))
        "slots" -> enc(ListSerializer(SlotDto.serializer()), db.allSlots.map(Views::slot))
        "defaultSlot" -> JsonPrimitive(SlotForTime.pick(LocalTime.parse(a.str("time") ?: "12:00"), db.slots)?.id ?: MealSlot.SNACKS)
        "energy" -> enc(EnergyDto.serializer(), InsightViews.energy(model()))
        "body" -> enc(BodyDto.serializer(), InsightViews.body(model(), a.int("range") ?: 0))
        "trends" -> enc(TrendsDto.serializer(), InsightViews.trends(model(), a.int("range") ?: 0))
        "checkins" -> enc(CheckInsDto.serializer(), InsightViews.checkIns(model()))
        "settings" -> settingsView()
        "foods" -> foods(a)
        "food" -> {
            val id = a.str("id")!!
            val f = db.catalog[id] ?: return JsonNull
            val entries = db.allEntries.count { e -> e.portions.any { it.food.id == id } }
            val recipes = db.recipes.count { r -> r.ingredients.any { it.food.id == id } }
            enc(FoodDetailDto.serializer(), Views.foodDetail(f, db.isHidden(id), entries, recipes))
        }
        "recipes" -> {
            val q = a.str("q").orEmpty()
            val tag = a.str("tag")
            var list = db.recipes
            if (tag == "FAVORITES") list = list.filter { it.favourite }
            else if (tag != null && tag != "ALL") list = list.filter { r -> r.tags.any { it.name == tag } }
            if (q.isNotBlank()) list = FuzzySearch.filter(list, q) { it.name }
            enc(ListSerializer(RecipeDto.serializer()), list.map(Views::recipe))
        }
        "recipe" -> {
            val r = db.recipe(a.str("id")!!) ?: return JsonNull
            buildJsonObject {
                put("recipe", enc(RecipeDto.serializer(), Views.recipe(r)))
                val total = r.nutrients
                put("micros", enc(MicrosDto.serializer(), Views.micros(
                    MicroReferences.report(total, model().zoneToday?.target ?: MicroReferences.REFERENCE_ENERGY_KCAL, MicroScope.DAY,
                        r.ingredients.count { MicroReferences.hasFullData(it.food.per100g) }, r.ingredients.size), MicroScope.DAY,
                )))
            }
        }
        "amount" -> amount(a)
        "portion" -> {
            // Numbers of a list of portions (add sheet for a recipe, recipe editor).
            val parts = a.portions("portions")
            val nums = parts.mapNotNull { p -> db.catalog[p.foodId]?.let { f -> Nutrients.forGrams(f.per100g, Amounts.grams(p.amount, f.unit(p.unitId))).macros() } }
            enc(NumbersDto.serializer(), Views.numbers(MacroNumbers.sum(nums)))
        }
        "effect" -> effect(a)
        "voice" -> voice(a.str("text").orEmpty())
        "offProduct" -> {
            val p = Off.parseProduct(a["product"]!!.jsonObject, db.settings.offCountry) ?: return JsonNull
            offDto(p)
        }
        "offSearch" -> {
            // Ranked, deduplicated hits; incomplete ones separately so the UI can offer them on request (decision #61).
            // A product the user already corrected is judged by their values and listed first.
            val country = db.settings.offCountry
            val hits = (a["hits"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> Off.parseProduct(o, country) } }
            val ranked = OffRanking.rank(hits) { p -> Off.facts(p, country, ownVersion(p.barcode)?.per100g ?: p.per100g) }
            val (own, rest) = ranked.shown.partition { ownVersion(it.item.barcode) != null }
            buildJsonObject {
                put("items", JsonArray((own + rest).map(::rankedDto)))
                put("hidden", JsonArray(ranked.hidden.map(::rankedDto)))
            }
        }
        "foodCheck" -> {
            // Live plausibility check for the food editor (decision #61).
            val n = a.nutrients("per100")
            buildJsonObject {
                put("issues", JsonArray(FoodQuality.issues(n).map { JsonPrimitive(it.label) }))
                put("macroKcal", FoodQuality.macroKcal(n)?.roundToInt())
                put("complete", FoodQuality.isComplete(n))
            }
        }
        "starting" -> starting(a)
        "lastRows" -> JsonPrimitive(db.rowCount)
        else -> throw IllegalArgumentException("Unknown query $name")
    }

    private fun cachedFoodId(barcode: String): String? = db.live(Tables.FOOD).firstOrNull { it.data.str("barcode") == barcode }?.id

    /** The user's own corrected copy of an Open Food Facts product, if they changed its values or units. */
    private fun ownVersion(barcode: String): Food? = cachedFoodId(barcode)?.let { db.catalog[it] }?.takeIf { it.isEditedByYou }

    private fun rankedDto(r: OffRanking.Ranked<OffProduct>) = offDto(r.item, r.merged)

    private fun offDto(p: OffProduct, merged: Int = 0) = buildJsonObject {
        val own = ownVersion(p.barcode)
        val per100g = own?.per100g ?: p.per100g
        put("barcode", p.barcode); put("name", own?.name ?: p.name); put("brand", own?.brand ?: p.brand)
        put("hasNutrition", per100g.has(Nutrient.ENERGY))
        put("per100", enc(NumbersDto.serializer(), Views.numbers(per100g.macros())))
        put("servingGrams", p.servingGrams); put("servingLabel", p.servingLabel)
        put("cachedId", cachedFoodId(p.barcode))
        put("yours", own != null)
        put("complete", FoodQuality.isComplete(per100g))
        put("issues", JsonArray(FoodQuality.issues(per100g).map { JsonPrimitive(it.label) }))
        put("macroKcal", FoodQuality.macroKcal(per100g)?.roundToInt())
        put("merged", merged)
        put("soldHere", OffRanking.countryTag(db.settings.offCountry)?.let { it in p.soldIn } ?: false)
    }

    fun day(date: LocalDate): DayDto {
        val m = model()
        val entries = db.entries(date)
        val zone = m.zoneFor(date)
        val targets = m.targetsFor(date)
        val summary = DaySummaries.summarize(entries.map { it.plannedItem }, zone, targets)
        val scope = if (date == today) MicroScope.TODAY else MicroScope.DAY
        val counted = if (scope == MicroScope.TODAY) entries.filter { it.eaten } else entries
        val portions = counted.flatMap { it.portions }
        val micros = MicroReferences.report(
            Nutrients.sum(counted.map { it.nutrients }), zone?.target ?: MicroReferences.REFERENCE_ENERGY_KCAL, scope,
            portions.count { MicroReferences.hasFullData(it.food.per100g) }, portions.size,
        )
        val bySlot = entries.groupBy { it.slotId }
        val known = db.allSlots.map { it.id }.toSet()
        val visible = db.allSlots.filter { it.enabled || bySlot.containsKey(it.id) }.sortedBy { it.order }
        val orphans = bySlot.keys.filter { it !in known }.map { MealSlot(it, it.replaceFirstChar { c -> c.uppercase() }, 99, true, false) }
        val sections = (visible + orphans).map { s ->
            val list = bySlot[s.id].orEmpty().sortedWith(compareBy({ it.sortOrder }, { it.id }))
            SectionDto(Views.slot(s), list.map(Views::entry), list.sumOf { it.numbers.kcal }, list.isNotEmpty() && list.all { it.eaten }, list.any { it.estimate })
        }
        val snap = m.run.days.lastOrNull { !it.date.isAfter(date) }
        return DayDto(
            date.toString(), date == today, date.isBefore(today), sections, Views.summary(summary), Views.micros(micros, scope),
            entries.any { it.estimate }, entries.any { it.eaten && it.estimate }, Views.zone(zone), Views.targets(targets),
            snap?.trendKg ?: m.trendAll.lastOrNull()?.trendKg,
        )
    }

    private fun LocalDate.isAfter(o: LocalDate) = this > o

    private fun foods(a: JsonObject): JsonElement {
        val tab = a.str("tab") ?: "recent"
        val q = a.str("q").orEmpty().trim()
        val withRecipes = a.bool("recipes") ?: true
        val limit = a.int("limit") ?: 200
        val items: List<ListItemDto> = if (q.isNotEmpty()) {
            val recipes = if (withRecipes) FuzzySearch.filter(db.recipes, q) { it.name }.map(Views::recipeItem) else emptyList()
            recipes + searchFoods(q).map(Views::foodItem)
        } else when (tab) {
            "favorites" -> (if (withRecipes) db.recipes.filter { it.favourite }.map(Views::recipeItem) else emptyList()) +
                db.visibleFoods.filter { it.favourite }.map(Views::foodItem)
            "mine" -> db.visibleFoods.filter { it.createdByYou }.map(Views::foodItem)
            "all" -> db.visibleFoods.map(Views::foodItem)
            "recipes" -> db.recipes.map(Views::recipeItem)
            else -> db.lastAdded.map(Views::foodItem).ifEmpty { db.visibleFoods.take(30).map(Views::foodItem) }
        }
        return enc(ListSerializer(ListItemDto.serializer()), items.take(limit))
    }

    /**
     * Own foods and built-in basic foods (decision #62) in one ranking, best match first; on a tie verified foods
     * come first ([LocalFoodSearch], decision #63). Built-in foods the user already has (stored and visible) appear
     * once, as their own copy.
     */
    private fun searchFoods(q: String): List<Food> {
        val own = db.visibleFoods
        val builtIn = BuiltInFoods.all.filter { !db.isStoredVisible(it.foodId) }.map { db.catalog[it.foodId]!! }
        return LocalFoodSearch.rank(own, builtIn, q) { BuiltInFoods.byFoodId(it.id)?.searchText ?: it.displayName }
    }

    private fun amount(a: JsonObject): JsonElement {
        val food = a.str("foodId")?.let { db.catalog[it] } ?: return JsonNull
        val unit = food.unit(a.str("unitId").orEmpty())
        val amount = a.dbl("amount") ?: Amounts.defaultAmount(unit)
        val result = when (a.str("op")) {
            "inc" -> amount(Amounts.increment(amount, unit), unit, food)
            "dec" -> amount(Amounts.decrement(amount, unit), unit, food)
            "clamp" -> amount(Amounts.clamp(amount, unit), unit, food)
            "default" -> amount(Amounts.defaultAmount(food.defaultUnit), food.defaultUnit, food)
            "typed" -> {
                // Typed text: accepted only inside the range; otherwise the last valid amount stays in effect.
                val v = Amounts.acceptTyped(a.str("text").orEmpty(), unit)
                if (v == null) return buildJsonObject { put("valid", false); put("unitId", unit.id); put("info", enc(Views.AmountDto.serializer(), Views.amount(amount, unit, food))) }
                amount(v, unit, food)
            }
            "convert" -> {
                val to = food.unit(a.str("toUnitId").orEmpty())
                amount(Amounts.convert(amount, unit, to), to, food)
            }
            else -> amount(amount, unit, food)
        }
        return result
    }

    private fun amount(v: Double, unit: dev.jandoant.fuel.core.model.ServingUnit, food: dev.jandoant.fuel.core.domain.Food) = buildJsonObject {
        put("valid", true); put("unitId", unit.id)
        put("info", enc(Views.AmountDto.serializer(), Views.amount(v, unit, food)))
    }

    /** "Effect on today's plan" (PRD §7.2): the day before and after adding the portions. */
    private fun effect(a: JsonObject): JsonElement {
        val date = a.date("date") ?: today
        val m = model()
        val parts = a.portions("portions")
        val added = MacroNumbers.sum(parts.mapNotNull { p -> db.catalog[p.foodId]?.let { f -> Nutrients.forGrams(f.per100g, Amounts.grams(p.amount, f.unit(p.unitId))).macros() } })
        val (before, after) = DaySummaries.effect(db.entries(date).map { it.plannedItem }, added, m.zoneFor(date), m.targetsFor(date))
        return buildJsonObject {
            put("before", enc(SummaryDto.serializer(), Views.summary(before)))
            put("after", enc(SummaryDto.serializer(), Views.summary(after)))
            put("added", enc(NumbersDto.serializer(), Views.numbers(added)))
        }
    }

    /** German voice entry (decision #39): parse, then match each item against own foods; the app confirms. */
    private fun voice(text: String): JsonElement {
        val items = VoiceParser.parse(text)
        return JsonArray(items.map { item ->
            val candidates = searchFoods(item.query).take(5)
            val best = candidates.firstOrNull()
            val resolved = best?.let { VoiceResolver.resolve(item, it.units) }
            buildJsonObject {
                put("query", item.query); put("amount", item.amount); put("unit", item.unit?.name)
                put("candidates", JsonArray(candidates.map { enc(FoodDto.serializer(), Views.food(it, false)) }))
                put("foodId", best?.id); put("unitId", resolved?.unit?.id); put("resolvedAmount", resolved?.amount); put("note", resolved?.note)
            }
        })
    }

    /** Resolves a spoken item against one chosen food (after the user picked another candidate or an OFF product). */
    fun voiceResolve(a: JsonObject): JsonElement {
        val food = db.catalog[a.str("foodId")!!] ?: return JsonNull
        val item = a.str("query")?.let { q ->
            dev.jandoant.fuel.core.model.SpokenItem(a.dbl("amount"), a.str("unit")?.let { u -> dev.jandoant.fuel.core.model.SpokenUnit.entries.firstOrNull { it.name == u } }, q)
        } ?: VoiceParser.parseItem(a.str("text").orEmpty()) ?: return JsonNull
        val r = VoiceResolver.resolve(item, food.units)
        return buildJsonObject { put("unitId", r.unit.id); put("amount", r.amount); put("note", r.note) }
    }

    private fun starting(a: JsonObject): JsonElement {
        val m = model()
        val fresh = a.bool("forFreshStart") ?: false
        val own = m.measuredMaintenance(fresh)
        val sex = a.str("sex")?.let { s -> Sex.entries.firstOrNull { it.name == s } } ?: return buildJsonObject {
            put("ownKcal", own?.first?.kcal); put("ownSd", own?.first?.sd); put("ownFrom", own?.second?.toString()); put("ownTo", own?.third?.toString())
        }
        val answers = StartingAnswers(
            sex, (today.year - (a.int("birthYear") ?: 1990)), a.dbl("heightCm") ?: 180.0, a.dbl("weightKg") ?: (m.trendAll.lastOrNull()?.trendKg ?: 80.0),
            ActivityLevel.valueOf(a.str("aWeek") ?: "MODERATE"), ActivityLevel.valueOf(a.str("bWeek") ?: "MODERATE"),
        )
        val e = runCatching { StartingEstimateModel.estimate(answers, own?.first) }.getOrElse { return buildJsonObject { put("error", "Check your answers (age 14–100, height 120–230 cm, weight 30–300 kg)") } }
        return buildJsonObject {
            put("methods", JsonArray(e.methods.map { buildJsonObject { put("method", it.method.name); put("kcal", it.kcal); put("sd", it.sd) } }))
            put("formulaAverage", e.formulaAverageKcal); put("suggested", e.suggestedKcal); put("suggestedSd", e.suggestedSd); put("activityFactor", e.activityFactor)
            put("ownKcal", own?.first?.kcal); put("ownSd", own?.first?.sd); put("ownFrom", own?.second?.toString()); put("ownTo", own?.third?.toString())
            put("weightKg", answers.weightKg); put("age", answers.ageYears)
        }
    }

    private fun settingsView(): JsonElement {
        val m = model()
        return buildJsonObject {
            put("settings", enc(WebSettings.serializer(), db.settings))
            put("fromServer", db.hasSettingsRow)
            put("phase", enc(PhaseDto.serializer(), InsightViews.phase(m.phase)))
            put("virtualPhase", m.virtualPhase)
            put("phases", JsonArray(db.phases.sortedByDescending { it.startDate }.map { enc(PhaseDto.serializer(), InsightViews.phase(it)) }))
            put("slots", enc(ListSerializer(SlotDto.serializer()), db.allSlots.map(Views::slot)))
            put("weekType", m.run.schedule.weekType(today).name)
            put("nextCheckIn", m.run.nextCheckIn.toString())
            put("trendKg", m.trendAll.lastOrNull()?.trendKg)
            put("referenceKg", m.run.today.referenceKg)
            put("referenceByWindow", buildJsonObject {
                for (w in listOf(7, 14, 28)) put(w.toString(), dev.jandoant.fuel.core.model.TrendWeight.referenceWeight(m.trendAll, today, w))
            })
            put("zone", Views.zone(m.zoneToday)?.let { enc(ZoneDto.serializer(), it) } ?: JsonNull)
            put("targets", Views.targets(m.targetsToday)?.let { enc(TargetsDto.serializer(), it) } ?: JsonNull)
        }
    }

    // --- Mutations ---------------------------------------------------------------------------------------------------

    /**
     * Runs a change. A built-in basic food it uses that has no row yet gets its rows first (decision #62), so the
     * change sees a real food and the rows travel to the other devices together with it.
     */
    fun mutate(name: String, a: JsonObject, now: Long): Change {
        val ids = buildSet {
            a.str("foodId")?.let(::add)
            if (a["portions"] is JsonArray) a.portions("portions").forEach { add(it.foodId) }
        }.filter { BuiltInFoods.isBuiltInId(it) }
        val ensure = ids.flatMap { db.builtInDrafts(it, now, unhide = name in ADDS) }
        if (ensure.isEmpty()) return run(db, name, a, now)
        val withFoods = db.apply(ensure.map { Row(it.tbl, it.id, Long.MAX_VALUE, "", false, it.data!!) })
        val c = run(withFoods, name, a, now)
        return if (c.error != null) c else c.copy(drafts = ensure + c.drafts)
    }

    private fun run(db: Db, name: String, a: JsonObject, now: Long): Change = when (name) {
        "addSingle" -> db.addSingle(a.date("date")!!, a.str("slotId")!!, PortionDraft(a.str("foodId")!!, a.str("unitId").orEmpty(), a.dbl("amount")!!), a.bool("eaten") ?: false, now)
        "addRecipe" -> db.addRecipe(a.date("date")!!, a.str("slotId")!!, a.str("recipeId")!!, a["portions"]?.let { a.portions("portions") }, a.bool("eaten") ?: false, now)
        "setEaten" -> db.setEaten(a.str("entryId")!!, a.bool("eaten")!!, now)
        "setEstimate" -> db.setEstimate(a.str("entryId")!!, a.bool("estimate")!!, now)
        "updatePortion" -> db.updatePortion(a.str("entryId")!!, a.str("ingredientId")!!, a.str("unitId")!!, a.dbl("amount")!!, now)
        "addIngredient" -> db.addIngredient(a.str("entryId")!!, PortionDraft(a.str("foodId")!!, a.str("unitId").orEmpty(), a.dbl("amount")!!), now)
        "removeIngredient" -> db.removeIngredient(a.str("entryId")!!, a.str("ingredientId")!!, now)
        "deleteEntry" -> db.deleteEntry(a.str("entryId")!!)
        "deleteEntries" -> db.deleteEntries(a.strings("entryIds"))
        "snapshotEntries" -> db.snapshotEntries(a.strings("entryIds"))
        "moveEntry" -> db.moveEntry(a.str("entryId")!!, a.date("date")!!, a.str("slotId")!!, now)
        "copyEntries" -> db.copyEntries(a.strings("entryIds"), a.date("toDate")!!, a.str("toSlot"), now,
            portions = a["portions"]?.let { a.portions("portions") }, eaten = a.bool("eaten") ?: false)
        "saveEntryToTemplate" -> db.saveEntryToTemplate(a.str("entryId")!!, now)
        "createFood" -> db.createFood(a.str("name").orEmpty(), a.str("brand"), a.nutrients("per100"), a.units("units"), now, a.bool("verified") ?: false)
        "updateFood" -> db.updateFood(a.str("foodId")!!, a.str("name").orEmpty(), a.str("brand"), a.nutrients("per100"), a.bool("verified"))
        "setVerified" -> db.setVerified(a.str("foodId")!!, a.bool("verified")!!)
        "setFavourite" -> db.setFavourite(a.str("foodId")!!, a.bool("favourite")!!)
        "hideFood" -> db.hideFood(a.str("foodId")!!)
        "addUnit" -> db.addUnit(a.str("foodId")!!, a.str("name").orEmpty(), a.dbl("grams") ?: 0.0, now)
        "updateUnit" -> db.updateUnit(a.str("foodId")!!, LenientJson.decodeFromJsonElement(UnitEdit.serializer(), a["unit"]!!))
        "setDefaultUnit" -> db.setDefaultUnit(a.str("foodId")!!, a.str("unitId")!!)
        "removeUnit" -> db.removeUnit(a.str("foodId")!!, a.str("unitId")!!)
        "storeOff" -> Off.parseProduct(a["product"]!!.jsonObject, db.settings.offCountry)?.let { db.storeOffProduct(it, now) } ?: Change.error("This product has no name")
        "createRecipe" -> db.createRecipe(a.str("name").orEmpty(), a.tags("tags"), a.portions("portions"), now)
        "updateRecipe" -> db.updateRecipe(a.str("id")!!, a.str("name"), a["tags"]?.let { a.tags("tags") }, a.bool("favourite"))
        "setRecipeIngredients" -> db.setRecipeIngredients(a.str("id")!!, a.portions("portions"), now)
        "deleteRecipe" -> db.deleteRecipe(a.str("id")!!)
        "saveSettings" -> db.saveSettings(LenientJson.decodeFromJsonElement(WebSettings.serializer(), a["settings"]!!))
        "setWeekType" -> db.saveSettings(db.settings.withWeekType(a.date("date") ?: today, WeekType.valueOf(a.str("type")!!)))
        "setPhaseStart" -> db.setPhaseStart(a.str("phaseId")!!, a.date("date")!!, today)
        "setStartingMaintenance" -> if (model().virtualPhase) db.startFresh(model().phase.startDate, a.dbl("kcal")!!, now) else db.setStartingMaintenance(a.str("phaseId")!!, a.dbl("kcal")!!)
        "startFresh" -> db.startFresh(today, a.dbl("kcal") ?: model().run.today.maintenance.kcal, now)
        "configureExtraSlot" -> db.configureExtraSlot(a.bool("enabled") ?: false, a.str("name").orEmpty(), a.str("afterSlotId"))
        else -> Change.error("Unknown change $name")
    }

    companion object {
        /** Changes that add a food somewhere: a hidden built-in food picked from search is shown again. */
        private val ADDS = setOf("addSingle", "addIngredient", "addRecipe", "createRecipe", "setRecipeIngredients", "setFavourite")

        fun <T> enc(s: KSerializer<T>, v: T): JsonElement = WireJson.encodeToJsonElement(s, v)

        fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
        fun JsonObject.dbl(k: String): Double? = str(k)?.toDoubleOrNull()
        fun JsonObject.int(k: String): Int? = dbl(k)?.toInt()
        fun JsonObject.bool(k: String): Boolean? = str(k)?.toBooleanStrictOrNull()
        fun JsonObject.date(k: String): LocalDate? = str(k)?.let { LocalDate.parse(it) }
        fun JsonObject.strings(k: String): List<String> = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        fun JsonObject.portions(k: String): List<PortionDraft> = (this[k] as? JsonArray).orEmpty().map { LenientJson.decodeFromJsonElement(PortionDraft.serializer(), it) }
        fun JsonObject.units(k: String): List<UnitEdit> = (this[k] as? JsonArray).orEmpty().map { LenientJson.decodeFromJsonElement(UnitEdit.serializer(), it) }
        fun JsonObject.tags(k: String): Set<RecipeTag> = strings(k).mapNotNull { t -> RecipeTag.entries.firstOrNull { it.name == t } }.toSet()
        fun JsonObject.nutrients(k: String): Nutrients = Nutrients(
            (this[k] as? JsonObject).orEmpty().mapNotNull { (key, v) ->
                val n = Nutrient.fromKey(key) ?: return@mapNotNull null
                (v as? JsonPrimitive)?.content?.toDoubleOrNull()?.let { n to it }
            }.toMap(),
        )

        fun changeJson(c: Change): JsonElement = buildJsonObject {
            put("drafts", JsonArray(c.drafts.map { d -> buildJsonObject { put("tbl", d.tbl); put("id", d.id); put("data", d.data ?: JsonNull) } }))
            put("id", c.id); put("ids", JsonArray(c.ids.map { JsonPrimitive(it) })); put("error", c.error)
        }
    }
}

@Serializable
data class ApplyRow(val tbl: String, val id: String, val updatedAt: Long, val updatedBy: String, val deleted: Boolean = false, val data: String = "{}")

