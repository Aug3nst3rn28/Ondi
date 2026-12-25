package my.ondi.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.capture.CaptureAccess
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.habit.Mood
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.Ondi
import my.ondi.ui.common.SectionCard

enum class Nudge {
    /** Detection was never turned on. */
    SET_UP,
    /** It's on, but Android isn't letting it read anything. */
    FIX,
}

@HiltViewModel
class CaptureNudgeViewModel @Inject constructor(private val settings: SettingsStore, private val access: CaptureAccess) : ViewModel() {
    private val hasAccess = MutableStateFlow(true)
    val nudge = combine(settings.settings, hasAccess) { s, allowed ->
        when {
            s.captureEnabled -> Nudge.FIX.takeIf { !allowed }
            else -> Nudge.SET_UP.takeIf { s.captureHint }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun refresh() { hasAccess.value = access.hasAccess() }
    fun hide() = viewModelScope.launch { settings.hideCaptureHint() }
}

/** Offers payment detection once, and says so when it stopped working. */
@Composable
fun CaptureNudge(onOpen: () -> Unit, vm: CaptureNudgeViewModel = hiltViewModel()) {
    val nudge by vm.nudge.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    nudge?.let { NudgeCard(it, onOpen) { vm.hide() } }
}

@Composable
fun NudgeCard(nudge: Nudge, onOpen: () -> Unit, onHide: () -> Unit) {
    val broken = nudge == Nudge.FIX
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Ondi(if (broken) Mood.WORRIED else Mood.READING, 72.dp)
            Text(stringResource(if (broken) R.string.nudge_broken_title else R.string.nudge_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(if (broken) R.string.nudge_broken_body else R.string.nudge_body))
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ChunkyButton(stringResource(if (broken) R.string.nudge_fix else R.string.nudge_set_up), onOpen)
            if (!broken) TextButton(onClick = onHide) { Text(stringResource(R.string.no_thanks)) }
        }
    }
}
