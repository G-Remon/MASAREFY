package com.masarefy.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.masarefy.app.AppContainer
import com.masarefy.app.data.Account
import com.masarefy.app.data.ApiException
import com.masarefy.app.data.Budget
import com.masarefy.app.data.Category
import com.masarefy.app.data.Goal
import com.masarefy.app.data.Obligation
import com.masarefy.app.data.Occurrence
import com.masarefy.app.ui.components.EmptyState
import com.masarefy.app.ui.components.Labeled
import com.masarefy.app.ui.components.LoadState
import com.masarefy.app.ui.components.MoneyField
import com.masarefy.app.ui.components.Picker
import com.masarefy.app.ui.components.ScreenTop
import com.masarefy.app.ui.components.SectionCard
import com.masarefy.app.ui.components.SectionTitle
import com.masarefy.app.ui.components.UsageBar
import com.masarefy.app.ui.components.rememberLoader
import com.masarefy.app.ui.theme.LocalBrand
import com.masarefy.app.ui.util.Dates
import com.masarefy.app.ui.util.Money
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PlanScreen(c: AppContainer) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        ScreenTop("التخطيط")
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("الميزانية", "الالتزامات", "الأهداف").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
        }
        when (tab) { 0 -> BudgetTab(c); 1 -> ObligationsTab(c); else -> GoalsTab(c) }
    }
}

// =================================================================== الميزانية
@Composable
private fun BudgetTab(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val loader = rememberLoader {
        coroutineScope {
            val b = async { c.api.currentBudget() }
            val cats = async { c.api.categories().filter { it.transactionType == "expense" } }
            b.await() to cats.await()
        }
    }
    LoadState(loader) { (budget, cats) ->
        var savings by remember(budget.budgetId) { mutableStateOf(Money.toInput(budget.savingsAllocation)) }
        var opening by remember(budget.budgetId) { mutableStateOf(Money.toInput(budget.openingAllocation)) }
        val limits = remember(budget.budgetId) {
            mutableStateMapOf<String, String>().apply { budget.limits.forEach { put(it.categoryId, Money.toInput(it.amountLimit)) } }
        }
        var msg by remember { mutableStateOf<String?>(null) }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                SectionCard {
                    Text("الدورة: ${Dates.dateLabel(budget.periodStart)} – ${Dates.dateLabel(budget.periodEnd)}", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    MoneyField(opening, { opening = it }, "فلوس معاك من الشهر اللي فات (مخصص بداية الدورة)")
                    Spacer(Modifier.height(8.dp))
                    MoneyField(savings, { savings = it }, "هتدخر كام الدورة دي؟")
                    Text("مخصص الادخار بيتخصم من المتاح للصرف.", color = LocalBrand.current.inkMuted, style = MaterialTheme.typography.labelMedium)
                }
            }
            item { SectionTitle("حدود الفئات (اختياري)") }
            items(cats, key = { it.categoryId }) { cat ->
                MoneyField(limits[cat.categoryId] ?: "", { limits[cat.categoryId] = it }, cat.name)
            }
            item {
                msg?.let { Text(it, color = LocalBrand.current.brand) }
                Button(onClick = {
                    scope.launch {
                        try {
                            c.api.setAllocations(parseOrZero(opening), parseOrZero(savings))
                            c.api.setLimits(limits.mapNotNull { (k, v) -> Money.parse(v)?.let { k to it } }.toMap())
                            msg = "اتحفظ ✓"
                        } catch (e: ApiException) { msg = e.message }
                    }
                }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("حفظ الميزانية") }
            }
        }
    }
}

private fun parseOrZero(s: String) = if (s.isBlank() || s.trim() == "0") 0L else Money.parse(s) ?: 0L

// =================================================================== الالتزامات
private data class ObData(val obligations: List<Obligation>, val upcoming: List<Occurrence>, val accounts: List<Account>)

private val kinds = listOf("rent" to "إيجار", "bill" to "فاتورة", "subscription" to "اشتراك", "installment" to "قسط", "other" to "أخرى")
private val recurrences = listOf("monthly" to "شهري", "weekly" to "أسبوعي", "yearly" to "سنوي", "once" to "مرة واحدة")

