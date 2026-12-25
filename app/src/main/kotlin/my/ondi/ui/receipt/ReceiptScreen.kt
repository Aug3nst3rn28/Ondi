package my.ondi.ui.receipt

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.data.prefs.SettingsStore
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.card.CreditCard
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Allocation
import my.ondi.domain.money.CashRounding
import my.ondi.domain.money.Money
import my.ondi.domain.receipt.BillCharges
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.ParsedItem
import my.ondi.domain.receipt.ParsedReceipt
import my.ondi.domain.receipt.ReceiptCalculator
import my.ondi.domain.receipt.ReceiptSummary
import my.ondi.domain.receipt.ReviewItem
import my.ondi.domain.receipt.TaxLine
import my.ondi.domain.receipt.TaxMode
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.ExpenseRepository
import my.ondi.domain.usecase.CategoryGuess
import my.ondi.domain.usecase.CheckManualDuplicate
import my.ondi.receipt.ReceiptPhoto
import my.ondi.receipt.ReceiptScanner
import my.ondi.ui.common.AmountField
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CardPage
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.DateDialog
import my.ondi.ui.common.FormDialog
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.Notice
import my.ondi.ui.common.Ondi
import my.ondi.ui.common.PaymentSheet
import my.ondi.ui.common.PickerRow
import my.ondi.ui.common.PickerTile
import my.ondi.ui.common.Quiet
import my.ondi.ui.common.SectionCard
import my.ondi.ui.common.ShowMessage
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.Tiles
import my.ondi.ui.common.Window
import my.ondi.ui.common.label
import my.ondi.ui.common.likelyCard
import my.ondi.ui.common.paidWith
import my.ondi.ui.common.percent
import my.ondi.ui.theme.OndiTheme

enum class ScanStep { CAPTURE, READING, REVIEW, DONE }

data class ReceiptState(
    val step: ScanStep = ScanStep.CAPTURE,
    val merchant: String = "",
    val date: LocalDate = LocalDate.MIN,
    val time: LocalTime = LocalTime.NOON,
    /** The printed date, when it is from before the months that are kept. */
    val tooOld: LocalDate? = null,
    val method: PaymentMethod = PaymentMethod.TNG_EWALLET,
    val cardId: Long? = null,
    val items: List<ReviewItem> = emptyList(),
    val charges: BillCharges = BillCharges(),
    val taxes: List<TaxLine> = emptyList(),
    val taxMode: TaxMode = TaxMode.PROPORTIONAL,
    val printedTotalSen: Long? = null,
    val saving: Boolean = false,
    @param:StringRes val message: Int? = null,
    val duplicateOf: Expense? = null,
    val confirmMismatch: Boolean = false,
) {
    val summary: ReceiptSummary get() = ReceiptCalculator.calculate(items, charges, taxMode)
    /** Everything on the bill, ignoring ticks and tax choices, to compare against the printed total. */
    val mismatchSen: Long? get() = printedTotalSen?.let { printed ->
        val all = items.sumOf { it.netSen } - charges.discountSen + charges.serviceChargeSen +
            (if (charges.taxInclusive) 0 else charges.taxSen) + charges.roundingSen
        (printed - all).takeIf { it != 0L }
    }
}

