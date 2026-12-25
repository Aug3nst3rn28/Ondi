package my.ondi.ui.common

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.model.Category
import my.ondi.domain.model.DefaultCategories
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.CategorySaveResult

private val COLORS: List<Int> = DefaultCategories.all.map { it.colorArgb }
private val ICONS = ("🏷️ ☕ 🍜 🍰 🍺 🚌 🚆 🚗 🏍️ 🚕 ✈️ 🏨 🎬 🎮 🎵 🎓 📚 🏋️ 🏸 ⚽ 💇 💄 👕 👟 🎁 🎉 🙏 ❤️ 👶 🐈 🐕 🌱 🔧 🧺 💻 📱 🖨️ 💼 🏦 💳 📈 " +
    DefaultCategories.all.joinToString(" ") { it.icon }).split(' ').distinct()

/**
 * Name, icon and colour. Used for new categories and for editing one in Settings. A built-in category shows its translated name,
 * and keeps its English one in the database until the user types something else. [onSave] also gets the name as it is shown.
 */
@Composable
fun CategoryDialog(c: Category, nameTaken: Boolean, onSave: (Category, String) -> Unit, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}) {
    val shown = c.label()
    var name by remember { mutableStateOf(shown) }
    var icon by remember { mutableStateOf(c.icon) }
    var color by remember { mutableIntStateOf(c.colorArgb) }
    FormDialog(
        title = stringResource(if (c.id == 0L) R.string.new_category else R.string.edit_category),
        action = stringResource(if (c.id == 0L) R.string.add else R.string.save), enabled = name.isNotBlank(), onDismiss = onDismiss,
        onDone = { onSave(c.copy(name = if (name.trim() == shown) c.name else name.trim(), icon = icon, colorArgb = color), name.trim()) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EmojiDot(icon, color, 56.dp)
            OutlinedTextField(
                name, { name = it.take(40) }, Modifier.weight(1f), label = { Text(stringResource(R.string.name)) }, singleLine = true, shape = MaterialTheme.shapes.small,
                isError = nameTaken, supportingText = if (nameTaken) ({ Text(stringResource(R.string.name_taken)) }) else null,
            )
        }
        Text(stringResource(R.string.icon), style = MaterialTheme.typography.titleMedium)
        FlowRow {
            ICONS.forEach { x ->
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (x == icon) Color(color).copy(alpha = 0.35f) else Color.Transparent)
                        .selectable(selected = x == icon, role = Role.RadioButton, onClick = { icon = x }),
                    contentAlignment = Alignment.Center,
                ) { Text(x, style = MaterialTheme.typography.titleLarge) }
            }
        }
        ColorPicker(COLORS, color) { color = it }
        extra()
    }
}

@Composable
fun ColorPicker(colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Text(stringResource(R.string.colour), style = MaterialTheme.typography.titleMedium)
    FlowRow {
        colors.forEachIndexed { i, x ->
            val name = stringResource(R.string.colour_number, i + 1)
            Box(
                Modifier.size(48.dp).clip(CircleShape).selectable(selected = x == selected, role = Role.RadioButton, onClick = { onPick(x) })
                    .semantics { contentDescription = name }.padding(5.dp)
                    .then(if (x == selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape).padding(5.dp) else Modifier)
                    .background(Color(x), CircleShape),
            )
        }
    }
}

/** True when another category already goes by [shown]. Two built-in names can only be told apart by what the user sees. */
fun List<Category>.nameTaken(shown: String, except: Long, words: Resources): Boolean = any { it.id != except && it.label(words).equals(shown, ignoreCase = true) }

@HiltViewModel
class NewCategoryViewModel @Inject constructor(private val repo: CategoryRepository) : ViewModel() {
    /** The new category's id, or null when the name is in use. Adding a name that was archived brings that category back. */
    suspend fun add(c: Category, words: Resources): Long? {
        val same = repo.observeAll().first().firstOrNull { it.label(words).equals(c.name, ignoreCase = true) }
        if (same != null && !same.archived) return null
        if (same != null) repo.setArchived(same.id, false)
        return (repo.save(c.copy(id = same?.id ?: 0, name = same?.name ?: c.name)) as? CategorySaveResult.Saved)?.id
    }
}

/** Adds a category from wherever one is being chosen, and hands it straight back as the choice. */
@Composable
fun NewCategoryDialog(onAdded: (Long) -> Unit, onDismiss: () -> Unit, vm: NewCategoryViewModel = hiltViewModel()) {
    val scope = rememberCoroutineScope()
    val words = LocalResources.current
    var taken by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // A different colour each time the dialog opens, so new categories don't all look the same.
    val blank = remember { Category(name = "", icon = "🏷️", colorArgb = COLORS.random()) }
    CategoryDialog(
        blank, taken, onDismiss = onDismiss,
        onSave = { c, _ ->
            if (!saving) {
                saving = true
                scope.launch {
                    val id = vm.add(c, words)
                    saving = false
                    if (id == null) taken = true else onAdded(id)
                }
            }
        },
    )
}
