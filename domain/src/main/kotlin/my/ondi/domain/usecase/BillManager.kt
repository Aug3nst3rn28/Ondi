package my.ondi.domain.usecase

import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.bill.BillMatch
import my.ondi.domain.bill.DueBill
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.bill.Reminders
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.model.Expense
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.ExpenseRepository

/**
 * The only way monthly bills change. The daily worker and the app-open pass both call [reconcile]; the lock keeps them from
 * interleaving with an edit, and the repository settles a month only once.
 */
class BillManager(
    private val repo: BillRepository,
    private val expenses: ExpenseRepository,
    private val clock: Clock,
    /** The time of day for reminders, the same for every bill. */
    private val remindAt: suspend () -> LocalTime = { MonthlyBill.REMIND_AT },
) {
    private val lock = Mutex()
    private fun today(): LocalDate = AppTime.today(clock)
    private suspend fun isTimeToRemind(): Boolean = clock.instant().atZone(AppTime.ZONE).toLocalTime() >= remindAt()

    /** Whoever is setting up a bill right now needs no reminder of it, unless today's is still to come. */
    private suspend fun MonthlyBill.withoutMissedReminders() = copy(remindedOn = if (isTimeToRemind()) today() else today().minusDays(1))

    /** Adds every payment that has come due. Safe to call any number of times. */
    suspend fun reconcile() = lock.withLock { addDue() }

    /** The expense the user has recorded themselves for the first month of [bill], which isn't saved yet. */
    suspend fun recordedFor(bill: MonthlyBill): Expense? =
        find(bill, bill.nextMonth, repo.all().filter { it.id != bill.id }.mapNotNull { it.foundExpenseId })?.let { expenses.get(it) }

    /**
     * Saves what the form holds, as a new bill when the id is 0. A bill starts with the month that is running.
     * @param withPast whether a payment date that has already gone by still counts. One that is today always does.
     */
    suspend fun save(bill: MonthlyBill, withPast: Boolean): Long = lock.withLock {
        val old = if (bill.id == 0L) null else repo.get(bill.id) ?: return@withLock bill.id
        val new = bill.copy(
            nextMonth = old?.nextMonth ?: YearMonth.from(today()), paused = old?.paused ?: false, foundExpenseId = old?.foundExpenseId, paidMonth = old?.paidMonth,
        ).withoutMissedReminders().let { if (old?.day == it.day) it else it.paidBefore(today()) } // nor of a date that was over before it was set
        // A paused bill picks its month when it carries on.
        val id = repo.save(if (withPast || new.paused) new else new.startingFrom(today()))
        addDue()
        id
    }

    suspend fun pause(id: Long) = lock.withLock {
        addDue() // anything already due is still owed
        repo.get(id)?.let { repo.save(it.copy(paused = true)) }
    }

    /** Payments that came up while it was paused are left out. */
    suspend fun resume(id: Long) = lock.withLock {
        repo.get(id)?.let { repo.save(it.copy(paused = false).startingFrom(today()).withoutMissedReminders().paidBefore(today())) }
        addDue()
    }

    /** What there is to pay these days, soonest first: every bill with reminders that neither the user nor their expenses say is paid. */
    fun observeToPay(): Flow<List<DueBill>> = combine(repo.observe(), expenses.changes()) { bills, _ -> toPay(bills) }

    /** What to remind of and when to look again. Adds what has come due first, so that the answer fits what is recorded. */
    suspend fun reminders(): Reminders = lock.withLock {
        addDue()
        val bills = repo.all()
        val toPay = toPay(bills)
        val time = remindAt()
        val onTime = isTimeToRemind()
        val show = if (onTime) toPay.filter { it.bill.nextReminder(today()) == today() } else emptyList()
        val done = show.mapTo(HashSet()) { it.bill.id }
        val from = if (onTime) today().plusDays(1) else today()
        val next = bills.mapNotNull { (if (it.id in done) it.copy(remindedOn = today()) else it).nextReminder(from) }.minOrNull()
        Reminders(toPay, show, next?.atTime(time)?.atZone(AppTime.ZONE)?.toInstant())
    }

    /** Today's reminder of this bill was shown. */
    suspend fun reminded(id: Long) = lock.withLock { repo.get(id)?.let { repo.save(it.copy(remindedOn = today())) } }

    /** Ends the reminders for [month], or brings them back. The payment itself is added on its date, as always. */
    suspend fun setPaid(id: Long, month: YearMonth, paid: Boolean): DueBill? = lock.withLock {
        val bill = repo.get(id)?.let { it.copy(paidMonth = if (paid) maxOf(month, it.paidMonth ?: month) else month.minusMonths(1)) } ?: return@withLock null
        repo.save(bill)
        DueBill(bill, bill.dueIn(month))
    }

    private suspend fun toPay(bills: List<MonthlyBill>): List<DueBill> {
        val today = today()
        val taken = bills.mapNotNullTo(HashSet()) { it.foundExpenseId }
        return bills.mapNotNull { bill -> bill.toPay(today)?.let { DueBill(bill, it) } }.sortedBy { it.due }.filter {
            // A payment Ondi added itself says nothing about whether it was made. One the user recorded does.
            if (it.isAdded) it.bill.foundExpenseId == null else find(it.bill, it.month, taken)?.also(taken::add) == null
        }
    }

    /** The expense that was found is something else after all, so the bill is added for that month too. */
    suspend fun addAnyway(id: Long) = lock.withLock {
        val bill = repo.get(id)?.takeIf { it.foundExpenseId != null } ?: return@withLock
        val month = bill.nextMonth.minusMonths(1)
        repo.addAfterAll(bill, month, bill.payment(month))
    }

    /** The answer to whether this bill pays a credit card. */
    suspend fun setCardBill(id: Long, on: Boolean) = lock.withLock { repo.get(id)?.let { repo.save(it.copy(cardBill = on)) } }

    suspend fun delete(id: Long) = lock.withLock { repo.delete(id) }

    private suspend fun addDue() {
        val today = today()
        val keptFrom = Retention.oldestDay(today)
        val bills = repo.all().map { bill -> bill.inOrder(today).also { if (it != bill) repo.save(it) } }
        // One expense stands for one bill, so the same RM50 can't settle two phone lines.
        val taken = bills.mapNotNullTo(HashSet()) { it.foundExpenseId }
        val due = bills.flatMap { bill -> bill.monthsDue(today).map { bill to it } }.sortedBy { (bill, month) -> bill.dueIn(month) }
        for ((bill, month) in due) {
            if (bill.dueIn(month) < keptFrom) {
                repo.settle(bill, month, null, null)
                continue
            }
            val found = find(bill, month, taken)?.also(taken::add)
            repo.settle(bill, month, if (found == null) bill.payment(month) else null, found)
        }
    }

    private suspend fun find(bill: MonthlyBill, month: YearMonth, taken: Collection<Long>): Long? {
        val due = AppTime.noon(bill.dueIn(month))
        val recorded = if (bill.isCardBill) expenses.cardBillPayments(due, DuplicateDetector.WINDOW_MS) else expenses.duplicateCandidates(due, DuplicateDetector.WINDOW_MS)
        return BillMatch.find(bill, month, recorded.filter { it.expenseId !in taken })
    }
}
