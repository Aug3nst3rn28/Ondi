package my.ondi.domain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.backup.*
import my.ondi.domain.export.ExpenseExport
import my.ondi.domain.installment.*
import my.ondi.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class AnalyticsExportBackupTest {
    private fun e(date: String, sen: Long, cat: Long = 1, pay: PaymentMethod = PaymentMethod.CASH, merchant: String = "", note: String = "") =
        Expense(1, sen, cat, pay, AppTime.noon(LocalDate.parse(date)), merchant, note, listOf("a", "b"))

    @Test fun `month summary`() {
        val today = LocalDate.parse("2026-12-10")
        val plan = InstallmentPlan(1, "Phone", 120_000, 120_000, startDate = LocalDate.parse("2026-11-15"), billingDay = 15, totalMonths = 12, categoryId = 1, paymentMethod = PaymentMethod.CREDIT_CARD)
        val postings = listOf(Posting(YearMonth.of(2026, 11), PostingKind.POSTED, 10_000))
        val s = Analytics.monthSummary(
            YearMonth.of(2026, 12), today,
            listOf(e("2026-12-01", 6000), e("2026-12-09", 2000, 2, PaymentMethod.MAE), e("2026-11-05", 4000), e("2026-11-20", 99_999)),
            100_000, listOf(plan to postings),
        )
        assertEquals(8000L, s.spentSen)
        assertEquals(listOf(1L, 2L), s.byCategory.map { it.key })
        assertEquals(0.75f, s.byPayment.first().fraction, 0.001f)
        assertEquals(10_000L, s.committedSen); assertEquals(10_000L, s.stillDueSen) // due on the 15th, not posted yet
        assertEquals(0.1f, s.commitmentRatio!!, 0.001f)
        assertEquals(1.0f, s.changeVsPrevious!!, 0.001f) // 80 vs 40 by the 10th, ignoring 20 Nov
        assertEquals(listOf(YearMonth.of(2026, 10), YearMonth.of(2026, 11), YearMonth.of(2026, 12)), s.trend.map { it.month })
        assertEquals(listOf(0L, 103_999L, 8000L), s.trend.map { it.amountSen })
        assertEquals("what is still due is set aside", 82_000L / 22, s.perDayLeftSen)
    }

    @Test fun `three months are kept, and only whole ones are summed up`() {
        for (day in generateSequence(LocalDate.parse("2026-01-01")) { it.plusDays(1) }.takeWhile { it.year < 2029 }) {
            val oldest = Retention.oldestDay(day)
            val months = Retention.fullMonths(day)
            assertEquals(3, months.size)
            assertEquals(YearMonth.from(day), months.last())
            assertTrue("$day", months.first().atDay(1) >= oldest)
            assertTrue("$day", months.first().minusMonths(1).atDay(1) <= oldest)
        }
        assertEquals(LocalDate.parse("2026-09-25"), Retention.oldestDay(LocalDate.parse("2026-12-25")))
        assertEquals(LocalDate.parse("2027-02-28"), Retention.oldestDay(LocalDate.parse("2027-05-31")))
        // Deleting waits a day after the first run, and whenever the clock seems to have jumped.
        fun step(last: String?, today: String) = Retention.cleanUp(last?.let(LocalDate::parse), LocalDate.parse(today))
        assertEquals(Retention.CleanUp.ONLY_NOTE_THE_DAY, step(null, "2026-12-25"))
        assertEquals(Retention.CleanUp.DONE_TODAY, step("2026-12-25", "2026-12-25"))
        assertEquals(Retention.CleanUp.DELETE, step("2026-12-25", "2026-12-26"))
        assertEquals(Retention.CleanUp.DELETE, step("2026-12-25", "2027-02-08"))
        assertEquals(Retention.CleanUp.ONLY_NOTE_THE_DAY, step("2026-12-25", "2027-02-09"))
        assertEquals(Retention.CleanUp.ONLY_NOTE_THE_DAY, step("2000-01-01", "2026-12-25")) // what a restored backup is marked with
    }

    @Test fun `the oldest month isn't compared with one that is partly gone`() {
        val today = LocalDate.parse("2026-12-25")
        val list = listOf(e("2026-09-28", 5000), e("2026-10-10", 8000), e("2026-11-10", 4000), e("2026-12-10", 6000))
        fun change(m: Int) = Analytics.monthSummary(YearMonth.of(2026, m), today, list, null, emptyList()).changeVsPrevious
        assertNull(change(10)); assertEquals(-0.5f, change(11)!!, 0.001f); assertEquals(0.5f, change(12)!!, 0.001f)
        assertEquals(listOf(8000L, 4000L, 6000L), Analytics.monthSummary(YearMonth.of(2026, 10), today, list, null, emptyList()).trend.map { it.amountSen })
    }

    @Test fun `month boundary uses Malaysian time`() {
        val justAfterMidnightKl = java.time.Instant.parse("2026-11-30T16:30:00Z").toEpochMilli()
        assertEquals(LocalDate.parse("2026-12-01"), AppTime.dateOf(justAfterMidnightKl))
    }

    @Test fun `empty month does not divide by zero`() {
        val s = Analytics.monthSummary(YearMonth.of(2026, 1), LocalDate.parse("2026-12-10"), emptyList(), null, emptyList())
        assertNull(s.commitmentRatio); assertNull(s.changeVsPrevious); assertNull(s.budgetFraction)
    }

    @Test fun `csv escapes quotes and defuses formulas`() {
        val out = StringBuilder()
        ExpenseExport.writeCsv(out, listOf(e("2026-12-01", 1250, merchant = "=HYPERLINK(\"x\")", note = "a,b\nc")), { "Dining & Mamak" }, { "Cash" })
        val body = out.toString().substringAfter("\r\n")
        assertEquals("1,2026-12-01,12:00,12.50,Dining & Mamak,Cash,\"'=HYPERLINK(\"\"x\"\")\",\"a,b\nc\",a;b,manual,\r\n", body)
    }

    @Test fun `exports add up to what was spent, with card bills set apart`() {
        val list = listOf(e("2026-12-01", 1250), e("2026-12-05", 90_000, merchant = "HLB").copy(source = ExpenseSource.CARD_BILL))
        val csv = StringBuilder().also { o -> ExpenseExport.writeCsv(o, list, { "Misc" }, { "Cash" }) }.trim('\uFEFF').trim().split("\r\n").map { it.split(",") }
        val amount = csv[0].indexOf("amount_myr")
        assertEquals(listOf("12.50", "0.00"), csv.drop(1).map { it[amount] })
        assertEquals(listOf("", "900.00"), csv.drop(1).map { it[csv[0].indexOf("card_bill_myr")] })
        assertEquals("", csv[2][csv[0].indexOf("category")])
        val json = StringBuilder().also { ExpenseExport.writeJson(it, list, 0, { "Misc" }, { null }) }
        assertEquals(listOf("1250", "0"), Regex("\"amountSen\":(\\d+)").findAll(json).map { it.groupValues[1] }.toList())
        assertEquals(listOf("90000"), Regex("\"cardBillSen\":(\\d+)").findAll(json).map { it.groupValues[1] }.toList())
        val part = listOf(list[1].copy(unrecordedSen = 10_000))
        val row = StringBuilder().also { ExpenseExport.writeCsv(it, part, { "Misc" }, { "Bank" }) }.lines()[1].split(",")
        assertEquals("what counts, its category, and all that was paid", listOf("100.00", "Misc", "900.00"), listOf(row[3], row[4], row[10].trim()))
    }

    @Test fun `json escapes control characters`() {
        val out = StringBuilder()
        ExpenseExport.writeJson(out, listOf(e("2026-12-01", 5, note = "q\"\\\n\u0001")), 0, { "Misc" }, { null })
        assertTrue(out.contains("""q\"\\\n\u0001"""))
        assertTrue(out.contains("\"occurredAt\":\"2026-12-01T12:00+08:00\""))
    }

    private fun seal(data: ByteArray, pw: String) = ByteArrayOutputStream().also { o -> BackupCrypto.encrypt(o, pw.toCharArray(), 1000).use { it.write(data) } }.toByteArray()
    private fun open(data: ByteArray, pw: String) = ByteArrayOutputStream().also { BackupCrypto.decrypt(ByteArrayInputStream(data), pw.toCharArray(), it) }.toByteArray()

    @Test fun `backup round trip at chunk edges`() {
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 200_000)) {
            val d = ByteArray(n) { (it * 31).toByte() }
            assertArrayEquals("$n", d, open(seal(d, "pw"), "pw"))
        }
    }

    @Test fun `backup rejects wrong password, tampering, truncation and other files`() {
        val sealed = seal(ByteArray(150_000), "right")
        assertThrows(WrongPasswordOrCorruptException::class.java) { open(sealed, "wrong") }
        assertThrows(WrongPasswordOrCorruptException::class.java) { open(sealed.clone().also { it[5000] = (it[5000] + 1).toByte() }, "right") }
        // cut exactly after the first chunk
        assertThrows(WrongPasswordOrCorruptException::class.java) { open(sealed.copyOf(36 + 5 + 65_536 + 16), "right") }
        assertThrows(WrongPasswordOrCorruptException::class.java) { open(sealed + 0, "right") }
        assertThrows(NotABackupException::class.java) { open("hello world, definitely not a backup file".toByteArray(), "x") }
    }

    @Test fun `sample data is repeatable and never in the future`() {
        val today = LocalDate.parse("2026-12-24")
        val a = SampleData.expenses(today) { 1 }
        assertEquals(a, SampleData.expenses(today) { 1 })
        assertTrue(a.size > 80 && a.all { AppTime.dateOf(it.occurredAt) in Retention.oldestDay(today)..today && it.amountSen > 0 })
        assertEquals(2, SampleData.plans(today) { 1 }.size)
        val names = DefaultCategories.all.map { it.name }.toSet()
        SampleData.expenses(today) { assertTrue(it, it in names); 1 }
    }
}
