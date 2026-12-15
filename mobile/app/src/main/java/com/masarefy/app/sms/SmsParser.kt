package com.masarefy.app.sms

import java.security.MessageDigest

/**
 * محلل رسائل البنوك والمحافظ — يعمل على الموبايل بالكامل (النص الخام لا يخرج من الهاتف).
 *
 * المبدأ:
 *  - رسائل OTP والرسائل الشخصية تُتجاهل فورًا.
 *  - جهة مرسلة معروفة + مبلغ + اتجاه واضح → confident = true (تُسجل مباشرة).
 *  - غير ذلك → confident = false (تذهب لقائمة المراجعة في التطبيق).
 *  - السحب النقدي من ATM = تحويل إلى حساب النقدية، وليس مصروفًا.
 *
 * ملحوظة للفريق: الصيغ الدقيقة لكل بنك تُضاف في [KnownSenders] بعد جمع أمثلة حقيقية.
 */
object SmsParser {
    const val VERSION = "1.0"

    enum class Kind { EXPENSE, INCOME, REFUND, WITHDRAWAL }

    data class Parsed(
        val kind: Kind,
        val amountPiasters: Long,
        val merchant: String?,
        val sourceRef: String?,
        val sender: String,
        val senderId: String?,          // معرف الجهة المعروفة أو null
        val occurredAtMillis: Long,
        val confident: Boolean,
        val fingerprint: String,
        val parserVersion: String = VERSION,
    )

    sealed interface Result {
        data class Ok(val parsed: Parsed) : Result
        data class Ignored(val reason: String) : Result
    }

    private val OTP = Regex(
        "(otp|one[- ]time|verification code|passcode|password|كود التفعيل|كود التحقق|رمز التحقق|رمز التفعيل|كلمة السر|كلمة المرور|لا تشارك)",
        RegexOption.IGNORE_CASE,
    )
    // المبلغ قبل العملة أو بعدها: "EGP 1,250.50" أو "1250 جنيه"
    private val AMOUNT_AFTER_CUR = Regex(
        "(?:EGP|LE|L\\.E\\.?|جنيه|ج\\.م\\.?|جم)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)",
        RegexOption.IGNORE_CASE,
    )
    private val AMOUNT_BEFORE_CUR = Regex(
        "([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:EGP|LE|L\\.E\\.?|جنيه|ج\\.م\\.?|جم)",
        RegexOption.IGNORE_CASE,
    )
    private val BALANCE_HINT = Regex(
        "(available balance|avail\\.? bal|current balance|balance|bal\\.|الرصيد المتاح|الرصيد|رصيدك|رصيد)",
        RegexOption.IGNORE_CASE,
    )
    private val WITHDRAWAL = Regex("(atm|cash withdrawal|withdrawn|سحب نقدي|سحب مبلغ|ماكينة)", RegexOption.IGNORE_CASE)
    private val REFUND = Regex("(refund|reversal|reversed|returned|استرداد|مرتجع|استرجاع|عكس عملية)", RegexOption.IGNORE_CASE)
    private val CREDIT = Regex(
        "(credited|deposit|received|incoming transfer|salary|added to your|ايداع|إيداع|اضافة|إضافة|استلام|استلمت|تحويل وارد|تم تحويل .* اليك|إليك|راتب|مرتب|حولتلك|حولّتلك|بعتلك|وصلك)",
        RegexOption.IGNORE_CASE,
    )
    private val DEBIT = Regex(
        "(purchase|debited|spent|paid|payment|pos|charged|transfer to|sent|خصم|شراء|مشتريات|دفع|سداد|تحويل الى|تحويل إلى|تحويل صادر|ارسال|إرسال|تم سحب)",
        RegexOption.IGNORE_CASE,
    )
    private val REF = Regex(
        "(?:ref(?:erence)?(?:\\s*(?:no|number|#))?|trx(?:\\s*id)?|transaction id|رقم العملية|رقم المرجع|مرجع)\\s*[:#.]?\\s*([A-Za-z0-9]{4,24})",
        RegexOption.IGNORE_CASE,
    )
    private const val STOP =
        "(?=\\s+(?:on|at|via|بتاريخ|يوم|في|الساعة|using|with)\\b|\\s+(?:بتاريخ|يوم|في|الساعة)\\s|[.,،;:]|\\s+\\d|\\s+(?:EGP|LE|جنيه)|$)"
    private val MERCHANT_STRONG = Regex(
        "(?:\\bat\\b|لدى|لدي|عند|لصالح|\\bto\\b|\\bfor\\b)\\s+(.{2,40}?)$STOP",
        RegexOption.IGNORE_CASE,
    )
    private val MERCHANT_WEAK = Regex("(?:\\bfrom\\b|\\bin\\b|من|إلى|الى)\\s+(.{2,40}?)$STOP", RegexOption.IGNORE_CASE)
    private val NOT_MERCHANT = Regex(
        "(account|card|acc\\b|a/c|wallet|balance|your|حساب|حسابك|كارت|بطاقة|بطاقتك|رصيد|محفظ|جنيه|EGP|\\d{4,})",
        RegexOption.IGNORE_CASE,
    )

