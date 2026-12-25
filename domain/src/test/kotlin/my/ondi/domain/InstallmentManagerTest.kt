package my.ondi.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import my.ondi.domain.installment.*
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.repository.InstallmentRepository
import my.ondi.domain.repository.PlanWithPostings
import my.ondi.domain.usecase.CategoryGuess
import my.ondi.domain.usecase.InstallmentManager
import my.ondi.domain.usecase.InvalidPlanException
import org.junit.Assert.*
import org.junit.Test

class InstallmentManagerTest {
    private class FakeClock(var day: String) : Clock() {
        override fun getZone(): ZoneId = AppTime.ZONE
        override fun withZone(z: ZoneId): Clock = this
        override fun instant(): Instant = LocalDate.parse(day).atTime(9, 0).atZone(AppTime.ZONE).toInstant()
    }

    /** Mirrors the database rules: unique (plan, month) and unique expense keys. */
    private class FakeRepo : InstallmentRepository {
        val plans = sortedMapOf<Long, InstallmentPlan>()
        val postings = mutableMapOf<Pair<Long, YearMonth>, Posting>()
        val expenses = mutableMapOf<String, Long>()
        private var seq = 0L
        override fun observe() = flowOf(emptyList<PlanWithPostings>())
        override suspend fun all() = plans.keys.toList().mapNotNull { get(it) }
        override suspend fun get(id: Long) = plans[id]?.let { p -> PlanWithPostings(p, postings.filterKeys { it.first == id }.values.toList()) }
        override suspend fun insert(plan: InstallmentPlan, prior: List<Posting>): Long {
            val id = ++seq
            plans[id] = plan.copy(id = id); prior.forEach { postings[id to it.month] = it }
            return id
        }
        override suspend fun update(plan: InstallmentPlan) { plans[plan.id] = plan }
        override suspend fun post(plan: InstallmentPlan, due: DuePosting, withExpense: Boolean): Boolean {
            if (postings.containsKey(plan.id to due.month)) return false
            postings[plan.id to due.month] = Posting(due.month, PostingKind.POSTED, due.amountSen)
            if (withExpense) check(expenses.put(due.idempotencyKey, due.amountSen) == null)
            return true
        }
        override suspend fun resume(plan: InstallmentPlan, skipped: List<YearMonth>) {
            skipped.forEach { postings[plan.id to it] = Posting(it, PostingKind.SKIPPED, 0) }; update(plan)
        }
        override suspend fun payOff(plan: InstallmentPlan, amountSen: Long, occurredAt: Long, note: String): Boolean {
            if (expenses.putIfAbsent(DuePosting.payoffKey(plan.id), amountSen) != null) return false
            update(plan); return true
        }
        override suspend fun delete(id: Long) { plans.remove(id) }
    }

    private fun paid(id: Long) = repo.postings.filterKeys { it.first == id }.values.filter { it.kind.countsAsPaid }.sumOf { it.amountSen }

    private val repo = FakeRepo()
    private val clock = FakeClock("2026-01-31")
    private val m = InstallmentManager(repo, clock)
    private fun plan(months: Int = 6) = InstallmentPlan(0, "Phone", 60_000, 60_000, startDate = LocalDate.parse("2026-01-31"), billingDay = 31, totalMonths = months, categoryId = 1, paymentMethod = PaymentMethod.CREDIT_CARD)

    @Test fun `offline for months, then opened by worker and app at once`() = runBlocking {
        val id = m.create(plan(), 0)
        assertEquals(1, repo.expenses.size)
        clock.day = "2026-04-30"
        val posted = List(20) { async(Dispatchers.Default) { m.reconcile() } }.awaitAll().sum()
        assertEquals(3, posted)
        assertEquals(setOf("inst:$id:2026-01", "inst:$id:2026-02", "inst:$id:2026-03", "inst:$id:2026-04"), repo.expenses.keys)
        clock.day = "2027-01-01"
        m.reconcile()
        assertEquals(PlanStatus.COMPLETED, repo.plans[id]!!.status)
        assertEquals(60_000L, paid(id))
        assertEquals("May and June are too old to be recorded", 4, repo.expenses.size)
    }

