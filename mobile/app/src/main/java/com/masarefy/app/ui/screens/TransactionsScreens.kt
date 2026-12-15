package com.masarefy.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.masarefy.app.AppContainer
import com.masarefy.app.Routes
import com.masarefy.app.data.Account
import com.masarefy.app.data.ApiException
import com.masarefy.app.data.Category
import com.masarefy.app.data.Transaction
import com.masarefy.app.ui.components.CategoryDot
import com.masarefy.app.ui.components.EmptyState
import com.masarefy.app.ui.components.LoadState
import com.masarefy.app.ui.components.MoneyField
import com.masarefy.app.ui.components.Picker
import com.masarefy.app.ui.components.Pill
import com.masarefy.app.ui.components.ScreenTop
import com.masarefy.app.ui.components.rememberLoader
import com.masarefy.app.ui.theme.LocalBrand
import com.masarefy.app.ui.util.Dates
import com.masarefy.app.ui.util.Money
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun TransactionRow(t: Transaction, onClick: () -> Unit) {
    val b = LocalBrand.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CategoryDot(t.categoryName ?: t.title)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${t.categoryName ?: "غير مصنف"} • ${Dates.dayLabel(t.occurredAt)}",
                    style = MaterialTheme.typography.labelMedium, color = b.inkMuted,
                )
                if (t.status == "pending_review") { Spacer(Modifier.width(6.dp)); Pill("مراجعة", b.warning, b.surface300) }
                if (t.source == "sms") { Spacer(Modifier.width(6.dp)); Pill("رسالة", b.inkMuted, b.surface300) }
            }
        }
        val isTransfer = t.type.startsWith("transfer")
        Text(
            if (isTransfer) Money.format(t.amount) else Money.signed(t.amount, t.isIncomeLike),
            style = MaterialTheme.typography.titleSmall,
            color = when { isTransfer -> b.inkMuted; t.isIncomeLike -> b.positive; else -> MaterialTheme.colorScheme.onSurface },
        )
    }
}

@Composable
fun TransactionsScreen(c: AppContainer, nav: NavController) {
    var query by remember { mutableStateOf("") }
    var debounced by remember { mutableStateOf("") }
    var type by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) { delay(350); debounced = query }
    val loader = rememberLoader(debounced, type) { c.api.transactions(q = debounced.ifBlank { null }, type = type, limit = 100) }

    Column(Modifier.fillMaxSize()) {
        ScreenTop("المعاملات", actions = {
            IconButton(onClick = { nav.navigate(Routes.TRANSFER) }) { Icon(Icons.Outlined.SwapHoriz, "تحويل بين الحسابات") }
        })
        OutlinedTextField(
            query, { query = it }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("ابحث باسم التاجر أو الوصف") },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(null to "الكل", "expense" to "مصروفات", "income" to "دخل").forEach { (v, l) ->
                FilterChip(selected = type == v, onClick = { type = v }, label = { Text(l) })
            }
        }
        LoadState(loader) { page ->
            if (page.items.isEmpty()) EmptyState("مفيش معاملات", if (debounced.isNotBlank()) "جرّب كلمة بحث تانية." else "سجّل أول معاملة من زر +", "إضافة معاملة") { nav.navigate(Routes.ADD_TX) }
            else LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp)) {
                item { Text("${page.total} معاملة", style = MaterialTheme.typography.labelMedium, color = LocalBrand.current.inkMuted) }
                items(page.items, key = { it.transactionId }) { t ->
                    TransactionRow(t) { nav.navigate(Routes.editTx(t.transactionId)) }
                    HorizontalDivider(color = LocalBrand.current.border)
                }
            }
        }
    }
}

private data class FormData(val accounts: List<Account>, val categories: List<Category>, val tx: Transaction?)