@Composable
private fun ObligationsTab(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = LocalBrand.current
    val loader = rememberLoader {
        coroutineScope {
            val o = async { c.api.obligations() }
            val u = async { c.api.occurrences(status = "unpaid", to = Dates.today().plusDays(45).toString()) }
            val a = async { c.api.accounts().filter { !it.isArchived } }
            ObData(o.await(), u.await(), a.await())
        }
    }
    var adding by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf<Occurrence?>(null) }
    LoadState(loader) { d ->
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("+ التزام جديد (إيجار، فاتورة، قسط، اشتراك)") } }
            item { SectionTitle("مستحق قريب") }
            if (d.upcoming.isEmpty()) item { Text("مفيش استحقاقات في الـ 45 يوم الجايين.", color = b.inkMuted) }
            items(d.upcoming, key = { it.occurrenceId }) { o ->
                val overdue = o.dueDate < Dates.today().toString()
                SectionCard {
                    Row { Text(o.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(Money.format(o.amount), style = MaterialTheme.typography.titleSmall) }
                    Text((if (overdue) "متأخر — " else "") + Dates.fullDate(o.dueDate), color = if (overdue) b.danger else b.inkMuted, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { paying = o }) { Text("دفعت") }
                        TextButton(onClick = { scope.launch { runCatching { c.api.skipOccurrence(o.occurrenceId) }; loader.reload() } }) { Text("تخطي المرة دي") }
                    }
                }
            }
            item { SectionTitle("كل الالتزامات") }
            items(d.obligations, key = { it.obligationId }) { o ->
                SectionCard {
                    Row { Text(o.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(Money.format(o.amount)) }
                    val rec = recurrences.firstOrNull { it.first == o.recurrence }?.second.orEmpty()
                    val count = o.occurrencesCount?.let { " • ${o.paidCount}/$it قسط" } ?: ""
                    Text("$rec$count${o.nextDueDate?.let { " • الجاي ${Dates.dateLabel(it)}" } ?: ""}", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { scope.launch { runCatching { c.api.deleteObligation(o.obligationId) }; loader.reload() } }) { Text("حذف", color = b.danger) }
                }
            }
        }
        if (adding) AddObligationDialog(c, onDone = { adding = false; loader.reload() })
        paying?.let { occ ->
            var acc by remember { mutableStateOf(d.accounts.firstOrNull { it.type != "cash" } ?: d.accounts.firstOrNull()) }
            AlertDialog(
                onDismissRequest = { paying = null },
                title = { Text("دفع ${occ.name}") },
                text = { Column { Text("هيتسجل مصروف ${Money.format(occ.amount)} ويتقفل الاستحقاق، فمش هيتخصم مرتين."); Spacer(Modifier.height(8.dp)); Picker("من حساب", d.accounts, acc, { it.name }, { acc = it }) } },
                confirmButton = { TextButton(onClick = {
                    scope.launch { acc?.let { runCatching { c.api.payOccurrence(occ.occurrenceId, it.accountId, Dates.nowIso()) } }; paying = null; loader.reload() }
                }) { Text("تأكيد") } },
                dismissButton = { TextButton(onClick = { paying = null }) { Text("إلغاء") } },
            )
        }
    }
}

@Composable
private fun AddObligationDialog(c: AppContainer, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(kinds[0]) }
    var rec by remember { mutableStateOf(recurrences[0]) }
    var amount by remember { mutableStateOf("") }
    var day by remember { mutableStateOf(Dates.today().dayOfMonth.toString()) }
    var count by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("التزام جديد") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true)
                Picker("النوع", kinds, kind, { it.second }, { kind = it; if (it.first == "installment") rec = recurrences[0] })
                Picker("التكرار", recurrences, rec, { it.second }, { rec = it })
                MoneyField(amount, { amount = it }, "المبلغ")
                OutlinedTextField(day, { v -> day = v.filter(Char::isDigit).take(2) }, label = { Text("أول استحقاق: يوم كام في الشهر؟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                if (kind.first == "installment") OutlinedTextField(count, { v -> count = v.filter(Char::isDigit).take(3) },
                    label = { Text("عدد الأقساط") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                error?.let { Text(it, color = LocalBrand.current.danger) }
            }
        },
        confirmButton = { TextButton(onClick = {
            val amt = Money.parse(amount); val d = day.toIntOrNull()
            if (name.isBlank() || amt == null || d == null || d !in 1..31) { error = "كمّل البيانات"; return@TextButton }
            val today = Dates.today()
            var start = today.withDayOfMonth(minOf(d, today.lengthOfMonth()))
            if (start.isBefore(today)) start = start.plusMonths(1).let { it.withDayOfMonth(minOf(d, it.lengthOfMonth())) }
            scope.launch {
                try {
                    c.api.createObligation(name.trim(), kind.first, amt, rec.first, start.toString(), count.toIntOrNull()?.takeIf { kind.first == "installment" })
                    onDone()
                } catch (e: ApiException) { error = e.message }
            }
        }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDone) { Text("إلغاء") } },
    )
}

