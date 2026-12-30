package com.ivy.transaction.invoice

import io.kotest.matchers.shouldBe
import org.junit.Test
import java.time.Instant

class PriceBookTest {
    private val day1 = Instant.parse("2026-12-01T10:00:00Z")
    private val day2 = Instant.parse("2026-12-20T10:00:00Z")

    private fun record(price: Double, time: Instant): PriceRecord {
        val description = PriceBook.description(
            "معكرونة سباكيتي دولامي 1 كغ", "معكرونة", "سباكيتي", "دولامي", "المول", "kg", price
        )
        return PriceBook.parse(
            "معكرونة سباكيتي - دولامي (1 × $price)".replace(".0)", ")"),
            description,
            "SYP",
            time
        )!!
    }

    @Test
    fun `saves and reads back product details`() {
        val result = record(133.76, day1)
        result.product shouldBe "معكرونة"
        result.brand shouldBe "دولامي"
        result.unit shouldBe "kg"
        result.price shouldBe 133.76
        result.shop shouldBe "المول"
    }

    @Test
    fun `reads expenses saved by the previous version`() {
        val result = PriceBook.parse("زيت 1لتر (2 × 331.36)", null, "SYP", day1)!!
        result.name shouldBe "زيت 1لتر"
        result.unit shouldBe PriceBook.PACKAGE
        result.price shouldBe 331.36
        PriceBook.parse("غداء", null, "SYP", day1) shouldBe null
    }

    @Test
    fun `searches and compares`() {
        val records = listOf(record(100.0, day1), record(120.0, day2))
        PriceBook.matches(records[0], "معكرونه دولامي") shouldBe true
        PriceBook.matches(records[0], "زيت") shouldBe false
        val group = PriceBook.groups(records).single()
        group.latest.price shouldBe 120.0
        group.change shouldBe 20.0
        PriceBook.remembered(records, "معكرونه سباكيتي دولامي 1 كغ")?.brand shouldBe "دولامي"
    }
}
