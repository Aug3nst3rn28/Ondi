package my.ondi.data.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import my.ondi.data.Housekeeping
import my.ondi.domain.AppTime
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.InstallmentManager

/**
 * Once a day: adds the installments and monthly bills that are due, then deletes records older than three months. Timing is best-effort by design (Doze and Samsung's sleeping apps
 * can delay it by hours); the app-open pass runs the same code, so late only ever means late, not missing.
 */
class DailyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun installments(): InstallmentManager
        fun bills(): BillManager
        fun housekeeping(): Housekeeping
    }

    override suspend fun doWork(): Result = try {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        deps.installments().reconcile()
        deps.bills().reconcile()
        deps.housekeeping().tidy()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (runAttemptCount < 5) Result.retry() else Result.failure()
    }

    companion object {
        private const val NAME = "daily"

        fun schedule(context: Context, clock: Clock) {
            val now = clock.instant().atZone(AppTime.ZONE)
            val next = now.toLocalDate().plusDays(1).atTime(0, 20).atZone(AppTime.ZONE)
            val request = PeriodicWorkRequestBuilder<DailyWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
