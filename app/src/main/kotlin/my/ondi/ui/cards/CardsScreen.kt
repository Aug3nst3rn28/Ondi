package my.ondi.ui.cards

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.card.CardGoal
import my.ondi.domain.card.CardGoals
import my.ondi.domain.card.CardMonth
import my.ondi.domain.card.CardPreset
import my.ondi.domain.card.CashbackRule
import my.ondi.domain.card.GoalPart
import my.ondi.domain.card.PayDays
import my.ondi.domain.card.Reload
import my.ondi.domain.card.RuleProgress
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.usecase.CardView
import my.ondi.domain.usecase.ObserveCards
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CardSwatch
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.DateDialog
import my.ondi.ui.common.EmojiDot
import my.ondi.ui.common.EmptyState
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.HeroCard
import my.ondi.ui.common.Meter
import my.ondi.ui.common.OverflowMenu
import my.ondi.ui.common.PickerRow
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.TabPage
import my.ondi.ui.common.Tiles
import my.ondi.ui.common.label
import my.ondi.ui.common.percent
import my.ondi.ui.common.text
import my.ondi.ui.theme.Dates
import my.ondi.ui.theme.OndiTheme

data class CardsState(val cards: List<CardView>, val shown: CardView?, val back: Int, val categories: Map<Long, Category>)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CardsViewModel @Inject constructor(observe: ObserveCards, categories: CategoryRepository, private val repo: CardRepository, private val clock: Clock) : ViewModel() {
    /** How many months ago the month on screen is. */
    private val back = MutableStateFlow(0)
    private val chosen = MutableStateFlow<Long?>(null)

    val state = combine(back.flatMapLatest { b -> observe(b).map { b to it } }, chosen, categories.observeAll()) { (b, list), id, c ->
        CardsState(list, list.firstOrNull { it.card.id == id } ?: list.firstOrNull(), b, c.associateBy { it.id })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val today: LocalDate get() = AppTime.today(clock)
    fun choose(id: Long) { chosen.value = id }
    fun shiftMonth(by: Int) = back.update { (it - by).coerceIn(0, ObserveCards.MAX_BACK) }
    fun delete(id: Long) = viewModelScope.launch { repo.delete(id) }
    fun addReload(r: Reload) = viewModelScope.launch { repo.addReload(r) }
    fun removeReload(id: Long) = viewModelScope.launch { repo.deleteReload(id) }
}

/** The month as the bank counts it: "December 2026", or "15 Dec to 14 Jan" when it follows the statement. */
private fun CardMonth.label(dates: Dates, range: (String, String) -> String): String =
    if (isCalendarMonth) YearMonth.from(first).format(dates.month) else range(first.format(dates.dayShort), last.format(dates.dayShort))

/** [cardId] is the card to open on, when the user came from one. */
@Composable
fun CardsScreen(cardId: Long?, onEdit: (Long) -> Unit, onPayments: (Long, CardMonth) -> Unit, vm: CardsViewModel = hiltViewModel()) {
    LaunchedEffect(cardId) { cardId?.let(vm::choose) }
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state ?: return
    val v = s.shown
    var deleting by remember { mutableStateOf(false) }
    var reloading by remember { mutableStateOf(false) }

    TabPage(
        stringResource(R.string.cards_title),
        above = {
            if (v == null) {
                EmptyState(Mood.HAPPY, stringResource(R.string.no_cards), stringResource(R.string.no_cards_hint)) { ChunkyButton(stringResource(R.string.add_card), { onEdit(0) }) }
            }
            if (v != null && s.cards.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    s.cards.forEach { (card) -> FilterChip(card.id == v.card.id, { vm.choose(card.id) }, { Text(card.name) }, leadingIcon = { CardSwatch(card.colorArgb) }) }
                }
            }
        },
    ) {
        if (v == null) return@TabPage
        CashbackHero(v, s.back, vm::shiftMonth, { onEdit(v.card.id) }, { deleting = true })
        if (v.card.minSpendSen > 0) MinimumCard(v) { onPayments(v.card.id, v.progress.month) }
        TypesCard(v, s.categories)
        CardGoals.of(v.card)?.let { GoalsCard(it, v.card.yearlyFeeSen, s.categories) }
        ReloadsCard(v, { reloading = true }, vm::removeReload)
        NotesCard(v)
    }

