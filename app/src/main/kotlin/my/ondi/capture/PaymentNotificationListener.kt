package my.ondi.capture

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.capture.RawNotification
import my.ondi.domain.usecase.CapturePayment

/**
 * PLATFORM LIMITS
 * Touch 'n Go eWallet, Samsung Wallet and Malaysian banks offer no public API for a third-party app to read
 * transactions. What Android does allow, with the user's explicit grant, is reading notifications. So this
 * sees only what an app chooses to put in an alert: no history, no balance, and nothing at all for
 * payments that don't notify. Since Android 15, alerts the system considers sensitive (such as those with
 * one-time codes) reach us with their text hidden, and are skipped.
 *
 * PRIVACY
 * - The service is disabled in the manifest and only enabled when the user opts in.
 * - Notifications from apps not on the user's list are dropped before their text is read.
 * - From the SMS app, only what a bank sent is read (see RawNotification.isSms).
 * - Text is parsed in memory; only the amount, merchant and reference are kept. Never log it.
 */
@AndroidEntryPoint
class PaymentNotificationListener : NotificationListenerService() {
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var access: CaptureAccess
    @Inject lateinit var capture: CapturePayment
    @Inject lateinit var alerts: PaymentAlerts
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onListenerConnected() {
        access.connected.value = true
        // What came in while Android had this stopped is still on the screen. Anything seen before is recognised and skipped.
        try {
            activeNotifications.orEmpty().forEach(::onNotificationPosted)
        } catch (_: RuntimeException) {
            // Some phones aren't ready to answer yet. New alerts still arrive.
        }
    }

    override fun onListenerDisconnected() {
        access.connected.value = false
        access.reconnect()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn?.notification ?: return
        if (sbn.packageName == packageName) {
            if (sbn.tag == PaymentAlerts.TEST && read(sbn, n).text.isNotBlank()) access.testsHeard.update { it + 1 }
            return
        }
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return
        scope.launch {
            try {
                val s = settings.current()
                if (!s.captureEnabled || sbn.packageName !in s.captureApps) return@launch
                val raw = read(sbn, n)
                val found = capture(raw, access.nameOf(sbn.packageName))
                // Older ones, found when the listener starts, wait quietly in the app.
                if (System.currentTimeMillis() - raw.postedAt < RECENT_MS) alerts.tell(found)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Never let one odd notification take the service down, and never log what was in it.
            }
        }
    }

    private fun read(sbn: StatusBarNotification, n: Notification): RawNotification {
        // `when` stays the same if the app re-posts the alert; postTime doesn't. Some apps leave it at 0.
        val at = n.`when`.takeIf { it in (sbn.postTime - DAY_MS)..sbn.postTime } ?: sbn.postTime
        val title = n.extras.text(Notification.EXTRA_TITLE).orEmpty()
        return RawNotification(sbn.packageName, title.take(MAX_TEXT), body(n.extras).take(MAX_TEXT), at, isSms = sbn.packageName == access.smsApp())
    }

    /** The fullest version with a number in it: apps put the amount in the long text, the short one or the last line of a list. */
    private fun body(x: Bundle): String {
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString()
        val all = listOfNotNull(x.text(Notification.EXTRA_BIG_TEXT), x.text(Notification.EXTRA_TEXT), lines)
        return all.firstOrNull { t -> t.any(Char::isDigit) } ?: all.firstOrNull().orEmpty()
    }

    private fun Bundle.text(key: String): String? = getCharSequence(key)?.toString()

    override fun onDestroy() {
        access.connected.value = false
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val RECENT_MS = 10 * 60_000L
        const val MAX_TEXT = 1_000
    }
}
