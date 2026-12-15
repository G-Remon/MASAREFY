package com.masarefy.app.sms

import com.masarefy.app.sms.SmsParser.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsParserTest {
    private val t = 1_765_800_000_000L

    private fun ok(sender: String, body: String): SmsParser.Parsed {
        val r = SmsParser.parse(sender, body, t)
        assertTrue("expected Ok but got $r", r is SmsParser.Result.Ok)
        return (r as SmsParser.Result.Ok).parsed
    }

    private fun ignored(sender: String, body: String): String {
        val r = SmsParser.parse(sender, body, t)
        assertTrue("expected Ignored but got $r", r is SmsParser.Result.Ignored)
        return (r as SmsParser.Result.Ignored).reason
    }

    @Test fun englishCardPurchase() {
        val p = ok("CIB", "Your credit card ending with 4521 was charged for EGP 350.50 at TALABAT EGYPT on 15/12/2026 14:20. Available balance EGP 12,345.67")
        assertEquals(Kind.EXPENSE, p.kind)
        assertEquals(35050L, p.amountPiasters)
        assertEquals("TALABAT EGYPT", p.merchant)
        assertTrue(p.confident)
    }

    @Test fun arabicDebitSkipsBalanceAndAccount() {
        val p = ok("NBE", "تم خصم مبلغ 1,200 جنيه من حسابك رقم ***7890 لدى كارفور المعادي بتاريخ 15/12 الرصيد المتاح 5,000 جنيه")
        assertEquals(Kind.EXPENSE, p.kind)
        assertEquals(120000L, p.amountPiasters)
        assertEquals("كارفور المعادي", p.merchant)
        assertTrue(p.confident)
    }

    @Test fun balanceBeforeAmountIsSkipped() {
        val p = ok("QNB", "Balance EGP 9,000. Purchase of EGP 75 at UBER TRIP")
        assertEquals(7500L, p.amountPiasters)
        assertEquals("UBER TRIP", p.merchant)
    }

    @Test fun walletIncoming() {
        val p = ok("VF-Cash", "تم استلام مبلغ 500 جنيه من رقم 01098765432 رصيدك الحالي 900 جنيه")
        assertEquals(Kind.INCOME, p.kind)
        assertEquals(50000L, p.amountPiasters)
        assertTrue(p.confident)
    }

    @Test fun salaryDeposit() {
        val p = ok("Banque Misr", "Your account was credited with EGP 15,000.00 salary. Ref: SAL2026DEC")
        assertEquals(Kind.INCOME, p.kind)
        assertEquals(1_500_000L, p.amountPiasters)
        assertEquals("SAL2026DEC", p.sourceRef)
    }

    @Test fun atmWithdrawalIsTransferNotExpense() {
        val p = ok("CIB", "Cash withdrawal of EGP 2,000 from ATM NASR CITY using card ending 4521")
        assertEquals(Kind.WITHDRAWAL, p.kind)
        assertNull(p.merchant)
    }

    @Test fun refund() {
        val p = ok("CIB", "Refund of EGP 120.00 from AMAZON EG has been credited to your card")
        assertEquals(Kind.REFUND, p.kind)
        assertEquals(12000L, p.amountPiasters)
    }

    @Test fun otpIgnored() {
        assertEquals("otp", ignored("CIB", "Your OTP for EGP 350 purchase at TALABAT is 482913. Do not share it."))
        assertEquals("otp", ignored("NBE", "كود التفعيل الخاص بك هو 1234"))
    }

    @Test fun personalMessageIgnored() {
        assertEquals("no_amount", ignored("01012345678", "هتيجي امتى؟"))
    }

    @Test fun unknownSenderIsNotConfident() {
        val p = ok("SomeShop", "Payment of EGP 99 at SOMESHOP received")
        assertFalse(p.confident)
        val q = ok("01012345678", "حولتلك 200 جنيه")
        assertFalse(q.confident)
    }

    @Test fun knownSenderWithoutMerchantIsNotConfident() {
        val p = ok("CIB", "Your card was charged EGP 40")
        assertEquals(Kind.EXPENSE, p.kind)
        assertNull(p.merchant)
        assertFalse(p.confident)
    }

    @Test fun amountsWithoutDecimalsOrWithOneDecimal() {
        assertEquals(1_234_500L, SmsParser.toPiasters("12,345"))
        assertEquals(1_250L, SmsParser.toPiasters("12.5"))
        assertEquals(1_205L, SmsParser.toPiasters("12.05"))
    }

    @Test fun fingerprintStableAndDistinct() {
        val a = SmsParser.fingerprint("CIB", "body", t)
        assertEquals(a, SmsParser.fingerprint(" cib ", "body ", t + 400)) // نفس الثانية
        assertNotEquals(a, SmsParser.fingerprint("CIB", "body", t + 5_000))
        assertEquals(64, a.length)
    }

    @Test fun senderMatching() {
        assertEquals("vfcash", KnownSenders.match("VF-Cash")?.id)
        assertEquals("nbe", KnownSenders.match("NBE")?.id)
        assertNull(KnownSenders.match("01012345678"))
    }
}
