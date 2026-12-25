package my.ondi.ui.plans

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.capture.CaptureAccess
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.AppTime
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.card.CardBill
import my.ondi.domain.card.CreditCard
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.repository.BillRepository
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.usecase.BillManager
import my.ondi.domain.usecase.CategoryGuess
import my.ondi.reminder.BillReminders
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CardPage
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.PickerRow
import my.ondi.ui.common.PickerSheet
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.TimeDialog
import my.ondi.ui.common.label
import my.ondi.ui.common.paidWith
import my.ondi.ui.settings.KeepRunning
import my.ondi.ui.theme.OndiTheme

data class BillsState(
    /** Soonest first, paused ones last. */
    val bills: List<MonthlyBill>,
    val categories: Map<Long, Category>,
    val cards: List<CreditCard>,
    /** By bill: the expense that was there already, so the bill wasn't added on top of it. */
    val found: Map<Long, Expense>,
) {
    val monthlySen: Long get() = bills.filter { !it.paused && !it.isCardBill }.sumOf { it.amountSen }
    val hasReminders: Boolean get() = bills.any { !it.paused && it.remindDays != null }
}

@HiltViewModel
class BillsViewModel @Inject constructor(
    repo: BillRepository, expenses: ExpenseRepository, categories: CategoryRepository, cards: CardRepository, private val manager: BillManager,
    private val reminders: BillReminders, val access: CaptureAccess,
) : ViewModel() {
    /** Whether Android lets Ondi show reminders. */
    val canRemind = MutableStateFlow(true)
    val state = combine(repo.observe(), expenses.changes(), categories.observeAll(), cards.observeAll()) { bills, _, c, k ->
        val found = buildMap { for (b in bills) b.foundExpenseId?.let { expenses.get(it) }?.let { put(b.id, it) } }
        BillsState(bills.sortedWith(compareBy({ it.paused }, { it.nextDue }, { it.name })), c.associateBy { it.id }, k, found)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Called whenever the screen comes back, since that is decided outside the app. */
    fun refresh(): Boolean = reminders.allowed.also { canRemind.value = it }
    fun addAnyway(id: Long) = viewModelScope.launch { manager.addAnyway(id) }
    fun setCardBill(id: Long, on: Boolean) = viewModelScope.launch { manager.setCardBill(id, on) }
    fun notPaid(b: MonthlyBill) = viewModelScope.launch { manager.setPaid(b.id, b.nextMonth, false) }
}

/** [onAllow] is set while reminders can't be shown. */
@Composable
fun BillsCard(
    s: BillsState, onOpen: (Long) -> Unit, onAddAnyway: (Long) -> Unit, onNotPaid: (MonthlyBill) -> Unit, onCardBill: (Long, Boolean) -> Unit, onAllow: (() -> Unit)?,
) {
    SectionCard(stringResource(R.string.bills_title)) {
        if (s.bills.isEmpty()) {
            Text(stringResource(R.string.monthly_empty_hint))
            ChunkyButton(stringResource(R.string.add_bill), { onOpen(0) })
        } else {
            Text(stringResource(R.string.bills_total, Money.format(s.monthlySen)), style = MaterialTheme.typography.headlineSmall)
            Column { s.bills.forEach { b -> BillRow(b, s, { onOpen(b.id) }, { onAddAnyway(b.id) }, { onNotPaid(b) }, { onCardBill(b.id, it) }) } }
            if (s.hasReminders && onAllow != null) RemindersOff(onAllow)
        }
    }
}

/** From Android 13 on a dialog asks, unless the user has refused it before. Anything else is changed in Android's settings. */
@Composable
fun allowReminders(access: CaptureAccess, isAllowed: () -> Boolean): () -> Unit {
    val context = LocalContext.current
    val settings = { access.open(context, access.alertSettings()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (!isAllowed()) settings() }
    return { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else settings() }
}

/** Otherwise nobody would know why no reminder comes. */
@Composable
private fun RemindersOff(onAllow: () -> Unit) {
    Text(stringResource(R.string.reminders_off))
    Button(onClick = onAllow) { Text(stringResource(R.string.alerts_allow)) }
}

@Composable
private fun BillRow(b: MonthlyBill, s: BillsState, onOpen: () -> Unit, onAddAnyway: () -> Unit, onNotPaid: () -> Unit, onCardBill: (Boolean) -> Unit) {
    val dates = OndiTheme.dates
    val category = s.categories[b.categoryId]
    val next = if (b.paused) stringResource(R.string.bill_paused) else stringResource(R.string.bill_next, b.nextDue.format(dates.dayShort))
    // Paid ahead of its date. After that the next one counts.
    val paid = !b.paused && b.isPaid(b.nextMonth)
    val how = if (paid) stringResource(R.string.paid) else paidWith(b.paymentMethod, b.cardId, s.cards, LocalResources.current)
    val color = if (b.paused || category == null) MaterialTheme.colorScheme.outline else Color(category.colorArgb)
    BillLine(b.day, color, listOfNotNull(category?.icon, b.name).joinToString("  "), b.amountSen, Modifier.clickable(onClick = onOpen).padding(vertical = 8.dp)) {
        Quiet(listOfNotNull(next, how, if (b.isCardBill) stringResource(R.string.not_counted) else null).joinToString(" · "))
    }
    // Set up before Ondi knew about card bills, or named like one since.
    if (b.cardBill == null && CardBill.isNamedIn(b.name, s.cards.map { it.name })) {
        Text(stringResource(R.string.card_bill_ask))
        Quiet(stringResource(R.string.card_bill_ask_body))
        FlowRow {
            TextButton(onClick = { onCardBill(true) }) { Text(stringResource(R.string.card_bill_yes)) }
            TextButton(onClick = { onCardBill(false) }) { Text(stringResource(R.string.card_bill_no)) }
        }
    }
    s.found[b.id]?.let { e ->
        Quiet(stringResource(R.string.bill_found, b.nextMonth.minusMonths(1).format(dates.monthName), named(e)))
        TextButton(onClick = onAddAnyway) { Text(stringResource(R.string.add_anyway)) }
    }
    if (paid) TextButton(onClick = onNotPaid) { Text(stringResource(R.string.not_paid)) }
}

/** A bill's day, name and amount, with [more] below. The amount takes the next line instead of breaking the name. */
@Composable
internal fun BillLine(day: Int, color: Color, name: String, sen: Long, modifier: Modifier = Modifier, more: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        DayPage(day, color)
        Column(Modifier.weight(1f)) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(name, Modifier.padding(end = 10.dp), style = MaterialTheme.typography.bodyLarge)
                Text(Money.format(sen), fontWeight = FontWeight.Bold)
            }
            more()
        }
    }
}

