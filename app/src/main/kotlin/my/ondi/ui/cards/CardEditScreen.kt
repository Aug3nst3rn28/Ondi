package my.ondi.ui.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.card.CardPreset
import my.ondi.domain.card.CashbackRule
import my.ondi.domain.card.CreditCard
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.CardPage
import my.ondi.ui.common.ColorPicker
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.Notice
import my.ondi.ui.common.NumberField
import my.ondi.ui.common.PercentField
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.Tiles
import my.ondi.ui.common.label
import my.ondi.ui.common.parsePercent
import my.ondi.ui.common.percent
import my.ondi.ui.common.plainPercent

/** Deep enough for white text on any of them. */
private val CARD_COLORS = listOf(0xFF2B3A8F, 0xFF1F6B45, 0xFF9C2350, 0xFF6A3BA8, 0xFF0E6B75, 0xFF8A4B16, 0xFFB3261E, 0xFF3A4350).map { it.toInt() }

/** Amounts and rates as typed. Empty means none, or no limit. */
data class CardForm(
    val id: Long = 0,
    /** False on a new card until the user says which one it is. */
    val picked: Boolean = false,
    val preset: CardPreset? = null,
    val name: String = "",
    val color: Int = CARD_COLORS.first(),
    val minimum: String = "",
    val low: String = "",
    val lowCap: String = "",
    val rules: List<CashbackRule> = emptyList(),
    val other: String = "",
    val otherCap: String = "",
    val fee: String = "",
    val totalCap: String = "",
    val startDay: String = "1",
    val loaded: Boolean = false,
    val saving: Boolean = false,
    /** The card's id once it is saved. */
    val saved: Long? = null,
) {
    /** Null while something typed doesn't make sense yet. */
    fun toCard(): CreditCard? {
        fun sen(t: String): Long? = if (t.isBlank()) 0 else Money.parse(t)
        fun bps(t: String): Int? = if (t.isBlank()) 0 else parsePercent(t)
        return CreditCard(
            id = id, name = name.trim().ifEmpty { return null }, colorArgb = color, minSpendSen = sen(minimum) ?: return null, rules = rules,
            otherBps = bps(other) ?: return null, otherCapSen = (sen(otherCap) ?: return null).takeIf { it > 0 },
            lowBps = bps(low) ?: return null, lowCapSen = (sen(lowCap) ?: return null).takeIf { it > 0 },
            totalCapSen = (sen(totalCap) ?: return null).takeIf { it > 0 }, yearlyFeeSen = sen(fee) ?: return null,
            startDay = startDay.toIntOrNull()?.takeIf { it in 1..31 } ?: return null, preset = preset,
        )
    }

    companion object {
        private fun amount(sen: Long?) = if (sen == null || sen == 0L) "" else Money.toPlain(sen).removeSuffix(".00")
        private fun rate(bps: Int) = if (bps == 0) "" else plainPercent(bps)

        fun of(c: CreditCard) = CardForm(
            c.id, true, c.preset, c.name, c.colorArgb, amount(c.minSpendSen), rate(c.lowBps), amount(c.lowCapSen), c.rules, rate(c.otherBps), amount(c.otherCapSen),
            amount(c.yearlyFeeSen), amount(c.totalCapSen), "${c.startDay}", loaded = true,
        )
    }
}

@HiltViewModel
class CardEditViewModel @Inject constructor(private val repo: CardRepository, categories: CategoryRepository) : ViewModel() {
    val categories = categories.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val form = MutableStateFlow(CardForm())

    fun load(id: Long) {
        if (form.value.loaded) return
        viewModelScope.launch { form.value = repo.get(id)?.let(CardForm::of) ?: CardForm(loaded = true) }
    }

    fun change(f: (CardForm) -> CardForm) = form.update(f)

    /** Fills in a ready-made card, or starts an empty one. */
    fun pick(preset: CardPreset?) = viewModelScope.launch {
        val cats = categories.first { it.isNotEmpty() }
        form.value = preset?.create { name -> cats.firstOrNull { it.name == name && !it.archived }?.id }?.let(CardForm::of) ?: CardForm(picked = true, color = CARD_COLORS.random(), loaded = true)
    }

