package my.ondi.data.repo

import androidx.room.withTransaction
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import my.ondi.data.db.BudgetEntity
import my.ondi.data.db.CaptureStatus
import my.ondi.data.db.CardReloadEntity
import my.ondi.data.db.CardRuleCategoryEntity
import my.ondi.data.db.CardRuleEntity
import my.ondi.data.db.ExpenseEntity
import my.ondi.data.db.ExpenseTagEntity
import my.ondi.data.db.InstallmentPostingEntity
import my.ondi.data.db.NoSpendDayEntity
import my.ondi.data.db.OndiDatabase
import my.ondi.domain.AppTime
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.capture.DuplicateCandidate
import my.ondi.domain.capture.SamePurchase
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.Reload
import my.ondi.domain.habit.EarlierDays
import my.ondi.domain.habit.HabitLog
import my.ondi.domain.installment.DuePosting
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.Posting
import my.ondi.domain.installment.PostingKind
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.money.Sen
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.BudgetRepository
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.Captured
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.CategorySaveResult
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.repository.HabitRepository
import my.ondi.domain.repository.InstallmentRepository
import my.ondi.domain.repository.PendingCapture
import my.ondi.domain.repository.PlanWithPostings

/** Shared insert used by every path that creates an expense. Call inside a transaction. */
private suspend fun OndiDatabase.insertExpense(e: Expense, now: Long, key: String? = null): Long {
    require(e.amountSen > 0) { "amount must be positive" }
    val id = expenses().insert(
        ExpenseEntity(0, e.amountSen, e.categoryId, e.paymentMethod, e.occurredAt, e.merchant.trim(), e.note.trim(), e.source, e.receiptId, e.cardId, key, now, now, e.unrecordedSen),
    )
    writeTags(id, e.tags)
    return id
}

private suspend fun OndiDatabase.writeTags(id: Long, tags: List<String>) {
    expenses().clearTags(id)
    val clean = tags.map { it.trim().removePrefix("#").lowercase() }.filter { it.isNotEmpty() }.distinct()
    if (clean.isNotEmpty()) expenses().insertTags(clean.map { ExpenseTagEntity(id, it) })
}

@Singleton
class RoomExpenseRepository @Inject constructor(
    private val db: OndiDatabase,
    private val clock: Clock,
) : ExpenseRepository {
    private val dao = db.expenses()

    override fun observe(filter: ExpenseFilter): Flow<List<Expense>> {
        val q = filter.query.trim()
        val like = if (q.isEmpty()) "" else "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return dao.observe(filter.fromMillis, filter.toMillis, filter.categoryId, filter.paymentMethod, filter.cardId, like)
            .map { rows -> rows.map { it.toDomain() } }
    }

    override suspend fun get(id: Long) = dao.get(id)?.toDomain()

    override suspend fun save(expense: Expense): Long = db.withTransaction {
        val now = clock.millis()
        if (expense.id == 0L) {
            db.insertExpense(expense, now)
        } else {
            require(expense.amountSen > 0)
            with(expense) { dao.updateEditable(id, amountSen, categoryId, paymentMethod, occurredAt, merchant.trim(), note.trim(), source, receiptId, cardId, unrecordedSen, now) }
            db.writeTags(expense.id, expense.tags)
            expense.id
        }
    }

    /** The time of saving is unique enough to tie the parts together. A receipt that wasn't split needs no mark. */
    override suspend fun saveReceipt(parts: List<Expense>) = db.withTransaction {
        val now = clock.millis()
        parts.forEach { db.insertExpense(it.copy(receiptId = if (parts.size > 1) now else null), now) }
    }

    override suspend fun delete(id: Long) = dao.delete(id)

    override suspend fun duplicateCandidates(aroundMillis: Long, windowMillis: Long) =
        dao.candidates(aroundMillis - windowMillis, aroundMillis + windowMillis)
            .map { DuplicateCandidate(it.id, it.amountSen, it.occurredAt, it.merchant, it.categoryId, it.automatic) }

    override suspend fun cardBillPayments(aroundMillis: Long, windowMillis: Long) =
        dao.cardBillPayments(aroundMillis - windowMillis, aroundMillis + windowMillis)
            .map { DuplicateCandidate(it.id, it.amountSen, it.occurredAt, it.merchant, it.categoryId, it.automatic) }

    override suspend fun lastCategoryFor(merchant: String) = dao.lastCategoryFor(merchant.trim())

    override fun changes(): Flow<Unit> = dao.observeCount().map { }
}

@Singleton
class RoomCategoryRepository @Inject constructor(private val db: OndiDatabase) : CategoryRepository {
    private val dao = db.categories()

    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun ensureDefaults() = db.withTransaction {
        if (dao.count() == 0) dao.insertAll(DefaultCategories.all.map { it.toEntity() })
    }

    override suspend fun save(category: Category): CategorySaveResult = db.withTransaction {
        val e = category.toEntity()
        require(e.name.isNotEmpty())
        if (e.id == 0L) {
            val id = dao.insertOrIgnore(e.copy(sortOrder = dao.nextSortOrder()))
            if (id == -1L) CategorySaveResult.NameTaken else CategorySaveResult.Saved(id)
        } else {
            if (dao.updateLook(e.id, e.name, e.nameKey, e.icon, e.colorArgb) == 0) CategorySaveResult.NameTaken else CategorySaveResult.Saved(e.id)
        }
    }

