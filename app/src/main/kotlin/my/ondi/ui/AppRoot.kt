package my.ondi.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import my.ondi.R
import my.ondi.domain.AppTime
import my.ondi.domain.habit.Habit
import my.ondi.domain.habit.HabitLog
import my.ondi.domain.habit.Habits
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.repository.CaptureRepository
import my.ondi.domain.repository.HabitRepository
import my.ondi.ui.cards.CardEditScreen
import my.ondi.ui.cards.CardsScreen
import my.ondi.ui.common.AppIcon
import my.ondi.ui.common.ChunkyFab
import my.ondi.ui.common.LocalSnackbar
import my.ondi.ui.common.Window
import my.ondi.ui.entry.EntryScreen
import my.ondi.ui.expenses.ExpensesScreen
import my.ondi.ui.expenses.FilterUi
import my.ondi.ui.home.DayDoneOverlay
import my.ondi.ui.home.HomeLinks
import my.ondi.ui.home.HomeScreen
import my.ondi.ui.plans.AddMonthlySheet
import my.ondi.ui.plans.BillEditScreen
import my.ondi.ui.plans.MonthlyScreen
import my.ondi.ui.plans.PlanEditScreen
import my.ondi.ui.receipt.ReceiptScreen
import my.ondi.ui.review.ReviewScreen
import my.ondi.ui.settings.CaptureSetupScreen
import my.ondi.ui.settings.CategoriesScreen
import my.ondi.ui.settings.SettingsScreen

@Serializable data object HomeTab : NavKey
/** What to filter by when the user came from a figure on another screen. Days are ISO dates, both included. */
@Serializable data class ExpensesTab(val categoryId: Long? = null, val method: String? = null, val cardId: Long? = null, val from: String? = null, val to: String? = null) : NavKey
/** Monthly bills and installments. */
@Serializable data object PlansTab : NavKey
@Serializable data class CardsTab(val cardId: Long? = null) : NavKey
@Serializable data object MoreTab : NavKey
/** [day] pre-fills the date when a missed day is being filled in. */
@Serializable data class EntryRoute(val id: Long = 0, val day: String? = null) : NavKey
@Serializable data class PlanEditRoute(val id: Long = 0) : NavKey
@Serializable data class BillEditRoute(val id: Long = 0) : NavKey
@Serializable data class CardEditRoute(val id: Long = 0) : NavKey
@Serializable data object ReviewRoute : NavKey
@Serializable data object ReceiptRoute : NavKey
@Serializable data object CategoriesRoute : NavKey
@Serializable data object CaptureRoute : NavKey

/** Every tab has its own pastel. */
private class Tab(val key: NavKey, @param:DrawableRes val icon: Int, @param:StringRes val label: Int, val pastel: Long) {
    fun isOpen(top: NavKey?) = top != null && top::class == key::class
}

private val TABS = listOf(
    Tab(HomeTab, R.drawable.ic_home, R.string.tab_home, 0xFFFFE08A),
    Tab(ExpensesTab(), R.drawable.ic_receipt_long, R.string.tab_expenses, 0xFFFFC9D4),
    Tab(PlansTab, R.drawable.ic_calendar_month, R.string.tab_monthly, 0xFFCBD8FF),
    Tab(CardsTab(), R.drawable.ic_credit_card, R.string.tab_cards, 0xFFE6D3FF),
    Tab(MoreTab, R.drawable.ic_settings, R.string.tab_settings, 0xFFCFEFD9),
)

