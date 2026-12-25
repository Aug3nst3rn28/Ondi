package my.ondi.domain.installment

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Allocation
import my.ondi.domain.money.Sen

enum class PlanStatus { ACTIVE, PAUSED, COMPLETED, PAID_OFF }

/** What a (plan, month) slot was used for. Every value blocks the month from posting again. */
enum class PostingKind(val countsAsPaid: Boolean) {
    /** An expense was created for this month. */
    POSTED(true),
    /** Paid before the plan was added to the app; counts as paid but creates no expense. */
    PRIOR(true),
    /** Fell due while the plan was paused; the schedule moves one month later. */
    SKIPPED(false),
}

enum class FeeMode {
    NONE,
    /** Flat % per year on the original principal, how Malaysian hire purchase and most BNPL quote it. */
    FLAT_RATE_YEARLY,
    /** One fee for the whole plan. */
    FIXED_TOTAL,
}

/** Why a plan can't be saved the way it was entered. */
sealed interface PlanProblem {
    /** A new plan with nothing left to pay. */
    data object AlreadyFullyPaid : PlanProblem
    data object StartDateFixed : PlanProblem
    data class ShorterThanPaid(val paid: Int) : PlanProblem
    data object TotalBelowPaid : PlanProblem
    data object BalanceLeft : PlanProblem
}

data class InstallmentPlan(
    val id: Long = 0,
    val title: String,
    /** Everything that will be paid over the plan: principal plus fees. */
    val totalPayableSen: Sen,
    val principalSen: Sen,
    val feeMode: FeeMode = FeeMode.NONE,
    /** Basis points for FLAT_RATE_YEARLY (350 = 3.5%), sen for FIXED_TOTAL. */
    val feeValue: Long = 0,
    val startDate: LocalDate,
    /** 1..31. Days past the end of a month clamp to its last day. */
    val billingDay: Int,
    val totalMonths: Int,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val status: PlanStatus = PlanStatus.ACTIVE,
    val pausedOn: LocalDate? = null,
    val note: String = "",
) {
    init {
        require(billingDay in 1..31) { "billingDay must be 1..31" }
        require(totalMonths in 1..600) { "totalMonths must be 1..600" }
        require(totalPayableSen >= totalMonths) { "every payment must be at least 1 sen" }
    }
}

data class Posting(val month: YearMonth, val kind: PostingKind, val amountSen: Sen)

data class DuePosting(
    val planId: Long,
    val month: YearMonth,
    val dueDate: LocalDate,
    /** 1-based, "payment 3 of 12". */
    val number: Int,
    val amountSen: Sen,
) {
    /** Unique per plan and month. Also stored on the expense, so a duplicate is impossible at the DB level. */
    val idempotencyKey: String get() = keyFor(planId, month)

    companion object {
        fun keyFor(planId: Long, month: YearMonth) = "inst:$planId:$month"
        fun payoffKey(planId: Long) = "inst:$planId:payoff"
    }
}

data class PlanProgress(
    val paidCount: Int,
    val totalMonths: Int,
    val paidSen: Sen,
    val remainingSen: Sen,
    val nextDueDate: LocalDate?,
    val nextAmountSen: Sen,
) {
    val fraction: Float get() = if (totalMonths == 0) 0f else paidCount.toFloat() / totalMonths
}

/**
 * Pure and deterministic: the same plan, postings and date always give the same answer,
 * no matter how many times, how late or from where (worker or app-open) it is called.
 */
object InstallmentEngine {

    fun totalPayable(principalSen: Sen, feeMode: FeeMode, feeValue: Long, months: Int): Sen = principalSen + when (feeMode) {
        FeeMode.NONE -> 0
        FeeMode.FIXED_TOTAL -> feeValue
        FeeMode.FLAT_RATE_YEARLY -> Allocation.scale(principalSen, feeValue * months, 10_000L * 12)
    }

    fun dueDate(month: YearMonth, billingDay: Int): LocalDate = month.atDay(minOf(billingDay, month.lengthOfMonth()))

    /** First billing month: the start month, unless its billing day is already before the start date. */
    fun firstMonth(startDate: LocalDate, billingDay: Int): YearMonth {
        val m = YearMonth.from(startDate)
        return if (dueDate(m, billingDay) < startDate) m.plusMonths(1) else m
    }

