package my.ondi.domain

import java.time.LocalDate
import kotlin.random.Random
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.OcrLine
import my.ondi.domain.receipt.ParsedReceipt
import my.ondi.domain.receipt.ReceiptReader
import my.ondi.domain.usecase.CategoryGuess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A real restaurant bill with four columns, photographed at a slant. The quantities ("1.00 @") are text of their own, two dishes
 * were taken off the bill at .00, and long names run over two lines. Positions are from OCR of the photo; the shop's details are made up.
 */
class RestaurantBillTest {
    private val lines = """
        522,348,1285,487,5.5,GOLDEN DINING HALL
        404,451,1310,619,5.7,RESTURANT PAK ALI
        310,552,1385,715,5.6,Owned by ABC ASIA SDN BHD (0000000-A)
        414,641,1279,772,5.4,PH 03 000 00 000 HP 010 000 0000
        499,716,1187,836,6.2,abcasiasdnbhd@gmail.com
        514,777,1175,896,5.7,sst#: W10-0000-00000000
        779,1024,915,1098,5.3,BILL
        209,1088,553,1184,5.2,Table No.
        899,1150,1152,1248,5.6,VIP15
        196,1213,326,1276,6.0,Date
        767,1257,1276,1356,5.2,03/11/2025 01:14PM
        199,1319,537,1404,4.8,Description
        1061,1385,1420,1471,4.5,Amount(RM)
        198,1436,602,1503,3.7,DAAL CHANA FRY
        753,1469,924,1537,4.1,1.00@
        1015,1489,1151,1548,4.3,25.00
        1272,1506,1406,1565,4.4,25.00
        191,1524,487,1586,3.5,PLAIN NAAN
        746,1549,920,1622,6.1,11.0 @
        812,1624,842,1668,4.0,0
        1033,1574,1146,1636,4.2,3.00
        1267,1591,1401,1649,4.0,33.00
        183,1676,537,1738,3.1,PALAK PANEER
        742,1705,910,1766,3.1,2.00@
        1001,1717,1138,1778,4.7,25.00
        1256,1734,1390,1792,3.9,50.00
        181,1761,578,1826,3.1,CHICKEN CHEESY
        737,1789,906,1854,3.1,1.00 @
        998,1806,1129,1859,2.7,30.00
        1252,1818,1383,1874,3.6,30.00
        175,1829,330,1883,1.9,KOFTA
        174,1913,557,1971,2.2,DAAL MASH FRY
        731,1932,897,1990,2.8,1.00 @
        993,1943,1125,1998,2.2,25.00
        1250,1954,1382,2009,2.6,25.00
        168,2006,609,2064,2.0,CH TANDOORI LEG
        726,2023,893,2081,2.4,2.00 @
        990,2031,1122,2086,2.2,15.00
        1249,2042,1381,2097,2.6,30.00
        164,2099,542,2153,1.7,PLAIN PARATHA
        721,2112,890,2174,2.1,1.00 @
        1009,2121,1117,2177,2.2,5.00
        1270,2131,1378,2187,2.2,5.00
        158,2181,676,2248,2.2,SOFT DRINK(LARGE)
        740,2202,884,2261,2.4,.00 @
        1004,2208,1114,2265,1.1,6.00
        1299,2220,1376,2274,0.0,.00
        155,2256,287,2302,0.0,COKE
        152,2338,571,2389,1.1,FRESH LIME JUICE
        710,2346,879,2406,2.8,1.00 @
        978,2356,1110,2408,0.0,10.00
        1238,2362,1371,2417,2.2,10.00
        147,2425,543,2473,0.7,MINERAL WATER
        733,2438,877,2501,2.8,.00 @
        996,2447,1106,2501,1.6,4.00
        1292,2456,1371,2510,0.0,.00
        141,2490,368,2548,0.8,(LARGE)
        136,2592,444,2642,0.4,Bill Amount
        1203,2607,1366,2662,2.1,208.00
        127,2686,341,2737,0.0,Discount
        1252,2701,1360,2755,1.6,0.00
        122,2778,373,2833,-0.9,Sub Total
        1201,2786,1361,2835,1.5,208.00
        106,2880,202,2940,-1.8,SST
        1220,2881,1355,2938,1.7,13.73
        109,2983,483,3030,0.0,Service Charges
        1217,2983,1355,3041,2.1,20.80
        101,3088,346,3151,0.5,Total(RM)
        1188,3088,1349,3145,2.9,242.53
        96,3185,619,3244,-0.5,Rounding Adjustment
        1235,3181,1346,3242,3.2,0.02
        83,3290,704,3397,-0.6,Net Total(RM)
        1063,3289,1339,3382,3.2,242.55
        447,3435,978,3499,-1.1,03/11/2025 02:19PM
        86,3444,272,3509,-4.1,Printed
    """.trimIndent().lines().map { row ->
        val p = row.split(",", limit = 6)
        OcrLine(p[5], p[0].toFloat(), p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat())
    }

    private fun read(l: List<OcrLine>) = ReceiptReader(MalaysianReceiptParser()).read(l)

    private fun check(r: ParsedReceipt) {
        assertEquals(
            listOf("DAAL CHANA FRY", "PLAIN NAAN", "PALAK PANEER", "CHICKEN CHEESY", "DAAL MASH FRY", "CH TANDOORI LEG", "PLAIN PARATHA", "FRESH LIME JUICE"),
            r.items.map { it.name },
        )
        assertEquals(listOf(2500L, 3300, 5000, 3000, 2500, 3000, 500, 1000), r.items.map { it.netSen })
        assertEquals(listOf(1L, 11, 2, 1, 1, 2, 1, 1), r.items.map { it.quantityMilli / 1000 })
        assertEquals(listOf(2080L, 1373L, 2L, 24255L), listOf(r.serviceChargeSen, r.taxSen, r.roundingSen, r.totalSen))
        assertNull(r.mismatchSen)
    }

    @Test fun `every dish once, with its price`() {
        val r = read(lines)
        check(r)
        assertEquals("RESTURANT PAK ALI", r.merchant)
        assertEquals("Dining", CategoryGuess.forMerchant(r.merchant!!))
        assertEquals(LocalDate.of(2025, 11, 3), r.date)
    }

    @Test fun `still right when the engine reports angles roughly`() {
        val rnd = Random(5)
        repeat(100) { check(read(lines.map { it.copy(angleDegrees = it.angleDegrees + rnd.nextFloat() * 3f - 1.5f) })) }
    }

    /** Which half of a name on two lines has the price can't be told then, but the amounts can. */
    @Test fun `amounts are right when the engine gives no angles at all`() {
        val r = read(lines.map { it.copy(angleDegrees = 0f) })
        assertEquals(listOf(2500L, 3300, 5000, 3000, 2500, 3000, 500, 1000), r.items.map { it.netSen })
        assertEquals(24255L, r.totalSen)
        assertNull(r.mismatchSen)
    }
}
