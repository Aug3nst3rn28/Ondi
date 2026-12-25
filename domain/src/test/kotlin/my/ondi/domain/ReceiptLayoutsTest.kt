package my.ondi.domain

import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.ParsedReceipt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented receipts, each built around a habit seen across many real Malaysian ones. */
class ReceiptLayoutsTest {
    private fun parse(s: String) = MalaysianReceiptParser().parse(s.trimIndent().lines())
    private fun ParsedReceipt.expect(total: Long, rounding: Long, vararg net: Long): ParsedReceipt = apply {
        assertEquals("items", net.toList(), items.map { it.netSen })
        assertEquals("total", total, totalSen)
        assertEquals("rounding", rounding, roundingSen)
        assertNull("adds up", mismatchSen)
    }

    // Rounding, in every order it gets printed

    @Test fun `total, rounding, rounded total`() { parse("KEDAI A\nGula 2.85\nTepung 3.06\nTOTAL 5.91\nROUNDING ADJ -0.01\nTOTAL ROUNDED 5.90\nCASH 10.00\nCHANGE 4.10").expect(590, -1, 285, 306) }
    @Test fun `rounding before the only total`() { parse("KEDAI A\nGula 2.85\nTepung 3.08\nSubtotal 5.93\nRounding 0.02\nTotal 5.95\nCash 6.00\nChange 0.05").expect(595, 2, 285, 308) }
    @Test fun `rounding after the last total`() { parse("KEDAI A\nGula 2.85\nTepung 3.08\nTotal 5.93\nRounding Adj 0.02\nCash 10.00\nChange 4.05").expect(595, 2, 285, 308) }
    @Test fun `minus sign lost`() { parse("KEDAI A\nGula 2.85\nTepung 3.06\nTOTAL 5.91\nROUNDING RM0.01\nNET TOTAL 5.90").expect(590, -1, 285, 306) }
    @Test fun `minus sign behind, and in brackets`() {
        parse("KEDAI A\nGula 5.91\nTOTAL 5.91\nRND ADJ 0.01-\nTTL AFT RND 5.90").expect(590, -1, 591)
        parse("KEDAI A\nGula 5.91\nTOTAL 5.91\nROUNDING ADJUSTMENT : (0.01)\nTOTAL AMT PAYABLE : 5.90").expect(590, -1, 591)
    }
    @Test fun `no zero before the point, and a rounded line without the word total`() {
        parse("99 SHOP S/B\n0515 BISKUT RM3.65 S\nTOTAL SALES (INCLUSIVE GST) RM 3.65\n").expect(365, 0, 365)
        parse("99 SHOP S/B\n0515 BISKUT RM3.64 S\nTOTAL SALES (INCLUSIVE SST) RM 3.64\nROUNDING ADJUSTMENT RM .01\nROUNDING RM 3.65\nCASH RM 5.00\nCHANGE RM 1.35").expect(365, 1, 364)
    }
    @Test fun `rounded but never says so`() { parse("KEDAI A\nGula 2.85\nTepung 3.08\nTotal 5.93\nCash 5.95\nChange 0.00").expect(595, 2, 285, 308) }
    @Test fun `card payments are not rounded`() { parse("KEDAI A\nGula 2.85\nTepung 3.08\nTotal 5.93\nVISA 5.93").expect(593, 0, 285, 308) }

    // Counts and codes that look like prices

