package my.ondi.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.capture.DuplicateCandidate
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.capture.MatchStrength
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.spentSen
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.CategoryGuess
import org.junit.Assert.*
import org.junit.Test

class BillTest {
    private class FakeClock(var day: String) : Clock() {
        var time = "09:00"
        override fun getZone(): ZoneId = AppTime.ZONE
        override fun withZone(z: ZoneId): Clock = this
        override fun instant(): Instant = LocalDate.parse(day).atTime(LocalTime.parse(time)).atZone(AppTime.ZONE).toInstant()
    }

    private class FakeExpenses : ExpenseRepository {
        val all = sortedMapOf<Long, Expense>()
        val keys = mutableSetOf<String>()
        private var seq = 0L
        override fun observe(filter: ExpenseFilter): Flow<List<Expense>> = flowOf(all.values.toList())
        override suspend fun get(id: Long) = all[id]
        override suspend fun save(expense: Expense): Long = (if (expense.id == 0L) ++seq else expense.id).also { all[it] = expense.copy(id = it) }
        override suspend fun saveReceipt(parts: List<Expense>) = parts.forEach { save(it) }
        override suspend fun delete(id: Long) { all.remove(id) }
        override suspend fun cardBillPayments(aroundMillis: Long, windowMillis: Long) = all.values.filter { it.isCardBill && abs(it.occurredAt - aroundMillis) <= windowMillis }
            .map { DuplicateCandidate(it.id, it.amountSen, it.occurredAt, it.merchant, null, false) }
        override suspend fun duplicateCandidates(aroundMillis: Long, windowMillis: Long) = all.values.filter { !it.isCardBill && abs(it.occurredAt - aroundMillis) <= windowMillis }
            .map { DuplicateCandidate(it.id, it.amountSen, it.occurredAt, it.merchant, it.categoryId, it.source.automatic) }
        override suspend fun lastCategoryFor(merchant: String): Long? = null
        override fun changes() = flowOf(Unit)
    }

    /** Mirrors the database rules: a month is settled once, and expense keys are unique. */
    private class FakeBills(private val expenses: FakeExpenses) : BillRepository {
        val rows = sortedMapOf<Long, MonthlyBill>()
        private var seq = 0L
        override fun observe() = flowOf(rows.values.toList())
        override suspend fun all() = rows.values.toList()
        override suspend fun get(id: Long) = rows[id]
        override suspend fun save(bill: MonthlyBill): Long = (if (bill.id == 0L) ++seq else bill.id).also { rows[it] = bill.copy(id = it) }
        override suspend fun settle(bill: MonthlyBill, month: YearMonth, payment: Expense?, foundExpenseId: Long?): Boolean {
            val row = rows[bill.id]?.takeIf { it.nextMonth == month } ?: return false
            rows[bill.id] = row.copy(nextMonth = month.plusMonths(1), foundExpenseId = foundExpenseId)
            if (payment != null && expenses.keys.add(bill.idempotencyKey(month))) expenses.save(payment)
            return true
        }
        override suspend fun addAfterAll(bill: MonthlyBill, month: YearMonth, payment: Expense): Boolean {
            val row = rows[bill.id]?.takeIf { it.foundExpenseId != null } ?: return false
            rows[bill.id] = row.copy(foundExpenseId = null)
            if (expenses.keys.add(bill.idempotencyKey(month))) expenses.save(payment)
            return true
        }
        override suspend fun delete(id: Long) { rows.remove(id) }
    }

    private val expenses = FakeExpenses()
    private val bills = FakeBills(expenses)
    private val clock = FakeClock("2026-12-25")
    private var remindAt = LocalTime.of(9, 0)
    private val m = BillManager(bills, expenses, clock) { remindAt }

