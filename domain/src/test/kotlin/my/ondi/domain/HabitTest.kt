package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.habit.*
import my.ondi.domain.model.Expense
import my.ondi.domain.model.PaymentMethod
import org.junit.Assert.*
import org.junit.Test

class HabitTest {
    /** A Thursday. */
    private val today = LocalDate.parse("2026-12-24")
    private fun days(vararg back: Int) = back.map { today.minusDays(it.toLong()) }.toSet()

    @Test fun `streak waits for today instead of breaking`() {
        val h = Habits.of(today, HabitLog(days(1, 2, 3)))
        assertEquals(3, h.streak); assertFalse(h.todayDone)
        assertEquals(4, Habits.of(today, HabitLog(days(0, 1, 2, 3))).streak)
        assertEquals(0, Habits.of(today, HabitLog(days(2, 3))).streak)
    }

    @Test fun `a day without spending counts the same`() {
        val h = Habits.of(today, HabitLog(days(0, 2), noSpend = days(1)))
        assertEquals(3, h.streak)
        assertEquals(DayMark.NO_SPEND, h.week[2].mark)
        assertTrue(h.week[2].earned)
    }

    @Test fun `spending wins over an earlier no-spending mark`() =
        assertEquals(DayMark.SPENDING, Habits.of(today, HabitLog(days(0), days(0))).todayMark)

    @Test fun `week runs Monday to Sunday with its own kuih`() {
        val h = Habits.of(today, HabitLog(days(0)))
        assertEquals(LocalDate.parse("2026-12-21"), h.week.first().date)
        assertEquals(Kuih.entries, h.week.map { it.kuih })
        assertEquals(listOf(DayMark.FUTURE, DayMark.FUTURE, DayMark.FUTURE), h.week.takeLast(3).map { it.mark })
        assertEquals(6, h.leftInTray)
        assertEquals(3, h.week.indexOfFirst { it.isToday })
    }

    @Test fun `filling a gap joins the run and completes the tray`() {
        val sunday = LocalDate.parse("2026-12-27")
        val six = (0L..6L).filter { it != 3L }.map { sunday.minusDays(it) }.toSet()
        val before = Habits.of(sunday, HabitLog(six))
        assertEquals(3, before.streak); assertEquals(0, before.fullTrays); assertTrue(before.canFillGap)
        val after = Habits.of(sunday, HabitLog(six, setOf(sunday.minusDays(3))))
        assertEquals(7, after.streak); assertEquals(1, after.fullTrays); assertFalse(after.canFillGap); assertEquals(0, after.leftInTray)
    }

    @Test fun `days before the first record are not gaps, and future dates earn nothing`() {
        val h = Habits.of(today, HabitLog(days(0, -1, -2)))
        assertFalse(h.canFillGap); assertEquals(1, h.streak); assertEquals(DayMark.FUTURE, h.week[4].mark)
        val none = Habits.of(today, HabitLog(days(-1)))
        assertFalse(none.everRecorded); assertEquals(0, none.streak)
    }

    /** Deleting old records must never change what the user sees: not the run, not the full trays. */
    @Test fun `runs and full trays survive the three-month limit`() {
        val rnd = Random(7)
        repeat(300) { round ->
            // From never missing a day to missing many.
            val chance = listOf(1.0, 0.995, 0.97, 0.8)[round % 4]
            val start = LocalDate.parse("2026-01-01").plusDays(rnd.nextLong(40))
            var kept = HabitLog()
            var all = HabitLog()
            for (n in 0L until 330L) {
                val day = start.plusDays(n)
                if (rnd.nextDouble() < chance) {
                    val spent = rnd.nextBoolean()
                    val add = { l: HabitLog -> if (spent) l.copy(spending = l.spending + day) else l.copy(noSpend = l.noSpend + day) }
                    all = add(all); kept = add(kept)
                }
                // The clean-up may skip days, when the phone is off for instance.
                if (rnd.nextInt(3) > 0) kept = kept.trimmedTo(Retention.oldestDay(day))
                val a = Habits.of(day, all)
                val k = Habits.of(day, kept)
                assertEquals("streak on $day, round $round", a.streak, k.streak)
                assertEquals("full trays on $day, round $round", a.fullTrays, k.fullTrays)
                assertEquals(a.week, k.week)
            }
            assertTrue(kept.spending.size + kept.noSpend.size <= 95)
        }
    }

    private fun month(spent: Long, budget: Long?, month: YearMonth = YearMonth.from(today)) = Analytics.monthSummary(
        month, today, if (spent == 0L) emptyList() else listOf(Expense(1, spent, 1, PaymentMethod.CASH, AppTime.noon(month.atDay(1)))), budget, emptyList(),
    )
    private fun say(spent: Long, budget: Long?, log: HabitLog) = Cheers.forHome(month(spent, budget), Habits.of(today, log), true)

    @Test fun `what Ondi says follows the facts`() {
        assertEquals(Cheer(Mood.HAPPY, Line.Hello), say(0, null, HabitLog()))
        assertEquals(Cheer(Mood.HAPPY, Line.KeepGoing(4)), say(5000, null, HabitLog(days(1, 2, 3))))
        assertEquals(Cheer(Mood.HAPPY, Line.KuihWaiting), say(5000, null, HabitLog(days(4))))
        assertEquals(Cheer(Mood.PARTY, Line.InTheTray(Kuih.ANG_KU)), say(5000, 100_000, HabitLog(days(0))))
        assertEquals(Cheer(Mood.PARTY, Line.NoSpending(Kuih.ANG_KU)), say(5000, null, HabitLog(days(3), days(0))))
        assertEquals(Cheer(Mood.WORRIED, Line.OverBudget(1_000)), say(101_000, 100_000, HabitLog(days(0))))
        // 8 days left of a RM 1,000 month: RM 10 a day is far below the usual RM 32.
        assertEquals(Cheer(Mood.WORRIED, Line.GoEasy(1_000)), say(92_000, 100_000, HabitLog(days(0))))
        // Paying rent on the 1st is not a warning sign on its own.
        assertEquals(Mood.PARTY, say(60_000, 100_000, HabitLog(days(0))).mood)
    }

    @Test fun `a full week is celebrated on its last day`() {
        val sunday = LocalDate.parse("2026-12-27")
        val h = Habits.of(sunday, HabitLog((0L..6L).map { sunday.minusDays(it) }.toSet()))
        val s = Analytics.monthSummary(YearMonth.from(sunday), sunday, emptyList(), null, emptyList())
        assertEquals(Cheer(Mood.PARTY, Line.FullTray), Cheers.forHome(s, h, true))
    }

    @Test fun `past months are summed up, not cheered at`() {
        val nov = YearMonth.of(2026, 11)
        val h = Habits.of(today, HabitLog(days(0)))
        assertEquals(Cheer(Mood.PARTY, Line.WithinBudget(nov, 10_000)), Cheers.forHome(month(90_000, 100_000, nov), h, false))
        assertEquals(Cheer(Mood.READING, Line.WentOver(nov, 500)), Cheers.forHome(month(100_500, 100_000, nov), h, false))
        assertEquals(Cheer(Mood.READING, Line.LookingBack(nov)), Cheers.forHome(month(0, 100_000, nov), h, false))
    }
}