    @Test fun `payments from before the last three months count as paid but aren't recorded`() = runBlocking {
        clock.day = "2026-12-25"
        val id = m.create(plan(24), 0)
        val p = InstallmentEngine.progress(repo.plans[id]!!, repo.get(id)!!.postings)
        assertEquals("due every month from January to November", 11, p.paidCount)
        // 30 September is still inside three months of 25 December. 31 August isn't.
        assertEquals(setOf("inst:$id:2026-09", "inst:$id:2026-10", "inst:$id:2026-11"), repo.expenses.keys)
        assertEquals(0, m.reconcile())
    }

    @Test fun `pause posts what is owed, resume skips the gap`() = runBlocking {
        val id = m.create(plan(), 0)
        clock.day = "2026-03-01"; m.pause(id)
        assertEquals(2, repo.expenses.size)
        clock.day = "2026-05-15"; assertEquals(0, m.reconcile()); m.resume(id)
        assertEquals(2, repo.expenses.size)
        clock.day = "2026-05-31"; assertEquals(1, m.reconcile())
        clock.day = "2027-01-01"; m.reconcile()
        assertEquals(PlanStatus.COMPLETED, repo.plans[id]!!.status); assertEquals(60_000L, paid(id))
    }

    @Test fun `early payoff happens once and stops the schedule`() = runBlocking {
        val id = m.create(plan(), 0)
        assertTrue(m.payOff(id, 48_000, "")); assertFalse(m.payOff(id, 48_000, ""))
        clock.day = "2026-12-31"; assertEquals(0, m.reconcile())
        assertEquals(2, repo.expenses.size)
        assertEquals(0L, repo.get(id)!!.let { InstallmentEngine.progress(it.plan, it.postings) }.remainingSen)
    }

    @Test fun `existing plan with payments already made`() = runBlocking {
        clock.day = "2026-04-15"
        m.create(plan(), 3)
        assertTrue(repo.expenses.isEmpty())
        assertEquals(PlanProblem.AlreadyFullyPaid, assertThrows(InvalidPlanException::class.java) { runBlocking { m.create(plan(), 6) } }.problem)
    }

    @Test fun `extending a completed plan reopens it`() = runBlocking {
        val id = m.create(plan(1), 0)
        assertEquals(PlanStatus.COMPLETED, repo.plans[id]!!.status)
        m.edit(repo.plans[id]!!.copy(totalMonths = 2, totalPayableSen = 90_000))
        assertEquals(PlanStatus.ACTIVE, repo.plans[id]!!.status)
        clock.day = "2026-02-28"; m.reconcile()
        assertEquals(90_000L, repo.expenses.values.sum())
    }

    @Test fun `category guesses`() {
        val expected = mapOf(
            "PLUS Jalan Duta" to "Tolls", "Restoran Pelita" to "Dining", "Restoran Nasi Kandar Pelita" to "Mamak", "Mamak Corner" to "Mamak",
            "Shell Recharge" to "EV Charging", "Shell Kepong" to "Fuel", "Gentari EV Charging" to "EV Charging", "Parking KLCC" to "Parking",
            "TNB" to "Utilities", "Unifi" to "Telco", "Hotlink prepaid" to "Telco", "Room rental" to "Rent", "Matahari Sdn Bhd" to null, "Current account" to null,
        )
        assertEquals(expected, expected.mapValues { CategoryGuess.forMerchant(it.key) })
    }

    @Test fun `every guess is a category that exists`() {
        val names = my.ondi.domain.model.DefaultCategories.all.map { it.name }
        assertEquals(names, names.distinct())
        assertEquals(emptyList<String>(), CategoryGuess.names - names.toSet())
        assertEquals("one thing per category", emptyList<String>(), names.filter { "&" in it })
    }
}