    private fun bill(name: String = "Unifi", sen: Long = 129_00, day: Int = 5, category: Long = TELCO) =
        MonthlyBill(0, name, sen, category, PaymentMethod.BANK_TRANSFER, day = day, nextMonth = YearMonth.of(2000, 1))
    private fun paid(date: String, sen: Long, merchant: String, category: Long = TELCO, source: ExpenseSource = ExpenseSource.MANUAL) = runBlocking {
        expenses.save(Expense(0, sen, category, PaymentMethod.TNG_EWALLET, LocalDate.parse(date).atTime(LocalTime.of(20, 15)).atZone(AppTime.ZONE).toInstant().toEpochMilli(), merchant, source = source))
    }
    private val added get() = expenses.all.values.filter { it.source == ExpenseSource.BILL }.map { AppTime.dateOf(it.occurredAt).toString() }
    private fun next(id: Long) = bills.rows.getValue(id).nextDue.toString()

    @Test fun `added on its payment date, every month, once`() = runBlocking {
        val id = m.save(bill(), withPast = false)
        assertEquals("the 5th has gone by, so it starts next month", emptyList<String>(), added)
        assertEquals("2027-01-05", next(id))
        clock.day = "2027-01-04"; m.reconcile(); assertEquals(emptyList<String>(), added)
        clock.day = "2027-01-05"; List(20) { launch(Dispatchers.Default) { m.reconcile() } }.joinAll()
        assertEquals(listOf("2027-01-05"), added)
        val e = expenses.all.values.single()
        assertEquals(listOf(129_00L, "Unifi", TELCO, PaymentMethod.BANK_TRANSFER), listOf(e.amountSen, e.merchant, e.categoryId, e.paymentMethod))
        clock.day = "2027-01-31"; m.reconcile(); assertEquals(1, added.size)
        clock.day = "2027-02-05"; m.reconcile(); assertEquals(listOf("2027-01-05", "2027-02-05"), added)
    }

    @Test fun `a payment date that is today or already past`() = runBlocking {
        m.save(bill(day = 25), withPast = false); assertEquals("due today", listOf("2026-12-25"), added)
        m.save(bill("Rent", 850_00, 1, RENT), withPast = true); assertEquals("asked for this month too", listOf("2026-12-25", "2026-12-01"), added)
        val later = m.save(bill("Netflix", 54_90, 31, 3), withPast = true); assertEquals("still ahead", 2, added.size); assertEquals("2026-12-31", next(later))
    }

    @Test fun `the 31st falls on the last day of shorter months`() = runBlocking {
        m.save(bill(day = 31), withPast = false)
        for (day in listOf("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31", "2027-04-29", "2027-04-30")) { clock.day = day; m.reconcile() }
        assertEquals(listOf("2026-12-31", "2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"), added)
    }

    @Test fun `a card bill is recorded without counting, unless its payment is there already`() = runBlocking {
        val id = m.save(bill("HLB credit card", 1000_00).copy(cardBill = true, cardId = 3), withPast = false)
        clock.day = "2027-01-05"; m.reconcile()
        val e = expenses.all.values.single()
        assertEquals(listOf(ExpenseSource.CARD_BILL, null), listOf(e.source, e.cardId))
        assertEquals(0L, expenses.all.values.toList().spentSen)
        // Another card's payment and an ordinary expense for the same amount say nothing about this bill.
        paid("2027-02-04", 700_00, "Maybank credit card", source = ExpenseSource.CARD_BILL)
        paid("2027-02-04", 1000_00, "HLB credit card")
        clock.day = "2027-02-05"; m.reconcile()
        assertNull(bills.rows.getValue(id).foundExpenseId)
        assertEquals(4, expenses.all.size)
        // The amount is different every month.
        val own = paid("2027-03-03", 1234_56, "HLB Wise", source = ExpenseSource.CARD_BILL)
        clock.day = "2027-03-05"; m.reconcile()
        assertEquals(own, bills.rows.getValue(id).foundExpenseId)
        assertEquals(5, expenses.all.size)
    }

    @Test fun `the payment of a card bill doesn't settle another bill`() = runBlocking {
        m.save(bill(), withPast = false)
        paid("2027-01-04", 129_00, "Unifi", source = ExpenseSource.CARD_BILL)
        clock.day = "2027-01-05"; m.reconcile()
        assertEquals(listOf("2027-01-05"), added)
    }

    @Test fun `after months without opening the app`() = runBlocking {
        val id = m.save(bill(), withPast = false)
        clock.day = "2027-08-10"; m.reconcile()
        assertEquals("only what is still kept", listOf("2027-06-05", "2027-07-05", "2027-08-05"), added)
        assertEquals("2027-09-05", next(id))
    }

