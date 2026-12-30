package com.ivy.transaction.invoice

import java.util.Locale
import kotlin.math.abs

object InvoiceMath {
    private const val TOLERANCE = 1.0

    /** Accepts Arabic digits, "٫" and "," typed as a decimal or thousands separator. */
    fun parseNumber(text: String): Double? {
        var s = text.trim().map { c ->
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                '٫' -> '.'
                '،' -> ','
                else -> c
            }
        }.joinToString("").replace("٬", "")
        val singleDecimalComma = !s.contains('.') &&
            s.count { it == ',' } == 1 &&
            s.substringAfter(',').length != 3
        s = if (singleDecimalComma) s.replace(',', '.') else s.replace(",", "")
        return s.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun format(value: Double): String {
        val s = String.format(Locale.US, "%.3f", value)
        return s.trimEnd('0').trimEnd('.')
    }

    fun unitPrice(total: Double, quantity: Double): Double? =
        if (quantity > 0) total / quantity else null

    /** packageSize is in kg, liters or pieces. */
    fun pricePerUnit(total: Double, quantity: Double, packageSize: Double): Double? =
        if (quantity > 0 && packageSize > 0) total / quantity / packageSize else null

    fun totalsMatch(sumOfLines: Double, printedTotal: Double): Boolean =
        abs(sumOfLines - printedTotal) <= TOLERANCE
}
