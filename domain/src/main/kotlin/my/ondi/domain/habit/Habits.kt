package my.ondi.domain.habit

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** One kuih for each day of the week, Monday first. */
enum class Kuih {
    ONDEH_ONDEH, KUIH_LAPIS, SERI_MUKA, ANG_KU, TAI_TAI, KARIPAP, KUIH_DADAR;

    companion object {
        fun of(day: LocalDate): Kuih = entries[day.dayOfWeek.value - 1]
    }
}

/**
 * Days that count as recorded. Automatic installment payments are left out: they say nothing about
 * whether the user kept their records that day.
 */
data class HabitLog(
    val spending: Set<LocalDate> = emptySet(),
    val noSpend: Set<LocalDate> = emptySet(),
    val earlier: EarlierDays = EarlierDays(),
) {
    /** The same log without the days before [oldest], remembering what they added up to. */
    fun trimmedTo(oldest: LocalDate): HabitLog {
        val from = earlier.keptFrom
        if (from != null && oldest <= from) return this
        val done = spending + noSpend
        return HabitLog(
            spending.filterTo(HashSet()) { it >= oldest }, noSpend.filterTo(HashSet()) { it >= oldest },
            EarlierDays(
                keptFrom = oldest,
                fullTrays = earlier.fullTrays + Habits.fullTrays(done, from).count { it < oldest },
                runStart = Habits.runStart(oldest.minusDays(1), done, earlier),
            ),
        )
    }
}

/** What is remembered of days whose records are gone, so a long run doesn't shrink when old records are deleted. */
data class EarlierDays(
    /** Records from before this day are gone. */
    val keptFrom: LocalDate? = null,
    /** Full trays from the weeks that began before [keptFrom]. */
    val fullTrays: Int = 0,
    /** When the run that was still going on the day before [keptFrom] began. Null when there was none. */
    val runStart: LocalDate? = null,
)

enum class DayMark { SPENDING, NO_SPEND, EMPTY, FUTURE }

data class TrayDay(val date: LocalDate, val mark: DayMark, val isToday: Boolean) {
    val kuih: Kuih get() = Kuih.of(date)
    val earned: Boolean get() = mark == DayMark.SPENDING || mark == DayMark.NO_SPEND
}

data class Habit(
    val today: LocalDate,
    /** Monday to Sunday of the current week. */
    val week: List<TrayDay>,
    /** Days in a row up to today, or up to yesterday while today is still open. */
    val streak: Int,
    /** Monday-to-Sunday weeks with all seven days recorded, this one included. */
    val fullTrays: Int,
    val everRecorded: Boolean,
    /** An empty day earlier this week, after the first day ever recorded. It can still be filled in. */
    val canFillGap: Boolean,
) {
    val todayMark: DayMark get() = week.first { it.isToday }.mark
    val todayDone: Boolean get() = todayMark != DayMark.EMPTY
    val leftInTray: Int get() = week.count { !it.earned }
}

/**
 * The reward is for keeping records, never for spending: a day without spending earns the same kuih,
 * and a missed day can be filled in later, because complete records matter more than a perfect run.
 */
object Habits {
    fun of(today: LocalDate, log: HabitLog): Habit {
        val done = (log.spending + log.noSpend).filterTo(HashSet()) { it <= today }
        val monday = mondayOf(today)
        val week = (0L..6L).map { i ->
            val d = monday.plusDays(i)
            val mark = when {
                d > today -> DayMark.FUTURE
                d in log.spending -> DayMark.SPENDING
                d in log.noSpend -> DayMark.NO_SPEND
                else -> DayMark.EMPTY
            }
            TrayDay(d, mark, d == today)
        }
        val lastDay = if (today in done) today else today.minusDays(1)
        val streak = runStart(lastDay, done, log.earlier)?.let { ChronoUnit.DAYS.between(it, lastDay).toInt() + 1 } ?: 0
        val first = done.minOrNull()
        return Habit(
            today = today, week = week, streak = streak,
            fullTrays = log.earlier.fullTrays + fullTrays(done, log.earlier.keptFrom).size,
            everRecorded = first != null,
            canFillGap = first != null && week.any { it.mark == DayMark.EMPTY && !it.isToday && it.date > first },
        )
    }

    /** Mondays of the weeks with all seven days in [done], leaving out weeks that began before [from]. */
    internal fun fullTrays(done: Set<LocalDate>, from: LocalDate?): List<LocalDate> =
        done.groupingBy(::mondayOf).eachCount().filter { (monday, days) -> days == 7 && (from == null || monday >= from) }.keys.toList()

    /** First day of the unbroken run ending on [end], or null when [end] has no record. */
    internal fun runStart(end: LocalDate, done: Set<LocalDate>, earlier: EarlierDays): LocalDate? {
        var first: LocalDate? = null
        var day = end
        while (day in done) { first = day; day = day.minusDays(1) }
        // Reached the edge of what is still stored: the run may have started before it.
        return if (day.plusDays(1) == earlier.keptFrom && earlier.runStart != null) earlier.runStart else first
    }

    private fun mondayOf(d: LocalDate) = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
}
