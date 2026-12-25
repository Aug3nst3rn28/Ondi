package my.ondi.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import my.ondi.R
import my.ondi.capture.CaptureAccess
import my.ondi.capture.InstalledApp
import my.ondi.capture.PaymentAlerts
import my.ondi.data.prefs.SettingsStore
import my.ondi.ui.Languages
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CARD_WIDTH
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.PAGE_WIDTH
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen

/** Where the check that everything works stands. */
enum class Trial { NOT_RUN, RUNNING, HEARD, NOT_HEARD }

data class CaptureState(
    val enabled: Boolean = false,
    val selected: Set<String> = emptySet(),
    val hasAccess: Boolean = false,
    val batteryExempt: Boolean = false,
    val canNotify: Boolean = false,
    val apps: List<InstalledApp> = emptyList(),
    val trial: Trial = Trial.NOT_RUN,
)

@HiltViewModel
class CaptureViewModel @Inject constructor(private val settings: SettingsStore, val access: CaptureAccess, private val alerts: PaymentAlerts) : ViewModel() {
    private val device = MutableStateFlow(CaptureState())
    val state = combine(settings.settings, device) { s, d -> d.copy(enabled = s.captureEnabled, selected = s.captureApps) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CaptureState())

    /** Called whenever the screen comes back, since access is granted in system settings. */
    fun refresh() = viewModelScope.launch {
        val apps = access.installedApps()
        device.update { it.copy(hasAccess = access.hasAccess(), batteryExempt = access.isBatteryExempt(), canNotify = alerts.allowed, apps = apps) }
    }

    /** The first time, the payment apps on this phone are ticked. */
    fun setEnabled(on: Boolean) = viewModelScope.launch {
        access.setServiceEnabled(on)
        settings.setCaptureEnabled(on, device.value.apps.filter { it.isKnown }.map { it.packageName }.toSet())
        refresh()
    }

    fun setApp(pkg: String, on: Boolean) = viewModelScope.launch { settings.setCaptureApp(pkg, on) }

    /** Having access doesn't mean the listener runs: some phones stop it. Only an alert that arrives proves that. */
    fun tryIt() = viewModelScope.launch {
        device.update { it.copy(trial = Trial.RUNNING) }
        access.reconnect()
        val before = access.testsHeard.value
        alerts.postTest()
        val heard = withTimeoutOrNull(PaymentAlerts.TEST_MS) { access.testsHeard.first { it != before } } != null
        device.update { it.copy(trial = if (heard) Trial.HEARD else Trial.NOT_HEARD) }
    }
}

