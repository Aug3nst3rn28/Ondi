package my.ondi.domain.receipt

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Numbers going into or coming out of a model. [data] is laid out in the order of [shape], last one fastest. */
class Tensor(val data: FloatArray, vararg val shape: Int)

fun interface Model {
    fun run(input: Tensor): Tensor
}

/** A photo as one ARGB number per pixel, row by row. */
class Pixels(val width: Int, val height: Int, val argb: IntArray)

/**
 * Finds and reads printed text with two PaddleOCR models: [finder] marks where there is text, [reader] turns each
 * strip of it into characters. Everything around the models is plain Kotlin, so the tests run what the phone runs.
 */
class TextReader(private val finder: Model, private val reader: Model, characters: List<String>) {
    /** The reader's answers count from 1: 0 means "no character here", and the last one is a space. */
    private val alphabet = characters + " "

    /** [stillWanted] is asked before every strip, so that leaving the screen stops the work. */
    fun read(photo: Pixels, stillWanted: () -> Unit = {}): List<OcrLine> = find(photo).mapNotNull { box ->
        stillWanted()
        characters(reader.run(strip(photo, box)))?.let { text ->
            val halfWidth = (abs(box.width * cos(box.angle)) + abs(box.height * sin(box.angle))) / 2
            val halfHeight = (abs(box.width * sin(box.angle)) + abs(box.height * cos(box.angle))) / 2
            OcrLine(
                text, (box.x - halfWidth).toFloat(), (box.y - halfHeight).toFloat(), (box.x + halfWidth).toFloat(), (box.y + halfHeight).toFloat(),
                Math.toDegrees(box.angle).toFloat(),
            )
        }
    }

    /** A slanted rectangle around its centre. The angle is in radians, clockwise on screen, and never past 45 degrees. */
    private class Box(val x: Double, val y: Double, val width: Double, val height: Double, val angle: Double)

    // ---- Where is the text? ----

    private fun find(photo: Pixels): List<Box> {
        val longest = maxOf(photo.width, photo.height)
        val shortest = minOf(photo.width, photo.height)
        val scale = minOf(LONGEST / longest, maxOf(1.0, SHORTEST / shortest))
        val w = maxOf(1, (photo.width * scale / STEP).roundToInt()) * STEP
        val h = maxOf(1, (photo.height * scale / STEP).roundToInt()) * STEP
        val input = FloatArray(3 * w * h)
        val sx = photo.width.toDouble() / w
        val sy = photo.height.toDouble() / h
        for (y in 0 until h) for (x in 0 until w) photo.sample((x + 0.5) * sx - 0.5, (y + 0.5) * sy - 0.5, input, y * w + x, w * h)
        val chance = finder.run(Tensor(input, 1, 3, h, w)).data
        return regions(chance, w, h).mapNotNull { outline ->
            val b = smallestBox(outline)
            if (minOf(b.width, b.height) < 3 || average(chance, w, h, b) < SURE_OF_BOX) return@mapNotNull null
            // The model marks only the core of the text, so the box has to grow to take in whole letters.
            val grow = 2 * GROWTH * b.width * b.height / (2 * (b.width + b.height))
            onPhoto(Box(b.x, b.y, b.width + grow, b.height + grow, b.angle), sx, sy)
        }
    }

    /** Rounding to whole steps can stretch the photo a little differently each way. */
    private fun onPhoto(b: Box, sx: Double, sy: Double) = Box(
        (b.x + 0.5) * sx - 0.5, (b.y + 0.5) * sy - 0.5, b.width * hypot(cos(b.angle) * sx, sin(b.angle) * sy),
        b.height * hypot(sin(b.angle) * sx, cos(b.angle) * sy), atan2(sin(b.angle) * sy, cos(b.angle) * sx),
    )

    /** Groups of touching text pixels, each as the points at both ends of its rows. */
    private fun regions(chance: FloatArray, w: Int, h: Int): List<List<IntArray>> {
        // Each pixel also takes in its neighbours above and to the left, which closes hairline gaps between letters.
        fun hot(x: Int, y: Int) = x >= 0 && y >= 0 && chance[y * w + x] > TEXT
        val open = BooleanArray(w * h) { i -> val x = i % w; val y = i / w; hot(x, y) || hot(x - 1, y) || hot(x, y - 1) || hot(x - 1, y - 1) }
        val stack = IntArray(w * h)
        val out = mutableListOf<List<IntArray>>()
        for (start in open.indices) {
            if (!open[start]) continue
            val rows = HashMap<Int, IntArray>()
            var top = 0
            stack[top++] = start
            open[start] = false
            while (top > 0) {
                val i = stack[--top]
                val x = i % w
                val y = i / w
                val ends = rows.getOrPut(y) { intArrayOf(x, x) }
                if (x < ends[0]) ends[0] = x
                if (x > ends[1]) ends[1] = x
                for (ny in maxOf(0, y - 1)..minOf(h - 1, y + 1)) for (nx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                    val n = ny * w + nx
                    if (open[n]) { open[n] = false; stack[top++] = n }
                }
            }
            out += rows.flatMap { (y, ends) -> listOf(intArrayOf(ends[0], y), intArrayOf(ends[1], y)) }
        }
        return out
    }