    /**
     * Payments still to post up to and including [today], oldest first.
     * Paused and finished plans return nothing.
     */
    fun duePostings(plan: InstallmentPlan, postings: List<Posting>, today: LocalDate): List<DuePosting> {
        if (plan.status != PlanStatus.ACTIVE) return emptyList()
        return upcoming(plan, postings).takeWhile { it.dueDate <= today }.toList()
    }

    /** Every remaining payment in order, including future ones. */
    fun upcoming(plan: InstallmentPlan, postings: List<Posting>): Sequence<DuePosting> = sequence {
        val paid = postings.filter { it.kind.countsAsPaid }
        var count = paid.size
        var remaining = plan.totalPayableSen - paid.sumOf { it.amountSen }
        var month = nextMonth(plan, postings)
        while (count < plan.totalMonths && remaining > 0) {
            val amount = nextAmount(remaining, plan.totalMonths - count)
            count++
            remaining -= amount
            yield(DuePosting(plan.id, month, dueDate(month, plan.billingDay), count, amount))
            month = month.plusMonths(1)
        }
    }

    /**
     * Months are always used in order with no gaps, so continue after the latest one. Recomputing from the
     * start date instead would back-post an extra month if the user later moves the billing day.
     */
    private fun nextMonth(plan: InstallmentPlan, postings: List<Posting>): YearMonth =
        postings.maxOfOrNull { it.month }?.plusMonths(1) ?: firstMonth(plan.startDate, plan.billingDay)

    /** Equal payments; the last one absorbs the leftover sen (RM100 / 3 = 33.33, 33.33, 33.34). */
    fun nextAmount(remainingSen: Sen, remainingCount: Int): Sen =
        if (remainingCount <= 1) remainingSen else remainingSen / remainingCount

    fun progress(plan: InstallmentPlan, postings: List<Posting>): PlanProgress {
        val paid = postings.filter { it.kind.countsAsPaid }
        val paidSen = paid.sumOf { it.amountSen }
        val open = plan.status == PlanStatus.ACTIVE || plan.status == PlanStatus.PAUSED
        val next = if (open) upcoming(plan, postings).firstOrNull() else null
        return PlanProgress(
            paidCount = paid.size,
            totalMonths = plan.totalMonths,
            paidSen = paidSen,
            remainingSen = if (open) (plan.totalPayableSen - paidSen).coerceAtLeast(0) else 0,
            nextDueDate = if (plan.status == PlanStatus.ACTIVE) next?.dueDate else null,
            nextAmountSen = next?.amountSen ?: 0,
        )
    }

    /**
     * Months to mark SKIPPED when resuming: those that fell due from the pause date up to the
     * day before [resumeOn]. One due on the resume day itself still posts.
     */
    fun monthsSkippedByPause(plan: InstallmentPlan, postings: List<Posting>, resumeOn: LocalDate): List<YearMonth> {
        val pausedOn = plan.pausedOn ?: return emptyList()
        return generateSequence(nextMonth(plan, postings)) { it.plusMonths(1) }
            .takeWhile { dueDate(it, plan.billingDay) < resumeOn }
            .filter { dueDate(it, plan.billingDay) >= pausedOn }
            .toList()
    }

    /** Postings for payments made before the plan was added to the app. */
    fun priorPostings(plan: InstallmentPlan, alreadyPaid: Int): List<Posting> =
        upcoming(plan, emptyList()).take(alreadyPaid).map { Posting(it.month, PostingKind.PRIOR, it.amountSen) }.toList()

    /** Null when the edit is fine, otherwise a message for the user. */
    fun validateEdit(old: InstallmentPlan, new: InstallmentPlan, postings: List<Posting>): PlanProblem? {
        val paid = postings.filter { it.kind.countsAsPaid }
        return when {
            postings.isNotEmpty() && old.startDate != new.startDate -> PlanProblem.StartDateFixed
            new.totalMonths < paid.size -> PlanProblem.ShorterThanPaid(paid.size)
            new.totalPayableSen < paid.sumOf { it.amountSen } -> PlanProblem.TotalBelowPaid
            new.totalMonths == paid.size && new.totalPayableSen > paid.sumOf { it.amountSen } -> PlanProblem.BalanceLeft
            else -> null
        }
    }
}
