package com.ivy.transaction.invoice

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.focus.onFocusChanged
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dagger.hilt.android.AndroidEntryPoint
import java.io.File
import java.time.format.DateTimeFormatter

/** Separate class so it cannot clash with another library's FileProvider. */
class InvoiceFileProvider : FileProvider()

private const val PREFS = "wallety_invoice"
private const val PREF_KEY = "api_key"
private const val PREF_MODEL = "model"
private const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

@AndroidEntryPoint
class InvoiceActivity : ComponentActivity() {
    private val viewModel: InvoiceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(Modifier.fillMaxSize()) {
                        var showPrices by rememberSaveable { mutableStateOf(false) }
                        if (showPrices) {
                            BackHandler { showPrices = false }
                            PricesScreen(viewModel) { showPrices = false }
                        } else InvoiceScreen(viewModel, onClose = ::finish, onPrices = { showPrices = true }) { count ->
                            Toast.makeText(this, "انحفظ $count مصروف", Toast.LENGTH_LONG).show()
                            setResult(RESULT_OK)
                            finish()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InvoiceScreen(
    vm: InvoiceViewModel,
    onClose: () -> Unit,
    onPrices: () -> Unit,
    onSaved: (Int) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var apiKey by remember { mutableStateOf(prefs.getString(PREF_KEY, "").orEmpty()) }
    var model by remember { mutableStateOf(prefs.getString(PREF_MODEL, DEFAULT_MODEL).orEmpty()) }
    var showSettings by rememberSaveable { mutableStateOf(apiKey.isBlank()) }
    val photo = remember {
        val file = File(context.cacheDir, "invoice/photo.jpg").apply { parentFile?.mkdirs() }
        file to FileProvider.getUriForFile(context, "${context.packageName}.invoice.files", file)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) vm.read(context, photo.second, apiKey.trim(), model.trim())
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.read(context, uri, apiKey.trim(), model.trim())
    }
    val ready = apiKey.isNotBlank() && model.isNotBlank() && !vm.busy

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("تصوير فاتورة", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { showSettings = !showSettings }) { Text("المفتاح") }
                TextButton(onClick = onClose) { Text("إغلاق") }
            }
            if (showSettings) {
                Text("الصورة بتنبعت لشركة Google. بالخطة المجانية ممكن تستخدمها لتحسين منتجاتها ويقرأها موظفين.")
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        prefs.edit().putString(PREF_KEY, it.trim()).apply()
                    },
                    label = { Text("مفتاح Gemini") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        prefs.edit().putString(PREF_MODEL, it.trim()).apply()
                    },
                    label = { Text("اسم النموذج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { camera.launch(photo.second) }, enabled = ready) { Text("📷 تصوير") }
                OutlinedButton(onClick = { gallery.launch("image/*") }, enabled = ready) { Text("من المعرض") }
            }
            if (vm.busy) CircularProgressIndicator(Modifier.padding(8.dp))
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedButton(onClick = onPrices, modifier = Modifier.fillMaxWidth()) { Text("سجل الأسعار") }
            if (vm.rows.isNotEmpty()) {
                SuggestField("المحل", vm.shop, vm.suggestions { it.shop }, Modifier.fillMaxWidth()) { vm.shop = it }
            }
        }

        itemsIndexed(vm.rows, key = { _, row -> row.id }) { index, row ->
            RowCard(vm, index, row)
        }

        if (vm.rows.isNotEmpty()) {
            item { Summary(vm, onSaved) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun RowCard(vm: InvoiceViewModel, index: Int, row: InvoiceRow) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = row.name,
                onValueChange = { vm.update(row.copy(name = it)) },
                label = { Text("السطر ${index + 1} بالفاتورة") },
                modifier = Modifier.fillMaxWidth(),
            )
            SuggestField("المادة", row.product, vm.suggestions { it.product }, Modifier.fillMaxWidth()) {
                vm.update(row.copy(product = it))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SuggestField("النوع", row.type, vm.suggestions { it.type }, Modifier.weight(1f)) {
                    vm.update(row.copy(type = it))
                }
                SuggestField("الشركة", row.brand, vm.suggestions { it.brand }, Modifier.weight(1f)) {
                    vm.update(row.copy(brand = it))
                }
            }
            SizeFields(row, vm::update)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField("الكمية", row.quantity, Modifier.weight(1f)) { vm.update(row.copy(quantity = it)) }
                NumberField("الإجمالي", row.total, Modifier.weight(1f)) { vm.update(row.copy(total = it)) }
            }
            val total = InvoiceMath.parseNumber(row.total)
            val quantity = InvoiceMath.parseNumber(row.quantity)
            if (total != null && quantity != null) {
                InvoiceMath.unitPrice(total, quantity)?.let { Text("سعر الواحدة: ${InvoiceMath.format(it)}") }
                InvoiceMath.pricePerUnit(total, quantity, row.packageSize)?.let {
                    Text("سعر ${PriceBook.unitLabel(row.unit)}: ${InvoiceMath.format(it)}")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Picker(
                    title = "التصنيف",
                    selected = vm.categories.firstOrNull { it.id == row.categoryId }?.name?.value,
                    options = listOf("بدون تصنيف") + vm.categories.map { it.name.value },
                    modifier = Modifier.weight(1f),
                ) { choice -> vm.update(row.copy(categoryId = vm.categories.getOrNull(choice - 1)?.id)) }
                TextButton(onClick = { vm.rows.removeAll { it.id == row.id } }) { Text("حذف") }
            }
        }
    }
}