    @Test fun `a phone whose clock was ahead for a while`() = runBlocking {
        val id = m.save(bill(), withPast = false)
        clock.day = "2030-06-10"; m.reconcile(); assertEquals(listOf("2030-04-05", "2030-05-05", "2030-06-05"), added); assertEquals("2030-07-05", next(id))
        clock.day = "2026-12-26"; m.reconcile(); assertEquals("not four years of waiting", "2027-01-05", next(id)); assertEquals(3, added.size)
        clock.day = "2027-02-10"; m.reconcile(); assertEquals(5, added.size)
        clock.day = "2026-12-27"; m.reconcile(); assertEquals("2027-01-05", next(id))
        clock.day = "2027-01-05"; m.reconcile(); assertEquals("January is there already", 5, added.size); assertEquals("2027-02-05", next(id))
        clock.day = "2027-03-05"; m.reconcile(); assertEquals(listOf("2027-03-05"), added.drop(5))
    }

    @Test fun `deleting what was added doesn't bring it back`() = runBlocking {
        m.save(bill(day = 25), withPast = false)
        expenses.delete(expenses.all.firstKey()); m.reconcile(); assertEquals(emptyList<String>(), added)
        clock.day = "2027-01-25"; m.reconcile(); assertEquals(listOf("2027-01-25"), added)
    }

    @Test fun `changing the bill`() = runBlocking {
        val id = m.save(bill(day = 28), withPast = false); fun now() = bills.rows.getValue(id)
        m.save(now().copy(amountSen = 139_00), withPast = false); assertEquals(emptyList<String>(), added)
        // Moved to a day that has gone by, for a month that wasn't settled yet.
        m.save(now().copy(day = 20), withPast = false); assertEquals(emptyList<String>(), added); assertEquals("2027-01-20", next(id))
        m.save(now().copy(day = 5), withPast = true); assertEquals("January is still ahead", emptyList<String>(), added); assertEquals("2027-01-05", next(id))
        clock.day = "2027-01-05"; m.reconcile(); assertEquals(listOf("2027-01-05"), added); assertEquals(139_00L, expenses.all.values.single().amountSen)
        // Moved to later in a month that is settled.
        m.save(now().copy(day = 20), withPast = true); clock.day = "2027-01-20"; m.reconcile(); assertEquals("once a month", 1, added.size)
        assertEquals("2027-02-20", next(id))
        val other = m.save(bill("Rent", 850_00, 28, RENT), withPast = false)
        m.save(bills.rows.getValue(other).copy(day = 18), withPast = true); assertEquals("this month's too", listOf("2027-01-05", "2027-01-18"), added)
    }

    @Test fun `pausing leaves out what comes up meanwhile`() = runBlocking {
        val id = m.save(bill(day = 28), withPast = false); fun now() = bills.rows.getValue(id)
        clock.day = "2026-12-28"; m.pause(id); assertEquals("due today, so still owed", listOf("2026-12-28"), added)
        clock.day = "2027-03-10"; m.reconcile(); assertEquals(1, added.size)
        m.save(now().copy(amountSen = 99_00), withPast = true); assertTrue("an edit doesn't start it again", now().paused); assertEquals(1, added.size)
        m.resume(id); assertEquals(1, added.size); assertEquals("2027-03-28", next(id))
        clock.day = "2027-03-28"; m.reconcile(); assertEquals(listOf("2026-12-28", "2027-03-28"), added)
        m.pause(id); clock.day = "2027-04-28"; m.resume(id); assertEquals("one due on the day it carries on is added", 3, added.size)
        m.delete(id); assertEquals("what was added stays", 3, added.size); assertTrue(bills.rows.isEmpty())
    }

