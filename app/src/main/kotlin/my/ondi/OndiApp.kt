package my.ondi

import android.app.Application
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import my.ondi.data.work.DailyWorker
import my.ondi.reminder.BillReminders

@HiltAndroidApp
class OndiApp : Application() {
    @Inject lateinit var reminders: Lazy<BillReminders>

    override fun onCreate() {
        super.onCreate()
        DailyWorker.schedule(this, Clock.systemUTC())
        // Whatever started the app, the reminders are planned again. In the background, so that opening the database holds nothing up.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { reminders.get().follow() }
    }
}
