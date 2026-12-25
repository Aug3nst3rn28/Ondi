package my.ondi.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import androidx.core.app.NotificationCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.Instant
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.ondi.Notices
import my.ondi.R
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.AppTime
import my.ondi.domain.bill.DueBill
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.ui.Languages
import my.ondi.ui.common.paidWith
import my.ondi.ui.common.whenDue
import my.ondi.ui.theme.Dates
import my.ondi.work

/**
 * Notifications that remind the user to pay their monthly bills, ahead of the payment date and once more on the day.
 * [BillManager] knows what to remind of and when. This shows it, and has Android wake the app for the next one.
 */
@Singleton
class BillReminders @Inject constructor(
    @ApplicationContext private val app: Context,
    private val bills: BillManager,
    private val settings: SettingsStore,
    private val cards: CardRepository,
    private val clock: Clock,
) {
    private val lock = Mutex()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val words: Resources get() = Languages.localized(app).resources

    /** False when the user said no to notifications, or turned these off since. */
    val allowed: Boolean get() = manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    /** Keeps up with every change to the bills, the expenses and the time of day, for as long as the app's process lives. */
    suspend fun follow() = combine(bills.observeToPay(), settings.settings.map { it.remindAt }.distinctUntilChanged()) { _, _ -> }.conflate().collect { refresh() }

    /** Shows the reminders whose time has come, takes back the ones that are no longer needed, and plans the next. Safe to call at any time. */
    suspend fun refresh() = lock.withLock {
        try {
            update()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The next change, the next alarm or opening the app tries again.
        }
    }

    private suspend fun update() {
        val now = bills.reminders()
        val due = now.toPay.associateBy { it.bill.id.toInt() }
        val showing = manager.activeNotifications.filter { it.tag == DUE }.associate { it.id to it.notification.extras }
        (showing.keys - due.keys).forEach { manager.cancel(DUE, it) }
        var silent = false
        if (allowed) for ((number, d) in due) {
            val says = says(d)
            val old = showing[number]
            if (d in now.show) {
                show(DUE, number, reminder(d, says).setSilent(silent))
                bills.reminded(d.bill.id)
                silent = true // several at once make one sound
            } else if (old != null && says != Says(old.getString(Notification.EXTRA_TITLE), old.getString(Notification.EXTRA_TEXT))) {
                // Tomorrow has become today, or the bill was edited.
                show(DUE, number, reminder(d, says).setOnlyAlertOnce(true))
            }
        }
        plan(now.next)
    }

    /** The button on the notification. */
    suspend fun paid(id: Long, month: YearMonth) = lock.withLock {
        val d = bills.setPaid(id, month, true)
        manager.cancel(DUE, id.toInt())
        if (d == null) return@withLock
        val w = words
        val text = if (d.isAdded) w.getString(R.string.paid_added) else w.getString(R.string.paid_not_added, d.due.format(Dates(w).dayShort))
        show(
            PAID, id.toInt(),
            Notices.builder(app, CHANNEL).setContentTitle(w.getString(R.string.pair, w.getString(R.string.marked_paid), d.bill.name)).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setSilent(true).setTimeoutAfter(UNDO_MS).addAction(0, w.getString(R.string.undo), send(UNDO, d)),
        )
    }

    suspend fun undoPaid(id: Long, month: YearMonth) = lock.withLock {
        val d = bills.setPaid(id, month, false)
        manager.cancel(PAID, id.toInt())
        // It was on the screen a moment ago, so it comes back without a sound.
        if (d != null) show(DUE, id.toInt(), reminder(d, says(d)).setSilent(true))
    }

    private data class Says(val title: String?, val text: String?)

    private suspend fun says(d: DueBill): Says {
        val w = words
        val dates = Dates(w)
        val today = AppTime.today(clock)
        val how = paidWith(d.bill.paymentMethod, d.bill.cardId, cards.observeAll().first(), w)
        // A notification may be read a day late, so next to "tomorrow" there is always the date.
        val date = d.due.format(dates.dayShort).takeIf { d.due == today || d.due == today.plusDays(1) }
        return Says(w.getString(R.string.pair, d.whenDue(today, w, dates), d.bill.name), listOfNotNull(date, Money.format(d.bill.amountSen), how).joinToString(" · "))
    }

    private fun reminder(d: DueBill, says: Says): NotificationCompat.Builder {
        val w = words
        return Notices.builder(app, CHANNEL).setCategory(NotificationCompat.CATEGORY_REMINDER).setContentTitle(says.title).setContentText(says.text)
            .setAutoCancel(true).setContentIntent(Notices.open(app, OPEN)).addAction(0, w.getString(R.string.paid), send(PAY, d))
            // For lock screens that hide what notifications say.
            .setPublicVersion(Notices.builder(app, CHANNEL).setContentTitle(w.getString(R.string.reminder_hidden)).build())
    }

    @SuppressLint("MissingPermission") // checked through [allowed]
    private fun show(tag: String, number: Int, b: NotificationCompat.Builder) {
        if (!allowed) return
        // Repeating this is harmless, and gives the channel its name in the current language.
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words.getString(R.string.reminders_channel), NotificationManager.IMPORTANCE_HIGH))
        manager.notify(tag, number, b.build())
    }

    /** From Android 12 on only clock apps may ask for the exact minute. The others are at most an hour late there, but could be days late before. */
    private fun plan(at: Instant?) {
        val wake = PendingIntent.getBroadcast(app, 0, Intent(app, BillReminderReceiver::class.java).setAction(WAKE), Notices.FLAGS)
        if (at == null) alarms.cancel(wake)
        else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), wake)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), wake)
    }

    private fun send(action: String, d: DueBill): PendingIntent = PendingIntent.getBroadcast(
        app, d.bill.id.toInt(), Intent(app, BillReminderReceiver::class.java).setAction(action).putExtra(BILL, d.bill.id).putExtra(MONTH, "${d.month}"), Notices.FLAGS,
    )

    companion object {
        /** What MainActivity is opened with to go to the bills. */
        const val OPEN = "my.ondi.BILLS"
        const val WAKE = "my.ondi.REMIND"
        const val PAY = "my.ondi.PAID"
        const val UNDO = "my.ondi.NOT_PAID"
        const val BILL = "bill"
        const val MONTH = "month"
        /** Tags. The number that goes with them is the bill's. */
        const val DUE = "due"
        const val PAID = "paid"
        const val CHANNEL = "bills"
        private const val UNDO_MS = 8_000L
    }
}

/** Android's wake-up call for the next reminder, the phone starting up again, and the buttons. Only Android and Ondi's own notifications can reach it. */
class BillReminderReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun reminders(): BillReminders
    }

    override fun onReceive(context: Context, intent: Intent) {
        val reminders = EntryPointAccessors.fromApplication(context, Deps::class.java).reminders()
        val id = intent.getLongExtra(BillReminders.BILL, 0)
        // Only the buttons come with a month.
        val month = intent.getStringExtra(BillReminders.MONTH)?.let(YearMonth::parse)
        work {
            when {
                month == null -> reminders.refresh()
                intent.action == BillReminders.UNDO -> reminders.undoPaid(id, month)
                else -> reminders.paid(id, month)
            }
        }
    }
}
