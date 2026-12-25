package my.ondi.ui.plans

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.habit.Mood
import my.ondi.domain.installment.FeeMode
import my.ondi.domain.installment.InstallmentEngine
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.PlanProblem
import my.ondi.domain.installment.PlanProgress
import my.ondi.domain.installment.PlanStatus
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.InstallmentRepository
import my.ondi.domain.usecase.InstallmentManager
import my.ondi.domain.usecase.InvalidPlanException
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CardPage
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.DateDialog
import my.ondi.ui.common.EmptyState
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.LapisBar
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.NumberField
import my.ondi.ui.common.OverflowMenu
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.PercentField
import my.ondi.ui.common.PickerRow
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.TabPage
import my.ondi.ui.common.label
import my.ondi.ui.common.text
import my.ondi.ui.theme.OndiTheme

data class PlanRow(val plan: InstallmentPlan, val progress: PlanProgress)

@HiltViewModel
class PlansViewModel @Inject constructor(repo: InstallmentRepository, private val manager: InstallmentManager) : ViewModel() {
    val plans = repo.observe().map { l -> l.map { PlanRow(it.plan, InstallmentEngine.progress(it.plan, it.postings)) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pause(id: Long) = viewModelScope.launch { manager.pause(id) }
    fun resume(id: Long) = viewModelScope.launch { manager.resume(id) }
    fun payOff(id: Long, sen: Long, note: String) = viewModelScope.launch { manager.payOff(id, sen, note) }
    fun delete(id: Long) = viewModelScope.launch { manager.delete(id) }
}

/** Everything that repeats: bills that carry on, and installments that end. */
@Composable
fun MonthlyScreen(onBill: (Long) -> Unit, onPlan: (Long) -> Unit, vm: PlansViewModel = hiltViewModel(), billsVm: BillsViewModel = hiltViewModel()) {
    val plans by vm.plans.collectAsStateWithLifecycle()
    val billsState by billsVm.state.collectAsStateWithLifecycle()
    val canRemind by billsVm.canRemind.collectAsStateWithLifecycle()
    val allow = allowReminders(billsVm.access, billsVm::refresh)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { billsVm.refresh() }
    var payOff by remember { mutableStateOf<PlanRow?>(null) }
    var delete by remember { mutableStateOf<PlanRow?>(null) }
    val list = plans ?: return
    val bills = billsState ?: return
    val nothing = list.isEmpty() && bills.bills.isEmpty()

    TabPage(
        stringResource(R.string.monthly_title),
        above = {
            if (nothing) {
                EmptyState(Mood.SLEEPY, stringResource(R.string.monthly_empty), stringResource(R.string.monthly_empty_hint)) { ChunkyButton(stringResource(R.string.add_bill), { onBill(0) }) }
            }
        },
    ) {
        BillsToPay()
        if (!nothing) BillsCard(
            bills, onBill, onAddAnyway = { billsVm.addAnyway(it) }, onNotPaid = { billsVm.notPaid(it) },
            onCardBill = { id, on -> billsVm.setCardBill(id, on) },
            onAllow = if (canRemind) null else allow,
        )
        list.forEach { row -> PlanCard(row, { onPlan(row.plan.id) }, { vm.pause(row.plan.id) }, { vm.resume(row.plan.id) }, { payOff = row }, { delete = row }) }
    }

    payOff?.let { row ->
        var text by remember(row.plan.id) { mutableStateOf(Money.toPlain(row.progress.remainingSen)) }
        val sen = Money.parse(text)?.takeIf { it > 0 }
        val note = stringResource(R.string.early_payoff_note)
        FormDialog(
            stringResource(R.string.pay_off_named, row.plan.title), stringResource(R.string.pay_off),
            { sen?.let { vm.payOff(row.plan.id, it, note) }; payOff = null }, { payOff = null }, enabled = sen != null,
        ) {
            Text(stringResource(R.string.pay_off_body))
            AmountField(text, { text = it }, stringResource(R.string.settlement_amount))
        }
    }
    delete?.let { row ->
        Ask(
            stringResource(R.string.delete_named, row.plan.title), stringResource(R.string.delete_plan_body), stringResource(R.string.delete),
            { vm.delete(row.plan.id); delete = null }, { delete = null }, danger = true,
        )
    }
}

@Composable
private fun PlanCard(row: PlanRow, onEdit: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onPayOff: () -> Unit, onDelete: () -> Unit) {
    val (plan, p) = row
    val day = OndiTheme.dates.fullDay
    val open = plan.status == PlanStatus.ACTIVE || plan.status == PlanStatus.PAUSED
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.kuih_lapis), null, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(plan.title, style = MaterialTheme.typography.titleLarge)
                Quiet(
                    when (plan.status) {
                        PlanStatus.ACTIVE -> p.nextDueDate?.let { stringResource(R.string.next_payment, Money.format(p.nextAmountSen), it.format(day)) }.orEmpty()
                        PlanStatus.PAUSED -> stringResource(R.string.paused_since, plan.pausedOn?.format(day).orEmpty())
                        PlanStatus.COMPLETED -> stringResource(R.string.all_paid)
                        PlanStatus.PAID_OFF -> stringResource(R.string.paid_off_early)
                    },
                )
            }
            val edit = stringResource(R.string.edit)
            val early = stringResource(R.string.pay_off_early)
            val remove = stringResource(R.string.delete)
            OverflowMenu(buildList {
                if (plan.status != PlanStatus.PAID_OFF) add(edit to onEdit)
                if (open) add(early to onPayOff)
                add(remove to onDelete)
            })
        }
        LapisBar(if (plan.status == PlanStatus.PAID_OFF) p.totalMonths else p.paidCount, p.totalMonths)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.paid_count, p.paidCount, p.totalMonths), Modifier.padding(end = 10.dp))
            if (open) Text(stringResource(R.string.amount_left, Money.format(p.remainingSen)), fontWeight = FontWeight.Bold)
        }
        if (plan.status == PlanStatus.ACTIVE) OutlinedButton(onClick = onPause) { Text(stringResource(R.string.pause)) }
        if (plan.status == PlanStatus.PAUSED) Button(onClick = onResume) { Text(stringResource(R.string.resume)) }
    }
}

