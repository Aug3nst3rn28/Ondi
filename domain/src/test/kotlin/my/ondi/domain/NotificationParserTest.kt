package my.ondi.domain

import my.ondi.domain.capture.*
import my.ondi.domain.capture.IgnoreReason.*
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.PaymentMethod.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shops, people, amounts and numbers are all made up. `real alerts` keeps the sentences the apps really send, and the rest covers common wording. */
class NotificationParserTest {
    private val parser = HeuristicNotificationParser()
    private val tng = "my.com.tngdigital.ewallet"
    private val mae = "com.maybank2u.life"
    private val hlb = "my.com.hongleongconnect.mobileconnect"
    private val bank = "com.cimb.cimbocto"
    private val samsung = KnownPaymentApps.SAMSUNG_WALLET
    private val google = KnownPaymentApps.GOOGLE_WALLET

    private fun raw(text: String, pkg: String = tng, title: String = "", at: Long = 1_000_000, sms: Boolean = false) = RawNotification(pkg, title, text, at, sms)
    private fun pay(text: String, pkg: String = tng, title: String = "", sms: Boolean = false) =
        parser.parse(raw(text, pkg, title, sms = sms)).let { it as? ParseResult.Payment ?: error("$title | $text -> $it") }
    private fun ignored(text: String, pkg: String = tng, title: String = "", sms: Boolean = false) = (parser.parse(raw(text, pkg, title, sms = sms)) as? ParseResult.Ignored)?.reason

    private fun reads(sen: Long, shop: String?, how: PaymentMethod, pkg: String, title: String, text: String, sms: Boolean = false) =
        assertEquals("$title | $text", Triple(sen, shop, how), pay(text, pkg, title, sms).let { Triple(it.amountSen, it.merchant, it.paymentMethod) })

    @Test fun `real alerts from Touch 'n Go eWallet`() {
        reads(1240, "99 Kedai Runcit", TNG_EWALLET, tng, "DuitNow Payment", "You have paid RM12.40 to 99 Kedai Runcit.")
        reads(640, "ROTI PAGI 3", TNG_EWALLET, tng, "DuitNow Payment", "You have paid RM6.40 to ROTI PAGI 3 SDN. BHD..")
        reads(815, "KOPI TEPI SAWAH", TNG_EWALLET, tng, "Payment", "You have paid RM8.15 for KOPI TEPI SAWAH.")
        reads(2230, "ALAT RUMAH", TNG_EWALLET, tng, "Payment To: ALAT RUMAH SDN BHD", "ALAT RUMAH SDN BHD: RM22.30 has been deducted from your\u00A0TNG eWallet. Merchant Reference No. tdw00000000000")
        reads(1774, "BELI MURAH", TNG_EWALLET, tng, "ALIPAY+ PAYMENT", "You have paid RM17.74 at BELI MURAH")
        reads(5000, "My50 Pass", TNG_EWALLET, tng, "Payment successful", "Travel Pass: You have paid RM 50.00 for your My50 Pass. View your updated pass details now.")
        reads(262, "Toll", TNG_EWALLET, tng, "Successful Toll Payment", "RM 2.62 was deducted via RFID for toll payment on 17-Nov-2026 09:42")
        reads(100, "SITI CONTOH", TNG_EWALLET, tng, "DuitNow Transfer is successful!", "You have successfully transferred RM 1.00 to SITI CONTOH.")
        reads(550, "ALI CONTOH", TNG_EWALLET, tng, "Transfer Successful.", "RM 5.50 has been successfully transferred to ALI CONTOH.")
        assertEquals(MONEY_IN, ignored("RM 29.30 received from ALI CONTOH for SITI CONTOH.", title = "Ka-ching! Incoming Money."))
        assertEquals(MONEY_IN, ignored("ALI CONTOH has transferred RM 500.00 to you.\nTap here to check the transaction details.", title = "You\u2019ve received money!"))
        assertEquals(OWN_MONEY, ignored("You have successfully cashed in RM11.50 into your GO+ account.", title = "Cash in"))
        assertEquals(OWN_MONEY, ignored("GO+ cash out of RM 500.00 completed."))
        assertEquals(NO_AMOUNT, ignored("Tap here to view and approve your transaction.", title = "Payment to KOPI TEPI SAWAH"))
        assertEquals(FAILED, ignored("Reload of RM50.00 to your eWallet was unsuccessful."))
    }

