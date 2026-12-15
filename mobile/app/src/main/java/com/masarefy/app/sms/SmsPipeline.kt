package com.masarefy.app.sms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.masarefy.app.MasarefyApp
import com.masarefy.app.work.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** عملية مستخرجة من رسالة ومستنية تترفع للسيرفر. لا تحتوي نص الرسالة. */
@Serializable
data class PendingSms(
    val fingerprint: String, val kind: String, val amount: Long, val merchant: String? = null,
    val sourceRef: String? = null, val sender: String, val senderId: String? = null,
    val occurredAtMillis: Long, val confident: Boolean, val parserVersion: String,
)

/** طابور محلي على الموبايل (ملف JSON). يضمن إن مفيش عملية تضيع لو النت فاصل. */
class PendingStore(context: Context) {
    private val file = File(context.filesDir, "pending_sms.json")
    private val mutex = Mutex()
    private val ser = ListSerializer(PendingSms.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    private fun read(): List<PendingSms> =
        if (file.exists()) runCatching { json.decodeFromString(ser, file.readText()) }.getOrDefault(emptyList()) else emptyList()

    private fun write(items: List<PendingSms>) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(ser, items))
        tmp.renameTo(file)
    }

    suspend fun add(items: List<PendingSms>): Int = mutex.withLock {
        val cur = read()
        val known = cur.map { it.fingerprint }.toSet()
        val fresh = items.filter { it.fingerprint !in known }
        if (fresh.isNotEmpty()) write(cur + fresh)
        fresh.size
    }

    suspend fun all(): List<PendingSms> = mutex.withLock { read() }
    suspend fun remove(fingerprints: Set<String>) = mutex.withLock { write(read().filter { it.fingerprint !in fingerprints }) }
    suspend fun clear() = mutex.withLock { write(emptyList()) }
    suspend fun count(): Int = mutex.withLock { read().size }
}

fun SmsParser.Parsed.toPending() = PendingSms(
    fingerprint = fingerprint, kind = kind.name, amount = amountPiasters, merchant = merchant, sourceRef = sourceRef,
    sender = sender, senderId = senderId, occurredAtMillis = occurredAtMillis, confident = confident, parserVersion = parserVersion,
)

fun hasSmsPermission(context: Context, permission: String = Manifest.permission.READ_SMS) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** يستقبل الرسائل الجديدة لحظة وصولها. التحليل محلي، وبعدها الرفع يتم بـ WorkManager. */
class SmsReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext as MasarefyApp
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // الرسالة الطويلة بتوصل أجزاء: نجمعها حسب المرسل
        val grouped = messages.groupBy { it.originatingAddress.orEmpty() }
        val pending = grouped.mapNotNull { (sender, parts) ->
            val body = parts.joinToString("") { it.messageBody.orEmpty() }
            val ts = parts.first().timestampMillis
            (SmsParser.parse(sender, body, ts) as? SmsParser.Result.Ok)?.parsed?.toPending()
        }
        if (pending.isEmpty()) return
        val result = goAsync()
        scope.launch {
            try {
                if (app.container.smsEnabledLocally()) {
                    app.container.pending.add(pending)
                    SyncWorker.enqueue(context)
                }
            } finally {
                result.finish()
            }
        }
    }
}

/** فحص صندوق الرسائل لآخر N يوم (أول مرة بعد الموافقة، أو من زر "مزامنة الآن"). */
object InboxScanner {
    fun scan(context: Context, days: Int = 30): List<PendingSms> {
        if (!hasSmsPermission(context)) return emptyList()
        val since = System.currentTimeMillis() - days * 24L * 3600 * 1000
        val out = mutableListOf<PendingSms>()
        val cols = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.DATE_SENT)
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI, cols, "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()),
            "${Telephony.Sms.DATE} DESC",
        )?.use { c ->
            val iAddr = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val iDate = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            val iSent = c.getColumnIndexOrThrow(Telephony.Sms.DATE_SENT)
            while (c.moveToNext()) {
                val sender = c.getString(iAddr) ?: continue
                val body = c.getString(iBody) ?: continue
                // DATE_SENT = وقت مركز الرسائل، وهو نفس timestampMillis في المستقبِل → نفس البصمة
                val ts = c.getLong(iSent).takeIf { it > 0 } ?: c.getLong(iDate)
                (SmsParser.parse(sender, body, ts) as? SmsParser.Result.Ok)?.parsed?.let { out += it.toPending() }
            }
        }
        return out
    }
}
