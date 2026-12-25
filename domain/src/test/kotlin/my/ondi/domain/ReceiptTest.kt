package my.ondi.domain

import java.time.LocalDate
import java.time.LocalTime
import my.ondi.domain.receipt.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Receipts are invented but follow common Malaysian layouts. */
class ReceiptTest {
    private fun parse(s: String) = MalaysianReceiptParser().parse(s.trimIndent().lines())

    private val restaurant = """
        RESTORAN SERI CONTOH SDN BHD
        (1234567-X)
        No 12, Jalan Contoh 3/4, 47300 Petaling Jaya
        SST ID: W10-1808-32000001
        TAX INVOICE
        Table 7   Pax 2
        24/12/2026 13:45:10
        Description      Qty   Amount
        2 x Nasi Lemak Ayam       25.80
        Teh Tarik   2   3.50   7.00
        Roti Bakar                5.20
        Subtotal                 38.00
        Service Charge 10%        3.80
        SST 6%                    2.28
        Rounding Adj              0.02
        TOTAL               RM 44.10
        Cash                     50.00
        Change                    5.90
        Tax Summary
        SST 6%  38.00  2.28
        Thank you
    """

    @Test fun `restaurant with service charge, SST and rounding`() {
        val r = parse(restaurant)
        assertEquals("RESTORAN SERI CONTOH SDN BHD", r.merchant)
        assertEquals(LocalDate.of(2026, 12, 24), r.date)
        assertEquals(LocalTime.of(13, 45, 10), r.time)
        assertEquals(listOf("Nasi Lemak Ayam", "Teh Tarik", "Roti Bakar"), r.items.map { it.name })
        assertEquals(listOf(2580L, 700L, 520L), r.items.map { it.lineTotalSen })
        assertEquals(ParsedItem("Nasi Lemak Ayam", 2000, 1290, 2580), r.items[0])
        assertEquals(350L, r.items[1].unitPriceSen)
        assertEquals(3800L, r.subtotalSen)
        assertEquals(380L, r.serviceChargeSen)
        assertEquals(listOf(TaxLine(TaxKind.SST, 600, 228)), r.taxes)
        assertEquals(2L, r.roundingSen)
        assertEquals(4410L, r.totalSen)
        assertTrue(r.paidByCash)
        assertNull(r.mismatchSen)
    }

    @Test fun `grocery with quantity rows, weighed goods, discount and Total Rounding`() {
        val r = parse("""
            PASARAYA CONTOH
            INVOICE NO: 00123
            9555012345678 Beras 5kg   28.90
            Telur Gred A
            2 x 13.50        27.00
            PISANG BERANGAN
            0.850 kg @ 6.90   5.87
            Milo 1kg         19.90 S
            Member Discount  -2.00
            Total Qty 5
            Total Rounding   -0.02
            Nett Total       79.65
            VISA             79.65
        """)
        assertEquals(listOf("Beras 5kg", "Telur Gred A", "PISANG BERANGAN", "Milo 1kg"), r.items.map { it.name })
        assertEquals(850L, r.items[2].quantityMilli)
        assertEquals(2000L, r.items[1].quantityMilli)
        assertEquals(200L, r.discountSen)
        assertEquals(-2L, r.roundingSen)
        assertEquals(7965L, r.totalSen)
        assertNull(r.mismatchSen)
        assertFalse(r.paidByCash)
    }

    @Test fun `gov tax, 8 percent and inferred rate`() {
        val r = parse("""
            HOTEL CONTOH
            Room Service      100.00
            Sub Total         100.00
            Svc Chg 10%        10.00
            Gov Tax 8%          8.00
            Grand Total       118.00
        """)
        assertEquals(TaxLine(TaxKind.GOV_TAX, 800, 800), r.taxes.single())
        assertEquals(1000L, r.serviceChargeSen)
        assertNull(r.mismatchSen)
        val inferred = parse("KEDAI A\nHaircut 50.00\nSubtotal 50.00\nService Tax 4.00\nTotal 54.00")
        assertEquals(800, inferred.taxes.single().rateBps)
        val onServiceToo = parse("KEDAI B\nLaksa 50.00\nSubtotal 50.00\nService Charge 5.00\nSST 3.30\nTotal 58.30")
        assertEquals(600, onServiceToo.taxes.single().rateBps)
    }

    @Test fun `tax-inclusive prices are not taxed twice`() {
        val r = parse("KAFE C\nLatte 10.60\nTotal 10.60\nIncludes SST 6% 0.60")
        assertTrue(r.taxInclusive)
        assertEquals(1060L, r.totalSen)
        assertNull(r.mismatchSen)
        assertTrue(parse("KAFE C\nLatte 10.60\nTotal (Incl. SST) 10.60\nSST 6% 0.60").taxInclusive)
    }

    @Test fun `Malay labels and month names`() {
        val r = parse("KEDAI RUNCIT D\nTarikh 5 Dis 2026 9:05 PM\nGula 2.85\nMinyak Masak 6.90\nJumlah Kecil 9.75\nPelarasan 0.00\nJumlah 9.75\nTunai 10.00\nBaki 0.25")
        assertEquals(LocalDate.of(2026, 12, 5), r.date)
        assertEquals(LocalTime.of(21, 5), r.time)
        assertEquals(975L, r.totalSen)
        assertEquals(2, r.items.size)
        assertTrue(r.paidByCash)
    }