    @Test fun `real alerts from MAE`() {
        reads(1615, "WARUNGCONTOHENTERPRISE", DUITNOW_QR, mae, "Maybank2u: Scan & Pay", "Successful payment of RM 16.15 to WARUNGCONTOHENTERPRISE. REF: QR00000000.")
        reads(6700, "burgerContoh", MAE, mae, "DuitNow Payment", "You have paid RM67.00 to burgerContoh Sdn Bhd via DuitNow")
        reads(14110, "HOCK CONTOH", CREDIT_CARD, mae, "", "You\u2019ve just spent RM 141.10 at HOCK CONTOH - THE MALL KUALA LUMPUR MYS with your MasterCard  Platinum ending 1234. View your receipt now")
        reads(1546, "CAFE LANGIT", DEBIT_CARD, mae, "Maybank2u: Card Transaction", "You've just spent RM 15.46 at CAFE LANGIT with your Maybank Debit Card Visa ending 1234. View your receipt now.")
        reads(7500, "SEWA CONTOH 02", MAE, mae, "Maybank2u: FPX Payments", "Successful payment of RM75.00 to SEWA CONTOH 02 on 19 Sep 2026 16:09:46. Did not perform this transaction? Please call 03-00000000. FPX ID: 0000000000000000")
        // The card's side of the same online payment. It names the gateway, not the shop.
        reads(7500, null, CREDIT_CARD, mae, "Maybank2u: Card Transaction", "You've just spent RM 75.00 at FPX-CREDIT CARD-RPS KUALA LUMPUR MYS with your MasterCard Platinum ending 1234. View your receipt now.")
        reads(2877, "SITI CONTOH", MAE, mae, "Maybank2u", "You've transferred RM 28.77 to SITI CONTOH. REF: 000000000M")
        assertEquals("QR00000000", pay("Successful payment of RM 16.15 to WARUNG. REF: QR00000000.", mae).reference)
        assertEquals("MasterCard Platinum", pay("You've just spent RM 1.10 at WARUNG with your MasterCard Platinum ending 1234.", mae, "Maybank2u: Card Transaction").cardName)
        mapOf(
            "Successful payment of RM 2,262.76 to Maybank Master Card. REF:000000000M" to OWN_MONEY,
            "You've transferred RM 10.00 to SITI CONTOH's TOUCH N GO eWALLET account ending ****1234. REF: 000000000M" to OWN_MONEY,
            "Successful payment of RM 100.00 to TNG DIGITAL SDN BHD via DuitNow." to OWN_MONEY,
            "You've successfully withdrawn RM 100.00 from your account ending 1234." to OWN_MONEY,
            "Tap to approve payment of RM 250.00 at BELI MURAH." to NEEDS_APPROVAL,
            "You've received RM 27.95 from ALI CONTOH. REF: 000000000M" to MONEY_IN,
            "Bayaran balik RM25.50 daripada BELI MURAH telah dikreditkan ke akaun anda." to MONEY_IN,
            "Your FD of RM5,000.00 has matured. View details in MAE." to NOT_A_PAYMENT,
        ).forEach { (t, r) -> assertEquals(t, r, ignored(t, mae, "Maybank2u")) }
    }

