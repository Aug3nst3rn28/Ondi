package my.ondi.data

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import my.ondi.data.db.OndiDatabase
import my.ondi.data.db.UpkeepEntity
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.HabitRepository

/** Keeps the app small: deletes what [Retention] no longer allows, and everything when the user asks. */
@Singleton
class Housekeeping @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: OndiDatabase,
    private val habits: HabitRepository,
    private val categories: CategoryRepository,
    private val settings: SettingsStore,
    private val clock: Clock,
) {
    private val lock = Mutex()

    /** Deletes records older than three months. Runs at most once a day, however often it is called. */
    suspend fun tidy() = lock.withLock {
        withContext(Dispatchers.IO) {
            val today = AppTime.today(clock)
            val before = db.upkeep().get()
            val noted = (before ?: UpkeepEntity(lastRun = "")).copy(lastRun = "$today")
            when (Retention.cleanUp(before?.lastRun?.let(LocalDate::parse), today)) {
                Retention.CleanUp.DONE_TODAY -> Unit
                Retention.CleanUp.ONLY_NOTE_THE_DAY -> db.upkeep().set(noted)
                Retention.CleanUp.DELETE -> deleteBefore(Retention.oldestDay(today), noted)
            }
        }
    }

    private suspend fun deleteBefore(oldest: LocalDate, noted: UpkeepEntity) {
        val cutoff = AppTime.startOfDay(oldest)
        val month = "${YearMonth.from(oldest)}"
        // Streaks and full trays are worked out from the records, so what they'd lose is written down first.
        val earlier = habits.observe().first().trimmedTo(oldest).earlier
        val deleted = db.withTransaction {
            val dao = db.upkeep()
            dao.set(noted.copy(keptFrom = earlier.keptFrom?.toString(), fullTrays = earlier.fullTrays, runStart = earlier.runStart?.toString()))
            dao.deleteExpenses(cutoff) + dao.deleteCaptures(cutoff) + dao.deleteNoSpendDays("$oldest") + dao.deleteReloads("$oldest") +
                dao.deleteBudgets(month) + dao.deleteFinishedPlans(month)
        }
        if (deleted > 0) compact()
    }

    /** Everything the user recorded, in one go. How the app looks (theme and language) stays as it is. */
    suspend fun deleteEverything() = lock.withLock {
        // Leaving the screen halfway must not leave half of it behind.
        withContext(Dispatchers.IO + NonCancellable) {
            db.clearAllTables() // also gives the space back
            settings.forgetUse()
            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            categories.ensureDefaults()
        }
    }

    /** What the app's records take up on this phone. */
    suspend fun bytesUsed(): Long = withContext(Dispatchers.IO) { context.getDatabasePath(OndiDatabase.NAME).length() }

    /** SQLite keeps the space of deleted rows for later. This gives it back to the phone. */
    private fun compact() = try {
        db.openHelper.writableDatabase.execSQL("VACUUM")
    } catch (_: SQLiteException) {
        // Busy. The space is reused anyway, and tomorrow brings another try.
    }
}
