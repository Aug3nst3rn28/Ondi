package my.ondi.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.BuildConfig
import my.ondi.MainActivity
import my.ondi.R
import my.ondi.capture.CaptureAccess
import my.ondi.capture.PaymentAlerts
import my.ondi.data.Housekeeping
import my.ondi.data.backup.BackupManager
import my.ondi.data.backup.NewerBackupException
import my.ondi.data.prefs.Settings
import my.ondi.data.prefs.SettingsStore
import my.ondi.data.prefs.ThemeMode
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.SampleData
import my.ondi.domain.backup.NotABackupException
import my.ondi.domain.backup.WrongPasswordOrCorruptException
import my.ondi.domain.card.CardPreset
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.BudgetRepository
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.usecase.InstallmentManager
import my.ondi.ui.AppLanguage
import my.ondi.ui.Languages
import my.ondi.ui.common.Ask
import my.ondi.ui.common.EmojiDot
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.ShowMessage
import my.ondi.ui.common.TabPage

data class SettingsUi(
    /** What is being worked on, while it is. */
    @param:StringRes val busy: Int? = null,
    @param:StringRes val message: Int? = null,
    val restoreReady: Boolean = false,
    val bytesUsed: Long? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val store: SettingsStore,
    private val backup: BackupManager,
    private val housekeeping: Housekeeping,
    private val access: CaptureAccess,
    private val alerts: PaymentAlerts,
    private val categories: CategoryRepository,
    private val expenses: ExpenseRepository,
    private val budgets: BudgetRepository,
    private val cards: CardRepository,
    private val installments: InstallmentManager,
    private val bills: BillRepository,
    private val clock: Clock,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val settings = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())
    val ui = MutableStateFlow(SettingsUi())
    val today get() = AppTime.today(clock)

    fun setTheme(t: ThemeMode) = viewModelScope.launch { store.setTheme(t) }
    fun messageShown(@StringRes shown: Int) = ui.update { if (it.message == shown) it.copy(message = null) else it }
    fun measure() = viewModelScope.launch { val b = housekeeping.bytesUsed(); ui.update { it.copy(bytesUsed = b) } }

    fun export(uri: Uri, password: String) = work(R.string.creating_backup) {
        backup.export(uri, password.toCharArray())
        ui.update { it.copy(message = R.string.backup_saved) }
    }

    fun restore(uri: Uri, password: String) = work(R.string.checking_backup) {
        backup.stageRestore(uri, password.toCharArray())
        ui.update { it.copy(restoreReady = true) }
    }

    fun deleteEverything() = work(R.string.delete_all) {
        access.setServiceEnabled(false)
        alerts.cancelAll()
        housekeeping.deleteEverything()
        ui.update { it.copy(message = R.string.all_deleted) }
        measure()
    }

    private fun work(@StringRes label: Int, block: suspend () -> Unit) = viewModelScope.launch {
        ui.update { it.copy(busy = label) }
        val error = try {
            block()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: WrongPasswordOrCorruptException) {
            R.string.wrong_password
        } catch (_: NotABackupException) {
            R.string.not_a_backup
        } catch (_: NewerBackupException) {
            R.string.newer_backup
        } catch (_: Exception) {
            R.string.did_not_work
        }
        ui.update { it.copy(busy = null, message = error ?: it.message) }
    }

    /** Room must reopen on the restored file, so start again from a clean process. */
    fun restart() {
        alerts.cancelAll() // their buttons point at records that are about to be replaced
        context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
        Runtime.getRuntime().exit(0)
    }

    /** Debug builds only. */
    fun loadSampleData() = viewModelScope.launch {
        val ids = DefaultCategories.all.associate { it.name to categories.idFor(it.name) }
        val card = cards.observeAll().first().firstOrNull()?.id ?: cards.save(CardPreset.HLB_WISE.create { ids[it] })
        SampleData.expenses(today) { ids.getValue(it) }.forEach { expenses.save(if (it.paymentMethod == PaymentMethod.CREDIT_CARD) it.copy(cardId = card) else it) }
        SampleData.plans(today) { ids.getValue(it) }.forEach { installments.create(it, 0) }
        SampleData.bills(today) { ids.getValue(it) }.forEach { bills.save(if (it.paymentMethod == PaymentMethod.CREDIT_CARD) it.copy(cardId = card) else it) }
        budgets.set(YearMonth.from(today).minusMonths(Retention.MONTHS - 1L), SampleData.BUDGET_SEN)
        measure()
    }
}

private sealed interface Step {
    data class Export(val uri: Uri) : Step
    data class Restore(val uri: Uri) : Step
    data object DeleteAll : Step
}