    @Test fun `real alerts from tapping a phone`() {
        reads(6500, "MEE CONTOH", SAMSUNG_WALLET, samsung, "Priority Banking Visa Infinite", "MEE CONTOH (M) SDN MYR 65.00")
        reads(2140, "RESTORAN CONTOH", SAMSUNG_WALLET, samsung, "HLB WISE", "RESTORAN CONTOH\nMYR 21.40")
        reads(6500, "ROTI PAGI 3", SAMSUNG_WALLET, samsung, "HLB WISE", "ROTI PAGI 3 MYR 65.00") // not RM3
        reads(2340, "KEDAI CONTOH", DEBIT_CARD, google, "KEDAI CONTOH", "MYR23.40 with Maybank Visa Platinum Debit \u2022\u20221234")
        assertEquals("HLB WISE", pay("RESTORAN CONTOH\nMYR 21.40", samsung, "HLB WISE").cardName)
        assertEquals(FAILED, ignored("RESTORAN CONTOH MYR 21.40 declined", samsung, "HLB WISE"))
        assertEquals(NO_AMOUNT, ignored("Win RM50 when you spend with your phone", samsung, "Samsung Wallet"))
    }

    @Test fun `real alerts from other banks`() {
        reads(95000, "PASAR CONTOH", CREDIT_CARD, "my.com.hsbc.hsbcmalaysia", "", "MYR950.00 was charged to your credit card ending 1234 at PASAR CONTOH on 21/09/26. Pls call HSBC if you did not authorise.")
        reads(50000, "ALI CONTOH", BANK_TRANSFER, "com.bsn.mybsn", "DuitNow Transfer", "DuitNow to ALI CONTOH - RM 500.00 on 02/01/2026 11:00 PM successful. Didn't do this? Contact the bank.")
        reads(600, "GERAI CONTOH", DUITNOW_QR, "com.bsn.mybsn", "DuitNow QR", "Successful DuitNow QR to \u200EGERAI CONTOH\n- RM6.00 on 03/01/2026 10:20:30 PM. Call Contact Centre if you did not perform this txn")
        assertEquals(MONEY_IN, ignored("HLB: You have received a transfer of RM0.01 into your bank account ending 1234 @09/12/2026 16:46:12", hlb, "Transaction Notice"))
    }

    /** No real samples for these, so they are likely sentences built from the ones above. */
    @Test fun `likely wording from banks without samples`() {
        reads(1250, "KEDAI AH SENG", DUITNOW_QR, hlb, "Transaction Notice", "HLB: Your DuitNow QR payment of RM12.50 to KEDAI AH SENG @24/12/2026 13:05:12 is successful.")
        reads(8810, "PASAR CONTOH", CREDIT_CARD, hlb, "Transaction Notice", "HLB: RM88.10 has been charged to your HLB WISE credit card ending 1234 at PASAR CONTOH @24/12/2026 13:05:12.")
        reads(5000, "SITI CONTOH", BANK_TRANSFER, hlb, "Transaction Notice", "HLB: Fund transfer of RM50.00 from your bank account ending 1234 to SITI CONTOH @24/12/2026 13:05:12 is successful")
        reads(850, "WARUNG KAK TON", BANK_TRANSFER, bank, "Payment Successful", "RM8.50 paid to WARUNG KAK TON")
        reads(1250, "KEDAI AH SENG", DUITNOW_QR, "com.pbb.mypb", "DuitNow QR", "DuitNow QR payment to KEDAI AH SENG RM12.50 successful. Ref 1234567890")
        reads(1250, "KEDAI AH SENG", CREDIT_CARD, "com.rhbgroup.rhbmobilebanking", "RHB", "A transaction of RM12.50 at KEDAI AH SENG was made on your RHB Visa Signature card ending 1234.")
        reads(3590, "Shopee", SHOPEEPAY, "com.shopee.my", "Payment Confirmed", "Payment of RM35.90 for order 261224ABCDEF has been confirmed.")
        reads(5000, "ALI CONTOH", MAE, mae, "DuitNow Transfer", "RM50.00 to ALI CONTOH")
        reads(5490, "Netflix", BANK_TRANSFER, bank, "CIMB", "Your Netflix payment of RM54.90 was successful")
        reads(4450, "STEAMGAMES.COM", CREDIT_CARD, bank, "CIMB", "USD 10.00 (MYR 44.50) was charged to your card ending 1234 at STEAMGAMES.COM")
        reads(1000, "Prepaid", TNG_EWALLET, tng, "Reload", "Your prepaid reload of RM10.00 for 0123456789 (Hotlink) is successful.")
    }