    @Test fun `already recorded by hand or from an alert`() = runBlocking {
        val id = m.save(bill(), withPast = false); fun found() = bills.rows.getValue(id).foundExpenseId
        val typed = paid("2027-01-02", 129_00, "TM broadband")
        clock.day = "2027-01-05"; m.reconcile()
        assertEquals("same amount and category", emptyList<String>(), added); assertEquals(typed, found()); assertEquals("2027-02-05", next(id))
        // By name, whatever the category.
        val alert = paid("2027-02-08", 129_00, "TM UNIFI KUALA LUMPUR", category = 9, source = ExpenseSource.NOTIFICATION)
        clock.day = "2027-02-10"; m.reconcile(); assertEquals(alert, found()); assertEquals(emptyList<String>(), added)
        // Another amount, another kind of thing, or too long ago.
        paid("2027-03-04", 130_00, "Unifi"); paid("2027-03-04", 129_00, "Shell", category = 9); paid("2027-02-25", 129_00, "Unifi")
        clock.day = "2027-03-05"; m.reconcile(); assertEquals(listOf("2027-03-05"), added); assertNull(found())
    }

    @Test fun `one expense stands for one bill`() = runBlocking {
        val mine = m.save(bill("Digi", 50_00, 5), withPast = false); val mums = m.save(bill("Digi mum", 50_00, 6), withPast = false)
        val typed = paid("2027-01-04", 50_00, "Digi")
        clock.day = "2027-01-05"; m.reconcile(); clock.day = "2027-01-06"; m.reconcile()
        assertEquals(typed, bills.rows.getValue(mine).foundExpenseId); assertEquals(listOf("2027-01-06"), added); assertNull(bills.rows.getValue(mums).foundExpenseId)
        // Both at once, after a few days away. What a bill added never stands for another bill.
        clock.day = "2027-02-09"; m.reconcile(); assertEquals(listOf("2027-01-06", "2027-02-05", "2027-02-06"), added)
    }

    @Test fun `it was something else after all`() = runBlocking {
        val id = m.save(bill("Digi", 50_00, 5), withPast = false); paid("2027-01-04", 50_00, "Maxis")
        clock.day = "2027-01-05"; m.reconcile(); assertEquals(emptyList<String>(), added)
        m.addAnyway(id); m.addAnyway(id); m.reconcile()
        assertEquals(listOf("2027-01-05"), added); assertEquals("2027-02-05", next(id)); assertNull(bills.rows.getValue(id).foundExpenseId)
    }

    /** The reminders Ondi shows when it looks at these times of every day. The phone is off on the days in [off]. */
    private suspend fun shown(from: String, to: String, off: Set<String> = emptySet(), times: List<String> = listOf("00:20", "08:59", "09:00", "18:30")): List<String> = buildList {
        var day = LocalDate.parse(from)
        while (day <= LocalDate.parse(to)) {
            for (t in times) if ("$day" !in off) {
                clock.day = "$day"; clock.time = t
                m.reminders().show.forEach { add("$day $t ${it.bill.name} ${it.due}"); m.reminded(it.bill.id) }
            }
            day = day.plusDays(1)
        }
    }
    private suspend fun waiting() = m.reminders().toPay.map { "${it.bill.name} ${it.due}" }
    private suspend fun nextLook() = m.reminders().next?.atZone(AppTime.ZONE)?.toLocalDateTime()?.toString()

    @Test fun `a reminder ahead and one on the day, every month`() = runBlocking {
        val id = m.save(bill(day = 5).copy(remindDays = 3), withPast = false)
        assertEquals("2027-01-02T09:00", nextLook())
        assertEquals(
            listOf("2027-01-02 09:00 Unifi 2027-01-05", "2027-01-05 09:00 Unifi 2027-01-05", "2027-02-02 09:00 Unifi 2027-02-05", "2027-02-05 09:00 Unifi 2027-02-05"),
            shown("2026-12-26", "2027-02-28"),
        )
        assertEquals("the bill itself is added all the same", listOf("2027-01-05", "2027-02-05"), added); assertEquals("2027-03-05", next(id))
        assertEquals("2027-03-02T09:00", nextLook())
    }

    @Test fun `only on the day, a week ahead, or never`() = runBlocking {
        m.save(bill("Rent", 850_00, 1, RENT).copy(remindDays = 7), withPast = false)
        m.save(bill("Netflix", 54_90, 31, 3).copy(remindDays = 0), withPast = false)
        m.save(bill("Gym", 99_00, 2, 3), withPast = false)
        assertEquals(
            listOf("2026-12-31 09:00 Netflix 2026-12-31", "2027-01-01 09:00 Rent 2027-01-01", "2027-01-25 09:00 Rent 2027-02-01", "2027-01-31 09:00 Netflix 2027-01-31", "2027-02-01 09:00 Rent 2027-02-01",
                "2027-02-22 09:00 Rent 2027-03-01", "2027-02-28 09:00 Netflix 2027-02-28"),
            shown("2026-12-26", "2027-02-28"),
        )
    }

