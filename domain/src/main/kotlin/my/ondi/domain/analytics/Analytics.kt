package my.ondi.domain.analytics

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.installment.InstallmentEngine
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.PlanStatus
import my.ondi.domain.installment.Posting
import my.ondi.domain.installment.PostingKind
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen

data class Share<K>(val key: K, val amountSen: Sen, val fraction: Float)

data class MonthPoint(val month: YearMonth, val amountSen: Sen)

data class MonthSummary(
    val month: YearMonth,
    val spentSen: Sen,
    val budgetSen: Sen?,
    val byCategory: List<Share<Long>>,
    val byPayment: List<Share<PaymentMethod>>,
    /** Monthly bills and installments this month, both what was added and what is still to come. */
    val committedSen: Sen,
    /** The part of [committedSen] that is still to come. */
    val stillDueSen: Sen,
    /** Against the budget when there is one, otherwise against this month's spending. */
    val commitmentRatio: Float?,
    /** The months still kept in full, oldest first, whichever of them [month] is. */
    val trend: List<MonthPoint>,
    /** +0.12 = 12% more than the month before. Compares the same number of days while the month is running. Null when that month isn't kept in full. */
    val changeVsPrevious: Float?,
    /** What can be spent on each remaining day, today included, with [stillDueSen] set aside. Null without a budget or for other months. */
    val perDayLeftSen: Sen?,
) {
    val budgetFraction: Float? get() = budgetSen?.takeIf { it > 0 }?.let { spentSen.toFloat() / it }
}

object Analytics {
    /** @param month one of [Retention.fullMonths]. @param expenses must cover all of those. */
    fun monthSummary(
        month: YearMonth,
        today: LocalDate,
        expenses: List<Expense>,
        budgetSen: Sen?,
        plans: List<Pair<InstallmentPlan, List<Posting>>>,
        bills: List<MonthlyBill> = emptyList(),
    ): MonthSummary {
        val kept = Retention.fullMonths(today)
        val dated = expenses.filter { it.spentSen > 0 }.map { AppTime.dateOf(it.occurredAt) to it.copy(amountSen = it.spentSen) }
        val byMonth = dated.groupBy({ YearMonth.from(it.first) }, { it.second })
        val current = byMonth[month].orEmpty()
        val spent = current.sumOf { it.amountSen }
        val stillDue = plans.sumOf { (plan, postings) -> stillDueIn(month, plan, postings) } + bills.filter { !it.paused && !it.isCardBill && it.nextMonth == month }.sumOf { it.amountSen }
        val found = bills.filter { !it.isCardBill }.mapNotNull { it.foundExpenseId }
        val committed = stillDue + plans.sumOf { (_, postings) -> postedIn(month, postings) } +
            current.filter { it.source == ExpenseSource.BILL || it.id in found }.sumOf { it.amountSen }
        val denominator = budgetSen?.takeIf { it > 0 } ?: spent

        val prev = month.minusMonths(1)
        val running = YearMonth.from(today) == month
        fun upToToday(m: YearMonth) = dated
            .filter { YearMonth.from(it.first) == m && (!running || it.first.dayOfMonth <= today.dayOfMonth) }
            .sumOf { it.second.amountSen }
        val prevSpent = if (prev in kept) upToToday(prev) else 0

        return MonthSummary(
            month = month,
            spentSen = spent,
            budgetSen = budgetSen,
            byCategory = shares(current, spent) { it.categoryId },
            byPayment = shares(current, spent) { it.paymentMethod },
            committedSen = committed,
            stillDueSen = stillDue,
            commitmentRatio = if (denominator > 0) committed.toFloat() / denominator else null,
            trend = kept.map { m -> MonthPoint(m, byMonth[m].orEmpty().sumOf { it.amountSen }) },
            changeVsPrevious = if (prevSpent > 0) (upToToday(month) - prevSpent).toFloat() / prevSpent else null,
            perDayLeftSen = budgetSen?.takeIf { running }?.let {
                (it - spent - stillDue).coerceAtLeast(0) / (month.lengthOfMonth() - today.dayOfMonth + 1)
            },
        )
    }

    private fun postedIn(month: YearMonth, postings: List<Posting>): Sen =
        postings.filter { it.month == month && it.kind == PostingKind.POSTED }.sumOf { it.amountSen }

    private fun stillDueIn(month: YearMonth, plan: InstallmentPlan, postings: List<Posting>): Sen =
        if (plan.status != PlanStatus.ACTIVE) 0
        else InstallmentEngine.upcoming(plan, postings).takeWhile { it.month <= month }.filter { it.month == month }.sumOf { it.amountSen }

    private fun <K> shares(list: List<Expense>, total: Sen, key: (Expense) -> K): List<Share<K>> =
        list.groupBy(key).map { (k, v) ->
            val sum = v.sumOf { it.amountSen }
            Share(k, sum, if (total > 0) sum.toFloat() / total else 0f)
        }.sortedByDescending { it.amountSen }
}