    fun parse(sender: String, body: String, timestampMillis: Long): Result {
        val text = body.replace(' ', ' ').trim()
        if (text.isEmpty()) return Result.Ignored("empty")
        if (OTP.containsMatchIn(text)) return Result.Ignored("otp")

        val known = KnownSenders.match(sender)
        val amount = findAmount(text) ?: return Result.Ignored("no_amount")
        if (amount <= 0) return Result.Ignored("zero_amount")

        val kind = when {
            WITHDRAWAL.containsMatchIn(text) -> Kind.WITHDRAWAL
            REFUND.containsMatchIn(text) -> Kind.REFUND
            DEBIT.containsMatchIn(text) && !CREDIT.containsMatchIn(text) -> Kind.EXPENSE
            CREDIT.containsMatchIn(text) && !DEBIT.containsMatchIn(text) -> Kind.INCOME
            // الكلمتان معًا (مثل "تحويل" في رسالة إيداع): الأقرب لأول الرسالة يكسب
            DEBIT.containsMatchIn(text) && CREDIT.containsMatchIn(text) ->
                if (DEBIT.find(text)!!.range.first <= CREDIT.find(text)!!.range.first) Kind.EXPENSE else Kind.INCOME
            else -> return Result.Ignored("no_direction")
        }

        val merchant = if (kind == Kind.WITHDRAWAL) null else extractMerchant(text)
        val ref = REF.find(text)?.groupValues?.get(1)
        val confident = known != null && (kind != Kind.EXPENSE || merchant != null)

        return Result.Ok(
            Parsed(
                kind = kind,
                amountPiasters = amount,
                merchant = merchant,
                sourceRef = ref,
                sender = sender.trim(),
                senderId = known?.id,
                occurredAtMillis = timestampMillis,
                confident = confident,
                fingerprint = fingerprint(sender, text, timestampMillis),
            ),
        )
    }

    /** أول مبلغ ليس رصيدًا. يرجع بالقروش. */
    internal fun findAmount(text: String): Long? {
        val candidates = (AMOUNT_AFTER_CUR.findAll(text) + AMOUNT_BEFORE_CUR.findAll(text))
            .sortedBy { it.range.first }
            .distinctBy { it.range.first / 3 } // نفس الرقم ممكن يطابق النمطين
        for (m in candidates) {
            val before = text.substring(maxOf(0, m.range.first - 30), m.range.first)
            if (BALANCE_HINT.containsMatchIn(before)) continue
            return toPiasters(m.groupValues[1]) ?: continue
        }
        return null
    }

    internal fun toPiasters(raw: String): Long? {
        val clean = raw.replace(",", "")
        val parts = clean.split(".")
        return try {
            val pounds = parts[0].toLong()
            val pia = if (parts.size > 1) parts[1].padEnd(2, '0').take(2).toLong() else 0L
            pounds * 100 + pia
        } catch (e: NumberFormatException) {
            null
        }
    }

    internal fun extractMerchant(text: String): String? {
        for (rx in listOf(MERCHANT_STRONG, MERCHANT_WEAK)) {
            for (m in rx.findAll(text)) {
                val cand = m.groupValues[1].trim(' ', '-', ':', '*', '"', '\'')
                if (cand.length >= 2 && !NOT_MERCHANT.containsMatchIn(cand)) return cand
            }
        }
        return null
    }

    /** نفس الرسالة (مرسل + نص + وقت مركز الرسائل) = نفس البصمة، سواء وصلت من المستقبِل أو من فحص الصندوق. */
    fun fingerprint(sender: String, body: String, timestampMillis: Long): String {
        val seconds = timestampMillis / 1000
        val raw = "${sender.trim().lowercase()}|${body.trim()}|$seconds"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/** الجهات المدعومة. الاسم يظهر في التطبيق في قائمة "الجهات المدعومة". */
object KnownSenders {
    data class Sender(val id: String, val displayName: String, val aliases: List<String>)

    val all = listOf(
        Sender("cib", "CIB", listOf("cib", "cib egypt", "cibeg")),
        Sender("nbe", "البنك الأهلي المصري", listOf("nbe", "alahly", "al ahly", "ahlybank", "nbe.sms", "البنك الاهلي")),
        Sender("banquemisr", "بنك مصر", listOf("banquemisr", "banque misr", "bm", "bmisr", "بنك مصر")),
        Sender("qnb", "QNB", listOf("qnb", "qnbalahli", "qnb alahli")),
        Sender("aaib", "AAIB", listOf("aaib")),
        Sender("hsbc", "HSBC", listOf("hsbc")),
        Sender("alexbank", "بنك الإسكندرية", listOf("alexbank", "bank alex")),
        Sender("adib", "ADIB", listOf("adib", "adib egypt")),
        Sender("vfcash", "فودافون كاش", listOf("vf-cash", "vfcash", "vodafone cash", "vodafone")),
        Sender("etisalatcash", "اتصالات كاش", listOf("etisalat cash", "e& cash", "etisalatcash", "e&money")),
        Sender("orangecash", "أورنج كاش", listOf("orange cash", "orangecash", "orange money")),
        Sender("instapay", "InstaPay", listOf("instapay", "ipn")),
        Sender("fawry", "فوري", listOf("fawry", "myfawry")),
        Sender("valu", "valU", listOf("valu")),
    )

    fun match(sender: String): Sender? {
        val s = sender.trim().lowercase()
        if (s.isEmpty() || s.any { it.isDigit() } && s.count { it.isDigit() } >= 6) return null // أرقام تليفونات أشخاص
        return all.firstOrNull { snd -> snd.aliases.any { s == it || s.replace(" ", "") == it.replace(" ", "") } }
    }
}