    override suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    override suspend fun usageCount(id: Long) = dao.usageCount(id)

    override suspend fun delete(id: Long, moveTo: Long?) = db.withTransaction {
        if (moveTo != null && moveTo != id) {
            dao.moveExpenses(id, moveTo)
            dao.movePlans(id, moveTo)
            dao.moveBills(id, moveTo)
            dao.moveCardLines(id, moveTo)
        }
        dao.delete(id) // foreign keys refuse this if anything still points here
    }

    override suspend fun idFor(defaultName: String): Long {
        ensureDefaults()
        return dao.idByName(nameKey(defaultName)) ?: dao.idByName(nameKey(DefaultCategories.MISC)) ?: checkNotNull(dao.fallbackId())
    }
}

@Singleton
class RoomInstallmentRepository @Inject constructor(private val db: OndiDatabase, private val clock: Clock) : InstallmentRepository {
    private val dao = db.installments()

    override fun observe(): Flow<List<PlanWithPostings>> = dao.observe().map { rows -> rows.map { it.toDomain() } }
    override suspend fun all() = dao.all().map { it.toDomain() }
    override suspend fun get(id: Long) = dao.get(id)?.toDomain()

    override suspend fun insert(plan: InstallmentPlan, prior: List<Posting>): Long = db.withTransaction {
        val id = dao.insert(plan.toEntity().copy(id = 0))
        prior.forEach { dao.claimMonth(InstallmentPostingEntity(id, it.month.toString(), it.kind, it.amountSen, null)) }
        id
    }

    override suspend fun update(plan: InstallmentPlan) = dao.update(plan.toEntity())

    override suspend fun post(plan: InstallmentPlan, due: DuePosting, withExpense: Boolean): Boolean = db.withTransaction {
        // Claim the month first. If another run got there before us, nothing else happens.
        val month = due.month.toString()
        val claimed = dao.claimMonth(InstallmentPostingEntity(plan.id, month, PostingKind.POSTED, due.amountSen, null)) != -1L
        if (claimed && withExpense) {
            val expenseId = db.insertExpense(
                Expense(
                    amountSen = due.amountSen, categoryId = plan.categoryId, paymentMethod = plan.paymentMethod,
                    occurredAt = AppTime.noon(due.dueDate), merchant = plan.title,
                    // Numbers only, so it reads the same in every language.
                    note = "${due.number}/${plan.totalMonths}", source = ExpenseSource.INSTALLMENT,
                ),
                clock.millis(), due.idempotencyKey,
            )
            dao.linkExpense(plan.id, month, expenseId)
        }
        claimed
    }

    override suspend fun resume(plan: InstallmentPlan, skipped: List<YearMonth>) = db.withTransaction {
        skipped.forEach { dao.claimMonth(InstallmentPostingEntity(plan.id, it.toString(), PostingKind.SKIPPED, 0, null)) }
        dao.update(plan.toEntity())
    }

    override suspend fun payOff(plan: InstallmentPlan, amountSen: Sen, occurredAt: Long, note: String): Boolean = db.withTransaction {
        val open = dao.get(plan.id)?.toDomain()?.plan?.status?.name in setOf("ACTIVE", "PAUSED")
        if (open) {
            db.insertExpense(
                Expense(
                    amountSen = amountSen, categoryId = plan.categoryId, paymentMethod = plan.paymentMethod, occurredAt = occurredAt,
                    merchant = plan.title, note = note, source = ExpenseSource.INSTALLMENT,
                ),
                clock.millis(), DuePosting.payoffKey(plan.id),
            )
            dao.update(plan.toEntity())
        }
        open
    }

    override suspend fun delete(id: Long) = dao.delete(id)
}

@Singleton
class RoomBillRepository @Inject constructor(private val db: OndiDatabase, private val clock: Clock) : BillRepository {
    private val dao = db.bills()

    override fun observe(): Flow<List<MonthlyBill>> = dao.observe().map { rows -> rows.map { it.toDomain() } }
    override suspend fun all() = dao.all().map { it.toDomain() }
    override suspend fun get(id: Long) = dao.get(id)?.toDomain()

    override suspend fun save(bill: MonthlyBill): Long = db.withTransaction {
        if (bill.id == 0L) return@withTransaction dao.insert(bill.toEntity())
        val was = dao.get(bill.id)?.cardBill == true
        dao.update(bill.toEntity())
        if (was != bill.isCardBill) {
            val (from, to) = if (was) ExpenseSource.CARD_BILL to ExpenseSource.BILL else ExpenseSource.BILL to ExpenseSource.CARD_BILL
            db.expenses().changeSource("bill:${bill.id}:%", from, to)
        }
        bill.id
    }