    @Test fun `every payment date, for more than a year`() = runBlocking {
        for (days in listOf(0, 1, 3, 7)) for (day in 1..31) {
            bills.rows.clear(); expenses.all.clear(); expenses.keys.clear(); clock.day = "2026-12-25"
            m.save(bill(day = day).copy(remindDays = days), withPast = false)
            val dues = (0L..15L).map { MonthlyBill.dateIn(YearMonth.of(2026, 12).plusMonths(it), day) }
            val expected = dues.flatMap { due -> listOf(due.minusDays(days.toLong()), due).distinct().map { "$it 09:00 Unifi $due" } }.filter { it > "2026-12-26" && it < "2028-03-01" }
            assertEquals("on the $day, $days ahead", expected, shown("2026-12-26", "2028-02-29", times = listOf("09:00")))
        }
    }

    @Test fun `at the time the user picked`() = runBlocking {
        m.save(bill(day = 28).copy(remindDays = 1), withPast = false)
        remindAt = LocalTime.of(18, 30); assertEquals("2026-12-27T18:30", nextLook())
        assertEquals(listOf("2026-12-27 18:30 Unifi 2026-12-28"), shown("2026-12-26", "2026-12-27"))
        // Moved to earlier when that has gone by today: it's due now. Moved to later once it was shown: not again.
        clock.day = "2026-12-28"; clock.time = "12:00"; assertEquals("2026-12-28T18:30", nextLook())
        remindAt = LocalTime.of(9, 0); assertEquals(listOf("2026-12-28 12:00 Unifi 2026-12-28"), shown("2026-12-28", "2026-12-28", times = listOf("12:00")))
        remindAt = LocalTime.of(20, 0); assertEquals(emptyList<String>(), shown("2026-12-28", "2026-12-28", times = listOf("12:01", "20:00", "23:59")))
    }

    @Test fun `a phone that was off`() = runBlocking {
        val id = m.save(bill(day = 28).copy(remindDays = 3), withPast = false)
        suspend fun again(vararg off: String) = shown("2026-12-26", "2027-01-10", off.toSet()).also { bills.rows[id] = bills.rows.getValue(id).copy(remindedOn = null, paidMonth = YearMonth.of(2026, 11)) }
        bills.rows[id] = bills.rows.getValue(id).copy(remindedOn = null)
        assertEquals("late, but still ahead", listOf("2026-12-27 09:00 Unifi 2026-12-28", "2026-12-28 09:00 Unifi 2026-12-28"), again("2026-12-26"))
        assertEquals("only one when both were missed", listOf("2026-12-28 09:00 Unifi 2026-12-28"), again("2026-12-26", "2026-12-27"))
        assertEquals("it was due", listOf("2026-12-26 09:00 Unifi 2026-12-28", "2026-12-30 09:00 Unifi 2026-12-28"), again("2026-12-27", "2026-12-28", "2026-12-29"))
        val holiday = (26..31).map { "2026-12-$it" }.toTypedArray()
        assertEquals("nobody needs to hear that any more", emptyList<String>(), again(*holiday, "2027-01-01"))
    }

    @Test fun `in sight from the first reminder until just after the date`() = runBlocking {
        m.save(bill(day = 28).copy(remindDays = 1), withPast = false)
        val days = (26..31).map { "2026-12-$it" } + listOf("2027-01-01", "2027-01-26", "2027-01-27")
        assertEquals(listOf("2026-12-27", "2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-27"), days.filter { clock.day = it; waiting().isNotEmpty() })
        m.save(bill("Rent", 850_00, 27, RENT).copy(remindDays = 0), withPast = false)
        assertEquals("the first to pay comes first", listOf("Rent 2027-01-27", "Unifi 2027-01-28"), waiting()); assertEquals(waiting(), m.observeToPay().first().map { "${it.bill.name} ${it.due}" })
    }