/** An expense in passing: "Unifi (3 Dec)". */
@Composable
private fun named(e: Expense): String =
    stringResource(R.string.in_brackets, e.merchant.ifEmpty { stringResource(R.string.an_expense) }, AppTime.dateOf(e.occurredAt).format(OndiTheme.dates.dayShort))

/** A page off a tear-off calendar with the day a bill is paid. The words next to it say the same, so screen readers skip this. */
@Composable
private fun DayPage(day: Int, color: Color) {
    Column(
        Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(color.copy(alpha = 0.22f)).clearAndSetSemantics { },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().height(12.dp).background(color), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            repeat(2) { Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(
                "$day", style = MaterialTheme.typography.titleMedium.copy(lineHeight = 1.2.em), maxLines = 1, softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 18.sp, stepSize = 0.5.sp),
            )
        }
    }
}

/** The add button on the Monthly tab leads to two different forms, so it says how they differ first. */
@Composable
fun AddMonthlySheet(onBill: () -> Unit, onPlan: () -> Unit, onDismiss: () -> Unit) {
    PickerSheet(stringResource(R.string.add_monthly), onDismiss) {
        val arrow = @Composable { AppIcon(R.drawable.ic_chevron_right, null) }
        InfoRow(
            stringResource(R.string.kind_bill), subtitle = stringResource(R.string.kind_bill_hint), onClick = { onDismiss(); onBill() },
            leading = { DayPage(1, MaterialTheme.colorScheme.primary) }, trailing = arrow,
        )
        InfoRow(
            stringResource(R.string.kind_plan), subtitle = stringResource(R.string.kind_plan_hint), onClick = { onDismiss(); onPlan() },
            leading = { Image(painterResource(R.drawable.kuih_lapis), null, Modifier.size(44.dp)) }, trailing = arrow,
        )
    }
}

