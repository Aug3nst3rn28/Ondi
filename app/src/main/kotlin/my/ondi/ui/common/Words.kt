package my.ondi.ui.common

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import java.time.LocalDate
import kotlin.math.roundToInt
import my.ondi.R
import my.ondi.domain.bill.DueBill
import my.ondi.domain.card.CardTip
import my.ondi.domain.card.CashbackRule
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.PayDays
import my.ondi.domain.habit.Kuih
import my.ondi.domain.habit.Line
import my.ondi.domain.installment.PlanProblem
import my.ondi.domain.model.Category
import my.ondi.domain.model.Expense
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.receipt.TaxKind
import my.ondi.ui.theme.Dates

// Everything the domain module says without words is put into words here.

/** The categories the app comes with. The database keeps their English names; one the user renamed is no longer in this list. */
val builtInCategories: Map<String, Int> = mapOf(
    "Groceries" to R.string.category_groceries,
    "Dining" to R.string.category_dining,
    "Mamak" to R.string.category_mamak,
    "EV Charging" to R.string.category_ev_charging,
    "Tolls" to R.string.category_tolls,
    "Parking" to R.string.category_parking,
    "Fuel" to R.string.category_fuel,
    "Utilities" to R.string.category_utilities,
    "Telco" to R.string.category_telco,
    "Housing" to R.string.category_housing,
    "Rent" to R.string.category_rent,
    "Family Support" to R.string.category_family,
    "Healthcare" to R.string.category_healthcare,
    "Shopping" to R.string.category_shopping,
    "Subscriptions" to R.string.category_subscriptions,
    "Installments" to R.string.category_installments,
    "Tax/Fees" to R.string.category_tax,
    "Misc" to R.string.category_misc,
)

/** The cashback types on the ready-made cards, which are kept in English the same way. */
val builtInTypes: Map<String, Int> = mapOf(
    "Dining" to R.string.category_dining,
    "Groceries & Essentials" to R.string.line_groceries,
    "Petrol" to R.string.line_petrol,
    "Online spend" to R.string.line_online,
)

fun Category.label(words: Resources): String = builtInCategories[name]?.let(words::getString) ?: name

@Composable
fun Category.label(): String = label(LocalResources.current)

fun CashbackRule.label(words: Resources): String = builtInTypes[name]?.let(words::getString) ?: name

@Composable
fun CashbackRule.label(): String = label(LocalResources.current)

fun PaymentMethod.label(words: Resources): String = when (this) {
    PaymentMethod.CASH -> words.getString(R.string.pay_cash)
    PaymentMethod.TNG_EWALLET -> "Touch 'n Go eWallet"
    PaymentMethod.MAE -> "MAE"
    PaymentMethod.GRABPAY -> "GrabPay"
    PaymentMethod.SHOPEEPAY -> "ShopeePay"
    PaymentMethod.DUITNOW_QR -> "DuitNow QR"
    PaymentMethod.BANK_TRANSFER -> words.getString(R.string.pay_bank_transfer)
    PaymentMethod.CREDIT_CARD -> words.getString(R.string.pay_credit_card)
    PaymentMethod.DEBIT_CARD -> words.getString(R.string.pay_debit_card)
    PaymentMethod.SAMSUNG_WALLET -> "Samsung Wallet"
    PaymentMethod.OTHER -> words.getString(R.string.pay_other)
}

@Composable
fun PaymentMethod.label(): String = label(LocalResources.current)

/** The user's own card by its name, and anything else by its kind. */
fun paidWith(method: PaymentMethod, cardId: Long?, cards: List<CreditCard>, words: Resources): String =
    cards.firstOrNull { it.id == cardId }?.name ?: method.label(words)

fun Expense.paidWith(cards: List<CreditCard>, words: Resources): String = paidWith(paymentMethod, cardId, cards, words)

/** "Due tomorrow" */
fun DueBill.whenDue(today: LocalDate, words: Resources, dates: Dates): String = when {
    due == today -> words.getString(R.string.due_today)
    due == today.plusDays(1) -> words.getString(R.string.due_tomorrow)
    // The day and its month stay together when this takes two lines.
    else -> words.getString(if (due < today) R.string.was_due else R.string.due_on, due.format(dates.dayShort).replace(' ', '\u00A0'))
}

/** With one card in the app, a credit card payment was most likely made with it. */
fun likelyCard(method: PaymentMethod, cards: List<CreditCard>): Long? = cards.singleOrNull()?.id.takeIf { method == PaymentMethod.CREDIT_CARD }

