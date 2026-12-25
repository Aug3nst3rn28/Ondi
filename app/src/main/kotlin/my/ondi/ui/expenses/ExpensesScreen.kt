package my.ondi.ui.expenses

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.card.CreditCard
import my.ondi.domain.export.ExpenseExport
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.spentSen
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.BigTitle
import my.ondi.ui.common.CARD_WIDTH
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.DateDialog
import my.ondi.ui.common.EmojiDot
import my.ondi.ui.common.EmptyState
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.LocalSnackbar
import my.ondi.ui.common.OverflowMenu
import my.ondi.ui.common.PAGE_WIDTH
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.label
import my.ondi.ui.common.paidWith
import my.ondi.ui.theme.OndiTheme

data class FilterUi(
    val from: LocalDate? = null,
    /** Inclusive, as people read it. */
    val to: LocalDate? = null,
    val categoryId: Long? = null,
    val method: PaymentMethod? = null,
    val cardId: Long? = null,
    val query: String = "",
) {
    fun toDomain() = ExpenseFilter(from?.let(AppTime::startOfDay), to?.let { AppTime.startOfDay(it.plusDays(1)) }, categoryId, method, cardId, query)
}

data class ExpensesState(
    val days: List<Pair<LocalDate, List<Expense>>>, val count: Int, val totalSen: Long, val categories: Map<Long, Category>, val cards: List<CreditCard>,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExpensesViewModel @Inject constructor(
    private val expenses: ExpenseRepository,
    categories: CategoryRepository,
    cards: CardRepository,
    private val clock: Clock,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val filter = MutableStateFlow(FilterUi())
    private val exportedChannel = Channel<Int?>(Channel.BUFFERED)
    /** How many expenses were written, or null when the file couldn't be. */
    val exported = exportedChannel.receiveAsFlow()

    val state = combine(filter.flatMapLatest { expenses.observe(it.toDomain()) }, categories.observeAll(), cards.observeAll()) { list, c, k ->
        ExpensesState(list.groupBy { AppTime.dateOf(it.occurredAt) }.toList(), list.count { it.spentSen > 0 }, list.spentSen, c.associateBy { it.id }, k)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val today: LocalDate get() = AppTime.today(clock)
    private var started = false

    /** Applies the drill-down from another screen once; later changes belong to the user. */
    fun start(with: FilterUi) {
        if (!started) filter.value = with
        started = true
    }

    fun change(f: (FilterUi) -> FilterUi) = filter.update(f)

    /** Writes what is on screen, with names in the language on screen. */
    fun export(uri: Uri, csv: Boolean, words: Resources) = viewModelScope.launch {
        val s = state.value ?: return@launch
        val list = s.days.flatMap { it.second }
        val category = { id: Long -> s.categories[id]?.label(words).orEmpty() }
        val result = try {
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                out.bufferedWriter().use { w ->
                    if (csv) ExpenseExport.writeCsv(w, list, category) { it.paidWith(s.cards, words) }
                    else ExpenseExport.writeJson(w, list, clock.millis(), category) { id -> s.cards.firstOrNull { it.id == id }?.name }
                }
            }
            list.size
        } catch (_: IOException) {
            null
        }
        exportedChannel.send(result)
    }
}

private enum class Sheet { CATEGORY, METHOD, FROM, TO }

@Composable
fun ExpensesScreen(startWith: FilterUi, onOpen: (Long) -> Unit, vm: ExpensesViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.start(startWith) }
    val f by vm.filter.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val words = LocalResources.current
    val dates = OndiTheme.dates
    LaunchedEffect(words) {
        vm.exported.collect { n -> snackbar.showSnackbar(if (n == null) words.getString(R.string.export_failed) else words.getQuantityString(R.plurals.exported, n, n)) }
    }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { vm.export(it, true, words) } }
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { vm.export(it, false, words) } }
    val s = state
    val cats = s?.categories.orEmpty()
    val cards = s?.cards.orEmpty()

    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(CARD_WIDTH), Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalItemSpacing = 12.dp, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "top", span = StaggeredGridItemSpan.FullLine) {
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        BigTitle(stringResource(R.string.expenses_title), Modifier.weight(1f))
                        OverflowMenu(
                            listOf(
                                stringResource(R.string.export_csv) to { csv.launch("expenses-${vm.today}.csv") },
                                stringResource(R.string.export_json) to { json.launch("expenses-${vm.today}.json") },
                            ),
                        )
                    }
                    OutlinedTextField(
                        value = f.query, onValueChange = { q -> vm.change { it.copy(query = q) } },
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        leadingIcon = { AppIcon(R.drawable.ic_search, null) },
                        singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    )
                    FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (f != FilterUi(query = f.query)) FilterChip(false, { vm.change { FilterUi(query = it.query) } }, { Text(stringResource(R.string.clear)) })
                        FilterChip(f.from != null, { sheet = Sheet.FROM }, { Text(f.from?.let { stringResource(R.string.from_day, it.format(dates.dayShort)) } ?: stringResource(R.string.from)) })
                        FilterChip(f.to != null, { sheet = Sheet.TO }, { Text(f.to?.let { stringResource(R.string.to_day, it.format(dates.dayShort)) } ?: stringResource(R.string.to)) })
                        FilterChip(f.categoryId != null, { sheet = Sheet.CATEGORY }, { Text(cats[f.categoryId]?.label() ?: stringResource(R.string.category)) })
                        FilterChip(f.method != null, { sheet = Sheet.METHOD }, { Text(f.method?.let { paidWith(it, f.cardId, cards, words) } ?: stringResource(R.string.payment)) })
                    }
                    if (s != null && s.count > 0) Quiet(pluralStringResource(R.plurals.expense_count, s.count, s.count, Money.format(s.totalSen)), Modifier.padding(start = 8.dp, top = 4.dp))
                }
            }
            if (s != null) {
                if (s.days.isEmpty()) {
                    item(key = "empty", span = StaggeredGridItemSpan.FullLine) { EmptyState(Mood.SLEEPY, stringResource(R.string.no_expenses), stringResource(R.string.no_expenses_hint)) }
                }
                items(s.days, key = { "${it.first}" }) { (day, list) -> DayCard(day, list, cats, cards, onOpen) }
                item(key = "kept", span = StaggeredGridItemSpan.FullLine) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Quiet(stringResource(R.string.only_months_kept, Retention.MONTHS)) }
                }
            }
        }
    }
    val earliest = Retention.oldestDay(vm.today)
    when (sheet) {
        Sheet.CATEGORY -> CategorySheet(cats.values.toList(), f.categoryId, { id -> vm.change { it.copy(categoryId = id) } }, { sheet = null }, canAdd = false)
        Sheet.METHOD -> PaymentSheet(f.method, f.cardId, cards, { m, card -> vm.change { it.copy(method = m, cardId = card) } }, { sheet = null }, filtering = true)
        Sheet.FROM -> DateDialog(f.from ?: vm.today.withDayOfMonth(1), { d -> vm.change { it.copy(from = d, to = it.to?.takeIf { t -> t >= d }) } }, { sheet = null }, earliest)
        Sheet.TO -> DateDialog(f.to ?: vm.today, { d -> vm.change { it.copy(to = d, from = it.from?.takeIf { x -> x <= d }) } }, { sheet = null }, earliest)
        null -> Unit
    }
}

