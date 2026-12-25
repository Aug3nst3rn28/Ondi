package my.ondi.domain.money

import kotlin.math.abs

/** All money in the app is an integer number of sen. Never use Double for amounts. */
typealias Sen = Long

object Money {
    /** 123450 -> "RM 1,234.50"; negative -> "-RM 1.00". Locale-independent on purpose. The space never breaks, so a line can't end in "RM". */
    fun format(sen: Sen, withSymbol: Boolean = true): String {
        val a = abs(sen)
        val whole = (a / 100).toString().reversed().chunked(3).joinToString(",").reversed()
        val body = "$whole.${(a % 100).toString().padStart(2, '0')}"
        return (if (sen < 0) "-" else "") + (if (withSymbol) "RM\u00A0" else "") + body
    }

    /** Plain decimal for CSV/JSON: 123450 -> "1234.50". */
    fun toPlain(sen: Sen): String =
        (if (sen < 0) "-" else "") + "${abs(sen) / 100}.${(abs(sen) % 100).toString().padStart(2, '0')}"

    private val INPUT = Regex("""^(\d{1,9})(?:\.(\d{0,2}))?$""")

    /** Parses what a person types ("RM 1,234.5", "12", ".50"). Null when it isn't a valid positive amount. */
    fun parse(input: String): Sen? {
        var s = input.trim().uppercase().removePrefix("RM").removePrefix("MYR").replace(",", "").trim()
        if (s.startsWith(".")) s = "0$s"
        val m = INPUT.matchEntire(s) ?: return null
        return m.groupValues[1].toLong() * 100 + m.groupValues[2].padEnd(2, '0').toLong()
    }
}

/**
 * Bank Negara's rounding mechanism: cash totals go to the nearest 5 sen
 * (1,2,6,7 round down; 3,4,8,9 round up). Card and e-wallet payments are not rounded.
 */
object CashRounding {
    fun roundedTotal(sen: Sen): Sen = Math.floorDiv(sen + 2, 5L) * 5
    fun adjustment(sen: Sen): Sen = roundedTotal(sen) - sen
}

object Allocation {
    /**
     * Splits [total] across [weights] using the largest-remainder method, so the parts
     * always add up to exactly [total] and nobody is more than 1 sen from their fair share.
     */
    fun proportional(total: Sen, weights: List<Long>): List<Sen> {
        if (weights.isEmpty()) return emptyList()
        require(weights.all { it >= 0 }) { "weights must be non-negative" }
        val sum = weights.sum()
        if (total == 0L) return weights.map { 0L }
        val w = if (sum == 0L) weights.map { 1L } else weights
        val wSum = w.sum()
        val sign = if (total < 0) -1 else 1
        val t = abs(total)
        val floors = w.map { Math.multiplyExact(t, it) / wSum }
        var left = t - floors.sum()
        val order = w.indices.sortedWith(
            compareByDescending<Int> { Math.multiplyExact(t, w[it]) % wSum }.thenBy { it },
        )
        val out = floors.toMutableList()
        for (i in order) {
            if (left == 0L) break
            out[i]++
            left--
        }
        return out.map { it * sign }
    }

    /** value * num / den, rounded half up, for non-negative num/den. */
    fun scale(value: Sen, num: Long, den: Long): Sen {
        require(den > 0 && num >= 0)
        val p = Math.multiplyExact(abs(value), num)
        val r = (p * 2 + den) / (den * 2)
        return if (value < 0) -r else r
    }
}