data class PlanForm(
    val title: String = "",
    /** true: the user types the monthly amount; false: the total price. */
    val monthly: Boolean = false,
    val amount: String = "",
    val feeMode: FeeMode = FeeMode.NONE,
    val fee: String = "",
    val start: LocalDate = LocalDate.MIN,
    val billingDay: String = "1",
    val months: String = "12",
    val alreadyPaid: String = "",
    val categoryId: Long? = null,
    val method: PaymentMethod = PaymentMethod.CREDIT_CARD,
    val note: String = "",
    val loaded: Boolean = false,
    val hasHistory: Boolean = false,
    val saving: Boolean = false,
    val error: PlanProblem? = null,
    val done: Boolean = false,
) {
    val monthsInt: Int? get() = months.toIntOrNull()?.takeIf { it in 1..600 }
    val dayInt: Int? get() = billingDay.toIntOrNull()?.takeIf { it in 1..31 }
    private val base: Long? get() = Money.parse(amount)?.takeIf { it > 0 }
    /** Percent with two decimals is exactly basis points, so the money parser fits both fee kinds. */
    val feeValue: Long? get() = if (monthly || feeMode == FeeMode.NONE) 0 else Money.parse(fee)
    val principal: Long? get() = base?.let { b -> if (monthly) monthsInt?.let { b * it } else b }
    val total: Long? get() {
        val p = principal ?: return null
        return InstallmentEngine.totalPayable(p, if (monthly) FeeMode.NONE else feeMode, feeValue ?: return null, monthsInt ?: return null)
    }
    val canSave: Boolean get() = loaded && !saving && title.isNotBlank() && dayInt != null && categoryId != null && (total ?: 0) >= (monthsInt ?: Int.MAX_VALUE)
}

@HiltViewModel
class PlanEditViewModel @Inject constructor(
    private val repo: InstallmentRepository,
    private val manager: InstallmentManager,
    private val categoryRepo: CategoryRepository,
    private val clock: Clock,
) : ViewModel() {
    val categories = categoryRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val form = MutableStateFlow(PlanForm())
    private var editing: InstallmentPlan? = null

    fun load(id: Long) {
        if (form.value.loaded) return
        viewModelScope.launch {
            val existing = if (id == 0L) null else repo.get(id)
            editing = existing?.plan
            val today = AppTime.today(clock)
            form.value = existing?.plan?.let { p ->
                PlanForm(
                    p.title, false, Money.toPlain(p.principalSen), p.feeMode, if (p.feeMode == FeeMode.NONE) "" else Money.toPlain(p.feeValue),
                    p.startDate, "${p.billingDay}", "${p.totalMonths}", "", p.categoryId, p.paymentMethod, p.note,
                    loaded = true, hasHistory = existing.postings.isNotEmpty(),
                )
            } ?: PlanForm(start = today, billingDay = "${today.dayOfMonth}", categoryId = categoryRepo.idFor(DefaultCategories.INSTALLMENTS), loaded = true)
        }
    }

    fun change(f: (PlanForm) -> PlanForm) = form.update { f(it).copy(error = null) }

    fun save() = viewModelScope.launch {
        val f = form.value
        if (!f.canSave) return@launch
        form.update { it.copy(saving = true) }
        try {
            val base = editing
            val plan = InstallmentPlan(
                id = base?.id ?: 0, title = f.title.trim(), totalPayableSen = f.total ?: return@launch, principalSen = f.principal ?: return@launch,
                feeMode = if (f.monthly) FeeMode.NONE else f.feeMode, feeValue = f.feeValue ?: 0, startDate = f.start, billingDay = f.dayInt ?: return@launch,
                totalMonths = f.monthsInt ?: return@launch, categoryId = f.categoryId ?: return@launch, paymentMethod = f.method, note = f.note.trim(),
            )
            if (base == null) manager.create(plan, f.alreadyPaid.toIntOrNull() ?: 0) else manager.edit(plan)
            form.update { it.copy(done = true) }
        } catch (e: InvalidPlanException) {
            form.update { it.copy(saving = false, error = e.problem) }
        }
    }
}

