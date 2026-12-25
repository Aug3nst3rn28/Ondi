package my.ondi.ui.entry

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.card.CardBillCheck
import my.ondi.domain.card.CreditCard
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.usecase.CategoryGuess
import my.ondi.domain.usecase.CheckCardBill
import my.ondi.domain.usecase.CheckManualDuplicate
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CardPage
import my.ondi.ui.common.CategoryGrid
import my.ondi.ui.common.DateDialog
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.PickerRow
import my.ondi.ui.common.PickerTile
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.Tiles
import my.ondi.ui.common.TimeDialog
import my.ondi.ui.common.isAmountText
import my.ondi.ui.common.label
import my.ondi.ui.common.paidWith
import my.ondi.ui.common.percent
import my.ondi.ui.theme.OndiTheme

data class EntryForm(
    val id: Long = 0,
    val amount: String = "",
    val categoryId: Long? = null,
    val method: PaymentMethod = PaymentMethod.CASH,
    val cardId: Long? = null,
    val date: LocalDate = LocalDate.MIN,
    val time: LocalTime = LocalTime.NOON,
    val merchant: String = "",
    val note: String = "",
    val tags: String = "",
    val receiptId: Long? = null,
    val source: ExpenseSource = ExpenseSource.MANUAL,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val done: Boolean = false,
    val duplicate: Expense? = null,
    /** Asking whether this pays a credit card bill, with what is recorded of it already. */
    val askCardBill: CardBillCheck? = null,
    /** The user said that it doesn't. */
    val notCardBill: Boolean = false,
    /** The card whose bill this is, when the user picked it. Otherwise its name decides. */
    val billCardId: Long? = null,
    val billCheck: CardBillCheck? = null,
    /** How much of the bill counts as spending. Follows [billCheck] until it is changed by hand. */
    val rest: String = "",
    val restTouched: Boolean = false,
    /** What [rest] was saved for. It is only worked out again once one of these changes. */
    val restFor: BillFacts? = null,
) {
    val isCardBill: Boolean get() = source == ExpenseSource.CARD_BILL
    val amountSen: Long? get() = Money.parse(amount)?.takeIf { it > 0 }
    val canSave: Boolean get() = loaded && !saving && amountSen != null && (categoryId != null || isCardBill)
    val at: Long get() = date.atTime(time).atZone(AppTime.ZONE).toInstant().toEpochMilli()
    val billFacts: BillFacts get() = BillFacts(amountSen ?: 0, at, merchant, billCardId)
    val keepsRest: Boolean get() = restTouched || restFor == billFacts
}

/** What decides how much of a credit card bill is recorded already. */
data class BillFacts(val amountSen: Long, val at: Long, val merchant: String, val cardId: Long?)

