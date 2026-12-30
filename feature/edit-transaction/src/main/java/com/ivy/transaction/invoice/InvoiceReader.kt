package com.ivy.transaction.invoice

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ReadItem(
    val name: String,
    val quantity: Double,
    val total: Double,
    val unit: String,
    val packageSize: Double,
    val category: String,
    val product: String,
    val type: String,
    val brand: String,
)

data class ReadInvoice(
    val items: List<ReadItem>,
    val printedTotal: Double?,
    val date: String,
    val shop: String,
)

object InvoiceReader {
    private const val MAX_SIDE = 2400
    private const val JPEG_QUALITY = 85
    private const val TIMEOUT_MS = 90_000

    fun loadJpeg(resolver: ContentResolver, uri: Uri): ByteArray {
        // ImageDecoder also applies the photo's rotation
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                d.setTargetSize(
                    info.size.width * MAX_SIDE / longest,
                    info.size.height * MAX_SIDE / longest
                )
            }
        }
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        return out.toByteArray()
    }

    fun read(
        jpeg: ByteArray,
        apiKey: String,
        model: String,
        categories: List<String>,
        products: List<String>,
        brands: List<String>,
    ): ReadInvoice {
        val prompt = """
            This is a photo of a shop receipt, usually in Arabic. Return JSON only:
            {"items":[{"name":"","quantity":0,"total":0,"unit":"","package_size":0,"category":"","product":"","type":"","brand":""}],
             "total":0,"date":"","shop":""}
            Rules:
            - One item per receipt line. A name may wrap over several printed lines; join it.
            - Keep names exactly as printed. Numbers are plain numbers without separators.
            - "total" of an item is the line total. Top-level "total" is the printed invoice total, 0 if unreadable.
            - "unit" is "kg", "l", "piece" or "" and "package_size" is the size of ONE package in that unit
              (600 ml -> "l", 0.6; 3 x 125 g -> "kg", 0.375; 12 diapers -> "piece", 12).
              Goods sold by weight (fractional quantity) -> "kg", 1.
              Mixed offers or unknown size -> "", 0. Never guess.
            - "category" is one of this list, or "" if none fits: ${JSONArray(categories)}
            - "product" is the generic Arabic name of the goods (معكرونة), "type" the variety (سباكيتي),
              "brand" the manufacturer (دولامي). Use "" when the receipt does not show it. Never guess a brand.
            - Reuse these spellings when they mean the same thing.
              Products: ${JSONArray(products)} Brands: ${JSONArray(brands)}
            - "shop" is the shop name printed at the top, or "".
            - "date" is "yyyy-MM-dd HH:mm" or "".
        """.trimIndent()

        val image = JSONObject()
            .put("mime_type", "image/jpeg")
            .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))
        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", image))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("x-goog-api-key", apiKey)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = connection.responseCode
            if (code !in 200..299) {
                val error = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val message = runCatching {
                    JSONObject(error).getJSONObject("error").getString("message")
                }.getOrDefault(error.take(300))
                throw IOException("HTTP $code: $message")
            }
            return parse(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    // optString turns a JSON null into the word "null"
    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key).trim()

    private fun parse(response: String): ReadInvoice {
        val parts = JSONObject(response).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length())
            .map { parts.getJSONObject(it) }
            .filterNot { it.optBoolean("thought") }
            .joinToString("") { it.optString("text") }
        val json = JSONObject(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1))
        val array = json.getJSONArray("items")
        val items = (0 until array.length()).map {
            val item = array.getJSONObject(it)
            ReadItem(
                name = item.optString("name"),
                quantity = item.optDouble("quantity", 1.0).takeIf(Double::isFinite) ?: 1.0,
                total = item.optDouble("total", 0.0).takeIf(Double::isFinite) ?: 0.0,
                unit = item.optString("unit"),
                packageSize = item.optDouble("package_size", 0.0).takeIf(Double::isFinite) ?: 0.0,
                category = item.optString("category"),
                product = item.text("product"),
                type = item.text("type"),
                brand = item.text("brand"),
            )
        }
        return ReadInvoice(
            items = items,
            printedTotal = json.optDouble("total", 0.0).takeIf { it > 0 },
            date = json.text("date"),
            shop = json.text("shop"),
        )
    }
}
