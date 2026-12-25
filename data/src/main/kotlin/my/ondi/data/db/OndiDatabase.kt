package my.ondi.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CategoryEntity::class, ExpenseEntity::class, ExpenseTagEntity::class,
        InstallmentPlanEntity::class, InstallmentPostingEntity::class, MonthlyBillEntity::class, PendingCaptureEntity::class, BudgetEntity::class,
        NoSpendDayEntity::class, UpkeepEntity::class,
        CreditCardEntity::class, CardRuleEntity::class, CardRuleCategoryEntity::class, CardReloadEntity::class,
    ],
    version = OndiDatabase.VERSION,
    exportSchema = true,
)
abstract class OndiDatabase : RoomDatabase() {
    abstract fun categories(): CategoryDao
    abstract fun expenses(): ExpenseDao
    abstract fun installments(): InstallmentDao
    abstract fun bills(): BillDao
    abstract fun captures(): CaptureDao
    abstract fun budgets(): BudgetDao
    abstract fun habits(): HabitDao
    abstract fun cards(): CardDao
    abstract fun upkeep(): UpkeepDao

    companion object {
        const val VERSION = 11
        const val NAME = "ondi.db"

        /** Discounts are recorded per receipt item, not only for the whole bill. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipt_items ADD COLUMN discountSen INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** The first palette, swapped for the brighter one. Colours the user picked elsewhere are untouched. */
        private val BRIGHTER = listOf(
            0xFF3E8E5A to 0xFF2FA866,
            0xFFD9792B to 0xFFFF8A3D,
            0xFF2F7FB5 to 0xFF2E9BE6,
            0xFF8A5A3C to 0xFFA8683F,
            0xFFC79A1E to 0xFFF2B01E,
            0xFF5B6FB8 to 0xFF5B7BF0,
            0xFFC25477 to 0xFFF2557A,
            0xFF2E9C95 to 0xFF16B5A6,
            0xFF9A5BB0 to 0xFFA765E0,
            0xFF6B62C9 to 0xFF7A6BF2,
            0xFF4B7A8C to 0xFF3D93B5,
            0xFF7A7F45 to 0xFF8FA32B,
            0xFF7B7F86 to 0xFF8A94A3,
        )

        /** Days without spending can be marked, and the default category colours are brighter. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `no_spend_days` (`day` TEXT NOT NULL, PRIMARY KEY(`day`))")
                BRIGHTER.forEach { (old, new) -> db.execSQL("UPDATE categories SET colorArgb = ${new.toInt()} WHERE colorArgb = ${old.toInt()}") }
            }
        }

        /**
         * Credit cards with their cashback terms, and lighter storage: receipt photos and item lines are no longer kept, so their
         * tables go, and indexes that a few hundred rows don't need. SQLite can't change a table's foreign keys, so expenses are
         * copied into a new table; ids stay the same. Room turns foreign keys on only after migrating, so dropping the old table
         * doesn't cascade.
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "CREATE TABLE `credit_cards` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `colorArgb` INTEGER NOT NULL, " +
                    "`minSpendSen` INTEGER NOT NULL, `otherBps` INTEGER NOT NULL, `otherCapSen` INTEGER, `lowBps` INTEGER NOT NULL, `lowCapSen` INTEGER, " +
                    "`totalCapSen` INTEGER, `yearlyFeeSen` INTEGER NOT NULL, `startDay` INTEGER NOT NULL, `preset` TEXT)",
                "CREATE TABLE `card_rules` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                    "`name` TEXT NOT NULL, `weekdayBps` INTEGER NOT NULL, `weekendBps` INTEGER NOT NULL, `capSen` INTEGER, `shops` TEXT NOT NULL, " +
                    "`takesReloads` INTEGER NOT NULL, FOREIGN KEY(`cardId`) REFERENCES `credit_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                "CREATE INDEX `index_card_rules_cardId` ON `card_rules` (`cardId`)",
                "CREATE TABLE `card_rule_categories` (`ruleId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, PRIMARY KEY(`ruleId`, `categoryId`), " +
                    "FOREIGN KEY(`ruleId`) REFERENCES `card_rules`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                "CREATE INDEX `index_card_rule_categories_categoryId` ON `card_rule_categories` (`categoryId`)",
                "CREATE TABLE `card_reloads` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cardId` INTEGER NOT NULL, `day` TEXT NOT NULL, " +
                    "`amountSen` INTEGER NOT NULL, FOREIGN KEY(`cardId`) REFERENCES `credit_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                "CREATE INDEX `index_card_reloads_cardId` ON `card_reloads` (`cardId`)",
                "CREATE TABLE `expenses_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `amountSen` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                    "`paymentMethod` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `merchant` TEXT NOT NULL, `note` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                    "`receiptId` INTEGER, `cardId` INTEGER, `idempotencyKey` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                    "FOREIGN KEY(`cardId`) REFERENCES `credit_cards`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                "INSERT INTO `expenses_new` SELECT `id`, `amountSen`, `categoryId`, `paymentMethod`, `occurredAt`, `merchant`, `note`, `source`, " +
                    "`receiptId`, NULL, `idempotencyKey`, `createdAt`, `updatedAt` FROM `expenses`",
                "DROP TABLE `expenses`",
                "ALTER TABLE `expenses_new` RENAME TO `expenses`",
                "CREATE INDEX `index_expenses_occurredAt` ON `expenses` (`occurredAt`)",
                "CREATE INDEX `index_expenses_categoryId` ON `expenses` (`categoryId`)",
                "CREATE INDEX `index_expenses_cardId` ON `expenses` (`cardId`)",
                "CREATE UNIQUE INDEX `index_expenses_idempotencyKey` ON `expenses` (`idempotencyKey`)",
                "DROP TABLE `receipt_items`",
                "DROP TABLE `receipts`",
                "DROP INDEX `index_expense_tags_tag`",
                "DROP INDEX `index_installment_plans_status`",
                "CREATE TABLE `upkeep` (`id` INTEGER NOT NULL, `lastRun` TEXT NOT NULL, `keptFrom` TEXT, `fullTrays` INTEGER NOT NULL, `runStart` TEXT, PRIMARY KEY(`id`))",
            ).forEach(db::execSQL)
        }

        /** An alert can name one of the user's own cards. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_captures` ADD COLUMN `cardId` INTEGER")
            }
        }

        /** Monthly bills. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "CREATE TABLE `monthly_bills` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `amountSen` INTEGER NOT NULL, " +
                    "`categoryId` INTEGER NOT NULL, `paymentMethod` TEXT NOT NULL, `cardId` INTEGER, `day` INTEGER NOT NULL, `nextMonth` TEXT NOT NULL, " +
                    "`paused` INTEGER NOT NULL, `foundExpenseId` INTEGER, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                    "FOREIGN KEY(`cardId`) REFERENCES `credit_cards`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , " +
                    "FOREIGN KEY(`foundExpenseId`) REFERENCES `expenses`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                "CREATE INDEX `index_monthly_bills_categoryId` ON `monthly_bills` (`categoryId`)",
                "CREATE INDEX `index_monthly_bills_cardId` ON `monthly_bills` (`cardId`)",
                "CREATE INDEX `index_monthly_bills_foundExpenseId` ON `monthly_bills` (`foundExpenseId`)",
            ).forEach(db::execSQL)
        }

        /** Reminders to pay. The bills that are there already get one the day before, like new ones do. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) = listOf(
                "ALTER TABLE `monthly_bills` ADD COLUMN `remindDays` INTEGER",
                "ALTER TABLE `monthly_bills` ADD COLUMN `remindedOn` TEXT",
                "ALTER TABLE `monthly_bills` ADD COLUMN `paidMonth` TEXT",
                "UPDATE `monthly_bills` SET `remindDays` = 1",
            ).forEach(db::execSQL)
        }

        /**
         * Expenses can be the payment of a credit card bill. The tables stay the same, but an older version of the app couldn't read
         * that kind, so the number goes up to have it refuse the backup instead of crashing on it.
         */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        /** A monthly bill can pay a credit card. */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `monthly_bills` ADD COLUMN `cardBill` INTEGER")
            }
        }

        /** The part of a credit card bill that isn't recorded as purchases counts as spending. */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `expenses` ADD COLUMN `unrecordedSen` INTEGER")
            }
        }

        /**
         * To change the schema: bump VERSION, build once so Room writes data/schemas/<n>.json, add the step here,
         * and cover it with MigrationTestHelper. There is deliberately no destructive fallback: a missing
         * migration must crash in testing, not wipe someone's records.
         *
         * Backups contain the database file itself, so these migrations also upgrade old backups on restore.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, SplitCategories, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
    }
}
