package my.ondi.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import my.ondi.R
import my.ondi.domain.card.CreditCard
import my.ondi.domain.model.Category
import my.ondi.domain.model.PaymentMethod

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickerSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // Half of a short window shows nothing useful, so there the sheet opens all the way.
    val stops = if (Window.isShort) setOf(SheetValue.Hidden, SheetValue.Expanded) else setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, stops)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
            content()
        }
    }
}

@Composable
fun CategorySheet(
    categories: List<Category>, selectedId: Long?, onPick: (Long) -> Unit, onDismiss: () -> Unit,
    title: String = stringResource(R.string.category), canAdd: Boolean = true,
) {
    // Keep showing an archived category on something that already uses it.
    val shown = categories.filter { !it.archived || it.id == selectedId }
    PickerSheet(title, onDismiss) { CategoryGrid(shown, selectedId, { onPick(it); onDismiss() }, canAdd = canAdd) }
}

/**
 * The user's own cards first, then every other way to pay. A card is picked together with [PaymentMethod.CREDIT_CARD].
 * [filtering] is for searching past payments, where "Credit card" means all of them instead of the ones the app doesn't track.
 */
@Composable
fun PaymentSheet(
    method: PaymentMethod?, cardId: Long?, cards: List<CreditCard>, onPick: (PaymentMethod, Long?) -> Unit, onDismiss: () -> Unit, filtering: Boolean = false,
) {
    PickerSheet(stringResource(R.string.payment_method), onDismiss) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cards.forEach { c ->
                FilterChip(cardId == c.id, { onPick(PaymentMethod.CREDIT_CARD, c.id); onDismiss() }, { Text(c.name) }, leadingIcon = { CardSwatch(c.colorArgb) })
            }
            PaymentMethod.entries.forEach { m ->
                val label = if (m == PaymentMethod.CREDIT_CARD && cards.isNotEmpty() && !filtering) stringResource(R.string.pay_other_credit_card) else m.label()
                FilterChip(m == method && cardId == null, { onPick(m, null); onDismiss() }, { Text(label) })
            }
        }
    }
}

/** A tiny card in the user's chosen colour, so two cards are easy to tell apart. */
@Composable
fun CardSwatch(argb: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp, 16.dp).background(Color(argb), RoundedCornerShape(4.dp))) {
        Box(Modifier.padding(start = 4.dp, top = 5.dp).size(6.dp, 5.dp).background(Color(0xFFFFC93C), RoundedCornerShape(1.dp)))
    }
}

private fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** [earliest] is for dates of records: anything older would only be deleted again. A short window gets a field to type in instead of the calendar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit, earliest: LocalDate? = null) {
    val allowed = remember(earliest) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = earliest == null || utcTimeMillis >= earliest.utcMillis()
            override fun isSelectableYear(year: Int) = earliest == null || year >= earliest.year
        }
    }
    // The picker works in UTC midnights whatever the time zone.
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.utcMillis(), initialDisplayMode = if (Window.isShort) DisplayMode.Input else DisplayMode.Picker, selectableDates = allowed,
    )
    val picked = state.selectedDateMillis
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    if (picked != null) onPick(Instant.ofEpochMilli(picked).atZone(ZoneOffset.UTC).toLocalDate())
                    onDismiss()
                },
                enabled = picked != null && allowed.isSelectableDate(picked),
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state = state, modifier = Modifier.verticalScroll(rememberScrollState())) }
}

/** The clock face where it fits, two fields where it doesn't. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { if (Window.isShort) TimeInput(state = state) else TimePicker(state = state) },
    )
}
