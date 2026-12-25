package my.ondi.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.habit.Kuih
import my.ondi.domain.habit.Mood
import my.ondi.domain.model.Category
import my.ondi.ui.theme.OndiTheme

private val PRESS_DEPTH = 4.dp

/** A slab with a darker bottom edge that sinks when pressed. */
@Composable
private fun Pressable(
    onClick: () -> Unit, face: Color, edge: Color, shape: Shape, modifier: Modifier,
    enabled: Boolean, border: Color?, content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sink by animateDpAsState(if (pressed && enabled) PRESS_DEPTH else 0.dp, tween(80), label = "press")
    Box(
        modifier.clip(shape).background(edge)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier.padding(bottom = PRESS_DEPTH).offset { IntOffset(0, sink.roundToPx()) }.background(face, shape)
                .then(if (border != null) Modifier.border(2.dp, border, shape) else Modifier),
            contentAlignment = Alignment.Center, content = content,
        )
    }
}

enum class ButtonLook { MAIN, QUIET, KAYA }

@Composable
fun ChunkyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, look: ButtonLook = ButtonLook.MAIN, enabled: Boolean = true) {
    val m = MaterialTheme.colorScheme
    val k = OndiTheme.colors
    val quiet = look == ButtonLook.QUIET
    val face = when { !enabled -> m.surfaceVariant; look == ButtonLook.MAIN -> m.primary; quiet -> m.surfaceContainerLow; else -> k.kaya }
    val edge = when { !enabled || quiet -> m.outlineVariant; look == ButtonLook.MAIN -> k.primaryEdge; else -> k.kayaEdge }
    val ink = when { !enabled -> m.onSurfaceVariant; look == ButtonLook.MAIN -> m.onPrimary; quiet -> m.primary; else -> k.onKaya }
    Pressable(onClick, face, edge, RoundedCornerShape(18.dp), modifier.heightIn(min = 52.dp), enabled, if (quiet && enabled) m.outlineVariant else null) {
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 10.dp), color = ink, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

/** The yellow add button that floats over the lists. */
@Composable
fun ChunkyFab(@DrawableRes icon: Int, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val k = OndiTheme.colors
    Pressable(onClick, k.kaya, k.kayaEdge, RoundedCornerShape(22.dp), modifier.size(64.dp), true, null) {
        androidx.compose.material3.Icon(painterResource(icon), description, Modifier.size(32.dp), tint = k.onKaya)
    }
}

@DrawableRes
private fun art(mood: Mood): Int = when (mood) {
    Mood.HAPPY -> R.drawable.ondeh_happy
    Mood.PARTY -> R.drawable.ondeh_party
    Mood.SLEEPY -> R.drawable.ondeh_sleepy
    Mood.WORRIED -> R.drawable.ondeh_worried
    Mood.READING -> R.drawable.ondeh_reading
}

@DrawableRes
fun art(kuih: Kuih): Int = when (kuih) {
    Kuih.ONDEH_ONDEH -> R.drawable.kuih_ondeh
    Kuih.KUIH_LAPIS -> R.drawable.kuih_lapis
    Kuih.SERI_MUKA -> R.drawable.kuih_seri_muka
    Kuih.ANG_KU -> R.drawable.kuih_ang_ku
    Kuih.TAI_TAI -> R.drawable.kuih_tai_tai
    Kuih.KARIPAP -> R.drawable.kuih_karipap
    Kuih.KUIH_DADAR -> R.drawable.kuih_dadar
}

/**
 * Ondi the ondeh-ondeh. Hops on arrival, now and then after that, and when tapped. Between hops nothing is animated,
 * so a still screen costs no battery, and with system animations turned off Ondi simply stays put.
 * Purely decorative: whatever Ondi expresses is always written next to it.
 */
@Composable
fun Ondi(mood: Mood, size: Dp, modifier: Modifier = Modifier) {
    val hop = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    suspend fun jump() {
        hop.animateTo(1f, tween(170))
        hop.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMediumLow))
    }
    LaunchedEffect(mood) {
        delay(350)
        while (true) { jump(); delay(7_000) }
    }
    Image(
        painterResource(art(mood)), contentDescription = null,
        modifier.size(size)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0.92f)
                translationY = -hop.value.coerceAtLeast(0f) * this.size.height * 0.10f
                scaleY = 1f + hop.value * 0.06f
                scaleX = 1f - hop.value * 0.05f
            }
            // Not a button to a screen reader, just a small surprise for anyone who pokes it.
            .pointerInput(Unit) { detectTapGestures { haptics.performHapticFeedback(HapticFeedbackType.LongPress); scope.launch { jump() } } },
    )
}

/** Rounded bar that grows in the first time it is shown. */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 10.dp, description: String? = null) {
    val still = LocalInspectionMode.current
    var shown by rememberSaveable { mutableStateOf(still) }
    LaunchedEffect(Unit) { shown = true }
    val width by animateFloatAsState(if (shown) fraction.coerceIn(0f, 1f) else 0f, tween(700), label = "meter")
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surfaceVariant, shape)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
    ) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(width.coerceIn(0.03f, 1f)).fillMaxHeight().background(color, shape))
    }
}

