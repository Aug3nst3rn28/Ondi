package my.ondi.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import kotlin.random.Random
import kotlinx.coroutines.delay
import my.ondi.R
import my.ondi.domain.habit.DayMark
import my.ondi.domain.habit.Habit
import my.ondi.domain.habit.Kuih
import my.ondi.domain.habit.Mood
import my.ondi.domain.habit.TrayDay
import my.ondi.ui.common.ButtonLook
import my.ondi.ui.common.ChunkyButton
import my.ondi.ui.common.Ondi
import my.ondi.ui.common.Window
import my.ondi.ui.common.art
import my.ondi.ui.common.label
import my.ondi.ui.theme.OndiTheme

/** The week as a tray with one space per day. Recording a day puts that day's kuih in it. */
@Composable
fun TrayCard(h: Habit, onNoSpend: (LocalDate, Boolean) -> Unit, onAddFor: (LocalDate) -> Unit) {
    val k = OndiTheme.colors
    var asked by remember { mutableStateOf<TrayDay?>(null) }
    Card(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = k.tray, contentColor = k.onTray),
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Text(
                when (h.streak) { 0 -> stringResource(R.string.tray_title); 1 -> stringResource(R.string.tray_one_day); else -> stringResource(R.string.tray_streak, h.streak) },
                Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            )
            Text(
                when {
                    h.canFillGap -> stringResource(R.string.tray_missed)
                    h.fullTrays > 0 -> pluralStringResource(R.plurals.tray_full_trays, h.fullTrays, h.fullTrays)
                    else -> stringResource(R.string.tray_how)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                h.week.forEach { d -> Slot(d, Modifier.weight(1f)) { asked = d } }
            }
            if (!h.todayDone) {
                ChunkyButton(stringResource(R.string.spent_nothing_today), { onNoSpend(h.today, true) }, Modifier.padding(top = 14.dp), ButtonLook.KAYA)
            }
        }
    }
    asked?.let { d -> DayDialog(d, onNoSpend, onAddFor) { asked = null } }
}

