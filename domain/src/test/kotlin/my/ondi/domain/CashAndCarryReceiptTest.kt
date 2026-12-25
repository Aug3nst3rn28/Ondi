package my.ondi.domain

import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.receipt.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A real cash-and-carry receipt: total, then rounding, then "TOTAL ROUNDED". Positions are from OCR of a photo.
 * That OCR lost the minus sign on the rounding and split several rows; the phone's OCR made other slips,
 * so both are covered. The shop, its address and the card number are replaced.
 */
class CashAndCarryReceiptTest {
    private val photo = """
        931,453,1234,517,-2.3,INVOICE
        639,598,1145,653,-0.7,C0-REG:000000-D
        397,651,1378,722,-0.2,LOT 1,JALAN CONIOH,
        428,716,1349,785,-0.4,TAMAN CONTOH,50000,KUALALUMPUR.
        1534,901,1611,962,2.3,*S
        218,929,396,969,0.0,KUBIS
        373,929,602,971,-0.5,SMANIS
        636,923,870,973,-0.7,(CHINA)
        1112,981,1263,1029,0.0,1.00
        1434,977,1575,1026,0.0,4.77
        212,992,355,1041,0.0,1042
        841,982,1136,1033,-1.2,4.77X:
        1540,1040,1618,1098,2.3,*S
        208,1058,663,1108,-0.9,KACANG BUNCIS
        1115,1121,1266,1173,-0.8,1.00
        842,1124,1141,1172,-0.4,4.27 X 2
        1440,1119,1583,1168,0.0,4.27
        201,1130,347,1181,-0.8,1030
        199,1198,662,1250,-0.7,KACANG BUNCIS
        845,1263,1272,1318,-0.3,3.79 X 1.00
        1444,1260,1592,1313,-0.8,3.79
        195,1272,341,1324,-0.8,1030
        1551,1326,1632,1389,2.2,5*
        194,1344,661,1397,-0.9,KACANG BUNCIS
        1043,1410,1275,1461,0.0,X1.00
        844,1413,1071,1463,-0.8,4.08 X
        1449,1407,1596,1459,0.0,4.08
        190,1419,340,1474,-0.8,1030
        1137,1542,1650,1619,-1.5,Qty(s):16.91
        184,1563,592,1627,-0.4,Item(s) : 4
        1073,1708,1480,1787,-0.8,Rm 16.91
        463,1721,713,1792,-0.7,TOTAL
        1379,1808,1674,1864,-1.2,Rm0.01
        153,1821,875,1879,-0.7,ROUNDING ADJUSTMENT
        1383,1886,1684,1945,-1.5,Rm 16.90
        150,1906,648,1960,-0.5,TOTAL ROUNDED
        1388,1969,1692,2028,-1.1,Rm 16.90
        134,1985,252,2048,0.0,EDC
        129,2061,994,2135,-0.3,000000XXXXXX0000(VISA)
        244,2218,1528,2304,-0.8,Cashless Iransaction Information
        134,2396,524,2458,1.6,CardNumber
        926,2389,1559,2454,-1.1,000000XXXXXX0000
    """.trim().lines().map { row ->
        val p = row.trim().split(",", limit = 6)
        OcrLine(p[5], p[0].toFloat(), p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat())
    }

    /** Rows as the phone read them, slashed zeros and all. */
    private val phone = """
        INVOICE
        CONTOH - MAJU CASH & CARRY SDN BHD
        CO-REG:000000-D
        LOT 1,JALAN CONTOH,
        TAMAN CONTOH,50000,KUALA LUMPUR.
        KUBIS MANIS (CHINA)  *S
        1042  4.77 X 1.00  4.77
        KACANG BUNCIS  *S
        1030  4.27 X 1.00  4.27
        KACANG BUNCIS  *S
        1030  3.79 X 1.00  3.79
        KACANG BUNCIS  *S
        1030  4.08 X 1.0e  4.08
        Item(s): 4  Qty(s) : 16.91
        TOTAL  Rm 16.91
        ROUNDING ADJUSTMENT  -Rm 0.e1
        TOTAL ROUNDED  Rm 16.90
        EDC  Rm 16.90
        000000XXXXXX0000(VISA)
        -- Cashless Transaction Information --
    """.trimIndent().lines()

    private fun check(r: ParsedReceipt) {
        assertEquals(listOf(477L, 427L, 379L, 408L), r.items.map { it.lineTotalSen })
        assertEquals(1690L, r.totalSen)
        assertEquals(-1L, r.roundingSen)
        assertNull(r.mismatchSen)
        // "Cash & Carry" is the shop's name, not how it was paid.
        assertEquals(PaymentMethod.CREDIT_CARD, r.payment)
    }

    @Test fun `photo positions`() = check(ReceiptReader(MalaysianReceiptParser()).read(photo))

    @Test fun `rows as the phone read them`() {
        val r = MalaysianReceiptParser().parse(phone)
        check(r)
        assertEquals("CONTOH - MAJU CASH & CARRY SDN BHD", r.merchant)
        assertEquals(listOf("KUBIS MANIS (CHINA)", "KACANG BUNCIS", "KACANG BUNCIS", "KACANG BUNCIS"), r.items.map { it.name })
        // Weighed goods priced by barcode are one pack, not "4.77 pieces at RM 1.00".
        assertEquals(1000L, r.items[0].quantityMilli)
    }
}
