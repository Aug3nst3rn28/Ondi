package my.ondi.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.capture.PaymentAlerts
import my.ondi.domain.AppTime
import my.ondi.domain.capture.MatchStrength
import my.ondi.domain.card.CreditCard
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.usecase.ConfirmCapture
import my.ondi.domain.usecase.DuplicateHint
import my.ondi.domain.usecase.ObservePendingReviews
import my.ondi.domain.usecase.PendingReview
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.CARD_WIDTH
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.EmptyState
import my.ondi.ui.common.LocalSnackbar
import my.ondi.ui.common.PAGE_WIDTH
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.label
import my.ondi.ui.common.paidWith
import my.ondi.ui.theme.Dates
import my.ondi.ui.theme.OndiTheme

/** What the user settles on before adding it. */
data class Choice(val categoryId: Long, val method: PaymentMethod, val cardId: Long?)

@HiltViewModel
class ReviewViewModel @Inject constructor(
    observe: ObservePendingReviews,
    private val confirmCapture: ConfirmCapture,
    private val captures: CaptureRepository,
    private val alerts: PaymentAlerts,
    categories: CategoryRepository,
    cards: CardRepository,
) : ViewModel() {
    /** Alerts the user said are payments of their own. */
    private val apart = MutableStateFlow(emptySet<Long>())
    val items = observe(apart).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val categories = categories.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cards = cards.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val openChannel = Channel<Long>(Channel.BUFFERED)
    val openExpense = openChannel.receiveAsFlow()

    fun add(items: List<Pair<PendingReview, Choice>>, thenEdit: Boolean = false) = viewModelScope.launch {
        for ((r, choice) in items) {
            val id = confirmCapture(r, choice.categoryId, choice.method, choice.cardId)
            alerts.cancel(r.ids)
            if (thenEdit && id != null) openChannel.send(id)
        }
    }

    fun dismiss(ids: List<Long>) = viewModelScope.launch {
        captures.dismiss(ids)
        alerts.cancel(ids)
    }

    fun undo(ids: List<Long>) = viewModelScope.launch { captures.undoDismiss(ids) }
    fun split(ids: List<Long>) = apart.update { it + ids }
}

@Composable
fun ReviewScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, vm: ReviewViewModel = hiltViewModel()) {
    val items by vm.items.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val dismissed = stringResource(R.string.dismissed)
    val undo = stringResource(R.string.undo)
    // What the user changed on a card before adding it.
    val edited = remember { mutableStateMapOf<Long, Choice>() }
    fun choice(r: PendingReview) = edited[r.capture.id] ?: Choice(r.suggestedCategoryId, r.capture.paymentMethod, r.capture.cardId?.takeIf { id -> cards.any { it.id == id } })
    LaunchedEffect(Unit) { vm.openExpense.collect(onEdit) }

    SubScreen(stringResource(R.string.review_title), onBack) { padding ->
        val list = items ?: return@SubScreen
        if (list.isEmpty()) {
            EmptyState(Mood.PARTY, stringResource(R.string.all_caught_up), stringResource(R.string.all_caught_up_hint), Modifier.padding(padding))
            return@SubScreen
        }
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyVerticalStaggeredGrid(
                StaggeredGridCells.Adaptive(CARD_WIDTH), Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Anything that may be recorded already needs a look of its own.
                val clear = list.filter { it.duplicate == null }
                if (clear.size > 1) item(key = "all", span = StaggeredGridItemSpan.FullLine) {
                    Box { ChunkyButton(stringResource(R.string.add_all, clear.size), { vm.add(clear.map { it to choice(it) }) }) }
                }
                items(list, key = { it.capture.id }) { r ->
                    ReviewCard(
                        r, choice(r), cats, cards, onChoice = { edited[r.capture.id] = it }, onAdd = { edit -> vm.add(listOf(r to choice(r)), edit) }, onSplit = { vm.split(r.ids) },
                        onDismiss = {
                            vm.dismiss(r.ids)
                            scope.launch {
                                if (snackbar.showSnackbar(dismissed, undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.undo(r.ids)
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun time(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(AppTime.ZONE)
private fun ZonedDateTime.label(d: Dates) = "${format(d.dayShort)} ${format(d.time)}"

@Composable
private fun ReviewCard(
    r: PendingReview, choice: Choice, cats: List<Category>, cards: List<CreditCard>,
    onChoice: (Choice) -> Unit, onAdd: (thenEdit: Boolean) -> Unit, onSplit: () -> Unit, onDismiss: () -> Unit,
) {
    val c = r.capture
    var pickCategory by remember { mutableStateOf(false) }
    var pickPayment by remember { mutableStateOf(false) }
    val category = cats.firstOrNull { it.id == choice.categoryId }
    SectionCard {
        Text(Money.format(c.amountSen), style = MaterialTheme.typography.headlineMedium)
        Text(c.merchant ?: stringResource(R.string.no_merchant), style = MaterialTheme.typography.bodyLarge)
        Quiet(stringResource(R.string.and_then, c.appLabel, time(c.postedAt).label(OndiTheme.dates)))
        if (r.ids.size > 1) {
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Quiet(stringResource(R.string.alerts_joined, r.ids.size))
                TextButton(onClick = onSplit) { Text(stringResource(R.string.split_up)) }
            }
        }
        r.duplicate?.let { DuplicateNote(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = { pickCategory = true }, label = { Text(category?.let { "${it.icon}  ${it.label()}" } ?: stringResource(R.string.category)) },
                trailingIcon = { AppIcon(R.drawable.ic_edit, stringResource(R.string.change_category)) },
            )
            AssistChip(
                onClick = { pickPayment = true }, label = { Text(paidWith(choice.method, choice.cardId, cards, LocalResources.current)) },
                trailingIcon = { AppIcon(R.drawable.ic_edit, stringResource(R.string.change_payment)) },
            )
        }
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ChunkyButton(stringResource(R.string.add), { onAdd(false) })
            TextButton(onClick = { onAdd(true) }) { Text(stringResource(R.string.add_and_edit)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) }
        }
    }
    if (pickCategory) CategorySheet(cats, choice.categoryId, { onChoice(choice.copy(categoryId = it)) }, { pickCategory = false })
    if (pickPayment) PaymentSheet(choice.method, choice.cardId, cards, { m, card -> onChoice(choice.copy(method = m, cardId = card)) }, { pickPayment = false })
}

@Composable
private fun DuplicateNote(hint: DuplicateHint) {
    val e = hint.expense
    // Something Ondi added has a date but no real time.
    val at = time(e.occurredAt).let { if (e.source.automatic) it.format(OndiTheme.dates.dayShort) else it.label(OndiTheme.dates) }
    val what = stringResource(R.string.and_then, e.merchant.ifEmpty { stringResource(R.string.an_expense) }, at)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon(R.drawable.ic_warning, null)
        Text(stringResource(if (hint.strength == MatchStrength.LIKELY) R.string.probably_recorded else R.string.maybe_recorded, what), color = MaterialTheme.colorScheme.tertiary)
    }
}