/** The photo and its text live only as long as it takes to read them. What gets saved is one expense for each category. */
@HiltViewModel
class ReceiptViewModel @Inject constructor(
    private val scanner: ReceiptScanner,
    private val expenses: ExpenseRepository,
    private val categoryRepo: CategoryRepository,
    private val cardRepo: CardRepository,
    private val findDuplicate: CheckManualDuplicate,
    private val settings: SettingsStore,
    private val clock: Clock,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val state = MutableStateFlow(ReceiptState())
    val categories = categoryRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cards = cardRepo.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val earliest: LocalDate get() = Retention.oldestDay(AppTime.today(clock))

    fun change(f: (ReceiptState) -> ReceiptState) = state.update(f)
    fun changeItem(index: Int, f: (ReviewItem) -> ReviewItem) =
        change { s -> s.copy(items = s.items.mapIndexed { i, it -> if (i == index) f(it) else it }) }

    /** [totalName] is what to call a line that stands for the whole receipt, in the language on screen. */
    fun fromGallery(uri: Uri, totalName: String) = viewModelScope.launch {
        change { it.copy(step = ScanStep.READING) }
        try {
            read(ReceiptPhoto.open(context, uri), totalName)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            change { it.copy(step = ScanStep.CAPTURE, message = R.string.photo_failed) }
        }
    }

    fun fromCamera(bitmap: Bitmap, totalName: String) = viewModelScope.launch { change { it.copy(step = ScanStep.READING) }; read(bitmap, totalName) }

    private suspend fun read(photo: Bitmap, totalName: String) {
        val parsed = try {
            scanner.scan(photo)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ParsedReceipt() // still lets the user type the items in
        }
        val cats = categories.first { it.isNotEmpty() }.filter { !it.archived }
        fun byName(n: String?) = cats.firstOrNull { it.name == n }?.id
        val merchantCategory = parsed.merchant?.let { m -> expenses.lastCategoryFor(m)?.takeIf { id -> cats.any { it.id == id } } ?: byName(CategoryGuess.forMerchant(m)) }
        val misc = categoryRepo.idFor(DefaultCategories.MISC)
        val now = clock.instant().atZone(AppTime.ZONE)
        val today = now.toLocalDate()
        val printed = parsed.date?.takeIf { it <= today }
        val usable = printed?.takeIf { it >= Retention.oldestDay(today) }
        val last = settings.current()
        val known = cardRepo.observeAll().first()
        val method = parsed.payment ?: last.lastPaymentMethod
        val onlyTotal = parsed.items.isEmpty()
        state.value = ReceiptState(
            step = ScanStep.REVIEW,
            merchant = parsed.merchant.orEmpty(),
            date = usable ?: today,
            time = parsed.time ?: if (parsed.date == null) now.toLocalTime() else LocalTime.NOON,
            tooOld = printed.takeIf { usable == null },
            method = method,
            cardId = if (method != PaymentMethod.CREDIT_CARD) null else last.lastCardId?.takeIf { id -> known.any { it.id == id } } ?: likelyCard(method, known),
            // Nothing readable but the total: still worth one entry.
            items = parsed.items.ifEmpty { listOfNotNull(parsed.totalSen?.let { ParsedItem(parsed.merchant ?: totalName, 1000, it, it) }) }.map {
                ReviewItem(
                    if (it.name == ParsedReceipt.UNNAMED) "" else it.name, it.quantityMilli, it.unitPriceSen, it.lineTotalSen, true,
                    merchantCategory ?: byName(CategoryGuess.forMerchant(it.name)) ?: misc, it.discountSen,
                )
            },
            charges = if (onlyTotal) BillCharges() else BillCharges(parsed.discountSen, parsed.serviceChargeSen, parsed.taxSen, parsed.roundingSen, parsed.taxInclusive),
            taxes = parsed.taxes,
            printedTotalSen = parsed.totalSen,
            message = if (!onlyTotal) null else if (parsed.totalSen != null) R.string.only_total_read else R.string.nothing_read,
        )
    }

    /** The items can't be trusted but the total can: keep one line for the whole receipt. */
    fun useReceiptTotal(totalName: String) = change { s ->
        val total = s.printedTotalSen ?: return@change s
        val category = s.items.groupingBy { it.categoryId }.eachCount().maxByOrNull { it.value }?.key ?: return@change s
        s.copy(items = listOf(ReviewItem(s.merchant.ifEmpty { totalName }, 1000, total, total, true, category)), charges = BillCharges(), confirmMismatch = false)
    }

    fun save(ignoreDuplicate: Boolean = false, ignoreMismatch: Boolean = false) = viewModelScope.launch {
        val s = state.value
        // Never save a wrong amount quietly. If some items were unticked on purpose, the sums aren't meant to match.
        if (!ignoreMismatch && !ignoreDuplicate && s.mismatchSen != null && s.items.all { it.selected }) {
            change { it.copy(confirmMismatch = true) }
            return@launch
        }
        val sum = s.summary
        if (s.saving || sum.totalSen <= 0) return@launch
        change { it.copy(saving = true, duplicateOf = null, confirmMismatch = false) }
        val at = s.date.atTime(s.time).atZone(AppTime.ZONE).toInstant().toEpochMilli()
        val duplicate = if (ignoreDuplicate) null else findDuplicate(sum.totalSen, at, s.merchant)
        if (duplicate != null) {
            change { it.copy(saving = false, duplicateOf = duplicate) }
            return@launch
        }
        val parts = sum.byCategory(s.items, categoryRepo.idFor(DefaultCategories.TAX)).map { (category, sen) ->
            Expense(amountSen = sen, categoryId = category, paymentMethod = s.method, occurredAt = at, merchant = s.merchant, source = ExpenseSource.RECEIPT, cardId = s.cardId)
        }
        expenses.saveReceipt(parts)
        settings.setLastPayment(s.method, s.cardId)
        change { it.copy(step = ScanStep.DONE) }
    }
}

