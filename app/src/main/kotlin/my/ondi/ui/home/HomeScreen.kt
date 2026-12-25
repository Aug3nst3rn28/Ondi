package my.ondi.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import my.ondi.BuildConfig
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.SampleData
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.analytics.MonthPoint
import my.ondi.domain.analytics.MonthSummary
import my.ondi.domain.habit.Cheers
import my.ondi.domain.habit.Habit
import my.ondi.domain.habit.HabitLog
import my.ondi.domain.habit.Habits
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.money.Money
import my.ondi.domain.repository.BudgetRepository
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.HabitRepository
import my.ondi.domain.usecase.CardView
import my.ondi.domain.usecase.ObserveCards
import my.ondi.domain.usecase.ObserveMonthSummary
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.ButtonLook
import my.ondi.ui.common.CardSwatch
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.EmojiDot
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.HeroCard
import my.ondi.ui.common.Meter
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.TabPage
import my.ondi.ui.common.Tiles
import my.ondi.ui.common.label
import my.ondi.ui.common.percent
import my.ondi.ui.common.text
import my.ondi.ui.plans.BillsToPay
import my.ondi.ui.theme.OndiTheme

data class HomeState(
    val summary: MonthSummary, val categories: Map<Long, Category>, val pending: Int, val habit: Habit, val cards: List<CardView>,
    val isCurrentMonth: Boolean, val hasEarlier: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    observeSummary: ObserveMonthSummary,
    observeCards: ObserveCards,
    categories: CategoryRepository,
    captures: CaptureRepository,
    private val habits: HabitRepository,
    private val budgets: BudgetRepository,
    private val clock: Clock,
) : ViewModel() {
    private val months get() = Retention.fullMonths(AppTime.today(clock))
    private val month = MutableStateFlow(months.last())

    val state = combine(
        month.flatMapLatest { observeSummary(it) }, categories.observeAll(), captures.observePending(), habits.observe(), observeCards(),
    ) { s, c, p, log, cards ->
        HomeState(s, c.associateBy { it.id }, p.size, Habits.of(AppTime.today(clock), log), cards, s.month == months.last(), s.month > months.first())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun shiftMonth(by: Long) { month.value = month.value.plusMonths(by).coerceIn(months.first(), months.last()) }
    fun setBudget(sen: Long?) = viewModelScope.launch { budgets.set(month.value, sen) }
    fun setNoSpend(day: LocalDate, on: Boolean) = viewModelScope.launch { habits.setNoSpend(day, on) }
}

/** Where a tap on the home screen can lead. */
class HomeLinks(
    val review: () -> Unit = {}, val scan: () -> Unit = {}, val category: (Long, YearMonth) -> Unit = { _, _ -> }, val method: (String, YearMonth) -> Unit = { _, _ -> },
    val card: (Long) -> Unit = {}, val addFor: (LocalDate) -> Unit = {}, val capture: () -> Unit = {}, val monthly: () -> Unit = {},
)

@Composable
fun HomeScreen(links: HomeLinks, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    state?.let { HomeContent(it, vm::shiftMonth, { sen -> vm.setBudget(sen) }, { d, on -> vm.setNoSpend(d, on) }, links) { BillsToPay(); if (BuildConfig.CAPTURE) CaptureNudge(links.capture) } }
}

@Composable
fun HomeContent(
    state: HomeState, onShiftMonth: (Long) -> Unit, onBudget: (Long?) -> Unit, onNoSpend: (LocalDate, Boolean) -> Unit, links: HomeLinks,
    /** What there is to do today. */
    toDo: @Composable () -> Unit = {},
) {
    val s = state.summary
    var editBudget by remember { mutableStateOf(false) }
    TabPage(
        s.month.format(OndiTheme.dates.month),
        trailing = {
            IconButton(onClick = { onShiftMonth(-1) }, enabled = state.hasEarlier) { AppIcon(R.drawable.ic_chevron_left, stringResource(R.string.previous_month)) }
            IconButton(onClick = { onShiftMonth(1) }, enabled = !state.isCurrentMonth) { AppIcon(R.drawable.ic_chevron_right, stringResource(R.string.next_month)) }
        },
        above = { if (state.pending > 0) PendingBanner(state.pending, links.review) },
    ) {
        SpendCard(state, onEditBudget = { editBudget = true }, onScan = links.scan)
        if (state.isCurrentMonth) toDo()
        if (state.isCurrentMonth) TrayCard(state.habit, onNoSpend, links.addFor)
        if (state.isCurrentMonth && state.cards.isNotEmpty()) CashbackCard(state.cards, links.card)
        if (s.spentSen > 0L) {
            SectionCard(stringResource(R.string.where_it_went)) {
                s.byCategory.forEach { share ->
                    val c = state.categories[share.key]
                    BarRow(c?.icon ?: "📦", c?.label() ?: stringResource(R.string.unknown), share.amountSen, share.fraction, Color(c?.colorArgb ?: 0xFF8A94A3.toInt())) { links.category(share.key, s.month) }
                }
            }
            SectionCard(stringResource(R.string.how_you_paid)) {
                s.byPayment.forEach { share -> BarRow(null, share.key.label(), share.amountSen, share.fraction, MaterialTheme.colorScheme.primary) { links.method(share.key.name, s.month) } }
            }
        }
        if (s.committedSen > 0) CommitmentCard(s, links.monthly)
        if (s.trend.any { it.amountSen > 0 }) TrendCard(s, state.isCurrentMonth)
    }
    if (editBudget) BudgetDialog(s.budgetSen, onSave = { onBudget(it); editBudget = false }, onDismiss = { editBudget = false })
}

@Composable
private fun PendingBanner(count: Int, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            AppIcon(R.drawable.ic_notifications_active, null)
            Column(Modifier.weight(1f)) {
                Text(pluralStringResource(R.plurals.payments_to_review, count, count), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.not_counted_yet), style = MaterialTheme.typography.bodyMedium)
            }
            AppIcon(R.drawable.ic_chevron_right, null)
        }
    }
}

