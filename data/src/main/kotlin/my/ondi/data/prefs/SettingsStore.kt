package my.ondi.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.model.PaymentMethod

private val Context.dataStore by preferencesDataStore("settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** Off until the user reads the disclosure and turns it on. */
    val captureEnabled: Boolean = false,
    val captureApps: Set<String> = emptySet(),
    /** The home screen may suggest turning it on, until the user says no. */
    val captureHint: Boolean = true,
    val lastPaymentMethod: PaymentMethod = PaymentMethod.TNG_EWALLET,
    /** Set when the last payment was with one of the user's own cards. That card may be gone by now. */
    val lastCardId: Long? = null,
    /** When reminders to pay a bill are shown. */
    val remindAt: LocalTime = MonthlyBill.REMIND_AT,
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val CAPTURE = booleanPreferencesKey("capture_enabled")
        val APPS = stringSetPreferencesKey("capture_apps")
        val NO_HINT = booleanPreferencesKey("capture_no_hint")
        val METHOD = stringPreferencesKey("last_payment_method")
        val CARD = longPreferencesKey("last_card")
        val REMIND_AT = stringPreferencesKey("remind_at")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { it.toSettings() }
    suspend fun current(): Settings = settings.first()

    suspend fun setTheme(mode: ThemeMode) { context.dataStore.edit { it[Keys.THEME] = mode.name } }
    /** [startWith] is what to read from the first time. After that the user's own choice of apps stays. */
    suspend fun setCaptureEnabled(on: Boolean, startWith: Set<String> = emptySet()) {
        context.dataStore.edit { p ->
            p[Keys.CAPTURE] = on
            if (on && p[Keys.APPS] == null) p[Keys.APPS] = startWith
        }
    }
    suspend fun hideCaptureHint() { context.dataStore.edit { it[Keys.NO_HINT] = true } }
    suspend fun setLastPayment(m: PaymentMethod, cardId: Long?) {
        context.dataStore.edit { p ->
            p[Keys.METHOD] = m.name
            if (cardId == null) p -= Keys.CARD else p[Keys.CARD] = cardId
        }
    }
    suspend fun setRemindAt(time: LocalTime) { context.dataStore.edit { it[Keys.REMIND_AT] = "$time" } }
    /** Forgets what the user did, but not how they like the app to look. */
    suspend fun forgetUse() { context.dataStore.edit { p -> listOf(Keys.CAPTURE, Keys.APPS, Keys.NO_HINT, Keys.METHOD, Keys.CARD, Keys.REMIND_AT).forEach { p -= it } } }
    suspend fun setCaptureApp(packageName: String, on: Boolean) {
        context.dataStore.edit { p ->
            val now = p[Keys.APPS].orEmpty()
            p[Keys.APPS] = if (on) now + packageName else now - packageName
        }
    }

    private fun Preferences.toSettings() = Settings(
        theme = ThemeMode.entries.firstOrNull { it.name == this[Keys.THEME] } ?: ThemeMode.SYSTEM,
        captureEnabled = this[Keys.CAPTURE] ?: false,
        captureApps = this[Keys.APPS].orEmpty(),
        captureHint = this[Keys.NO_HINT] != true,
        lastPaymentMethod = PaymentMethod.entries.firstOrNull { it.name == this[Keys.METHOD] } ?: PaymentMethod.TNG_EWALLET,
        lastCardId = this[Keys.CARD],
        remindAt = this[Keys.REMIND_AT]?.let(LocalTime::parse) ?: MonthlyBill.REMIND_AT,
    )
}