@HiltViewModel
class EntryViewModel @Inject constructor(
    private val expenses: ExpenseRepository,
    private val settings: SettingsStore,
    private val findDuplicate: CheckManualDuplicate,
    private val cardBills: CheckCardBill,
    private val clock: Clock,
    private val cardRepo: CardRepository,
    private val categoryRepo: CategoryRepository,
) : ViewModel() {
    val categories = categoryRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cards = cardRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val form = MutableStateFlow(EntryForm())
    val earliest: LocalDate get() = Retention.oldestDay(AppTime.today(clock))
    private var categoryTouched = false
    /** What the expense was before it was marked as a card bill. */
    private var otherSource = ExpenseSource.MANUAL

    init {
        viewModelScope.launch {
            form.filter { it.loaded && it.isCardBill }.map { it.billFacts }.distinctUntilChanged().collectLatest { x ->
                val check = cardBills.compare(x.at, x.merchant, x.cardId, form.value.id)
                change { f ->
                    if (f.billFacts != x) f else f.copy(billCheck = check, rest = if (f.keepsRest) f.rest else Money.toPlain(check.unrecorded(x.amountSen)))
                }
            }
        }
    }

    /** [day] is set when a missed day is being filled in. */
    fun load(id: Long, day: LocalDate?) {
        if (form.value.loaded) return
        viewModelScope.launch {
            val e = if (id == 0L) null else expenses.get(id)
            form.value = if (e == null) {
                val now = clock.instant().atZone(AppTime.ZONE)
                val other = day?.takeIf { it != now.toLocalDate() }
                val last = settings.current()
                EntryForm(
                    method = last.lastPaymentMethod, cardId = last.lastCardId?.takeIf { cardRepo.get(it) != null }, date = other ?: now.toLocalDate(),
                    time = if (other != null) LocalTime.NOON else now.toLocalTime().truncatedTo(ChronoUnit.MINUTES), loaded = true,
                )
            } else {
                categoryTouched = true
                if (!e.isCardBill) otherSource = e.source
                val at = Instant.ofEpochMilli(e.occurredAt).atZone(AppTime.ZONE)
                EntryForm(
                    e.id, Money.toPlain(e.amountSen), e.categoryId, e.paymentMethod, e.cardId, at.toLocalDate(), at.toLocalTime(), e.merchant, e.note,
                    e.tags.joinToString(" "), e.receiptId, e.source, loaded = true, rest = e.unrecordedSen?.let(Money::toPlain).orEmpty(),
                ).let { f -> if (e.unrecordedSen == null) f else f.copy(restFor = f.billFacts) }
            }
        }
    }

    fun change(f: (EntryForm) -> EntryForm) = form.update(f)
    fun pickCategory(id: Long) { categoryTouched = true; change { it.copy(categoryId = id) } }

    fun setCardBill(on: Boolean) = change {
        when {
            !on -> it.copy(source = otherSource)
            // The way to pay is filled in from last time, and a card's bill is hardly ever paid with a card.
            it.method == PaymentMethod.CREDIT_CARD -> it.copy(source = ExpenseSource.CARD_BILL, method = PaymentMethod.BANK_TRANSFER, cardId = null)
            else -> it.copy(source = ExpenseSource.CARD_BILL, cardId = null)
        }
    }

    fun pickBillCard(id: Long) = change { it.copy(billCardId = id, restTouched = false) }
    fun changeRest(text: String) = change { it.copy(rest = text, restTouched = true) }

    /** The answer to [EntryForm.askCardBill]. Either way the entry is saved. */
    fun answerCardBill(yes: Boolean) {
        if (yes) setCardBill(true)
        change { it.copy(askCardBill = null, notCardBill = !yes) }
        save()
    }

    /** Until a category is chosen by hand, follow what was used last time at this shop. */
    fun merchantChanged(name: String) {
        change { it.copy(merchant = name.take(80)) }
        if (categoryTouched || name.length < 3) return
        viewModelScope.launch {
            val list = categories.first { it.isNotEmpty() }.filter { !it.archived }
            val id = expenses.lastCategoryFor(name)?.takeIf { x -> list.any { it.id == x } }
                ?: CategoryGuess.forMerchant(name)?.let { n -> list.firstOrNull { it.name == n }?.id }
            if (id != null && !categoryTouched && form.value.merchant == name) change { it.copy(categoryId = id) }
        }
    }

    fun save(ignoreDuplicate: Boolean = false) = viewModelScope.launch {
        val f = form.value
        if (!f.canSave) return@launch
        val sen = f.amountSen ?: return@launch
        change { it.copy(saving = true, duplicate = null, askCardBill = null) }
        // Every record has a category, but nothing shows the one of a card bill.
        val categoryId = f.categoryId ?: categoryRepo.idFor(DefaultCategories.MISC)
        val at = f.at
        if (f.id == 0L && !f.isCardBill && !f.notCardBill && !ignoreDuplicate && cardBills(sen, at, f.merchant)) {
            val check = cardBills.compare(at, f.merchant, null, f.id)
            change { it.copy(saving = false, askCardBill = check) }
            return@launch
        }
        if (f.id == 0L && !f.isCardBill && !ignoreDuplicate) {
            val dup = findDuplicate(sen, at, f.merchant, categoryId)
            if (dup != null) {
                change { it.copy(saving = false, duplicate = dup) }
                return@launch
            }
        }
        val rest = when {
            !f.isCardBill -> null
            f.keepsRest -> (Money.parse(f.rest) ?: 0).coerceIn(0, sen)
            else -> cardBills.compare(at, f.merchant, f.billCardId, f.id).unrecorded(sen)
        }
        expenses.save(
            Expense(f.id, sen, categoryId, f.method, at, f.merchant, f.note, f.tags.split(' ', ',').filter { it.isNotBlank() }, f.source, f.receiptId, f.cardId.takeIf { !f.isCardBill }, rest),
        )
        if (f.id == 0L && !f.isCardBill) settings.setLastPayment(f.method, f.cardId)
        change { it.copy(saving = false, done = true) }
    }

    fun delete() = viewModelScope.launch {
        expenses.delete(form.value.id)
        change { it.copy(done = true) }
    }
}

private enum class EntrySheet { METHOD, DATE, TIME, DELETE }

