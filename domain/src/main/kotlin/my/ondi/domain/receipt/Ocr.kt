package my.ondi.domain.receipt

import kotlin.math.abs
import kotlin.math.tan

/** One recognised text line with its box, in image pixels. Any OCR engine can produce this. */
data class OcrLine(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val angleDegrees: Float = 0f,
) {
    val height: Float get() = bottom - top
    val width: Float get() = right - left
}

/**
 * OCR engines return a receipt's names and prices as separate columns. This puts them back into printed rows.
 *
 * Receipts curl, so one tilt for the whole photo isn't enough: on a real one the names were level while the
 * prices beside them leaned 7 degrees, a full line out of place. The tilt of every piece of text is used to
 * model how the paper bends, and that is undone before prices are matched to names.
 */
object RowAssembler {
    private class Cell(val text: String, val x: Double, val y: Double, val h: Double, val inColumn: Boolean)
    private class Row(val cells: MutableList<Cell>) {
        val y: Double get() = cells.sumOf { it.y } / cells.size
        val text: String get() = cells.sortedBy { it.x }.joinToString("  ") { it.text }
    }

    private val PRICE_ONLY = Regex("""^[-(]?\s?(?:RM\s?)?-?\s?\d{1,3}(?:,?\d{3})*\s?[.,]\s?[\dOo]{2}\s?[-)]?(?:\s?[A-Z]{1,2})?$""", RegexOption.IGNORE_CASE)
    /** "1.00 @": a quantity printed in a column of its own. Taken for a name, it would claim a price that belongs to the dish beside it. */
    private val QTY_ONLY = Regex("""^\d{0,4}(?:\.\d{1,3})?\s?[@x*]$""", RegexOption.IGNORE_CASE)
    private val DISCOUNT_LABEL = Regex("disc|disk|less|rebate|voucher", RegexOption.IGNORE_CASE)

    /** @param extraTilt degrees added to the estimated tilt, for trying alternatives when the sums don't add up. */
    fun assemble(lines: List<OcrLine>, extraTilt: Double = 0.0): List<String> {
        val usable = lines.filter { it.text.isNotBlank() && it.height > 0 }
        if (usable.isEmpty()) return emptyList()
        val bend = Bend.fit(usable)
        val left = usable.minOf { it.left }.toDouble()
        val extra = tan(Math.toRadians(extraTilt))
        val cells = usable.map {
            val cx = (it.left + it.right) / 2.0
            val cy = (it.top + it.bottom) / 2.0
            Cell(it.text.trim(), cx, cy - bend.rise(left, cx, cy) - extra * (cx - left), it.height.toDouble(), it.text.trim().let { t -> PRICE_ONLY.matches(t) || QTY_ONLY.matches(t) })
        }
        val rows = mutableListOf<Row>()
        for (c in cells.filter { !it.inColumn }.sortedBy { it.y }) {
            val last = rows.lastOrNull()
            if (last != null && abs(last.y - c.y) < 0.5 * minOf(c.h, last.cells.minOf { it.h })) last.cells += c else rows += Row(mutableListOf(c))
        }
        val gaps = rows.zipWithNext { a, b -> b.y - a.y }.sorted()
        val pitch = gaps.getOrNull(gaps.size / 2)?.coerceAtLeast(1.0) ?: cells.maxOf { it.h }
        val labels = rows.toList()
        for (column in columns(cells.filter { it.inColumn })) match(column, labels, pitch, rows)
        return rows.sortedBy { it.y }.map { it.text }
    }

    private fun columns(prices: List<Cell>): List<List<Cell>> {
        // The grand total is often printed twice as big. Its own height would let it join two columns into one.
        val usual = prices.map { it.h }.sorted().let { it.getOrElse(it.size / 2) { 0.0 } }
        val out = mutableListOf<MutableList<Cell>>()
        for (p in prices.sortedBy { it.x }) {
            val col = out.lastOrNull()
            if (col != null && p.x - col.last().x < 1.5 * minOf(p.h, usual)) col += p else out += mutableListOf(p)
        }
        return out.map { c -> c.sortedBy { it.y } }
    }

