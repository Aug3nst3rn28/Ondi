package my.ondi.domain.usecase

import java.time.Clock
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.card.CardAdvice
import my.ondi.domain.card.CardMonth
import my.ondi.domain.card.CardProgress
import my.ondi.domain.card.CardSpend
import my.ondi.domain.card.CardTracker
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.Reload
import my.ondi.domain.model.ExpenseFilter
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.repository.CardRepository
import my.ondi.domain.repository.ExpenseRepository

data class CardView(val card: CreditCard, val progress: CardProgress, val advice: CardAdvice, /** This month's, newest first. */ val reloads: List<Reload>)

/** Every card with where its month stands. */
class ObserveCards(private val cards: CardRepository, private val expenses: ExpenseRepository, private val clock: Clock) {
    /** [back] is how many months ago: 0 for the one running now, up to [MAX_BACK]. */
    operator fun invoke(back: Int = 0): Flow<List<CardView>> {
        val since = AppTime.startOfDay(Retention.oldestDay(AppTime.today(clock)))
        return combine(cards.observeAll(), cards.observeReloads(), expenses.observe(ExpenseFilter(fromMillis = since))) { list, reloads, spending ->
            val today = AppTime.today(clock)
            // Banks leave installment payments out of both the minimum and the cashback.
            val byCard = spending.filter { it.cardId != null && it.source != ExpenseSource.INSTALLMENT && !it.isCardBill }.groupBy { it.cardId }
            list.map { card ->
                val month = CardMonth.starting(YearMonth.from(CardMonth.of(today, card.startDay).first).minusMonths(back.toLong()), card.startDay)
                val mine = reloads.filter { it.cardId == card.id && it.day in month }.sortedByDescending { it.day }
                val spends = byCard[card.id].orEmpty().map { CardSpend(AppTime.dateOf(it.occurredAt), it.amountSen, it.categoryId, it.merchant) } +
                    mine.map { CardSpend(it.day, it.amountSen, null, isReload = true) }
                val progress = CardTracker.track(card, spends, month, today)
                CardView(card, progress, CardAdvice.of(card, progress, today), mine)
            }
        }
    }

    companion object { const val MAX_BACK = Retention.MONTHS - 1 }
}