@Composable
fun SettingsScreen(onCategories: () -> Unit, onCapture: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var step by remember { mutableStateOf<Step?>(null) }
    LaunchedEffect(Unit) { vm.measure() }
    ShowMessage(ui.message, vm::messageShown)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { step = Step.Export(it) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { step = Step.Restore(it) } }
    val idle = ui.busy == null

    TabPage(stringResource(R.string.settings_title)) {
        SectionCard {
            InfoRow(stringResource(R.string.categories_title), subtitle = stringResource(R.string.categories_hint), onClick = onCategories, leading = { EmojiDot("🎨", 0xFFF2557A.toInt()) })
            if (BuildConfig.CAPTURE) {
                InfoRow(
                    stringResource(R.string.capture_title), onClick = onCapture, leading = { EmojiDot("🔔", 0xFFFFC93C.toInt()) },
                    subtitle = if (s.captureEnabled) pluralStringResource(R.plurals.capture_on, s.captureApps.size, s.captureApps.size) else stringResource(R.string.capture_off),
                )
            }
        }
        LanguageCard()
        SectionCard(stringResource(R.string.appearance)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.SYSTEM to R.string.same_as_phone, ThemeMode.LIGHT to R.string.light, ThemeMode.DARK to R.string.dark).forEach { (m, label) ->
                    FilterChip(s.theme == m, { vm.setTheme(m) }, { Text(stringResource(label)) })
                }
            }
        }
        SectionCard(stringResource(R.string.backup)) {
            Text(stringResource(R.string.backup_why))
            InfoRow(
                stringResource(R.string.create_backup_encrypted), subtitle = stringResource(ui.busy?.takeIf { it != R.string.delete_all } ?: R.string.backup_contents),
                onClick = { if (idle) create.launch("ondi-${vm.today}.backup") }, leading = { EmojiDot("🔐", 0xFF5B7BF0.toInt()) },
            )
            InfoRow(stringResource(R.string.restore_backup), subtitle = stringResource(R.string.restore_hint), onClick = { if (idle) open.launch(arrayOf("*/*")) }, leading = { EmojiDot("📥", 0xFF2FA866.toInt()) })
        }
        SectionCard(stringResource(R.string.storage)) {
            Text(stringResource(R.string.storage_rule, Retention.MONTHS))
            InfoRow(stringResource(R.string.storage_used), trailing = { Text(ui.bytesUsed?.let { Formatter.formatShortFileSize(context, it) }.orEmpty()) })
            InfoRow(stringResource(R.string.delete_all), subtitle = stringResource(R.string.delete_all_hint), onClick = { if (idle) step = Step.DeleteAll }, leading = { EmojiDot("🗑️", 0xFFE2574C.toInt()) })
        }
        if (BuildConfig.DEBUG) {
            SectionCard(stringResource(R.string.for_testing)) {
                InfoRow(stringResource(R.string.load_sample), subtitle = stringResource(R.string.load_sample_hint), onClick = { vm.loadSampleData() }, leading = { EmojiDot("🧪", 0xFF7A6BF2.toInt()) })
            }
        }
    }

    when (val b = step) {
        is Step.Export -> PasswordDialog(true, { vm.export(b.uri, it); step = null }) { step = null }
        is Step.Restore -> PasswordDialog(false, { vm.restore(b.uri, it); step = null }) { step = null }
        Step.DeleteAll -> Ask(
            stringResource(R.string.delete_all_ask), stringResource(R.string.delete_all_body), stringResource(R.string.delete_everything),
            { step = null; vm.deleteEverything() }, { step = null }, danger = true,
        )
        null -> Unit
    }
    if (ui.restoreReady) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.backup_ready)) },
            text = { Text(stringResource(R.string.restart_hint)) },
            confirmButton = { TextButton(onClick = { vm.restart() }) { Text(stringResource(R.string.restart)) } },
        )
    }
}

@Composable
private fun LanguageCard() {
    val activity = LocalActivity.current ?: return
    var current by remember { mutableStateOf(Languages.current(activity)) }
    SectionCard(stringResource(R.string.language)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.entries.forEach { l ->
                FilterChip(current == l, { current = l; Languages.choose(activity, l) }, { Text(l.ownName ?: stringResource(R.string.same_as_phone)) })
            }
        }
    }
}

@Composable
private fun PasswordDialog(creating: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    // Not rememberTextFieldState: that would write the password into the saved state of the activity.
    val a = remember { TextFieldState() }
    val b = remember { TextFieldState() }
    val same = a.text.contentEquals(b.text)
    FormDialog(
        stringResource(if (creating) R.string.set_backup_password else R.string.enter_backup_password), stringResource(if (creating) R.string.create_backup else R.string.restore),
        { onDone(a.text.toString()) }, onDismiss, enabled = if (creating) a.text.length >= 8 && same else a.text.isNotEmpty(),
    ) {
        Text(if (creating) stringResource(R.string.password_rules) else stringResource(R.string.restore_warning, Retention.MONTHS))
        OutlinedSecureTextField(a, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.password)) })
        if (creating) OutlinedSecureTextField(b, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.repeat_password)) }, isError = b.text.isNotEmpty() && !same)
    }
}
