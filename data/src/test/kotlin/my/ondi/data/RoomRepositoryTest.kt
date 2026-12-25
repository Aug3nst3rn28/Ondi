package my.ondi.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import my.ondi.data.db.OndiDatabase
import my.ondi.data.prefs.SettingsStore
import my.ondi.data.repo.RoomBillRepository
import my.ondi.data.repo.RoomCaptureRepository
import my.ondi.data.repo.RoomCardRepository
import my.ondi.data.repo.RoomCategoryRepository
import my.ondi.data.repo.RoomExpenseRepository
import my.ondi.data.repo.RoomHabitRepository
import my.ondi.data.repo.RoomInstallmentRepository
import my.ondi.domain.AppTime
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.card.CardPreset
import my.ondi.domain.card.Reload
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.repository.Captured
import my.ondi.domain.repository.CategorySaveResult
import my.ondi.domain.repository.PendingCapture
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.InstallmentManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Checks the guarantees that live in SQL rather than in the domain module. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RoomRepositoryTest {
    private lateinit var db: OndiDatabase
    private lateinit var expenses: RoomExpenseRepository
    private lateinit var categories: RoomCategoryRepository
    private lateinit var plans: RoomInstallmentRepository
    private lateinit var cards: RoomCardRepository
    private lateinit var housekeeping: Housekeeping
    private val clock = TestClock("2026-06-30")

    private class TestClock(day: String) : Clock() {
        var now: Instant = Instant.parse("${day}T04:00:00Z")
        fun goTo(day: String) { now = Instant.parse("${day}T04:00:00Z") }
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, OndiDatabase::class.java).allowMainThreadQueries().build()
        expenses = RoomExpenseRepository(db, clock)
        categories = RoomCategoryRepository(db)
        plans = RoomInstallmentRepository(db, clock)
        cards = RoomCardRepository(db)
        housekeeping = Housekeeping(context, db, RoomHabitRepository(db), categories, SettingsStore(context), clock)
    }

    @After fun close() = db.close()

    private suspend fun all(f: ExpenseFilter = ExpenseFilter()) = expenses.observe(f).first()

    @Test fun installmentsPostOnceEvenAfterTheExpenseIsDeleted() = runBlocking {
        val cat = categories.idFor("Installments")
        val m = InstallmentManager(plans, clock)
        m.create(InstallmentPlan(0, "Phone", 120_000, 120_000, startDate = LocalDate.parse("2026-01-31"), billingDay = 31, totalMonths = 12, categoryId = cat, paymentMethod = PaymentMethod.CREDIT_CARD), 0)
        // January and February are too old to keep, so they count as paid without an expense.
        assertEquals(6, plans.all().single().postings.size)
        assertEquals(4, all().size)
        assertEquals(0, m.reconcile())
        expenses.delete(all().first().id)
        assertEquals(0, m.reconcile())
        assertEquals(3, all().size)
    }

    @Test fun billsAreAddedOnceAMonthAndNotOnTopOfWhatIsThere() = runBlocking {
        val telco = categories.idFor("Telco")
        val utilities = categories.idFor("Utilities")
        val repo = RoomBillRepository(db, clock)
        val m = BillManager(repo, expenses, clock)
        // Due on the 30th, which is today.
        val id = m.save(MonthlyBill(0, "Unifi", 12_900, telco, PaymentMethod.BANK_TRANSFER, day = 30, nextMonth = YearMonth.of(2000, 1)), withPast = false)
        m.reconcile()
        assertEquals(listOf(ExpenseSource.BILL), all().map { it.source })
        expenses.delete(all().single().id)
        m.reconcile()
        assertEquals("deleting it doesn't bring it back", 0, all().size)
        // Recorded by hand two days before the next one.
        val typed = expenses.save(Expense(amountSen = 12_900, categoryId = telco, paymentMethod = PaymentMethod.CASH, occurredAt = AppTime.noon(LocalDate.parse("2026-07-28"))))
        clock.goTo("2026-07-30")
        m.reconcile()
        assertEquals(1, all().size)
        assertEquals(typed, repo.get(id)?.foundExpenseId)
        m.addAnyway(id)
        m.addAnyway(id)
        assertEquals(2, all().size)
        assertNull(repo.get(id)?.foundExpenseId)
        // A category takes its bills along.
        assertEquals(3, categories.usageCount(telco))
        categories.delete(telco, utilities)
        assertEquals(utilities, repo.get(id)?.categoryId)
    }

    @Test fun aReminderIsShownOnceAndNotForWhatIsPaid() = runBlocking {
        val repo = RoomBillRepository(db, clock)
        val m = BillManager(repo, expenses, clock)
        val july = YearMonth.of(2026, 7)
        val id = m.save(MonthlyBill(0, "Unifi", 12_900, categories.idFor("Telco"), PaymentMethod.BANK_TRANSFER, day = 2, nextMonth = YearMonth.of(2000, 1), remindDays = 1), withPast = false)
        assertEquals("two days ahead", 0, m.reminders().show.size)
        clock.goTo("2026-07-01")
        assertEquals(listOf(id), m.reminders().show.map { it.bill.id })
        m.reminded(id)
        assertEquals(LocalDate.parse("2026-07-01"), repo.get(id)?.remindedOn)
        assertEquals("shown today already", 0, m.reminders().show.size)
        m.setPaid(id, july, true)
        clock.goTo("2026-07-02")
        assertEquals(0, m.reminders().toPay.size)
        assertEquals("the bill is added on its date all the same", 1, all().size)
        m.setPaid(id, july, false)
        assertEquals("not paid after all", listOf(july), m.reminders().show.map { it.month })
    }

    @Test fun captureIsConfirmedOnlyOnce() = runBlocking {
        val cat = categories.idFor("Misc")
        val repo = RoomCaptureRepository(db, clock)
        val c = alert("app", 0)
        val id = (repo.add(c) as Captured.New).id
        assertEquals(Captured.Skipped, repo.add(c))
        assertEquals("the app put it up again", Captured.Skipped, repo.add(c.copy(postedAt = 3_000, fingerprint = "again")))
        val e = Expense(amountSen = 500, categoryId = cat, paymentMethod = PaymentMethod.MAE, occurredAt = 1)
        assertNotNull(repo.confirm(listOf(id), e))
        assertNull(repo.confirm(listOf(id), e))
        assertEquals(1, all().size)
    }

    private fun alert(app: String, second: Long) =
        PendingCapture(0, app, app, 500, "Shop", null, PaymentMethod.MAE, cardId = null, postedAt = second * 1000, fingerprint = "$app$second")

    @Test fun twoAlertsAboutOnePurchaseAreSettledTogether() = runBlocking {
        val cat = categories.idFor("Misc")
        val repo = RoomCaptureRepository(db, clock)
        val e = Expense(amountSen = 500, categoryId = cat, paymentMethod = PaymentMethod.MAE, occurredAt = 1)
        suspend fun waiting() = repo.observePending().first().map { it.appLabel }
        // The bank's alert comes while the wallet's still waits.
        val wallet = (repo.add(alert("wallet", 0)) as Captured.New).id
        assertEquals(Captured.SameAs(wallet), repo.add(alert("bank", 20)))
        val both = repo.observePending().first().map { it.id }
        repo.dismiss(both); assertEquals(emptyList<String>(), waiting())
        repo.undoDismiss(both); assertEquals(2, waiting().size)
        assertNotNull(repo.confirm(both, e))
        assertEquals(emptyList<String>(), waiting())
        // The next purchase is added before the bank says anything, so its alert is settled already.
        val next = (repo.add(alert("wallet", 60)) as Captured.New).id
        assertNotNull(repo.confirm(listOf(next), e))
        assertEquals(Captured.Skipped, repo.add(alert("bank", 80)))
        assertEquals(emptyList<String>(), waiting())
        assertTrue("a third one is new again", repo.add(alert("bank", 120)) is Captured.New)
        assertEquals(2, all().size)
    }

    @Test fun searchTreatsWildcardsAsText() = runBlocking {
        val cat = categories.idFor("Misc")
        expenses.save(Expense(amountSen = 1, categoryId = cat, paymentMethod = PaymentMethod.CASH, occurredAt = 1, merchant = "100% Juice", tags = listOf("Work")))
        expenses.save(Expense(amountSen = 2, categoryId = cat, paymentMethod = PaymentMethod.CASH, occurredAt = 2, merchant = "100 Plus"))
        assertEquals(1, all(ExpenseFilter(query = "0%")).size)
        assertEquals(1, all(ExpenseFilter(query = "work")).size)
        assertEquals(1, all(ExpenseFilter(fromMillis = 2)).size)
    }

    @Test fun aCardBillIsKeptButStaysOutOfEverythingThatCounts() = runBlocking {
        val misc = categories.idFor("Misc")
        val id = expenses.save(Expense(amountSen = 90_000, categoryId = misc, paymentMethod = PaymentMethod.BANK_TRANSFER, occurredAt = 1_000, merchant = "Bank"))
        assertEquals(1, RoomHabitRepository(db).observe().first().spending.size)
        // Marked afterwards, as someone would who has counted it twice until now.
        expenses.save(all().single().copy(source = ExpenseSource.CARD_BILL))
        assertEquals(id to ExpenseSource.CARD_BILL, all().single().let { it.id to it.source })
        assertEquals(0, all(ExpenseFilter(categoryId = misc)).size)
        // The part that isn't recorded as purchases does count, and then its category means something.
        expenses.save(all().single().copy(unrecordedSen = 10_000))
        assertEquals(listOf(10_000L), all(ExpenseFilter(categoryId = misc)).map { it.spentSen })
        val new = expenses.save(all().single().copy(id = 0, occurredAt = 900_000_000, unrecordedSen = 77))
        assertEquals(77L, expenses.get(new)?.unrecordedSen)
        expenses.delete(new)
        assertEquals(0, expenses.duplicateCandidates(1_000, 10).size)
        assertNull(expenses.lastCategoryFor("Bank"))
        assertEquals(0, RoomHabitRepository(db).observe().first().spending.size)
    }

    @Test fun aBillThatTurnsOutToPayACardTakesItsPaymentsAlong() = runBlocking {
        val repo = RoomBillRepository(db, clock)
        val m = BillManager(repo, expenses, clock)
        suspend fun add(name: String) =
            m.save(MonthlyBill(0, name, 50_000, categories.idFor("Misc"), PaymentMethod.BANK_TRANSFER, day = 30, nextMonth = YearMonth.of(2000, 1)), withPast = false)
        val id = add("HLB credit card")
        repeat(10) { add("Other $it") } // so that one id begins with another
        assertNull(repo.get(id)?.cardBill)
        suspend fun cardBills() = all().filter { it.isCardBill }.map { it.merchant }
        m.setCardBill(id, true)
        assertEquals(listOf("HLB credit card"), cardBills())
        val due = AppTime.noon(LocalDate.parse("2026-06-30"))
        assertEquals("added by the bill itself", listOf(true), expenses.cardBillPayments(due, 10).map { it.automatic })
        // Recorded by hand for another amount, so the bill doesn't add July's.
        val typed = expenses.save(Expense(amountSen = 61_234, categoryId = categories.idFor("Misc"), paymentMethod = PaymentMethod.BANK_TRANSFER, occurredAt = AppTime.noon(LocalDate.parse("2026-07-28")), merchant = "HLB Wise", source = ExpenseSource.CARD_BILL))
        clock.goTo("2026-07-30")
        m.reconcile()
        assertEquals(typed, repo.get(id)?.foundExpenseId)
        m.setCardBill(id, false)
        assertEquals("only what the bill added changes back", listOf("HLB Wise"), cardBills())
    }

    /** Room checks the tables against the entities on opening, so a step that is missing or wrong fails here. */
    @Test fun aDatabaseFromBeforeCardBillsIsUpgraded() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schema = org.json.JSONObject(java.io.File("schemas/my.ondi.data.db.OndiDatabase/8.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("old.db").apply { parentFile?.mkdirs(); delete() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null).use { d ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) {
                val t = tables.getJSONObject(i)
                val name = t.getString("tableName")
                d.execSQL(t.getString("createSql").replace("\${TABLE_NAME}", name))
                val indices = t.optJSONArray("indices") ?: continue
                for (k in 0 until indices.length()) d.execSQL(indices.getJSONObject(k).getString("createSql").replace("\${TABLE_NAME}", name))
            }
            d.execSQL("INSERT INTO categories (id, name, nameKey, icon, colorArgb, archived, sortOrder) VALUES (1, 'Misc', 'misc', 'x', 0, 0, 0)")
            d.execSQL("INSERT INTO monthly_bills (id, name, amountSen, categoryId, paymentMethod, day, nextMonth, paused) VALUES (1, 'Credit card', 100, 1, 'CASH', 5, '2026-07', 0)")
            d.version = 8
        }
        val old = Room.databaseBuilder(context, OndiDatabase::class.java, "old.db").addMigrations(*OndiDatabase.MIGRATIONS).allowMainThreadQueries().build()
        try {
            val bill = RoomBillRepository(old, clock).all().single()
            assertEquals("Credit card" to null, bill.name to bill.cardBill)
        } finally {
            old.close()
        }
    }

    @Test fun categoryNamesAreUniqueAndDeletingMovesHistory() = runBlocking {
        val misc = categories.idFor("Misc")
        val fuel = categories.idFor("Fuel")
        assertEquals(CategorySaveResult.NameTaken, categories.save(Category(name = " fuel ", icon = "x", colorArgb = 0)))
        expenses.save(Expense(amountSen = 1, categoryId = fuel, paymentMethod = PaymentMethod.CASH, occurredAt = 1))
        assertEquals(1, categories.usageCount(fuel))
        categories.delete(fuel, misc)
        assertEquals(misc, all().single().categoryId)
    }

    @Test fun noSpendingDaysCanBeMarkedAndUnmarked() = runBlocking {
        val habits = RoomHabitRepository(db)
        val day = LocalDate.parse("2026-06-29")
        habits.setNoSpend(day, true)
        habits.setNoSpend(day, true)
        assertEquals(setOf(day), habits.observe().first().noSpend)
        habits.setNoSpend(day, false)
        assertTrue(habits.observe().first().noSpend.isEmpty())
    }

    @Test fun aSplitReceiptIsOnePurchaseToTheDuplicateCheck() = runBlocking {
        val part = Expense(amountSen = 700, categoryId = categories.idFor("Groceries"), paymentMethod = PaymentMethod.CASH, occurredAt = 1_000, merchant = "AEON", source = ExpenseSource.RECEIPT)
        expenses.saveReceipt(listOf(part, part.copy(amountSen = 300, categoryId = categories.idFor("Dining"))))
        assertEquals(2, all().size)
        assertEquals(listOf(1_000L), expenses.duplicateCandidates(1_000, 10).map { it.amountSen })
    }

    @Test fun cleanUpDeletesWhatIsOlderThanThreeMonthsAndNothingElse() = runBlocking {
        val cat = categories.idFor("Misc")
        suspend fun add(day: String) = expenses.save(Expense(amountSen = 1, categoryId = cat, paymentMethod = PaymentMethod.CASH, occurredAt = AppTime.startOfDay(LocalDate.parse(day)), tags = listOf("t")))
        listOf("2026-03-30", "2026-03-31", "2026-04-01", "2026-06-30").forEach { add(it) }
        housekeeping.tidy() // the first run only notes the day
        assertEquals(4, all().size)
        clock.goTo("2026-07-01")
        housekeeping.tidy()
        assertEquals(listOf("2026-06-30", "2026-04-01"), all().map { "${AppTime.dateOf(it.occurredAt)}" })
        // A clock that jumps far ahead must not wipe anything on the spot.
        clock.goTo("2029-01-01")
        housekeeping.tidy()
        assertEquals(2, all().size)
    }

    @Test fun deletingEverythingLeavesOnlyTheBuiltInCategories() = runBlocking {
        val cat = categories.idFor("Misc")
        categories.save(Category(name = "Mine", icon = "x", colorArgb = 0))
        val card = cards.save(CardPreset.HLB_WISE.create { cat })
        cards.addReload(Reload(cardId = card, day = LocalDate.parse("2026-06-29"), amountSen = 100))
        expenses.save(Expense(amountSen = 1, categoryId = cat, paymentMethod = PaymentMethod.CREDIT_CARD, occurredAt = 1, cardId = card))
        housekeeping.deleteEverything()
        assertTrue(all().isEmpty())
        assertTrue(cards.observeAll().first().isEmpty())
        assertTrue(cards.observeReloads().first().isEmpty())
        assertEquals(DefaultCategories.all.map { it.name }.toSet(), categories.observeAll().first().map { it.name }.toSet())
    }

    @Test fun aCardComesBackAsSavedAndDeletingItKeepsItsExpenses() = runBlocking {
        val card = CardPreset.HLB_WISE.create { null }.let { c -> c.copy(rules = c.rules.map { it.copy(categoryIds = emptySet()) }) }
        val dining = categories.idFor("Dining")
        val withCategory = card.copy(rules = card.rules.mapIndexed { i, r -> if (i == 0) r.copy(categoryIds = setOf(dining)) else r })
        val id = cards.save(withCategory)
        assertEquals(withCategory.copy(id = id), cards.get(id))
        // Saving again replaces the lines instead of adding to them.
        cards.save(withCategory.copy(id = id, rules = withCategory.rules.reversed()))
        assertEquals(withCategory.rules.reversed(), cards.get(id)?.rules)
        expenses.save(Expense(amountSen = 1, categoryId = dining, paymentMethod = PaymentMethod.CREDIT_CARD, occurredAt = 1, cardId = id))
        assertEquals(1, all(ExpenseFilter(cardId = id)).size)
        cards.delete(id)
        assertNull(all().single().cardId)
    }

    @Test fun aCardLineFollowsItsCategoryWhenThatIsMergedIntoAnother() = runBlocking {
        val ids = DefaultCategories.all.associate { it.name to categories.idFor(it.name) }
        val card = cards.save(CardPreset.HLB_WISE.create { ids[it] })
        suspend fun lines() = cards.get(card)?.rules.orEmpty().map { it.categoryIds }
        val misc = ids.getValue("Misc")
        val dining = ids.getValue("Dining")
        categories.delete(ids.getValue("Fuel"), misc)
        // Dining is on the card already, so Mamak doesn't put it there twice.
        categories.delete(ids.getValue("Mamak"), dining)
        assertEquals(listOf(setOf(dining), setOf(ids.getValue("Groceries")), setOf(misc), emptySet()), lines())
    }
}
