package my.ondi.domain.capture

import java.security.MessageDigest
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Money
import my.ondi.domain.money.Sen

/** In-memory only. Never log this or write it to disk: the text can hold balances and account digits. */
class RawNotification(
    val packageName: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    /** From the phone's own SMS app, where only bank alerts may be read. */
    val isSms: Boolean = false,
) {
    override fun toString() = "RawNotification(redacted)"
}

enum class IgnoreReason {
    NO_AMOUNT, SECURITY_CODE,
    /** The user still has to approve it. The payment itself alerts again. */
    NEEDS_APPROVAL,
    FAILED, MONEY_IN,
    /** Moved between the user's own accounts, or paid off a card: reloads, card bills, withdrawals. It counts when it is spent. */
    OWN_MONEY,
    REMINDER, PROMOTION, NOT_A_PAYMENT,
}

sealed interface ParseResult {
    data class Payment(
        val amountSen: Sen,
        val merchant: String?,
        val reference: String?,
        val paymentMethod: PaymentMethod,
        /** What the alert calls the card, such as "HLB WISE VISA". Only for finding the user's own card. */
        val cardName: String?,
        /** Stable across re-posts of the same notification. */
        val fingerprint: String,
    ) : ParseResult

    data class Ignored(val reason: IgnoreReason) : ParseResult
}

/** Swap or add parsers per app if a bank's wording needs special handling. */
fun interface NotificationParser {
    fun parse(n: RawNotification): ParseResult
}

/**
 * Reads payment alerts in English, Malay and Chinese by their wording (see [AlertWords]). It leans towards ignoring:
 * a missed payment is a quick manual entry, a wrong one is noise. Nothing it returns reaches the totals until the
 * user confirms it.
 */
class HeuristicNotificationParser : NotificationParser {
    private val words = AlertWords

    override fun parse(n: RawNotification): ParseResult {
        val title = words.tidy(n.title)
        val body = words.tidy(n.text)
        val text = "$title\n$body"
        fun no(why: IgnoreReason) = ParseResult.Ignored(why)

        if (n.isSms && !words.BANK_SMS.containsMatchIn(body)) return no(IgnoreReason.NOT_A_PAYMENT)
        if (words.SECURITY.containsMatchIn(text)) return no(IgnoreReason.SECURITY_CODE)
        val amount = findAmount(text) ?: return no(IgnoreReason.NO_AMOUNT)
        val facts = words.IF.replace(text, "")
        if (words.APPROVAL.containsMatchIn(facts)) return no(IgnoreReason.NEEDS_APPROVAL)
        if (words.FAILED.containsMatchIn(facts)) return no(IgnoreReason.FAILED)
        slip(n, title, body, amount)?.let { return it }

        // The sentence with the amount says best what happened: others may be adverts or tips. A title like "Transfer
        // successful" goes with money both ways, so it only counts when nothing else says.
        val sentence = sentenceWith(text, amount.at)
        val about = "$title\n$sentence"
        val said = listOf(sentence, body).firstOrNull { s -> listOf(words.SPEND, words.WAY_TO_PAY, words.MONEY_IN).any { it.containsMatchIn(s) } }
        val spend = listOfNotNull(words.SPEND.find(said ?: text), words.WAY_TO_PAY.find(said ?: text)).minOfOrNull { it.range.first }
        val moneyIn = words.MONEY_IN.find(said ?: text)?.range?.first
        if (moneyIn != null && (spend == null || moneyIn <= spend) || words.REFUND.containsMatchIn(text.substring(0, amount.at.first))) return no(IgnoreReason.MONEY_IN)
        if (words.isOwnMoney(about)) return no(IgnoreReason.OWN_MONEY)
        if (words.REMINDER.containsMatchIn(about)) return no(IgnoreReason.REMINDER)
        val byTitle = said == null && '!' !in title && !words.DO_IT.containsMatchIn(body)
        val happened = spend != null && (words.SPEND.containsMatchIn(said ?: text) || words.DONE.containsMatchIn(text) || byTitle)
        if (!happened) return no(if (words.PROMO.containsMatchIn(text)) IgnoreReason.PROMOTION else IgnoreReason.NOT_A_PAYMENT)
        if (words.ADVERT.containsMatchIn(about) || words.DO_IT.containsMatchIn(sentence)) return no(IgnoreReason.PROMOTION)

        val bank = if (n.isSms) words.SMS_BANK.find(body)?.groupValues?.get(1) else null
        val card = words.CARD.findAll(text).joinToString(" ") { it.value }.ifEmpty { null }?.let { listOfNotNull(bank, it).joinToString(" ") }
        val shop = ShopFinder.find(text, amount.at) ?: KnownPaymentApps.find(n.packageName)?.shop
        return payment(n, amount, shop, methodFor(n.packageName, text, card), card, text)
    }