    @Test fun `paid ends it for that month`() = runBlocking {
        val id = m.save(bill(day = 28).copy(remindDays = 1), withPast = false); val dec = YearMonth.of(2026, 12)
        assertEquals(1, shown("2026-12-27", "2026-12-27").size)
        m.setPaid(id, dec, true); assertEquals(emptyList<String>(), waiting()); assertEquals("2027-01-27T09:00", nextLook())
        assertEquals("added on its date all the same", emptyList<String>(), added)
        m.setPaid(id, dec, false); assertEquals("tapped by mistake", listOf("Unifi 2026-12-28"), waiting()); assertEquals("2026-12-28T09:00", nextLook())
        assertEquals("what was shown today isn't shown again", emptyList<String>(), shown("2026-12-27", "2026-12-27"))
        m.setPaid(id, dec, true)
        assertEquals(listOf("2027-01-27 09:00 Unifi 2027-01-28", "2027-01-28 09:00 Unifi 2027-01-28"), shown("2026-12-28", "2027-02-10")); assertEquals(listOf("2026-12-28", "2027-01-28"), added)
        // From a notification that has been there for a while.
        m.setPaid(id, YearMonth.of(2027, 2), true); m.setPaid(id, YearMonth.of(2027, 1), true); assertTrue(bills.rows.getValue(id).isPaid(YearMonth.of(2027, 2)))
        // An edit keeps it.
        m.save(bills.rows.getValue(id).copy(amountSen = 139_00, paidMonth = null), withPast = false); assertEquals(emptyList<String>(), shown("2027-02-11", "2027-02-28"))
    }

    @Test fun `no reminder of what is recorded already`() = runBlocking {
        m.save(bill(day = 28).copy(remindDays = 3), withPast = false)
        val early = paid("2026-12-26", 129_00, "TM UNIFI"); assertEquals(emptyList<String>(), shown("2026-12-26", "2026-12-31"))
        assertEquals("found, not added", emptyList<String>(), added)
        // Deleted again before the date.
        paid("2027-01-25", 129_00, "Unifi").let { clock.day = "2027-01-26"; assertEquals(emptyList<String>(), waiting()); expenses.delete(it) }
        assertEquals(listOf("2027-01-26 09:00 Unifi 2027-01-28", "2027-01-28 09:00 Unifi 2027-01-28"), shown("2027-01-26", "2027-02-05"))
        assertNotNull(expenses.get(early))
    }

    @Test fun `one payment stands for one reminder`() = runBlocking {
        m.save(bill("Digi", 50_00, 27).copy(remindDays = 1), withPast = false); m.save(bill("Digi mum", 50_00, 28).copy(remindDays = 1), withPast = false)
        paid("2026-12-26", 50_00, "Digi"); clock.day = "2026-12-27"; assertEquals(listOf("Digi mum 2026-12-28"), waiting())
        clock.day = "2026-12-28"; assertEquals(listOf("Digi mum 2026-12-28"), waiting())
    }

    @Test fun `setting up a bill doesn't remind of it straight away`() = runBlocking {
        fun on(day: String, time: String) { clock.day = day; clock.time = time }
        on("2026-12-27", "14:00"); m.save(bill(day = 28).copy(remindDays = 1), withPast = false)
        assertEquals("it's in sight though", listOf("Unifi 2026-12-28"), waiting())
        assertEquals(listOf("2026-12-28 09:00 Unifi 2026-12-28"), shown("2026-12-27", "2026-12-31", times = listOf("09:00", "14:01")))
        on("2027-01-27", "08:00"); val early = m.save(bill("Rent", 850_00, 28, RENT).copy(remindDays = 1), withPast = false)
        assertEquals("today's is still to come", listOf("2027-01-27 09:00 Rent 2027-01-28"), shown("2027-01-27", "2027-01-27", times = listOf("08:01", "09:00")).filter { "Rent" in it })
        m.delete(early); bills.rows.clear()
        // Its date has gone by this month, whether or not that payment is added too. Later there is something to say.
        on("2027-02-28", "10:00"); m.save(bill("A", 10_00, 27).copy(remindDays = 1), withPast = true); m.save(bill("B", 11_00, 26).copy(remindDays = 1), withPast = false)
        assertEquals(emptyList<String>(), waiting()); assertEquals("2027-03-25T09:00", nextLook())
        // Moved to a date that has gone by.
        val moved = m.save(bill("C", 12_00, 28).copy(remindDays = 1), withPast = false); assertEquals(listOf("C 2027-02-28"), waiting())
        m.save(bills.rows.getValue(moved).copy(day = 26), withPast = false); assertEquals(emptyList<String>(), waiting())
    }

