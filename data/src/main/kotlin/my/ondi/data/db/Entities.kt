package my.ondi.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import my.ondi.domain.card.CardPreset
import my.ondi.domain.installment.FeeMode
import my.ondi.domain.installment.PlanStatus
import my.ondi.domain.installment.PostingKind
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod

// Enums are stored by name (Room's default), so never rename a constant without a migration.
// Dates are ISO text, months are "2026-12", instants are epoch millis, money is sen.

@Entity(tableName = "categories", indices = [Index("nameKey", unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Lower-cased name, so "Fuel" and "fuel" can't both exist. */
    val nameKey: String,
    val icon: String,
    val colorArgb: Int,
    val archived: Boolean,
    val sortOrder: Int,
)

@Entity(
    tableName = "expenses",
    foreignKeys = [
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT),
        // Removing a card keeps what was paid with it.
        ForeignKey(entity = CreditCardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.SET_NULL),
    ],
    // Three months of records is small enough to scan, so only what dates, foreign keys and duplicates need.
    indices = [Index("occurredAt"), Index("categoryId"), Index("cardId"), Index("idempotencyKey", unique = true)],
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountSen: Long,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val occurredAt: Long,
    val merchant: String,
    val note: String,
    val source: ExpenseSource,
    /** The same number on each expense that one receipt was split into. The receipt itself is never stored. */
    val receiptId: Long?,
    /** The user's own credit card this was paid with, if the app tracks it. */
    val cardId: Long?,
    /**
     * Set for anything created automatically: "inst:<plan>:<yyyy-MM>", "inst:<plan>:payoff", "bill:<bill>:<yyyy-MM>" or "cap:<id>".
     * SQLite allows many NULLs in a unique index, so manual entries are unaffected.
     */
    val idempotencyKey: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** For the payment of a credit card bill: the part that counts as spending. Null until it was worked out. */
    val unrecordedSen: Long?,
)

@Entity(
    tableName = "expense_tags",
    primaryKeys = ["expenseId", "tag"],
    foreignKeys = [ForeignKey(entity = ExpenseEntity::class, parentColumns = ["id"], childColumns = ["expenseId"], onDelete = ForeignKey.CASCADE)],
)
data class ExpenseTagEntity(val expenseId: Long, val tag: String)

data class ExpenseWithTags(
    @Embedded val expense: ExpenseEntity,
    @Relation(parentColumn = "id", entityColumn = "expenseId") val tags: List<ExpenseTagEntity>,
)

@Entity(
    tableName = "installment_plans",
    foreignKeys = [ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index("categoryId")],
)
data class InstallmentPlanEntity(
    // AUTOINCREMENT ids are never reused, so a deleted plan's idempotency keys can't clash with a new plan's.
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val totalPayableSen: Long,
    val principalSen: Long,
    val feeMode: FeeMode,
    val feeValue: Long,
    val startDate: String,
    val billingDay: Int,
    val totalMonths: Int,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val status: PlanStatus,
    val pausedOn: String?,
    val note: String,
)

@Entity(
    tableName = "installment_postings",
    // The primary key IS the idempotency rule: one row per plan per month, whatever it was used for.
    primaryKeys = ["planId", "month"],
    foreignKeys = [
        ForeignKey(entity = InstallmentPlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE),
        // Deleting the expense keeps this row, so the month is not posted a second time.
        ForeignKey(entity = ExpenseEntity::class, parentColumns = ["id"], childColumns = ["expenseId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("expenseId")],
)
data class InstallmentPostingEntity(
    val planId: Long,
    val month: String,
    val kind: PostingKind,
    val amountSen: Long,
    val expenseId: Long?,
)

data class PlanWithPostingsEntity(
    @Embedded val plan: InstallmentPlanEntity,
    @Relation(parentColumn = "id", entityColumn = "planId") val postings: List<InstallmentPostingEntity>,
)

/** Rent, Wi-Fi and the like. [nextMonth] only moves forward, and that is what keeps a month from being added twice. Added in version 7. */
@Entity(
    tableName = "monthly_bills",
    foreignKeys = [
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = CreditCardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = ExpenseEntity::class, parentColumns = ["id"], childColumns = ["foundExpenseId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("categoryId"), Index("cardId"), Index("foundExpenseId")],
)
data class MonthlyBillEntity(
    // Never reused, like a plan's id, because it is part of the idempotency keys.
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountSen: Long,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val cardId: Long?,
    val day: Int,
    val nextMonth: String,
    val paused: Boolean,
    val foundExpenseId: Long?,
    /** This and the next two are for the reminders to pay. Added in version 8. */
    val remindDays: Int?,
    val remindedOn: String?,
    val paidMonth: String?,
    /** Null until the user has said whether it pays a credit card. Added in version 10. */
    val cardBill: Boolean?,
)

enum class CaptureStatus { PENDING, CONFIRMED, DISMISSED }

/** Parsed fields only. The notification's title and body are never stored. */
@Entity(
    tableName = "pending_captures",
    indices = [Index("fingerprint", unique = true), Index("status", "postedAt")],
)
data class PendingCaptureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appLabel: String,
    val amountSen: Long,
    val merchant: String?,
    val reference: String?,
    val paymentMethod: PaymentMethod,
    val postedAt: Long,
    val fingerprint: String,
    val status: CaptureStatus,
    /** The user's own card, when the alert names it. Not a foreign key: ConfirmCapture checks that it still exists. Added in version 6. */
    val cardId: Long? = null,
)

/** A null amount means "no budget from this month on". */
@Entity(tableName = "budgets")
data class BudgetEntity(@PrimaryKey val month: String, val amountSen: Long?)

/** A day the user marked as having no spending, so it still counts as recorded. Added in version 3. */
@Entity(tableName = "no_spend_days")
data class NoSpendDayEntity(@PrimaryKey val day: String)

/** A credit card and its cashback terms. Rates are hundredths of a percent. Never its number. Cards were added in version 5. */
@Entity(tableName = "credit_cards")
data class CreditCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val minSpendSen: Long,
    val otherBps: Int,
    val otherCapSen: Long?,
    val lowBps: Int,
    val lowCapSen: Long?,
    val totalCapSen: Long?,
    val yearlyFeeSen: Long,
    val startDay: Int,
    val preset: CardPreset?,
)

@Entity(
    tableName = "card_rules",
    foreignKeys = [ForeignKey(entity = CreditCardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("cardId")],
)
data class CardRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val position: Int,
    val name: String,
    val weekdayBps: Int,
    val weekendBps: Int,
    val capSen: Long?,
    /** One shop per line. */
    val shops: String,
    val takesReloads: Boolean,
)

@Entity(
    tableName = "card_rule_categories",
    primaryKeys = ["ruleId", "categoryId"],
    foreignKeys = [
        ForeignKey(entity = CardRuleEntity::class, parentColumns = ["id"], childColumns = ["ruleId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryEntity::class, parentColumns = ["id"], childColumns = ["categoryId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("categoryId")],
)
data class CardRuleCategoryEntity(val ruleId: Long, val categoryId: Long)

data class CardRuleWithCategories(
    @Embedded val rule: CardRuleEntity,
    @Relation(parentColumn = "id", entityColumn = "ruleId") val categories: List<CardRuleCategoryEntity>,
)

data class CardWithRules(
    @Embedded val card: CreditCardEntity,
    @Relation(entity = CardRuleEntity::class, parentColumn = "id", entityColumn = "cardId") val rules: List<CardRuleWithCategories>,
)

/** An eWallet topped up with a card. The card counts it, but it isn't an expense until the wallet is spent. */
@Entity(
    tableName = "card_reloads",
    foreignKeys = [ForeignKey(entity = CreditCardEntity::class, parentColumns = ["id"], childColumns = ["cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("cardId")],
)
data class CardReloadEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val cardId: Long, val day: String, val amountSen: Long)

/** One row: what has to outlive the records that are deleted after three months. Added in version 5. */
@Entity(tableName = "upkeep")
data class UpkeepEntity(
    @PrimaryKey val id: Int = 1,
    /** The last day the clean-up ran. */
    val lastRun: String,
    /** Records from before this day are gone. Null until the first clean-up. */
    val keptFrom: String? = null,
    /** Full kuih trays from the weeks that began before [keptFrom]. */
    val fullTrays: Int = 0,
    /** When the run of recorded days that was still going on the day before [keptFrom] began. */
    val runStart: String? = null,
)
