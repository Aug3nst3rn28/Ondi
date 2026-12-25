package my.ondi

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What all of Ondi's notifications have in common. */
internal object Notices {
    const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    private const val BRAND = 0xFF1B7A45.toInt()

    fun builder(app: Context, channel: String): NotificationCompat.Builder = NotificationCompat.Builder(app, channel).setSmallIcon(R.drawable.ic_stat_ondi).setColor(BRAND)

    /** Opens the app. [action] says where, see MainActivity. */
    fun open(app: Context, action: String): PendingIntent = PendingIntent.getActivity(
        app, 0, Intent(app, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS,
    )
}

/** Runs [block] off the main thread and keeps the app awake until it's done. If it fails, whatever it was about still waits in the app. */
internal fun BroadcastReceiver.work(block: suspend () -> Unit) {
    val done = goAsync()
    CoroutineScope(Dispatchers.Default).launch {
        try {
            block()
        } catch (_: Exception) {
        } finally {
            done.finish()
        }
    }
}
