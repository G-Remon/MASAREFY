package com.masarefy.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.masarefy.app.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.store by preferencesDataStore("masarefy")

/** الجلسة والإعدادات المحلية. التوكن فقط هو البيان الحساس هنا، وكلمة المرور لا تُحفظ أبدًا. */
class Session(private val context: Context) {
    private object K {
        val token = stringPreferencesKey("token")
        val baseUrl = stringPreferencesKey("base_url")
        val userName = stringPreferencesKey("user_name")
        val senderAccounts = stringPreferencesKey("sender_accounts")   // الجهة → account_id
        val notifiedAlerts = stringPreferencesKey("notified_alerts")
        val cashAccountId = stringPreferencesKey("cash_account_id")
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSer = MapSerializer(String.serializer(), String.serializer())
    private val setSer = SetSerializer(String.serializer())

    val token: Flow<String?> = context.store.data.map { it[K.token] }
    val userName: Flow<String?> = context.store.data.map { it[K.userName] }
    val baseUrlFlow: Flow<String> = context.store.data.map { it[K.baseUrl] ?: BuildConfig.DEFAULT_BASE_URL }
    val senderAccounts: Flow<Map<String, String>> = context.store.data.map { p ->
        p[K.senderAccounts]?.let { runCatching { json.decodeFromString(mapSer, it) }.getOrNull() } ?: emptyMap()
    }

    suspend fun tokenNow(): String? = token.first()
    suspend fun baseUrl(): String = baseUrlFlow.first()
    suspend fun cashAccountId(): String? = context.store.data.first()[K.cashAccountId]

    suspend fun saveLogin(token: String, name: String) = context.store.edit { it[K.token] = token; it[K.userName] = name }
    suspend fun logout() = context.store.edit {
        it.remove(K.token); it.remove(K.userName); it.remove(K.senderAccounts); it.remove(K.notifiedAlerts); it.remove(K.cashAccountId)
    }

    suspend fun setBaseUrl(url: String) = context.store.edit {
        var u = url.trim()
        if (!u.startsWith("http")) u = "http://$u"
        if (!u.endsWith("/")) u += "/"
        if (!u.endsWith("api/")) u += "api/"
        it[K.baseUrl] = u
    }

    suspend fun setCashAccount(id: String) = context.store.edit { it[K.cashAccountId] = id }

    suspend fun setSenderAccount(sender: String, accountId: String?) = context.store.edit { p ->
        val cur = p[K.senderAccounts]?.let { runCatching { json.decodeFromString(mapSer, it) }.getOrNull() } ?: emptyMap()
        val next = if (accountId == null) cur - sender.lowercase() else cur + (sender.lowercase() to accountId)
        p[K.senderAccounts] = json.encodeToString(mapSer, next)
    }

    suspend fun notifiedAlertIds(): Set<String> =
        context.store.data.first()[K.notifiedAlerts]?.let { runCatching { json.decodeFromString(setSer, it) }.getOrNull() } ?: emptySet()

    suspend fun markNotified(ids: Collection<String>) = context.store.edit { p ->
        val cur = p[K.notifiedAlerts]?.let { runCatching { json.decodeFromString(setSer, it) }.getOrNull() } ?: emptySet()
        p[K.notifiedAlerts] = json.encodeToString(setSer, (cur + ids).toList().takeLast(300).toSet())
    }
}
