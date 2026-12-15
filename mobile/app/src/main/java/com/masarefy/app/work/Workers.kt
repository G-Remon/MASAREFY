package com.masarefy.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.masarefy.app.MainActivity
import com.masarefy.app.MasarefyApp
import com.masarefy.app.R
import com.masarefy.app.data.ApiException
import com.masarefy.app.data.ImportItem
import com.masarefy.app.sms.SmsParser
import com.masarefy.app.ui.util.Dates
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * يرفع العمليات المستخرجة من الرسائل. آمن لإعادة الإرسال: السيرفر يرد "duplicate" لنفس البصمة.
 * السحب النقدي يتسجل كتحويل إلى حساب النقدية (مش مصروف).
 */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as MasarefyApp).container
        if (c.session.tokenNow() == null) return Result.success()
        val items = c.pending.all()
        if (items.isEmpty()) return Result.success()
        val mapping = c.session.senderAccounts.first()
        return try {
            val accounts = c.api.accounts()
            val cashId = c.session.cashAccountId() ?: accounts.firstOrNull { it.type == "cash" }?.accountId
            val defaultBank = accounts.firstOrNull { !it.isArchived && it.type in setOf("bank", "wallet", "card") }?.accountId
            val done = mutableSetOf<String>()

            val (withdrawals, imports) = items.partition { it.kind == SmsParser.Kind.WITHDRAWAL.name }
            for (w in withdrawals) {
                val from = mapping[w.sender.lowercase()] ?: defaultBank
                if (from != null && cashId != null && from != cashId) {
                    c.api.transfer(from, cashId, w.amount, Dates.isoFromMillis(w.occurredAtMillis), "سحب نقدي (${w.sender})")
                }
                done += w.fingerprint
            }
            imports.chunked(100).forEach { batch ->
                val res = c.api.import(batch.map {
                    ImportItem(
                        fingerprint = it.fingerprint, sender = it.sender, sourceRef = it.sourceRef,
                        parserVersion = it.parserVersion, parserConfident = it.confident,
                        type = when (it.kind) { "INCOME" -> "income"; "REFUND" -> "refund"; else -> "expense" },
                        amount = it.amount, occurredAt = Dates.isoFromMillis(it.occurredAtMillis), merchant = it.merchant,
                        accountId = mapping[it.sender.lowercase()],
                    )
                })
                done += res.results.map { it.fingerprint }
            }
            c.pending.remove(done)
            Result.success()
        } catch (e: ApiException) {
            when {
                e.code == "import_disabled" -> { c.pending.clear(); Result.success() }
                e.status == 401 -> Result.success()
                e.isNetwork || e.status >= 500 -> Result.retry()
                else -> Result.failure()
            }
        }
    }

    companion object {
        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("sms-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
        }
    }
}

/** يسحب التنبيهات الجديدة كل 30 دقيقة ويعرضها كإشعار محلي (بدون Firebase). */
class AlertsWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as MasarefyApp).container
        if (c.session.tokenNow() == null) return Result.success()
        return try {
            val seen = c.session.notifiedAlertIds()
            val fresh = c.api.alerts(unreadOnly = true).filter { it.alertId !in seen }.take(5)
            fresh.forEach { notify(applicationContext, it.alertId.hashCode(), it.title, it.body) }
            c.session.markNotified(fresh.map { it.alertId })
            Result.success()
        } catch (e: ApiException) {
            if (e.isNetwork) Result.retry() else Result.success()
        }
    }

    companion object {
        const val CHANNEL = "alerts"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<AlertsWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("alerts-poll", ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(CHANNEL, "تنبيهات الميزانية", NotificationManager.IMPORTANCE_DEFAULT)
                ch.description = "تجاوز حدود الفئات، الاستحقاقات القريبة، والملخص الشهري"
                context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            }
        }

        fun notify(context: Context, id: Int, title: String, body: String) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java).putExtra("open", "alerts"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(id, n)
        }
    }
}