    /** Pairs prices with rows top to bottom, never crossing and never two in one row, at the least total distance. */
    private fun match(prices: List<Cell>, labels: List<Row>, pitch: Double, rows: MutableList<Row>) {
        val n = prices.size
        val m = labels.size
        val best = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) best[i][0] = i * ALONE
        fun cost(i: Int, j: Int): Double {
            val d = abs(prices[i].y - labels[j].y) / pitch
            if (d > 1.0) return Double.POSITIVE_INFINITY
            // A minus sign belongs beside "Discount", which settles close calls.
            val negative = prices[i].text.startsWith("-") || prices[i].text.endsWith("-")
            return d + if (negative != DISCOUNT_LABEL.containsMatchIn(labels[j].text)) 0.3 else 0.0
        }
        for (i in 1..n) for (j in 1..m) {
            best[i][j] = minOf(best[i][j - 1], best[i - 1][j] + ALONE, best[i - 1][j - 1] + cost(i - 1, j - 1))
        }
        var i = n
        var j = m
        while (i > 0) {
            when {
                j > 0 && best[i][j] == best[i][j - 1] -> j--
                j > 0 && best[i][j] == best[i - 1][j - 1] + cost(i - 1, j - 1) -> { labels[j - 1].cells += prices[i - 1]; i--; j-- }
                else -> { rows += Row(mutableListOf(prices[i - 1])); i-- }
            }
        }
    }

    private const val ALONE = 1.2

    /** Slope of the printed lines as a smooth function of position: a + b*x + c*y + d*x*y. */
    private class Bend(private val k: DoubleArray, private val sx: Double, private val sy: Double) {
        /** How far a printed line climbs or drops between two x positions. */
        fun rise(from: Double, to: Double, y: Double): Double {
            val u0 = from / sx
            val u1 = to / sx
            val v = y / sy
            return sx * ((k[0] + k[2] * v) * (u1 - u0) + (k[1] + k[3] * v) * (u1 * u1 - u0 * u0) / 2)
        }

        companion object {
            fun fit(lines: List<OcrLine>): Bend {
                val sx = lines.maxOf { it.right }.toDouble().coerceAtLeast(1.0)
                val sy = lines.maxOf { it.bottom }.toDouble().coerceAtLeast(1.0)
                val pts = lines.filter { abs(it.angleDegrees) < 40 }.map {
                    val u = (it.left + it.right) / 2.0 / sx
                    val v = (it.top + it.bottom) / 2.0 / sy
                    doubleArrayOf(1.0, u, v, u * v, tan(Math.toRadians(it.angleDegrees.toDouble())), (it.width / it.height).toDouble().coerceIn(0.5, 6.0))
                }
                val slopes = pts.map { it[4] }.sorted()
                var k = doubleArrayOf(slopes.getOrElse(slopes.size / 2) { 0.0 }, 0.0, 0.0, 0.0)
                if (pts.size < 8) return Bend(k, sx, sy)
                // Reweighted least squares, so a few wild angles can't drag the fit.
                repeat(6) { round ->
                    val a = Array(4) { DoubleArray(5) }
                    for (p in pts) {
                        val err = abs(p[4] - (k[0] + k[1] * p[1] + k[2] * p[2] + k[3] * p[3]))
                        val w = p[5] * if (round == 0) 1.0 else 1.0 / maxOf(1.0, err / 0.015)
                        for (r in 0..3) {
                            for (c in 0..3) a[r][c] += w * p[r] * p[c]
                            a[r][4] += w * p[r] * p[4]
                        }
                    }
                    for (r in 1..3) a[r][r] += 0.02 // keeps it flat where there is little evidence
                    k = solve(a) ?: return Bend(k, sx, sy)
                }
                return Bend(k, sx, sy)
            }

            private fun solve(a: Array<DoubleArray>): DoubleArray? {
                for (c in 0..3) {
                    val p = (c..3).maxByOrNull { abs(a[it][c]) }!!
                    if (abs(a[p][c]) < 1e-9) return null
                    val t = a[c]; a[c] = a[p]; a[p] = t
                    for (r in 0..3) if (r != c) {
                        val f = a[r][c] / a[c][c]
                        for (j in c..4) a[r][j] -= f * a[c][j]
                    }
                }
                return DoubleArray(4) { a[it][4] / a[it][it] }
            }
        }
    }
}

/**
 * OCR lines in, receipt out. When the result doesn't add up to the printed total, small changes in tilt are
 * tried and the first that does add up wins. The receipt's own arithmetic is the check.
 */
class ReceiptReader(private val parser: ReceiptTextParser) {
    fun read(lines: List<OcrLine>): ParsedReceipt {
        var best: ParsedReceipt? = null
        for (tilt in TILTS) {
            val r = parser.parse(RowAssembler.assemble(lines, tilt))
            if (r.doubts == 0) return r
            // A different tilt has to be clearly better, or rows get reshuffled for nothing.
            if (best == null || r.doubts < best.doubts - 4) best = r
        }
        return best!!
    }

    /**
     * Reads [lines], and if the items don't add up to the printed total, reads what [again] makes of the same photo.
     * The second reading is used only if it is better. If neither adds up, [ParsedReceipt.mismatchSen] still says so.
     */
    inline fun read(lines: List<OcrLine>, again: () -> List<OcrLine>?): ParsedReceipt {
        val first = read(lines)
        if (first.addsUp) return first
        val second = again()?.let { read(it) } ?: return first
        return if (second.addsUp || second.doubts < first.doubts) second else first
    }

    private companion object { val TILTS = listOf(0.0, 0.7, -0.7, 1.4, -1.4, 2.2, -2.2, 3.0, -3.0) }
}