    if (v != null && deleting) {
        Ask(
            stringResource(R.string.delete_named, v.card.name), stringResource(R.string.delete_card_body), stringResource(R.string.delete),
            { deleting = false; vm.delete(v.card.id) }, { deleting = false }, danger = true,
        )
    }
    if (v != null && reloading) {
        // A month that is over still takes a forgotten reload, on its last day unless another is picked.
        ReloadDialog(minOf(vm.today, v.progress.month.last), v.progress.month.first, { day, sen -> reloading = false; vm.addReload(Reload(0, v.card.id, day, sen)) }) { reloading = false }
    }
}

@Composable
private fun CashbackHero(v: CardView, back: Int, onShift: (Int) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val (card, p, advice) = v
    val words = LocalResources.current
    val dates = OndiTheme.dates
    val waiting = !p.isUnlocked && p.daysLeft > 0
    HeroCard(
        Color(card.colorArgb), Color.White, advice.tip.text(words, dates), advice.mood,
        stringResource(if (p.daysLeft == 0) R.string.cashback_that_month else if (waiting) R.string.cashback_waiting else R.string.cashback_so_far),
        Money.format(if (waiting) p.unlockedSen else p.nowSen),
        top = {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(card.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    OverflowMenu(listOf(stringResource(R.string.edit_card) to onEdit, stringResource(R.string.delete_card) to onDelete))
                }
                Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.month.label(dates) { a, b -> words.getString(R.string.range, a, b) }, Modifier.weight(1f))
                    IconButton(onClick = { onShift(-1) }, enabled = back < ObserveCards.MAX_BACK) { AppIcon(R.drawable.ic_chevron_left, stringResource(R.string.previous_month)) }
                    IconButton(onClick = { onShift(1) }, enabled = back > 0) { AppIcon(R.drawable.ic_chevron_right, stringResource(R.string.next_month)) }
                }
            }
        },
    ) {
        val max = p.maxSen ?: return@HeroCard
        val share = p.unlockedSen.toFloat() / max.coerceAtLeast(1)
        Meter(share, MaterialTheme.colorScheme.primary, height = 14.dp)
        Text(if (p.isFull) stringResource(R.string.every_limit_reached) else stringResource(R.string.cashback_of, Money.format(max)), style = MaterialTheme.typography.titleMedium)
    }
}

/** The number everything else depends on. */
@Composable
private fun MinimumCard(v: CardView, onPayments: () -> Unit) {
    val (card, p) = v
    SectionCard(stringResource(R.string.minimum_spend)) {
        Text(stringResource(R.string.part_of, Money.format(p.spentSen), Money.format(card.minSpendSen)), style = MaterialTheme.typography.titleMedium)
        Meter(p.spentSen.toFloat() / card.minSpendSen, if (p.isUnlocked) MaterialTheme.colorScheme.primary else OndiTheme.colors.kaya, height = 14.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            when {
                p.isUnlocked -> Text(stringResource(R.string.minimum_reached))
                p.daysLeft == 0 -> Text(stringResource(R.string.minimum_missed, Money.format(p.minLeftSen)))
                else -> {
                    Text(stringResource(R.string.minimum_left, Money.format(p.minLeftSen), p.month.last.format(OndiTheme.dates.dayShort), Money.format((p.minLeftSen + p.daysLeft - 1) / p.daysLeft)))
                    val cap = card.lowCapSen
                    Quiet(
                        when {
                            card.lowBps == 0 -> stringResource(R.string.low_rate_none)
                            cap == null -> stringResource(R.string.low_rate, percent(card.lowBps))
                            else -> stringResource(R.string.low_rate_limit, percent(card.lowBps), Money.format(cap))
                        },
                    )
                }
            }
        }
        if (p.spentSen > 0) OutlinedButton(onClick = onPayments) { Text(stringResource(R.string.see_payments)) }
    }
}