/** إضافة معاملة يدوية أو تعديلها/تصحيح فئتها/حذفها. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionFormScreen(c: AppContainer, nav: NavController, id: String?) {
    val loader = rememberLoader(id) {
        coroutineScope {
            val a = async { c.api.accounts().filter { !it.isArchived } }
            val cat = async { c.api.categories() }
            val t = async { id?.let { c.api.transaction(it) } }
            FormData(a.await(), cat.await(), t.await())
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTop(if (id == null) "معاملة جديدة" else "تفاصيل المعاملة", onBack = { nav.popBackStack() })
        LoadState(loader) { d -> TxForm(c, nav, d) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TxForm(c: AppContainer, nav: NavController, d: FormData) {
    val b = LocalBrand.current
    val scope = rememberCoroutineScope()
    val t = d.tx
    val editable = t == null || !(t.type.startsWith("transfer"))
    var type by remember { mutableStateOf(t?.type?.takeIf { it == "income" } ?: "expense") }
    var amount by remember { mutableStateOf(t?.let { Money.toInput(it.amount) } ?: "") }
    var account by remember { mutableStateOf(d.accounts.firstOrNull { it.accountId == t?.accountId } ?: d.accounts.firstOrNull()) }
    var category by remember { mutableStateOf(d.categories.firstOrNull { it.categoryId == t?.categoryId }) }
    var merchant by remember { mutableStateOf(t?.merchant.orEmpty()) }
    var note by remember { mutableStateOf(t?.description.orEmpty()) }
    var date by remember { mutableStateOf(t?.let { Dates.parseInstant(it.occurredAt).atZone(Dates.cairo).toLocalDate() } ?: Dates.today()) }
    var showDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var refund by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        val amt = Money.parse(amount) ?: run { error = "اكتب مبلغ صحيح"; return }
        val acc = account ?: run { error = "اختار الحساب"; return }
        busy = true; error = null
        scope.launch {
            try {
                // نحتفظ بنفس الساعة لو التاريخ ما اتغيرش، وإلا الساعة 12 الضهر
                val iso = if (t != null && Dates.parseInstant(t.occurredAt).atZone(Dates.cairo).toLocalDate() == date) t.occurredAt
                          else if (date == Dates.today()) Dates.nowIso() else Dates.isoAt(date)
                if (t == null) c.api.createTransaction(type, amt, iso, acc.accountId, category?.categoryId, merchant.ifBlank { null }, note.ifBlank { null })
                else c.api.updateTransaction(t.transactionId, amt, iso, acc.accountId, category?.categoryId, merchant.ifBlank { null }, note.ifBlank { null })
                nav.popBackStack()
            } catch (e: ApiException) { error = e.message } finally { busy = false }
        }
    }

    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (t != null) {
            if (t.status == "pending_review") Pill("بانتظار المراجعة — مش محسوبة في التحليل", b.warning, b.surface300)
            if (t.possibleDuplicateOf != null) Text("ممكن تكون مكررة مع معاملة تانية بنفس المبلغ.", color = b.warning, style = MaterialTheme.typography.labelLarge)
            if (t.categorySource == "rule" || t.categorySource == "model") {
                Text("الفئة اقترحها النظام${t.categoryConfidence?.let { " (ثقة ${(it * 100).toInt()}%)" } ?: ""} — غيّرها لو غلط.",
                    color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
            }
        }
        if (!editable) {
            Text("ده جزء من تحويل بين حساباتك، ومش بيتحسب مصروف. لتعديله احذفه واعمله من جديد.", color = b.inkMuted)
        } else {
            if (t == null) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(type == "expense", { type = "expense"; category = null }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("مصروف") }
                    SegmentedButton(type == "income", { type = "income"; category = null }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("دخل") }
                }
            }
            MoneyField(amount, { amount = it }, "المبلغ", isError = error != null && Money.parse(amount) == null)
            OutlinedTextField(merchant, { merchant = it }, label = { Text(if (type == "income") "المصدر" else "التاجر / المكان") },
                supportingText = { if (t == null && type == "expense") Text("لو سبت الفئة فاضية هنقترحها من اسم التاجر") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Picker("الفئة", d.categories.filter { it.transactionType == (if (t?.type == "refund") "expense" else type) }, category, { it.name }, { category = it },
                placeholder = "بدون (اقتراح تلقائي)")
            Picker("الحساب", d.accounts, account, { it.name }, { account = it })
            OutlinedButton(onClick = { showDate = true }, modifier = Modifier.fillMaxWidth()) { Text("التاريخ: ${Dates.fullDate(date.toString())}") }
            OutlinedTextField(note, { note = it }, label = { Text("ملاحظة") }, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = b.danger) }
            Button(onClick = ::save, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (t == null) "حفظ" else "حفظ التعديل") }
        }
        if (t != null) {
            if (t.status == "pending_review") {
                OutlinedButton(onClick = {
                    scope.launch { runCatching { c.api.confirm(t.transactionId, category?.categoryId) }; nav.popBackStack() }
                }, modifier = Modifier.fillMaxWidth()) { Text("تأكيد المعاملة") }
            }
            if (t.type == "expense") OutlinedButton(onClick = { refund = true }, modifier = Modifier.fillMaxWidth()) { Text("تسجيل استرداد") }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Delete, null, tint = b.danger); Spacer(Modifier.width(4.dp)); Text("حذف", color = b.danger)
            }
        }
    }

    if (showDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = { TextButton(onClick = {
                st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                showDate = false
            }) { Text("تم") } },
        ) { DatePicker(st) }
    }
    if (confirmDelete && t != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("حذف المعاملة؟") },
            text = { Text(if (t.isObligationPayment) "دي دفعة التزام، والاستحقاق هيرجع غير مدفوع." else "هتتشال من كل الحسابات والتقارير.") },
            confirmButton = { TextButton(onClick = {
                scope.launch { runCatching { c.api.deleteTransaction(t.transactionId) }; confirmDelete = false; nav.popBackStack() }
            }) { Text("حذف", color = b.danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } },
        )
    }
    if (refund && t != null) {
        var r by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { refund = false },
            title = { Text("استرداد من ${t.title}") },
            text = { Column { MoneyField(r, { r = it }, "المبلغ المسترد"); err?.let { Text(it, color = b.danger) } } },
            confirmButton = { TextButton(onClick = {
                val v = Money.parse(r) ?: return@TextButton
                scope.launch {
                    try { c.api.refund(t.transactionId, v, Dates.nowIso()); refund = false; nav.popBackStack() }
                    catch (e: ApiException) { err = e.message }
                }
            }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { refund = false }) { Text("إلغاء") } },
        )
    }
}

/** تحويل بين حساباتك (مثل سحب نقدي من البنك) — لا يُحتسب مصروفًا. */
@Composable
fun TransferScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope()
    val loader = rememberLoader { c.api.accounts().filter { !it.isArchived } }
    Column(Modifier.fillMaxSize()) {
        ScreenTop("تحويل بين حساباتك", onBack = { nav.popBackStack() })
        LoadState(loader) { accounts ->
            var from by remember { mutableStateOf(accounts.firstOrNull { it.type != "cash" } ?: accounts.firstOrNull()) }
            var to by remember { mutableStateOf(accounts.firstOrNull { it.type == "cash" }) }
            var amount by remember { mutableStateOf("") }
            var error by remember { mutableStateOf<String?>(null) }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("السحب من الـ ATM أو نقل فلوس بين حساباتك مش مصروف، فمش هيأثر على المتاح.", color = LocalBrand.current.inkMuted)
                Picker("من", accounts, from, { it.name }, { from = it })
                Picker("إلى", accounts, to, { it.name }, { to = it })
                MoneyField(amount, { amount = it }, "المبلغ")
                error?.let { Text(it, color = LocalBrand.current.danger) }
                Button(
                    enabled = from != null && to != null && from != to && Money.parse(amount) != null,
                    onClick = {
                        scope.launch {
                            try { c.api.transfer(from!!.accountId, to!!.accountId, Money.parse(amount)!!, Dates.nowIso(), null); nav.popBackStack() }
                            catch (e: ApiException) { error = e.message }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("تحويل") }
            }
        }
    }
}

