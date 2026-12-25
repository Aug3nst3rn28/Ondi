package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.random.Random
import my.ondi.domain.card.CardAdvice
import my.ondi.domain.card.CardGoals
import my.ondi.domain.card.CardMonth
import my.ondi.domain.card.CardPreset
import my.ondi.domain.card.CardSpend
import my.ondi.domain.card.CardTip
import my.ondi.domain.card.CardTracker
import my.ondi.domain.card.CashbackRule
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.PayDays
import my.ondi.domain.card.isWeekend
import my.ondi.domain.habit.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditCardTest {
    private val groceries = 1L
    private val dining = 2L
    private val mamak = 3L
    private val fuel = 4L
    private val misc = 5L
    private val ids = mapOf("Groceries" to groceries, "Dining" to dining, "Mamak" to mamak, "Fuel" to fuel)
    private val wise = CardPreset.HLB_WISE.create { ids[it] }

    private fun day(s: String) = LocalDate.parse(s)
    private fun spend(d: String, sen: Long, category: Long, shop: String = "") = CardSpend(day(d), sen, category, shop)
    private fun track(card: CreditCard, today: String, vararg s: CardSpend) = CardTracker.track(card, s.toList(), CardMonth.of(day(today), card.startDay), day(today))

    /** Table 3 of the bank's own terms: RM65.04, which it pays as RM65. */
    @Test fun theBanksWorkedExampleComesOutTheSame() {
        val p = track(
            wise, "2024-07-31",
            spend("2024-07-13", 135_00, dining), spend("2024-07-13", 150_00, groceries), spend("2024-07-13", 150_00, fuel),
            spend("2024-07-11", 1500_00, misc, "Lazada"), spend("2024-07-23", 20_00, misc),
        )
        assertEquals(listOf(20_00L, 15_00L, 15_00L, 15_00L), p.rules.map { it.earnedSen })
        assertEquals(4L, p.otherEarnedSen)
        assertEquals(65_04L, p.nowSen)
        assertEquals(65_00L, p.maxSen)
        assertTrue(p.isFull)
    }

    @Test fun belowTheMinimumOnlyTheLowRateIsPaid() {
        val p = track(wise, "2026-12-20", spend("2026-12-05", 100_00, dining), spend("2026-12-08", 400_00, misc))
        assertFalse(p.isUnlocked)
        assertEquals(500_00L, p.minLeftSen)
        assertEquals(1_00L, p.nowSen) // 0.2% of RM500
        assertEquals(15_80L, p.unlockedSen) // what waits behind the minimum: 15% of RM100 and 0.2% of RM400
        // The low rate has its own limit.
        assertEquals(2_00L, CardTracker.track(wise.copy(minSpendSen = 5000_00), listOf(spend("2026-12-08", 3000_00, misc)), CardMonth.of(day("2026-12-20"), 1), day("2026-12-20")).nowSen)
    }

    @Test fun goalsForTheWiseCard() {
        val g = CardGoals.of(wise)!!
        assertEquals(1000_00L, g.best.spendSen)
        assertEquals(55_67L, g.best.earnSen)
        assertEquals(556, g.best.returnBps)
        assertEquals(listOf(133_34L, 150_00L, 150_00L, 566_66L), g.best.parts.map { it.spendSen })
        assertEquals(1933_34L, g.maximum.spendSen)
        assertEquals(65_00L, g.maximum.earnSen)
        assertEquals(336, g.maximum.returnBps)
        assertFalse(g.areSame)
    }

    @Test fun aShopNamedOnTheCardDecidesBeforeTheCategory() {
        fun line(category: Long, shop: String) = wise.lineFor(category, shop)?.let { wise.rules[it].name }
        assertEquals("Dining", line(mamak, "Restoran Mamak Ali"))
        assertEquals("Online spend", line(dining, "foodpanda"))
        assertEquals("Online spend", line(dining, "GrabFood - Nasi Kandar"))
        assertEquals("Online spend", line(misc, "TOUCH N GO SDN BHD"))
        assertEquals("Online spend", line(misc, "TNG eWallet"))
        assertEquals("Groceries & Essentials", line(dining, "7-ELEVEN SS2"))
        assertEquals("Groceries & Essentials", line(misc, "Watson's".replace("'s", "s") + " Mid Valley"))
        assertEquals("Groceries & Essentials", line(misc, "Caring Pharmacy"))
        assertEquals("Petrol", line(fuel, "Petronas"))
        assertNull(line(misc, "Uniqlo"))
        assertNull(line(misc, "Programming books")) // "gram" is inside a word, and "Grab" is not there at all
        assertNull(line(misc, ""))
    }

    @Test fun aReloadCountsAsOnlineSpendingAndTowardsTheMinimum() {
        val p = track(wise, "2026-12-20", CardSpend(day("2026-12-03"), 300_00, null, isReload = true))
        assertEquals(700_00L, p.minLeftSen)
        assertEquals(3_00L, p.rules.single { it.rule.takesReloads }.earnedSen)
        assertEquals(0L, p.otherSpentSen)
        // A card with no line for reloads still counts them, at the rate for everything else.
        val plain = track(wise.copy(rules = wise.rules.map { it.copy(takesReloads = false) }), "2026-12-20", CardSpend(day("2026-12-03"), 300_00, null, isReload = true))
        assertEquals(300_00L, plain.otherSpentSen)
    }

    @Test fun whatIsLeftDependsOnTheDaysLeft() {
        // RM40 on a weekday earned 20 sen of the RM20, so RM19.80 is left at 15%.
        val early = track(wise, "2026-12-10", spend("2026-12-09", 40_00, dining)).rules[0]
        assertEquals(20L, early.earnedSen)
        assertEquals(132_00L, early.toSpendSen)
        assertEquals(PayDays.WEEKENDS, early.daysLeft)
        assertFalse(early.bestDaysGone)
        // From Monday the 28th there is no weekend left in December 2026.
        val late = track(wise, "2026-12-28", spend("2026-12-09", 40_00, dining)).rules[0]
        assertTrue(late.bestDaysGone)
        assertEquals(50, late.bpsLeft)
        // Once full there is nothing to spend, and after the month nothing can be added.
        assertNull(track(wise, "2026-12-13", spend("2026-12-12", 200_00, dining)).rules[0].toSpendSen)
        val over = CardTracker.track(wise, listOf(spend("2026-11-07", 40_00, dining)), CardMonth.of(day("2026-11-07"), 1), day("2026-12-05"))
        assertEquals(0, over.daysLeft)
        assertNull(over.rules[0].toSpendSen)
    }

    @Test fun twoIdenticalLinesAreNotCountedTwice() {
        val line = CashbackRule("Dining", 500, 500, 50_00, setOf(dining))
        val card = CreditCard(name = "x", colorArgb = 0, rules = listOf(line, line))
        assertEquals(5_00L, track(card, "2026-12-10", spend("2026-12-09", 100_00, dining)).nowSen)
    }

    @Test fun goalsStopAtTheLimitForTheWholeCard() {
        val card = CreditCard(
            name = "x", colorArgb = 0, totalCapSen = 30_00,
            rules = listOf(CashbackRule("A", 1000, 1000, 20_00), CashbackRule("B", 500, 500, 20_00)),
        )
        val g = CardGoals.of(card)!!
        assertEquals(30_00L, g.maximum.earnSen)
        assertEquals(400_00L, g.maximum.spendSen) // RM200 at 10%, then only RM10 of cashback left to earn at 5%
        // Lines without limits of their own share the card's.
        val shared = CardGoals.of(card.copy(rules = listOf(CashbackRule("A", 200, 500))))!!
        assertEquals(600_00L, shared.maximum.spendSen)
        assertTrue(shared.areSame)
    }

    @Test fun aCardWithoutLimitsHasNothingToReach() {
        val card = CreditCard(name = "1% on everything", colorArgb = 0, otherBps = 100)
        assertNull(CardGoals.of(card))
        val p = track(card, "2026-12-10", spend("2026-12-09", 250_00, dining))
        assertEquals(2_50L, p.nowSen)
        assertNull(p.maxSen)
        assertFalse(p.isFull)
        assertEquals(CardTip.SoFar(2_50), CardAdvice.of(card, p, day("2026-12-10")).tip)
    }

    @Test fun cardMonthsFollowEachOtherWithoutGapsOrOverlaps() {
        for (start in 1..31) {
            var m = CardMonth.of(day("2026-01-15"), start)
            repeat(40) {
                val next = CardMonth.of(m.last.plusDays(1), start)
                assertEquals("start $start after $m", m.last.plusDays(1), next.first)
                assertEquals(m, CardMonth.of(m.first, start))
                assertEquals(m, CardMonth.of(m.last, start))
                assertEquals(m, CardMonth.starting(YearMonth.from(m.first), start))
                m = next
            }
        }
        assertEquals(CardMonth(day("2026-11-15"), day("2026-12-14")), CardMonth.of(day("2026-12-14"), 15))
        assertEquals(CardMonth(day("2026-12-15"), day("2027-01-14")), CardMonth.of(day("2026-12-15"), 15))
    }

    /** The app deletes records after three months, so it may only show card months that are still complete. */
    @Test fun theMonthsShownAreNeverPartlyDeleted() {
        var today = day("2026-01-01")
        while (today.year < 2029) {
            for (start in 1..31) {
                val now = CardMonth.of(today, start)
                val oldest = CardMonth.starting(YearMonth.from(now.first).minusMonths(2), start)
                assertTrue("$today start $start: $oldest", oldest.first >= Retention.oldestDay(today))
            }
            today = today.plusDays(1)
        }
    }

    @Test fun ondiPicksTheMostUsefulTip() {
        fun tip(today: String, vararg s: CardSpend) = CardAdvice.of(wise, track(wise, today, *s), day(today))
        // Thursday: dining pays more at the weekend. Saturday: today is the day.
        assertEquals(CardTip.Later(wise.rules[0], 1500, PayDays.WEEKENDS, 133_34), tip("2026-12-10").tip)
        assertEquals(CardTip.Now(wise.rules[0], 1500, 133_34), tip("2026-12-12").tip)
        // The last week is about the minimum, and the last days get worrying.
        assertEquals(CardAdvice(Mood.HAPPY, CardTip.Unlock(1000_00, day("2026-12-31"), 0)), tip("2026-12-26"))
        assertEquals(Mood.WORRIED, tip("2026-12-30").mood)
        // Past the minimum with no weekend left, only the online line still pays its full rate.
        assertEquals(CardTip.Now(wise.rules[3], 100, 1500_00), tip("2026-12-29", spend("2026-12-01", 1000_00, misc)).tip)
        val full = arrayOf(spend("2026-12-05", 200_00, dining), spend("2026-12-05", 200_00, groceries), spend("2026-12-06", 200_00, fuel), spend("2026-12-07", 1500_00, misc, "Shopee"))
        assertEquals(CardAdvice(Mood.PARTY, CardTip.AllFull(65_00, 20)), tip("2026-12-15", *full))
        val past = CardTracker.track(wise, full.toList(), CardMonth.of(day("2026-12-05"), 1), day("2027-01-03"))
        assertEquals(CardTip.Paid(65_00), CardAdvice.of(wise, past, day("2027-01-03")).tip)
    }

    /** Whatever the card, doing exactly what a goal says must earn what the goal says, and the tracker must agree that it did. */
    @Test fun followingAGoalEarnsWhatItPromises() {
        val r = Random(7)
        val sat = day("2026-12-12")
        val mon = day("2026-12-14")
        repeat(3_000) { n ->
            val card = CreditCard(
                name = "c$n", colorArgb = 0, minSpendSen = r.nextLong(0, 4) * 500_00, otherBps = r.nextInt(0, 60),
                totalCapSen = if (r.nextInt(4) == 0) r.nextLong(10, 120) * 100 else null,
                rules = List(r.nextInt(1, 6)) { i ->
                    CashbackRule("r$i", r.nextInt(0, 12) * 50, r.nextInt(0, 31) * 50, if (r.nextInt(5) == 0) null else r.nextLong(5, 60) * 100, setOf(100L + i))
                },
            )
            val goals = CardGoals.of(card) ?: return@repeat
            for (goal in listOf(goals.best, goals.maximum)) {
                val spends = goal.parts.map { part ->
                    val rule = part.rule
                    CardSpend(if (rule == null || rule.weekendBps >= rule.weekdayBps) sat else mon, part.spendSen, rule?.let { card.rules.indexOf(it) + 100L } ?: 99L)
                }
                val p = CardTracker.track(card, spends, CardMonth.of(sat, 1), day("2026-12-20"))
                assertTrue("$card\n$goal", p.isUnlocked)
                assertTrue("$card\n$goal\nearned ${p.unlockedSen}", abs(p.unlockedSen - goal.earnSen) <= goal.parts.size)
            }
            val all = CardTracker.track(
                card, goals.maximum.parts.map { x -> CardSpend(if (x.rule == null || x.rule!!.weekendBps >= x.rule!!.weekdayBps) sat else mon, x.spendSen, x.rule?.let { card.rules.indexOf(it) + 100L } ?: 99L) },
                CardMonth.of(sat, 1), day("2026-12-20"),
            )
            assertTrue("$card\n${goals.maximum}\n$all", all.isFull)
            assertTrue("$card\n$goals", goals.best.spendSen <= goals.maximum.spendSen)
            assertTrue("$card\n$goals", goals.best.spendSen >= card.minSpendSen)
        }
    }

    @Test fun weekendsAreSaturdayAndSunday() = assertEquals(
        listOf(false, false, false, false, false, true, true), (0L..6L).map { day("2026-12-21").plusDays(it).isWeekend }, // from a Monday
    )
}
