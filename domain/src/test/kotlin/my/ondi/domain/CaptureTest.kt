package my.ondi.domain

import my.ondi.domain.capture.KnownPaymentApps
import my.ondi.domain.capture.SamePurchase
import my.ondi.domain.card.CardMatch
import my.ondi.domain.card.CardPreset
import my.ondi.domain.card.CreditCard
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.PaymentMethod.*
import my.ondi.domain.repository.PendingCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureTest {
    private val samsung = KnownPaymentApps.SAMSUNG_WALLET
    private val hlb = "my.com.hongleongconnect.mobileconnect"
    private val tng = "my.com.tngdigital.ewallet"
    private val mae = "com.maybank2u.life"
    private val sms = "com.google.android.apps.messaging"

    private var next = 0L
    private fun alert(pkg: String, second: Long, shop: String? = "KEDAI", sen: Long = 500, how: PaymentMethod = OTHER, card: Long? = null, ref: String? = null) =
        (++next).let { PendingCapture(it, pkg, pkg.substringAfterLast('.'), sen, shop, ref, how, card, second * 1000, "f$it") }

    private fun groups(vararg alerts: PendingCapture, apart: Set<Long> = emptySet()) = SamePurchase.group(alerts.toList().shuffled(java.util.Random(7)), apart).map { g -> g.map { it.packageName } }

    @Test fun `the wallet and the bank behind it are one payment`() {
        assertEquals(listOf(listOf(samsung, hlb, sms)), groups(alert(samsung, 0), alert(hlb, 20), alert(sms, 90)))
        assertEquals("too far apart", 2, groups(alert(samsung, 0), alert(hlb, 301)).size)
        assertEquals("another amount", 2, groups(alert(samsung, 0), alert(hlb, 20, sen = 510)).size)
        // Both pay from their own balance, so these are two payments.
        assertEquals(2, groups(alert(tng, 0), alert(mae, 20)).size)
    }

    @Test fun `the same thing bought twice stays two payments`() {
        assertEquals(listOf(listOf(samsung, hlb), listOf(samsung, hlb)), groups(alert(samsung, 0), alert(hlb, 5), alert(samsung, 60), alert(hlb, 66)))
        assertEquals(listOf(listOf(samsung, hlb), listOf(samsung, hlb)), groups(alert(samsung, 0), alert(samsung, 60), alert(hlb, 61), alert(hlb, 66)))
        assertEquals(2, groups(alert(tng, 0), alert(tng, 60)).size)
    }

    @Test fun `online banking paid by card alerts twice from one app`() {
        assertEquals(1, groups(alert(mae, 0, shop = null, how = CREDIT_CARD), alert(mae, 4, "SEWA", how = MAE)).size)
        val both = SamePurchase.merge(listOf(alert(mae, 0, "SEWA", how = MAE, ref = "123456"), alert(mae, 4, shop = null, how = CREDIT_CARD)))
        assertEquals(Triple("SEWA", CREDIT_CARD, "123456"), Triple(both.merchant, both.paymentMethod, both.reference))
    }

    @Test fun `the user can say they are separate`() {
        val a = alert(samsung, 0)
        val b = alert(hlb, 20)
        assertEquals(2, groups(a, b, apart = setOf(a.id, b.id)).size)
    }

    @Test fun `one item says the best of both`() {
        val m = SamePurchase.merge(listOf(alert(samsung, 0, shop = null, how = SAMSUNG_WALLET), alert(hlb, 20, "KEDAI AH SENG", how = CREDIT_CARD, card = 7, ref = "ABC123")))
        assertEquals(listOf("spay + mobileconnect", "KEDAI AH SENG", "ABC123", CREDIT_CARD, 7L, 0L), listOf(m.appLabel, m.merchant, m.reference, m.paymentMethod, m.cardId, m.postedAt))
        assertEquals(SAMSUNG_WALLET, SamePurchase.merge(listOf(alert(samsung, 0, how = SAMSUNG_WALLET), alert(hlb, 20, how = CREDIT_CARD))).paymentMethod)
        assertEquals(CREDIT_CARD, SamePurchase.merge(listOf(alert(sms, 0, how = OTHER), alert(hlb, 20, how = CREDIT_CARD))).paymentMethod)
    }

    @Test fun `a late alert finds the payment it belongs to`() {
        val s1 = alert(samsung, 0); val h1 = alert(hlb, 5); val s2 = alert(samsung, 60)
        assertEquals(s1, SamePurchase.partnerOf(h1, listOf(s1)))
        assertNull("the second tap is new", SamePurchase.partnerOf(s2, listOf(s1, h1)))
        assertEquals(s2, SamePurchase.partnerOf(alert(hlb, 66), listOf(s1, h1, s2)))
        val gateway = alert(mae, 0, shop = null)
        val shop = alert(mae, 4, "SEWA")
        assertEquals(gateway, SamePurchase.partnerOf(shop, listOf(gateway)))
        assertEquals(shop, SamePurchase.partnerOf(gateway, listOf(shop)))
    }

    @Test fun `an alert put up again is not a second payment`() {
        val a = alert(tng, 0)
        assertTrue(SamePurchase.isRepeat(a, a.copy(id = 0, postedAt = 4_000)))
        assertFalse(SamePurchase.isRepeat(a, a.copy(id = 0, postedAt = 40_000)))
        assertFalse(SamePurchase.isRepeat(a.copy(reference = "A1"), a.copy(id = 0, reference = "A2")))
    }

    private val wise = CardPreset.HLB_WISE.create { null }.copy(id = 1)
    private fun card(id: Long, name: String) = CreditCard(id, name, 0)

    @Test fun `finds the user's card by its name`() {
        val cards = listOf(wise, card(2, "Maybank 2 Gold"), card(3, "CIMB Cash Rebate Platinum"))
        assertEquals(1L, CardMatch.find("HLB WISE VISA", null, cards))
        assertEquals(1L, CardMatch.find("Hong Leong Wise", null, cards))
        assertEquals(1L, CardMatch.find("WISE", null, cards))
        assertEquals(3L, CardMatch.find("CIMB Cash Rebate Platinum MasterCard", "cimb", cards))
        assertEquals("the only one from that bank", 2L, CardMatch.find("credit card", "maybank", cards))
        assertNull("can't tell", CardMatch.find("credit card", null, cards))
        assertNull("a debit card isn't tracked", CardMatch.find("HLB Debit Visa", "hlb", cards))
        assertNull("two from that bank", CardMatch.find("credit card", "hlb", cards + card(4, "HLB Essential")))
        assertEquals(4L, CardMatch.find("HLB Essential card", "hlb", cards + card(4, "HLB Essential")))
    }

    @Test fun `one card in the app is only used when the alert names no other`() {
        assertEquals(1L, CardMatch.find("credit card", null, listOf(wise)))
        assertEquals(1L, CardMatch.find(null, null, listOf(wise)))
        assertNull(CardMatch.find("MasterCard Platinum", "maybank", listOf(wise)))
        assertNull(CardMatch.find("Priority Privilege Visa Infinite", null, listOf(wise)))
        assertNull(CardMatch.find("credit card", null, emptyList()))
    }
}
