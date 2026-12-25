package my.ondi.domain.card

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import my.ondi.domain.money.Sen

/** Something paid with the card. [categoryId] is null for a reload. */
data class CardSpend(val day: LocalDate, val amountSen: Sen, val categoryId: Long?, val merchant: String = "", val isReload: Boolean = false)

/** Which days still pay a line's best rate this month. */
enum class PayDays { ANY, WEEKENDS, WEEKDAYS }

data class RuleProgress(
    val rule: CashbackRule,
    val spentSen: Sen,
    /** Cashback for that spending once the card's minimum is reached. Never more than the cap. */
    val earnedSen: Sen,
    /** Spending that would take it to the cap at [bpsLeft]. Null when it is full, has no cap, or can't earn more this month. */
    val toSpendSen: Sen?,
    /** The best rate still to be had this month, and on which days. */
    val bpsLeft: Int,
    val daysLeft: PayDays,
) {
    val hasLimit: Boolean get() = rule.capSen != null && rule.bestBps > 0
    val isFull: Boolean get() = hasLimit && leftSen == 0L
    val leftSen: Sen get() = rule.capSen?.let { it - earnedSen } ?: 0
    /** No day that pays the line's top rate is left this month. */
    val bestDaysGone: Boolean get() = bpsLeft < rule.bestBps
}

data class CardProgress(
    val month: CardMonth,
    /** Days left in the card's month, today included. 0 once the month is over. */
    val daysLeft: Int,
    /** Everything that counts towards the minimum. */
    val spentSen: Sen,
    val minLeftSen: Sen,
    /** In the order the card lists them. */
    val rules: List<RuleProgress>,
    val otherSpentSen: Sen,
    val otherEarnedSen: Sen,
    /** What the month pays once the minimum is reached. */
    val unlockedSen: Sen,
    /** What it pays without the minimum. */
    val lowSen: Sen,
    /** What all the limits add up to. Null when nothing has one. */
    val maxSen: Sen?,
    /** Every limit is reached, so more spending earns next to nothing. */
    val isFull: Boolean,
) {
    val isUnlocked: Boolean get() = minLeftSen == 0L
    /** What the card pays if nothing more is spent this month. */
    val nowSen: Sen get() = if (isUnlocked) unlockedSen else lowSen
}

/** Works out where a card's month stands. An estimate: the bank goes by the day a payment is posted, which the app can't see. */
object CardTracker {
    fun track(card: CreditCard, spending: List<CardSpend>, month: CardMonth, today: LocalDate): CardProgress {
        val mine = spending.filter { it.day in month }
        val reloadLine = card.rules.indexOfFirst { it.takesReloads }.takeIf { it >= 0 }
        val byLine = mine.groupBy { if (it.isReload) reloadLine else card.lineFor(it.categoryId, it.merchant) }
        val left = if (today > month.last) emptyList() else daysFrom(maxOf(today, month.first), month.last)
        val rules = card.rules.mapIndexed { i, r ->
            val spends = byLine[i].orEmpty()
            val earned = capped(earned(spends.sumOf { it.amountSen * r.bpsOn(it.day) }), r.capSen)
            val weekend = r.weekendBps.takeIf { left.any { d -> d.isWeekend } } ?: 0
            val weekday = r.weekdayBps.takeIf { left.any { d -> !d.isWeekend } } ?: 0
            val best = maxOf(weekend, weekday)
            RuleProgress(
                r, spends.sumOf { it.amountSen }, earned,
                toSpendSen = r.capSen?.let { it - earned }?.takeIf { it > 0 && best > 0 }?.let { spendingFor(it, best) },
                bpsLeft = best,
                daysLeft = when { weekend == weekday -> PayDays.ANY; weekend > weekday -> PayDays.WEEKENDS; else -> PayDays.WEEKDAYS },
            )
        }
        val others = byLine[null].orEmpty().sumOf { it.amountSen }
        val otherEarned = capped(earned(others * card.otherBps), card.otherCapSen)
        val spent = mine.sumOf { it.amountSen }
        val minLeft = (card.minSpendSen - spent).coerceAtLeast(0)
        val limited = rules.filter { it.hasLimit }
        val sum = rules.sumOf { it.earnedSen } + otherEarned
        return CardProgress(
            month, left.size, spent, minLeft, rules, others, otherEarned,
            unlockedSen = capped(sum, card.totalCapSen),
            lowSen = capped(earned(spent * card.lowBps), card.lowCapSen),
            maxSen = if (limited.isEmpty() || rules.any { it.rule.capSen == null && it.rule.bestBps > 0 }) card.totalCapSen else capped(limited.sumOf { it.rule.capSen ?: 0 }, card.totalCapSen),
            isFull = minLeft == 0L && (limited.isNotEmpty() && limited.all { it.isFull } || card.totalCapSen != null && sum >= card.totalCapSen),
        )
    }