    override suspend fun settle(bill: MonthlyBill, month: YearMonth, payment: Expense?, foundExpenseId: Long?): Boolean = db.withTransaction {
        // Move on first. If another run got there before us, nothing else happens.
        val mine = dao.moveOn(bill.id, "$month", "${month.plusMonths(1)}", foundExpenseId) == 1
        val key = bill.idempotencyKey(month)
        if (mine && payment != null && !db.expenses().hasKey(key)) db.insertExpense(payment, clock.millis(), key)
        mine
    }

    override suspend fun addAfterAll(bill: MonthlyBill, month: YearMonth, payment: Expense): Boolean = db.withTransaction {
        val mine = dao.forgetFound(bill.id) == 1
        val key = bill.idempotencyKey(month)
        if (mine && !db.expenses().hasKey(key)) db.insertExpense(payment, clock.millis(), key)
        mine
    }

    override suspend fun delete(id: Long) = dao.delete(id)
}

@Singleton
class RoomCaptureRepository @Inject constructor(private val db: OndiDatabase, private val clock: Clock) : CaptureRepository {
    private val dao = db.captures()

    override fun observePending() = dao.observePending().map { rows -> rows.map { it.toDomain() } }

    override suspend fun add(capture: PendingCapture): Captured = db.withTransaction {
        val near = dao.near(capture.amountSen, capture.postedAt - SamePurchase.WINDOW_MS, capture.postedAt + SamePurchase.WINDOW_MS)
        val partner = SamePurchase.partnerOf(capture, near.map { it.toDomain() })?.id
        val settled = near.any { it.id == partner && it.status != CaptureStatus.PENDING }
        val id = if (near.any { SamePurchase.isRepeat(it.toDomain(), capture) }) -1 else dao.insertOrIgnore(capture.toEntity(if (settled) CaptureStatus.DISMISSED else CaptureStatus.PENDING))
        when {
            id == -1L || settled -> Captured.Skipped
            partner != null -> Captured.SameAs(partner)
            else -> Captured.New(id)
        }
    }

    override suspend fun confirm(ids: List<Long>, expense: Expense): Long? = db.withTransaction {
        if (dao.move(ids, CaptureStatus.PENDING, CaptureStatus.CONFIRMED) == 0) null else db.insertExpense(expense, clock.millis(), "cap:${ids.first()}")
    }

    override suspend fun dismiss(ids: List<Long>) { dao.move(ids, CaptureStatus.PENDING, CaptureStatus.DISMISSED) }
    override suspend fun undoDismiss(ids: List<Long>) { dao.move(ids, CaptureStatus.DISMISSED, CaptureStatus.PENDING) }
}

@Singleton
class RoomBudgetRepository @Inject constructor(private val db: OndiDatabase) : BudgetRepository {
    override fun observe(month: YearMonth) = db.budgets().observe(month.toString())
    override suspend fun set(month: YearMonth, amountSen: Sen?) = db.budgets().set(BudgetEntity(month.toString(), amountSen))
}

@Singleton
class RoomCardRepository @Inject constructor(private val db: OndiDatabase) : CardRepository {
    private val dao = db.cards()

    override fun observeAll() = dao.observeAll().map { rows -> rows.map { it.toDomain() } }
    override suspend fun get(id: Long) = dao.get(id)?.toDomain()

    /** The lines are replaced as a whole. Nothing else points at them. */
    override suspend fun save(card: CreditCard): Long = db.withTransaction {
        val e = card.toEntity()
        require(e.name.isNotEmpty())
        val id = if (e.id == 0L) dao.insert(e) else e.id.also { dao.update(e) }
        dao.clearRules(id)
        card.rules.forEachIndexed { i, r ->
            val shops = r.shops.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
            val ruleId = dao.insertRule(CardRuleEntity(0, id, i, r.name.trim(), r.weekdayBps, r.weekendBps, r.capSen, shops, r.takesReloads))
            dao.insertRuleCategories(r.categoryIds.map { CardRuleCategoryEntity(ruleId, it) })
        }
        id
    }

    override suspend fun delete(id: Long) = dao.delete(id)
    override fun observeReloads() = dao.observeReloads().map { rows -> rows.map { it.toDomain() } }
    override suspend fun addReload(reload: Reload) = dao.addReload(CardReloadEntity(0, reload.cardId, "${reload.day}", reload.amountSen))
    override suspend fun deleteReload(id: Long) = dao.deleteReload(id)
}

@Singleton
class RoomHabitRepository @Inject constructor(private val db: OndiDatabase) : HabitRepository {
    override fun observe() = combine(db.habits().observeSpendingTimes(), db.habits().observeNoSpendDays(), db.upkeep().observe()) { times, days, u ->
        HabitLog(
            times.mapTo(HashSet(), AppTime::dateOf), days.mapTo(HashSet(), LocalDate::parse),
            EarlierDays(u?.keptFrom?.let(LocalDate::parse), u?.fullTrays ?: 0, u?.runStart?.let(LocalDate::parse)),
        )
    }.flowOn(Dispatchers.Default)

    override suspend fun setNoSpend(day: LocalDate, on: Boolean) =
        if (on) db.habits().addNoSpendDay(NoSpendDayEntity("$day")) else db.habits().removeNoSpendDay("$day")
}
