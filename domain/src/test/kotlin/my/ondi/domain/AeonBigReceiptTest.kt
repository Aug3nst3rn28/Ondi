package my.ondi.domain

import java.time.LocalDate
import java.time.LocalTime
import my.ondi.domain.receipt.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A real AEON BIG receipt, photographed with the paper curling. Text positions and angles are from OCR of
 * that photo, slips included (missing minus signs, "T0TAL", unreadable header). Card and member details are blanked.
 */
class AeonBigReceiptTest {
    private val lines = """
        830,449,1296,530,-5.1,onepro ()sdhend(242559-1)
        832,481,1283,559,-4.8,Levei2,No.3,Jalan3516/1.
        909,529,1200,576,-2.6,7500.SubamJay:
        876,574,1258,644,-4.4,SS1D:B16-1808-32000021
        760,611,1200,677,-3.0,URLUEDCHSTOMER:000000000000
        1265,715,1343,764,-7.0,7.10
        807,748,1046,781,-0.7,1x9555022304335
        849,780,1123,812,-0.2,MAMEE MI SEGERAX10
        1257,783,1343,831,-5.6,-1.11
        847,813,973,846,-0.9,Discount
        1269,819,1345,865,-6.3,4.75
        804,842,1049,876,-0.5,1x9556669702997
        846,875,1094,908,-0.7,BV GULA MLK 350G
        1270,882,1348,929,-3.8,6.70
        804,904,1050,939,-1.2,1x 9556074410104
        847,934,1110,970,-0.9,GLUTINOUS R/B K.G
        1262,948,1349,993,-2.7,-1.72
        845,967,972,1002,-1.4,Discount
        1274,983,1351,1026,-4.6,6.70
        801,997,1048,1032,-0.9,1x9556074251028
        844,1025,1111,1064,-1.3,GLUTINOUS R/B K.G
        1267,1050,1351,1089,-2.1,-1.72
        841,1060,973,1098,-1.7,Discount
        1277,1082,1352,1124,-3.1,3.60
        798,1092,1047,1127,-1.2,1x9555046900377
        840,1124,1124,1159,-0.8,LS DUMPLING PASTRY
        1279,1147,1357,1190,-2.3,0.42
        796,1158,1048,1192,-0.7,1x 2022966000427
        837,1188,1107,1225,-0.4,GINGER - OLD (KG)
        1282,1217,1357,1257,0.0,6.75
        793,1223,1047,1257,-0.9,1x 9555022303321
        837,1254,1127,1289,-0.4,MAMEE CHEF C.LAKSA
        835,1288,969,1325,0.0,Discount
        1274,1283,1359,1323,0.0,0.77
        789,1321,1046,1359,-0.7,1x9555022303321
        1287,1320,1360,1357,0.0,6.75
        837,1354,1128,1394,-0.8,MAMEE CHEF C.LAKSA
        836,1395,968,1429,0.0,Discount
        1273,1387,1360,1430,0.0,-0.77
        788,1429,1048,1465,-0.7,1x 9555022302034
        1286,1428,1360,1465,0.0,5.40
        836,1464,1129,1497,0.0,MAMEE NOODLE CHKEN
        834,1498,969,1536,0.0,Discount
        1275,1495,1362,1536,0.0,-0.92
        786,1533,1047,1570,-0.7,1x9555022304335
        1288,1533,1363,1573,0.0,7.10
        835,1572,1129,1605,0.0,MAMEE MI SEGERAX10
        832,1607,968,1643,-0.4,Discount
        1277,1605,1363,1644,0.0,-1.11
        785,1643,1046,1678,-0.2,1x9557484338088
        1277,1641,1364,1681,0.0,13.00
        832,1680,1031,1715,0.0,COFFEE O BAG
        831,1714,968,1755,1.3,Discount
        1277,1711,1367,1758,0.0,1.52
        734,1787,881,1824,0.0,SUB-T0TAL
        1307,1785,1399,1828,0.0,58.63
        733,1854,1065,1893,0.5,ROUNDING ADJUSTMENTS
        1322,1859,1398,1896,0.0,0.02
        737,1892,820,1928,0.0,TOTAL
        1308,1895,1397,1930,0.0,58.65
        734,1925,868,1963,0.0,ACS VISA
        1307,1927,1398,1970,-1.3,58.65
        730,1961,1146,2002,0.3,AccNo.:000000******0000
        726,1998,1083,2041,0.6,Approval Code:000000
        725,2072,949,2116,0.8,Item Count 11
        1027,2075,1203,2121,0.7,Change Ant
        1330,2076,1406,2122,0.0,0.00
        719,2151,1014,2198,1.4,Seru, Tax Sunnary
        1130,2155,1238,2202,2.1,Anount
        1350,2154,1414,2203,4.7,Tax
        715,2191,911,2238,1.8,No Seru Tax
        1146,2193,1243,2240,0.0,58.63
        1337,2198,1414,2239,0.0,0.00
        716,2233,805,2275,1.3,Total
        1148,2236,1242,2280,0.0,58.63
        1338,2237,1417,2282,0.0,0.00
        712,2272,1297,2322,0.6,St:0000 Rg:000 Ch:0000000 TR:0000
        763,2311,860,2362,1.8,12:00
        1185,2319,1368,2364,0.9,15/11/2026
        851,2404,1209,2445,0.6,AEON BIG HYPERMARKET
        1066,2447,1248,2488,0.0,CONTOH
    """.trim().lines().map { row ->
        val p = row.trim().split(",", limit = 6)
        OcrLine(p[5], p[0].toFloat(), p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat())
    }