@Composable
fun ReceiptScreen(onBack: () -> Unit, vm: ReceiptViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val totalName = stringResource(R.string.receipt_total)
    LaunchedEffect(s.step) { if (s.step == ScanStep.DONE) onBack() }
    ShowMessage(s.message) { m -> vm.change { if (it.message == m) it.copy(message = null) else it } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { vm.fromGallery(it, totalName) } }
    val openGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val reviewing = s.step == ScanStep.REVIEW

    SubScreen(
        title = stringResource(if (reviewing) R.string.check_items else R.string.scan_receipt), onBack = onBack,
        actions = { if (reviewing) TextButton(onClick = { vm.change { ReceiptState() } }) { Text(stringResource(R.string.retake)) } },
        main = if (reviewing) saveAction(s) { vm.save() } else null,
    ) { padding ->
        when (s.step) {
            ScanStep.CAPTURE -> CaptureStep(padding, { vm.fromCamera(it, totalName) }, openGallery) { vm.change { it.copy(message = R.string.camera_unavailable) } }
            ScanStep.READING, ScanStep.DONE -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Ondi(Mood.READING, if (Window.isShort) 96.dp else 160.dp)
                    Text(stringResource(R.string.reading_receipt), style = MaterialTheme.typography.headlineSmall)
                    CircularProgressIndicator()
                    Quiet(stringResource(R.string.photo_not_saved))
                }
            }
            ScanStep.REVIEW -> ReviewStep(s, cats, cards, vm.earliest, padding, vm::change, vm::changeItem)
        }
    }
    if (s.confirmMismatch) {
        Ask(
            stringResource(R.string.mismatch_title), stringResource(R.string.mismatch_body, Money.format(s.printedTotalSen ?: 0), Money.format(s.summary.totalSen)),
            stringResource(R.string.use_receipt_total), { vm.useReceiptTotal(totalName) }, { vm.change { it.copy(confirmMismatch = false) } }, dismiss = stringResource(R.string.go_back),
            extra = { TextButton(onClick = { vm.save(ignoreMismatch = true) }) { Text(stringResource(R.string.save_as_is)) } },
        )
    }
    s.duplicateOf?.let { d ->
        val what = stringResource(R.string.and_then, d.merchant.ifEmpty { stringResource(R.string.an_expense) }, AppTime.dateOf(d.occurredAt).format(OndiTheme.dates.day))
        Ask(
            stringResource(R.string.already_recorded), stringResource(R.string.same_amount_exists, what), stringResource(R.string.save_anyway),
            { vm.save(ignoreDuplicate = true) }, { vm.change { it.copy(duplicateOf = null) } }, dismiss = stringResource(R.string.go_back),
        )
    }
}

@Composable
private fun saveAction(s: ReceiptState, onSave: () -> Unit): MainAction {
    val total = s.summary.totalSen
    val n = s.items.count { it.selected }
    return MainAction(pluralStringResource(R.plurals.save_items, n, n, Money.format(total)), total > 0 && !s.saving, onSave)
}

@Composable
private fun CaptureStep(padding: PaddingValues, onPhoto: (Bitmap) -> Unit, onGallery: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    if (granted) {
        CameraCapture(onPhoto, onGallery, onError, Modifier.padding(top = padding.calculateTopPadding()))
    } else {
        CardPage(padding) {
            SectionCard(stringResource(R.string.take_or_choose)) {
                Text(stringResource(R.string.photo_privacy))
                ChunkyButton(stringResource(R.string.use_camera), { ask.launch(Manifest.permission.CAMERA) })
                OutlinedButton(onClick = onGallery) { Text(stringResource(R.string.choose_from_gallery)) }
            }
        }
    }
}

private sealed interface ReceiptDialog {
    data class Item(val index: Int) : ReceiptDialog
    data class ItemCategory(val index: Int) : ReceiptDialog
    data object AllCategory : ReceiptDialog
    data object Charges : ReceiptDialog
    data object Method : ReceiptDialog
    data object Date : ReceiptDialog
}