// =================================================================== الأهداف
@Composable
private fun GoalsTab(c: AppContainer) {
    val scope = rememberCoroutineScope()
    val b = LocalBrand.current
    val loader = rememberLoader { c.api.goals().filter { it.status == "active" } }
    var adding by remember { mutableStateOf(false) }
    var contributing by remember { mutableStateOf<Goal?>(null) }
    var details by remember { mutableStateOf<Goal?>(null) }
    LoadState(loader) { goals ->
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) { Text("+ هدف ادخار جديد") } }
            if (goals.isEmpty()) item { EmptyState("مفيش أهداف لسه", "لابتوب؟ رحلة؟ حدد المبلغ والميعاد وإحنا نحسبلك المطلوب كل شهر.") }
            items(goals, key = { it.goalId }) { g ->
                SectionCard(onClick = { details = g }) {
                    Row { Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(Money.format(g.targetAmount)) }
                    Spacer(Modifier.height(6.dp))
                    UsageBar(g.saved.toFloat() / g.targetAmount, "ok")
                    Spacer(Modifier.height(4.dp))
                    Text("مدخر ${Money.format(g.saved)} • الموعد ${Dates.fullDate(g.targetDate)}", color = b.accentInk, style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { contributing = g }) { Text("إضافة مبلغ") }
                }
            }
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        var target by remember { mutableStateOf("") }
        var months by remember { mutableStateOf("6") }
        var error by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("هدف جديد") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("الهدف") }, singleLine = true)
                MoneyField(target, { target = it }, "المبلغ المطلوب")
                OutlinedTextField(months, { v -> months = v.filter(Char::isDigit).take(3) }, label = { Text("خلال كام شهر؟") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                error?.let { Text(it, color = b.danger) }
            } },
            confirmButton = { TextButton(onClick = {
                val t = Money.parse(target); val m = months.toIntOrNull()
                if (name.isBlank() || t == null || m == null || m < 1) { error = "كمّل البيانات"; return@TextButton }
                scope.launch {
                    try { c.api.createGoal(name.trim(), t, Dates.today().plusMonths(m.toLong()).toString(), 0); adding = false; loader.reload() }
                    catch (e: ApiException) { error = e.message }
                }
            }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("إلغاء") } },
        )
    }
    contributing?.let { g ->
        var amt by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { contributing = null },
            title = { Text("إضافة لـ ${g.name}") },
            text = { MoneyField(amt, { amt = it }, "المبلغ") },
            confirmButton = { TextButton(onClick = {
                val v = Money.parse(amt) ?: return@TextButton
                scope.launch { runCatching { c.api.contribute(g.goalId, v) }; contributing = null; loader.reload() }
            }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { contributing = null }) { Text("إلغاء") } },
        )
    }
    details?.let { g -> GoalDetailsDialog(c, g) { details = null } }
}

@Composable
private fun GoalDetailsDialog(c: AppContainer, g: Goal, onClose: () -> Unit) {
    var cut by remember { mutableStateOf("") }
    val cutValue = Money.parse(cut) ?: 0L
    val loader = rememberLoader(g.goalId, cutValue) { c.api.goalProgress(g.goalId, cutValue) }
    val b = LocalBrand.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(g.name) },
        text = {
            Column {
                LoadState(loader) { gp ->
                    val p = gp.progress
                    Column {
                        Labeled("اتجمع", "${Money.format(p.saved)} (${p.progressPct}%)", b.accentInk)
                        Labeled("فاضل", Money.format(p.remaining))
                        Labeled("دورات دخل متبقية", p.cyclesRemaining.toString())
                        Labeled("المطلوب كل دورة", Money.format(p.requiredPerCycle))
                        Labeled(if (p.gapVsPlan > 0) "متأخر عن الخطة" else "سابق الخطة", Money.format(kotlin.math.abs(p.gapVsPlan)),
                            if (p.gapVsPlan > 0) b.danger else b.positive)
                        p.withCut?.let { w ->
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (w.meetsTargetDate) "لو وفرت ${Money.format(cutValue)} زيادة كل دورة هتوصل في ${w.cyclesNeeded} دورة ✓"
                                else "حتى مع التوفير ده محتاج ${w.cyclesNeeded ?: "؟"} دورة — بعد الموعد.",
                                color = if (w.meetsTargetDate) b.positive else b.warning, style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                MoneyField(cut, { cut = it }, "جرّب: لو قللت مصروف فئة بمبلغ كل دورة")
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("تمام") } },
    )
}

@Suppress("unused") private fun Budget.label() = "${periodStart} – $periodEnd"
@Suppress("unused") private fun Category.isExpense() = transactionType == "expense"
