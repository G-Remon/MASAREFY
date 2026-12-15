package com.masarefy.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.masarefy.app.data.ApiException
import com.masarefy.app.ui.theme.LocalBrand

// ------------------------------------------------------------------ تحميل البيانات
sealed interface Ui<out T> {
    data object Loading : Ui<Nothing>
    data class Ready<T>(val data: T) : Ui<T>
    data class Failed(val error: ApiException) : Ui<Nothing>
}

class Loader<T>(private val load: suspend () -> T) {
    var state by mutableStateOf<Ui<T>>(Ui.Loading)
        private set
    var version by mutableIntStateOf(0)
        private set
    fun reload() { version++ }
    internal suspend fun run() {
        if (state !is Ui.Ready) state = Ui.Loading
        state = try { Ui.Ready(load()) } catch (e: ApiException) { Ui.Failed(e) }
    }
}

/** يحمل البيانات عند فتح الشاشة، ويعيد التحميل مع reload(). */
@Composable
fun <T> rememberLoader(vararg keys: Any?, load: suspend () -> T): Loader<T> {
    val loader = remember(*keys) { Loader(load) }
    LaunchedEffect(loader, loader.version) { loader.run() }
    return loader
}

/** يعرض التحميل أو الخطأ أو المحتوى — كل الشاشات تمر عليه (حالات التحميل والفشل من المقترح). */
@Composable
fun <T> LoadState(loader: Loader<T>, content: @Composable (T) -> Unit) {
    when (val s = loader.state) {
        Ui.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        is Ui.Failed -> ErrorState(s.error, onRetry = loader::reload)
        is Ui.Ready -> content(s.data)
    }
}

@Composable
fun ErrorState(error: ApiException, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.CloudOff, null, Modifier.size(48.dp), tint = LocalBrand.current.inkMuted)
        Spacer(Modifier.height(12.dp))
        Text(
            if (error.isAnalyticsDown) "التحليل مش متاح دلوقتي. معاملاتك محفوظة، جرّب كمان شوية." else error.message,
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onRetry) { Text("حاول تاني") }
    }
}

@Composable
fun EmptyState(title: String, body: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        body?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalBrand.current.inkMuted, textAlign = TextAlign.Center)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(16.dp)); Button(onClick = onAction) { Text(action) }
        }
    }
}

// ------------------------------------------------------------------ عناصر شائعة
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTop(title: String, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** مؤشر بنسبة مئوية: يتلون حسب الحالة (ok / warning / exceeded). */
@Composable
fun UsageBar(fraction: Float, status: String, modifier: Modifier = Modifier) {
    val b = LocalBrand.current
    val color = when (status) { "exceeded" -> b.danger; "warning" -> b.warning; else -> b.brand }
    LinearProgressIndicator(
        progress = { fraction.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = color, trackColor = b.surface300, strokeCap = StrokeCap.Round, drawStopIndicator = {},
    )
}

@Composable
fun Pill(text: String, color: Color, background: Color) {
    Text(
        text, color = color, style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(background).padding(horizontal = 10.dp, vertical = 2.dp),
    )
}

@Composable
fun CategoryDot(name: String?, color: Color = LocalBrand.current.brand) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(LocalBrand.current.brandSoft),
        contentAlignment = Alignment.Center,
    ) { Text((name ?: "؟").take(1), color = color, fontWeight = FontWeight.Bold) }
}

@Composable
fun MoneyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, isError: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, suffix = { Text("ج.م") },
        singleLine = true, isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        modifier = modifier.fillMaxWidth(),
    )
}

/** قائمة اختيار بسيطة (حساب، فئة، نوع...). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Picker(
    label: String, options: List<T>, selected: T?, display: (T) -> String, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier, placeholder: String = "اختر",
) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = selected?.let(display) ?: placeholder, onValueChange = {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(display(o)) }, onClick = { onSelect(o); open = false })
            }
        }
    }
}

@Composable
fun Labeled(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = LocalBrand.current.inkMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall, color = valueColor)
    }
}

@Composable
fun IconLabel(icon: ImageVector, text: String, color: Color = LocalBrand.current.inkMuted) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