@get:StringRes
private val Kuih.nameId: Int
    get() = when (this) {
        Kuih.ONDEH_ONDEH -> R.string.kuih_ondeh_ondeh
        Kuih.KUIH_LAPIS -> R.string.kuih_lapis
        Kuih.SERI_MUKA -> R.string.kuih_seri_muka
        Kuih.ANG_KU -> R.string.kuih_ang_ku
        Kuih.TAI_TAI -> R.string.kuih_tai_tai
        Kuih.KARIPAP -> R.string.kuih_karipap
        Kuih.KUIH_DADAR -> R.string.kuih_dadar
    }

fun Kuih.label(words: Resources): String = words.getString(nameId)

fun TaxKind.label(words: Resources): String = words.getString(if (this == TaxKind.SST) R.string.tax_sst else R.string.tax_government)

fun Line.text(words: Resources, dates: Dates): String {
    fun month(m: java.time.YearMonth) = m.format(dates.monthName)
    return when (this) {
        is Line.LookingBack -> words.getString(R.string.ondi_looking_back, month(month))
        is Line.WithinBudget -> words.getString(R.string.ondi_within_budget, month(month), Money.format(leftSen))
        is Line.WentOver -> words.getString(R.string.ondi_went_over, month(month), Money.format(overSen))
        Line.Hello -> words.getString(R.string.ondi_hello)
        is Line.OverBudget -> words.getString(R.string.ondi_over_budget, Money.format(overSen))
        is Line.KeepGoing -> words.getString(R.string.ondi_keep_going, days)
        Line.KuihWaiting -> words.getString(R.string.ondi_kuih_waiting)
        is Line.GoEasy -> words.getString(R.string.ondi_go_easy, Money.format(perDaySen))
        Line.FullTray -> words.getString(R.string.ondi_full_tray)
        is Line.NoSpending -> words.getString(R.string.ondi_no_spending, kuih.label(words))
        is Line.InTheTray -> words.getString(R.string.ondi_in_the_tray, kuih.label(words))
    }
}

fun PlanProblem.text(words: Resources): String = when (this) {
    PlanProblem.AlreadyFullyPaid -> words.getString(R.string.plan_already_paid)
    PlanProblem.StartDateFixed -> words.getString(R.string.plan_start_fixed)
    is PlanProblem.ShorterThanPaid -> words.getQuantityString(R.plurals.plan_too_short, paid, paid)
    PlanProblem.TotalBelowPaid -> words.getString(R.string.plan_total_too_low)
    PlanProblem.BalanceLeft -> words.getString(R.string.plan_balance_left)
}

fun CardTip.text(words: Resources, dates: Dates): String = when (this) {
    is CardTip.Paid -> words.getString(R.string.tip_paid, Money.format(sen))
    is CardTip.Unlock ->
        if (waitingSen > 0) words.getString(R.string.tip_unlock, Money.format(leftSen), by.format(dates.dayShort), Money.format(waitingSen))
        else words.getString(R.string.tip_unlock_rates, Money.format(leftSen), by.format(dates.dayShort))
    is CardTip.Now -> words.getString(R.string.tip_now, rule.label(words), percent(bps), Money.format(toSpendSen))
    is CardTip.Later -> words.getString(if (days == PayDays.WEEKDAYS) R.string.tip_weekday else R.string.tip_weekend, rule.label(words), percent(bps))
    is CardTip.AllFull ->
        if (otherBps > 0) words.getString(R.string.tip_full, Money.format(sen), percent(otherBps)) else words.getString(R.string.tip_full_nothing, Money.format(sen))
    is CardTip.SoFar -> words.getString(R.string.tip_so_far, Money.format(sen))
}

/** 0.5f as "50%". */
fun percent(share: Float): String = "${(share * 100).roundToInt()}%"

/** A rate in hundredths of a percent: 1500 as "15%", 50 as "0.5%", 25 as "0.25%". */
fun percent(bps: Int): String = "${plainPercent(bps)}%"

fun plainPercent(bps: Int): String = if (bps % 100 == 0) "${bps / 100}" else "${bps / 100}.${(bps % 100).toString().padStart(2, '0')}".trimEnd('0')

/** Two decimals of a percent are exactly its hundredths, so the money parser reads rates too. Null above 100%. */
fun parsePercent(text: String): Int? = Money.parse(text)?.takeIf { it <= 10_000 }?.toInt()