@Composable
private fun ReviewStep(
    s: ReceiptState, cats: List<Category>, cards: List<CreditCard>, earliest: LocalDate, padding: PaddingValues,
    change: ((ReceiptState) -> ReceiptState) -> Unit, changeItem: (Int, (ReviewItem) -> ReviewItem) -> Unit,
) {
    var dialog by remember { mutableStateOf<ReceiptDialog?>(null) }
    val dates = OndiTheme.dates
    val close = { dialog = null }
    CardPage(padding) {
        s.mismatchSen?.let { diff ->
            Notice(Mood.WORRIED, stringResource(if (diff > 0) R.string.lines_short else R.string.lines_over, Money.format(s.printedTotalSen ?: 0), Money.format(abs(diff))))
        }
        s.tooOld?.let { Notice(Mood.READING, stringResource(R.string.receipt_too_old, it.format(dates.fullDay), Retention.MONTHS)) }
        SectionCard {
            OutlinedTextField(s.merchant, { v -> change { it.copy(merchant = v.take(80)) } }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.merchant)) }, singleLine = true)
            Tiles(minWidth = 124.dp) {
                PickerTile(stringResource(R.string.date), s.date.format(dates.day)) { dialog = ReceiptDialog.Date }
                PickerTile(stringResource(R.string.paid_with), paidWith(s.method, s.cardId, cards, LocalResources.current), wraps = true) { dialog = ReceiptDialog.Method }
            }
        }
        ItemsCard(s, cats, change, changeItem) { dialog = it }
        ChargesCard(s, cats, { m -> change { it.copy(taxMode = m) } }) { dialog = ReceiptDialog.Charges }
    }

    when (val d = dialog) {
        is ReceiptDialog.Item -> s.items.getOrNull(d.index)?.let { item ->
            ItemDialog(
                item, cats.firstOrNull { it.id == item.categoryId },
                onSave = { new -> changeItem(d.index) { new }; close() },
                onRemove = { change { st -> st.copy(items = st.items.filterIndexed { i, _ -> i != d.index }) }; close() },
                onCategory = { new -> changeItem(d.index) { new }; dialog = ReceiptDialog.ItemCategory(d.index) },
                onDismiss = { if (item.name.isEmpty() && item.lineTotalSen == 0L) change { st -> st.copy(items = st.items.filterIndexed { i, _ -> i != d.index }) }; close() },
            )
        }
        is ReceiptDialog.ItemCategory -> CategorySheet(cats, s.items.getOrNull(d.index)?.categoryId, { id -> changeItem(d.index) { it.copy(categoryId = id) } }, close)
        ReceiptDialog.AllCategory -> CategorySheet(
            cats, null, { id -> change { st -> st.copy(items = st.items.map { if (it.selected) it.copy(categoryId = id) else it }) } }, close, stringResource(R.string.category_for_ticked),
        )
        ReceiptDialog.Charges -> ChargesDialog(s, { c -> change { it.copy(charges = c) }; close() }, close)
        ReceiptDialog.Method -> PaymentSheet(s.method, s.cardId, cards, { m, card -> change { it.copy(method = m, cardId = card) } }, close)
        ReceiptDialog.Date -> DateDialog(s.date, { x -> change { it.copy(date = x, tooOld = null) } }, close, earliest)
        null -> Unit
    }
}

@Composable
private fun ItemsCard(
    s: ReceiptState, cats: List<Category>, change: ((ReceiptState) -> ReceiptState) -> Unit, changeItem: (Int, (ReviewItem) -> ReviewItem) -> Unit, open: (ReceiptDialog) -> Unit,
) {
    SectionCard(stringResource(R.string.items)) {
        val all = s.items.isNotEmpty() && s.items.all { it.selected }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { change { st -> st.copy(items = st.items.map { it.copy(selected = !all) }) } }, enabled = s.items.isNotEmpty()) { Text(stringResource(if (all) R.string.untick_all else R.string.tick_all)) }
            OutlinedButton(onClick = { open(ReceiptDialog.AllCategory) }, enabled = s.items.any { it.selected }) { Text(stringResource(R.string.set_category_ticked)) }
        }
        s.items.forEachIndexed { i, item ->
            val c = cats.firstOrNull { it.id == item.categoryId }
            InfoRow(
                title = item.name.ifEmpty { stringResource(R.string.unnamed_item) },
                subtitle = listOfNotNull(
                    if (item.quantityMilli != 1000L) "${qty(item.quantityMilli)} × ${Money.format(item.unitPriceSen)}" else null,
                    if (item.discountSen > 0) stringResource(R.string.less_discount, Money.format(item.lineTotalSen), Money.format(item.discountSen)) else null,
                    c?.let { "${it.icon} ${it.label()}" },
                ).joinToString("\n"),
                onClick = { open(ReceiptDialog.Item(i)) },
                leading = { Checkbox(item.selected, { on -> changeItem(i) { it.copy(selected = on) } }) },
                amount = Money.format(item.netSen),
            )
        }
        TextButton(onClick = {
            val index = s.items.size
            val cat = s.items.lastOrNull()?.categoryId ?: cats.firstOrNull { it.name == DefaultCategories.MISC }?.id ?: cats.firstOrNull()?.id
            if (cat != null) {
                change { it.copy(items = it.items + ReviewItem("", 1000, 0, 0, true, cat)) }
                open(ReceiptDialog.Item(index))
            }
        }) { Text(stringResource(R.string.add_item)) }
    }
}

