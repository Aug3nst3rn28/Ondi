package my.ondi.capture

import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ComponentInfo
import android.content.pm.PackageItemInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import my.ondi.BuildConfig
import my.ondi.R
import my.ondi.domain.capture.KnownPaymentApps
import my.ondi.ui.AppLanguage
import my.ondi.ui.Languages

data class InstalledApp(
    val packageName: String, val label: String,
    /** Its alerts are known to be about payments, so it's ticked to begin with. */
    val isKnown: Boolean,
    /** Goes to the top of the list. */
    val likelyPayment: Boolean,
    val isSms: Boolean,
)

/** System-side checks and settings shortcuts for notification capture. */
@Singleton
class CaptureAccess @Inject constructor(@ApplicationContext private val context: Context) {
    private val component = ComponentName(context, PaymentNotificationListener::class.java)

    /** Whether Android has the listener running. Having access doesn't mean it is. */
    val connected = MutableStateFlow(false)
    /** Goes up each time the listener hears Ondi's own test alert. */
    val testsHeard = MutableStateFlow(0)

    fun hasAccess(): Boolean =
        context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)

    /** While disabled, the service doesn't even appear in the system's notification access list. */
    fun setServiceEnabled(on: Boolean) {
        if (!BuildConfig.CAPTURE) return // The lite version has no such service, and Android throws when asked about it.
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }

    /**
     * Android can leave the listener stopped after an update, or when memory ran low. Don't switch the component off and on
     * to force it: newer versions take the user's permission away when they see it off.
     */
    fun reconnect() {
        if (!BuildConfig.CAPTURE || connected.value || !hasAccess()) return
        try {
            NotificationListenerService.requestRebind(component)
        } catch (_: RuntimeException) {
            // Some phones refuse. It is asked again the next time the app opens.
        }
    }

    /** Samsung: "Unrestricted" or "Never auto sleeping apps" both show up here as exempt. */
    fun isBatteryExempt(): Boolean = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Whether the phone may stop Ondi in the background. Huawei and Honor go by a list of their own there, which apps can't look at. */
    fun mayBeStopped(): Boolean = Build.MANUFACTURER.lowercase() in setOf("huawei", "honor") || !isBatteryExempt()

    /** The phone's own SMS app. Only bank SMS are read there, never a conversation. */
    fun smsApp(): String? = Telephony.Sms.getDefaultSmsPackage(context)

    /** Straight to this app's switch on Android 11 and later, the full list before that. */
    fun accessSettings(): Intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    /** Whether Ondi itself may show notifications. */
    fun alertSettings(): Intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    /** App info page: holds "Allow restricted settings" and Samsung's Battery > Unrestricted. */
    fun appInfo(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

    fun open(from: Context, intent: Intent) {
        try {
            from.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            from.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    /** Launcher apps only, through the manifest's <queries> entry, so QUERY_ALL_PACKAGES isn't needed. */
    suspend fun installedApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val names = Names()
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo }.distinctBy { it.packageName }.filter { it.packageName != context.packageName }
            .map { app ->
                val pkg = app.packageName
                val label = names.of(app)
                val isSms = pkg == names.smsApp
                InstalledApp(pkg, label, KnownPaymentApps.find(pkg) != null, isSms || KnownPaymentApps.looksFinancial(pkg, label), isSms)
            }
            .sortedWith(compareByDescending<InstalledApp> { it.isKnown }.thenByDescending { it.likelyPayment }.thenBy { it.isSms }.thenBy { it.label.lowercase() })
    }

    /** What to call the app an alert came from. */
    fun nameOf(pkg: String): String = try {
        Names().of(context.packageManager.getApplicationInfo(pkg, 0))
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    /**
     * The names of other apps in Ondi's language. Android gives them in the phone's, which would put 信息 on a page that is otherwise
     * in English.
     */
    private inner class Names {
        val smsApp = smsApp()
        private val words = Languages.localized(context)
        private val followsPhone = Languages.current(context) == AppLanguage.PHONE

        fun of(app: PackageItemInfo): String {
            // It goes by what is read there. Every phone calls this app something else.
            if (app.packageName == smsApp) return words.getString(R.string.bank_sms)
            val name = when {
                app.labelRes != 0 -> app.labelRes
                app is ComponentInfo && app.nonLocalizedLabel == null -> app.applicationInfo.labelRes
                else -> 0
            }
            if (name != 0 && !followsPhone) {
                try {
                    return context.createPackageContext(app.packageName, 0).createConfigurationContext(words.resources.configuration).getString(name)
                } catch (_: PackageManager.NameNotFoundException) {
                    // Being updated or removed right now.
                } catch (_: Resources.NotFoundException) {
                    // Its name isn't plain text.
                }
            }
            return app.loadLabel(context.packageManager).toString()
        }
    }
}