@Composable
fun EntryScreen(id: Long, day: String?, onBack: () -> Unit, onScan: () -> Unit, vm: EntryViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id, day?.let(LocalDate::parse)) }
    val f by vm.form.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val words = LocalResources.current
    val dates = OndiTheme.dates
    var sheet by remember { mutableStateOf<EntrySheet?>(null) }
    LaunchedEffect(f.done) { if (f.done) onBack() }

    SubScreen(
        title = stringResource(if (id == 0L) R.string.add_expense else R.string.edit_expense),
        onBack = onBack,
        actions = { if (id != 0L) IconButton(onClick = { sheet = EntrySheet.DELETE }) { AppIcon(R.drawable.ic_delete, stringResource(R.string.delete_expense)) } },
        main = MainAction(f.amountSen?.let { stringResource(R.string.save_amount, Money.format(it)) } ?: stringResource(R.string.save), f.canSave) { vm.save() },
    ) { padding ->
        if (!f.loaded) return@SubScreen
        CardPage(padding) {
            BigAmount(f.amount, { v -> vm.change { it.copy(amount = v) } }, focus = id == 0L)
            SectionCard(stringResource(R.string.what_for)) {
                OutlinedTextField(f.merchant, { vm.merchantChanged(it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.shop_or_person)) }, singleLine = true, shape = MaterialTheme.shapes.medium)
                // An archived category still shows on something that already uses it.
                if (!f.isCardBill) CategoryGrid(cats.filter { !it.archived || it.id == f.categoryId }, f.categoryId, { vm.pickCategory(it) })
                if (f.source != ExpenseSource.INSTALLMENT) InfoRow(
                    stringResource(R.string.card_bill_switch), subtitle = stringResource(R.string.card_bill_counts),
                    trailing = { Switch(f.isCardBill, { vm.setCardBill(it) }) },
                )
                if (f.isCardBill) RestOfBill(f, cards, vm::pickBillCard, vm::changeRest)
                if (f.isCardBill && (Money.parse(f.rest) ?: 0) > 0) CategoryGrid(cats.filter { !it.archived || it.id == f.categoryId }, f.categoryId, { vm.pickCategory(it) })
            }
            SectionCard {
                PickerRow(stringResource(R.string.payment_method), paidWith(f.method, f.cardId, cards, words), { sheet = EntrySheet.METHOD })
                if (f.source != ExpenseSource.INSTALLMENT && !f.isCardBill) cards.firstOrNull { it.id == f.cardId }?.let { CountsAs(it, f) }
                Tiles(minWidth = 124.dp) {
                    PickerTile(stringResource(R.string.date), f.date.format(dates.day)) { sheet = EntrySheet.DATE }
                    PickerTile(stringResource(R.string.time), f.time.format(dates.time)) { sheet = EntrySheet.TIME }
                }
            }
            SectionCard(stringResource(R.string.more_optional)) {
                OutlinedTextField(f.note, { v -> vm.change { it.copy(note = v.take(500)) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.note)) })
                OutlinedTextField(
                    f.tags, { v -> vm.change { it.copy(tags = v.take(200)) } }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.tags)) }, supportingText = { Text(stringResource(R.string.tags_hint)) }, singleLine = true,
                )
                if (id == 0L) TextButton(onClick = onScan) { Text(stringResource(R.string.from_receipt_instead)) }
            }
        }
    }

    when (sheet) {
        EntrySheet.METHOD -> PaymentSheet(f.method, f.cardId, cards, { m, card -> vm.change { it.copy(method = m, cardId = card) } }, { sheet = null })
        EntrySheet.DATE -> DateDialog(f.date, { d -> vm.change { it.copy(date = d) } }, { sheet = null }, vm.earliest)
        EntrySheet.TIME -> TimeDialog(f.time, { t -> vm.change { it.copy(time = t) } }, { sheet = null })
        EntrySheet.DELETE -> Ask(
            stringResource(R.string.delete_expense_ask),
            stringResource(
                when (f.source) {
                    ExpenseSource.INSTALLMENT -> R.string.installment_stays_paid
                    ExpenseSource.BILL -> R.string.bill_not_again
                    else -> R.string.cannot_undo
                },
            ),
            stringResource(R.string.delete), { sheet = null; vm.delete() }, { sheet = null }, danger = true,
        )
        null -> Unit
    }
    f.askCardBill?.let { check ->
        val rest = check.unrecorded(f.amountSen ?: 0)
        Ask(
            stringResource(R.string.card_bill_ask),
            when {
                check.recordedSen == 0L -> stringResource(R.string.card_bill_ask_nothing, check.cardName(), check.period())
                rest > 0 -> stringResource(R.string.card_bill_ask_rest, check.cardName(), check.period(), Money.format(check.recordedSen), Money.format(rest))
                else -> stringResource(R.string.card_bill_ask_body)
            },
            if (rest > 0) stringResource(R.string.card_bill_yes_rest, Money.format(rest)) else stringResource(R.string.card_bill_yes),
            { vm.answerCardBill(true) }, { vm.change { it.copy(askCardBill = null) } }, dismiss = stringResource(R.string.go_back),
        ) { TextButton(onClick = { vm.answerCardBill(false) }) { Text(stringResource(R.string.card_bill_no)) } }
    }
    f.duplicate?.let { d ->
        val saved = AppTime.dateOf(d.occurredAt).format(dates.day)
        Ask(
            stringResource(R.string.already_recorded),
            when {
                d.source.automatic -> stringResource(R.string.duplicate_auto, Money.format(d.amountSen), d.merchant, saved)
                d.merchant.isEmpty() -> stringResource(R.string.duplicate, Money.format(d.amountSen), saved)
                else -> stringResource(R.string.duplicate_at, Money.format(d.amountSen), d.merchant, saved)
            },
            stringResource(R.string.save_anyway), { vm.save(ignoreDuplicate = true) }, { vm.change { it.copy(duplicate = null) } }, dismiss = stringResource(R.string.go_back),
        )
    }
}

