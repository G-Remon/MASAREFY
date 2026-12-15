package com.masarefy.app

import com.masarefy.app.data.Account
import com.masarefy.app.data.Alert
import com.masarefy.app.data.ApiJson
import com.masarefy.app.data.AuthResponse
import com.masarefy.app.data.Budget
import com.masarefy.app.data.Category
import com.masarefy.app.data.Cycle
import com.masarefy.app.data.DataStatus
import com.masarefy.app.data.Goal
import com.masarefy.app.data.GoalProgress
import com.masarefy.app.data.ImportResponse
import com.masarefy.app.data.IncomePlan
import com.masarefy.app.data.Obligation
import com.masarefy.app.data.Occurrence
import com.masarefy.app.data.Page
import com.masarefy.app.data.PurchaseResult
import com.masarefy.app.data.Report
import com.masarefy.app.data.Transaction
import com.masarefy.app.data.User
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الملفات في test/resources/api ردود حقيقية من الباك إند (اتسجلت من سيرفر شغال).
 * لو حد غيّر اسم حقل في الباك إند، الاختبار ده يفشل قبل ما التطبيق يقع عند المستخدم.
 */
class ApiContractTest {
    private fun read(name: String) = javaClass.classLoader!!.getResource("api/$name")!!.readText()
    private inline fun <reified T> decode(name: String): T = ApiJson.decodeFromString(read(name))

    @Test fun auth() { val a = decode<AuthResponse>("auth.json"); assertEquals("أحمد", a.user.fullName) }
    @Test fun me() { decode<User>("me.json") }
    @Test fun accounts() { val a = decode<List<Account>>("accounts.json"); assertTrue(a.any { it.type == "cash" }); assertNotNull(a[0].recordedBalance) }
    @Test fun categories() { assertTrue(decode<List<Category>>("categories.json").any { it.code == "food" }) }
    @Test fun income() { decode<IncomePlan>("income.json"); decode<List<IncomePlan>>("income-plans.json") }
    @Test fun transaction() { val t = decode<Transaction>("transaction.json"); assertEquals("rule", t.categorySource); assertNotNull(t.categoryName) }
    @Test fun transactionsPage() { val p = decode<Page<Transaction>>("transactions_limit_50.json"); assertEquals(p.total, p.items.size) }
    @Test fun review() { val p = decode<Page<Transaction>>("transactions_review.json"); assertEquals("pending_review", p.items[0].status) }
    @Test fun imports() { assertEquals("created", decode<ImportResponse>("imports.json").results[0].result) }
    @Test fun obligations() { decode<Obligation>("obligation_created.json"); decode<List<Obligation>>("obligations.json"); decode<List<Occurrence>>("obligations_occurrences.json") }
    @Test fun budget() { val b = decode<Budget>("budget.json"); assertEquals(1, b.limits.size) }
    @Test fun goals() { decode<List<Goal>>("goals.json"); assertNotNull(decode<GoalProgress>("goal_progress.json").progress.withCut) }
    @Test fun cycle() {
        val c = decode<Cycle>("analytics_cycle.json")
        assertEquals(20, c.daysRemaining)
        assertEquals("ok", c.forecast?.status ?: "ok")
        assertTrue(c.categoryUsage.isNotEmpty())
    }
    @Test fun report() { assertTrue(decode<Report>("report.json").series.daily.isNotEmpty()) }
    @Test fun purchase() { val p = decode<PurchaseResult>("purchase.json"); assertEquals(1_200_000, p.totalCost) }
    @Test fun alertsAndStatus() { decode<List<Alert>>("alerts.json"); decode<DataStatus>("data_status.json") }
}
