package com.masarefy.app.data

import kotlinx.serialization.Serializable

// نماذج مطابقة لـ docs/api.md. أسماء الحقول تتحول تلقائيًا من snake_case (انظر ApiClient.json).
// كل المبالغ Long بالقروش. null = غير متاح.

@Serializable data class User(
    val userId: String, val email: String, val fullName: String, val timezone: String = "Africa/Cairo",
    val currency: String = "EGP", val smsImportEnabled: Boolean = true, val lastSyncAt: String? = null,
)
@Serializable data class AuthResponse(val token: String, val user: User)

@Serializable data class Account(
    val accountId: String, val name: String, val type: String, val openingBalance: Long = 0,
    val isArchived: Boolean = false, val recordedBalance: Long? = null,
)

@Serializable data class Category(
    val categoryId: String, val name: String, val code: String? = null,
    val transactionType: String, val isDefault: Boolean = false,
)

@Serializable data class IncomePlan(
    val incomePlanId: String, val name: String, val expectedAmount: Long, val payDay: Int, val isPrimary: Boolean = true,
)

@Serializable data class Transaction(
    val transactionId: String, val accountId: String, val categoryId: String? = null, val type: String,
    val amount: Long, val occurredAt: String, val status: String, val merchant: String? = null,
    val description: String? = null, val source: String = "manual", val categorySource: String = "none",
    val categoryConfidence: Double? = null, val transferGroupId: String? = null,
    val refundOfTransactionId: String? = null, val isObligationPayment: Boolean = false,
    val possibleDuplicateOf: String? = null, val categoryName: String? = null, val accountName: String? = null,
) {
    val isIncomeLike get() = type == "income" || type == "refund" || type == "transfer_in"
    val title get() = merchant ?: description ?: categoryName ?: when (type) {
        "transfer_out" -> "تحويل صادر"; "transfer_in" -> "تحويل وارد"; "income" -> "دخل"; "refund" -> "استرداد"; else -> "مصروف"
    }
}

@Serializable data class Page<T>(val total: Int, val items: List<T>)

@Serializable data class Obligation(
    val obligationId: String, val name: String, val kind: String, val categoryId: String? = null,
    val amount: Long, val recurrence: String, val startDate: String, val endDate: String? = null,
    val occurrencesCount: Int? = null, val isActive: Boolean = true, val categoryName: String? = null,
    val nextDueDate: String? = null, val paidCount: Int = 0, val generatedCount: Int = 0,
)

@Serializable data class Occurrence(
    val occurrenceId: String, val obligationId: String, val dueDate: String, val amount: Long,
    val status: String, val paidTransactionId: String? = null, val name: String = "", val kind: String = "",
)

@Serializable data class BudgetLimit(val limitId: String, val categoryId: String, val categoryName: String, val amountLimit: Long)
@Serializable data class Budget(
    val budgetId: String, val periodStart: String, val periodEnd: String, val openingAllocation: Long = 0,
    val savingsAllocation: Long = 0, val limits: List<BudgetLimit> = emptyList(),
    val nextIncomeDate: String? = null, val hasIncomePlan: Boolean = false,
)

@Serializable data class Goal(
    val goalId: String, val name: String, val targetAmount: Long, val targetDate: String,
    val initialSaved: Long = 0, val status: String = "active", val saved: Long = 0,
)
@Serializable data class Projection(val perCycle: Long, val cyclesNeeded: Int? = null, val meetsTargetDate: Boolean)
@Serializable data class Progress(
    val targetAmount: Long, val saved: Long, val remaining: Long, val progressPct: Double,
    val cyclesRemaining: Int, val requiredPerCycle: Long, val expectedSavedByNow: Long, val gapVsPlan: Long,
    val status: String, val currentPlan: Projection, val withCut: Projection? = null,
)
@Serializable data class GoalProgress(val goal: Goal, val progress: Progress)

@Serializable data class Forecast(
    val status: String, val avgDailySpend: Long? = null, val projectedSpend: Long? = null,
    val projectedEndBalance: Long? = null, val projectedShortfall: Long? = null,
)
@Serializable data class CategoryUsage(
    val categoryId: String, val name: String, val limit: Long, val spent: Long, val remaining: Long,
    val usedPct: Double? = null, val status: String,
)
@Serializable data class UpcomingObligation(val occurrenceId: String, val name: String, val dueDate: String, val amount: Long)
@Serializable data class Cycle(
    val currency: String = "EGP", val asOf: String, val periodStart: String, val nextIncomeDate: String? = null,
    val openingAllocation: Long = 0, val incomeReceived: Long = 0, val netExpenses: Long = 0, val refunds: Long = 0,
    val upcomingObligations: Long = 0, val upcomingObligationsList: List<UpcomingObligation> = emptyList(),
    val savingsAllocation: Long = 0, val availableToSpend: Long, val shortfall: Long = 0,
    val daysRemaining: Int? = null, val dailyAvailable: Long? = null, val forecast: Forecast? = null,
    val categoryUsage: List<CategoryUsage> = emptyList(), val pendingReviewCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

@Serializable data class DayAmount(val date: String, val amount: Long)
@Serializable data class CategoryAmount(val categoryId: String, val name: String, val amount: Long, val sharePct: Double? = null)
@Serializable data class Series(val daily: List<DayAmount> = emptyList())
@Serializable data class Totals(val income: Long = 0, val expenses: Long = 0, val refunds: Long = 0, val net: Long = 0)
@Serializable data class Comparison(
    val current: Long = 0, val previous: Long = 0, val change: Long = 0, val changePct: Double? = null, val basis: String = "",
)
@Serializable data class Report(
    val totals: Totals = Totals(), val series: Series = Series(), val topCategories: List<CategoryAmount> = emptyList(),
    val highSpendDays: List<DayAmount> = emptyList(), val comparison: Comparison = Comparison(),
    val pendingReviewCount: Int = 0, val dataQuality: List<String> = emptyList(),
)

@Serializable data class Snapshot(val availableToSpend: Long, val dailyAvailable: Long? = null, val shortfall: Long = 0)
@Serializable data class DueAmount(val dueDate: String, val amount: Long)
@Serializable data class PurchaseResult(
    val mode: String, val before: Snapshot, val after: Snapshot, val currentCycleImpact: Long,
    val futureCommitments: List<DueAmount> = emptyList(), val futureCommitmentsTotal: Long = 0,
    val totalCost: Long, val extraCostOverPrice: Long = 0, val daysRemaining: Int? = null, val isAffordableNow: Boolean,
)

@Serializable data class Alert(
    val alertId: String, val kind: String, val title: String, val body: String, val createdAt: String, val readAt: String? = null,
)

@Serializable data class DataStatus(
    val lastSyncAt: String? = null, val smsImportEnabled: Boolean = true, val pendingReview: Int = 0,
    val uncategorized: Int = 0, val possibleDuplicates: Int = 0, val totalTransactions: Int = 0,
)

@Serializable data class ImportItem(
    val fingerprint: String, val sender: String? = null, val sourceRef: String? = null, val parserVersion: String? = null,
    val parserConfident: Boolean = true, val type: String, val amount: Long, val occurredAt: String,
    val merchant: String? = null, val accountId: String? = null,
)
@Serializable data class ImportResult(
    val fingerprint: String, val result: String, val transactionId: String? = null, val status: String? = null,
)
@Serializable data class ImportResponse(val results: List<ImportResult>, val classifierAvailable: Boolean = true)
