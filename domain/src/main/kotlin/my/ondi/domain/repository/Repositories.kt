package my.ondi.domain.repository

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.capture.DuplicateCandidate
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.Reload
import my.ondi.domain.habit.HabitLog
import my.ondi.domain.installment.DuePosting
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.Posting
import my.ondi.domain.model.Category
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen

interface ExpenseRepository {
    fun observe(filter: ExpenseFilter): Flow<List<Expense>>
    suspend fun get(id: Long): Expense?
    /** Inserts when id is 0, otherwise updates the user-editable fields only. */
    suspend fun save(expense: Expense): Long
    /** Saves what one receipt was split into, marked so the parts are still recognised as one purchase. */
    suspend fun saveReceipt(parts: List<Expense>)
    suspend fun delete(id: Long)
    /** Receipts split over several categories come back as one candidate with the combined amount. Credit card bills are left out. */
    suspend fun duplicateCandidates(aroundMillis: Long, windowMillis: Long): List<DuplicateCandidate>
    /** The payments of credit card bills. The ones a monthly bill added are marked as automatic. */
    suspend fun cardBillPayments(aroundMillis: Long, windowMillis: Long): List<DuplicateCandidate>
    suspend fun lastCategoryFor(merchant: String): Long?
    /** Emits whenever any expense changes. */
    fun changes(): Flow<Unit>
}

sealed interface CategorySaveResult {
    data class Saved(val id: Long) : CategorySaveResult
    data object NameTaken : CategorySaveResult
}

interface CategoryRepository {
    fun observeAll(): Flow<List<Category>>
    suspend fun ensureDefaults()
    suspend fun save(category: Category): CategorySaveResult
    suspend fun setArchived(id: Long, archived: Boolean)
    suspend fun usageCount(id: Long): Int
    /** Moves everything to [moveTo] first when the category is in use. */
    suspend fun delete(id: Long, moveTo: Long?)
    /** Default categories can be renamed, so this falls back to any active category. */
    suspend fun idFor(defaultName: String): Long
}

data class PlanWithPostings(val plan: InstallmentPlan, val postings: List<Posting>)

/** Each call is one database transaction. Callers go through InstallmentManager, which serialises them. */
interface InstallmentRepository {
    fun observe(): Flow<List<PlanWithPostings>>
    suspend fun all(): List<PlanWithPostings>
    suspend fun get(id: Long): PlanWithPostings?
    suspend fun insert(plan: InstallmentPlan, prior: List<Posting>): Long
    suspend fun update(plan: InstallmentPlan)
    /**
     * Creates the posting and its expense together. False when that month was already posted.
     * @param withExpense false for payments too old to keep: the month still counts as paid, but no expense is created.
     */
    suspend fun post(plan: InstallmentPlan, due: DuePosting, withExpense: Boolean): Boolean
    suspend fun resume(plan: InstallmentPlan, skipped: List<YearMonth>)
    /** False when the plan was already settled. */
    suspend fun payOff(plan: InstallmentPlan, amountSen: Sen, occurredAt: Long, note: String): Boolean
    /** Removes the plan; expenses it already created stay. */
    suspend fun delete(id: Long)
}

/** Each call is one database transaction. Callers go through BillManager, which serialises them. */
interface BillRepository {
    fun observe(): Flow<List<MonthlyBill>>
    suspend fun all(): List<MonthlyBill>
    suspend fun get(id: Long): MonthlyBill?
    /** Adds the bill when its id is 0. When it becomes a card bill, or stops being one, so do the payments it has added already. */
    suspend fun save(bill: MonthlyBill): Long
    /**
     * Settles [month] for good: moves the bill on to the month after, and adds [payment] if there is one and it isn't there yet.
     * False, with nothing added, when that month isn't the bill's next one.
     * @param foundExpenseId what the user had recorded for that month themselves.
     */
    suspend fun settle(bill: MonthlyBill, month: YearMonth, payment: Expense?, foundExpenseId: Long?): Boolean
    /** Adds [payment] for [month], which was settled with an expense of the user's own. False when that was undone already. */
    suspend fun addAfterAll(bill: MonthlyBill, month: YearMonth, payment: Expense): Boolean
    /** Expenses it already added stay. */
    suspend fun delete(id: Long)
}

data class PendingCapture(
    val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val amountSen: Sen,
    val merchant: String?,
    val reference: String?,
    val paymentMethod: PaymentMethod,
    /** The user's own card, when the alert names it. It may have been deleted since. */
    val cardId: Long? = null,
    val postedAt: Long,
    val fingerprint: String,
)

/** What became of an alert. */
sealed interface Captured {
    /** A payment that now waits for review, and is worth telling the user about. */
    data class New(val id: Long) : Captured
    /** Another alert about the payment that already waits as [id]. */
    data class SameAs(val id: Long) : Captured
    /** Not a payment, or one that was seen or settled before. */
    data object Skipped : Captured
}

interface CaptureRepository {
    fun observePending(): Flow<List<PendingCapture>>
    /** An alert about a payment that was just confirmed or dismissed is settled with it. See SamePurchase. */
    suspend fun add(capture: PendingCapture): Captured
    /** [ids] are all the alerts about one payment. Null when it was already handled. */
    suspend fun confirm(ids: List<Long>, expense: Expense): Long?
    suspend fun dismiss(ids: List<Long>)
    suspend fun undoDismiss(ids: List<Long>)
}

interface BudgetRepository {
    /** The budget set for [month], or carried over from the latest earlier month. */
    fun observe(month: YearMonth): Flow<Sen?>
    suspend fun set(month: YearMonth, amountSen: Sen?)
}

interface CardRepository {
    fun observeAll(): Flow<List<CreditCard>>
    suspend fun get(id: Long): CreditCard?
    /** Adds the card when its id is 0. */
    suspend fun save(card: CreditCard): Long
    /** Expenses paid with it stay, as paid by credit card. */
    suspend fun delete(id: Long)
    fun observeReloads(): Flow<List<Reload>>
    suspend fun addReload(reload: Reload)
    suspend fun deleteReload(id: Long)
}

interface HabitRepository {
    fun observe(): Flow<HabitLog>
    /** Marks a day as having no spending, or takes the mark away again. */
    suspend fun setNoSpend(day: LocalDate, on: Boolean)
}
