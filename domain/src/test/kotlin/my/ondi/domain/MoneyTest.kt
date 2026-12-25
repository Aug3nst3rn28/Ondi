package my.ondi.domain

import my.ondi.domain.money.Allocation
import my.ondi.domain.money.CashRounding
import my.ondi.domain.money.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MoneyTest {
    @Test fun `formats and parses ringgit`() {
        assertEquals("RM\u00A01,234,567.05", Money.format(123456705))
        assertEquals("-RM\u00A00.50", Money.format(-50))
        assertEquals("what the app writes can be typed back in", 123450L, Money.parse(Money.format(123450)))
        assertEquals(123450L, Money.parse("RM 1,234.5"))
        assertEquals(50L, Money.parse(".50"))
        assertEquals(1200L, Money.parse("12."))
        listOf("", "abc", "1.234", "-5", "1.2.3").forEach { assertNull(it, Money.parse(it)) }
    }

    @Test fun `cash rounding follows the 5 sen rule`() {
        val expected = mapOf(1000 to 1000, 1001 to 1000, 1002 to 1000, 1003 to 1005, 1004 to 1005, 1005 to 1005, 1006 to 1005, 1007 to 1005, 1008 to 1010, 1009 to 1010)
        expected.forEach { (raw, rounded) -> assertEquals("$raw", rounded.toLong(), CashRounding.roundedTotal(raw.toLong())) }
        assertEquals(-2L, CashRounding.adjustment(1007))
    }

    @Test fun `allocation always adds up`() {
        assertEquals(listOf(34L, 33L, 33L), Allocation.proportional(100, listOf(1, 1, 1)))
        assertEquals(listOf(-1L, -1L, 0L), Allocation.proportional(-2, listOf(1, 1, 1)))
        val r = Random(1)
        repeat(2000) {
            val w = List(r.nextInt(1, 12)) { r.nextLong(0, 50_000) }
            val total = r.nextLong(-5_000, 50_000)
            val parts = Allocation.proportional(total, w)
            assertEquals(total, parts.sum())
            val sum = w.sum()
            if (sum > 0) parts.forEachIndexed { i, p -> assertTrue(Math.abs(p - total.toDouble() * w[i] / sum) < 1.0) }
        }
    }
}