    @Test fun `quantity lines are not items`() {
        parse("MART B\nSawi 4.20\nBayam 3.10\nItem(s) : 2 Qty(s) : 7.30\nTOTAL 7.30").expect(730, 0, 420, 310)
        parse("MART B\nCODE DESC QTY RM AMT\n201019 KAYA PUFF 4 1.60 6.40 S\nQTY 4 6.40\nROUNDING ADJ 0.00\nDUE 6.40\nPAY 10.00\nCHANGE 3.60").expect(640, 0, 640)
        parse("MART B\nMINERAL WATER 1.25L\n3068320113784 2.50*2 5.00 S\nITEM 1 TOTAL WITH SST 5.00\nQTY 2 ROUNDING 0.00\nCASH 5.00\nCHANGE 0.00").expect(500, 0, 500)
    }
    @Test fun `unit price notes are not items`() {
        parse("99 SHOP S/B\n8019 SUSU 1L RM13.58 S\n@2 X RM 6.79\n559 ROTI RM3.70 S\nTOTAL SALES RM 17.28\nROUNDING RM .02\nROUNDING RM 17.30\nCASH RM 20.00\nCHANGE RM 2.70").expect(1730, 2, 1358, 370)
            .also { assertEquals(2000L, it.items[0].quantityMilli) }
        parse("SUPER C\nKACANG 400G @7.20\n9556624004265 *3 21.60 SR\nTERUNG @3.15\n42066 *1 3.15 ZR\nQUANTITY : 4 UNITS\nTOTAL 24.75").expect(2475, 0, 2160, 315)
    }
    @Test fun `names above, below or beside the price`() {
        val above = parse("HARDWARE D\nITEM QTY PRICE AMOUNT\nSOURING PAD 4S *S\nWA03 - 24/240\n9555221301081 4 X 2.80 11.20\nSCISSOR *S\nAD51 - 24/360\n9064422 2 X 1.50 3.00\nTOTAL 14.20").expect(1420, 0, 1120, 300)
        assertEquals(listOf("SOURING PAD 4S", "SCISSOR"), above.items.map { it.name })
        val below = parse("HARDWARE E\nITEM QTY S/PRICE AMOUNT TAX\n1762 1 7.95 7.95 SR\nCOMB SPANNER\n1041 2 15.90 31.80 SR\nROOFING SHEET\nTOTAL QTY: 3 39.75\nTOTAL 39.75").expect(3975, 0, 795, 3180)
        assertEquals(listOf("COMB SPANNER", "ROOFING SHEET"), below.items.map { it.name })
        assertEquals(2000L, below.items[1].quantityMilli)
    }

    // Discounts

    @Test fun `item promo plus member card discount`() {
        val r = parse("AEON CO. (M) BHD\n1X 000004921851 93.90SR\nKNIFE\nAEON CARD DISC -4.69\n@89.21\n1X 000006227678 169.00SR\nPAN\nITEM PROMO @149.00 -20.00\nAEON CARD DISC -7.45\n@141.55\nSUB-TOTAL 230.76\nTOTAL SALES INCL SST 230.76\nROUNDING ADJ -0.01\nTOTAL AFTER ADJ INCL SST 230.75\nCASH 250.00\nITEM COUNT 2 CHANGE AMT 19.25")
        r.expect(23075, -1, 8921, 14155)
        assertEquals(PaymentMethod.CASH, r.payment)
    }
    @Test fun `total saving is information, not another discount`() { parse("MART F\nMilo 20.00\nDiscount -2.00\nSubtotal 18.00\nTotal Discount 2.00\nTotal 18.00").expect(1800, 0, 1800) }

    // Tax and service charge

    @Test fun `kopitiam with SRV CHG and SST`() {
        val r = parse("KOPITIAM G\n1 Half Boiled Egg 4.50 S\n1 Kaya Toast 5.50 S\nSUBTOTAL 10.00\n10% SRV CHG 1.00\nSST 6% 0.66\nTOTAL: 11.66\nROUNDING: -0.01\nTOTAL: 11.65\nTNG EWALLET 11.65").expect(1165, -1, 450, 550)
        assertEquals(100L, r.serviceChargeSen); assertEquals(66L, r.taxSen); assertEquals(PaymentMethod.TNG_EWALLET, r.payment)
    }
    @Test fun `tax already in the prices`() { assertTrue(parse("CAFE H\nLatte 12.00\nTotal Incl SST 12.00\nSST @6% 0.68\nQR PAY 12.00").expect(1200, 0, 1200).taxInclusive) }
    @Test fun `tax only in the table at the bottom`() { assertEquals(272L, parse("CASH & CARRY J\n6194020100124 4 11.32 45.28 S\nBAKING POWDER\nSUB-TOTAL 45.28\nTAX 0.00\nTOTAL 48.00\nCASH 48.00\nCHANGE 0.00\nTAX SUMMARY\nCODE AMOUNT % TAX\nTAX TOTAL: 2.72").expect(4800, 0, 4528).taxSen) }
    @Test fun `unreadable word total`() { parse("LIGHTS K\nLED 66.00\nSUB TOTAL : RM 66.00\nTAX 6% : RM 3.96\nTO : RM 69.96\nCA : RM 69.96").expect(6996, 0, 6600) }

    // Being honest

    @Test fun `a missing item is reported, not hidden`() { assertEquals(500L, parse("KEDAI L\nNasi 7.00\nTotal 12.00").mismatchSen) }
    @Test fun `a doubtful extra line is kept and reported`() {
        val r = parse("KEDAI L\nNasi 6.00\nAyam 5.00\nTotal 7.00\nCash 7.00")
        assertEquals(2, r.items.size)
        assertEquals(-400L, r.mismatchSen)
    }
}