/** A line looks like the category it is about, and online spending like a phone. */
private fun CashbackRule.look(categories: Map<Long, Category>): Pair<String, Int> =
    categoryIds.firstNotNullOfOrNull { categories[it] }?.let { it.icon to it.colorArgb } ?: ("📱" to 0xFF7A6BF2.toInt())

private val OTHER_LOOK = "💳" to 0xFF8A94A3.toInt()

@Composable
private fun TypesCard(v: CardView, categories: Map<Long, Category>) {
    val (card, p) = v
    SectionCard(stringResource(R.string.cashback_by_type)) {
        p.rules.forEach { r ->
            val (icon, color) = r.rule.look(categories)
            val cap = r.rule.capSen
            TypeRow(icon, color, r.rule.label(), if (cap == null) Money.format(r.earnedSen) else stringResource(R.string.part_of, Money.format(r.earnedSen), Money.format(cap))) {
                if (cap != null && cap > 0) Meter(r.earnedSen.toFloat() / cap, Color(color))
                Quiet(
                    if (r.rule.weekdayBps == r.rule.weekendBps) stringResource(R.string.rate_any_day, percent(r.rule.weekendBps))
                    else stringResource(R.string.rate_by_day, percent(r.rule.weekendBps), percent(r.rule.weekdayBps)),
                )
                toGo(r, monthIsOver = p.daysLeft == 0)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
            }
        }
        val otherCap = card.otherCapSen
        TypeRow(OTHER_LOOK.first, OTHER_LOOK.second, stringResource(R.string.everything_else), Money.format(p.otherEarnedSen)) {
            Quiet(if (otherCap == null) stringResource(R.string.no_limit, percent(card.otherBps)) else stringResource(R.string.up_to, percent(card.otherBps), Money.format(otherCap)))
        }
    }
}

@Composable
private fun toGo(r: RuleProgress, monthIsOver: Boolean): String? {
    val more = r.toSpendSen
    return when {
        r.isFull -> stringResource(R.string.line_full)
        monthIsOver || !r.hasLimit -> null
        r.bestDaysGone -> stringResource(R.string.line_best_gone, percent(r.rule.bestBps), percent(r.bpsLeft))
        more == null -> null
        r.daysLeft == PayDays.WEEKENDS -> stringResource(R.string.line_left_weekend, Money.format(more))
        r.daysLeft == PayDays.WEEKDAYS -> stringResource(R.string.line_left_weekday, Money.format(more))
        else -> stringResource(R.string.line_left, Money.format(more))
    }
}

@Composable
private fun TypeRow(icon: String, color: Int, name: String, amount: String, details: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        EmojiDot(icon, color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // The amount goes below a long name instead of squeezing it.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(name, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleMedium)
                Text(amount, fontWeight = FontWeight.Bold)
            }
            details()
        }
    }
}

/** Two ways to use the card: where it pays best for what is spent, and everything it can pay. Each says how much to spend where. */
@Composable
private fun GoalsCard(goals: CardGoals, yearlyFeeSen: Long, categories: Map<Long, Category>) {
    var everything by rememberSaveable { mutableStateOf(false) }
    val goal = if (everything) goals.maximum else goals.best
    SectionCard(stringResource(R.string.monthly_targets), Modifier.animateContentSize()) {
        Tiles(minWidth = 128.dp) {
            if (goals.areSame) {
                GoalTile(stringResource(R.string.target_every_limit), goals.best, true) {}
            } else {
                GoalTile(stringResource(R.string.target_best), goals.best, !everything) { everything = false }
                GoalTile(stringResource(R.string.target_every_limit), goals.maximum, everything) { everything = true }
            }
        }
        goal.parts.forEach { part ->
            val (icon, color) = part.rule?.look(categories) ?: OTHER_LOOK
            TypeRow(icon, color, part.label(), Money.format(part.spendSen)) { Quiet(stringResource(R.string.target_back, Money.format(part.earnSen))) }
        }
        HorizontalDivider()
        if (yearlyFeeSen > 0) Text(stringResource(R.string.after_yearly_fee, Money.format(yearlyFeeSen), Money.format(goal.earnSen - (yearlyFeeSen + 6) / 12)))
        Quiet(stringResource(R.string.target_caution))
    }
}