@Composable
private fun SpendCard(state: HomeState, onEditBudget: () -> Unit, onScan: () -> Unit) {
    val s = state.summary
    val cheer = Cheers.forHome(s, state.habit, state.isCurrentMonth)
    HeroCard(
        OndiTheme.colors.hero, OndiTheme.colors.onHero, cheer.line.text(LocalResources.current, OndiTheme.dates), cheer.mood,
        stringResource(if (state.isCurrentMonth) R.string.spent_so_far else R.string.spent), Money.format(s.spentSen),
    ) {
        val budget = s.budgetSen
        val used = s.budgetFraction
        if (budget != null && used != null) {
            val over = s.spentSen > budget
            Meter(used, if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, height = 14.dp, description = stringResource(R.string.budget_used, percent(used)))
            // The words carry the state too, so it never depends on colour alone.
            Text(
                if (over) stringResource(R.string.over_budget_by, Money.format(s.spentSen - budget)) else stringResource(R.string.budget_left, Money.format(budget - s.spentSen), Money.format(budget)),
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium,
            )
            s.perDayLeftSen?.takeIf { it > 0 }?.let {
                Quiet(
                    if (s.stillDueSen > 0) stringResource(R.string.per_day_left_after, Money.format(it), Money.format(s.stillDueSen))
                    else stringResource(R.string.per_day_left, Money.format(it)),
                )
            }
        }
        Tiles(minWidth = 124.dp, Modifier.padding(top = 8.dp)) {
            ChunkyButton(stringResource(R.string.scan_receipt), onScan)
            ChunkyButton(stringResource(if (budget == null) R.string.set_budget else R.string.edit_budget), onEditBudget, look = ButtonLook.QUIET)
        }
    }
}

/** This month's cashback on each card, and the one thing to know about it today. */
@Composable
private fun CashbackCard(cards: List<CardView>, onCard: (Long) -> Unit) {
    val words = LocalResources.current
    val dates = OndiTheme.dates
    SectionCard(stringResource(R.string.card_cashback)) {
        cards.forEach { (card, p, advice) ->
            Column(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onCard(card.id) }.padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardSwatch(card.colorArgb)
                    Text(card.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(Money.format(if (p.isUnlocked) p.nowSen else p.unlockedSen), fontWeight = FontWeight.Bold)
                }
                // Until the minimum is reached that is what counts. After that, the limits are.
                val max = p.maxSen
                if (!p.isUnlocked) Meter(p.spentSen.toFloat() / card.minSpendSen, OndiTheme.colors.kaya)
                else if (max != null && max > 0) Meter(p.unlockedSen.toFloat() / max, MaterialTheme.colorScheme.primary)
                Quiet(advice.tip.text(words, dates))
            }
        }
    }
}