    /** The smallest rectangle around the points, at any slant. One of its sides always lies along the outline. */
    private fun smallestBox(points: List<IntArray>): Box {
        val hull = hull(points)
        var best: Box? = null
        for (i in hull.indices) {
            val a = hull[i]
            val b = hull[(i + 1) % hull.size]
            // Turned a quarter at a time until it is nearest to level: receipts are read left to right.
            var angle = atan2((b[1] - a[1]).toDouble(), (b[0] - a[0]).toDouble())
            while (angle > PI / 4) angle -= PI / 2
            while (angle <= -PI / 4) angle += PI / 2
            val c = cos(angle)
            val s = sin(angle)
            val along = hull.map { it[0] * c + it[1] * s }
            val across = hull.map { it[1] * c - it[0] * s }
            val width = along.max() - along.min()
            val height = across.max() - across.min()
            if (best == null || width * height < best.width * best.height) {
                val u = (along.max() + along.min()) / 2
                val v = (across.max() + across.min()) / 2
                best = Box(u * c - v * s, u * s + v * c, width, height, angle)
            }
        }
        return best!!
    }

    private fun hull(points: List<IntArray>): List<IntArray> {
        val sorted = points.sortedWith(compareBy({ it[0] }, { it[1] }))
        fun half(ps: List<IntArray>): List<IntArray> {
            val out = mutableListOf<IntArray>()
            for (p in ps) {
                while (out.size > 1) {
                    val a = out[out.size - 2]
                    val b = out.last()
                    if ((b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) > 0) break
                    out.removeAt(out.lastIndex)
                }
                out += p
            }
            return out
        }
        return (half(sorted).dropLast(1) + half(sorted.reversed()).dropLast(1)).ifEmpty { sorted.take(1) }
    }

    private fun average(chance: FloatArray, w: Int, h: Int, b: Box): Double {
        val c = cos(b.angle)
        val s = sin(b.angle)
        var sum = 0.0
        var n = 0
        for (v in 0..b.height.toInt()) for (u in 0..b.width.toInt()) {
            val du = u - b.width / 2
            val dv = v - b.height / 2
            val x = (b.x + du * c - dv * s).roundToInt()
            val y = (b.y + du * s + dv * c).roundToInt()
            if (x in 0 until w && y in 0 until h) { sum += chance[y * w + x]; n++ }
        }
        return if (n == 0) 0.0 else sum / n
    }

    // ---- What does it say? ----

    /** One piece of text, turned level and scaled to the height the reader expects. */
    private fun strip(photo: Pixels, b: Box): Tensor {
        val step = b.height / STRIP
        val text = (b.width / step).roundToInt().coerceIn(1, 3200)
        // Short text is padded: the reader learnt from strips at least this wide.
        val w = maxOf(320, text)
        val out = FloatArray(3 * STRIP * w)
        val c = cos(b.angle)
        val s = sin(b.angle)
        val stepX = b.width / text
        for (y in 0 until STRIP) for (x in 0 until text) {
            val du = (x + 0.5) * stepX - b.width / 2
            val dv = (y + 0.5) * step - b.height / 2
            photo.sample(b.x + du * c - dv * s, b.y + du * s + dv * c, out, y * w + x, STRIP * w)
        }
        return Tensor(out, 1, 3, STRIP, w)
    }

    /** The likeliest character at every step, without repeats and blanks. Null when it is mostly guessing. */
    private fun characters(answer: Tensor): String? {
        val (_, steps, choices) = answer.shape
        val text = StringBuilder()
        var sure = 0.0
        var n = 0
        var last = 0
        for (t in 0 until steps) {
            var best = 0
            for (k in 1 until choices) if (answer.data[t * choices + k] > answer.data[t * choices + best]) best = k
            if (best != 0 && best != last) {
                text.append(alphabet.getOrElse(best - 1) { "" })
                sure += answer.data[t * choices + best]
                n++
            }
            last = best
        }
        return text.toString().trim().takeIf { it.isNotEmpty() && sure / n >= SURE_OF_TEXT }
    }

    /** Blends the four pixels around a point, as blue, green, red between -1 and 1: what both models were trained on. */
    private fun Pixels.sample(x: Double, y: Double, out: FloatArray, at: Int, plane: Int) {
        val cx = x.coerceIn(0.0, width - 1.0)
        val cy = y.coerceIn(0.0, height - 1.0)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val fx = (cx - x0).toFloat()
        val fy = (cy - y0).toFloat()
        val a = argb[y0 * width + x0]
        val b = argb[y0 * width + x1]
        val c = argb[y1 * width + x0]
        val d = argb[y1 * width + x1]
        for (k in 0..2) {
            val shift = 8 * k
            val upper = (a shr shift and 255) * (1 - fx) + (b shr shift and 255) * fx
            val lower = (c shr shift and 255) * (1 - fx) + (d shr shift and 255) * fx
            out[k * plane + at] = (upper * (1 - fy) + lower * fy) / 127.5f - 1f
        }
    }

    private companion object {
        const val LONGEST = 2000.0
        const val SHORTEST = 736.0
        /** The finder halves the photo five times, so its sides have to be multiples of this. */
        const val STEP = 32
        const val STRIP = 48
        const val TEXT = 0.3f
        const val SURE_OF_BOX = 0.5
        const val SURE_OF_TEXT = 0.5
        const val GROWTH = 1.6
    }
}
