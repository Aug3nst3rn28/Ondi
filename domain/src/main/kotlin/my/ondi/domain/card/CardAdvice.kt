package my.ondi.domain.card

import java.time.LocalDate
import my.ondi.domain.habit.Mood
import my.ondi.domain.money.Sen

/** The one thing worth knowing about a card today, for Ondi to say. */
sealed interface CardTip {
    /** The month is over. */
    data class Paid(val sen: Sen) : CardTip
    data class Unlock(val leftSen: Sen, val by: LocalDate, val waitingSen: Sen) : CardTip
    /** The rate applies today. */
    data class Now(val rule: CashbackRule, val bps: Int, val toSpendSen: Sen) : CardTip
    /** Better kept for another day, because [rule] pays more on [days]. */
    data class Later(val rule: CashbackRule, val bps: Int, val days: PayDays, val toSpendSen: Sen) : CardTip
    data class AllFull(val sen: Sen, val otherBps: Int) : CardTip
    /** Nothing has a cap, so there is only the running total. */
    data class SoFar(val sen: Sen) : CardTip
}

data class CardAdvice(val mood: Mood, val tip: CardTip) {
    companion object {
        private const val LAST_DAYS = 7

        fun of(card: CreditCard, p: CardProgress, today: LocalDate): CardAdvice {
            if (p.daysLeft == 0) return CardAdvice(Mood.READING, CardTip.Paid(p.nowSen))
            val unlock = CardTip.Unlock(p.minLeftSen, p.month.last, p.unlockedSen)
            // Close to the end, missing the minimum costs more than missing any one line.
            if (!p.isUnlocked && p.daysLeft <= LAST_DAYS) return CardAdvice(if (p.daysLeft <= 3) Mood.WORRIED else Mood.HAPPY, unlock)
            if (p.isFull) return CardAdvice(Mood.PARTY, CardTip.AllFull(p.unlockedSen, card.otherBps))
            val next = p.rules.filter { it.toSpendSen != null && !it.bestDaysGone }.maxByOrNull { it.bpsLeft }
            return when {
                next == null -> CardAdvice(Mood.HAPPY, if (p.isUnlocked) CardTip.SoFar(p.nowSen) else unlock)
                next.rule.bpsOn(today) == next.bpsLeft -> CardAdvice(Mood.HAPPY, CardTip.Now(next.rule, next.bpsLeft, next.toSpendSen ?: 0))
                else -> CardAdvice(Mood.HAPPY, CardTip.Later(next.rule, next.bpsLeft, next.daysLeft, next.toSpendSen ?: 0))
            }
        }
    }
}
