package my.ondi.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * How much room there is. This reads the window, not the device, so rotating, unfolding, split screen and a resized window on a
 * tablet all lay the app out again on the spot. (MainActivity handles those changes itself, so nothing typed so far is lost.)
 */
object Window {
    val size: DpSize
        @Composable get() = LocalWindowInfo.current.containerDpSize

    /** Tabs move from the bottom to the side when there is width to spare. */
    val hasSideTabs: Boolean
        @Composable get() = size.width >= 600.dp

    /** A phone on its side, or half a split screen. Bars, dialogs and pickers use their compact form. */
    val isShort: Boolean
        @Composable get() = size.height < 480.dp

    /** The system's bars, and the camera hole when the phone is on its side. */
    val insets: WindowInsets
        @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)
}

/** Room for three columns. On anything wider the page stays in the middle instead of stretching. */
val PAGE_WIDTH = 1080.dp

/** Forms read better narrow, so they get two columns at most. */
private val FORM_WIDTH = 760.dp

/** The narrowest a card may get before the page goes down a column. */
val CARD_WIDTH = 270.dp

/**
 * Cards in as many columns as fit: one on a phone, two on its side or on a tablet, three on a large screen. Each card goes under
 * the shortest column, so long and short ones pack without holes.
 */
@Composable
fun Columns(modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { cards, limits ->
        val space = gap.roundToPx()
        val count = ((limits.maxWidth + space) / (CARD_WIDTH.roundToPx() + space)).coerceAtLeast(1)
        val width = (limits.maxWidth - space * (count - 1)) / count
        val bottoms = IntArray(count)
        val placed = cards.map { card ->
            val p = card.measure(Constraints.fixedWidth(width))
            val column = bottoms.indices.minBy { bottoms[it] }
            val y = bottoms[column]
            if (p.height > 0) bottoms[column] = y + p.height + space
            Triple(p, column * (width + space), y)
        }
        layout(limits.maxWidth, (bottoms.max() - space).coerceAtLeast(0)) { placed.forEach { (p, x, y) -> p.placeRelative(x, y) } }
    }
}

/**
 * Equal cells, as many to a row as fit, and every cell in a row as tall as the tallest. [minWidth] grows with the system's text
 * size, so labels wrap onto another row before they break inside a word.
 */
@Composable
fun Tiles(minWidth: Dp, modifier: Modifier = Modifier, gap: Dp = 10.dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { cells, limits ->
        val space = gap.roundToPx()
        val narrowest = (minWidth.toPx() * fontScale.coerceAtLeast(1f)).toInt()
        val count = ((limits.maxWidth + space) / (narrowest + space)).coerceIn(1, cells.size.coerceAtLeast(1))
        val width = (limits.maxWidth - space * (count - 1)) / count
        var y = 0
        val rows = cells.chunked(count).map { row ->
            val height = row.maxOf { it.maxIntrinsicHeight(width) }
            val top = y
            y += height + space
            top to row.map { it.measure(Constraints(width, width, height, Constraints.Infinity)) }
        }
        layout(limits.maxWidth, (y - space).coerceAtLeast(0)) {
            rows.forEach { (top, row) -> row.forEachIndexed { i, p -> p.placeRelative(i * (width + space), top) } }
        }
    }
}

/** One of the tabs: a big title that scrolls away, anything that belongs above everything else, then cards. */
@Composable
fun TabPage(title: String, trailing: @Composable RowScope.() -> Unit = {}, above: @Composable ColumnScope.() -> Unit = {}, cards: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = PAGE_WIDTH).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                BigTitle(title, Modifier.weight(1f))
                trailing()
            }
            above()
            Columns(content = cards)
        }
    }
}

/** The cards of a form, or of any other screen that opens from a tab. */
@Composable
fun CardPage(padding: PaddingValues, cards: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Columns(Modifier.widthIn(max = FORM_WIDTH).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), content = cards)
    }
}