@HiltViewModel
class RootViewModel @Inject constructor(captures: CaptureRepository, habits: HabitRepository, clock: Clock) : ViewModel() {
    val pending = captures.observePending().map { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** Set for a moment when today goes from empty to recorded, however that happened. */
    val dayDone = MutableStateFlow<Habit?>(null)

    init {
        viewModelScope.launch {
            var previous: HabitLog? = null
            var celebrated: LocalDate? = null
            habits.observe().collect { log ->
                val today = AppTime.today(clock)
                val before = previous?.let { Habits.of(today, it) }
                val now = Habits.of(today, log)
                // Once a day at most, and never for what was already there when the app opened.
                if (before != null && !before.todayDone && now.todayDone && celebrated != today) {
                    celebrated = today
                    dayDone.value = now
                }
                previous = log
            }
        }
    }
}

/** [goTo] is set from outside when a notification was tapped, and cleared once the app is there. */
@Composable
fun AppRoot(goTo: MutableStateFlow<NavKey?>, vm: RootViewModel = hiltViewModel()) {
    val stack = rememberNavBackStack(HomeTab)
    val snackbar = remember { SnackbarHostState() }
    val pending by vm.pending.collectAsStateWithLifecycle()
    val dayDone by vm.dayDone.collectAsStateWithLifecycle()
    val top = stack.lastOrNull()
    val onTab = TABS.any { it.isOpen(top) }
    val sideTabs = onTab && Window.hasSideTabs
    var addMonthly by rememberSaveable { mutableStateOf(false) }

    fun go(key: NavKey) { stack.add(key) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun tab(key: NavKey) {
        // Home stays underneath, so Back from any tab returns there before leaving the app.
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (key != HomeTab) stack.add(key)
    }
    LaunchedEffect(Unit) {
        goTo.filterNotNull().collect { key ->
            val here = stack.lastOrNull()
            // Tabs replace each other. On top of anything else, such as a half-filled form, Back leads there again.
            if (TABS.any { it.isOpen(key) } && TABS.any { it.isOpen(here) }) tab(key) else if (here != key) go(key)
            goTo.value = null
        }
    }
    fun month(m: YearMonth) = "${m.atDay(1)}" to "${m.atEndOfMonth()}"

    CompositionLocalProvider(LocalSnackbar provides snackbar) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            val railInsets = Window.insets.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
            if (sideTabs) SideTabs(top, pending, railInsets, ::tab)
            Scaffold(
                Modifier.weight(1f).then(if (sideTabs) Modifier.consumeWindowInsets(railInsets.only(WindowInsetsSides.Start)) else Modifier),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = Window.insets,
                snackbarHost = { if (onTab) SnackbarHost(snackbar) },
                floatingActionButton = {
                    when (top) {
                        is HomeTab, is ExpensesTab -> ChunkyFab(R.drawable.ic_add, stringResource(R.string.add_expense), { go(EntryRoute()) })
                        is PlansTab -> ChunkyFab(R.drawable.ic_add, stringResource(R.string.add_monthly), { addMonthly = true })
                        is CardsTab -> ChunkyFab(R.drawable.ic_add, stringResource(R.string.add_card), { go(CardEditRoute()) })
                    }
                },
                bottomBar = { if (onTab && !sideTabs) BottomTabs(top, pending, ::tab) },
            ) { padding ->
                // Sub-screens have their own Scaffold and draw behind the system bars themselves.
                val inset = if (onTab) Modifier.padding(padding).consumeWindowInsets(padding) else Modifier
                Box(Modifier.fillMaxSize().then(inset)) {
                    NavDisplay(
                        backStack = stack,
                        onBack = { back() },
                        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                        entryProvider = entryProvider {
                            entry<HomeTab> {
                                HomeScreen(
                                    HomeLinks(
                                        review = { go(ReviewRoute) }, scan = { go(ReceiptRoute) },
                                        category = { id, m -> month(m).let { (from, to) -> tab(ExpensesTab(categoryId = id, from = from, to = to)) } },
                                        method = { name, m -> month(m).let { (from, to) -> tab(ExpensesTab(method = name, from = from, to = to)) } },
                                        card = { id -> tab(CardsTab(id)) }, addFor = { day -> go(EntryRoute(day = "$day")) }, capture = { go(CaptureRoute) },
                                        monthly = { tab(PlansTab) },
                                    ),
                                )
                            }
                            entry<ExpensesTab> { t ->
                                val method = PaymentMethod.entries.firstOrNull { it.name == t.method }
                                ExpensesScreen(FilterUi(t.from?.let(LocalDate::parse), t.to?.let(LocalDate::parse), t.categoryId, method, t.cardId), onOpen = { id -> go(EntryRoute(id)) })
                            }
                            entry<PlansTab> { MonthlyScreen(onBill = { id -> go(BillEditRoute(id)) }, onPlan = { id -> go(PlanEditRoute(id)) }) }
                            entry<CardsTab> {
                                CardsScreen(
                                    it.cardId, onEdit = { id -> go(CardEditRoute(id)) },
                                    onPayments = { card, m -> tab(ExpensesTab(method = PaymentMethod.CREDIT_CARD.name, cardId = card, from = "${m.first}", to = "${m.last}")) },
                                )
                            }
                            entry<MoreTab> { SettingsScreen(onCategories = { go(CategoriesRoute) }, onCapture = { go(CaptureRoute) }) }
                            entry<EntryRoute> { EntryScreen(it.id, it.day, onBack = { back() }, onScan = { back(); go(ReceiptRoute) }) }
                            entry<PlanEditRoute> { PlanEditScreen(it.id, onBack = { back() }) }
                            entry<BillEditRoute> { BillEditScreen(it.id, onBack = { back() }) }
                            entry<CardEditRoute> { CardEditScreen(it.id, onBack = { back() }, onSaved = { id -> tab(CardsTab(id)) }) }
                            entry<ReviewRoute> { ReviewScreen(onBack = { back() }, onEdit = { id -> go(EntryRoute(id)) }) }
                            entry<ReceiptRoute> { ReceiptScreen(onBack = { back() }) }
                            entry<CategoriesRoute> { CategoriesScreen(onBack = { back() }) }
                            entry<CaptureRoute> { CaptureSetupScreen(onBack = { back() }) }
                        },
                    )
                }
            }
        }
        if (addMonthly) AddMonthlySheet(onBill = { go(BillEditRoute()) }, onPlan = { go(PlanEditRoute()) }, onDismiss = { addMonthly = false })
        // Drawn over everything, whichever screen today's first record was saved from.
        Crossfade(dayDone, label = "day done") { habit ->
            if (habit != null) DayDoneOverlay(habit, onDone = { vm.dayDone.value = null })
        }
    }
}