    /** Spending needed to earn [sen] at [bps], rounded up so it is never a sen short. */
    fun spendingFor(sen: Sen, bps: Int): Sen = (sen * 10_000 + bps - 1) / bps

    /** [weighted] is the sum of amount times rate, rounded half up to a sen. */
    internal fun earned(weighted: Long): Sen = (weighted + 5_000) / 10_000

    internal fun capped(sen: Sen, cap: Sen?): Sen = if (cap == null) sen else minOf(sen, cap)

    private fun daysFrom(first: LocalDate, last: LocalDate) = (0..ChronoUnit.DAYS.between(first, last)).map { first.plusDays(it) }
}

/** How much to put where in one month. [rule] is null for spending that no line covers. */
data class GoalPart(val rule: CashbackRule?, val spendSen: Sen, val earnSen: Sen)

data class CardGoal(val parts: List<GoalPart>) {
    val spendSen: Sen get() = parts.sumOf { it.spendSen }
    val earnSen: Sen get() = parts.sumOf { it.earnSen }
    /** Cashback as a share of the spending, in hundredths of a percent. */
    val returnBps: Int get() = if (spendSen == 0L) 0 else (earnSen * 10_000 / spendSen).toInt()
}

/** [best] is where another ringgit stops paying well. [maximum] is the least spending that earns everything the card can pay. */
data class CardGoals(val best: CardGoal, val maximum: CardGoal) {
    val areSame: Boolean get() = best == maximum

    companion object {
        /** Null when nothing on the card has a cap, so there is nothing to reach. */
        fun of(card: CreditCard): CardGoals? {
            if (card.rules.none { it.bestBps > 0 && (it.capSen ?: card.totalCapSen) != null }) return null
            return CardGoals(plan(card, everything = false), plan(card, everything = true))
        }

        /**
         * Highest rate first. Without [everything], the first line that would earn less than half of the average so far is where
         * it stops paying well: from there on, only the minimum still has to be reached.
         */
        private fun plan(card: CreditCard, everything: Boolean): CardGoal {
            val parts = mutableListOf<GoalPart>()
            var paysWell = true
            fun spent() = parts.sumOf { it.spendSen }
            fun earned() = parts.sumOf { it.earnSen }
            fun toMinimum() = (card.minSpendSen - spent()).coerceAtLeast(0)
            for (r in card.rules.filter { it.bestBps > 0 }.sortedByDescending { it.bestBps }) {
                val room = listOfNotNull(r.capSen, card.totalCapSen?.let { it - earned() }).minOrNull() ?: continue
                if (room <= 0) continue
                val full = CardTracker.spendingFor(room, r.bestBps)
                paysWell = paysWell && (everything || r.bestBps.toLong() * spent() * 2 >= earned() * 10_000)
                val spend = if (paysWell) full else minOf(full, toMinimum())
                if (spend > 0) parts += GoalPart(r, spend, CardTracker.capped(CardTracker.earned(spend * r.bestBps), room))
            }
            // The rest of the minimum goes wherever there is no limit.
            val rest = toMinimum()
            if (rest > 0) {
                val open = card.rules.filter { it.bestBps > card.otherBps && it.capSen == null }.maxByOrNull { it.bestBps }
                val room = listOfNotNull(card.otherCapSen.takeIf { open == null }, card.totalCapSen?.let { (it - earned()).coerceAtLeast(0) }).minOrNull()
                parts += GoalPart(open, rest, CardTracker.capped(CardTracker.earned(rest * (open?.bestBps ?: card.otherBps)), room))
            }
            return CardGoal(parts)
        }
    }
}
