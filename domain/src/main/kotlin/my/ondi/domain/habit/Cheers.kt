package my.ondi.domain.habit

import java.time.YearMonth
import my.ondi.domain.analytics.MonthSummary
import my.ondi.domain.money.Sen

enum class Mood { HAPPY, PARTY, SLEEPY, WORRIED, READING }

/** What Ondi has to say. Only the facts are here: the app puts them into words, in the language it is showing. */
sealed interface Line {
    data class LookingBack(val month: YearMonth) : Line
    data class WithinBudget(val month: YearMonth, val leftSen: Sen) : Line
    data class WentOver(val month: YearMonth, val overSen: Sen) : Line
    data object Hello : Line
    data class OverBudget(val overSen: Sen) : Line
    /** Recording today would make this many days in a row. */
    data class KeepGoing(val days: Int) : Line
    data object KuihWaiting : Line
    data class GoEasy(val perDaySen: Sen) : Line
    data object FullTray : Line
    data class NoSpending(val kuih: Kuih) : Line
    data class InTheTray(val kuih: Kuih) : Line
}

data class Cheer(val mood: Mood, val line: Line)

/** Chooses what Ondi says on the home screen. Facts first, never a scolding. */
object Cheers {
    fun forHome(s: MonthSummary, h: Habit, isCurrentMonth: Boolean): Cheer {
        val budget = s.budgetSen?.takeIf { it > 0 }
        if (!isCurrentMonth) {
            return when {
                budget == null || s.spentSen == 0L -> Cheer(Mood.READING, Line.LookingBack(s.month))
                s.spentSen <= budget -> Cheer(Mood.PARTY, Line.WithinBudget(s.month, budget - s.spentSen))
                else -> Cheer(Mood.READING, Line.WentOver(s.month, s.spentSen - budget))
            }
        }
        if (!h.everRecorded) return Cheer(Mood.HAPPY, Line.Hello)
        if (budget != null && s.spentSen > budget) return Cheer(Mood.WORRIED, Line.OverBudget(s.spentSen - budget))
        if (!h.todayDone) return Cheer(Mood.HAPPY, if (h.streak >= 2) Line.KeepGoing(h.streak + 1) else Line.KuihWaiting)
        val perDay = s.perDayLeftSen
        if (budget != null && perDay != null && perDay < budget / s.month.lengthOfMonth() / 2) return Cheer(Mood.WORRIED, Line.GoEasy(perDay))
        val kuih = Kuih.of(h.today)
        return Cheer(
            Mood.PARTY,
            when {
                h.leftInTray == 0 -> Line.FullTray
                h.todayMark == DayMark.NO_SPEND -> Line.NoSpending(kuih)
                else -> Line.InTheTray(kuih)
            },
        )
    }
}
