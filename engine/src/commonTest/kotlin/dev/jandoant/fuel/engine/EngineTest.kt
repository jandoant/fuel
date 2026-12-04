package dev.jandoant.fuel.engine

import dev.jandoant.fuel.core.time.minusDays
import dev.jandoant.fuel.core.time.toEpochDay
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineTest {
    private val today = LocalDate(2026, 12, 1)
    private var clock = 1_764_600_000_000L

    private fun engine() = Engine().also { it.setToday(today) }

    /** Stamps and applies a change the way the React app does. */
    private fun Engine.write(c: Change): Change {
        assertNull(c.error, c.error)
        apply(c.drafts.mapIndexed { i, d -> Row(d.tbl, d.id, clock + i, "test", d.data == null, d.data ?: JsonObject(emptyMap())) })
        clock += 1000
        return c
    }

    private fun args(vararg p: Pair<String, Any?>) = buildJsonObject {
        p.forEach { (k, v) ->
            when (v) {
                null -> put(k, kotlinx.serialization.json.JsonNull)
                is String -> put(k, v)
                is Number -> put(k, v)
                is Boolean -> put(k, v)
                is kotlinx.serialization.json.JsonElement -> put(k, v)
                else -> error("bad arg")
            }
        }
    }

    private fun Engine.skyr(): String = write(mutate("createFood", args(
        "name" to "Skyr", "per100" to buildJsonObject { put("ENERGY", 63); put("PROTEIN", 11); put("FAT", 0.2); put("CARBS", 4); put("FIBER", 0) },
        "units" to JsonArray(listOf(buildJsonObject { put("name", "cup (150 g)"); put("grams", 150) })),
    ), clock)).id!!

    @Test
    fun addFoodShowsUpOnTheDayWithTotals() {
        val e = engine()
        val skyr = e.skyr()
        val food = e.db.catalog.getValue(skyr)
        assertEquals("cup (150 g)", food.defaultUnit.name)
        e.write(e.mutate("addSingle", args("date" to "2026-12-01", "slotId" to "breakfast", "foodId" to skyr, "unitId" to food.defaultUnit.id, "amount" to 2.0), clock))
        val day = e.day(today)
        val breakfast = day.sections.first { it.slot.id == "breakfast" }
        assertEquals(1, breakfast.entries.size)
        assertEquals(189, day.summary.calories.planned)
        assertEquals(0, day.summary.calories.eaten)
        assertEquals("2 cup", breakfast.entries.single().amountText)

        val entryId = breakfast.entries.single().id
        e.write(e.mutate("setEaten", args("entryId" to entryId, "eaten" to true), clock))
        assertEquals(189, e.day(today).summary.calories.eaten)
        assertTrue(e.day(today).sections.first { it.slot.id == "breakfast" }.complete)
    }

    @Test
    fun copyPreviewCopiesOneEntryWithChangedAmounts() {
        val e = engine()
        val skyr = e.skyr()
        val g = e.db.catalog.getValue(skyr).gramUnit.id
        val src = e.write(e.mutate("addSingle", args("date" to "2026-11-30", "slotId" to "breakfast", "foodId" to skyr, "unitId" to g, "amount" to 250.0), clock)).id!!
        val portions = JsonArray(listOf(buildJsonObject { put("foodId", skyr); put("unitId", g); put("amount", 300) }))
        val c = e.write(e.mutate("copyEntries", args("entryIds" to JsonArray(listOf(JsonPrimitive(src))), "toDate" to "2026-12-01", "toSlot" to "lunch",
            "portions" to portions, "eaten" to true), clock))
        val copy = e.day(today).sections.first { it.slot.id == "lunch" }.entries.single()
        assertEquals(c.id, copy.id)
        assertEquals(300.0, copy.portions.single().amount)
        assertTrue(copy.eaten)
        // The source keeps its own amount.
        assertEquals(250.0, e.day(today.minusDays(1)).sections.first { it.slot.id == "breakfast" }.entries.single().portions.single().amount)
        // Without portions a copy keeps the amounts and is planned, not eaten.
        e.write(e.mutate("copyEntries", args("entryIds" to JsonArray(listOf(JsonPrimitive(src))), "toDate" to "2026-12-01", "eaten" to true), clock))
        val plain = e.day(today).sections.first { it.slot.id == "breakfast" }.entries.single()
        assertEquals(250.0, plain.portions.single().amount)
        assertEquals(false, plain.eaten)
    }

    @Test
    fun recipeIsPlannedAsAnIndependentCopy() {
        val e = engine()
        val skyr = e.skyr()
        val g = e.db.catalog.getValue(skyr).gramUnit.id
        val recipe = e.write(e.mutate("createRecipe", args("name" to "Bowl", "tags" to JsonArray(listOf(JsonPrimitive("BREAKFAST"))),
            "portions" to JsonArray(listOf(buildJsonObject { put("foodId", skyr); put("unitId", g); put("amount", 200) }))), clock)).id!!
        val entry = e.write(e.mutate("addRecipe", args("date" to "2026-12-01", "slotId" to "breakfast", "recipeId" to recipe), clock)).id!!
        val ing = e.db.entry(entry)!!.portions.single()
        e.write(e.mutate("updatePortion", args("entryId" to entry, "ingredientId" to ing.id, "unitId" to g, "amount" to 300.0), clock))
        assertEquals(200.0, e.db.recipe(recipe)!!.ingredients.single().amount, "template unchanged")
        assertTrue(e.db.entry(entry)!!.edited)
        e.write(e.mutate("saveEntryToTemplate", args("entryId" to entry), clock))
        assertEquals(300.0, e.db.recipe(recipe)!!.ingredients.single().amount)
        assertTrue(!e.db.entry(entry)!!.edited)
    }

    @Test
    fun modelGivesAZoneAfterWeighInsAndSettingsChangeIt() {
        val e = engine()
        val phaseId = "00000000-0000-0000-0000-000000000001"
        e.apply(listOf(Row(Tables.PHASE, phaseId, 1, "phone", false, columns(
            "id" to phaseId, "name" to "Phase 1", "startDate" to today.minusDays(20).toEpochDay(), "endDate" to null,
            "startingMaintenance" to 2600.0, "scaleHistoryOnly" to false,
        ))))
        val rows = (0..20).map { i ->
            val day = today.minusDays(20 - i)
            val id = "m$i"
            Row(Tables.MEASUREMENT, id, 1, "phone", false, columns(
                "id" to id, "time" to (day.toEpochDay() * 86_400_000L + 7 * 3_600_000L), "type" to "WEIGHT", "value" to 80.0 - i * 0.05, "origin" to "scale",
            ))
        }
        e.apply(rows)
        val energy = InsightViews.energy(e.model())
        assertNotNull(energy.zone)
        assertTrue(energy.zone!!.target in 1800..2600, "target ${energy.zone}")
        assertEquals("Phase 1", energy.phase.name)
        val before = energy.zone!!.target
        e.write(e.mutate("saveSettings", args("settings" to WebSettings(goalLowPct = 0.0, goalHighPct = 0.0).toRow()), clock))
        val after = InsightViews.energy(e.model()).zone!!.target
        assertTrue(after > before, "maintain goal raises the target: $before → $after")
        val body = InsightViews.body(e.model(), 0)
        assertEquals(21, body.points.size)
        assertNotNull(body.balance)
    }

    @Test
    fun queriesAnswerJson() {
        val e = engine()
        e.skyr()
        val foods = e.query("foods", args("tab" to "all")).jsonArray
        assertEquals(1, foods.size)
        val voice = e.query("voice", args("text" to "200 Gramm Skyr")).jsonArray
        assertEquals(200.0, voice.single().jsonObject["resolvedAmount"]!!.jsonPrimitive.content.toDouble())
        val effect = e.query("effect", args("date" to "2026-12-01", "portions" to JsonArray(listOf(buildJsonObject {
            put("foodId", e.db.visibleFoods.single().id); put("unitId", e.db.visibleFoods.single().gramUnit.id); put("amount", 100)
        })))).jsonObject
        assertEquals(63, effect["added"]!!.jsonObject["kcal"]!!.jsonPrimitive.int)
        e.query("checkins", JsonObject(emptyMap()))
        e.query("trends", args("range" to 1))
        e.query("settings", JsonObject(emptyMap()))
        e.query("week", JsonObject(emptyMap()))
    }

    @Test
    fun backupImportCarriesTheSettings() {
        val text = """{"format":2,"createdAt":1764000000000,"foods":[],"entries":[],"settings":{"goalLowPct":-0.5,"goalHighPct":-1.0,"fiberMinG":35,"backupFolderUri":"content://x"}}"""
        val r = BackupImport.parse(text, "web")
        val row = r.rows.single { it.tbl == Tables.SETTING }
        val e = engine()
        e.apply(listOf(row))
        assertEquals(35, e.db.settings.fiberMinG)
        assertEquals(-1.0, e.db.settings.goalHighPct)
    }

    private fun offHit(code: String, name: String, brand: String, kcal: Number?, p: Number?, f: Number?, c: Number?, countries: List<String> = emptyList()) =
        buildJsonObject {
            put("code", code); put("product_name", name); put("brands", brand)
            put("countries_tags", JsonArray(countries.map(::JsonPrimitive)))
            put("nutriments", buildJsonObject {
                kcal?.let { put("energy-kcal_100g", it) }; p?.let { put("proteins_100g", it) }
                f?.let { put("fat_100g", it) }; c?.let { put("carbohydrates_100g", it) }
            })
        }

    @Test
    fun openFoodFactsSearchIsRankedDedupedAndPrefersYourCorrection() {
        val e = engine()
        val hits = JsonArray(listOf(
            offHit("4000000000001", "Skyr natur", "Wrongco", 263, 11, 0.2, 4),          // kcal don't match the macros
            offHit("4000000000002", "Skyr", "Nomacros", 63, null, null, null),            // incomplete → hidden
            offHit("4000000000003", "Skyr natur", "Arla", 63, 11, 0.2, 4, listOf("en:germany")),
            offHit("04000000000003", "Skyr Natur", "Arla", 63, 11, 0.2, 4),               // same barcode → merged
            offHit("4000000000004", "Skyr plain", "Faraway", 63, 11, 0.2, 4, listOf("en:iceland")),
        ))
        val r = e.query("offSearch", args("hits" to hits)).jsonObject
        val items = r["items"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Arla", "Faraway", "Wrongco"), items.map { it["brand"]!!.jsonPrimitive.content })
        assertEquals(1, items[0]["merged"]!!.jsonPrimitive.int)
        assertEquals("Calories don't match the macros", items[2]["issues"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(listOf("Nomacros"), r["hidden"]!!.jsonArray.map { it.jsonObject["brand"]!!.jsonPrimitive.content })

        // Save the wrong one and correct its kcal: it becomes "yours", comes first and shows the corrected value.
        val id = e.write(e.mutate("storeOff", args("product" to hits[0]), clock)).id!!
        e.write(e.mutate("updateFood", args("foodId" to id, "name" to "Skyr natur", "per100" to buildJsonObject {
            put("ENERGY", 63); put("PROTEIN", 11); put("FAT", 0.2); put("CARBS", 4)
        }), clock))
        val again = e.query("offSearch", args("hits" to hits)).jsonObject["items"]!!.jsonArray.map { it.jsonObject }
        assertEquals("Wrongco", again[0]["brand"]!!.jsonPrimitive.content)
        assertEquals(true, again[0]["yours"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(63, again[0]["per100"]!!.jsonObject["kcal"]!!.jsonPrimitive.int)
        assertEquals(0, again[0]["issues"]!!.jsonArray.size)
        val food = e.query("food", args("id" to id)).jsonObject["food"]!!.jsonObject
        assertEquals(0, food["issues"]!!.jsonArray.size)
    }

    @Test
    fun builtInFoodsAreSearchedRankedAndStoredOnFirstUse() {
        val e = engine()
        val skyr = e.skyr()
        // Built-in foods show up in search before anything is stored, marked trusted, best match first.
        val hits = e.query("foods", args("q" to "Apfel")).jsonArray.map { it.jsonObject }
        assertEquals("builtin-apple", hits.first()["id"]!!.jsonPrimitive.content)
        assertEquals(true, hits.first()["trusted"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("Skyr", e.query("foods", args("q" to "Skyr")).jsonArray.first().jsonObject["name"]!!.jsonPrimitive.content)
        // The portion step can show it without a row.
        val detail = e.query("food", args("id" to "builtin-apple")).jsonObject
        assertTrue(detail["sourceNote"]!!.jsonPrimitive.content.contains("171688"))

        // First use writes the food and its units with fixed ids, together with the entry.
        val add = e.mutate("addSingle", args("date" to "2026-12-01", "slotId" to "breakfast", "foodId" to "builtin-apple",
            "unitId" to "builtin-apple-u1", "amount" to 1.0), clock)
        assertNull(add.error)
        assertEquals(listOf("food", "serving_unit", "serving_unit", "serving_unit"), add.drafts.take(4).map { it.tbl })
        e.write(add)
        val day = e.day(today)
        assertEquals(95, day.summary.calories.planned) // 182 g × 52 kcal / 100
        assertEquals("BUILT_IN", e.db.live(Tables.FOOD).first { it.id == "builtin-apple" }.data["source"]!!.jsonPrimitive.content)

        // Second use writes no food rows again; the stored copy is searched once, not twice.
        val again = e.mutate("addSingle", args("date" to "2026-12-01", "slotId" to "lunch", "foodId" to "builtin-apple",
            "unitId" to "builtin-apple-u0", "amount" to 100.0), clock)
        assertTrue(again.drafts.none { it.tbl == "serving_unit" })
        e.write(again)
        assertEquals(1, e.query("foods", args("q" to "Apfel")).jsonArray.count { it.jsonObject["id"]!!.jsonPrimitive.content == "builtin-apple" })

        // Hidden, then picked again from search: shown again.
        e.write(e.mutate("hideFood", args("foodId" to "builtin-apple"), clock))
        e.write(e.mutate("addSingle", args("date" to "2026-12-01", "slotId" to "lunch", "foodId" to "builtin-apple",
            "unitId" to "builtin-apple-u0", "amount" to 50.0), clock))
        assertTrue(!e.db.isHidden("builtin-apple"))
        assertTrue(skyr.isNotEmpty())
    }

    @Test
    fun foodsTheUserVerifiedGetTheBadgeRankWithBuiltInFoodsAndStayVerifiedWhenEdited() {
        val e = engine()
        val apfel = buildJsonObject { put("ENERGY", 50); put("PROTEIN", 0.3); put("FAT", 0.1); put("CARBS", 11); put("FIBER", 2) }
        val plain = e.write(e.mutate("createFood", args("name" to "Apfel", "per100" to apfel), clock)).id!!
        val mine = e.write(e.mutate("createFood", args("name" to "Apfel", "per100" to apfel), clock)).id!!
        fun hits() = e.query("foods", args("q" to "Apfel")).jsonArray.map { it.jsonObject }
        fun flag(o: JsonObject, k: String) = o[k]!!.jsonPrimitive.content.toBoolean()
        assertEquals(false, flag(hits().first { it["id"]!!.jsonPrimitive.content == mine }, "trusted"))

        e.write(e.mutate("setVerified", args("foodId" to mine, "verified" to true), clock))
        val ranked = hits()
        val mineHit = ranked.first { it["id"]!!.jsonPrimitive.content == mine }
        assertTrue(flag(mineHit, "trusted") && flag(mineHit, "verified"))
        // Verified foods come before unverified own foods with an equally good match.
        val order = ranked.map { it["id"]!!.jsonPrimitive.content }
        assertTrue(order.indexOf(mine) < order.indexOf(plain))

        // Editing keeps it verified; the detail says so.
        e.write(e.mutate("updateFood", args("foodId" to mine, "name" to "Apfel", "per100" to apfel), clock))
        val food = e.query("food", args("id" to mine)).jsonObject["food"]!!.jsonObject
        assertTrue(flag(food, "verified") && flag(food, "trusted"))

        // It can be taken back, and saved from the editor.
        e.write(e.mutate("setVerified", args("foodId" to mine, "verified" to false), clock))
        assertEquals(false, e.db.catalog.getValue(mine).verified)
        e.write(e.mutate("updateFood", args("foodId" to mine, "name" to "Apfel", "per100" to apfel, "verified" to true), clock))
        assertTrue(e.db.catalog.getValue(mine).verified)
        val created = e.write(e.mutate("createFood", args("name" to "Quark", "per100" to apfel, "verified" to true), clock)).id!!
        assertTrue(e.db.catalog.getValue(created).isTrusted)

        // Built-in foods are verified already.
        assertNotNull(e.mutate("setVerified", args("foodId" to "builtin-apple", "verified" to false), clock).error)
    }

    @Test
    fun voiceFindsBuiltInFoods() {
        val e = engine()
        val r = e.query("voice", args("text" to "200 Gramm Banane")).jsonArray.single().jsonObject
        assertEquals("builtin-banana", r["foodId"]!!.jsonPrimitive.content)
        assertEquals(200.0, r["resolvedAmount"]!!.jsonPrimitive.content.toDouble())
    }
}
