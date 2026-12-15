package com.masarefy.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** خطأ موحد: message عربية جاهزة للعرض، وcode ثابت من الباك إند. */
class ApiException(val status: Int, val code: String, override val message: String) : Exception(message) {
    val isNetwork get() = status == 0
    val isAnalyticsDown get() = code == "analytics_unavailable"
}

@OptIn(ExperimentalSerializationApi::class)
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    encodeDefaults = true
    namingStrategy = JsonNamingStrategy.SnakeCase
}

class ApiClient(private val session: Session) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val _unauthorized = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** يُطلق عند انتهاء الجلسة (401) علشان التطبيق يرجع لشاشة الدخول. */
    val unauthorized: SharedFlow<Unit> = _unauthorized

    suspend fun <T> call(
        method: String, path: String, des: KSerializer<T>?, body: JsonElement? = null, query: Map<String, String?> = emptyMap(),
    ): T = withContext(Dispatchers.IO) {
        val base = session.baseUrl().toHttpUrl()
        val url = base.newBuilder().addPathSegments(path.trimStart('/')).apply {
            query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v) }
        }.build()
        val rb = Request.Builder().url(url)
        session.tokenNow()?.let { rb.header("Authorization", "Bearer $it") }
        val reqBody = (body ?: if (method in setOf("POST", "PUT", "PATCH")) JsonObject(emptyMap()) else null)
            ?.let { ApiJson.encodeToString(JsonElement.serializer(), it).toRequestBody(jsonType) }
        rb.method(method, reqBody)
        val res = try {
            http.newCall(rb.build()).execute()
        } catch (e: IOException) {
            throw ApiException(0, "network", "تعذر الاتصال بالسيرفر. تأكد من الإنترنت وعنوان السيرفر.")
        }
        res.use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                if (r.code == 401) _unauthorized.tryEmit(Unit)
                val err = runCatching { ApiJson.parseToJsonElement(text).jsonObject["error"]?.jsonObject }.getOrNull()
                throw ApiException(
                    r.code,
                    err?.get("code")?.jsonPrimitive?.content ?: "http_${r.code}",
                    err?.get("message")?.jsonPrimitive?.content ?: "حدث خطأ غير متوقع (${r.code})",
                )
            }
            @Suppress("UNCHECKED_CAST")
            if (des == null || text.isBlank()) Unit as T else ApiJson.decodeFromString(des, text)
        }
    }

    suspend inline fun <reified T> get(path: String, query: Map<String, String?> = emptyMap()): T =
        call("GET", path, serializer<T>(), null, query)
    suspend inline fun <reified T> post(path: String, body: JsonElement? = null): T = call("POST", path, serializer<T>(), body)
    suspend inline fun <reified T> put(path: String, body: JsonElement): T = call("PUT", path, serializer<T>(), body)
    suspend inline fun <reified T> patch(path: String, body: JsonElement): T = call("PATCH", path, serializer<T>(), body)
    suspend fun postNoContent(path: String, body: JsonElement? = null) { call<Unit>("POST", path, null, body) }
    suspend fun delete(path: String, body: JsonElement? = null) { call<Unit>("DELETE", path, null, body) }

    inline fun <reified T> encode(value: T): JsonElement = ApiJson.encodeToJsonElement(serializer<T>(), value)
}

/** كل نقاط الـ API اللي التطبيق بيستخدمها، بنفس ترتيب docs/api.md. */
class MasarefyApi(val client: ApiClient) {
    // ---- الحساب
    suspend fun register(email: String, password: String, name: String): AuthResponse =
        client.post("auth/register", buildJsonObject { put("email", email); put("password", password); put("full_name", name) })
    suspend fun login(email: String, password: String): AuthResponse =
        client.post("auth/login", buildJsonObject { put("email", email); put("password", password) })
    suspend fun me(): User = client.get("me")
    suspend fun setSmsImport(enabled: Boolean): User = client.patch("me", buildJsonObject { put("sms_import_enabled", enabled) })

    // ---- الحسابات والفئات والدخل
    suspend fun accounts(): List<Account> = client.get("accounts")
    suspend fun createAccount(name: String, type: String, opening: Long): Account =
        client.post("accounts", buildJsonObject { put("name", name); put("type", type); put("opening_balance", opening) })
    suspend fun categories(): List<Category> = client.get("categories")
    suspend fun incomePlans(): List<IncomePlan> = client.get("income-plans")
    suspend fun setPrimaryIncome(amount: Long, payDay: Int): IncomePlan =
        client.put("income-plans/primary", buildJsonObject { put("expected_amount", amount); put("pay_day", payDay) })

