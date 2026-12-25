package my.ondi.domain

import java.io.File
import kotlin.math.abs
import my.ondi.domain.receipt.MalaysianReceiptParser
import my.ondi.domain.receipt.OcrLine
import my.ondi.domain.receipt.ReceiptReader
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Scores the parser on 626 real Malaysian receipts (the public SROIE set). Skipped unless the data is there:
 * put the "box" and "key" folders from github.com/zzzDavid/ICDAR-2019-SROIE/tree/master/data into domain/sroie/.
 *
 * Run it after ANY parser change. A fix that helps one receipt and lowers these numbers is not a fix.
 */
class ReceiptBenchmarkTest {
    @Test fun `real receipts`() {
        val dir = listOf(File("sroie"), File("domain/sroie")).firstOrNull { File(it, "box").isDirectory }
        assumeTrue("SROIE data not present", dir != null)
        var n = 0
        var totals = 0
        var itemsRight = 0
        var confidentlyWrong = 0
        val reader = ReceiptReader(MalaysianReceiptParser())
        for (f in File(dir, "box").listFiles()!!.filter { it.extension == "csv" }) {
            val key = File(dir, "key/${f.nameWithoutExtension}.json").takeIf { it.exists() }?.readText() ?: continue
            val want = Regex("\"total\"\\s*:\\s*\"[^\"\\d]*([\\d,]+)\\.(\\d{2})").find(key)?.let { it.groupValues[1].replace(",", "").toLong() * 100 + it.groupValues[2].toLong() } ?: continue
            val r = reader.read(load(f))
            val near = r.totalSen?.let { abs(it - want) <= 4 } == true // before or after 5 sen rounding
            n++
            if (r.totalSen == want) totals++
            if (r.items.isNotEmpty() && r.totalSen != null && r.mismatchSen == null) if (near) itemsRight++ else confidentlyWrong++
        }
        println("Receipts $n | right total ${100.0 * totals / n}% | items add up to it ${100.0 * itemsRight / n}% | confidently wrong $confidentlyWrong")
        assertTrue("totals dropped: $totals of $n", totals >= n * 0.97)
        assertTrue("items dropped: $itemsRight of $n", itemsRight >= n * 0.94)
        assertTrue("too many confident mistakes: $confidentlyWrong", confidentlyWrong <= 6)
    }

    private fun load(f: File): List<OcrLine> = f.readLines(Charsets.ISO_8859_1).mapNotNull { row ->
        val p = row.split(",", limit = 9)
        val n = p.take(8).mapNotNull { it.trim().toFloatOrNull() }
        if (p.size < 9 || n.size < 8) null
        else OcrLine(p[8], minOf(n[0], n[6]), minOf(n[1], n[3]), maxOf(n[2], n[4]), maxOf(n[5], n[7]))
    }
}
