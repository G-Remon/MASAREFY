package com.masarefy.app

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.masarefy.app.ui.screens.AuthScreen
import com.masarefy.app.ui.screens.HomeScreen
import com.masarefy.app.ui.screens.PlanScreen
import com.masarefy.app.ui.screens.PurchaseScreen
import com.masarefy.app.ui.screens.ReviewScreen
import com.masarefy.app.ui.screens.SettingsScreen
import com.masarefy.app.ui.screens.TransactionsScreen
import com.masarefy.app.ui.theme.MasarefyTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

/**
 * لقطات شاشة حقيقية للتطبيق ببيانات من باك إند شغال على localhost:4000.
 * بتتخطى تلقائيًا لو السيرفر مش شغال. التشغيل:
 *   ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*' -Proborazzi.test.record=true
 * الصور في app/build/outputs/roborazzi/
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi", application = Application::class)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var c: AppContainer

    private fun serverUp() = runCatching {
        (URL("http://localhost:4000/api/health").openConnection() as HttpURLConnection).run { connectTimeout = 1000; responseCode == 200 }
    }.getOrDefault(false)

    @Before fun setUp() {
        c = AppContainer(ApplicationProvider.getApplicationContext())
        runBlocking { c.session.setBaseUrl("http://localhost:4000") }
    }

    private fun login() {
        assumeTrue("backend not running", serverUp())
        runBlocking {
            val r = c.api.login(System.getenv("DEMO_EMAIL") ?: "demo@masarefy.app", "password123")
            c.session.saveLogin(r.token, r.user.fullName)
        }
    }

    private fun waitFor(text: String) = rule.waitUntil(20_000) {
        rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shot(name: String) = rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    @Test fun auth() {
        rule.setContent { MasarefyTheme(dark = false) { AuthScreen(c) } }
        shot("01_auth")
    }

    @Test fun home() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { HomeScreen(c, rememberNavController()) } }
        waitFor("المتاح للصرف"); rule.waitForIdle(); shot("02_home")
    }

    @Test fun homeDark() {
        login()
        rule.setContent { MasarefyTheme(dark = true) { HomeScreen(c, rememberNavController()) } }
        waitFor("المتاح للصرف"); shot("03_home_dark")
    }

    @Test fun transactions() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { TransactionsScreen(c, rememberNavController()) } }
        waitFor("معاملة"); shot("04_transactions")
    }

    @Test fun review() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { ReviewScreen(c, rememberNavController()) } }
        waitFor("تأكيد"); shot("05_review")
    }

    @Test fun plan() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { PlanScreen(c) } }
        waitFor("هتدخر كام"); rule.waitForIdle(); shot("06_plan_budget")
    }

    @Test fun purchase() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { PurchaseScreen(c, rememberNavController()) } }
        shot("07_purchase")
    }

    @Test fun settings() {
        login()
        rule.setContent { MasarefyTheme(dark = false) { SettingsScreen(c, rememberNavController()) } }
        waitFor("حالة البيانات"); shot("08_settings")
    }
}
