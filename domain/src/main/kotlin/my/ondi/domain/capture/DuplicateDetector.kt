package my.ondi.domain.capture

import kotlin.math.abs
import my.ondi.domain.AppTime
import my.ondi.domain.money.Sen

enum class MatchStrength { POSSIBLE, LIKELY }

/** Something already recorded. A receipt split across categories is one candidate: its total, without a category. */
data class DuplicateCandidate(
    val expenseId: Long, val amountSen: Sen, val occurredAt: Long, val merchant: String,
    val categoryId: Long? = null,
    /** A monthly bill or an installment that Ondi added on its payment date. */
    val automatic: Boolean = false,
)

data class DuplicateMatch(val expenseId: Long, val strength: MatchStrength)

/** Only flags. The user always decides, since buying the same teh ais twice is not a mistake. */
object DuplicateDetector {
    /**
     * Widest window that can match; use it to bound the database query. It is this wide for monthly payments, which people make
     * a few days before or after the date they set.
     */
    const val WINDOW_MS = 7 * 24 * 60 * 60 * 1000L
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val NEAR_MS = 15 * 60 * 1000L
    /** From this [similarity] on, two names are taken for the same shop. */
    const val ALIKE = 0.5

    /** @param categoryId what this payment was filed under, or would be going by the shop. Null when the shop doesn't say. */
    fun find(amountSen: Sen, occurredAt: Long, merchant: String?, candidates: List<DuplicateCandidate>, categoryId: Long? = null): DuplicateMatch? =
        candidates.asSequence()
            .filter { it.amountSen == amountSen }
            .mapNotNull { c ->
                val gap = abs(c.occurredAt - occurredAt)
                val sim = similarity(merchant.orEmpty(), c.merchant)
                val sameDay = AppTime.dateOf(c.occurredAt) == AppTime.dateOf(occurredAt)
                val unnamed = merchant.isNullOrBlank() || c.merchant.isBlank()
                val strength = when {
                    gap > (if (c.automatic) WINDOW_MS else DAY_MS) -> null
                    // Named by the user and dated by the calendar, so the shop and the time needn't fit.
                    c.automatic -> if (sim >= ALIKE || (categoryId != null && categoryId == c.categoryId)) MatchStrength.LIKELY else MatchStrength.POSSIBLE
                    gap <= NEAR_MS -> MatchStrength.LIKELY
                    sim >= ALIKE && sameDay -> MatchStrength.LIKELY
                    sim >= ALIKE || (sameDay && unnamed) -> MatchStrength.POSSIBLE
                    else -> null
                }
                strength?.let { Triple(DuplicateMatch(c.expenseId, it), sim, gap) }
            }
            .sortedWith(
                compareByDescending<Triple<DuplicateMatch, Double, Long>> { it.first.strength }
                    .thenByDescending { it.second }.thenBy { it.third },
            )
            .firstOrNull()?.first

    private val NOISE = setOf("sdn", "bhd", "the", "restoran", "kedai", "enterprise", "my", "malaysia", "and", "dan")

    /** Share of the shorter name's words found in the longer one: "MYDIN USJ" vs "Mydin Mohamed Holdings Bhd" = 0.5. */
    fun similarity(a: String, b: String): Double {
        val x = words(a)
        val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size)
    }

    private fun words(s: String): Set<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in NOISE }.toSet()
}