    @Test fun `repairs common OCR slips and flags what doesn't add up`() {
        val r = parse("KEDAI E\nMee Goreng 7.5O\nAir Suam 0. 50\nTotal 8.00")
        assertEquals(listOf(750L, 50L), r.items.map { it.lineTotalSen })
        assertNull(r.mismatchSen)
        assertEquals(200L, parse("KEDAI E\nMee Goreng 7.50\nTotal 9.50").mismatchSen)
    }

    @Test fun `unreadable input gives an empty result, not a crash`() {
        val r = parse("???\n\n~~~")
        assertTrue(r.items.isEmpty()); assertNull(r.totalSen)
        val rnd = Random(3)
        val chars = "0123456789.,xX@% RMabcTOTALsst-()\u00A0"
        repeat(3000) { MalaysianReceiptParser().parse(List(8) { String(CharArray(rnd.nextInt(24)) { chars[rnd.nextInt(chars.length)] }) }) }
    }

    @Test fun `columns are rejoined into rows, even tilted`() {
        fun l(t: String, x: Float, y: Float, deg: Float = 0f): OcrLine {
            val a = Math.toRadians(deg.toDouble())
            val cx = (x * Math.cos(a) - y * Math.sin(a)).toFloat(); val cy = (x * Math.sin(a) + y * Math.cos(a)).toFloat()
            return OcrLine(t, cx - 40, cy - 10, cx + 40, cy + 10, deg)
        }
        for (deg in listOf(0f, 4f, -5f)) {
            val rows = RowAssembler.assemble(listOf(l("Nasi", 50f, 100f, deg), l("Teh", 50f, 130f, deg), l("7.50", 500f, 101f, deg), l("2.00", 500f, 131f, deg)))
            assertEquals("tilt $deg", listOf("Nasi  7.50", "Teh  2.00"), rows)
        }
    }

    private fun item(sen: Long, on: Boolean = true, cat: Long = 1) = ReviewItem("x", 1000, sen, sen, on, cat)
    private val charges = BillCharges(serviceChargeSen = 380, taxSen = 228, roundingSen = 2)
    private val items = listOf(item(2580), item(700, cat = 2), item(520, cat = 2))

    @Test fun `proportional mode lands exactly on the printed total`() {
        val s = ReceiptCalculator.calculate(items, charges, TaxMode.PROPORTIONAL)
        assertEquals(4410L, s.totalSen)
        assertEquals(4410L, s.itemShares.sum())
        assertEquals(4410L, s.byCategory(items, 9).values.sum())
        assertEquals(setOf(1L, 2L), s.byCategory(items, 9).keys)
    }

    @Test fun `separate mode keeps one tax entry`() {
        val s = ReceiptCalculator.calculate(items, charges, TaxMode.SEPARATE)
        assertEquals(608L, s.separateChargeSen)
        assertEquals(608L, s.byCategory(items, 9)[9])
        assertEquals(4410L, s.itemShares.sum() + s.separateChargeSen)
    }

    @Test fun `off mode saves prices only`() {
        val s = ReceiptCalculator.calculate(items, charges, TaxMode.OFF)
        assertEquals(3800L, s.totalSen); assertEquals(0L, s.roundingSen)
    }

    @Test fun `unticked items take their tax with them and drop bill rounding`() {
        val s = ReceiptCalculator.calculate(listOf(item(2580), item(700, on = false), item(520, on = false)), charges, TaxMode.PROPORTIONAL)
        assertEquals(258L, s.serviceChargeSen)
        assertEquals(155L, s.taxSen)
        assertEquals(0L, s.roundingSen)
        assertEquals(2580L + 258 + 155, s.totalSen)
        assertEquals(listOf(2993L, 0L, 0L), s.itemShares)
    }

    @Test fun `saved amounts always equal the shown total`() {
        val r = Random(7)
        repeat(5000) {
            val list = List(r.nextInt(0, 9)) { item(r.nextLong(0, 9000), r.nextBoolean(), r.nextLong(1, 4)).let { it.copy(discountSen = if (r.nextBoolean()) r.nextLong(0, it.lineTotalSen + 1) else 0) } }
            val c = BillCharges(r.nextLong(0, 9000), r.nextLong(0, 900), r.nextLong(0, 900), r.nextLong(-2, 3), r.nextInt(4) == 0)
            for (m in TaxMode.entries) {
                val s = ReceiptCalculator.calculate(list, c, m)
                assertTrue(s.totalSen >= 0)
                assertTrue(s.itemShares.all { it >= 0 } && s.separateChargeSen >= 0)
                assertEquals(s.totalSen, s.byCategory(list, 9).values.sum())
                assertEquals(s.totalSen, s.subtotalSen - s.discountSen + s.serviceChargeSen + s.taxSen + s.roundingSen)
            }
        }
        assertNotNull(r)
    }
}
