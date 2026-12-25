package my.ondi.ui.settings

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import my.ondi.R
import my.ondi.domain.model.Category
import my.ondi.domain.repository.CategoryRepository
import my.ondi.domain.repository.CategorySaveResult
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.Ask
import my.ondi.ui.common.CategoryDialog
import my.ondi.ui.common.CategorySheet
import my.ondi.ui.common.EmojiDot
import my.ondi.ui.common.InfoRow
import my.ondi.ui.common.MainAction
import my.ondi.ui.common.NewCategoryDialog
import my.ondi.ui.common.PAGE_WIDTH
import my.ondi.ui.common.SubScreen
import my.ondi.ui.common.label
import my.ondi.ui.common.nameTaken

data class CategoryEditState(val editing: Category? = null, val nameTaken: Boolean = false, val deleting: Category? = null, val usage: Int = 0)

@HiltViewModel
class CategoriesViewModel @Inject constructor(private val repo: CategoryRepository) : ViewModel() {
    val categories = repo.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val edit = MutableStateFlow(CategoryEditState())

    fun open(c: Category) { edit.value = CategoryEditState(editing = c) }
    fun close() { edit.value = CategoryEditState() }

    /** [shown] is the name as the user sees it, which for a built-in category isn't the one in the database. */
    fun save(c: Category, shown: String, words: Resources) = viewModelScope.launch {
        val taken = repo.observeAll().first().nameTaken(shown, c.id, words) || repo.save(c) == CategorySaveResult.NameTaken
        if (taken) edit.update { it.copy(nameTaken = true) } else close()
    }

    fun setArchived(c: Category, on: Boolean) = viewModelScope.launch { repo.setArchived(c.id, on); close() }
    fun askDelete(c: Category) = viewModelScope.launch { edit.value = CategoryEditState(deleting = c, usage = repo.usageCount(c.id)) }
    fun delete(c: Category, moveTo: Long?) = viewModelScope.launch { repo.delete(c.id, moveTo); close() }
}

@Composable
fun CategoriesScreen(onBack: () -> Unit, vm: CategoriesViewModel = hiltViewModel()) {
    val list by vm.categories.collectAsStateWithLifecycle()
    val e by vm.edit.collectAsStateWithLifecycle()
    val words = LocalResources.current
    var moving by remember { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    SubScreen(stringResource(R.string.categories_title), onBack, main = MainAction(stringResource(R.string.add_a_category), true) { adding = true }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyVerticalGrid(
                GridCells.Adaptive(260.dp), Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                items(list, key = { it.id }) { c ->
                    InfoRow(
                        c.label(), subtitle = if (c.archived) stringResource(R.string.archived) else null, onClick = { vm.open(c) },
                        leading = { EmojiDot(c.icon, c.colorArgb) }, trailing = { AppIcon(R.drawable.ic_chevron_right, null) },
                    )
                }
            }
        }
    }
    if (adding) NewCategoryDialog(onAdded = { adding = false }, onDismiss = { adding = false })
    e.editing?.let { c ->
        CategoryDialog(c, e.nameTaken, { new, shown -> vm.save(new, shown, words) }, vm::close) {
            Row {
                TextButton(onClick = { vm.setArchived(c, !c.archived) }) { Text(stringResource(if (c.archived) R.string.unarchive else R.string.archive)) }
                TextButton(onClick = { vm.askDelete(c) }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    e.deleting?.let { c ->
        val others = list.filter { it.id != c.id && !it.archived }
        val title = stringResource(R.string.delete_named, c.label())
        when {
            moving -> CategorySheet(others, null, { vm.delete(c, it) }, { moving = false }, stringResource(R.string.move_to))
            e.usage == 0 -> Ask(title, stringResource(R.string.category_unused), stringResource(R.string.delete), { if (others.isNotEmpty()) vm.delete(c, null) else vm.close() }, vm::close, danger = true)
            else -> Ask(
                title, pluralStringResource(R.plurals.category_used, e.usage, e.usage), stringResource(R.string.move_and_delete), { if (others.isNotEmpty()) moving = true else vm.close() }, vm::close,
                extra = { if (!c.archived) TextButton(onClick = { vm.setArchived(c, true) }) { Text(stringResource(R.string.archive)) } },
            )
        }
    }
}