    private class Amount(val sen: Sen, val at: IntRange)

    /** The first amount that is about this payment, and not a balance, a limit or a reward next to it. */
    private fun findAmount(text: String): Amount? = words.AMOUNT.findAll(text).firstNotNullOfOrNull { m ->
        val number = m.groupValues.drop(1).first { it.isNotEmpty() }.replace(",", "")
        val before = text.substring(maxOf(0, m.range.first - 40), m.range.first)
        val sen = Money.parse(number)?.takeIf { it > 0 }
        if (sen == null || words.SIDE_BEFORE.containsMatchIn(before) || words.SIDE_AFTER.containsMatchIn(text.substring(m.range.last + 1))) null
        else Amount(sen, m.range)
    }

    private fun sentenceWith(text: String, at: IntRange): String {
        val from = words.SENTENCE_END.findAll(text.substring(0, at.first)).lastOrNull()?.range?.last?.plus(1) ?: 0
        val to = words.SENTENCE_END.find(text, at.last + 1)?.range?.first ?: text.length
        return text.substring(from, to)
    }

    /**
     * Wallets for tapping show a slip instead of a sentence. Samsung puts the card in the title and the shop beside the amount.
     * Google puts the shop in the title and the card after the amount.
     */
    private fun slip(n: RawNotification, title: String, body: String, amount: Amount): ParseResult.Payment? {
        val rest = words.AMOUNT.replace(body, "\n").trim()
        if (words.SENTENCE.containsMatchIn(rest) || listOf(words.MONEY_IN, words.REMINDER, words.PROMO).any { it.containsMatchIn("$title\n$body") }) return null
        return when (n.packageName) {
            KnownPaymentApps.SAMSUNG_WALLET ->
                payment(n, amount, ShopFinder.tidy(rest.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()), PaymentMethod.SAMSUNG_WALLET, title, body)
            KnownPaymentApps.GOOGLE_WALLET -> words.WITH_CARD.matchEntire(rest)?.groupValues?.get(1)?.let { card ->
                payment(n, amount, ShopFinder.tidy(title), if (words.DEBIT.containsMatchIn(card)) PaymentMethod.DEBIT_CARD else PaymentMethod.CREDIT_CARD, card, body)
            }
            else -> null
        }
    }

    /** An eWallet pays from itself, whatever else the alert mentions. A bank's alert says which of its ways to pay was used. */
    private fun methodFor(pkg: String, text: String, card: String?): PaymentMethod {
        val app = KnownPaymentApps.find(pkg)
        return when {
            app != null && app.bank == null && app.method != PaymentMethod.OTHER -> app.method
            words.DEBIT.containsMatchIn(card.orEmpty()) -> PaymentMethod.DEBIT_CARD
            card != null -> PaymentMethod.CREDIT_CARD
            words.QR.containsMatchIn(text) -> PaymentMethod.DUITNOW_QR
            else -> app?.method ?: PaymentMethod.OTHER
        }
    }

    private fun payment(n: RawNotification, amount: Amount, shop: String?, method: PaymentMethod, card: String?, text: String): ParseResult.Payment {
        val reference = words.REFERENCE.find(text)?.groupValues?.get(1)
        // A reference is unique on its own. Without one, the notification's own timestamp keeps
        // two genuine RM5 purchases apart while still matching a re-post of the same alert.
        val identity = reference ?: "${shop.orEmpty().lowercase()}|${n.postedAt / 1000}"
        val fingerprint = MessageDigest.getInstance("SHA-256").digest("${n.packageName}|${amount.sen}|$identity".toByteArray()).joinToString("") { "%02x".format(it) }
        return ParseResult.Payment(amount.sen, shop, reference, method, card?.replace(words.LONG_NUMBER, " "), fingerprint)
    }
}
