package my.ondi.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.ondi.R
import my.ondi.domain.habit.Mood

val LocalSnackbar = compositionLocalOf<SnackbarHostState> { error("No snackbar host") }

/** Shows [message] once, then hands it to [onShown] to forget. Forgetting it any sooner would take it straight off the screen again. */
@Composable
fun ShowMessage(@StringRes message: Int?, onShown: (Int) -> Unit) {
    val snackbar = LocalSnackbar.current
    val words = LocalResources.current
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        try {
            snackbar.showSnackbar(words.getString(message))
        } finally {
            onShown(message)
        }
    }
}

@Composable
fun AppIcon(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier) {
    Icon(painterResource(id), contentDescription = description, modifier = modifier.size(24.dp))
}

/** Rounded One UI-style group. */
@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            content()
        }
    }
}

/** Big title at the top of a tab, so content starts within thumb reach. Smaller where height is scarce, and it shrinks to stay on one line. */
@Composable
fun BigTitle(text: String, modifier: Modifier = Modifier) {
    val short = Window.isShort
    Text(
        text,
        modifier.padding(start = 8.dp, top = if (short) 12.dp else 28.dp, bottom = 8.dp).semantics { heading() },
        style = if (short) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge,
        maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = if (short) 24.sp else 32.sp, stepSize = 0.5.sp),
    )
}

/** The one thing a form is for. */
class MainAction(val text: String, val enabled: Boolean, val onClick: () -> Unit)

/**
 * A screen that opens from a tab. Its main action sits at the bottom, within thumb reach and above the keyboard. On a phone on its
 * side the keyboard leaves no room for that, so there the action moves into the top bar. [notice] is shown next to it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    main: MainAction? = null,
    notice: String? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val short = Window.isShort
    val insets = Window.insets
    Scaffold(
        modifier = Modifier.imePadding(),
        contentWindowInsets = insets,
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { AppIcon(R.drawable.ic_arrow_back, stringResource(R.string.back)) } },
                actions = {
                    actions()
                    if (short && main != null) Button(main.onClick, Modifier.padding(horizontal = 8.dp), enabled = main.enabled) { Text(main.text) }
                },
                windowInsets = insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            if (notice != null || (!short && main != null)) {
                Column(
                    Modifier.fillMaxWidth().windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (notice != null) Text(notice, color = MaterialTheme.colorScheme.error)
                    if (!short && main != null) ChunkyButton(main.text, main.onClick, Modifier.widthIn(max = 480.dp).fillMaxWidth(), enabled = main.enabled)
                }
            }
        },
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        content = content,
    )
}

@Composable
fun EmojiDot(emoji: String, argb: Int, size: Dp = 44.dp) {
    Box(Modifier.size(size).background(Color(argb).copy(alpha = 0.22f), RoundedCornerShape(size * 0.35f)), contentAlignment = Alignment.Center) {
        Text(emoji, style = if (size < 36.dp) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium)
    }
}

/** Two-line row used all over the app. [amount] goes at the end, or under the title when large text leaves no room for both. */
@Composable
fun InfoRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    amount: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val stacked = LocalDensity.current.fontScale > 1.3f
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (amount != null && stacked) Text(amount, fontWeight = FontWeight.Bold)
            if (!subtitle.isNullOrEmpty()) Quiet(subtitle)
        }
        if (amount != null && !stacked) Text(amount, fontWeight = FontWeight.Bold)
        trailing?.invoke()
    }
}

/** Supporting text. */
@Composable
fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

fun isAmountText(v: String): Boolean = v.length <= 12 && v.all { it.isDigit() || it == '.' || it == ',' }

@Composable
fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null, hint: String? = null) {
    val under = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = { v -> if (isAmountText(v)) onChange(v) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        prefix = { Text("RM ") },
        isError = error != null,
        supportingText = under?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
fun PercentField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> if (v.length <= 6 && v.all { it.isDigit() || it == '.' }) onChange(v) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        suffix = { Text("%") },
        isError = value.isNotEmpty() && parsePercent(value) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, maxLength: Int = 3, hint: String? = null) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> if (v.length <= maxLength && v.all { it.isDigit() }) onChange(v) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        supportingText = hint?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}

/** A labelled value that opens something when tapped. */
@Composable
fun PickerRow(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    InfoRow(
        title = value, subtitle = label, onClick = onClick, modifier = modifier,
        trailing = { AppIcon(R.drawable.ic_chevron_right, null) },
    )
}

/**
 * Like [PickerRow], for two side by side. There is no room for an arrow, so the filled shape is what says it can be tapped.
 * A date or time shrinks to stay on its line. A name ([wraps]) may be too long for that, so it takes two.
 */
@Composable
fun PickerTile(label: String, value: String, wraps: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
        if (wraps) Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else Text(value, style = MaterialTheme.typography.bodyLarge, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 16.sp, stepSize = 0.5.sp))
        Quiet(label)
    }
}

@Composable
fun OverflowMenu(items: List<Pair<String, () -> Unit>>, description: String = stringResource(R.string.more_options)) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { AppIcon(R.drawable.ic_more_horiz, description) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() })
            }
        }
    }
}

@Composable
fun EmptyState(mood: Mood, title: String, body: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = if (Window.isShort) 8.dp else 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ondi(mood, if (Window.isShort) 88.dp else 132.dp)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, Modifier.widthIn(max = 420.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action()
    }
}

/** Something about this screen that needs a look before going on. */
@Composable
fun Notice(mood: Mood, text: String) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.large).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Ondi(mood, 72.dp)
        Text(text, Modifier.weight(1f), color = MaterialTheme.colorScheme.onTertiaryContainer)
    }
}

/** A dialog with fields. The fields scroll, so the buttons stay in reach when the keyboard leaves little room. */
@Composable
fun FormDialog(
    title: String, action: String, onDone: () -> Unit, onDismiss: () -> Unit, enabled: Boolean = true,
    extra: @Composable RowScope.() -> Unit = {}, fields: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp), content = fields) },
        confirmButton = { TextButton(onClick = onDone, enabled = enabled) { Text(action) } },
        dismissButton = {
            Row {
                extra()
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** A question with one way on and one way out. */
@Composable
fun Ask(
    title: String, body: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit,
    danger: Boolean = false, dismiss: String = stringResource(R.string.cancel), extra: @Composable RowScope.() -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) } },
        dismissButton = {
            Row {
                extra()
                TextButton(onClick = onDismiss) { Text(dismiss) }
            }
        },
    )
}
