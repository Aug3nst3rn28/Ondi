package my.ondi.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import my.ondi.data.backup.BackupManager
import my.ondi.data.db.OndiDatabase
import my.ondi.data.prefs.SettingsStore
import my.ondi.data.repo.RoomBillRepository
import my.ondi.data.repo.RoomBudgetRepository
import my.ondi.data.repo.RoomCaptureRepository
import my.ondi.data.repo.RoomCardRepository
import my.ondi.data.repo.RoomCategoryRepository
import my.ondi.data.repo.RoomExpenseRepository
import my.ondi.data.repo.RoomHabitRepository
import my.ondi.data.repo.RoomInstallmentRepository
import my.ondi.domain.capture.HeuristicNotificationParser
import my.ondi.domain.capture.NotificationParser
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.ReceiptTextParser
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.BudgetRepository
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.repository.HabitRepository
import my.ondi.domain.repository.InstallmentRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.CapturePayment
import my.ondi.domain.usecase.CheckCardBill
import my.ondi.domain.usecase.CheckManualDuplicate
import my.ondi.domain.usecase.ConfirmCapture
import my.ondi.domain.usecase.InstallmentManager
import my.ondi.domain.usecase.ObserveCards
import my.ondi.domain.usecase.ObserveMonthSummary
import my.ondi.domain.usecase.ObservePendingReviews

@Module
@InstallIn(SingletonComponent::class)
interface RepositoryModule {
    @Binds fun expenses(r: RoomExpenseRepository): ExpenseRepository
    @Binds fun categories(r: RoomCategoryRepository): CategoryRepository
    @Binds fun installments(r: RoomInstallmentRepository): InstallmentRepository
    @Binds fun bills(r: RoomBillRepository): BillRepository
    @Binds fun captures(r: RoomCaptureRepository): CaptureRepository
    @Binds fun budgets(r: RoomBudgetRepository): BudgetRepository
    @Binds fun habits(r: RoomHabitRepository): HabitRepository
    @Binds fun cards(r: RoomCardRepository): CardRepository
}

/** The domain module is plain Kotlin with no DI annotations, so its classes are wired here. */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton
    fun clock(): Clock = Clock.systemUTC()

    @Provides @Singleton
    fun database(@ApplicationContext context: Context): OndiDatabase {
        BackupManager.applyStagedRestore(context)
        return Room.databaseBuilder(context, OndiDatabase::class.java, OndiDatabase.NAME)
            .addMigrations(*OndiDatabase.MIGRATIONS)
            // The default write-ahead log can take several times the space of a database this small.
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    @Provides @Singleton
    fun installmentManager(repo: InstallmentRepository, clock: Clock) = InstallmentManager(repo, clock)

    @Provides @Singleton
    fun billManager(repo: BillRepository, e: ExpenseRepository, clock: Clock, settings: SettingsStore) = BillManager(repo, e, clock) { settings.current().remindAt }

    @Provides fun notificationParser(): NotificationParser = HeuristicNotificationParser()
    @Provides fun receiptTextParser(): ReceiptTextParser = MalaysianReceiptParser()
    @Provides fun monthSummary(e: ExpenseRepository, b: BudgetRepository, i: InstallmentRepository, m: BillRepository, clock: Clock) = ObserveMonthSummary(e, b, i, m, clock)
    @Provides fun observeCards(c: CardRepository, e: ExpenseRepository, clock: Clock) = ObserveCards(c, e, clock)
    @Provides fun capturePayment(p: NotificationParser, c: CaptureRepository, k: CardRepository) = CapturePayment(p, c, k)
    @Provides fun pendingReviews(c: CaptureRepository, e: ExpenseRepository, k: CategoryRepository, m: BillRepository) = ObservePendingReviews(c, e, k, m)
    @Provides fun confirmCapture(c: CaptureRepository, k: CardRepository) = ConfirmCapture(c, k)
    @Provides fun checkCardBill(e: ExpenseRepository, c: CardRepository) = CheckCardBill(e, c)
    @Provides fun checkManualDuplicate(e: ExpenseRepository) = CheckManualDuplicate(e)
}