    // ---- المعاملات
    suspend fun transactions(
        q: String? = null, type: String? = null, categoryId: String? = null, from: String? = null, to: String? = null,
        limit: Int = 50, offset: Int = 0,
    ): Page<Transaction> = client.get(
        "transactions",
        mapOf("q" to q, "type" to type, "category_id" to categoryId, "from" to from, "to" to to,
            "limit" to limit.toString(), "offset" to offset.toString()),
    )
    suspend fun reviewQueue(): Page<Transaction> = client.get("transactions/review")
    suspend fun transaction(id: String): Transaction = client.get("transactions/$id")
    suspend fun createTransaction(
        type: String, amount: Long, occurredAt: String, accountId: String, categoryId: String?, merchant: String?, description: String?,
    ): Transaction = client.post("transactions", buildJsonObject {
        put("type", type); put("amount", amount); put("occurred_at", occurredAt); put("account_id", accountId)
        categoryId?.let { put("category_id", it) }; merchant?.let { put("merchant", it) }; description?.let { put("description", it) }
    })
    suspend fun updateTransaction(
        id: String, amount: Long, occurredAt: String, accountId: String, categoryId: String?, merchant: String?, description: String?,
    ): Transaction = client.patch("transactions/$id", buildJsonObject {
        put("amount", amount); put("occurred_at", occurredAt); put("account_id", accountId)
        put("category_id", categoryId?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
        put("merchant", merchant?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
        put("description", description?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
    })
    suspend fun updateTransferNote(id: String, categoryId: String?): Transaction = client.patch("transactions/$id", buildJsonObject {
        put("category_id", categoryId?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
    })
    suspend fun deleteTransaction(id: String) = client.delete("transactions/$id")
    suspend fun confirm(id: String, categoryId: String?): Transaction =
        client.post("transactions/$id/confirm", buildJsonObject { categoryId?.let { put("category_id", it) } })
    suspend fun reject(id: String) = client.postNoContent("transactions/$id/reject")
    suspend fun transfer(from: String, to: String, amount: Long, occurredAt: String, note: String?): JsonObject =
        client.post("transactions/transfers", buildJsonObject {
            put("from_account_id", from); put("to_account_id", to); put("amount", amount); put("occurred_at", occurredAt)
            note?.let { put("description", it) }
        })
    suspend fun refund(id: String, amount: Long, occurredAt: String): Transaction =
        client.post("transactions/$id/refunds", buildJsonObject { put("amount", amount); put("occurred_at", occurredAt) })

    @Serializable private data class ImportBody(val items: List<ImportItem>)
    suspend fun import(items: List<ImportItem>): ImportResponse = client.post("imports", client.encode(ImportBody(items)))

    // ---- الالتزامات
    suspend fun obligations(): List<Obligation> = client.get("obligations")
    suspend fun createObligation(
        name: String, kind: String, amount: Long, recurrence: String, startDate: String, count: Int?,
    ): Obligation = client.post("obligations", buildJsonObject {
        put("name", name); put("kind", kind); put("amount", amount); put("recurrence", recurrence); put("start_date", startDate)
        count?.let { put("occurrences_count", it) }
    })
    suspend fun deleteObligation(id: String) = client.delete("obligations/$id")
    suspend fun occurrences(status: String? = null, from: String? = null, to: String? = null): List<Occurrence> =
        client.get("obligations/occurrences", mapOf("status" to status, "from" to from, "to" to to))
    suspend fun payOccurrence(id: String, accountId: String, occurredAt: String): Occurrence =
        client.post("obligations/occurrences/$id/pay", buildJsonObject { put("account_id", accountId); put("occurred_at", occurredAt) })
    suspend fun skipOccurrence(id: String): Occurrence = client.post("obligations/occurrences/$id/skip")

    // ---- الميزانية والأهداف
    suspend fun currentBudget(): Budget = client.get("budgets/current")
    suspend fun setAllocations(opening: Long?, savings: Long?): Budget = client.patch("budgets/current", buildJsonObject {
        opening?.let { put("opening_allocation", it) }; savings?.let { put("savings_allocation", it) }
    })
    @Serializable private data class LimitIn(val categoryId: String, val amountLimit: Long)
    @Serializable private data class LimitsBody(val limits: List<LimitIn>)
    suspend fun setLimits(limits: Map<String, Long>): Budget =
        client.put("budgets/current/limits", client.encode(LimitsBody(limits.map { LimitIn(it.key, it.value) })))
    suspend fun goals(): List<Goal> = client.get("goals")
    suspend fun createGoal(name: String, target: Long, date: String, initial: Long): Goal = client.post("goals", buildJsonObject {
        put("name", name); put("target_amount", target); put("target_date", date); put("initial_saved", initial)
    })
    suspend fun deleteGoal(id: String) = client.delete("goals/$id")
    suspend fun contribute(goalId: String, amount: Long): JsonObject =
        client.post("goals/$goalId/contributions", buildJsonObject { put("amount", amount) })
    suspend fun goalProgress(goalId: String, extraPerCycle: Long = 0): GoalProgress =
        client.get("goals/$goalId/progress", mapOf("extra_per_cycle" to extraPerCycle.toString()))

    // ---- التحليلات
    suspend fun cycle(): Cycle = client.get("analytics/cycle")
    suspend fun report(from: String, to: String): Report = client.get("analytics/report", mapOf("from" to from, "to" to to))
    suspend fun purchase(
        mode: String, price: Long, down: Long, installment: Long, count: Int, firstDue: String?, fees: Long,
    ): PurchaseResult = client.post("analytics/scenarios/purchase", buildJsonObject {
        put("mode", mode); put("price", price); put("down_payment", down); put("installment_amount", installment)
        put("installments_count", count); firstDue?.let { put("first_due_date", it) }; put("fees", fees)
    })

    // ---- التنبيهات والبيانات
    suspend fun alerts(unreadOnly: Boolean = false): List<Alert> =
        client.get("alerts", mapOf("unread" to if (unreadOnly) "true" else null))
    suspend fun markAllRead() = client.postNoContent("alerts/read-all")
    suspend fun dataStatus(): DataStatus = client.get("data/status")
    suspend fun deleteAccount(password: String) = client.delete("data/account", buildJsonObject { put("password", password) })
}