@Composable
private fun DayCard(day: LocalDate, list: List<Expense>, cats: Map<Long, Category>, cards: List<CreditCard>, onOpen: (Long) -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(day.format(OndiTheme.dates.day), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(Money.format(list.spentSen), style = MaterialTheme.typography.titleSmall)
            }
            list.forEach { e -> ExpenseRow(e, cats[e.categoryId], cards) { onOpen(e.id) } }
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, c: Category?, cards: List<CreditCard>, onClick: () -> Unit) {
    if (e.isCardBill) {
        InfoRow(
            title = e.merchant.ifEmpty { stringResource(R.string.card_bill) },
            subtitle = "${if (e.spentSen > 0) stringResource(R.string.counted_part, Money.format(e.spentSen)) else stringResource(R.string.not_counted)} · ${e.paidWith(cards, LocalResources.current)}",
            onClick = onClick, leading = { EmojiDot("💳", 0) }, amount = Money.format(e.amountSen),
        )
        return
    }
    InfoRow(
        title = e.merchant.ifEmpty { c?.label() ?: stringResource(R.string.expense) },
        subtitle = listOfNotNull(
            if (e.merchant.isEmpty()) null else c?.label(), e.paidWith(cards, LocalResources.current), e.tags.joinToString(" ") { "#$it" }.ifEmpty { null },
        ).joinToString(" · "),
        onClick = onClick,
        leading = { EmojiDot(c?.icon ?: "📦", c?.colorArgb ?: 0) },
        amount = Money.format(e.amountSen),
    )
}