@Composable
private fun TabIcon(t: Tab, pending: Int) {
    if (t.key is HomeTab) BadgedBox(badge = { if (pending > 0) Badge { Text("$pending") } }) { AppIcon(t.icon, null) } else AppIcon(t.icon, null)
}

/** One line whatever the phone's width, language and text size: a long word shrinks to fit instead of breaking. */
@Composable
private fun TabLabel(t: Tab) = Text(stringResource(t.label), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = 12.sp, stepSize = 0.25.sp))

@Composable
private fun BottomTabs(top: NavKey?, pending: Int, onTab: (NavKey) -> Unit) {
    NavigationBar(Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        TABS.forEach { t ->
            NavigationBarItem(
                t.isOpen(top), { onTab(t.key) }, { TabIcon(t, pending) }, label = { TabLabel(t) },
                // The icon on the pastel stays dark in both themes.
                colors = NavigationBarItemDefaults.colors(selectedIconColor = TAB_INK, indicatorColor = Color(t.pastel), selectedTextColor = MaterialTheme.colorScheme.onSurface),
            )
        }
    }
}

@Composable
private fun SideTabs(top: NavKey?, pending: Int, insets: WindowInsets, onTab: (NavKey) -> Unit) {
    NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, windowInsets = insets) {
        // Five tabs just fit the height of a phone on its side. With large text they scroll.
        Column(Modifier.width(80.dp).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            TABS.forEach { t ->
                NavigationRailItem(
                    t.isOpen(top), { onTab(t.key) }, { TabIcon(t, pending) }, label = { TabLabel(t) },
                    colors = NavigationRailItemDefaults.colors(selectedIconColor = TAB_INK, indicatorColor = Color(t.pastel), selectedTextColor = MaterialTheme.colorScheme.onSurface),
                )
            }
        }
    }
}

private val TAB_INK = Color(0xFF1D2B22)