@Composable
private fun Slot(d: TrayDay, modifier: Modifier, onClick: () -> Unit) {
    val k = OndiTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val pop by animateFloatAsState(if (d.earned) 1f else 0f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessLow), label = "kuih")
    val dates = OndiTheme.dates
    val kuih = d.kuih.label(LocalResources.current)
    val what = when (d.mark) {
        DayMark.SPENDING -> stringResource(R.string.slot_earned, kuih)
        DayMark.NO_SPEND -> stringResource(R.string.slot_no_spending, kuih)
        DayMark.EMPTY -> stringResource(R.string.slot_empty)
        DayMark.FUTURE -> stringResource(R.string.slot_future)
    }
    val says = stringResource(R.string.pair, d.date.format(dates.day), what)
    // Recorded days have nothing to change here, and days to come can't be recorded.
    val opens = d.mark == DayMark.EMPTY || d.mark == DayMark.NO_SPEND
    Column(
        modifier.clip(shape).then(if (opens) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = says },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(44.dp).background(k.slotEdge, shape).padding(top = 3.dp).background(k.slot, shape)
                .then(if (d.isToday) Modifier.border(2.dp, k.onTray, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            // Seven to a row whatever the width, so on a narrow phone the kuih shrinks with its slot.
            if (pop > 0f) Image(painterResource(art(d.kuih)), null, Modifier.padding(2.dp).sizeIn(maxWidth = 36.dp, maxHeight = 36.dp).graphicsLayer { scaleX = pop; scaleY = pop })
        }
        Text(d.date.format(dates.weekdayLetter), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun DayDialog(d: TrayDay, onNoSpend: (LocalDate, Boolean) -> Unit, onAddFor: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val marked = d.mark == DayMark.NO_SPEND
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(d.date.format(OndiTheme.dates.day)) },
        text = { Text(stringResource(if (marked) R.string.day_marked else R.string.day_empty)) },
        confirmButton = {
            if (marked) TextButton(onClick = onDismiss) { Text(stringResource(R.string.keep_it)) }
            else TextButton(onClick = { onDismiss(); onAddFor(d.date) }) { Text(stringResource(R.string.add_an_expense)) }
        },
        dismissButton = {
            TextButton(onClick = { onDismiss(); onNoSpend(d.date, !marked) }) { Text(stringResource(if (marked) R.string.remove_the_mark else R.string.spent_nothing)) }
        },
    )
}

private class Bit(r: Random, colors: List<Color>) {
    val x = r.nextFloat()
    val delay = r.nextFloat() * 0.25f
    val drift = (r.nextFloat() - 0.5f) * 0.25f
    val spin = r.nextFloat() * 900f - 450f
    val long = 10 + r.nextFloat() * 8
    val color = colors[r.nextInt(colors.size)]
}

/** Shown once a day, the moment today is recorded. Goes away by itself, or on a tap. */
@Composable
fun DayDoneOverlay(h: Habit, onDone: () -> Unit) {
    val k = OndiTheme.colors
    val fall = remember { Animatable(0f) }
    val pop = remember { Animatable(0.6f) }
    val haptics = LocalHapticFeedback.current
    val a11y = LocalAccessibilityManager.current
    val bits = remember(h) {
        val r = Random(h.today.toEpochDay())
        val colors = listOf(k.lapis, k.kaya, Color(0xFF5B7BF0), Color(0xFF2FA866), Color.White)
        List(70) { Bit(r, colors) }
    }
    LaunchedEffect(h) { fall.animateTo(1f, tween(2_600, easing = LinearEasing)) }
    LaunchedEffect(h) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(h) {
        // People who asked Android for more reading time get it.
        delay(a11y?.calculateRecommendedTimeoutMillis(3_200, containsText = true) ?: 3_200L)
        onDone()
    }
    Box(
        Modifier.fillMaxSize().background(Color(0x7A0A3B20))
            .clickable(interactionSource = null, indication = null, onClickLabel = stringResource(R.string.close), onClick = onDone),
        contentAlignment = Alignment.Center,
    ) {
        // Coconut shreds, in every colour of the stall.
        Canvas(Modifier.fillMaxSize()) {
            bits.forEach { b ->
                val t = ((fall.value - b.delay) / 0.75f).coerceIn(0f, 1f)
                if (t > 0f && t < 1f) {
                    val at = Offset((b.x + b.drift * t) * size.width, (-0.05f + 1.1f * t * (0.55f + 0.45f * t)) * size.height)
                    val s = Size(b.long.dp.toPx(), 5.dp.toPx())
                    rotate(b.spin * t, at) { drawRoundRect(b.color, at - Offset(s.width / 2, s.height / 2), s, CornerRadius(s.height / 2, s.height / 2)) }
                }
            }
        }
        val popping = Modifier.padding(horizontal = 32.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
        // Ondi stands on the card, or next to it when there is no height for both.
        if (Window.isShort) {
            Row(popping.widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically) {
                Ondi(Mood.PARTY, 132.dp, Modifier.zIndex(1f).offset(x = 14.dp))
                DoneCard(h, 60.dp, Modifier.weight(1f))
            }
        } else {
            Column(popping.widthIn(max = 380.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Ondi(Mood.PARTY, 164.dp, Modifier.zIndex(1f).offset(y = 22.dp))
                DoneCard(h, 84.dp, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DoneCard(h: Habit, kuihSize: Dp, modifier: Modifier) {
    val kuih = Kuih.of(h.today)
    val full = h.leftInTray == 0
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large).padding(24.dp).padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (full) stringResource(R.string.done_full_title) else stringResource(R.string.done_title, kuih.label(LocalResources.current)),
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        )
        Text(
            when {
                full -> stringResource(R.string.done_full_body)
                h.streak >= 2 -> stringResource(R.string.done_streak, h.streak, h.leftInTray)
                else -> stringResource(R.string.done_first, h.leftInTray)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Image(painterResource(art(kuih)), null, Modifier.padding(top = 8.dp).size(kuihSize))
    }
}
