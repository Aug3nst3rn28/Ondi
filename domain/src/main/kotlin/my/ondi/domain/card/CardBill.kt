package my.ondi.domain.card

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.AppTime
import my.ondi.domain.capture.DuplicateDetector
import my.ondi.domain.model.Expense
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Sen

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
