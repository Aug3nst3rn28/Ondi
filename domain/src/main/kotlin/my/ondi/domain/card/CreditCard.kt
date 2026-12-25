package my.ondi.domain.card

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.money.Sen

/** One line of a card's cashback table. Rates are in hundredths of a percent: 15% is 1500, 0.5% is 50. */
data class CashbackRule(
    val name: String,
    val weekdayBps: Int,
    /** Saturdays and Sundays. */
    val weekendBps: Int,
    /** The most this line pays in a month. Null when there is no limit. */
    val capSen: Sen? = null,
    val categoryIds: Set<Long> = emptySet(),
    /** Shops that always count here, whatever the category. A Foodpanda order is online spending to the bank, not dining. */
    val shops: List<String> = emptyList(),
    /** eWallet reloads made with the card count here. */
    val takesReloads: Boolean = false,
) {
    val bestBps: Int get() = maxOf(weekdayBps, weekendBps)

    fun bpsOn(day: LocalDate): Int = if (day.isWeekend) weekendBps else weekdayBps

    fun namesShop(merchant: String): Boolean = plain(merchant).let { m -> m.isNotEmpty() && shops.any { s -> plain(s).let { it.isNotEmpty() && " $it" in " $m" } } }

    private companion object {
        val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
        /** "Touch 'n Go" and "TOUCH N GO" are the same shop, and so are "7-Eleven" and "7 Eleven". */
        fun plain(s: String) = s.lowercase().replace(NOT_WORD, " ").trim()
    }
}

/** A credit card with what it pays back, as the bank's own table puts it. */
data class CreditCard(
    val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    /** Spending in a month before the rules apply. 0 when there is no minimum. */
    val minSpendSen: Sen = 0,
    val rules: List<CashbackRule> = emptyList(),
    /** For everything no rule covers. */
    val otherBps: Int = 0,
    val otherCapSen: Sen? = null,
    /** For everything, in a month that doesn't reach the minimum. */
    val lowBps: Int = 0,
    val lowCapSen: Sen? = null,
    /** The most the whole card pays in a month. Null when only the lines have limits. */
    val totalCapSen: Sen? = null,
    val yearlyFeeSen: Sen = 0,
    /** The day the card's month starts: 1 for calendar months, or the day after a statement closes. */
    val startDay: Int = 1,
    /** Set when the details came from [CardPreset], which also has notes about how the bank counts. */
    val preset: CardPreset? = null,
) {
    /** Which line of [rules] a payment belongs to, or null for none of them. A shop named on the card decides before the category does. */
    fun lineFor(categoryId: Long?, merchant: String): Int? =
        (rules.indexOfFirst { it.namesShop(merchant) }.takeIf { it >= 0 } ?: rules.indexOfFirst { categoryId in it.categoryIds }).takeIf { it >= 0 }
}

/** An eWallet topped up with the card. The card counts it, but it isn't an expense until the wallet is spent. */
data class Reload(val id: Long = 0, val cardId: Long, val day: LocalDate, val amountSen: Sen)

/** The month a card counts in, first and last day included. */
data class CardMonth(val first: LocalDate, val last: LocalDate) {
    val isCalendarMonth: Boolean get() = first.dayOfMonth == 1
    operator fun contains(day: LocalDate): Boolean = day in first..last

    companion object {
        fun of(day: LocalDate, startDay: Int): CardMonth {
            val here = YearMonth.from(day)
            val month = if (day < start(here, startDay)) here.minusMonths(1) else here
            return starting(month, startDay)
        }

        /** The card month that starts in the calendar month [month]. */
        fun starting(month: YearMonth, startDay: Int) = CardMonth(start(month, startDay), start(month.plusMonths(1), startDay).minusDays(1))

        /** A card that starts on the 31st starts on the last day of shorter months. */
        private fun start(month: YearMonth, day: Int): LocalDate = month.atDay(day.coerceIn(1, month.lengthOfMonth()))
    }
}

val LocalDate.isWeekend: Boolean get() = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