    @Test fun `reads bank SMS and leaves personal ones alone`() {
        val sms = "com.google.android.apps.messaging"
        reads(8810, "PASAR CONTOH", CREDIT_CARD, sms, "66300", "RM0.00 HLB - Your prin account ending 1234 has been debited with RM 88.10 at PASAR CONTOH.Please contact HLB Call Centre for assistance.", sms = true)
        reads(4560, "KEDAI AH SENG", CREDIT_CARD, sms, "66600", "RM0 Pls call PBB if you didn't use card at KEDAI AH SENG KAJANG MY RM45.60 24/12/2026 13:05", sms = true)
        assertEquals("HLB", pay("RM0.00 HLB - Your card ending 1234 has been debited with RM 88.10 at PASAR CONTOH", sms, sms = true).cardName?.take(3))
        assertEquals(NOT_A_PAYMENT, ignored("I paid RM20 to the uncle at the stall already", sms, "Ali", sms = true))
        assertEquals(NOT_A_PAYMENT, ignored("RM05 paid to the uncle", sms, "Ali", sms = true))
    }

    @Test fun `reads Malay and Chinese alerts`() {
        reads(575, "99 Kedai Runcit", TNG_EWALLET, tng, "Bayaran berjaya", "Anda telah membayar RM5.75 kepada 99 Kedai Runcit.")
        reads(1250, "Restoran Di Atas Bukit", TNG_EWALLET, tng, "Bayaran", "Bayaran sebanyak RM12.50 kepada Restoran Di Atas Bukit telah berjaya.")
        reads(1250, "Kedai Ah Seng", TNG_EWALLET, tng, "付款成功", "您已成功向 Kedai Ah Seng 支付 RM12.50。")
        reads(8810, "PASAR CONTOH", BANK_TRANSFER, hlb, "交易通知", "您在 PASAR CONTOH 消费了 RM88.10。")
        assertEquals(MONEY_IN, ignored("Ali telah memindahkan RM50.00 kepada anda"))
        assertEquals(MONEY_IN, ignored("您已收到 ALI 转账 RM50.00。"))
        assertEquals(FAILED, ignored("向 Kedai Ah Seng 支付 RM12.50 失败"))
        assertEquals(OWN_MONEY, ignored("您已充值 RM50.00"))
        assertEquals(NEEDS_APPROVAL, ignored("Ketik untuk meluluskan bayaran RM50.00 di BELI MURAH", mae))
    }

    @Test fun `reads MYR formats`() {
        mapOf(
            "You paid RM12.50 to Mamak Corner" to 1250L,
            "Payment of RM 1,234.50 at IKEA Damansara successful" to 123450L,
            "Paid MYR 8 to Parking" to 800L,
            "You have paid 45.90 MYR at Village Grocer." to 4590L,
            "Payment successful: -RM5.00 at 99 Speedmart" to 500L,
            "RM10,000.00 transferred to ALI BIN ABU" to 1_000_000L,
            "Paid RM\u00A07.20 at Tealive" to 720L,
        ).forEach { (t, sen) -> assertEquals(t, sen, pay(t).amountSen) }
        assertEquals(NO_AMOUNT, ignored("Paid RM5.123 at Tealive"))
    }

    @Test fun `skips amounts that stand next to the payment`() {
        assertEquals(350L, pay("Toll payment RM3.50 at PLUS Jalan Duta. Balance: RM46.50").amountSen)
        assertEquals(350L, pay("Your eWallet balance is RM46.50 after you paid RM3.50 to Setel").amountSen)
        assertEquals(990L, pay("Baki RM20.10. Pembayaran RM9.90 kepada Kedai Ah Seng berjaya").amountSen)
        assertEquals(575L, pay("You have paid RM5.75 to Kedai Ah Seng. You've earned RM0.10 cashback.").amountSen)
        assertEquals(4500L, pay("You have paid RM45.00 to Kedai Ah Seng (original RM50.00)").amountSen)
        assertEquals(1200L, pay("You've earned 5 points! You paid RM12.00 to Kedai Ah Seng").amountSen)
        // An advert after the payment doesn't make the payment one, and a tip about failing doesn't mean it did.
        assertEquals("Kedai Ah Seng", pay("You have paid RM5.75 to Kedai Ah Seng. Top up now to win RM100!").merchant)
        assertEquals("Kedai Ah Seng", pay("You have paid RM5.75 to Kedai Ah Seng. If the payment failed, please call us.").merchant)
    }

