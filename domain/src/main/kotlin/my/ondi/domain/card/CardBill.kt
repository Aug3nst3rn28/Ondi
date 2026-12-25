package my.ondi.domain.card

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.AppTime
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.model.Expense
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen

/** What is known about the bill of [card], or of all credit cards when that is null: [recordedSen] was bought in [month], the last one that is over. */
data class CardBillCheck(
    val card: CreditCard?, val month: CardMonth, val recordedSen: Sen,
    /** How much of [recordedSen] was paid off by earlier payments of the same bill. */
    val paidBeforeSen: Sen = 0,
) {
    /**
     * The part of a payment that no recorded purchase explains. When nothing at all is recorded there is nothing to compare with:
     * the purchases may be there without the card. Then it is up to the user.
     */
    fun unrecorded(amountSen: Sen): Sen = if (recordedSen == 0L) 0 else (amountSen - (recordedSen - paidBeforeSen).coerceAtLeast(0)).coerceAtLeast(0)
}

/**
 * Tells when what is being typed in is probably the payment of a credit card bill. What was bought with the card is recorded
 * already, so counting the bill as well would count everything twice. It only leads to a question, never to a decision.
 */
object CardBill {
    private val CARD = Regex(
        """\bcredit ?cards?\b|\bkad kredit\b|信用卡|\b(?:card|cc) (?:bill|(?:re)?payment|statement)\b|\b(?:pay|bayar|bil|bayaran) (?:cc|card|kad)\b|卡账单|还卡""",
        RegexOption.IGNORE_CASE,
    )
    /** What the bank charges for the card is spending like any other. */
    private val CHARGE = Regex("""\b(?:fees?|charges?|interest|insurance|tax|yuran|caj|faedah|insurans|cukai)\b|年费|手续费|利息|保险|税""", RegexOption.IGNORE_CASE)

    /** The words any card bill can have, so what is left names the card or its bank. */
    private val COMMON = Regex(
        """\b(?:credit|cards?|cc|bank|bills?|statement|(?:re)?payments?|pay|kad|kredit|bil|bayar(?:an)?)\b|信用卡|银行|账单|还款?|卡""", RegexOption.IGNORE_CASE,
    )

    /** How many card months back a bill can be from. */
    private const val MONTHS_BACK = 2

    fun isNamedIn(text: String, cardNames: List<String> = emptyList()): Boolean =
        (CARD.containsMatchIn(text) && !CHARGE.containsMatchIn(text)) || cardNames.any { it.trim().equals(text.trim(), ignoreCase = true) }

    /** Whether two names of card bills are about the same card: "HLB credit card" and "HLB Wise", but not "Maybank credit card". */
    fun isSameCard(a: String, b: String): Boolean {
        val x = a.replace(COMMON, " ").trim()
        val y = b.replace(COMMON, " ").trim()
        return (x.isEmpty() && y.isEmpty()) || DuplicateDetector.similarity(x, y) >= DuplicateDetector.ALIKE
    }

    /** The card a bill called [text] is for. Null when that could be any of several. */
    fun cardFor(text: String, cards: List<CreditCard>): CreditCard? = cards.filter { isSameCard(text, it.name) }.singleOrNull() ?: cards.singleOrNull()

    /** Compares a payment at [paidAt] with [expenses]. @param card the one it is for, null for all together. @param ignoreId the payment itself, when it is saved already. */
    fun check(paidAt: Long, card: CreditCard?, expenses: List<Expense>, cards: List<CreditCard>, ignoreId: Long = 0): CardBillCheck {
        val startDay = card?.startDay ?: 1
        val running = CardMonth.of(AppTime.dateOf(paidAt), startDay)
        val month = CardMonth.starting(YearMonth.from(running.first).minusMonths(1), startDay)
        val bought = expenses.filter { e ->
            !e.isCardBill && (ignoreId == 0L || e.id != ignoreId) && AppTime.dateOf(e.occurredAt) in month && when {
                card == null -> e.cardId != null || e.paymentMethod == PaymentMethod.CREDIT_CARD
                // With only one card, "credit card" can't mean another.
                e.cardId == null -> cards.size == 1 && e.paymentMethod == PaymentMethod.CREDIT_CARD
                else -> e.cardId == card.id
            }
        }
        val before = expenses.filter {
            it.isCardBill && (ignoreId == 0L || it.id != ignoreId) && it.occurredAt <= paidAt && AppTime.dateOf(it.occurredAt) in running && cardFor(it.merchant, cards)?.id == card?.id
        }
        return CardBillCheck(card, month, bought.sumOf { it.amountSen }, before.sumOf { it.amountSen - it.spentSen })
    }

    /** Whether [amountSen] is exactly what was spent in a month that was over by [day], with one of [cards] or by credit card altogether. */
    fun isMonthTotal(amountSen: Sen, day: LocalDate, expenses: List<Expense>, cards: List<CreditCard>): Boolean {
        val byCard = expenses.filter { !it.isCardBill && (it.cardId != null || it.paymentMethod == PaymentMethod.CREDIT_CARD) }
        val groups = cards.map { card -> card.startDay to byCard.filter { it.cardId == card.id } } + (1 to byCard)
        return groups.any { (startDay, list) ->
            val running = YearMonth.from(CardMonth.of(day, startDay).first)
            (1L..MONTHS_BACK).any { back ->
                val month = CardMonth.starting(running.minusMonths(back), startDay)
                val bought = list.filter { AppTime.dateOf(it.occurredAt) in month }
                // The same amount as one purchase is more likely that purchase again, such as a subscription.
                bought.size > 1 && bought.sumOf { it.amountSen } == amountSen
            }
        }
    }
}