    private fun read(l: List<OcrLine>) = ReceiptReader(MalaysianReceiptParser()).read(l)

    private val names = listOf(
        "MAMEE MI SEGERAX10", "BV GULA MLK 350G", "GLUTINOUS R/B K.G", "GLUTINOUS R/B K.G", "LS DUMPLING PASTRY", "GINGER - OLD (KG)",
        "MAMEE CHEF C.LAKSA", "MAMEE CHEF C.LAKSA", "MAMEE NOODLE CHKEN", "MAMEE MI SEGERAX10", "COFFEE O BAG",
    )
    private val gross = listOf(710L, 475, 670, 670, 360, 42, 675, 675, 540, 710, 1300)
    private val off = listOf(111L, 0, 172, 172, 0, 0, 77, 77, 92, 111, 152)

    private fun check(r: ParsedReceipt) {
        assertEquals(names, r.items.map { it.name })
        assertEquals(gross, r.items.map { it.lineTotalSen })
        assertEquals(off, r.items.map { it.discountSen })
        assertEquals(5863L, r.itemsSen)
        assertEquals(5863L, r.subtotalSen)
        assertEquals(0L, r.discountSen)
        assertEquals(2L, r.roundingSen)
        assertEquals(5865L, r.totalSen)
        assertNull(r.mismatchSen)
        assertTrue(r.taxes.isEmpty())
    }

    @Test fun `every item gets its own price and discount`() {
        val r = read(lines)
        check(r)
        assertEquals("AEON BIG HYPERMARKET", r.merchant)
        assertEquals(LocalDate.of(2026, 11, 15), r.date)
        assertEquals(LocalTime.of(12, 0), r.time)
        assertEquals(11, r.printedItemCount)
    }

    @Test fun `first reading is already right, without needing to try other tilts`() =
        check(MalaysianReceiptParser().parse(RowAssembler.assemble(lines)))

    @Test fun `still right when the engine reports angles roughly`() {
        val rnd = kotlin.random.Random(5)
        repeat(200) { check(read(lines.map { it.copy(angleDegrees = it.angleDegrees + rnd.nextFloat() * 3f - 1.5f) })) }
    }

    @Test fun `still right when the engine gives no angles at all`() = check(read(lines.map { it.copy(angleDegrees = 0f) }))

    @Test fun `summary shows original prices, discount and what was paid`() {
        val r = read(lines)
        val items = r.items.map { ReviewItem(it.name, it.quantityMilli, it.unitPriceSen, it.lineTotalSen, true, 1, it.discountSen) }
        val charges = BillCharges(r.discountSen, r.serviceChargeSen, r.taxSen, r.roundingSen, r.taxInclusive)
        val s = ReceiptCalculator.calculate(items, charges, TaxMode.PROPORTIONAL)
        assertEquals(6827L, s.subtotalSen)
        assertEquals(964L, s.discountSen)
        assertEquals(2L, s.roundingSen)
        assertEquals(5865L, s.totalSen)
        assertEquals(599L, items[0].netSen)
        // Keeping one item saves its discounted price.
        val one = items.mapIndexed { i, it -> it.copy(selected = i == 0) }
        assertEquals(599L, ReceiptCalculator.calculate(one, charges, TaxMode.PROPORTIONAL).totalSen)
    }
}