/** An installment plan as a kuih lapis: one layer per month, coloured in as it is paid. */
@Composable
fun LapisBar(paid: Int, total: Int, modifier: Modifier = Modifier) {
    val a = OndiTheme.colors.lapis
    val b = OndiTheme.colors.lapisSoft
    val rest = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val n = total.coerceAtLeast(1)
        val gap = if (n <= 36) 2.dp.toPx() else 0f
        val w = (size.width - gap * (n - 1)) / n
        val r = minOf(5.dp.toPx(), w / 2)
        for (i in 0 until n) {
            drawRoundRect(
                color = if (i >= paid) rest else if (i % 2 == 0) a else b,
                topLeft = Offset(i * (w + gap), 0f), size = Size(w, size.height), cornerRadius = CornerRadius(r, r),
            )
        }
    }
}

/** Each category in its own colour, as many to a row as fit. */
@Composable
fun CategoryGrid(categories: List<Category>, selectedId: Long?, onPick: (Long) -> Unit, modifier: Modifier = Modifier, canAdd: Boolean = true) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Tiles(minWidth = 68.dp, modifier.fillMaxWidth(), gap = 4.dp) {
        categories.forEach { c -> CategoryTile(c, c.id == selectedId) { onPick(c.id) } }
        if (canAdd) AddTile { adding = true }
    }
    if (adding) NewCategoryDialog(onAdded = { adding = false; onPick(it) }, onDismiss = { adding = false })
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val green = MaterialTheme.colorScheme.primary
    Column(
        Modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // Same visible size as the tiles that aren't selected.
        Box(Modifier.size(58.dp).padding(3.dp).border(2.dp, green, RoundedCornerShape(17.dp)), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(painterResource(R.drawable.ic_add), null, Modifier.size(28.dp), tint = green)
        }
        Text(stringResource(R.string.add_new), color = green, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), textAlign = TextAlign.Center)
    }
}

@Composable
private fun CategoryTile(c: Category, selected: Boolean, onClick: () -> Unit) {
    val color = Color(c.colorArgb)
    val shape = RoundedCornerShape(18.dp)
    val grow by animateFloatAsState(if (selected) 1f else 0.9f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium), label = "tile")
    Column(
        Modifier.clip(MaterialTheme.shapes.medium).selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(58.dp).graphicsLayer { scaleX = grow; scaleY = grow }
                .then(if (selected) Modifier.border(3.dp, color, RoundedCornerShape(21.dp)).padding(5.dp) else Modifier)
                .background(if (selected) color else color.copy(alpha = 0.22f), shape),
            contentAlignment = Alignment.Center,
        ) { Text(c.icon, style = MaterialTheme.typography.headlineSmall) }
        Text(
            c.label(), color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The card that opens Home and Credit cards: Ondi reading out where things stand on a block of colour with a wavy edge, like the
 * pulut under a pulut tai tai, then the details on plain ground.
 */
@Composable
fun HeroCard(
    color: Color, ink: Color, says: String, mood: Mood, label: String, amount: String, modifier: Modifier = Modifier,
    top: @Composable ColumnScope.() -> Unit = {}, details: @Composable ColumnScope.() -> Unit,
) {
    val ground = MaterialTheme.colorScheme.surfaceContainerLow
    Card(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = ground)) {
        Column(Modifier.fillMaxWidth().background(color).padding(start = 20.dp, end = 14.dp, top = 16.dp)) {
            top()
            BoxWithConstraints {
                // In a narrow card or with large text, the words need the width more than Ondi does.
                val small = maxWidth < 260.dp || LocalDensity.current.fontScale > 1.3f
                Row(verticalAlignment = Alignment.Bottom) {
                    SpeechBubble(says, Modifier.weight(1f).padding(bottom = 14.dp))
                    Ondi(mood, if (small) 72.dp else 104.dp)
                }
            }
            Text(label, color = ink, style = MaterialTheme.typography.bodyMedium)
            Text(
                amount, color = ink, style = MaterialTheme.typography.displayMedium, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = 44.sp),
            )
        }
        Canvas(Modifier.fillMaxWidth().height(26.dp).background(color)) {
            val w = size.width
            val h = size.height
            val rice = Path().apply {
                moveTo(0f, h * 0.55f)
                cubicTo(w * 0.12f, -h * 0.05f, w * 0.24f, h * 0.05f, w * 0.36f, h * 0.45f)
                cubicTo(w * 0.48f, h * 0.85f, w * 0.60f, h, w * 0.74f, h * 0.45f)
                cubicTo(w * 0.84f, h * 0.08f, w * 0.94f, h * 0.10f, w, h * 0.38f)
                lineTo(w, h + 1f)
                lineTo(0f, h + 1f)
                close()
            }
            drawPath(rice, ground)
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = details)
    }
}

@Composable
private fun SpeechBubble(text: String, modifier: Modifier) {
    val fill = MaterialTheme.colorScheme.surfaceContainerLow
    Row(modifier, horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
        Text(
            text, Modifier.weight(1f, fill = false).background(fill, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
        )
        Canvas(Modifier.padding(bottom = 18.dp).size(9.dp, 16.dp)) {
            drawPath(Path().apply { moveTo(-1f, 0f); lineTo(size.width, size.height / 2); lineTo(-1f, size.height); close() }, fill)
        }
    }
}