    @Test fun `no reminders of a paused or deleted bill`() = runBlocking {
        val id = m.save(bill(day = 28).copy(remindDays = 3), withPast = false); clock.day = "2026-12-26"
        m.pause(id); assertEquals(emptyList<String>(), waiting()); assertNull(nextLook()); assertEquals(emptyList<String>(), shown("2026-12-26", "2027-01-29"))
        m.resume(id); assertEquals("what came up meanwhile is over", emptyList<String>(), waiting()); assertEquals("2027-02-25T09:00", nextLook())
        clock.day = "2027-02-26"; assertEquals(1, waiting().size); m.delete(id); assertEquals(emptyList<String>(), waiting()); assertNull(nextLook()); m.reminded(id); m.setPaid(id, YearMonth.of(2027, 2), true)
        assertTrue(bills.rows.isEmpty())
    }

    @Test fun `bills from before there were reminders`() = runBlocking {
        fun old(name: String, day: Int, next: String) { bills.rows[day.toLong()] = bill(name, 1000L + day, day).copy(id = day.toLong(), nextMonth = YearMonth.parse(next), remindDays = 1) }
        clock.day = "2026-12-28"; clock.time = "16:00"; old("Past", 27, "2027-01"); old("Today", 28, "2027-01"); old("Tomorrow", 29, "2026-12"); old("Later", 31, "2026-12")
        assertEquals("before Ondi has looked at them", listOf("Today 2026-12-28", "Tomorrow 2026-12-29"), m.observeToPay().first().map { "${it.bill.name} ${it.due}" })
        assertEquals(listOf("2026-12-28 16:00 Today 2026-12-28", "2026-12-28 16:00 Tomorrow 2026-12-29"), shown("2026-12-28", "2026-12-28", times = listOf("16:00", "17:00")))
        clock.day = "2026-12-30"; assertEquals("Past is over", listOf("Today 2026-12-28", "Tomorrow 2026-12-29", "Later 2026-12-31"), waiting())
    }

    @Test fun `a phone whose clock was ahead still reminds`() = runBlocking {
        val id = m.save(bill(day = 28).copy(remindDays = 1), withPast = false)
        clock.day = "2030-06-28"; assertEquals(1, shown("2030-06-27", "2030-06-27").size); m.setPaid(id, YearMonth.of(2030, 6), true)
        assertEquals(listOf("2026-12-27 09:00 Unifi 2026-12-28", "2026-12-28 09:00 Unifi 2026-12-28"), shown("2026-12-26", "2026-12-31"))
    }

    @Test fun `recorded again after Ondi added it`() {
        fun on(date: String) = AppTime.noon(LocalDate.parse(date))
        val auto = listOf(DuplicateCandidate(7, 129_00, on("2027-01-05"), "Wi-Fi", TELCO, automatic = true))
        fun s(date: String, shop: String?, category: Long?, sen: Long = 129_00) = DuplicateDetector.find(sen, on(date), shop, auto, category)?.strength
        assertEquals("the bank's words for it", MatchStrength.LIKELY, s("2027-01-07", "TM UNIFI", TELCO))
        assertEquals(MatchStrength.LIKELY, s("2026-12-30", "wi-fi rumah", null))
        assertEquals("a name that says nothing", MatchStrength.POSSIBLE, s("2027-01-07", "TAN AH KOW", null))
        assertEquals("petrol for the same amount", MatchStrength.POSSIBLE, s("2027-01-07", "SHELL", 9))
        assertNull(s("2027-01-13", "TM UNIFI", TELCO)); assertNull(s("2027-01-07", "TM UNIFI", TELCO, 129_10))
        // Anything else still has to be from the same day.
        assertNull(DuplicateDetector.find(129_00, on("2027-01-07"), "Wi-Fi", auto.map { it.copy(automatic = false) }, TELCO))
    }

