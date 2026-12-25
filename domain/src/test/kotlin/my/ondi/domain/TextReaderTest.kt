package my.ondi.domain

import java.time.LocalDate
import javax.imageio.ImageIO
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.OcrLine
import my.ondi.domain.receipt.Pixels
import my.ondi.domain.receipt.ReceiptReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The second text reader, with the models the app ships, and when it gets its turn. */
class TextReaderTest {
    private val receipts = ReceiptReader(MalaysianReceiptParser())

    /** A made-up receipt, slanted by 5 degrees and slightly out of focus. */
    @Test fun `reads a slanted photo into a receipt that adds up`() {
        val r = receipts.read(Models.textReader().read(Models.pixels(ImageIO.read(javaClass.getResource("/receipt.png")))))
        assertEquals("RESTORAN CONTOH SDN BHD", r.merchant)
        assertEquals(LocalDate.of(2026, 11, 3), r.date)
        assertEquals(listOf("NASI LEMAK", "MEE GORENG", "ROTI CANAI", "TEH TARIK"), r.items.map { it.name })
        assertEquals(listOf(1700L, 900, 600, 560), r.items.map { it.netSen })
        assertEquals(listOf(2000L, 1000, 3000, 2000), r.items.map { it.quantityMilli })
        assertEquals(listOf(376L, 226L, -2L, 4360L), listOf(r.serviceChargeSen, r.taxSen, r.roundingSen, r.totalSen))
        assertNull(r.mismatchSen)
    }

    @Test fun `a photo without text gives nothing`() {
        for ((w, h) in listOf(600 to 900, 1 to 1, 2000 to 3)) assertTrue(Models.textReader().read(Pixels(w, h, IntArray(w * h) { -1 })).isEmpty())
    }

    // When it gets its turn

    private fun lines(vararg rows: String) = rows.mapIndexed { i, s -> OcrLine(s, 0f, i * 40f, 300f, i * 40f + 30f) }
    private val right = lines("KEDAI A", "Gula 2.85", "Tepung 3.15", "TOTAL 6.00")
    private val short = lines("KEDAI A", "Gula 2.85", "TOTAL 6.00")

    @Test fun `a receipt that adds up isn't read twice`() {
        assertEquals(2, receipts.read(right) { fail("read again"); null }.items.size)
    }
    @Test fun `one that doesn't is read again`() {
        val r = receipts.read(short) { right }
        assertEquals(2, r.items.size)
        assertNull(r.mismatchSen)
    }
    @Test fun `when neither adds up, the first reading stays and says so`() {
        val r = receipts.read(short) { lines("KEDAI A", "Tepung 3.15", "TOTAL 6.00") }
        assertEquals(listOf("Gula"), r.items.map { it.name })
        assertEquals(315L, r.mismatchSen)
    }
    @Test fun `when the second reader can't run or finds nothing, the first reading stays and says so`() {
        assertEquals(315L, receipts.read(short) { null }.mismatchSen)
        assertEquals(315L, receipts.read(short) { emptyList() }.mismatchSen)
    }
    @Test fun `a photo the first reader found nothing in is read again`() = assertEquals(600L, receipts.read(emptyList()) { right }.totalSen)
}
