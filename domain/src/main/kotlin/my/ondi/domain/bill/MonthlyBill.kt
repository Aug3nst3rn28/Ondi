package my.ondi.domain.bill

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import kotlin.math.abs
import my.ondi.domain.AppTime
import my.ondi.domain.capture.DuplicateCandidate
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.card.CardBill
import my.ondi.domain.installment.InstallmentEngine
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen

/**
 * Something that costs the same every month for as long as it lasts, such as rent or Wi-Fi. What ends after a set number of
 * months is an InstallmentPlan.
 */
data class MonthlyBill(
    val id: Long = 0,
    val name: String,
    val amountSen: Sen,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    /** The user's own card it is paid with, when that is one the app tracks. */
    val cardId: Long? = null,
    /** 1..31. Days past the end of a month fall on its last day. */
    val day: Int,
    /** The first month that isn't settled yet. Everything before it was added, found or left out, and never comes back. */
    val nextMonth: YearMonth,
    val paused: Boolean = false,
    /** What the user had recorded for the month before [nextMonth] themselves, which is why the bill wasn't added for it. */
    val foundExpenseId: Long? = null,
    /** How many days ahead to remind the user to pay. They are reminded once more on the payment date itself. 0 is on that day only, null never. */
    val remindDays: Int? = null,
    /** The last day a reminder was shown. Each is shown once. */
    val remindedOn: LocalDate? = null,
    /**
     * The last month with nothing left to pay, because the user said so or because it was over before the bill was set up.
     * Only the reminders look at it. The bill is added on its payment date either way.
     */
    val paidMonth: YearMonth? = null,
    /** Whether it pays a credit card's bill, which is recorded without counting as spending. Null while the user hasn't said. */
    val cardBill: Boolean? = null,
) {
    init {
        require(day in 1..31) { "day must be 1..31" }
        require(amountSen > 0) { "amount must be positive" }
        require(remindDays == null || remindDays in 0..MAX_REMIND_DAYS) { "remindDays must be 0..$MAX_REMIND_DAYS" }
    }

    val isCardBill: Boolean get() = cardBill == true

    val nextDue: LocalDate get() = dueIn(nextMonth)

    fun dueIn(month: YearMonth): LocalDate = dateIn(month, day)

    /** The months to settle by [today], oldest first. */
    fun monthsDue(today: LocalDate): List<YearMonth> =
        if (paused) emptyList() else generateSequence(nextMonth) { it.plusMonths(1) }.takeWhile { dueIn(it) <= today }.toList()

    /** Leaves out every payment dated before [today]. One due today still counts. */
    fun startingFrom(today: LocalDate): MonthlyBill {
        val month = generateSequence(nextMonth) { it.plusMonths(1) }.first { dueIn(it) >= today }
        return if (month == nextMonth) this else copy(nextMonth = month, foundExpenseId = null)
    }

    /** The payment date to keep in sight on [today]: from its first reminder until a few days after it has gone by. */
    fun toPay(today: LocalDate): LocalDate? = unpaid(today).firstOrNull { today >= remindersFor(it).first() }

    /**
     * The first day from [day] on with a reminder that wasn't shown yet. One that was missed, because the phone was off for
     * example, comes late instead of never.
     */
    fun nextReminder(day: LocalDate): LocalDate? =
        unpaid(day).flatMap(::remindersFor).filter { remindedOn == null || it > remindedOn }.minOrNull()?.let { maxOf(it, day) }

    private fun unpaid(day: LocalDate): List<LocalDate> {
        if (paused || remindDays == null) return emptyList()
        // Reminders come at most a week ahead, so nobody needs to look further than the month after next.
        val months = (-1L..2L).map { YearMonth.from(day).plusMonths(it) }.filter { !isPaid(it) }
        return months.map(::dueIn).filter { it >= if (paidMonth == null) day else day.minusDays(LATE_DAYS) }
    }

    private fun remindersFor(due: LocalDate): List<LocalDate> = listOf(due.minusDays((remindDays ?: 0).toLong()), due).distinct()

    fun isPaid(month: YearMonth): Boolean = paidMonth != null && month <= paidMonth

    /** Leaves out reminders of everything that was due before [today]. */
    fun paidBefore(today: LocalDate): MonthlyBill {
        val month = YearMonth.from(today).let { if (dueIn(it) < today) it else it.minusMonths(1) }
        return if (isPaid(month)) this else copy(paidMonth = month)
    }

    /** Puts right what can't be true [today]: a phone whose clock was ahead for a while leaves that behind. */
    fun inOrder(today: LocalDate): MonthlyBill {
        val thisMonth = YearMonth.from(today)
        val next = thisMonth.plusMonths(1)
        // Left alone, the bill would wait for that date to come.
        val bill = if (nextMonth <= next) this else copy(nextMonth = thisMonth, foundExpenseId = null).startingFrom(today)
        val right = bill.copy(remindedOn = remindedOn?.takeIf { it <= today }, paidMonth = paidMonth?.takeIf { it <= next })
        // Bills from before Ondi had reminders don't have one either.
        return if (right.paidMonth == null) right.paidBefore(today) else right
    }

    fun payment(month: YearMonth) = Expense(
        amountSen = amountSen, categoryId = categoryId, paymentMethod = paymentMethod, occurredAt = AppTime.noon(dueIn(month)),
        merchant = name, source = if (isCardBill) ExpenseSource.CARD_BILL else ExpenseSource.BILL, cardId = cardId.takeIf { !isCardBill },
    )

    /** Unique per bill and month. Stored on the expense, so a duplicate is impossible at the DB level. */
    fun idempotencyKey(month: YearMonth) = "bill:$id:$month"

    companion object {
        const val MAX_REMIND_DAYS = 7
        /** How long a payment that was due stays in sight. */
        private const val LATE_DAYS = 3L
        /** When reminders are shown, until the user picks another time. */
        val REMIND_AT: LocalTime = LocalTime.of(9, 0)
        fun dateIn(month: YearMonth, day: Int): LocalDate = InstallmentEngine.dueDate(month, day)
    }
}