@Composable
private fun GoalPart.label(): String {
    val r = rule ?: return stringResource(R.string.everything_else)
    return when {
        r.weekendBps > r.weekdayBps -> stringResource(R.string.on_weekends, r.label())
        r.weekendBps < r.weekdayBps -> stringResource(R.string.on_weekdays, r.label())
        else -> r.label()
    }
}

@Composable
private fun GoalTile(name: String, goal: CardGoal, selected: Boolean, onClick: () -> Unit) {
    val m = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.clip(shape).background(if (selected) m.primaryContainer else m.surfaceContainerLow).border(2.dp, if (selected) m.primary else m.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val ink = if (selected) m.onPrimaryContainer else m.onSurface
        Text(name, color = ink, style = MaterialTheme.typography.labelLarge)
        Text(Money.format(goal.earnSen), color = ink, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.target_spend, Money.format(goal.spendSen), percent(roundedToTenth(goal.returnBps))), color = ink, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 5.56% reads as 5.6%. */
private fun roundedToTenth(bps: Int) = (bps + 5) / 10 * 10

@Composable
private fun ReloadsCard(v: CardView, onAdd: () -> Unit, onRemove: (Long) -> Unit) {
    SectionCard(stringResource(R.string.ewallet_reloads)) {
        Quiet(stringResource(R.string.reloads_hint))
        v.reloads.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.day.format(OndiTheme.dates.day), Modifier.weight(1f))
                Text(Money.format(r.amountSen), fontWeight = FontWeight.Bold)
                IconButton(onClick = { onRemove(r.id) }) { AppIcon(R.drawable.ic_delete, stringResource(R.string.remove_reload, Money.format(r.amountSen))) }
            }
        }
        OutlinedButton(onClick = onAdd) { Text(stringResource(R.string.add_reload)) }
    }
}

@Composable
private fun ReloadDialog(initial: LocalDate, earliest: LocalDate, onSave: (LocalDate, Long) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableStateOf(initial) }
    var picking by remember { mutableStateOf(false) }
    val sen = Money.parse(text)?.takeIf { it > 0 }
    FormDialog(stringResource(R.string.add_reload), stringResource(R.string.save), { sen?.let { onSave(day, it) } }, onDismiss, enabled = sen != null) {
        AmountField(text, { text = it }, stringResource(R.string.amount_in_ringgit))
        PickerRow(stringResource(R.string.date), day.format(OndiTheme.dates.day), { picking = true })
    }
    if (picking) DateDialog(day, { day = it }, { picking = false }, earliest)
}

/** What the bank does that the app can't see, and what each ready-made card's own terms add to that. */
@Composable
private fun NotesCard(v: CardView) {
    val notes = listOf(R.string.count_choose_card, R.string.count_estimate, R.string.count_installments) + when (v.card.preset) {
        CardPreset.HLB_WISE -> listOf(R.string.hlb_wise_petrol, R.string.hlb_wise_online, R.string.hlb_wise_excluded, R.string.hlb_wise_rounding)
        null -> emptyList()
    }
    SectionCard(stringResource(R.string.how_counted)) {
        notes.forEach { Note(stringResource(it)) }
        v.card.preset?.let { Note(stringResource(R.string.count_terms, it.bank, it.termsOf.format(OndiTheme.dates.fullDay))) }
    }
}

@Composable
private fun Note(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 7.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