data class BillForm(
    val id: Long = 0,
    val name: String = "",
    val amount: String = "",
    val day: Int? = null,
    val categoryId: Long? = null,
    val method: PaymentMethod = PaymentMethod.BANK_TRANSFER,
    val cardId: Long? = null,
    /** The first month that isn't settled: the running one for a new bill. */
    val from: YearMonth = YearMonth.of(2000, 1),
    val active: Boolean = true,
    /** Whether a payment date that has gone by this month still counts. */
    val pastToo: Boolean = true,
    /** Null for a bill the user was never asked about. */
    val cardBill: Boolean? = false,
    val remindDays: Int? = 1,
    val remindAt: LocalTime = MonthlyBill.REMIND_AT,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val done: Boolean = false,
) {
    /** What the form holds, as soon as that is enough for a bill. */
    val bill: MonthlyBill? get() = MonthlyBill(
        id, name.trim(), Money.parse(amount)?.takeIf { it > 0 } ?: return null, categoryId ?: return null, method, cardId, day ?: return null, from, !active, remindDays = remindDays, cardBill = cardBill,
    )
    val canSave: Boolean get() = loaded && !saving && name.isNotBlank() && bill != null
}

/** A payment date that has gone by, and the expense that is there for it already. */
data class PastPayment(val date: LocalDate, val recorded: Expense?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BillEditViewModel @Inject constructor(
    private val repo: BillRepository,
    private val manager: BillManager,
    private val expenses: ExpenseRepository,
    private val clock: Clock,
    private val categoryRepo: CategoryRepository,
    cards: CardRepository,
    private val settings: SettingsStore,
    private val reminders: BillReminders,
    val access: CaptureAccess,
) : ViewModel() {
    val categories = categoryRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cards = cards.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val form = MutableStateFlow(BillForm())
    /** Whether Android lets Ondi show reminders. */
    val canRemind = MutableStateFlow(true)
    val today: LocalDate get() = AppTime.today(clock)
    private var categoryTouched = false
    private var cardBillTouched = false
    private var wasPaused = false

    /** Set when the payment date chosen has already gone by this month, so that one is a question. */
    val past = form.mapLatest { f ->
        val date = f.day?.takeIf { f.loaded && f.active && !wasPaused }?.let { MonthlyBill.dateIn(f.from, it) }?.takeIf { it < today }
        date?.let { PastPayment(it, f.bill?.let { bill -> manager.recordedFor(bill) }) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun load(id: Long) {
        if (form.value.loaded) return
        viewModelScope.launch {
            val b = if (id == 0L) null else repo.get(id)
            categoryTouched = b != null
            cardBillTouched = b != null
            wasPaused = b?.paused == true
            val f = if (b == null) BillForm(categoryId = categoryRepo.idFor(DefaultCategories.MISC), from = YearMonth.from(today))
            else BillForm(b.id, b.name, Money.toPlain(b.amountSen), b.day, b.categoryId, b.paymentMethod, b.cardId, b.nextMonth, !b.paused, cardBill = b.cardBill, remindDays = b.remindDays)
            form.value = f.copy(remindAt = settings.current().remindAt, loaded = true)
        }
    }

    /** Called whenever the screen comes back, since that is decided outside the app. */
    fun refresh(): Boolean = reminders.allowed.also { canRemind.value = it }

    fun change(f: (BillForm) -> BillForm) = form.update(f)
    fun pickCategory(id: Long) { categoryTouched = true; change { it.copy(categoryId = id) } }

    fun setCardBill(on: Boolean) { cardBillTouched = true; change { it.withCardBill(on) } }

    /** A card's bill is hardly ever paid with a card. */
    private fun BillForm.withCardBill(on: Boolean) =
        if (on && method == PaymentMethod.CREDIT_CARD) copy(cardBill = true, method = PaymentMethod.BANK_TRANSFER, cardId = null) else copy(cardBill = on)

    /** Until they are chosen by hand, the category and whether it pays a credit card follow the name. */
    fun nameChanged(name: String) {
        change { it.copy(name = name.take(60)) }
        if (!cardBillTouched) change { f -> f.withCardBill(CardBill.isNamedIn(f.name, cards.value.map { it.name })) }
        if (categoryTouched || name.length < 2) return
        viewModelScope.launch {
            val list = categories.first { it.isNotEmpty() }.filter { !it.archived }
            val id = expenses.lastCategoryFor(name)?.takeIf { x -> list.any { it.id == x } }
                ?: CategoryGuess.forBill(name)?.let { n -> list.firstOrNull { it.name == n }?.id }
            if (id != null && !categoryTouched && form.value.name == name) change { it.copy(categoryId = id) }
        }
    }

    /** The first payment date from today on. */
    fun firstDate(f: BillForm): LocalDate? = f.day?.let { day -> generateSequence(f.from) { it.plusMonths(1) }.map { MonthlyBill.dateIn(it, day) }.first { it >= today } }

    fun save() = viewModelScope.launch {
        val f = form.value
        val bill = f.bill?.takeIf { f.canSave } ?: return@launch
        change { it.copy(saving = true) }
        if (f.remindDays != null) settings.setRemindAt(f.remindAt)
        val id = manager.save(bill, withPast = f.pastToo)
        if (f.active && wasPaused) manager.resume(id)
        if (!f.active && !wasPaused) manager.pause(id)
        change { it.copy(done = true) }
    }

    fun delete() = viewModelScope.launch {
        manager.delete(form.value.id)
        change { it.copy(done = true) }
    }
}

private enum class BillSheet { CATEGORY, METHOD, DELETE, TIME, HELP }

@Composable
fun BillEditScreen(id: Long, onBack: () -> Unit, vm: BillEditViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val f by vm.form.collectAsStateWithLifecycle()
    val past by vm.past.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val canRemind by vm.canRemind.collectAsStateWithLifecycle()
    val allow = allowReminders(vm.access, vm::refresh)
    val dates = OndiTheme.dates
    val amount = remember { FocusRequester() }
    var sheet by remember { mutableStateOf<BillSheet?>(null) }
    // Whatever the answer, the bill is saved. The Monthly tab says so when reminders can't be shown.
    val saveAfterAsking = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.save() }
    LaunchedEffect(f.done) { if (f.done) onBack() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    fun save() {
        val ask = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && f.remindDays != null && f.active && !canRemind
        if (ask) saveAfterAsking.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.save()
    }

    SubScreen(
        title = stringResource(if (id == 0L) R.string.new_bill else R.string.edit_bill), onBack = onBack,
        actions = { if (id != 0L) IconButton(onClick = { sheet = BillSheet.DELETE }) { AppIcon(R.drawable.ic_delete, stringResource(R.string.delete_bill)) } },
        main = MainAction(stringResource(R.string.save_bill), f.canSave) { save() },
    ) { padding ->
        if (!f.loaded) return@SubScreen
        CardPage(padding) {
            SectionCard {
                OutlinedTextField(f.name, { vm.nameChanged(it) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.bill_name)) }, singleLine = true)
                if (id == 0L) QuickPicks(f.name) { vm.nameChanged(it); amount.requestFocus() }
                AmountField(f.amount, { v -> vm.change { it.copy(amount = v) } }, stringResource(R.string.amount_a_month), Modifier.focusRequester(amount))
                InfoRow(
                    stringResource(R.string.card_bill_switch), subtitle = stringResource(R.string.card_bill_hint),
                    trailing = { Switch(f.cardBill == true, { vm.setCardBill(it) }) },
                )
                if (f.cardBill == true) Quiet(stringResource(R.string.card_bill_monthly))
            }
            SectionCard(stringResource(R.string.payment_date)) {
                DayGrid(f.day) { d -> vm.change { it.copy(day = d) } }
                vm.firstDate(f)?.takeIf { f.active }?.let {
                    Text(if (it == vm.today) stringResource(R.string.bill_first_today) else stringResource(R.string.bill_first, it.format(dates.fullDay)))
                }
                if ((f.day ?: 0) > 28) Quiet(stringResource(R.string.short_months))
                past?.let { p ->
                    if (p.recorded != null) Quiet(stringResource(R.string.bill_this_month_found, named(p.recorded)))
                    else InfoRow(
                        stringResource(R.string.bill_this_month_too), subtitle = stringResource(R.string.bill_this_month_hint, p.date.format(dates.dayShort)),
                        trailing = { Switch(f.pastToo, { on -> vm.change { it.copy(pastToo = on) } }) },
                    )
                }
            }
            if (f.active) ReminderCard(
                f, onDays = { days -> vm.change { it.copy(remindDays = days) } }, onTime = { sheet = BillSheet.TIME },
                onAllow = if (canRemind) null else allow, onHelp = { sheet = BillSheet.HELP },
            )
            SectionCard(stringResource(R.string.record_as)) {
                if (f.cardBill != true) PickerRow(stringResource(R.string.category), cats.firstOrNull { it.id == f.categoryId }?.let { "${it.icon}  ${it.label()}" } ?: stringResource(R.string.choose), { sheet = BillSheet.CATEGORY })
                PickerRow(stringResource(R.string.payment_method), paidWith(f.method, f.cardId, cards, LocalResources.current), { sheet = BillSheet.METHOD })
            }
            if (id != 0L) SectionCard {
                InfoRow(
                    stringResource(R.string.bill_active), subtitle = if (f.active) null else stringResource(R.string.bill_paused_hint),
                    trailing = { Switch(f.active, { on -> vm.change { it.copy(active = on) } }) },
                )
            }
        }
    }
    when (sheet) {
        BillSheet.CATEGORY -> CategorySheet(cats, f.categoryId, { vm.pickCategory(it) }, { sheet = null })
        BillSheet.METHOD -> PaymentSheet(f.method, f.cardId, cards, { m, card -> vm.change { it.copy(method = m, cardId = card) } }, { sheet = null })
        BillSheet.DELETE -> Ask(
            stringResource(R.string.delete_named, f.name), stringResource(R.string.delete_bill_body), stringResource(R.string.delete),
            { sheet = null; vm.delete() }, { sheet = null }, danger = true,
        )
        BillSheet.TIME -> TimeDialog(f.remindAt, { t -> vm.change { it.copy(remindAt = t) } }, { sheet = null })
        BillSheet.HELP -> ReminderHelp(vm.access) { sheet = null }
        null -> Unit
    }
}

/** [onAllow] is set while reminders can't be shown. */
@Composable
private fun ReminderCard(f: BillForm, onDays: (Int?) -> Unit, onTime: () -> Unit, onAllow: (() -> Unit)?, onHelp: () -> Unit) {
    SectionCard(stringResource(R.string.remind_title)) {
        val choices = listOf(
            null to stringResource(R.string.remind_never), 0 to stringResource(R.string.remind_same_day), 1 to pluralStringResource(R.plurals.remind_days_before, 1, 1),
            3 to pluralStringResource(R.plurals.remind_days_before, 3, 3), 7 to stringResource(R.string.remind_week_before),
        )
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { (days, label) -> FilterChip(f.remindDays == days, { onDays(days) }, { Text(label) }) }
        }
        if (f.remindDays == null) return@SectionCard
        if (f.remindDays > 0) Quiet(stringResource(R.string.remind_again, stringResource(R.string.paid)))
        PickerRow(stringResource(R.string.remind_time), f.remindAt.format(OndiTheme.dates.time), onTime)
        if (onAllow != null) RemindersOff(onAllow) else TextButton(onClick = onHelp) { Text(stringResource(R.string.reminders_help)) }
    }
}