    /** A category earns on one line only, so putting it on this one takes it off the others. */
    fun setRule(index: Int?, rule: CashbackRule) = change { f ->
        val rest = f.rules.map { it.copy(categoryIds = it.categoryIds - rule.categoryIds) }
        f.copy(rules = if (index == null) rest + rule else rest.mapIndexed { i, r -> if (i == index) rule else r })
    }

    fun removeRule(index: Int) = change { f -> f.copy(rules = f.rules.filterIndexed { i, _ -> i != index }) }

    fun save() = viewModelScope.launch {
        val card = form.value.takeIf { !it.saving }?.toCard() ?: return@launch
        change { it.copy(saving = true) }
        val id = repo.save(card)
        change { it.copy(saved = id) }
    }
}

/** Which line of the table is open: an existing one, or a new one. */
private data class OpenRule(val index: Int?)

@Composable
fun CardEditScreen(id: Long, onBack: () -> Unit, onSaved: (Long) -> Unit, vm: CardEditViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val f by vm.form.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var rule by remember { mutableStateOf<OpenRule?>(null) }
    LaunchedEffect(f.saved) { f.saved?.let(onSaved) }

    SubScreen(
        stringResource(if (id == 0L) R.string.add_card else R.string.edit_card), onBack,
        main = if (f.picked) MainAction(stringResource(R.string.save_card), !f.saving && f.toCard() != null) { vm.save() } else null,
    ) { padding ->
        if (!f.loaded) return@SubScreen
        CardPage(padding) {
            if (id == 0L) WhichCard(f) { vm.pick(it) }
            if (!f.picked) return@CardPage
            if (id == 0L) Notice(if (f.preset != null) Mood.PARTY else Mood.READING, stringResource(if (f.preset != null) R.string.card_filled_in else R.string.card_fill_in))
            SectionCard {
                OutlinedTextField(
                    f.name, { v -> vm.change { it.copy(name = v.take(40)) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.card_name)) },
                    supportingText = { Text(stringResource(R.string.card_name_hint)) }, singleLine = true,
                )
                ColorPicker(CARD_COLORS, f.color) { c -> vm.change { it.copy(color = c) } }
            }
            SectionCard(stringResource(R.string.minimum_spend)) {
                AmountField(f.minimum, { v -> vm.change { it.copy(minimum = v) } }, stringResource(R.string.minimum_a_month), hint = stringResource(R.string.empty_if_none))
                if (f.minimum.isNotBlank()) {
                    RateAndLimit(stringResource(R.string.rate_below_minimum), f.low, { v -> vm.change { it.copy(low = v) } }, f.lowCap) { v -> vm.change { it.copy(lowCap = v) } }
                }
            }
            SectionCard(stringResource(R.string.cashback_types)) {
                if (f.rules.isEmpty()) Quiet(stringResource(R.string.type_hint))
                f.rules.forEachIndexed { i, r -> RuleRow(r) { rule = OpenRule(i) } }
                OutlinedButton(onClick = { rule = OpenRule(null) }) { Text(stringResource(R.string.add_type)) }
            }
            SectionCard(stringResource(R.string.everything_else)) {
                RateAndLimit(stringResource(R.string.rate), f.other, { v -> vm.change { it.copy(other = v) } }, f.otherCap) { v -> vm.change { it.copy(otherCap = v) } }
            }
            SectionCard(stringResource(R.string.fee_and_month)) {
                AmountField(f.fee, { v -> vm.change { it.copy(fee = v) } }, stringResource(R.string.yearly_fee), hint = stringResource(R.string.empty_if_none))
                AmountField(f.totalCap, { v -> vm.change { it.copy(totalCap = v) } }, stringResource(R.string.whole_card_limit), hint = stringResource(R.string.empty_no_limit))
                NumberField(f.startDay, { v -> vm.change { it.copy(startDay = v) } }, stringResource(R.string.month_starts_on), maxLength = 2, hint = stringResource(R.string.month_starts_hint))
            }
        }
    }

    rule?.let { open ->
        RuleDialog(
            open.index?.let(f.rules::getOrNull), cats, onSave = { vm.setRule(open.index, it); rule = null },
            onRemove = open.index?.let { i -> { vm.removeRule(i); rule = null } }, onDismiss = { rule = null },
        )
    }
}