    @Test fun `the month's fixed payments`() {
        val today = LocalDate.parse("2026-12-10"); val month = YearMonth.of(2026, 12)
        val unifi = bill().copy(id = 1, nextMonth = YearMonth.of(2027, 1), foundExpenseId = 2)
        val list = listOf(
            bill("Rent", 850_00, 1, RENT).payment(month).copy(id = 1), Expense(2, 129_00, TELCO, PaymentMethod.CASH, AppTime.noon(today), "TM"),
            Expense(3, 21_00, 9, PaymentMethod.CASH, AppTime.noon(today), "Mamak"),
        )
        val upcoming = bill("Netflix", 55_00, 20, 3).copy(id = 3, nextMonth = month)
        val s = Analytics.monthSummary(month, today, list, 2_000_00, emptyList(), listOf(unifi, upcoming, upcoming.copy(id = 4, paused = true)))
        assertEquals("added, found and still to come", (850 + 129 + 55) * 100L, s.committedSen); assertEquals(55_00L, s.stillDueSen)
        assertEquals("what is still to come is set aside", (2_000_00L - 1_000_00 - 55_00) / 22, s.perDayLeftSen)
        val before = Analytics.monthSummary(YearMonth.of(2026, 11), today, list, null, emptyList(), listOf(unifi, upcoming))
        assertEquals(0L, before.committedSen); assertEquals(0L, before.stillDueSen)
    }

    @Test fun `a bill's name says what it is, in any language`() {
        val expected = mapOf(
            "Rent" to "Rent", "Sewa rumah" to "Rent", "房租" to "Rent", "Bilik sewa" to "Rent",
            "Wi-Fi" to "Telco", "wifi rumah" to "Telco", "Unifi" to "Telco", "TIME Fibre" to "Telco", "Phone" to "Telco", "Telefon" to "Telco", "电话费" to "Telco", "网费" to "Telco", "Maxis" to "Telco", "Digi mum" to "Telco", "Phone mak" to "Telco",
            "Electricity" to "Utilities", "Elektrik" to "Utilities", "TNB" to "Utilities", "电费" to "Utilities", "Water" to "Utilities", "Air" to "Utilities", "Bil air" to "Utilities", "水费" to "Utilities",
            "Streaming" to "Subscriptions", "Penstriman" to "Subscriptions", "影音订阅" to "Subscriptions", "Netflix" to "Subscriptions", "Gym" to "Subscriptions",
            "For parents" to "Family Support", "Untuk ibu bapa" to "Family Support", "给父母" to "Family Support", "家用" to "Family Support",
            "Insurance" to "Healthcare", "Insurans" to "Healthcare", "保险" to "Healthcare", "Condo maintenance" to "Housing", "Something else" to null,
        )
        assertEquals(expected, expected.mapValues { CategoryGuess.forBill(it.key) })
        assertEquals(emptyList<String>(), CategoryGuess.names - DefaultCategories.all.map { it.name }.toSet())
        assertNull("not on a receipt", CategoryGuess.forMerchant("AIR MINERAL 1.5L"))
    }

    @Test fun `sample bills carry on where the sample expenses stop`() {
        val today = LocalDate.parse("2026-12-05"); val ids = DefaultCategories.all.mapIndexed { i, c -> c.name to i + 1L }.toMap()
        val sample = SampleData.bills(today, ids::getValue)
        assertEquals(listOf("2027-01-01", "2026-12-07", "2027-01-03", "2026-12-14"), sample.map { it.nextDue.toString() })
        val s = Analytics.monthSummary(YearMonth.from(today), today, SampleData.expenses(today, categoryId = ids::getValue), null, emptyList<Pair<InstallmentPlan, List<my.ondi.domain.installment.Posting>>>(), sample)
        assertEquals(sample.sumOf { it.amountSen }, s.committedSen); assertEquals(68_00L + 54_90, s.stillDueSen)
    }

    private companion object { const val TELCO = 1L; const val RENT = 2L }
}