@Composable
private fun Summary(vm: InvoiceViewModel, onSaved: (Int) -> Unit) {
    Column {
        Text("مجموع السطور: ${InvoiceMath.format(vm.sum)}")
        val printed = vm.printedTotal
        if (printed == null) {
            Text("ما قدرت أقرأ مجموع الفاتورة، قارنه بنفسك.", color = MaterialTheme.colorScheme.error)
        } else {
            val match = InvoiceMath.totalsMatch(vm.sum, printed)
            Text(
                "مجموع الفاتورة: ${InvoiceMath.format(printed)} " + if (match) "✅ مطابق" else "⚠️ في فرق، راجع السطور",
                color = if (match) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
        TextButton(onClick = { vm.rows.add(InvoiceRow()) }) { Text("+ إضافة سطر") }
        vm.invoiceTime?.let { time ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = vm.useInvoiceTime, onCheckedChange = { vm.useInvoiceTime = it })
                Text("استخدم تاريخ الفاتورة: " + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
            }
        }
        Picker(
            title = "الحساب",
            selected = vm.account?.let { "${it.name.value} (${it.asset.code})" },
            options = vm.accounts.map { "${it.name.value} (${it.asset.code})" },
            modifier = Modifier.fillMaxWidth(),
        ) { vm.account = vm.accounts.getOrNull(it) }
        vm.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(onClick = { vm.save(onSaved) }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth()) {
            Text("حفظ ${vm.rows.size} مصروف")
        }
    }
}

@Composable
private fun SizeFields(row: InvoiceRow, onChange: (InvoiceRow) -> Unit) {
    var size by remember(row.id) {
        mutableStateOf(if (row.packageSize > 0) InvoiceMath.format(row.packageSize) else "")
    }
    val units = listOf("kg", "l", "piece")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NumberField("حجم العبوة", size, Modifier.weight(1f)) {
            size = it
            onChange(row.copy(packageSize = InvoiceMath.parseNumber(it) ?: 0.0))
        }
        Picker(
            title = "الوحدة",
            selected = units.firstOrNull { it == row.unit }?.let(::unitName),
            options = units.map(::unitName),
            modifier = Modifier.weight(1f),
        ) { onChange(row.copy(unit = units[it])) }
    }
}

private fun unitName(unit: String) = when (unit) {
    "kg" -> "كيلو"
    "l" -> "لتر"
    else -> "قطعة"
}

@Composable
private fun SuggestField(
    label: String,
    value: String,
    options: List<String>,
    modifier: Modifier,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
        )
        if (focused) {
            val typed = PriceBook.normalize(value)
            options.filter { it != value && PriceBook.normalize(it).contains(typed) }
                .take(4)
                .forEach { option -> TextButton(onClick = { onChange(option) }) { Text(option) } }
        }
    }
}

@Composable
private fun PricesScreen(vm: InvoiceViewModel, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(query, vm.history) {
        PriceBook.groups(vm.history.filter { PriceBook.matches(it, query) })
    }
    val date = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault()) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("سجل الأسعار", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("رجوع") }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("ابحث: معكرونة، زيت، دولامي...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (groups.isEmpty()) Text("ما في أسعار محفوظة بهالاسم.")
        }
        items(groups) { group ->
            val latest = group.latest
            // Only meaningful between items that share a unit and a currency
            val comparable = groups.filter { it.latest.unit == latest.unit && it.latest.asset == latest.asset }
            val cheapest = query.isNotBlank() && comparable.size > 1 && comparable.first() == group
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        PriceBook.displayName(latest.name, latest.product, latest.type, latest.brand),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "آخر سعر ${PriceBook.unitLabel(latest.unit)}: " +
                            "${InvoiceMath.format(latest.price)} ${latest.asset}"
                    )
                    if (cheapest) Text("✅ الأرخص بين نتائج البحث", color = MaterialTheme.colorScheme.primary)
                    group.change?.takeIf { abs(it) >= 0.5 }?.let {
                        Text((if (it > 0) "▲ غلي " else "▼ رخص ") + "${abs(it).roundToInt()}%")
                    }
                    group.history.take(10).forEach {
                        Text("${date.format(it.time)}  •  ${InvoiceMath.format(it.price)}  ${it.shop}")
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier,
    )
}

@Composable
private fun Picker(
    title: String,
    selected: String?,
    options: List<String>,
    modifier: Modifier,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        OutlinedButton(onClick = { open = true }) { Text("$title: ${selected ?: "اختار"}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        open = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}