/** What the phone may do with them: stop Ondi before their time, or show them without a sound. */
@Composable
private fun ReminderHelp(access: CaptureAccess, onDismiss: () -> Unit) {
    val context = LocalContext.current
    PickerSheet(stringResource(R.string.reminders_help), onDismiss) {
        Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp)) {
            if (access.mayBeStopped()) KeepRunning(access.isBatteryExempt()) { access.open(context, it ?: access.appInfo()) }
            Text(stringResource(R.string.reminders_quiet))
            OutlinedButton(onClick = { access.open(context, access.alertSettings()) }) { Text(stringResource(R.string.notification_settings)) }
        }
    }
}

/** What most people pay every month. Their names lead to the right category by themselves, see CategoryGuess.forBill. */
private class Pick(val emoji: String, @param:StringRes val name: Int)

private val PICKS = listOf(
    Pick("🔑", R.string.pick_rent), Pick("📶", R.string.pick_wifi), Pick("📱", R.string.pick_phone), Pick("💡", R.string.pick_electricity), Pick("💧", R.string.pick_water),
    Pick("📺", R.string.pick_streaming), Pick("👨‍👩‍👧", R.string.pick_parents), Pick("🛡️", R.string.pick_insurance),
)

@Composable
private fun QuickPicks(name: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PICKS.forEach { p ->
            val text = stringResource(p.name)
            FilterChip(name == text, { onPick(text) }, { Text("${p.emoji}  $text") })
        }
    }
}

/** The days of a month, laid out like a calendar page. */
@Composable
private fun DayGrid(selected: Int?, onPick: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        (1..31).chunked(7).forEach { week ->
            Row {
                week.forEach { d -> DayCell(d, d == selected, Modifier.weight(1f)) { onPick(d) } }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DayCell(day: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val says = stringResource(R.string.day_of_month, day)
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(16.dp)).background(if (selected) scheme.primary else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick).semantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "$day", color = if (selected) scheme.onPrimary else scheme.onSurface, fontWeight = if (selected) FontWeight.Bold else null,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 1.2.em), maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 16.sp, stepSize = 0.5.sp),
        )
    }
}
