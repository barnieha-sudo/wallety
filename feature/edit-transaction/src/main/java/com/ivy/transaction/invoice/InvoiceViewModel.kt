package com.ivy.transaction.invoice

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ivy.data.model.Account
import com.ivy.data.model.Category
import com.ivy.data.model.CategoryId
import com.ivy.data.model.Expense
import com.ivy.data.model.PositiveValue
import com.ivy.data.model.TransactionId
import com.ivy.data.model.TransactionMetadata
import com.ivy.data.model.primitive.NotBlankTrimmedString
import com.ivy.data.model.primitive.PositiveDouble
import com.ivy.data.repository.AccountRepository
import com.ivy.data.repository.CategoryRepository
import com.ivy.data.repository.TransactionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject

data class InvoiceRow(
    val id: UUID = UUID.randomUUID(),
    val name: String = "",
    val quantity: String = "1",
    val total: String = "",
    val unit: String = "",
    val packageSize: Double = 0.0,
    val categoryId: CategoryId? = null,
    val product: String = "",
    val type: String = "",
    val brand: String = "",
)

private const val MAX_HINTS = 80

@HiltViewModel
class InvoiceViewModel @Inject constructor(
    private val accountRepository: AccountRepository,
    private val categoryRepository: CategoryRepository,
    private val transactionRepository: TransactionRepository,
) : ViewModel() {

    val rows = mutableStateListOf<InvoiceRow>()
    var accounts by mutableStateOf(emptyList<Account>())
        private set
    var categories by mutableStateOf(emptyList<Category>())
        private set
    var account by mutableStateOf<Account?>(null)
    var shop by mutableStateOf("")
    var history by mutableStateOf(emptyList<PriceRecord>())
        private set
    var printedTotal by mutableStateOf<Double?>(null)
        private set
    var invoiceTime by mutableStateOf<LocalDateTime?>(null)
        private set
    var useInvoiceTime by mutableStateOf(true)
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    init {
        viewModelScope.launch {
            accounts = accountRepository.findAll()
            categories = categoryRepository.findAll()
            history = transactionRepository.findAll().filterIsInstance<Expense>().mapNotNull {
                PriceBook.parse(it.title?.value, it.description?.value, it.value.asset.code, it.time)
            }
        }
    }

    val sum: Double
        get() = rows.sumOf { InvoiceMath.parseNumber(it.total) ?: 0.0 }

    /** Saved values, most used first. */
    fun suggestions(field: (PriceRecord) -> String): List<String> = history
        .map(field)
        .filter { it.isNotBlank() }
        .groupingBy { it }
        .eachCount()
        .entries
        .sortedByDescending { it.value }
        .map { it.key }

    fun update(row: InvoiceRow) {
        val index = rows.indexOfFirst { it.id == row.id }
        if (index >= 0) rows[index] = row
    }

    fun read(context: Context, uri: Uri, apiKey: String, model: String) {
        if (busy) return
        busy = true
        message = null
        val app = context.applicationContext
        val names = categories.map { it.name.value }
        val products = suggestions { it.product }.take(MAX_HINTS)
        val brands = suggestions { it.brand }.take(MAX_HINTS)
        viewModelScope.launch {
            try {
                val invoice = withContext(Dispatchers.IO) {
                    val jpeg = InvoiceReader.loadJpeg(app.contentResolver, uri)
                    InvoiceReader.read(jpeg, apiKey, model, names, products, brands)
                }
                rows.clear()
                rows.addAll(
                    invoice.items.map { item ->
                        val known = PriceBook.remembered(history, item.name)
                        InvoiceRow(
                            product = known?.product ?: item.product,
                            type = known?.type ?: item.type,
                            brand = known?.brand ?: item.brand,
                            name = item.name,
                            quantity = InvoiceMath.format(item.quantity),
                            total = InvoiceMath.format(item.total),
                            unit = item.unit,
                            packageSize = item.packageSize,
                            categoryId = categories.firstOrNull { it.name.value == item.category }?.id,
                        )
                    }
                )
                printedTotal = invoice.printedTotal
                shop = invoice.shop
                invoiceTime = parseTime(invoice.date)
                if (rows.isEmpty()) message = "ما قدرت أقرأ أي مادة. جرّب صورة أوضح."
            } catch (e: Exception) {
                message = "فشلت القراءة: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    private fun parseTime(text: String): LocalDateTime? = runCatching {
        LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrNull()?.takeIf { it.isBefore(LocalDateTime.now().plusDays(1)) }

    fun save(onSaved: (Int) -> Unit) {
        if (busy) return
        val selected = account
        if (selected == null) {
            message = "اختار الحساب أولاً."
            return
        }
        val time = invoiceTime?.takeIf { useInvoiceTime }
            ?.atZone(ZoneId.systemDefault())?.toInstant()
            ?: Instant.now()
        val expenses = rows.mapIndexedNotNull { index, row ->
            toExpense(row, selected, time) ?: run {
                message = "السطر ${index + 1} ناقص: لازم اسم وكمية وإجمالي أكبر من صفر."
                return
            }
        }
        if (expenses.isEmpty()) return
        busy = true
        viewModelScope.launch {
            try {
                transactionRepository.saveMany(expenses)
                onSaved(expenses.size)
            } catch (e: Exception) {
                busy = false
                message = "فشل الحفظ: ${e.message}"
            }
        }
    }

    private fun toExpense(row: InvoiceRow, account: Account, time: Instant): Expense? {
        val total = InvoiceMath.parseNumber(row.total) ?: return null
        val quantity = InvoiceMath.parseNumber(row.quantity) ?: return null
        val amount = PositiveDouble.from(total).getOrNull() ?: return null
        val unitPrice = InvoiceMath.unitPrice(total, quantity) ?: return null
        val name = row.name.trim().ifEmpty { return null }
        val label = PriceBook.displayName(name, row.product, row.type, row.brand)
        val title = "$label (${InvoiceMath.format(quantity)} × ${InvoiceMath.format(unitPrice)})"
        val details = PriceBook.description(
            name = name,
            product = row.product,
            type = row.type,
            brand = row.brand,
            shop = shop,
            unit = row.unit,
            perUnit = InvoiceMath.pricePerUnit(total, quantity, row.packageSize),
        )
        return Expense(
            id = TransactionId(UUID.randomUUID()),
            title = NotBlankTrimmedString.from(title).getOrNull(),
            description = NotBlankTrimmedString.from(details).getOrNull(),
            category = row.categoryId,
            time = time,
            settled = true,
            metadata = TransactionMetadata(
                recurringRuleId = null,
                paidForDateTime = null,
                loanId = null,
                loanRecordId = null
            ),
            tags = emptyList(),
            value = PositiveValue(amount = amount, asset = account.asset),
            account = account.id,
        )
    }
}
