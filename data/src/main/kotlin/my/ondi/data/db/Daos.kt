package my.ondi.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY archived, sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun count(): Int

    @Insert
    suspend fun insertAll(items: List<CategoryEntity>)

    /** -1 when the name is taken. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(item: CategoryEntity): Long

    @Query("SELECT COALESCE(MAX(sortOrder), 0) + 1 FROM categories")
    suspend fun nextSortOrder(): Int

    /** 0 rows when the name is taken. */
    @Query("UPDATE OR IGNORE categories SET name = :name, nameKey = :nameKey, icon = :icon, colorArgb = :color WHERE id = :id")
    suspend fun updateLook(id: Long, name: String, nameKey: String, icon: String, color: Int): Int

    @Query("UPDATE categories SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("SELECT id FROM categories WHERE nameKey = :nameKey AND archived = 0")
    suspend fun idByName(nameKey: String): Long?

    @Query("SELECT id FROM categories ORDER BY archived, sortOrder DESC LIMIT 1")
    suspend fun fallbackId(): Long?

    @Query(
        "SELECT (SELECT COUNT(*) FROM expenses WHERE categoryId = :id) + (SELECT COUNT(*) FROM installment_plans WHERE categoryId = :id) + " +
            "(SELECT COUNT(*) FROM monthly_bills WHERE categoryId = :id)",
    )
    suspend fun usageCount(id: Long): Int

    @Query("UPDATE expenses SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveExpenses(from: Long, to: Long)

    @Query("UPDATE installment_plans SET categoryId = :to WHERE categoryId = :from")
    suspend fun movePlans(from: Long, to: Long)

    @Query("UPDATE monthly_bills SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveBills(from: Long, to: Long)

    /** A credit card's line follows its category into [to], unless that card already counts [to] on one of its lines. */
    @Query(
        "UPDATE card_rule_categories SET categoryId = :to WHERE categoryId = :from AND NOT EXISTS (" +
            "SELECT 1 FROM card_rule_categories x JOIN card_rules r ON r.id = x.ruleId WHERE x.categoryId = :to " +
            "AND r.cardId = (SELECT o.cardId FROM card_rules o WHERE o.id = card_rule_categories.ruleId))",
    )
    suspend fun moveCardLines(from: Long, to: Long)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: Long)
}

data class CandidateRow(val id: Long, val amountSen: Long, val occurredAt: Long, val merchant: String, val categoryId: Long?, val automatic: Boolean)

@Dao
interface ExpenseDao {
    /** @param like already escaped, wrapped in %, or empty for no text filter. */
    @Transaction
    @Query(
        """
        SELECT * FROM expenses e
        WHERE (:from IS NULL OR e.occurredAt >= :from)
          AND (:to IS NULL OR e.occurredAt < :to)
          AND (:categoryId IS NULL OR (e.categoryId = :categoryId AND (e.source != 'CARD_BILL' OR e.unrecordedSen > 0)))
          AND (:method IS NULL OR e.paymentMethod = :method)
          AND (:cardId IS NULL OR e.cardId = :cardId)
          AND (:like = '' OR e.merchant LIKE :like ESCAPE '\' OR e.note LIKE :like ESCAPE '\'
               OR EXISTS (SELECT 1 FROM expense_tags t WHERE t.expenseId = e.id AND t.tag LIKE :like ESCAPE '\'))
        ORDER BY e.occurredAt DESC, e.id DESC
        """,
    )
    fun observe(from: Long?, to: Long?, categoryId: Long?, method: PaymentMethod?, cardId: Long?, like: String): Flow<List<ExpenseWithTags>>

    @Transaction
    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun get(id: Long): ExpenseWithTags?

    /** Room re-runs this on every write to the table, which is the point. */
    @Query("SELECT COUNT(*) FROM expenses")
    fun observeCount(): Flow<Int>

    @Insert
    suspend fun insert(e: ExpenseEntity): Long

    @Query("SELECT EXISTS(SELECT 1 FROM expenses WHERE idempotencyKey = :key)")
    suspend fun hasKey(key: String): Boolean

    /** Leaves idempotencyKey and createdAt alone. */
    @Query(
        "UPDATE expenses SET amountSen = :amountSen, categoryId = :categoryId, paymentMethod = :method, occurredAt = :occurredAt, " +
            "merchant = :merchant, note = :note, source = :source, receiptId = :receiptId, cardId = :cardId, unrecordedSen = :unrecordedSen, updatedAt = :now WHERE id = :id",
    )
    suspend fun updateEditable(
        id: Long, amountSen: Long, categoryId: Long, method: PaymentMethod, occurredAt: Long,
        merchant: String, note: String, source: ExpenseSource, receiptId: Long?, cardId: Long?, unrecordedSen: Long?, now: Long,
    )

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun delete(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<ExpenseTagEntity>)

    @Query("DELETE FROM expense_tags WHERE expenseId = :expenseId")
    suspend fun clearTags(expenseId: Long)

    @Query(
        "SELECT MIN(id) AS id, SUM(amountSen) AS amountSen, MIN(occurredAt) AS occurredAt, MAX(merchant) AS merchant, " +
            "CASE WHEN COUNT(*) = 1 THEN MIN(categoryId) END AS categoryId, MAX(source IN ('INSTALLMENT', 'BILL')) AS automatic FROM expenses " +
            "WHERE occurredAt BETWEEN :from AND :to AND source != 'CARD_BILL' GROUP BY COALESCE('r' || receiptId, 'e' || id)",
    )
    suspend fun candidates(from: Long, to: Long): List<CandidateRow>

    @Query(
        "SELECT id, amountSen, occurredAt, merchant, NULL AS categoryId, COALESCE(idempotencyKey LIKE 'bill:%', 0) AS automatic FROM expenses " +
            "WHERE occurredAt BETWEEN :from AND :to AND source = 'CARD_BILL'",
    )
    suspend fun cardBillPayments(from: Long, to: Long): List<CandidateRow>

    /** @param keys what the idempotency keys of one bill begin with, followed by %. */
    @Query("UPDATE expenses SET source = :to WHERE idempotencyKey LIKE :keys AND source = :from")
    suspend fun changeSource(keys: String, from: ExpenseSource, to: ExpenseSource)

    @Query(
        "SELECT categoryId FROM expenses WHERE merchant = :merchant COLLATE NOCASE AND source NOT IN ('INSTALLMENT', 'CARD_BILL') " +
            "ORDER BY occurredAt DESC LIMIT 1",
    )
    suspend fun lastCategoryFor(merchant: String): Long?
}

@Dao
interface InstallmentDao {
    @Transaction
    @Query("SELECT * FROM installment_plans ORDER BY CASE status WHEN 'ACTIVE' THEN 0 WHEN 'PAUSED' THEN 1 ELSE 2 END, title")
    fun observe(): Flow<List<PlanWithPostingsEntity>>

    @Transaction
    @Query("SELECT * FROM installment_plans")
    suspend fun all(): List<PlanWithPostingsEntity>

    @Transaction
    @Query("SELECT * FROM installment_plans WHERE id = :id")
    suspend fun get(id: Long): PlanWithPostingsEntity?

    @Insert
    suspend fun insert(p: InstallmentPlanEntity): Long

    @Update
    suspend fun update(p: InstallmentPlanEntity)

    /** -1 when the (plan, month) slot is already used. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun claimMonth(p: InstallmentPostingEntity): Long

    @Query("UPDATE installment_postings SET expenseId = :expenseId WHERE planId = :planId AND month = :month")
    suspend fun linkExpense(planId: Long, month: String, expenseId: Long)

    @Query("DELETE FROM installment_plans WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface BillDao {
    @Query("SELECT * FROM monthly_bills ORDER BY id")
    fun observe(): Flow<List<MonthlyBillEntity>>

    @Query("SELECT * FROM monthly_bills ORDER BY id")
    suspend fun all(): List<MonthlyBillEntity>

    @Query("SELECT * FROM monthly_bills WHERE id = :id")
    suspend fun get(id: Long): MonthlyBillEntity?

    @Insert
    suspend fun insert(b: MonthlyBillEntity): Long

    @Update
    suspend fun update(b: MonthlyBillEntity)

    /** 0 when [month] isn't the bill's next one, so whoever comes second changes nothing. */
    @Query("UPDATE monthly_bills SET nextMonth = :next, foundExpenseId = :foundExpenseId WHERE id = :id AND nextMonth = :month")
    suspend fun moveOn(id: Long, month: String, next: String, foundExpenseId: Long?): Int

    @Query("UPDATE monthly_bills SET foundExpenseId = NULL WHERE id = :id AND foundExpenseId IS NOT NULL")
    suspend fun forgetFound(id: Long): Int

    @Query("DELETE FROM monthly_bills WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface CaptureDao {
    @Query("SELECT * FROM pending_captures WHERE status = 'PENDING' ORDER BY postedAt DESC")
    fun observePending(): Flow<List<PendingCaptureEntity>>

    /** Whatever became of them. */
    @Query("SELECT * FROM pending_captures WHERE amountSen = :amountSen AND postedAt BETWEEN :from AND :to")
    suspend fun near(amountSen: Long, from: Long, to: Long): List<PendingCaptureEntity>

    /** -1 when this notification was seen before. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(c: PendingCaptureEntity): Long

    /** 0 when none was in [from], so a double tap can't act twice. */
    @Query("UPDATE pending_captures SET status = :to WHERE id IN (:ids) AND status = :from")
    suspend fun move(ids: List<Long>, from: CaptureStatus, to: CaptureStatus): Int
}

@Dao
interface BudgetDao {
    /** Latest budget at or before [month]; "yyyy-MM" text sorts in date order. */
    @Query("SELECT amountSen FROM budgets WHERE month <= :month ORDER BY month DESC LIMIT 1")
    fun observe(month: String): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun set(b: BudgetEntity)
}

@Dao
interface CardDao {
    @Transaction
    @Query("SELECT * FROM credit_cards ORDER BY id")
    fun observeAll(): Flow<List<CardWithRules>>

    @Transaction
    @Query("SELECT * FROM credit_cards WHERE id = :id")
    suspend fun get(id: Long): CardWithRules?

    @Insert
    suspend fun insert(c: CreditCardEntity): Long

    @Update
    suspend fun update(c: CreditCardEntity)

    @Query("DELETE FROM card_rules WHERE cardId = :cardId")
    suspend fun clearRules(cardId: Long)

    @Insert
    suspend fun insertRule(r: CardRuleEntity): Long

    @Insert
    suspend fun insertRuleCategories(c: List<CardRuleCategoryEntity>)

    @Query("DELETE FROM credit_cards WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM card_reloads ORDER BY day DESC, id DESC")
    fun observeReloads(): Flow<List<CardReloadEntity>>

    @Insert
    suspend fun addReload(r: CardReloadEntity)

    @Query("DELETE FROM card_reloads WHERE id = :id")
    suspend fun deleteReload(id: Long)
}

@Dao
interface HabitDao {
    /** Installments and monthly bills add themselves, so they don't show that the user recorded anything that day. A card bill isn't spending. */
    @Query("SELECT occurredAt FROM expenses WHERE source NOT IN ('INSTALLMENT', 'BILL', 'CARD_BILL')")
    fun observeSpendingTimes(): Flow<List<Long>>

    @Query("SELECT day FROM no_spend_days")
    fun observeNoSpendDays(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addNoSpendDay(d: NoSpendDayEntity)

    @Query("DELETE FROM no_spend_days WHERE day = :day")
    suspend fun removeNoSpendDay(day: String)
}

/** The daily clean-up. Everything counts the rows it removed. */
@Dao
interface UpkeepDao {
    @Query("SELECT * FROM upkeep WHERE id = 1")
    suspend fun get(): UpkeepEntity?

    @Query("SELECT * FROM upkeep WHERE id = 1")
    fun observe(): Flow<UpkeepEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun set(u: UpkeepEntity)

    /** Tags go with them. An installment's posting and a bill's next month stay, so nothing is ever charged again. */
    @Query("DELETE FROM expenses WHERE occurredAt < :before")
    suspend fun deleteExpenses(before: Long): Int

    @Query("DELETE FROM pending_captures WHERE postedAt < :before")
    suspend fun deleteCaptures(before: Long): Int

    @Query("DELETE FROM no_spend_days WHERE day < :oldest")
    suspend fun deleteNoSpendDays(oldest: String): Int

    @Query("DELETE FROM card_reloads WHERE day < :oldest")
    suspend fun deleteReloads(oldest: String): Int

    /** The last budget set before [month] stays, because it still applies until another one is set. */
    @Query("DELETE FROM budgets WHERE month < (SELECT MAX(month) FROM budgets WHERE month <= :month)")
    suspend fun deleteBudgets(month: String): Int

    /** Finished plans go once their last payment is too old to show. Call after [deleteExpenses]. */
    @Query(
        "DELETE FROM installment_plans WHERE status IN ('COMPLETED', 'PAID_OFF') " +
            "AND NOT EXISTS (SELECT 1 FROM installment_postings p WHERE p.planId = installment_plans.id AND p.month >= :month) " +
            "AND NOT EXISTS (SELECT 1 FROM expenses e WHERE e.idempotencyKey = 'inst:' || installment_plans.id || ':payoff')",
    )
    suspend fun deleteFinishedPlans(month: String): Int
}
