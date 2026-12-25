package my.ondi

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavKey
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import my.ondi.capture.CaptureAccess
import my.ondi.capture.PaymentAlerts
import my.ondi.data.Housekeeping
import my.ondi.data.prefs.Settings
import my.ondi.data.prefs.SettingsStore
import my.ondi.data.prefs.ThemeMode
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.InstallmentManager
import my.ondi.reminder.BillReminders
import my.ondi.ui.AppRoot
import my.ondi.ui.Languages
import my.ondi.ui.PlansTab
import my.ondi.ui.ReviewRoute
import my.ondi.ui.theme.OndiTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsStore
    @Inject lateinit var categories: CategoryRepository
    @Inject lateinit var installments: InstallmentManager
    @Inject lateinit var bills: BillManager
    @Inject lateinit var housekeeping: Housekeeping
    @Inject lateinit var captureAccess: CaptureAccess
    @Inject lateinit var reminders: BillReminders

    /** Where the notification leads that was tapped. */
    private val goTo = MutableStateFlow<NavKey?>(null)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Languages.applySaved(this, base)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Only the first time. A restored activity still has the old intent.
        if (savedInstanceState == null) goTo.value = destination(intent)
        setContent {
            val s by settings.settings.collectAsStateWithLifecycle(initialValue = Settings())
            val dark = when (s.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Status bar icons must follow the in-app choice, not just the system one.
            LaunchedEffect(dark) {
                val clear = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            OndiTheme(dark) { AppRoot(goTo) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        destination(intent)?.let { goTo.value = it }
    }

    private fun destination(intent: Intent): NavKey? = when (intent.action) {
        PaymentAlerts.REVIEW -> ReviewRoute
        BillReminders.OPEN -> PlansTab
        else -> null
    }

    /** Not in onStart, because this one also follows Android's dialog about notifications: a reminder that waited for a yes comes right away. */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { reminders.refresh() }
    }

    /** Catch-up pass: covers days the phone was off or the worker was held back by battery saving. */
    override fun onStart() {
        super.onStart()
        captureAccess.reconnect()
        lifecycleScope.launch {
            try {
                categories.ensureDefaults()
                installments.reconcile()
                bills.reconcile()
                housekeeping.tidy()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retried on the next open and by the daily worker.
            }
        }
    }
}
