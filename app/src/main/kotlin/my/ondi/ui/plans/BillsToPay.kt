package my.ondi.ui.plans

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.bill.DueBill
import my.ondi.domain.model.Category
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.ui.common.LocalSnackbar
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.whenDue
import my.ondi.ui.theme.OndiTheme

/** @property due soonest first. */
data class ToPayState(val due: List<DueBill>, val categories: Map<Long, Category>, val today: LocalDate)

@HiltViewModel
class BillsToPayViewModel @Inject constructor(private val manager: BillManager, categories: CategoryRepository, clock: Clock) : ViewModel() {
    val state = combine(manager.observeToPay(), categories.observeAll()) { due, c -> ToPayState(due, c.associateBy { it.id }, AppTime.today(clock)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPaid(d: DueBill, paid: Boolean) = viewModelScope.launch { manager.setPaid(d.bill.id, d.month, paid) }
}

/** The bills to pay these days, for whoever didn't see the notification. Shows nothing when there are none. */
@Composable
fun BillsToPay(vm: BillsToPayViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val marked = stringResource(R.string.marked_paid)
    val undo = stringResource(R.string.undo)
    val s = state?.takeIf { it.due.isNotEmpty() } ?: return
    BillsToPayCard(s) { d ->
        vm.setPaid(d, true)
        scope.launch {
            if (snackbar.showSnackbar(marked, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.setPaid(d, false)
        }
    }
}

@Composable
fun BillsToPayCard(s: ToPayState, onPaid: (DueBill) -> Unit) {
    SectionCard(stringResource(R.string.bills_to_pay)) {
        s.due.forEach { d ->
            val color = s.categories[d.bill.categoryId]?.let { Color(it.colorArgb) } ?: MaterialTheme.colorScheme.outline
            BillLine(d.due.dayOfMonth, if (d.due > s.today) color else MaterialTheme.colorScheme.error, d.bill.name, d.bill.amountSen) {
                val due = d.whenDue(s.today, LocalResources.current, OndiTheme.dates)
                val button = @Composable { OutlinedButton(onClick = { onPaid(d) }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text(stringResource(R.string.paid)) } }
                if (LocalDensity.current.fontScale > 1.3f) {
                    Quiet(due)
                    button()
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Quiet(due, Modifier.weight(1f))
                        button()
                    }
                }
            }
        }
    }
}