    @Test fun `finds merchants`() {
        mapOf(
            "You paid RM12.50 to Mamak Corner on 24/12/2026" to "Mamak Corner",
            "Payment of RM30.00 at AEON BIG Contoh was successful" to "AEON BIG Contoh",
            "Pembayaran RM9.90 kepada Kedai Ah Seng berjaya" to "Kedai Ah Seng",
            "Purchase RM88.00 Merchant: UNIQLO MID VALLEY" to "UNIQLO MID VALLEY",
            "RM25.00 dibayar di Restoran Pelita menggunakan DuitNow QR" to "Restoran Pelita",
            "RM5 telah ditolak daripada akaun anda untuk Tol LDP" to "Tol LDP",
            "You have paid RM15.90 at The Coffee Bean & Tea Leaf." to "The Coffee Bean & Tea Leaf",
            "You have paid RM15.90 to House of Coffee." to "House of Coffee",
            "Payment of RM5.00 at ST. ROSYAM MART was successful" to "ST. ROSYAM MART",
            "You have paid RM15.90 to KFC. View your receipt now." to "KFC",
            "You have paid RM3.50 to 7-Eleven." to "7-Eleven",
            "RM12.00 transferred to Siti at Maybank" to "Siti at Maybank",
            "Purchase of RM50.00 from LAZADA was successful" to "LAZADA",
            "\uD83C\uDF89 You've paid RM5.00 to Kedai Ah Seng \uD83C\uDF89" to "Kedai Ah Seng",
            "You have paid RM5.00 at 1 Mont Kiara." to "1 Mont Kiara",
            "You have paid RM5.00 to Win Win Food Street on Monday." to "Win Win Food Street",
            "RM5.00 was paid at 3:45 PM to KEDAI AH SENG" to "KEDAI AH SENG",
        ).forEach { (t, m) -> assertEquals(t, m, pay(t).merchant) }
        assertEquals("KEDAI AH SENG", pay("Amount: RM12.50\nTo: KEDAI AH SENG\nDate: 24 Dec 2026", bank, "Payment Successful").merchant)
        assertNull(pay("Payment of RM5.00 successful").merchant)
        assertNull(pay("Your payment of RM5.00 was successful. Tap to view your receipt.").merchant)
        assertEquals("Grab", pay("RM14.00 was charged for your ride.", "com.grabtaxi.passenger", "Payment successful").merchant)
    }

    @Test fun `reference and payment method`() {
        val p = pay("DuitNow QR payment RM15.00 to Gerai Kak Ton successful. Ref: 20261224CIMB0012", bank)
        assertEquals("20261224CIMB0012", p.reference)
        assertEquals(DUITNOW_QR, p.paymentMethod)
        assertEquals(CREDIT_CARD, pay("RM99.00 charged to your credit card ending 1234 at Shopee", bank).paymentMethod)
        assertEquals("Shopee", pay("RM99.00 charged to your credit card ending 1234 at Shopee", bank).merchant)
        // An eWallet pays from itself, even through a DuitNow QR.
        assertEquals(TNG_EWALLET, pay("You paid RM1.00 to X Shop with DuitNow QR").paymentMethod)
    }