@Composable
fun CaptureSetupScreen(onBack: () -> Unit, vm: CaptureViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var disclosure by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    SubScreen(stringResource(R.string.capture_title), onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyVerticalStaggeredGrid(
                StaggeredGridCells.Adaptive(CARD_WIDTH), Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    SectionCard {
                        InfoRow(
                            stringResource(R.string.capture_switch), subtitle = stringResource(R.string.capture_switch_hint),
                            trailing = { Switch(s.enabled, { on -> if (on) disclosure = true else vm.setEnabled(false) }) },
                        )
                        Quiet(stringResource(R.string.capture_why))
                    }
                }
                if (s.enabled) {
                    item {
                        SectionCard(stringResource(R.string.capture_step_access)) {
                            if (s.hasAccess) {
                                Text(stringResource(R.string.capture_allowed))
                            } else {
                                Text(stringResource(R.string.capture_allow))
                                Button(onClick = { vm.access.open(context, vm.access.accessSettings()) }) { Text(stringResource(R.string.open_access)) }
                                Quiet(stringResource(R.string.capture_restricted, menu(R.string.menu_app_info), menu(R.string.menu_restricted)))
                                OutlinedButton(onClick = { vm.access.open(context, vm.access.appInfo()) }) { Text(stringResource(R.string.open_app_info)) }
                            }
                        }
                    }
                    item(span = StaggeredGridItemSpan.FullLine) {
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.capture_step_apps), style = MaterialTheme.typography.titleLarge)
                            Quiet(stringResource(R.string.capture_apps_hint))
                        }
                    }
                    val shown = s.apps.filter { showAll || it.likelyPayment || it.packageName in s.selected }
                    items(shown, key = { it.packageName }) { app ->
                        InfoRow(
                            app.label, Modifier.padding(horizontal = 8.dp), subtitle = if (app.isSms) stringResource(R.string.capture_sms_hint) else null,
                            trailing = { Switch(app.packageName in s.selected, { vm.setApp(app.packageName, it) }) },
                        )
                    }
                    if (!showAll) item(span = StaggeredGridItemSpan.FullLine) { TextButton(onClick = { showAll = true }) { Text(stringResource(R.string.show_all_apps)) } }
                    item { SectionCard(stringResource(R.string.capture_step_battery)) { KeepRunning(s.batteryExempt) { vm.access.open(context, it ?: vm.access.appInfo()) } } }
                    item { TryIt(s, { vm.access.open(context, vm.access.alertSettings()) }, { vm.tryIt() }) }
                }
            }
        }
    }

    // Play's prominent disclosure: shown before access is requested, and consent is an explicit tap.
    if (disclosure) {
        val found = s.apps.filter { it.isKnown }.joinToString { it.label }
        Ask(
            stringResource(R.string.consent_title),
            listOfNotNull(
                stringResource(R.string.consent_what), if (found.isEmpty()) null else stringResource(R.string.consent_apps, found),
                stringResource(R.string.consent_scope), stringResource(R.string.consent_storage),
            ).joinToString("\n\n"),
            stringResource(R.string.agree),
            {
                disclosure = false
                vm.setEnabled(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            { disclosure = false }, dismiss = stringResource(R.string.no_thanks),
        )
    }
}

/** One of the phone's menus. On a phone set to another language than Ondi, the name it has there comes along: "App launch (应用启动管理)". */
@Composable
private fun menu(@StringRes name: Int): String {
    val context = LocalContext.current
    val here = stringResource(name)
    val there = remember(context, name) { Languages.phoneWords(context).getString(name) }
    return if (there == here) here else stringResource(R.string.in_brackets, here, there)
}

/** How to have the phone leave Ondi alone in the background. Every maker hides this somewhere else. [onOpen] without an intent opens App info. */
@Composable
fun KeepRunning(exempt: Boolean, onOpen: (Intent?) -> Unit) {
    val maker = Build.MANUFACTURER.lowercase()
    when {
        // Its own list decides there, whatever the battery setting says.
        maker == "huawei" || maker == "honor" -> {
            Text(stringResource(R.string.battery_huawei, menu(R.string.menu_settings), menu(R.string.menu_app_launch)))
            Button(onClick = { onOpen(Intent(Settings.ACTION_SETTINGS)) }) { Text(stringResource(R.string.open_settings)) }
        }
        exempt -> Text(stringResource(R.string.battery_ok))
        else -> {
            val samsung = maker == "samsung"
            val last = menu(if (samsung) R.string.menu_unrestricted else R.string.menu_autostart)
            Text(stringResource(if (samsung) R.string.battery_help else R.string.battery_other, menu(R.string.menu_app_info), menu(R.string.menu_battery), last))
            Button(onClick = { onOpen(null) }) { Text(stringResource(R.string.open_app_info)) }
            if (samsung) {
                Quiet(
                    stringResource(
                        R.string.battery_more, menu(R.string.menu_settings), menu(R.string.menu_battery), menu(R.string.menu_background_limits), menu(R.string.menu_never_sleeping),
                    ),
                )
            }
        }
    }
}

@Composable
private fun TryIt(s: CaptureState, onAllowAlerts: () -> Unit, onTry: () -> Unit) {
    SectionCard(stringResource(R.string.capture_step_test)) {
        if (!s.canNotify) {
            Text(stringResource(R.string.alerts_why))
            Button(onClick = onAllowAlerts) { Text(stringResource(R.string.alerts_allow)) }
            return@SectionCard
        }
        Text(stringResource(if (s.trial == Trial.HEARD) R.string.test_ok else if (s.trial == Trial.NOT_HEARD) R.string.test_failed else R.string.test_hint))
        Button(onClick = onTry, enabled = s.hasAccess && s.trial != Trial.RUNNING) { Text(stringResource(if (s.trial == Trial.RUNNING) R.string.test_running else R.string.test_run)) }
        // Hearing it doesn't mean that it was shown: Huawei, for one, leaves banners off for apps it doesn't know.
        if (s.trial == Trial.HEARD) {
            Quiet(stringResource(R.string.test_not_seen))
            OutlinedButton(onClick = onAllowAlerts) { Text(stringResource(R.string.alerts_settings)) }
        }
    }
}
