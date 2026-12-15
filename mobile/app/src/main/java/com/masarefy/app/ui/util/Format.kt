package com.masarefy.app.ui.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** كل المبالغ من الباك إند بالقروش. العرض بأرقام 0-9 مع فاصل الآلاف، والعملة بعد الرقم. */
object Money {
    private val symbols = DecimalFormatSymbols(Locale.US)
    private val whole = DecimalFormat("#,##0", symbols)
    private val withPiasters = DecimalFormat("#,##0.00", symbols)

    fun format(piasters: Long?, withCurrency: Boolean = true): String {
        if (piasters == null) return "غير متاح"
        val pounds = piasters / 100.0
        val s = if (piasters % 100 == 0L) whole.format(pounds) else withPiasters.format(pounds)
        return if (withCurrency) "$s ج.م" else s
    }

    /** الإشارة تفضل لازقة في الرقم حتى داخل نص عربي (LRI … PDI). */
    fun signed(piasters: Long, positive: Boolean): String =
        "\u2066" + (if (positive) "+" else "−") + format(kotlin.math.abs(piasters), withCurrency = false) + "\u2069 ج.م"

    /** "1,250.5" أو "١٢٥٠" → قروش. يرجع null لو الإدخال غير صالح أو صفر. */
    fun parse(input: String): Long? {
        val normalized = input.trim()
            .map { c -> if (c in '٠'..'٩') ('0' + (c - '٠')) else c }
            .joinToString("")
            .replace(",", "").replace("٬", "").replace("٫", ".")
        if (normalized.isEmpty() || !normalized.matches(Regex("\\d+(\\.\\d{1,2})?"))) return null
        val parts = normalized.split(".")
        val pia = parts[0].toLong() * 100 + (parts.getOrNull(1)?.padEnd(2, '0')?.toLong() ?: 0L)
        return if (pia > 0) pia else null
    }

    fun toInput(piasters: Long): String = if (piasters % 100 == 0L) (piasters / 100).toString() else "%.2f".format(Locale.US, piasters / 100.0)
}

object Dates {
    val cairo: ZoneId = ZoneId.of("Africa/Cairo")
    private val day = DateTimeFormatter.ofPattern("d MMMM", Locale("ar", "EG"))
    private val dayYear = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ar", "EG"))
    private val time = DateTimeFormatter.ofPattern("h:mm a", Locale("ar", "EG"))

    fun parseInstant(iso: String): Instant = OffsetDateTime.parse(iso).toInstant()

    fun dayLabel(iso: String): String = toArabicDigitsOff(day.format(parseInstant(iso).atZone(cairo)))
    fun dateLabel(date: String): String = toArabicDigitsOff(day.format(LocalDate.parse(date)))
    fun fullDate(date: String): String = toArabicDigitsOff(dayYear.format(LocalDate.parse(date)))
    fun timeLabel(iso: String): String = toArabicDigitsOff(time.format(parseInstant(iso).atZone(cairo)))

    /** وقت الآن بصيغة ISO مع المنطقة الزمنية كما يطلبها الـ API. */
    fun nowIso(): String = OffsetDateTime.now(cairo).withNano(0).toString()
    fun isoAt(date: LocalDate, hour: Int = 12): String = date.atTime(hour, 0).atZone(cairo).toOffsetDateTime().toString()
    fun isoFromMillis(ms: Long): String = Instant.ofEpochMilli(ms).atZone(cairo).toOffsetDateTime().withNano(0).toString()
    fun today(): LocalDate = LocalDate.now(cairo)

    /** الهوية: أرقام 0-9 في كل مكان، حتى داخل أسماء الشهور العربية. */
    private fun toArabicDigitsOff(s: String) = s.map { c -> if (c in '٠'..'٩') ('0' + (c - '٠')) else c }.joinToString("")
}