private enum class PlanSheet { CATEGORY, METHOD, DATE }

@Composable
fun PlanEditScreen(id: Long, onBack: () -> Unit, vm: PlanEditViewModel = hiltViewModel()) {
    LaunchedEffect(id) { vm.load(id) }
    val f by vm.form.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<PlanSheet?>(null) }
    LaunchedEffect(f.done) { if (f.done) onBack() }

    SubScreen(
        title = stringResource(if (id == 0L) R.string.new_installment_plan else R.string.edit_plan), onBack = onBack,
        main = MainAction(stringResource(R.string.save_plan), f.canSave) { vm.save() }, notice = f.error?.text(LocalResources.current),
    ) { padding ->
        if (!f.loaded) return@SubScreen
        CardPage(padding) {
            SectionCard {
                OutlinedTextField(f.title, { v -> vm.change { it.copy(title = v.take(60)) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.what_is_it_for)) }, singleLine = true)
                if (id == 0L) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!f.monthly, { vm.change { it.copy(monthly = false) } }, { Text(stringResource(R.string.know_price)) })
                        FilterChip(f.monthly, { vm.change { it.copy(monthly = true) } }, { Text(stringResource(R.string.know_monthly)) })
                    }
                }
                AmountField(f.amount, { v -> vm.change { it.copy(amount = v) } }, stringResource(if (f.monthly) R.string.monthly_payment else R.string.price_before_fees))
                NumberField(f.months, { v -> vm.change { it.copy(months = v) } }, stringResource(R.string.number_of_months))
                if (!f.monthly) {
                    Text(stringResource(R.string.interest_or_fee), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(FeeMode.NONE to R.string.fee_none, FeeMode.FLAT_RATE_YEARLY to R.string.fee_flat, FeeMode.FIXED_TOTAL to R.string.fee_one_off).forEach { (m, label) ->
                            FilterChip(f.feeMode == m, { vm.change { it.copy(feeMode = m) } }, { Text(stringResource(label)) })
                        }
                    }
                    when (f.feeMode) {
                        FeeMode.NONE -> Unit
                        FeeMode.FLAT_RATE_YEARLY -> PercentField(f.fee, { v -> vm.change { it.copy(fee = v) } }, stringResource(R.string.flat_rate))
                        FeeMode.FIXED_TOTAL -> AmountField(f.fee, { v -> vm.change { it.copy(fee = v) } }, stringResource(R.string.total_fee))
                    }
                }
                val total = f.total
                val months = f.monthsInt
                if (total != null && months != null && total >= months) {
                    Text(stringResource(R.string.monthly_and_total, Money.format(InstallmentEngine.nextAmount(total, months)), Money.format(total)), fontWeight = FontWeight.Medium)
                }
            }
            SectionCard(stringResource(R.string.schedule)) {
                if (!f.hasHistory) PickerRow(stringResource(R.string.start_date), f.start.format(OndiTheme.dates.fullDay), { sheet = PlanSheet.DATE })
                NumberField(
                    f.billingDay, { v -> vm.change { it.copy(billingDay = v) } }, stringResource(R.string.billing_day), maxLength = 2,
                    hint = if ((f.dayInt ?: 0) > 28) stringResource(R.string.short_months) else null,
                )
                if (id == 0L) {
                    NumberField(
                        f.alreadyPaid, { v -> vm.change { it.copy(alreadyPaid = v) } }, stringResource(R.string.already_paid),
                        hint = stringResource(R.string.already_paid_hint, Retention.MONTHS),
                    )
                }
            }
            SectionCard(stringResource(R.string.record_as)) {
                PickerRow(stringResource(R.string.category), cats.firstOrNull { it.id == f.categoryId }?.let { "${it.icon}  ${it.label()}" } ?: stringResource(R.string.choose), { sheet = PlanSheet.CATEGORY })
                PickerRow(stringResource(R.string.payment_method), f.method.label(), { sheet = PlanSheet.METHOD })
            }
        }
    }
    when (sheet) {
        PlanSheet.CATEGORY -> CategorySheet(cats, f.categoryId, { c -> vm.change { it.copy(categoryId = c) } }, { sheet = null })
        // Banks leave installments out of a card's cashback, so there is no card to pick here.
        PlanSheet.METHOD -> PaymentSheet(f.method, null, emptyList(), { m, _ -> vm.change { it.copy(method = m) } }, { sheet = null })
        PlanSheet.DATE -> DateDialog(f.start, { d -> vm.change { it.copy(start = d, billingDay = "${d.dayOfMonth}") } }, { sheet = null })
        null -> Unit
    }
}
