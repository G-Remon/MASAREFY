package com.masarefy.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.masarefy.app.AppContainer
import com.masarefy.app.R
import com.masarefy.app.Routes
import com.masarefy.app.data.ApiException
import com.masarefy.app.ui.components.MoneyField
import com.masarefy.app.ui.components.ScreenTop
import com.masarefy.app.ui.theme.LocalBrand
import com.masarefy.app.ui.util.Money
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(c: AppContainer) {
    val scope = rememberCoroutineScope()
    var register by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var showServer by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { server = c.session.baseUrlFlow.first() }
    val ltr = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        // painterResource لا يدعم الأيقونة التكيفية (mipmap)، فنرسم الرمز على مربع بلون الهوية
        androidx.compose.foundation.layout.Box(
            Modifier.size(88.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(LocalBrand.current.brand),
            contentAlignment = Alignment.Center,
        ) { Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(132.dp)) }
        Spacer(Modifier.height(12.dp))
        Text("مصاريفي", style = MaterialTheme.typography.headlineMedium)
        Text("اعرف فلوسك بتروح فين، وفاضلك قد إيه لحد المرتب.", color = LocalBrand.current.inkMuted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(32.dp))

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(!register, { register = false; error = null }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("دخول") }
            SegmentedButton(register, { register = true; error = null }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("حساب جديد") }
        }
        Spacer(Modifier.height(16.dp))
        if (register) {
            OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            email, { email = it.trim() }, label = { Text("البريد الإلكتروني") }, singleLine = true, textStyle = ltr,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            password, { password = it }, label = { Text("كلمة المرور") }, singleLine = true, textStyle = ltr,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            supportingText = if (register) ({ Text("8 أحرف على الأقل") }) else null, modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = LocalBrand.current.danger, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = !busy && email.isNotBlank() && password.length >= (if (register) 8 else 1) && (!register || name.isNotBlank()),
            onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        if (server.isNotBlank()) c.session.setBaseUrl(server)
                        val r = if (register) c.api.register(email, password, name.trim()) else c.api.login(email, password)
                        c.session.saveLogin(r.token, r.user.fullName)
                        if (r.user.smsImportEnabled.not()) c.setSmsEnabledLocally(false)
                    } catch (e: ApiException) {
                        error = e.message
                    } finally { busy = false }
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(if (busy) "لحظة..." else if (register) "إنشاء الحساب" else "دخول") }

        Spacer(Modifier.height(24.dp))
        TextButton(onClick = { showServer = !showServer }) { Text("إعدادات السيرفر") }
        if (showServer) {
            OutlinedTextField(
                server, { server = it }, label = { Text("عنوان السيرفر") }, singleLine = true, textStyle = ltr,
                supportingText = { Text("المحاكي: 10.0.2.2:4000 — موبايل حقيقي: IP اللابتوب على نفس الواي فاي") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** الإعداد الأول: الدخل وموعده (بدونهم مفيش متاح يومي). */
@Composable
fun SetupScreen(c: AppContainer, nav: NavController) {
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf("") }
    var payDay by remember { mutableStateOf("") }
    var bankName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { c.api.incomePlans().firstOrNull { it.isPrimary } }.getOrNull()?.let {
            amount = Money.toInput(it.expectedAmount); payDay = it.payDay.toString()
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTop("إعداد الدخل", onBack = { nav.popBackStack() })
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("علشان نحسبلك المتاح للصرف كل يوم لحد المرتب، محتاجين نعرف دخلك وميعاده. ده دخل متوقع بس، والدخل الفعلي بيتحسب لما يوصل.",
                color = LocalBrand.current.inkMuted)
            MoneyField(amount, { amount = it }, "المرتب الشهري")
            OutlinedTextField(
                payDay, { v -> payDay = v.filter { it.isDigit() }.take(2) }, label = { Text("يوم القبض في الشهر (1–31)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(bankName, { bankName = it }, label = { Text("حساب البنك أو المحفظة (اختياري)") },
                supportingText = { Text("مثلاً: بنك مصر، فودافون كاش. حساب النقدية موجود تلقائي.") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = LocalBrand.current.danger) }
            Row {
                Button(
                    enabled = !busy && Money.parse(amount) != null && (payDay.toIntOrNull() ?: 0) in 1..31,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                c.api.setPrimaryIncome(Money.parse(amount)!!, payDay.toInt())
                                if (bankName.isNotBlank()) c.api.createAccount(bankName.trim(), "bank", 0)
                                nav.popBackStack()
                            } catch (e: ApiException) { error = e.message } finally { busy = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("حفظ") }
            }
        }
    }
}