/** قائمة المراجعة: معاملات من رسائل غير واضحة أو مكررة محتملة. */
@Composable
fun ReviewScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope()
    val loader = rememberLoader {
        coroutineScope {
            val q = async { c.api.reviewQueue().items }
            val cats = async { c.api.categories().filter { it.transactionType == "expense" } }
            q.await() to cats.await()
        }
    }
    val b = LocalBrand.current
    Column(Modifier.fillMaxSize()) {
        ScreenTop("المراجعة", onBack = { nav.popBackStack() })
        LoadState(loader) { (items, cats) ->
            if (items.isEmpty()) EmptyState("كله تمام", "مفيش معاملات محتاجة مراجعة.")
            else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text("المعاملات دي مش داخلة في الحسابات لحد ما تأكدها.", color = b.inkMuted) }
                items(items, key = { it.transactionId }) { t ->
                    var cat by remember(t.transactionId) { mutableStateOf(cats.firstOrNull { it.categoryId == t.categoryId }) }
                    com.masarefy.app.ui.components.SectionCard {
                        Row { Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(Money.format(t.amount), style = MaterialTheme.typography.titleSmall) }
                        Text("${Dates.dayLabel(t.occurredAt)} • ${t.accountName.orEmpty()}", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                        if (t.possibleDuplicateOf != null) Text("فيه معاملة تانية بنفس المبلغ في نفس اليوم — ممكن تكون مكررة.", color = b.warning, style = MaterialTheme.typography.labelLarge)
                        if (t.description != null) Text(t.description, color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(8.dp))
                        if (t.type == "expense") Picker("الفئة", cats, cat, { it.name }, { cat = it })
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { scope.launch { runCatching { c.api.confirm(t.transactionId, cat?.categoryId) }; loader.reload() } }) { Text("تأكيد") }
                            OutlinedButton(onClick = { scope.launch { runCatching { c.api.reject(t.transactionId) }; loader.reload() } }) { Text("مش معاملة / مكررة") }
                            TextButton(onClick = { nav.navigate(Routes.editTx(t.transactionId)) }) { Text("تعديل") }
                        }
                    }
                }
            }
        }
    }
}

@Suppress("unused") private fun LocalDate.isToday() = this == Dates.today()
