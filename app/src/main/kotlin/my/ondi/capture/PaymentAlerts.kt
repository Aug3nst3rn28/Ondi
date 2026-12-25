package my.ondi.capture

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.core.app.NotificationCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import my.ondi.MainActivity
import my.ondi.Notices
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.capture.MatchStrength
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.Captured
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.usecase.ConfirmCapture
import my.ondi.domain.usecase.ObservePendingReviews
import my.ondi.domain.usecase.PendingReview
import my.ondi.ui.Languages
import my.ondi.ui.common.label
import my.ondi.ui.common.paidWith
import my.ondi.ui.theme.Dates
import my.ondi.work

/**
 * Ondi's own notification for a payment it found, so it can be checked and added in one tap without opening the app. That tap is
 * the review: nothing is counted without it. It pops up, but silently: the wallet or the bank just made a sound for the same payment.
 */
@Singleton
class PaymentAlerts @Inject constructor(
    @ApplicationContext private val app: Context,
    private val reviews: ObservePendingReviews,
    private val confirm: ConfirmCapture,
    private val captures: CaptureRepository,
    private val categories: CategoryRepository,
    private val cards: CardRepository,
) {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val words: Resources get() = Languages.localized(app).resources

    /** False when the user said no, or turned Ondi's notifications off. Payments then only wait in the app. */
    val allowed: Boolean get() = manager.areNotificationsEnabled()

    suspend fun tell(found: Captured) {
        val r = when (found) {
            is Captured.New -> review(found.id)
            // The bank's alert often knows more than the wallet's. That's only worth showing if the user is still looking at the first one.
            is Captured.SameAs -> review(found.id)?.takeIf { r -> manager.activeNotifications.any { it.tag == null && it.id == r.number } }
            Captured.Skipped -> null
        }
        // Already typed in by hand. It waits in the app with a note, but asking to add it again would only invite a double.
        if (r != null && r.duplicate?.strength != MatchStrength.LIKELY) show(r)
    }

    private suspend fun review(id: Long): PendingReview? = reviews().first().firstOrNull { id in it.ids }
    private val PendingReview.number: Int get() = ids.first().toInt()
    private val PendingReview.summary: String get() = Money.format(capture.amountSen).let { sum -> capture.merchant?.let { words.getString(R.string.pair, it, sum) } ?: sum }
    private suspend fun category(r: PendingReview): String = categories.observeAll().first().firstOrNull { it.id == r.suggestedCategoryId }?.label(words).orEmpty()

    private suspend fun show(r: PendingReview) {
        val c = r.capture
        // "Paid with Boost" says more than "Paid with Other".
        val how = if (c.paymentMethod == PaymentMethod.OTHER) c.appLabel else paidWith(c.paymentMethod, c.cardId, cards.observeAll().first(), words)
        // A bill or installment for the same amount was added these days. It may be this very payment, and one tap would count it twice.
        val doubt = r.duplicate?.expense?.takeIf { it.source.automatic }?.let {
            words.getString(R.string.maybe_recorded, words.getString(R.string.in_brackets, it.merchant, AppTime.dateOf(it.occurredAt).format(Dates(words).dayShort)))
        }
        val text = listOfNotNull(words.getString(R.string.alert_question, category(r), how), doubt).joinToString(" ")
        post(
            r.number,
            builder().setContentTitle(r.summary).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setWhen(c.postedAt).setShowWhen(true).setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(open())
                .addAction(0, words.getString(R.string.add), send(ADD, r))
                .addAction(0, words.getString(R.string.change), open())
                .addAction(0, words.getString(R.string.dismiss), send(DISMISS, r))
                // For lock screens that hide what notifications say.
                .setPublicVersion(builder().setContentTitle(words.getQuantityString(R.plurals.payments_to_review, 1, 1)).build()),
        )
    }

    suspend fun add(id: Long) {
        val r = review(id)
        if (r == null || confirm(r) == null) return cancel(listOf(id))
        cancel(r.ids.drop(1))
        post(r.number, builder().setContentTitle(words.getString(R.string.alert_added, category(r))).setContentText(r.summary).setOnlyAlertOnce(true).setTimeoutAfter(ADDED_MS))
    }

    suspend fun dismiss(id: Long) {
        val r = review(id) ?: return cancel(listOf(id))
        captures.dismiss(r.ids)
        cancel(r.ids.drop(1))
        // Easily hit by mistake, and it wouldn't come back.
        post(
            r.number,
            builder().setContentTitle(words.getString(R.string.dismissed)).setContentText(r.summary).setOnlyAlertOnce(true).setTimeoutAfter(UNDO_MS)
                .addAction(0, words.getString(R.string.undo), send(UNDO, r)),
        )
    }

    suspend fun undoDismiss(ids: List<Long>) {
        captures.undoDismiss(ids)
        review(ids.first())?.let { show(it) }
    }

    /** Call when payments were handled inside the app. */
    fun cancel(ids: List<Long>) = ids.forEach { manager.cancel(it.toInt()) }
    fun cancelAll() = manager.cancelAll()

    /** Stays long enough for the user to see it too. Removed first, because Android doesn't show one again that is still there. */
    fun postTest() {
        manager.cancel(TEST, 0)
        post(0, builder().setContentTitle(words.getString(R.string.test_title)).setContentText(words.getString(R.string.test_text)).setTimeoutAfter(TEST_SHOWN_MS), TEST)
    }

    private fun builder() = Notices.builder(app, CHANNEL).setCategory(NotificationCompat.CATEGORY_STATUS)

    @SuppressLint("MissingPermission") // checked through [allowed]
    private fun post(number: Int, b: NotificationCompat.Builder, tag: String? = null) {
        if (!allowed) return
        // Whoever had turned the old one down or off meant these notifications, whatever the channel is called.
        val old = manager.getNotificationChannel(OLD_CHANNEL)
        val importance = old?.importance?.takeIf { it < NotificationManager.IMPORTANCE_DEFAULT } ?: NotificationManager.IMPORTANCE_HIGH
        // Repeating this is harmless, and gives the channel its name in the current language. It never overrides what the user chose.
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words.getString(R.string.alerts_channel), importance).apply { setSound(null, null) })
        if (old != null) manager.deleteNotificationChannel(OLD_CHANNEL)
        manager.notify(tag, number, b.build())
    }

    private fun open(): PendingIntent = Notices.open(app, REVIEW)

    private fun send(action: String, r: PendingReview): PendingIntent =
        PendingIntent.getBroadcast(app, r.number, Intent(app, PaymentAlertReceiver::class.java).setAction(action).putExtra(IDS, r.ids.toLongArray()), Notices.FLAGS)

    companion object {
        /** What MainActivity is opened with to go straight to the payments waiting for review. */
        const val REVIEW = "my.ondi.REVIEW"
        const val ADD = "my.ondi.ADD"
        const val DISMISS = "my.ondi.DISMISS"
        const val UNDO = "my.ondi.UNDO"
        const val IDS = "ids"
        const val TEST = "test"
        /** How long to wait for the listener to hear it. */
        const val TEST_MS = 6_000L
        private const val TEST_SHOWN_MS = 15_000L
        private const val CHANNEL = "payments_banner"
        /** Didn't pop up. Android never lets an app raise that for a channel that exists, so there is a new one. */
        private const val OLD_CHANNEL = "payments"
        private const val ADDED_MS = 4_000L
        private const val UNDO_MS = 8_000L
    }
}

/** The buttons on the notification. Not exported, so only Ondi's own notifications can press them. */
class PaymentAlertReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun alerts(): PaymentAlerts
    }

    override fun onReceive(context: Context, intent: Intent) {
        val ids = intent.getLongArrayExtra(PaymentAlerts.IDS)?.toList().orEmpty()
        if (ids.isEmpty()) return
        val alerts = EntryPointAccessors.fromApplication(context, Deps::class.java).alerts()
        work {
            when (intent.action) {
                PaymentAlerts.ADD -> alerts.add(ids.first())
                PaymentAlerts.DISMISS -> alerts.dismiss(ids.first())
                PaymentAlerts.UNDO -> alerts.undoDismiss(ids)
            }
        }
    }
}
