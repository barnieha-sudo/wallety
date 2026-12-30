package com.ivy.transaction.invoice

import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import org.junit.Test

class InvoiceMathTest {
    @Test
    fun `parses numbers`() {
        InvoiceMath.parseNumber("1,097.44") shouldBe 1097.44
        InvoiceMath.parseNumber("4,770") shouldBe 4770.0
        InvoiceMath.parseNumber("0,2") shouldBe 0.2
        InvoiceMath.parseNumber("٣٣١٫٣٦") shouldBe 331.36
        InvoiceMath.parseNumber("abc") shouldBe null
    }

    @Test
    fun `computes unit prices`() {
        InvoiceMath.unitPrice(662.72, 2.0)!! shouldBe (331.36 plusOrMinus 0.001)
        InvoiceMath.pricePerUnit(376.20, 1.0, 0.6)!! shouldBe (627.0 plusOrMinus 0.001)
        InvoiceMath.pricePerUnit(954.0, 0.2, 1.0)!! shouldBe (4770.0 plusOrMinus 0.001)
        InvoiceMath.pricePerUnit(100.0, 1.0, 0.0) shouldBe null
    }

    @Test
    fun `checks totals`() {
        InvoiceMath.totalsMatch(9539.80, 9540.0) shouldBe true
        InvoiceMath.totalsMatch(9539.80, 9600.0) shouldBe false
    }
}
