package my.ondi.domain.capture

import kotlin.math.abs
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.repository.PendingCapture

/**
 * One purchase often alerts twice: from the wallet it was tapped with, then from the bank behind the card. MAE also sends two
 * itself when online banking is paid by card. Together they are one payment to review.
 */
object SamePurchase {
    const val WINDOW_MS = 5 * 60_000L
    private const val REPEAT_MS = 10_000L
    private val VAGUE = setOf(PaymentMethod.OTHER, PaymentMethod.BANK_TRANSFER)
    private val BY_CARD = setOf(PaymentMethod.CREDIT_CARD, PaymentMethod.DEBIT_CARD)

    /** The app put the same alert up again, with a new time on it. */
    fun isRepeat(a: PendingCapture, b: PendingCapture): Boolean =
        a.packageName == b.packageName && a.amountSen == b.amountSen && a.merchant == b.merchant && a.reference == b.reference && abs(a.postedAt - b.postedAt) <= REPEAT_MS

    private fun isNear(a: PendingCapture, b: PendingCapture) = a.amountSen == b.amountSen && abs(a.postedAt - b.postedAt) <= WINDOW_MS

    private fun canPair(a: PendingCapture, b: PendingCapture): Boolean = when {
        !isNear(a, b) -> false
        a.packageName == b.packageName -> (a.merchant == null) != (b.merchant == null)
        // RM5 from the eWallet and RM5 from the bank are two payments, however close together.
        else -> !(holdsMoney(a) && holdsMoney(b))
    }

    private fun holdsMoney(c: PendingCapture) = KnownPaymentApps.find(c.packageName)?.holdsMoney == true

    /** Which of the [earlier] alerts [new] is about too. The app's own earlier alerts took one each, so buying the same thing twice stays two payments. */
    fun partnerOf(new: PendingCapture, earlier: List<PendingCapture>): PendingCapture? {
        val (partners, others) = earlier.filter { isNear(it, new) }.sortedBy { it.postedAt }.partition { canPair(it, new) }
        return partners.getOrNull(others.count { it.packageName == new.packageName })
    }

    /** Oldest first. Alerts in [apart] stay on their own, because the user said so. */
    fun group(alerts: List<PendingCapture>, apart: Set<Long> = emptySet()): List<List<PendingCapture>> {
        val groups = mutableListOf<MutableList<PendingCapture>>()
        for (c in alerts.sortedBy { it.postedAt }) {
            val home = groups.firstOrNull { g -> c.id !in apart && g.all { it.id !in apart && canPair(it, c) } }
            if (home != null) home += c else groups += mutableListOf(c)
        }
        return groups
    }

    /** The best of what the alerts say, under the id of the first. */
    fun merge(alerts: List<PendingCapture>): PendingCapture {
        val oneApp = alerts.distinctBy { it.packageName }.size == 1
        val how = alerts.firstOrNull { it.cardId != null } ?: alerts.firstOrNull { oneApp && it.paymentMethod in BY_CARD }
            ?: alerts.firstOrNull { it.paymentMethod !in VAGUE } ?: alerts.first()
        return alerts.first().copy(
            appLabel = alerts.map { it.appLabel }.distinct().joinToString(" + "), merchant = alerts.firstNotNullOfOrNull { it.merchant },
            reference = alerts.firstNotNullOfOrNull { it.reference }, paymentMethod = how.paymentMethod, cardId = how.cardId,
        )
    }
}