@Composable
private fun CardBillCheck.cardName(): String = card?.name ?: stringResource(R.string.card_bill_all_cards)

@Composable
private fun CardBillCheck.period(): String = OndiTheme.dates.dayShort.let { stringResource(R.string.range, month.first.format(it), month.last.format(it)) }

/** What of a card bill counts as spending, and why. The amount can be changed: Ondi can't know about an unpaid rest from the month before. */
@Composable
private fun RestOfBill(f: EntryForm, cards: List<CreditCard>, onCard: (Long) -> Unit, onRest: (String) -> Unit) {
    val check = f.billCheck ?: return
    if (cards.size > 1) {
        Text(stringResource(R.string.card_bill_which))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.forEach { c -> FilterChip(c.id == check.card?.id, { onCard(c.id) }, { Text(c.name) }) }
        }
    }
    AmountField(f.rest, onRest, stringResource(R.string.card_bill_rest))
    Quiet(
        if (check.recordedSen == 0L) stringResource(R.string.card_bill_nothing, check.cardName(), check.period())
        else listOfNotNull(
            stringResource(R.string.card_bill_recorded, check.cardName(), check.period(), Money.format(check.recordedSen)),
            if (check.paidBeforeSen > 0) stringResource(R.string.card_bill_paid_before, Money.format(check.paidBeforeSen)) else null,
        ).joinToString(" "),
    )
}

/** Which line of the card's cashback table this will land on, so a surprise shows up before saving instead of on the statement. */
@Composable
private fun CountsAs(card: CreditCard, f: EntryForm) {
    if (f.categoryId == null) return
    val line = card.lineFor(f.categoryId, f.merchant)?.let { card.rules[it] }
    Quiet(stringResource(R.string.counts_as, card.name, line?.label() ?: stringResource(R.string.everything_else), percent(line?.bpsOn(f.date) ?: card.otherBps)))
}

/** The amount is the one thing every entry needs, so it comes first, big, with the number pad already open. */
@Composable
private fun BigAmount(value: String, onChange: (String) -> Unit, focus: Boolean) {
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val style = MaterialTheme.typography.displayMedium.copy(color = ink)
    val requester = remember { FocusRequester() }
    val says = stringResource(R.string.amount_in_ringgit)
    LaunchedEffect(Unit) { if (focus) requester.requestFocus() }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large)
            .pointerInput(Unit) { detectTapGestures { requester.requestFocus() } }.padding(vertical = 18.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.how_much), color = ink, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("RM", color = ink, style = MaterialTheme.typography.headlineMedium)
            BasicTextField(
                value = value, onValueChange = { v -> if (isAmountText(v)) onChange(v) },
                modifier = Modifier.weight(1f, fill = false).width(IntrinsicSize.Min).focusRequester(requester).semantics { contentDescription = says },
                textStyle = style, singleLine = true, cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                decorationBox = { field ->
                    Box {
                        // Also keeps the field wide enough to tap while it is empty.
                        if (value.isEmpty()) Text("0.00", style = style.copy(color = ink.copy(alpha = 0.45f)), maxLines = 1, softWrap = false)
                        field()
                    }
                },
            )
        }
    }
}
