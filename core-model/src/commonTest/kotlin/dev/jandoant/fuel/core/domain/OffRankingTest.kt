package dev.jandoant.fuel.core.domain

import dev.jandoant.fuel.core.domain.OffRanking.Facts
import dev.jandoant.fuel.core.model.Nutrient
import dev.jandoant.fuel.core.model.Nutrients
import dev.jandoant.fuel.core.model.ValueIssue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OffRankingTest {
    private val skyr = Nutrients.of(Nutrient.ENERGY to 63.0, Nutrient.PROTEIN to 11.0, Nutrient.FAT to 0.2, Nutrient.CARBS to 4.0)
    private val wrong = Nutrients.of(Nutrient.ENERGY to 263.0, Nutrient.PROTEIN to 11.0, Nutrient.FAT to 0.2, Nutrient.CARBS to 4.0)
    private val kcalOnly = Nutrients.of(Nutrient.ENERGY to 63.0)

    private fun rank(vararg f: Facts) = OffRanking.rank(f.toList()) { it }
    private fun Facts.n() = name + (brand?.let { " ($it)" } ?: "")

    @Test fun `incomplete hits are hidden, not dropped`() {
        val r = rank(Facts("1000001", "Skyr", "A", kcalOnly), Facts("1000002", "Skyr natur", "B", skyr))
        assertEquals(listOf("Skyr natur (B)"), r.shown.map { it.item.n() })
        assertEquals(listOf("Skyr (A)"), r.hidden.map { it.item.n() })
    }

    @Test fun `implausible values sink below plausible ones and carry the issue`() {
        val r = rank(Facts("1000001", "Skyr", "A", wrong), Facts("1000002", "Skyr natur", "B", skyr))
        assertEquals(listOf("Skyr natur (B)", "Skyr (A)"), r.shown.map { it.item.n() })
        assertEquals(listOf(ValueIssue.ENERGY_MISMATCH), r.shown[1].issues)
    }

    @Test fun `products sold here and with a local name come first`() {
        val r = rank(
            Facts("1000001", "Skyr plain", "Icelandic", skyr),
            Facts("1000002", "Skyr natur", "Arla", skyr, soldHere = true, localName = true),
        )
        assertEquals("Arla", r.shown.first().item.brand)
    }

    @Test fun `relevance order breaks ties`() {
        val r = rank(Facts("1000001", "Skyr 1", "A", skyr), Facts("1000002", "Skyr 2", "B", skyr), Facts("1000003", "Skyr 3", "C", skyr))
        assertEquals(listOf("A", "B", "C"), r.shown.map { it.item.brand })
    }

    @Test fun `popular products rank higher, capped`() {
        val quiet = OffRanking.score(Facts("1", "x", null, skyr), 0)
        val loud = OffRanking.score(Facts("1", "x", null, skyr, scans = 1_000_000), 0)
        assertEquals(OffRanking.MAX_POPULARITY, loud - quiet, 1e-9)
    }

    @Test fun `same barcode is merged, the complete copy wins`() {
        val r = rank(Facts("04011800", "Skyr", "Arla", kcalOnly), Facts("4011800", "Skyr Natur", "Arla", skyr))
        assertEquals(1, r.shown.size + r.hidden.size)
        assertEquals("Skyr Natur", r.shown.single().item.name)
        assertEquals(1, r.shown.single().merged)
    }

    @Test fun `same name and brand is merged, the plausible copy wins`() {
        val r = rank(
            Facts("1000001", "Skyr Natur", "Arla", wrong),
            Facts("1000002", "skyr  natur", "ARLA", skyr),
            Facts("1000003", "Skyr Natur", "Milbona", skyr),
        )
        assertEquals(listOf("1000002", "1000003"), r.shown.map { it.item.barcode })
        assertEquals(1, r.shown[0].merged)
    }

    @Test fun `country tags`() {
        assertEquals("en:germany", OffRanking.countryTag("de"))
        assertEquals("en:united-kingdom", OffRanking.countryTag("uk"))
        assertNull(OffRanking.countryTag("world"))
    }

    @Test fun `short or zero barcodes are not merged by barcode`() {
        assertNull(OffRanking.barcodeKey("000"))
        assertTrue(OffRanking.barcodeKey("4011800")!!.isNotEmpty())
    }
}