/** A payment the user is, or will soon be, waiting to make. */
data class DueBill(val bill: MonthlyBill, val due: LocalDate) {
    val month: YearMonth get() = YearMonth.from(due)
    /** Ondi has settled that month already, so its payment is among the expenses. */
    val isAdded: Boolean get() = month < bill.nextMonth
}

/** @property show whose reminder to show now. @property next when to look again. */
data class Reminders(val toPay: List<DueBill>, val show: List<DueBill>, val next: Instant?)

/** Finds a payment the user recorded themselves, typed in or from an alert, so the bill isn't counted on top of it. */
object BillMatch {
    /**
     * @param recorded what is there within [DuplicateDetector.WINDOW_MS] of the payment date: payments of card bills when [bill] is one,
     * and otherwise everything else.
     */
    fun find(bill: MonthlyBill, month: YearMonth, recorded: List<DuplicateCandidate>): Long? {
        val due = AppTime.noon(bill.dueIn(month))
        // What a card bill comes to is different every month, so the name of the card will do.
        if (bill.isCardBill) return recorded
            .filter { !it.automatic && abs(it.occurredAt - due) <= DuplicateDetector.WINDOW_MS }
            .filter { it.amountSen == bill.amountSen || CardBill.isSameCard(bill.name, it.merchant) }
            .minWithOrNull(compareByDescending<DuplicateCandidate> { it.amountSen == bill.amountSen }.thenBy { abs(it.occurredAt - due) })
            ?.expenseId
        return recorded
            .filter { !it.automatic && it.amountSen == bill.amountSen && abs(it.occurredAt - due) <= DuplicateDetector.WINDOW_MS }
            .map { it to DuplicateDetector.similarity(bill.name, it.merchant) }
            // The same amount alone proves nothing: RM50 is a phone bill, and it is petrol.
            .filter { (e, alike) -> alike >= DuplicateDetector.ALIKE || e.categoryId == bill.categoryId }
            .minWithOrNull(compareByDescending<Pair<DuplicateCandidate, Double>> { it.second }.thenBy { abs(it.first.occurredAt - due) })
            ?.first?.expenseId
    }
}
