package com.masarefy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.masarefy.app.AppContainer
import com.masarefy.app.Routes
import com.masarefy.app.data.Budget
import com.masarefy.app.data.Cycle
import com.masarefy.app.data.Transaction
import com.masarefy.app.ui.components.LoadState
import com.masarefy.app.ui.components.Labeled
import com.masarefy.app.ui.components.SectionCard
import com.masarefy.app.ui.components.SectionTitle
import com.masarefy.app.ui.components.UsageBar
import com.masarefy.app.ui.components.rememberLoader
import com.masarefy.app.ui.theme.LocalBrand
import com.masarefy.app.ui.util.Dates
import com.masarefy.app.ui.util.Money
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private data class HomeData(val cycle: Cycle, val budget: Budget, val recent: List<Transaction>, val unread: Int)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(c: AppContainer, nav: NavController) {
    val name by c.session.userName.collectAsState(initial = null)
    val loader = rememberLoader {
        coroutineScope {
            val cycle = async { c.api.cycle() }
            val budget = async { c.api.currentBudget() }
            val recent = async { c.api.transactions(limit = 5).items }
            val unread = async { runCatching { c.api.alerts(unreadOnly = true).size }.getOrDefault(0) }
            HomeData(cycle.await(), budget.await(), recent.await(), unread.await())
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.navigate(Routes.ADD_TX) }, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("معاملة") }, containerColor = LocalBrand.current.brand, contentColor = LocalBrand.current.onBrand)
        },
    ) { pad ->
        LoadState(loader) { d ->
            PullToRefreshBox(isRefreshing = false, onRefresh = loader::reload, modifier = Modifier.padding(pad)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("أهلاً ${name.orEmpty()}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { nav.navigate(Routes.ALERTS) }) {
                                Box {
                                    Icon(Icons.Outlined.Notifications, "التنبيهات")
                                    if (d.unread > 0) Box(Modifier.align(Alignment.TopEnd).padding(1.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(LocalBrand.current.danger).width(8.dp).height(8.dp))
                                }
                            }
                        }
                    }
                    if (!d.budget.hasIncomePlan) item { SetupPrompt { nav.navigate(Routes.SETUP) } }
                    item { BalanceCard(d.cycle) }
                    if (d.cycle.pendingReviewCount > 0) item { ReviewBanner(d.cycle.pendingReviewCount) { nav.navigate(Routes.REVIEW) } }
                    item { ForecastCard(d.cycle) }
                    if (d.cycle.categoryUsage.isNotEmpty()) {
                        item { SectionTitle("حدود الفئات") }
                        item {
                            SectionCard {
                                d.cycle.categoryUsage.forEachIndexed { i, u ->
                                    if (i > 0) Spacer(Modifier.height(12.dp))
                                    Row { Text(u.name, Modifier.weight(1f)); Text("${Money.format(u.spent, false)} / ${Money.format(u.limit)}", style = MaterialTheme.typography.labelMedium) }
                                    Spacer(Modifier.height(4.dp))
                                    UsageBar(u.spent.toFloat() / u.limit, u.status)
                                }
                            }
                        }
                    }
                    if (d.cycle.upcomingObligationsList.isNotEmpty()) {
                        item { SectionTitle("التزامات قبل المرتب") }
                        item {
                            SectionCard {
                                d.cycle.upcomingObligationsList.forEach { Labeled("${it.name} • ${Dates.dateLabel(it.dueDate)}", Money.format(it.amount)) }
                            }
                        }
                    }
                    item { SectionTitle("آخر المعاملات") { TextButton(onClick = { nav.navigate(Routes.TX) }) { Text("الكل") } } }
                    if (d.recent.isEmpty()) item { Text("لسه ما سجلتش معاملات. اضغط \"معاملة\" أو فعّل قراءة الرسائل من الإعدادات.", color = LocalBrand.current.inkMuted) }
                    items(d.recent, key = { it.transactionId }) { t -> TransactionRow(t) { nav.navigate(Routes.editTx(t.transactionId)) } }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@Composable
private fun BalanceCard(cy: Cycle) {
    val b = LocalBrand.current
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(b.brand).padding(20.dp),
    ) {
        Text("المتاح للصرف لحد المرتب", color = b.onBrand, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        Text(Money.format(maxOf(0, cy.availableToSpend)), color = b.onBrand, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column {
                Text("في اليوم", color = b.onBrand.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium)
                Text(Money.format(cy.dailyAvailable), color = b.onBrand, style = MaterialTheme.typography.titleSmall)
            }
            Column {
                Text("الأيام الباقية", color = b.onBrand.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium)
                Text(cy.daysRemaining?.toString() ?: "غير محدد", color = b.onBrand, style = MaterialTheme.typography.titleSmall)
            }
            cy.nextIncomeDate?.let {
                Column {
                    Text("المرتب الجاي", color = b.onBrand.copy(alpha = .85f), style = MaterialTheme.typography.labelMedium)
                    Text(Dates.dateLabel(it), color = b.onBrand, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (cy.shortfall > 0) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(b.accent).padding(10.dp)) {
                Text("عجز ${Money.format(cy.shortfall)}: التزاماتك والادخار أكبر من المتاح.", color = b.inkOnAccent, style = MaterialTheme.typography.labelLarge)
            }
        }
        if ("next_income_date_missing" in cy.warnings) {
            Spacer(Modifier.height(8.dp))
            Text("حدد ميعاد المرتب علشان نحسب المتاح اليومي.", color = b.onBrand, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ForecastCard(cy: Cycle) {
    val b = LocalBrand.current
    val f = cy.forecast ?: return
    SectionCard {
        Text("لو كملت بنفس المعدل", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(6.dp))
        if (f.status != "ok") {
            Text("محتاجين بيانات 3 أيام على الأقل علشان نتوقع.", color = b.inkMuted, style = MaterialTheme.typography.bodyMedium)
        } else {
            Labeled("متوسط صرفك اليومي", Money.format(f.avgDailySpend))
            Labeled("الصرف المتوقع لحد المرتب", Money.format(f.projectedSpend))
            val short = f.projectedShortfall ?: 0
            if (short > 0) Labeled("العجز المتوقع", Money.format(short), b.danger)
            else Labeled("هيفضلك تقريبًا", Money.format(f.projectedEndBalance), b.positive)
            Text("تقدير مبني على المعاملات المسجلة فقط.", color = b.inkMuted, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(4.dp))
        Labeled("الدخل المستلم", Money.format(cy.incomeReceived))
        Labeled("المصروفات", Money.format(cy.netExpenses))
        Labeled("مخصص الادخار", Money.format(cy.savingsAllocation))
    }
}

@Composable
private fun SetupPrompt(onClick: () -> Unit) {
    val b = LocalBrand.current
    SectionCard(onClick = onClick) {
        Text("ابدأ بتحديد دخلك وميعاده", style = MaterialTheme.typography.titleSmall)
        Text("علشان نحسبلك المتاح اليومي لحد المرتب.", color = b.inkMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ReviewBanner(count: Int, onClick: () -> Unit) {
    val b = LocalBrand.current
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(b.brandSoft).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.WarningAmber, null, tint = b.warning)
        Spacer(Modifier.width(8.dp))
        Text("$count معاملة محتاجة مراجعة ومش محسوبة لسه", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text("راجع", color = b.brand, style = MaterialTheme.typography.labelLarge)
    }
}