@Composable
private fun ChargesCard(s: ReceiptState, cats: List<Category>, onMode: (TaxMode) -> Unit, onEdit: () -> Unit) {
    val sum = s.summary
    val words = LocalResources.current
    val taxName = s.taxes.joinToString(" + ") { t -> t.kind.label(words) + (t.rateBps?.let { " ${percent(it)}" } ?: "") }.ifEmpty { stringResource(R.string.tax_sst) }
    SectionCard(stringResource(R.string.tax_and_charges)) {
        Column {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(TaxMode.PROPORTIONAL to R.string.tax_spread, TaxMode.SEPARATE to R.string.tax_separate, TaxMode.OFF to R.string.tax_leave_out).forEach { (m, label) ->
                    FilterChip(s.taxMode == m, { onMode(m) }, { Text(stringResource(label)) })
                }
            }
            Quiet(
                when (s.taxMode) {
                    TaxMode.PROPORTIONAL -> stringResource(R.string.tax_spread_hint)
                    TaxMode.SEPARATE -> stringResource(R.string.tax_separate_hint, cats.firstOrNull { it.name == DefaultCategories.TAX }?.label() ?: stringResource(R.string.category_tax))
                    TaxMode.OFF -> stringResource(R.string.tax_leave_out_hint)
                },
            )
        }
        SumLine(stringResource(R.string.subtotal), sum.subtotalSen)
        if (sum.discountSen > 0) SumLine(stringResource(R.string.discount), -sum.discountSen)
        SumLine(stringResource(R.string.service_charge), sum.serviceChargeSen)
        SumLine(if (s.charges.taxInclusive) stringResource(R.string.already_in_prices, taxName) else taxName, if (s.charges.taxInclusive) s.charges.taxSen else sum.taxSen)
        SumLine(stringResource(R.string.rounding), sum.roundingSen)
        SumLine(stringResource(R.string.total), sum.totalSen, bold = true)
        OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.edit_tax)) }
    }
}

@Composable
private fun SumLine(label: String, sen: Long, bold: Boolean = false) {
    val w = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Text(label, Modifier.weight(1f), fontWeight = w); Text(Money.format(sen), fontWeight = w) }
}

private fun qty(milli: Long): String = if (milli % 1000 == 0L) "${milli / 1000}" else "${milli / 1000}.${(milli % 1000).toString().padStart(3, '0')}".trimEnd('0')

