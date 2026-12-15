package com.masarefy.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.masarefy.app.AppContainer
import com.masarefy.app.Routes
import com.masarefy.app.data.ApiException
import com.masarefy.app.data.PurchaseResult
import com.masarefy.app.sms.InboxScanner
import com.masarefy.app.sms.KnownSenders
import com.masarefy.app.sms.hasSmsPermission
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
import com.masarefy.app.work.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun MoreScreen(c: AppContainer, nav: NavController) {
    Column(Modifier.fillMaxSize()) {
        ScreenTop("المزيد")
        Column(Modifier.padding(horizontal = 8.dp)) {
            MoreItem(Icons.Outlined.Calculate, "تحليل قرار شراء", "أثر شراء كاش أو بالتقسيط قبل ما تقرر") { nav.navigate(Routes.PURCHASE) }
            MoreItem(Icons.Outlined.BarChart, "التقارير", "مصروفاتك حسب الفئة ومقارنة بالفترة اللي فاتت") { nav.navigate(Routes.REPORT) }
            MoreItem(Icons.Outlined.FactCheck, "المراجعة", "معاملات من الرسائل محتاجة تأكيد") { nav.navigate(Routes.REVIEW) }
            MoreItem(Icons.Outlined.Notifications, "التنبيهات", null) { nav.navigate(Routes.ALERTS) }
            MoreItem(Icons.Outlined.Settings, "الإعدادات والرسائل", "قراءة رسائل البنوك، الحسابات، بياناتك") { nav.navigate(Routes.SETTINGS) }
        }
    }
}

@Composable
private fun MoreItem(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, null, tint = LocalBrand.current.brand) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

