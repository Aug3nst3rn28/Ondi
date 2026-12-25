package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.installment.*
import my.ondi.domain.model.PaymentMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallmentEngineTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun plan(start: String, day: Int, months: Int = 12, total: Long = 120_000, status: PlanStatus = PlanStatus.ACTIVE, pausedOn: String? = null) =
        InstallmentPlan(7, "Phone", total, total, startDate = d(start), billingDay = day, totalMonths = months, categoryId = 1, paymentMethod = PaymentMethod.CREDIT_CARD, status = status, pausedOn = pausedOn?.let(::d))

    private fun List<DuePosting>.asPosted() = map { Posting(it.month, PostingKind.POSTED, it.amountSen) }

    @Test fun `day 31 clamps to month end without drifting`() {
        val due = InstallmentEngine.duePostings(plan("2027-01-31", 31, 5), emptyList(), d("2027-12-31")).map { it.dueDate.toString() }
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30", "2027-05-31"), due)
    }

    @Test fun `leap year clamps to 29 Feb`() {
        assertEquals(d("2028-02-29"), InstallmentEngine.dueDate(YearMonth.of(2028, 2), 31))
        assertEquals(d("2028-02-29"), InstallmentEngine.dueDate(YearMonth.of(2028, 2), 29))
        assertEquals(d("2027-02-28"), InstallmentEngine.dueDate(YearMonth.of(2027, 2), 29))
    }

    @Test fun `first payment moves to next month when the billing day has passed`() {
        assertEquals(YearMonth.of(2027, 1), InstallmentEngine.firstMonth(d("2027-01-15"), 15))
        assertEquals(YearMonth.of(2027, 2), InstallmentEngine.firstMonth(d("2027-01-16"), 15))
        assertEquals(YearMonth.of(2028, 1), InstallmentEngine.firstMonth(d("2027-12-20"), 5))
    }

    @Test fun `catch-up after months offline equals running every day`() {
        val p = plan("2026-10-31", 31, 8, 100_001)
        val late = InstallmentEngine.duePostings(p, emptyList(), d("2027-03-15"))
        var daily = emptyList<Posting>()
        var day = d("2026-10-01")
        while (day <= d("2027-03-15")) {
            daily = daily + InstallmentEngine.duePostings(p, daily, day).asPosted()
            day = day.plusDays(1)
        }
        assertEquals(late.asPosted(), daily)
        assertEquals(5, late.size)
        assertEquals("inst:7:2026-10", late.first().idempotencyKey)
    }

    @Test fun `running again posts nothing new`() {
        val p = plan("2026-01-05", 5)
        val first = InstallmentEngine.duePostings(p, emptyList(), d("2026-06-30"))
        assertEquals(6, first.size)
        assertTrue(InstallmentEngine.duePostings(p, first.asPosted(), d("2026-06-30")).isEmpty())
    }

    @Test fun `amounts add up exactly and the last payment absorbs leftover sen`() {
        val all = InstallmentEngine.upcoming(plan("2026-01-01", 1, 3, 10_000), emptyList()).toList()
        assertEquals(listOf(3333L, 3333L, 3334L), all.map { it.amountSen })
        assertEquals(listOf(1, 2, 3), all.map { it.number })
        for (total in listOf(12L, 99_999L, 429_900L)) assertEquals(total, InstallmentEngine.upcoming(plan("2026-01-01", 1, 12, total), emptyList()).sumOf { it.amountSen })
    }

    @Test fun `stops at the last payment`() {
        val p = plan("2026-01-01", 1, 3)
        val all = InstallmentEngine.duePostings(p, emptyList(), d("2030-01-01"))
        assertEquals(3, all.size)
        val pr = InstallmentEngine.progress(p, all.asPosted())
        assertEquals(3, pr.paidCount); assertEquals(0L, pr.remainingSen); assertNull(pr.nextDueDate)
    }

    @Test fun `paused plans post nothing and resuming moves missed months to the end`() {
        val p = plan("2026-01-10", 10, 6, 60_000)
        val before = InstallmentEngine.duePostings(p, emptyList(), d("2026-02-20")).asPosted()
        val paused = p.copy(status = PlanStatus.PAUSED, pausedOn = d("2026-02-20"))
        assertTrue(InstallmentEngine.duePostings(paused, before, d("2026-05-01")).isEmpty())
        val skipped = InstallmentEngine.monthsSkippedByPause(paused, before, d("2026-05-10"))
        assertEquals(listOf(YearMonth.of(2026, 3), YearMonth.of(2026, 4)), skipped)
        val rows = before + skipped.map { Posting(it, PostingKind.SKIPPED, 0) }
        val rest = InstallmentEngine.upcoming(p, rows).toList()
        assertEquals(d("2026-05-10"), rest.first().dueDate)
        assertEquals(d("2026-08-10"), rest.last().dueDate)
        assertEquals(60_000L, before.sumOf { it.amountSen } + rest.sumOf { it.amountSen })
    }

    @Test fun `moving the billing day never double-posts or back-posts a month`() {
        val p = plan("2026-01-10", 5)
        val rows = InstallmentEngine.duePostings(p, emptyList(), d("2026-03-06")).asPosted() // Feb, Mar
        assertEquals(2, rows.size)
        val moved = p.copy(billingDay = 25)
        assertTrue(InstallmentEngine.duePostings(moved, rows, d("2026-03-31")).isEmpty())
        assertEquals(d("2026-04-25"), InstallmentEngine.upcoming(moved, rows).first().dueDate)
    }

    @Test fun `months paid before adding the plan count but are not due`() {
        val p = plan("2026-01-01", 1, 12)
        val prior = InstallmentEngine.priorPostings(p, 4)
        assertEquals(4, prior.size)
        assertEquals(YearMonth.of(2026, 5), InstallmentEngine.duePostings(p, prior, d("2026-05-01")).single().month)
        assertEquals(4, InstallmentEngine.progress(p, prior).paidCount)
    }

    @Test fun `fees`() {
        assertEquals(100_000L, InstallmentEngine.totalPayable(100_000, FeeMode.NONE, 0, 12))
        assertEquals(105_000L, InstallmentEngine.totalPayable(100_000, FeeMode.FIXED_TOTAL, 5_000, 12))
        // RM60,000 at 3.5% flat for 9 years = RM18,900 interest
        assertEquals(7_890_000L, InstallmentEngine.totalPayable(6_000_000, FeeMode.FLAT_RATE_YEARLY, 350, 108))
    }

    @Test fun `edit after payments spreads the new balance and rejects impossible edits`() {
        val p = plan("2026-01-01", 1, 4, 40_000)
        val rows = InstallmentEngine.duePostings(p, emptyList(), d("2026-02-01")).asPosted()
        val longer = p.copy(totalMonths = 6)
        assertNull(InstallmentEngine.validateEdit(p, longer, rows))
        assertEquals(listOf(5000L, 5000L, 5000L, 5000L), InstallmentEngine.upcoming(longer, rows).map { it.amountSen }.toList())
        assertEquals(PlanProblem.ShorterThanPaid(2), InstallmentEngine.validateEdit(p, p.copy(totalMonths = 1), rows))
        assertEquals(PlanProblem.BalanceLeft, InstallmentEngine.validateEdit(p, p.copy(totalMonths = 2), rows))
        assertEquals(PlanProblem.TotalBelowPaid, InstallmentEngine.validateEdit(p, p.copy(totalPayableSen = 10_000), rows))
        assertEquals(PlanProblem.StartDateFixed, InstallmentEngine.validateEdit(p, p.copy(startDate = d("2026-01-02")), rows))
    }
}