private fun parseQty(s: String): Long? {
    val p = s.split('.')
    if (p.size > 2 || p[0].length > 4 || (p.size == 2 && p[1].length > 3)) return null
    val whole = p[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    val frac = if (p.size == 2) p[1].padEnd(3, '0').toLongOrNull() ?: return null else 0
    return (whole * 1000 + frac).takeIf { it > 0 }
}

@Composable
private fun ItemDialog(item: ReviewItem, category: Category?, onSave: (ReviewItem) -> Unit, onRemove: () -> Unit, onCategory: (ReviewItem) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(item.name) }
    var qtyText by remember { mutableStateOf(qty(item.quantityMilli)) }
    var price by remember { mutableStateOf(if (item.unitPriceSen == 0L) "" else Money.toPlain(item.unitPriceSen)) }
    var discount by remember { mutableStateOf(if (item.discountSen == 0L) "" else Money.toPlain(item.discountSen)) }
    val q = parseQty(qtyText)
    val p = Money.parse(price)
    val d = if (discount.isBlank()) 0L else Money.parse(discount)
    // Untouched numbers keep the printed line total, which can differ by a sen from quantity x price.
    fun edited(): ReviewItem? {
        if (q == null || p == null || d == null) return null
        val total = if (q == item.quantityMilli && p == item.unitPriceSen) item.lineTotalSen else MalaysianReceiptParser.lineOf(q, p)
        if (d > total) return null
        return item.copy(name = name.trim(), quantityMilli = q, unitPriceSen = p, lineTotalSen = total, discountSen = d)
    }
    FormDialog(
        stringResource(R.string.edit_item), stringResource(R.string.done), { edited()?.let(onSave) }, onDismiss, enabled = edited() != null,
        extra = { TextButton(onClick = onRemove) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) } },
    ) {
        OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.name)) }, singleLine = true)
        Tiles(minWidth = 108.dp) {
            OutlinedTextField(
                qtyText, { v -> if (v.length <= 8 && v.all { it.isDigit() || it == '.' }) qtyText = v }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.quantity)) }, isError = q == null, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            AmountField(price, { price = it }, stringResource(R.string.price_each))
        }
        AmountField(discount, { discount = it }, stringResource(R.string.item_discount), error = if (q != null && p != null && edited() == null) stringResource(R.string.discount_too_big) else null)
        edited()?.let { Text(stringResource(R.string.you_paid, Money.format(it.netSen))) }
        PickerRow(stringResource(R.string.category), category?.let { "${it.icon}  ${it.label()}" } ?: stringResource(R.string.choose), { onCategory(edited() ?: item) })
    }
}

@Composable
private fun ChargesDialog(s: ReceiptState, onSave: (BillCharges) -> Unit, onDismiss: () -> Unit) {
    val c = s.charges
    fun show(v: Long) = if (v == 0L) "" else Money.toPlain(v)
    var discount by remember { mutableStateOf(show(c.discountSen)) }
    var service by remember { mutableStateOf(show(c.serviceChargeSen)) }
    var tax by remember { mutableStateOf(show(c.taxSen)) }
    var inclusive by remember { mutableStateOf(c.taxInclusive) }
    var rounding by remember { mutableStateOf(c.roundingSen) }
    val items = s.items.sumOf { it.netSen }
    fun sen(t: String): Long? = if (t.isBlank()) 0 else Money.parse(t)
    val values = listOf(sen(discount), sen(service), sen(tax))
    val base = (items - (values[0] ?: 0)).coerceAtLeast(0)
    val beforeRounding = base + (values[1] ?: 0) + (if (inclusive) 0 else values[2] ?: 0)
    FormDialog(
        stringResource(R.string.tax_and_charges), stringResource(R.string.done), onDismiss = onDismiss, enabled = values.all { it != null },
        onDone = {
            // If rounding is on, keep it right for the edited amounts.
            val r = if (rounding == 0L) 0 else if (beforeRounding == items - c.discountSen + c.serviceChargeSen + (if (c.taxInclusive) 0 else c.taxSen)) rounding else CashRounding.adjustment(beforeRounding)
            onSave(BillCharges(values[0] ?: 0, values[1] ?: 0, values[2] ?: 0, r, inclusive))
        },
    ) {
        AmountField(discount, { discount = it }, stringResource(R.string.bill_discount))
        AmountField(service, { service = it }, stringResource(R.string.service_charge))
        TextButton(onClick = { service = show(Allocation.scale(base, 10, 100)) }) { Text(stringResource(R.string.use_percent, "10%")) }
        AmountField(tax, { tax = it }, stringResource(R.string.tax_field))
        Row {
            TextButton(onClick = { tax = show(Allocation.scale(base, 6, 100)) }) { Text(stringResource(R.string.use_percent, "6%")) }
            TextButton(onClick = { tax = show(Allocation.scale(base, 8, 100)) }) { Text(stringResource(R.string.use_percent, "8%")) }
        }
        InfoRow(stringResource(R.string.prices_include_tax), trailing = { Switch(inclusive, { inclusive = it }) })
        InfoRow(
            stringResource(R.string.round_5_sen), subtitle = stringResource(R.string.round_5_sen_hint, Money.format(rounding)),
            trailing = { Switch(rounding != 0L, { on -> rounding = if (on) CashRounding.adjustment(beforeRounding) else 0 }) },
        )
    }
}
