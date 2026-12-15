package com.masarefy.app

import android.app.Application
import android.content.Context
import com.masarefy.app.data.ApiClient
import com.masarefy.app.data.MasarefyApi
import com.masarefy.app.data.Session
import com.masarefy.app.sms.PendingStore
import com.masarefy.app.work.AlertsWorker
import kotlinx.coroutines.flow.first

/** حاوية بسيطة للاعتماديات بدل Hilt، علشان الكود يفضل سهل الفهم للفريق. */
class AppContainer(private val context: Context) {
    val session = Session(context)
    val client = ApiClient(session)
    val api = MasarefyApi(client)
    val pending = PendingStore(context)

    private val prefs = context.getSharedPreferences("local", Context.MODE_PRIVATE)

    /** إيقاف الاستيراد محليًا (من الإعدادات) بيوقف القراءة فورًا حتى من غير نت. */
    fun smsEnabledLocally(): Boolean = prefs.getBoolean("sms_enabled", false)
    fun setSmsEnabledLocally(v: Boolean) = prefs.edit().putBoolean("sms_enabled", v).apply()

    suspend fun isLoggedIn() = session.token.first() != null
}

class MasarefyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlertsWorker.createChannel(this)
        AlertsWorker.schedule(this)
    }
}