/** The colour belongs to the category everywhere in the app. The name and amount are always written out next to it. */
@Composable
private fun BarRow(icon: String?, label: String, sen: Long, fraction: Float, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) EmojiDot(icon, color.toArgb())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // Side by side while both fit. Otherwise the amount takes the next line instead of breaking the name.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, Modifier.padding(end = 10.dp))
                Text(Money.format(sen), fontWeight = FontWeight.Bold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Meter(fraction, color, Modifier.weight(1f))
                Text(percent(fraction), Modifier.widthIn(min = 36.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun CommitmentCard(s: MonthSummary, onOpen: () -> Unit) {
    SectionCard(stringResource(R.string.fixed_this_month)) {
        val ratio = s.commitmentRatio ?: 0f
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            Text(Money.format(s.committedSen), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            AppIcon(R.drawable.ic_chevron_right, stringResource(R.string.monthly_title))
        }
        Meter(ratio, OndiTheme.colors.lapis)
        Text(stringResource(if ((s.budgetSen ?: 0) > 0) R.string.share_of_budget else R.string.share_of_spending, percent(ratio)))
        if (s.stillDueSen > 0) Quiet(stringResource(R.string.still_to_come, Money.format(s.stillDueSen)))
    }
}

/** Every month that is kept, with the one on screen picked. Tap a bar to read its exact amount. */
@Composable
private fun TrendCard(s: MonthSummary, running: Boolean) {
    val points = s.trend
    var picked by remember(s.month, points.size) { mutableIntStateOf(points.indexOfFirst { it.month == s.month }.coerceAtLeast(0)) }
    val max = points.maxOf { it.amountSen }.coerceAtLeast(1)
    val p = points[picked.coerceIn(points.indices)]
    SectionCard(stringResource(R.string.last_months, points.size)) {
        Text(stringResource(R.string.pair, p.month.format(OndiTheme.dates.month), Money.format(p.amountSen)), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            points.forEachIndexed { i, pt -> TrendBar(pt, max, i == picked, Modifier.weight(1f)) { picked = i } }
        }
        s.changeVsPrevious?.let { change ->
            val more = change > 0.005f
            val less = change < -0.005f
            val id = when {
                running -> if (more) R.string.trend_more_days else if (less) R.string.trend_less_days else R.string.trend_same_days
                else -> if (more) R.string.trend_more_month else if (less) R.string.trend_less_month else R.string.trend_same_month
            }
            Quiet(if (more || less) stringResource(id, percent(abs(change))) else stringResource(id))
        }
    }
}

@Composable
private fun TrendBar(p: MonthPoint, max: Long, picked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val says = stringResource(R.string.and_then, p.month.format(OndiTheme.dates.month), Money.format(p.amountSen))
    Column(
        modifier.fillMaxHeight().clip(MaterialTheme.shapes.small).clickable(onClick = onClick).semantics { contentDescription = says },
        verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier.widthIn(max = 80.dp).fillMaxWidth(0.7f).fillMaxHeight((p.amountSen.toFloat() / max).coerceAtLeast(0.03f)).background(
                    if (picked) OndiTheme.colors.bar else OndiTheme.colors.barSoft,
                    RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
                ),
            )
        }
        Text(p.month.format(OndiTheme.dates.monthShort), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun BudgetDialog(current: Long?, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current?.let { Money.toPlain(it) }.orEmpty()) }
    val sen = Money.parse(text)
    FormDialog(
        stringResource(R.string.monthly_budget), stringResource(R.string.save), { onSave(sen) }, onDismiss, enabled = sen != null && sen > 0,
        extra = { if (current != null) TextButton(onClick = { onSave(null) }) { Text(stringResource(R.string.remove)) } },
    ) {
        Text(stringResource(R.string.budget_applies))
        AmountField(text, { text = it }, stringResource(R.string.budget))
    }
}

@Preview(name = "Phone", showBackground = true, widthDp = 360, heightDp = 1700)
@Preview(name = "Phone, Malay", showBackground = true, widthDp = 360, heightDp = 1700, locale = "ms")
@Preview(name = "Phone, Chinese", showBackground = true, widthDp = 360, heightDp = 1700, locale = "zh")
@Preview(name = "Small phone, large text", showBackground = true, widthDp = 320, heightDp = 2200, fontScale = 1.5f)
@Preview(name = "Phone on its side", showBackground = true, widthDp = 800, heightDp = 360)
@Preview(name = "Tablet", showBackground = true, widthDp = 1200, heightDp = 1100)
@Composable
private fun HomePreview() = PreviewWithSampleData(false)

@Preview(showBackground = true, widthDp = 360, heightDp = 1700)
@Composable
private fun HomePreviewDark() = PreviewWithSampleData(true)

@Composable
private fun PreviewWithSampleData(dark: Boolean) {
    val today = LocalDate.of(2026, 12, 24)
    val cats = DefaultCategories.all.mapIndexed { i, c -> c.copy(id = i + 1L) }
    val id = { name: String -> cats.first { it.name == name }.id }
    val summary = Analytics.monthSummary(
        YearMonth.from(today), today, SampleData.expenses(today, categoryId = id), SampleData.BUDGET_SEN,
        SampleData.plans(today, id).map { it to emptyList() }, SampleData.bills(today, id),
    )
    val habit = Habits.of(today, HabitLog(spending = (1L..3L).map { today.minusDays(it) }.toSet()))
    OndiTheme(dark) {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) {
            HomeContent(HomeState(summary, cats.associateBy { it.id }, 2, habit, emptyList(), isCurrentMonth = true, hasEarlier = true), {}, {}, { _, _ -> }, HomeLinks())
        }
    }
}