    @Test fun `ignores everything that is not a completed payment`() {
        mapOf(
            "Your OTP is 123456 for payment of RM50.00" to SECURITY_CODE,
            "Jangan kongsi TAC 998877. Bayaran RM10" to SECURITY_CODE,
            "Payment of RM20.00 to Grab failed" to FAILED,
            "Pembayaran RM20.00 gagal" to FAILED,
            "You received RM100.00 from Siti" to MONEY_IN,
            "Payment received! RM5.00 from Ali" to MONEY_IN,
            "Refund of RM12.00 for your payment has been credited" to MONEY_IN,
            "Anda telah menerima RM50.00 daripada Ali" to MONEY_IN,
            "Refund done. RM12.00 for your payment at Kedai Ah Seng is back in your wallet" to MONEY_IN,
            "Reload of RM50.00 successful" to OWN_MONEY,
            "Auto top-up RM100.00 completed" to OWN_MONEY,
            "Your payment of RM1,200.00 to your CIMB Visa Credit Card ending 1234 is successful." to OWN_MONEY,
            "Your bill payment of RM120.00 is due on 28 Dec" to REMINDER,
            "Your auto debit payment of RM98.00 is scheduled for 28 Dec" to REMINDER,
            "Ali requested RM15.00 payment from you" to REMINDER,
            "Get RM5 voucher today!" to NO_AMOUNT,
            "Pay with ShopeePay and get RM8 off" to NO_AMOUNT,
            "Earn 3x points for every RM1 spent" to NO_AMOUNT,
            "Your DuitNow QR daily limit has been updated to RM1,000.00" to NO_AMOUNT,
            "Spend RM50 and win RM5,000" to PROMOTION,
            "Pay RM0.10 for your parking!" to NOT_A_PAYMENT,
            "Convert your RM1,200 purchase into 12 months at 0%" to PROMOTION,
            "RM2 parking at KLCC this weekend" to NOT_A_PAYMENT,
            "GO+ balance: RM500.00" to NO_AMOUNT,
            "Payment successful" to NO_AMOUNT,
            "FORM 12 payment submitted" to NO_AMOUNT,
        ).forEach { (t, r) -> assertEquals(t, r, ignored(t)) }
    }

    @Test fun `fingerprint survives a re-post but separates real repeats`() {
        fun fp(t: String, at: Long) = (parser.parse(raw(t, at = at)) as ParseResult.Payment).fingerprint
        val t = "You paid RM2.00 to Vending"
        assertEquals(fp(t, 5_000), fp(t, 5_000))
        assertNotEquals(fp(t, 5_000), fp(t, 65_000))
        val withRef = "You paid RM2.00 to Vending. Ref: ABC1234567"
        assertEquals(fp(withRef, 5_000), fp(withRef, 900_000))
    }

    @Test fun `raw text and card numbers never leak`() {
        assertEquals("RawNotification(redacted)", raw("secret RM1").toString())
        assertTrue("1234" !in "${pay("RM9.00 charged to card 5412 7512 3412 1234 at Shopee", bank)}")
    }

    @Test fun `duplicates are graded`() {
        val noon = 1_798_084_800_000L // 2026-12-24 12:00 MYT
        val min = 60_000L
        fun c(at: Long, m: String, sen: Long = 1250) = listOf(DuplicateCandidate(1, sen, at, m))
        fun s(m: String?, list: List<DuplicateCandidate>) = DuplicateDetector.find(1250, noon, m, list)?.strength
        assertEquals(MatchStrength.LIKELY, s("Mamak Corner", c(noon - 3 * min, "lunch")))
        assertEquals(MatchStrength.LIKELY, s("MAMAK CORNER SDN BHD", c(noon - 180 * min, "Mamak Corner")))
        assertEquals(MatchStrength.POSSIBLE, s("Mamak Corner", c(noon - 180 * min, "")))
        assertNull(s("Mamak Corner", c(noon - 180 * min, "Petronas")))
        assertNull(s("Mamak Corner", c(noon, "Mamak Corner", 1260)))
        assertNull(s("Mamak Corner", c(noon - 25 * 60 * min, "Mamak Corner")))
        assertTrue(DuplicateDetector.similarity("MYDIN USJ", "Mydin Mohamed Holdings Bhd") >= 0.5)
    }
}