// =================================================================== تحليل قرار شراء
@Composable
fun PurchaseScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope()
    val b = LocalBrand.current
    var installment by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf("") }
    var down by remember { mutableStateOf("") }
    var monthly by remember { mutableStateOf("") }
    var count by remember { mutableStateOf("") }
    var fees by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<PurchaseResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTop("تحليل قرار شراء", onBack = { nav.popBackStack() })
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("جرّب قبل ما تشتري. التجربة دي مش بتتسجل كمصروف.", color = b.inkMuted)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(!installment, { installment = false; result = null }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("كاش") }
                SegmentedButton(installment, { installment = true; result = null }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("تقسيط") }
            }
            MoneyField(price, { price = it }, "السعر")
            if (installment) {
                MoneyField(down, { down = it }, "المقدم")
                MoneyField(monthly, { monthly = it }, "القسط الشهري")
                OutlinedTextField(count, { v -> count = v.filter(Char::isDigit).take(3) }, label = { Text("عدد الأقساط") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
                MoneyField(fees, { fees = it }, "مصاريف إدارية (لو فيه)")
                Text("مش بنفترض أي فوايد غير اللي بتدخلها.", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
            }
            error?.let { Text(it, color = b.danger) }
            Button(onClick = {
                val p = Money.parse(price) ?: run { error = "اكتب السعر"; return@Button }
                error = null
                scope.launch {
                    try {
                        result = c.api.purchase(
                            if (installment) "installment" else "cash", p, parseOr0(down), parseOr0(monthly),
                            count.toIntOrNull() ?: 0, Dates.today().plusMonths(1).toString(), parseOr0(fees),
                        )
                    } catch (e: ApiException) { error = e.message }
                }
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("احسب الأثر") }

            result?.let { r ->
                SectionCard {
                    Text("الأثر على الدورة الحالية", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Labeled("المتاح دلوقتي", Money.format(r.before.availableToSpend))
                    Labeled("المتاح بعد الشراء", Money.format(r.after.availableToSpend), if (r.after.availableToSpend < 0) b.danger else b.ink)
                    Labeled("في اليوم بعد الشراء", Money.format(r.after.dailyAvailable))
                    if (r.after.shortfall > 0) Labeled("عجز متوقع", Money.format(r.after.shortfall), b.danger)
                    Labeled("الخصم من الدورة دي", Money.format(r.currentCycleImpact))
                    if (r.futureCommitments.isNotEmpty()) {
                        Labeled("التزامات الدورات الجاية", "${r.futureCommitments.size} قسط • ${Money.format(r.futureCommitmentsTotal)}")
                        Labeled("التكلفة الكلية", Money.format(r.totalCost))
                        if (r.extraCostOverPrice > 0) Labeled("زيادة عن السعر", Money.format(r.extraCostOverPrice), b.warning)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (r.isAffordableNow) "الشراء ده يتحمله المتاح الحالي. القرار ليك."
                        else "الشراء ده هيعمل عجز قبل المرتب. القرار ليك.",
                        color = if (r.isAffordableNow) b.positive else b.danger, style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

private fun parseOr0(s: String) = Money.parse(s) ?: 0L

// =================================================================== التقارير
@Composable
fun ReportScreen(c: AppContainer, nav: NavController) {
    val b = LocalBrand.current
    var monthOffset by remember { mutableStateOf(0L) }
    val first = Dates.today().withDayOfMonth(1).minusMonths(monthOffset)
    val last = first.plusMonths(1).minusDays(1)
    val loader = rememberLoader(monthOffset) { c.api.report(first.toString(), last.toString()) }
    Column(Modifier.fillMaxSize()) {
        ScreenTop("التقارير", onBack = { nav.popBackStack() })
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { monthOffset++ }) { Text("‹ الأقدم") }
            Text(Dates.fullDate(first.toString()).substringAfter(' '), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            TextButton(onClick = { if (monthOffset > 0) monthOffset-- }, enabled = monthOffset > 0) { Text("الأحدث ›") }
        }
        LoadState(loader) { r ->
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    SectionCard {
                        Labeled("الدخل", Money.format(r.totals.income), b.positive)
                        Labeled("المصروفات", Money.format(r.totals.expenses))
                        Labeled("الصافي", Money.format(r.totals.net), if (r.totals.net < 0) b.danger else b.ink)
                        val cmp = r.comparison
                        val change = when {
                            cmp.changePct != null -> "${if (cmp.change > 0) "زيادة" else "انخفاض"} ${kotlin.math.abs(cmp.changePct)}%"
                            cmp.previous == 0L -> "مفيش بيانات في الفترة اللي فاتت للمقارنة"
                            else -> "—"
                        }
                        Labeled(if (cmp.basis == "same_elapsed_days") "مقارنة بنفس الأيام من الشهر اللي فات" else "مقارنة بالشهر اللي فات", change)
                    }
                }
                item { DailyBars(r.series.daily.map { it.amount }) }
                item { SectionTitle("حسب الفئة") }
                if (r.topCategories.isEmpty()) item { Text("مفيش مصروفات في الفترة دي.", color = b.inkMuted) }
                items(r.topCategories, key = { it.categoryId }) { cat ->
                    Column {
                        Row { Text(cat.name, Modifier.weight(1f)); Text("${Money.format(cat.amount)} • ${cat.sharePct ?: 0.0}%", style = MaterialTheme.typography.labelMedium) }
                        Spacer(Modifier.height(4.dp))
                        UsageBar(((cat.sharePct ?: 0.0) / 100).toFloat(), "ok")
                    }
                }
                if (r.pendingReviewCount > 0) item { Text("${r.pendingReviewCount} معاملة بانتظار المراجعة ومش محسوبة.", color = b.warning) }
            }
        }
    }
}

/** رسم أعمدة بسيط للصرف اليومي بدون مكتبات. */
@Composable
private fun DailyBars(values: List<Long>) {
    val b = LocalBrand.current
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    SectionCard {
        Text("الصرف اليومي", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().height(96.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            values.forEach { v ->
                Box(Modifier.weight(1f).fillMaxHeight(maxOf(0.02f, v.toFloat() / max)).clip(MaterialTheme.shapes.extraSmall)
                    .background(if (v == max && v > 0) b.accent else b.brand))
            }
        }
    }
}

// =================================================================== التنبيهات
@Composable
fun AlertsScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope()
    val b = LocalBrand.current
    val loader = rememberLoader { c.api.alerts() }
    Column(Modifier.fillMaxSize()) {
        ScreenTop("التنبيهات", onBack = { nav.popBackStack() }, actions = {
            TextButton(onClick = { scope.launch { runCatching { c.api.markAllRead() }; loader.reload() } }) { Text("قراءة الكل") }
        })
        LoadState(loader) { alerts ->
            if (alerts.isEmpty()) EmptyState("مفيش تنبيهات", "هننبهك لو قربت من حد فئة، أو فيه استحقاق قريب، أو عجز.")
            else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(alerts, key = { it.alertId }) { a ->
                    val color = when (a.kind) { "budget_exceeded", "shortfall" -> b.danger; "budget_warning", "due_soon" -> b.warning; else -> b.brand }
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(8.dp).height(8.dp).clip(MaterialTheme.shapes.extraSmall).background(if (a.readAt == null) color else b.surface300))
                            Spacer(Modifier.width(8.dp))
                            Text(a.title, style = MaterialTheme.typography.titleSmall, color = color)
                        }
                        Text(a.body, style = MaterialTheme.typography.bodyMedium)
                        Text(Dates.dayLabel(a.createdAt), color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

// =================================================================== الإعدادات
@Composable
fun SettingsScreen(c: AppContainer, nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val b = LocalBrand.current
    var smsOn by remember { mutableStateOf(c.smsEnabledLocally() && hasSmsPermission(ctx)) }
    var explain by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val mapping by c.session.senderAccounts.collectAsState(initial = emptyMap())
    val loader = rememberLoader {
        coroutineScope {
            val s = async { c.api.dataStatus() }
            val a = async { c.api.accounts().filter { !it.isArchived } }
            s.await() to a.await()
        }
    }

    fun importInbox() {
        scope.launch {
            status = "بنقرا رسايل آخر 30 يوم..."
            val found = withContext(Dispatchers.IO) { InboxScanner.scan(ctx, 30) }
            val added = c.pending.add(found)
            SyncWorker.enqueue(ctx)
            status = "لقينا ${found.size} عملية مالية (${added} جديدة). بتترفع دلوقتي — المش واضح منها هيظهر في المراجعة."
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val granted = res[Manifest.permission.READ_SMS] == true && res[Manifest.permission.RECEIVE_SMS] == true
        if (granted) {
            c.setSmsEnabledLocally(true); smsOn = true
            scope.launch { runCatching { c.api.setSmsImport(true) } }
            importInbox()
        } else {
            status = "تمام، تقدر تكمل بالإدخال اليدوي عادي. تقدر تفعّلها بعدين من هنا."
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTop("الإعدادات", onBack = { nav.popBackStack() })
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("قراءة رسائل البنوك والمحافظ", style = MaterialTheme.typography.titleSmall)
                        Text("تسجيل المصروفات تلقائي من رسائل الدفع", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                    }
                    Switch(checked = smsOn, onCheckedChange = { on ->
                        if (on) explain = true
                        else {
                            c.setSmsEnabledLocally(false); smsOn = false
                            scope.launch { runCatching { c.api.setSmsImport(false) }; c.pending.clear() }
                        }
                    })
                }
                if (smsOn) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = ::importInbox, modifier = Modifier.fillMaxWidth()) { Text("مزامنة الآن (آخر 30 يوم)") }
                }
                status?.let { Spacer(Modifier.height(8.dp)); Text(it, color = b.brand, style = MaterialTheme.typography.labelLarge) }
            }

            LoadState(loader) { (st, accounts) ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionCard {
                        Text("حالة البيانات", style = MaterialTheme.typography.titleSmall)
                        Labeled("آخر مزامنة", st.lastSyncAt?.let { "${Dates.dayLabel(it)} ${Dates.timeLabel(it)}" } ?: "لم تتم")
                        Labeled("بانتظار المراجعة", st.pendingReview.toString(), if (st.pendingReview > 0) b.warning else b.ink)
                        Labeled("غير مصنفة", st.uncategorized.toString())
                        Labeled("مكررات محتملة", st.possibleDuplicates.toString())
                        Labeled("إجمالي المعاملات", st.totalTransactions.toString())
                    }
                    if (smsOn && accounts.isNotEmpty()) {
                        SectionTitle("كل جهة تسجل على أنهي حساب؟")
                        KnownSenders.all.forEach { s ->
                            val key = s.aliases.first()
                            Picker(s.displayName, listOf(null) + accounts, accounts.firstOrNull { it.accountId == mapping[key] },
                                { it?.name ?: "الحساب الافتراضي" }, { acc -> scope.launch { s.aliases.forEach { al -> c.session.setSenderAccount(al, acc?.accountId) } } })
                        }
                        Text("الجهات المدعومة: ${KnownSenders.all.joinToString("، ") { it.displayName }}. أي جهة تانية بتروح المراجعة.",
                            color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            SectionTitle("بياناتك")
            Text("التصدير متاح من لوحة الويب. حذف الحساب بيمسح كل بياناتك نهائيًا.", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
            OutlinedButton(onClick = { scope.launch { c.pending.clear(); c.session.logout() } }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Outlined.Logout, null); Spacer(Modifier.width(6.dp)); Text("تسجيل الخروج")
            }
            TextButton(onClick = { deleting = true }, modifier = Modifier.fillMaxWidth()) { Text("حذف الحساب نهائيًا", color = b.danger) }
            HorizontalDivider(color = b.border)
            Text("مصاريفي • نسخة 1.0", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
        }
    }

    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text("قبل ما نطلب الإذن") },
            text = {
                Text(
                    "هنقرا رسائل البنوك والمحافظ بس علشان نسجل المصروفات تلقائي.\n\n" +
                        "• التحليل بيتم على موبايلك، ونص الرسالة ما بيتبعتش للسيرفر.\n" +
                        "• بنتجاهل أكواد التحقق (OTP) والرسائل الشخصية.\n" +
                        "• بنبعت بس: المبلغ، والتاجر، والوقت.\n" +
                        "• تقدر توقفها في أي وقت، والتطبيق يشتغل عادي يدوي.",
                )
            },
            confirmButton = { TextButton(onClick = {
                explain = false
                val perms = mutableListOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
                permLauncher.launch(perms.toTypedArray())
            }) { Text("موافق") } },
            dismissButton = { TextButton(onClick = { explain = false }) { Text("مش دلوقتي") } },
        )
    }
    if (deleting) {
        var pw by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("حذف الحساب نهائيًا؟") },
            text = { Column {
                Text("كل معاملاتك وميزانياتك وأهدافك هتتمسح ومش هينفع ترجع.")
                OutlinedTextField(pw, { pw = it }, label = { Text("كلمة المرور للتأكيد") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                err?.let { Text(it, color = b.danger) }
            } },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    try { c.api.deleteAccount(pw); c.pending.clear(); c.setSmsEnabledLocally(false); c.session.logout() }
                    catch (e: ApiException) { err = e.message }
                }
            }) { Text("حذف", color = b.danger) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("إلغاء") } },
        )
    }
}
