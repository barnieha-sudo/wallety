package com.ivy.transaction.invoice

import java.time.Instant

/**
 * Product details are kept as "key: value" lines in the expense description,
 * so they are part of the normal backup and need no database change.
 */
data class PriceRecord(
    val name: String,
    val product: String,
    val type: String,
    val brand: String,
    val shop: String,
    /** "kg", "l", "piece", "" or [PriceBook.PACKAGE] when the size is unknown. */
    val unit: String,
    val price: Double,
    val asset: String,
    val time: Instant,
)

data class PriceGroup(val history: List<PriceRecord>) {
    val latest: PriceRecord get() = history.first()

    /** Change in percent compared with the previous purchase. */
    val change: Double?
        get() = history.getOrNull(1)?.price?.takeIf { it > 0 }
            ?.let { (latest.price - it) / it * 100 }
}

object PriceBook {
    const val PACKAGE = "package"

    private const val PRODUCT = "المادة"
    private const val TYPE = "النوع"
    private const val BRAND = "الشركة"
    private const val SHOP = "المحل"
    private const val RAW = "الاسم بالفاتورة"
    private val TITLE = Regex("""^(.*) \(([0-9.]+) × ([0-9.]+)\)$""")

    fun unitLabel(unit: String): String = when (unit) {
        "kg" -> "الكيلو"
        "l" -> "اللتر"
        "piece" -> "القطعة"
        PACKAGE -> "العبوة"
        else -> "الوحدة"
    }

    fun displayName(name: String, product: String, type: String, brand: String): String {
        if (product.isBlank()) return name.trim()
        val base = listOf(product.trim(), type.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        return if (brand.isBlank()) base else "$base - ${brand.trim()}"
    }

    @Suppress("LongParameterList")
    fun description(
        name: String,
        product: String,
        type: String,
        brand: String,
        shop: String,
        unit: String,
        perUnit: Double?,
    ): String = buildList {
        if (perUnit != null) add("سعر ${unitLabel(unit)}: ${InvoiceMath.format(perUnit)}")
        listOf(PRODUCT to product, TYPE to type, BRAND to brand, SHOP to shop, RAW to name)
            .filter { it.second.isNotBlank() }
            .forEach { add("${it.first}: ${it.second.trim().replace('\n', ' ')}") }
    }.joinToString("\n")

    fun parse(title: String?, description: String?, asset: String, time: Instant): PriceRecord? {
        val match = TITLE.matchEntire(title.orEmpty()) ?: return null
        val fields = description.orEmpty().lines()
            .filter { it.contains(": ") }
            .associate { it.substringBefore(": ") to it.substringAfter(": ") }
        val unit = listOf("kg", "l", "piece", "").firstOrNull { "سعر ${unitLabel(it)}" in fields }
        val price = if (unit != null) {
            InvoiceMath.parseNumber(fields.getValue("سعر ${unitLabel(unit)}"))
        } else {
            match.groupValues[3].toDoubleOrNull()
        } ?: return null
        return PriceRecord(
            name = fields[RAW] ?: match.groupValues[1],
            product = fields[PRODUCT].orEmpty(),
            type = fields[TYPE].orEmpty(),
            brand = fields[BRAND].orEmpty(),
            shop = fields[SHOP].orEmpty(),
            unit = unit ?: PACKAGE,
            price = price,
            asset = asset,
            time = time,
        )
    }

    /** Makes "معكرونة" and "معكرونه" compare as equal. */
    fun normalize(text: String): String = text.lowercase()
        .replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .replace(Regex("[أإآ]"), "ا")
        .replace('ة', 'ه')
        .replace('ى', 'ي')
        .trim()
        .replace(Regex("\\s+"), " ")

    fun matches(record: PriceRecord, query: String): Boolean {
        val text = normalize(
            listOf(record.name, record.product, record.type, record.brand, record.shop)
                .joinToString(" ")
        )
        return normalize(query).split(" ").all { it in text }
    }

    /** The latest correction made for the same printed name. */
    fun remembered(records: List<PriceRecord>, name: String): PriceRecord? = records
        .filter { it.product.isNotBlank() && normalize(it.name) == normalize(name) }
        .maxByOrNull { it.time }

    fun groups(records: List<PriceRecord>): List<PriceGroup> = records
        .groupBy {
            listOf(displayName(it.name, it.product, it.type, it.brand), it.unit, it.asset)
                .joinToString("|") { part -> normalize(part) }
        }
        .values
        .map { group -> PriceGroup(group.sortedByDescending { it.time }) }
        .sortedWith(compareBy({ it.latest.asset }, { it.latest.unit }, { it.latest.price }))
}