@Composable
private fun WhichCard(f: CardForm, onPick: (CardPreset?) -> Unit) {
    SectionCard(stringResource(R.string.which_card)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CardPreset.entries.forEach { p -> FilterChip(f.picked && f.preset == p, { onPick(p) }, { Text(p.card) }) }
            FilterChip(f.picked && f.preset == null, { onPick(null) }, { Text(stringResource(R.string.another_card)) })
        }
    }
}

@Composable
private fun RateAndLimit(rateLabel: String, rate: String, onRate: (String) -> Unit, limit: String, onLimit: (String) -> Unit) {
    PercentField(rate, onRate, rateLabel)
    AmountField(limit, onLimit, stringResource(R.string.limit_a_month), hint = stringResource(R.string.empty_no_limit))
}

@Composable
private fun RuleRow(r: CashbackRule, onClick: () -> Unit) {
    val rates = if (r.weekdayBps == r.weekendBps) stringResource(R.string.rate_any_day, percent(r.weekendBps)) else stringResource(R.string.rate_by_day, percent(r.weekendBps), percent(r.weekdayBps))
    val cap = r.capSen
    InfoRow(r.label(), subtitle = if (cap == null) stringResource(R.string.no_limit, rates) else stringResource(R.string.up_to, rates, Money.format(cap)), onClick = onClick)
}

@Composable
private fun RuleDialog(rule: CashbackRule?, categories: List<Category>, onSave: (CashbackRule) -> Unit, onRemove: (() -> Unit)?, onDismiss: () -> Unit) {
    val shown = rule?.label().orEmpty()
    var name by rememberSaveable { mutableStateOf(shown) }
    var weekday by rememberSaveable { mutableStateOf(rule?.let { plainPercent(it.weekdayBps) }.orEmpty()) }
    var weekend by rememberSaveable { mutableStateOf(rule?.let { plainPercent(it.weekendBps) }.orEmpty()) }
    var cap by rememberSaveable { mutableStateOf(rule?.capSen?.let { Money.toPlain(it).removeSuffix(".00") }.orEmpty()) }
    var shops by rememberSaveable { mutableStateOf(rule?.shops?.joinToString(", ").orEmpty()) }
    var picked by remember { mutableStateOf(rule?.categoryIds.orEmpty()) }
    var reloads by rememberSaveable { mutableStateOf(rule?.takesReloads ?: false) }

    fun result(): CashbackRule? {
        return CashbackRule(
            // A ready-made type keeps its English name in the database, like a built-in category.
            name = (if (rule != null && name.trim() == shown) rule.name else name.trim()).ifEmpty { return null },
            weekdayBps = parsePercent(weekday) ?: return null, weekendBps = parsePercent(weekend) ?: return null,
            capSen = if (cap.isBlank()) null else Money.parse(cap)?.takeIf { it > 0 } ?: return null,
            categoryIds = picked, shops = shops.split(',', '\n', '，', '、').map { it.trim() }.filter { it.isNotEmpty() }, takesReloads = reloads,
        )
    }
    FormDialog(
        stringResource(R.string.cashback_type), stringResource(R.string.done), { result()?.let(onSave) }, onDismiss, enabled = result() != null,
        extra = { if (onRemove != null) TextButton(onClick = onRemove) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) } },
    ) {
        OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true)
        Tiles(minWidth = 108.dp) {
            PercentField(weekday, { weekday = it }, stringResource(R.string.weekday_rate))
            PercentField(weekend, { weekend = it }, stringResource(R.string.weekend_rate))
        }
        AmountField(cap, { cap = it }, stringResource(R.string.limit_a_month), hint = stringResource(R.string.empty_no_limit))
        Text(stringResource(R.string.categories_that_count), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.filter { !it.archived || it.id in picked }.forEach { c ->
                FilterChip(c.id in picked, { picked = if (c.id in picked) picked - c.id else picked + c.id }, { Text("${c.icon} ${c.label()}") })
            }
        }
        OutlinedTextField(
            shops, { shops = it.take(400) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.shops_that_count)) }, supportingText = { Text(stringResource(R.string.shops_hint)) },
        )
        InfoRow(stringResource(R.string.reloads_count_here), trailing = { Switch(reloads, { reloads = it }) })
    }
}
