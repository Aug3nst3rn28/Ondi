package my.ondi.domain.receipt

import java.text.Normalizer
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.money.Allocation
import my.ondi.domain.money.CashRounding
import my.ondi.domain.money.Sen

enum class TaxKind { SST, GOV_TAX }

data class TaxLine(
    val kind: TaxKind,
    /** Basis points: 600 = 6%. Null when it is neither printed nor inferable. */
    val rateBps: Int?,
    val amountSen: Sen,
)

data class ParsedItem(
    val name: String,
    /** Thousandths, so weighed goods work: 1000 = 1 pc, 345 = 0.345 kg. */
    val quantityMilli: Long,
    val unitPriceSen: Sen,
    /** Before discount. */
    val lineTotalSen: Sen,
    /** Discount printed under this item, as a positive number. */
    val discountSen: Sen = 0,
) {
    /** What was actually paid for it. */
    val netSen: Sen get() = lineTotalSen - discountSen
}

data class ParsedReceipt(
    val merchant: String? = null,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val items: List<ParsedItem> = emptyList(),
    val subtotalSen: Sen? = null,
    /** Discount on the whole bill, as a positive number. Item discounts are on the items. */
    val discountSen: Sen = 0,
    val serviceChargeSen: Sen = 0,
    val taxes: List<TaxLine> = emptyList(),
    val roundingSen: Sen = 0,
    val totalSen: Sen? = null,
    /** Prices already contain the tax, so it must not be added again. */
    val taxInclusive: Boolean = false,
    /** How it was paid, when the receipt says so. */
    val payment: PaymentMethod? = null,
    /** "Item Count 11", when the receipt prints it. */
    val printedItemCount: Int? = null,
) {
    val paidByCash: Boolean get() = payment == PaymentMethod.CASH
    val taxSen: Sen get() = taxes.sumOf { it.amountSen }
    /** After item discounts. */
    val itemsSen: Sen get() = items.sumOf { it.netSen }

    /** What the detected lines add up to, for comparing with the printed total. */
    val computedTotalSen: Sen
        get() = itemsSen - discountSen + serviceChargeSen + (if (taxInclusive) 0 else taxSen) + roundingSen

    /** Non-null when the lines don't add up, meaning OCR probably missed or misread something. */
    val mismatchSen: Sen? get() = totalSen?.let { it - computedTotalSen }?.takeIf { it != 0L }

    /** There are items and a printed total, and they agree. */
    val addsUp: Boolean get() = items.isNotEmpty() && totalSen != null && mismatchSen == null

    /** 0 when everything checks out. Higher means less trustworthy; used to choose between readings of one photo. */
    val doubts: Int
        get() {
            val units = items.sumOf { if (it.quantityMilli % 1000 == 0L) it.quantityMilli / 1000 else 1L }
            return (if (items.isEmpty()) 20 else 0) + (if (totalSen == null) 10 else 0) + (if (mismatchSen != null) 10 else 0) +
                items.count { it.name == UNNAMED } +
                (if (printedItemCount != null && printedItemCount.toLong() != units && printedItemCount != items.size) 3 else 0)
        }

    companion object { const val UNNAMED = "Item" }
}

/** Turns printed rows into a structured receipt. */
fun interface ReceiptTextParser {
    fun parse(rows: List<String>): ParsedReceipt
}

/**
 * Reads Malaysian receipts by weighing evidence rather than matching known layouts.
 *
 * 1. Every row is labelled: item, discount, tax, rounding, some kind of total, payment, change...
 * 2. The amount really paid is the total best supported by the rest: what the label says, cash less change,
 *    the card slip, and whether another total plus the rounding gives it.
 * 3. The items are then fitted to that amount. Unclear points (is the tax already in the prices? is the
 *    rounding up or down? is that row an item at all?) are settled by whichever answer adds up exactly.
 *
 * If nothing adds up the receipt says so through [ParsedReceipt.mismatchSen] and the user is asked.
 * Tune this against many receipts, never one: a fix for one shop's layout easily breaks another's.
 */
class MalaysianReceiptParser : ReceiptTextParser {

    private enum class Kind { COUNT, ROUNDING, ROUNDED_TOTAL, CHANGE, SERVICE, SUBTOTAL, TAX, TOTAL_INC, DISCOUNT, PAYABLE, TOTAL, PAID, OTHER }

    private class Num(val sen: Sen, val start: Int, val end: Int)

    private class Row(val text: String) {
        val nums: List<Num> = MONEY.findAll(text).map { m ->
            val v = m.groupValues[2].replace(",", "").toLong() * 100 + m.groupValues[3].toLong()
            val minus = m.groupValues[1].isNotEmpty() || m.groupValues[4].isNotEmpty()
            Num(if (minus) -v else v, m.range.first, m.range.last + 1)
        }.toList()
        val label: String = nums.asReversed().fold(text) { t, n -> t.replaceRange(n.start, n.end, " ") }.replace(Regex("\\s+"), " ").trim()
        val amount: Sen? get() = nums.lastOrNull()?.sen
        /** The amount closes the row, give or take a tax code. */
        val endsWithAmount: Boolean = nums.isNotEmpty() && AFTER_AMOUNT.matches(text.substring(nums.last().end))
        val letters: Int = label.count { it.isLetter() }
    }

    private class Fact(val kind: Kind, val sen: Sen, val label: String, val index: Int, val inTable: Boolean)

    /** An item being put together, with what the solver may need to reconsider. */
    private class Draft(var name: String?, val qtyMilli: Long, val unit: Sen, val total: Sen, var discount: Sen, val weak: Boolean, val label: String)

    override fun parse(rows: List<String>): ParsedReceipt {
        val table = joinSplitLabels(rows.map(::clean).filter { it.isNotEmpty() }.map(::Row))
        // Cash handed over can dwarf the bill, so it says nothing about how big a tax could be.
        val biggest = table.filter { !PAID.containsMatchIn(it.label) && !CHANGE.containsMatchIn(it.label) }.flatMap { r -> r.nums.map { abs(it.sen) } }.maxOrNull() ?: 0
        val kinds = table.map { classify(it, biggest) }

        val tableStart = table.indexOfFirst { TAX_TABLE.containsMatchIn(it.text) }.let { if (it < 0) table.size else it }
        val heading = table.indices.firstOrNull { it < tableStart && isHeading(table[it]) }
        // Items stop at the first row that sums something up, once there has been an item.
        val firstItem = table.indices.firstOrNull { it > (heading ?: -1) && isPriced(table[it], kinds[it]) }
        val end = if (firstItem == null) heading?.plus(1) ?: 0 else {
            (firstItem until table.size).firstOrNull { kinds[it] in CLOSING && (table[it].amount != null || kinds[it] == Kind.COUNT || kinds[it] == Kind.SUBTOTAL) } ?: table.size
        }

        val facts = table.indices.filter { kinds[it] != Kind.OTHER }.mapNotNull { i ->
            table[i].amount?.let { Fact(kinds[i], it, table[i].label, i, i > maxOf(tableStart, end)) }
        }
        var (items, billDiscount) = readItems(table, kinds, heading, end, end)
        val billAfter = facts.filter { it.kind == Kind.DISCOUNT && it.index >= end && !it.inTable }.map { abs(it.sen) }.distinct().sum()
        billDiscount += billAfter

        val rounding = facts.lastOrNull { it.kind == Kind.ROUNDING }?.sen ?: 0
        val service = facts.firstOrNull { it.kind == Kind.SERVICE && !it.inTable && it.sen > 0 }?.sen ?: 0
        var taxFacts = facts.filter { it.kind == Kind.TAX && !it.inTable && it.sen > 0 }.distinctBy { it.sen }.let { t ->
            // "SST 1.20, Gov tax 0.80, Total tax 2.00" is one tax, not two.
            if (t.size > 2 && t.last().sen == t.dropLast(1).sumOf { it.sen }) t.dropLast(1) else t
        }
        val tax = taxFacts.sumOf { it.sen }
        val loose = table.indices.filter { it >= end && it < tableStart && kinds[it] == Kind.OTHER }.mapNotNull { table[it].amount }
        val payable = choosePayable(facts, loose, rounding, tax, service, items.sumOf { it.total - it.discount } - billDiscount)
        val text = table.map { it.text }
        val inclusiveHint = table.any { INCLUSIVE.containsMatchIn(it.text) }

        val fit = payable?.let { due ->
            solve(items, billDiscount, service, tax, rounding, inclusiveHint, due)
                // Some receipts total each section separately, with more items after the first total.
                ?: run {
                    val last = facts.lastOrNull { it.sen == due && it.kind in TOTALS }?.index
                    if (last == null || last <= end) null else {
                        val (more, bill) = readItems(table, kinds, heading, end, last)
                        if (more.size == items.size) null else solve(more, bill, service, tax, rounding, inclusiveHint, due)
                    }
                }
                // Tax listed only in the summary table at the bottom.
                ?: if (tax > 0) null else facts.filter { it.kind == Kind.TAX && it.inTable && it.sen > 0 }.distinctBy { it.sen }
                    .firstNotNullOfOrNull { t -> solve(items, billDiscount, service, t.sen, rounding, false, due)?.also { taxFacts = listOf(t) } }
        }
        if (fit != null) {
            items = fit.items
            billDiscount = fit.billDiscount
        }
        val subtotal = facts.firstOrNull { it.kind == Kind.SUBTOTAL && !it.inTable }?.sen
        val base = (subtotal ?: items.sumOf { it.total - it.discount }) - (if (subtotal == null) billDiscount else 0)
        val taxes = taxFacts.map { TaxLine(if (GOV.containsMatchIn(it.label)) TaxKind.GOV_TAX else TaxKind.SST, printedRate(it.label) ?: inferRate(it.sen, base, service), it.sen) }

        return ParsedReceipt(
            merchant = findMerchant(table, end),
            date = text.firstNotNullOfOrNull(::findDate),
            time = text.firstNotNullOfOrNull(::findTime),
            items = items.map { ParsedItem(it.name ?: ParsedReceipt.UNNAMED, it.qtyMilli, it.unit, it.total, it.discount) },
            subtotalSen = subtotal,
            discountSen = billDiscount,
            serviceChargeSen = fit?.service ?: service,
            taxes = taxes,
            roundingSen = fit?.rounding ?: rounding.takeIf { abs(it) <= 4 } ?: 0,
            totalSen = payable,
            taxInclusive = fit?.inclusive ?: (taxes.isNotEmpty() && inclusiveHint),
            payment = findPayment(table, kinds, end),
            printedItemCount = text.firstNotNullOfOrNull { ITEM_COUNT.find(it) }?.groupValues?.get(1)?.toIntOrNull(),
        )
    }

    // ---- 1. What is each row? ----

    private fun isHeading(r: Row) = r.nums.isEmpty() && (COLUMN_HEADING.containsMatchIn(r.text) && !TAX_TABLE.containsMatchIn(r.text))

    private fun isPriced(r: Row, kind: Kind): Boolean =
        kind == Kind.OTHER && r.endsWithAmount && r.amount != 0L && !META_START.containsMatchIn(r.label) && !UNIT_PRICE_ONLY.matches(r.text) &&
            !QTY_ROW.matches(r.text) && (findDate(r.text) == null || r.letters > 6)

    private fun classify(r: Row, biggest: Sen): Kind {
        // "ITEM 2  TOTAL WITH GST 77.20" and "QTY 4  ROUNDING 0.00" say two things; the second has the amount.
        val l = r.label.replace(COUNT_PREFIX, "")
        val sen = r.amount?.let(::abs)
        val taxWord = TAX.containsMatchIn(l) && !TAX_NOT_AMOUNT.containsMatchIn(l)
        return when {
            CHANGE.containsMatchIn(l) -> Kind.CHANGE
            COUNT.containsMatchIn(l) -> Kind.COUNT
            ROUNDING.containsMatchIn(l) -> when {
                sen == null || sen <= 5 -> Kind.ROUNDING
                else -> Kind.ROUNDED_TOTAL
            }
            SERVICE_CHARGE.containsMatchIn(l) -> Kind.SERVICE
            SUBTOTAL.containsMatchIn(l) -> Kind.SUBTOTAL
            DISCOUNT.containsMatchIn(l) && !TOTAL_AFTER_DISCOUNT.containsMatchIn(l) -> Kind.DISCOUNT
            taxWord && !TOTAL_WITH_TAX.containsMatchIn(l) -> when {
                // No Malaysian tax is above 10%, so anything big on a "tax" row is a total that mentions tax.
                sen == null || sen * 100 <= biggest * 13 -> Kind.TAX
                TOTAL.containsMatchIn(l) || INCLUSIVE.containsMatchIn(l) -> Kind.TOTAL_INC
                else -> Kind.OTHER
            }
            taxWord && sen != null && sen * 100 <= biggest * 13 && INCLUSIVE.containsMatchIn(l) && !SALES_TOTAL.containsMatchIn(l) -> Kind.TAX
            PAYABLE.containsMatchIn(l) -> Kind.PAYABLE
            taxWord && TOTAL_WITH_TAX.containsMatchIn(l) && INCLUSIVE.containsMatchIn(l) -> Kind.TOTAL_INC
            TOTAL.containsMatchIn(l) -> if (INCLUSIVE.containsMatchIn(l)) Kind.TOTAL_INC else Kind.TOTAL
            PAID.containsMatchIn(l) -> Kind.PAID
            else -> Kind.OTHER
        }
    }

    /** "TOTAL" on one row and "12.50" on the next belong together. */
    private fun joinSplitLabels(rows: List<Row>): List<Row> {
        val out = mutableListOf<Row>()
        var i = 0
        while (i < rows.size) {
            val a = rows[i]
            val b = rows.getOrNull(i + 1)
            val split = b != null && a.nums.isEmpty() && b.nums.size == 1 && b.letters <= 2 && SUMMARY_LABEL.containsMatchIn(a.text) &&
                !TAX_TABLE.containsMatchIn(a.text)
            if (split) { out += Row("${a.text}  ${b!!.text}"); i += 2 } else { out += a; i++ }
        }
        return out
    }

    // ---- 2. What was paid? ----

    private fun choosePayable(facts: List<Fact>, loose: List<Sen>, rounding: Sen, tax: Sen, service: Sen, itemsNet: Sen): Sen? {
        val main = facts.filter { !it.inTable && it.sen > 0 }
        val use = if (main.any { it.kind in TOTALS }) main else facts.filter { it.sen > 0 }
        val totals = use.filter { it.kind in TOTALS }
        val paid = use.filter { it.kind == Kind.PAID }
        val change = facts.filter { it.kind == Kind.CHANGE }.map { abs(it.sen) }
        val settled = paid.flatMap { p -> change.map { p.sen - it } }.filter { it > 0 }.toSet()
        val adjust = if (abs(rounding) <= 4) rounding else 0
        val subtotals = use.filter { it.kind == Kind.SUBTOTAL }.map { it.sen } + itemsNet
        fun near(a: Sen, b: Sen) = abs(a - b) <= maxOf(abs(adjust), 0)

        // A label the OCR lost ("TO : 73.00"): believe the number if subtotal plus tax gives it.
        val unlabelled = loose.filter { v -> v > 0 && (tax + service) > 0 && subtotals.any { near(it + tax + service, v) } }
        val candidates = (totals.map { it.sen } + unlabelled).distinct()
        if (candidates.isEmpty()) return settled.firstOrNull() ?: paid.firstOrNull()?.sen ?: use.firstOrNull { it.kind == Kind.SUBTOTAL }?.sen

        fun score(v: Sen): Int {
            var s = totals.filter { it.sen == v }.maxOfOrNull {
                when (it.kind) {
                    Kind.ROUNDED_TOTAL -> if (totals.any { o -> o.sen != v && abs(o.sen - v) <= 4 } || TOTAL.containsMatchIn(it.label)) 10 else 2
                    Kind.PAYABLE -> 9
                    Kind.TOTAL_INC -> 6
                    else -> 4
                }
            } ?: 3
            if (totals.count { it.sen == v } > 1) s += 1
            if (v in settled) s += 6
            if (paid.any { it.sen == v }) s += 4
            // The one after rounding is what was paid; the one before it is not.
            if (adjust != 0L && totals.any { it.sen != v && abs(it.sen - v) == abs(adjust) }) s += if (v % 5 == 0L) 3 else -3
            // A total that another one builds on by adding tax or service charge is only a step on the way.
            if (tax + service > 0) {
                if (candidates.any { it != v && near(it - tax - service, v) }) s -= 4
                if (candidates.any { it != v && near(it + tax + service, v) }) s += 3
            }
            if (v == itemsNet) s += 2
            return s
        }
        val best = candidates.maxWithOrNull(compareBy<Sen> { score(it) }.thenBy { v -> totals.indexOfLast { it.sen == v } }) ?: return null

        // Rounding printed after the last total: that total still needs it applied.
        val alone = totals.none { it.sen != best && abs(it.sen - best) in 1..4 }
        if (adjust != 0L && alone && best % 5 != 0L) {
            for (r in listOf(adjust, -adjust)) if ((best + r) % 5 == 0L) return best + r
        }
        // Paid 2 sen or less away on a whole 5 sen: the receipt was rounded without saying so.
        if (best % 5 != 0L) (settled + paid.map { it.sen }).firstOrNull { it == CashRounding.roundedTotal(best) }?.let { return it }
        return best
    }

    // ---- 3. Which reading of the items gives that amount? ----

    private class Fit(val items: List<Draft>, val billDiscount: Sen, val service: Sen, val inclusive: Boolean, val rounding: Sen)

    private fun solve(items: List<Draft>, billDiscount: Sen, service: Sen, tax: Sen, rounding: Sen, inclusiveHint: Boolean, payable: Sen): Fit? {
        if (items.isEmpty()) return null
        val itemDiscount = items.sumOf { it.discount }

        fun fits(list: List<Draft>, exactRoundingOnly: Boolean): Fit? {
            val gross = list.sumOf { it.total }
            for (dropItemDiscounts in if (itemDiscount > 0) listOf(false, true) else listOf(false)) {
                val net = gross - if (dropItemDiscounts) 0 else list.sumOf { it.discount }
                for (d in listOf(billDiscount, 0L).distinct()) for (s in listOf(service, 0L).distinct()) {
                    for (inc in if (tax == 0L) listOf(false) else listOf(inclusiveHint, !inclusiveHint)) {
                        val sum = net - d + s + if (inc) 0 else tax
                        val diff = payable - sum
                        val rounds = diff == 0L || abs(diff) == abs(rounding) && abs(diff) <= 4 ||
                            !exactRoundingOnly && diff == CashRounding.adjustment(sum)
                        if (!rounds) continue
                        val out = if (dropItemDiscounts) list.map { Draft(it.name, it.qtyMilli, it.unit, it.total, 0, it.weak, it.label) } else list
                        return Fit(out, d, s, inc, diff)
                    }
                }
            }
            return null
        }

        fits(items, false)?.let { return it }
        // One row too many: a count, a code or an unreadable total taken for an item.
        if (items.size > 1) {
            val suspects = items.indices.filter { items[it].weak || items[it].total >= payable || items[it].total == items.sumOf { x -> x.total } - items[it].total }
            for (i in suspects) fits(items.filterIndexed { k, _ -> k != i }, true)?.let { return it }
            if (suspects.size > 1) fits(items.filterIndexed { k, _ -> k !in suspects }, true)?.let { return it }
        }
        // One misread price: quantity x unit price says what it should have been.
        for (i in items.indices) {
            val it = items[i]
            val expected = lineOf(it.qtyMilli, it.unit)
            if (expected != it.total && expected > 0) {
                fits(items.mapIndexed { k, x -> if (k == i) Draft(x.name, x.qtyMilli, x.unit, expected, x.discount, x.weak, x.label) else x }, true)?.let { f -> return f }
            }
        }
        return null
    }

    // ---- Items ----

    /**
     * Returns the items and any discount found among them that applies to the whole bill.
     * @param through where to stop; past [end] when sections are totalled separately.
     */
    private fun readItems(table: List<Row>, kinds: List<Kind>, heading: Int?, end: Int, through: Int): Pair<List<Draft>, Sen> {
        val region = ((heading ?: -1) + 1 until through).filter { i ->
            val r = table[i]
            !(findDate(r.text) != null && !isPriced(r, kinds[i])) && !(META.containsMatchIn(r.text) && !r.endsWithAmount) &&
                !(r.nums.isEmpty() && SPARE_HEADING.matches(r.text)) && !isHeading(r) && (i < end || kinds[i] == Kind.OTHER)
        }
        fun priced(i: Int) = isPriced(table[i], kinds[i])
        fun nameOn(i: Int) = tidyName(table[i].label)
        // "KACANG GORENG 400G @7.20", then "9556624004265 *3 21.60": the first row only names it.
        fun namesNext(i: Int) = table[i].nums.size == 1 && ENDS_AT_PRICE.containsMatchIn(table[i].text) && nameOn(i) != null &&
            i + 1 in region && priced(i + 1) && nameOn(i + 1) == null
        fun nameOnly(i: Int) = i in table.indices && kinds[i] == Kind.OTHER && table[i].nums.isEmpty() && i in region && !HEADER.containsMatchIn(table[i].text) && nameOn(i) != null

        val bare = region.filter { priced(it) && nameOn(it) == null }
        // Is a nameless price's name above or below it? Count which neighbour is usually a name.
        val below = bare.isNotEmpty() && region.firstOrNull { it > bare.last() && kinds[it] != Kind.DISCOUNT }.let { it != null && nameOnly(it) } &&
            bare.count { nameOnly(it + 1) } >= bare.count { nameOnly(it - 1) }
        val firstPriced = region.firstOrNull(::priced)

        val out = mutableListOf<Draft>()
        var bill = 0L
        var above: String? = null
        var pendingQty: Pair<Long, Sen>? = null
        for (i in region) {
            val r = table[i]
            val sen = r.amount
            when {
                kinds[i] == Kind.DISCOUNT || (priced(i) && sen!! < 0) -> if (sen != null && !UNIT_PRICE_ONLY.matches(r.text)) {
                    // OCR often drops the minus sign, so go by the word, not the sign.
                    val off = abs(sen)
                    val last = out.lastOrNull()
                    val wholeBill = BILL_DISCOUNT.containsMatchIn(r.label) || MEMBER.containsMatchIn(r.label) && region.last() == i
                    if (last != null && off <= last.total - last.discount && !wholeBill) last.discount += off else bill += off
                }
                namesNext(i) -> above = nameOn(i)
                priced(i) -> {
                    val own = nameOn(i)
                    val (qty, unit) = quantity(r, sen!!, pendingQty)
                    val name = own ?: if (below) null else above
                    out += Draft(name, qty, unit, sen, 0, own == null && name == null || COUNTISH.containsMatchIn(r.label), r.label)
                    above = null
                    pendingQty = null
                }
                // "@2 X RM 4.19" explains the item above; "2 x 13.50" on its own belongs to the price that follows.
                QTY_ROW.matches(r.text) -> {
                    val q = quantityRow(r)
                    val last = out.lastOrNull()
                    if (q != null && last != null && abs(lineOf(q.first, q.second) - last.total) <= 1) {
                        out[out.lastIndex] = Draft(last.name, q.first, q.second, last.total, last.discount, last.weak, last.label)
                    } else {
                        pendingQty = q
                    }
                }
                nameOnly(i) -> {
                    val last = out.lastOrNull()
                    if (below && last != null && last.name == null) last.name = nameOn(i)
                    // Before the first item there may be header lines, so there the nearest row is the name.
                    else if (above == null || heading == null && i < (firstPriced ?: 0)) above = nameOn(i)
                }
            }
        }
        return out to bill
    }

    /** Finds quantity and unit price among the row's numbers by checking which pair multiplies to the total. */
    private fun quantity(r: Row, total: Sen, pending: Pair<Long, Sen>?): Pair<Long, Sen> {
        val before = r.text.substring(0, r.nums.last().start)
        val units = r.nums.dropLast(1).map { it.sen }.filter { it > 0 }
        val qtys = QTY.findAll(before).map { toMilli(it.groupValues[1]) }.filter { it in 1..9_999_000 }.toList()
        for (u in units.asReversed()) for (q in qtys) {
            // "4.77 x 1.00" is a weighed pack with its price in the barcode, not 4.77 of something.
            if (abs(lineOf(q, u) - total) <= 1) return if (u == 100L && q % 1000 != 0L) 1000L to total else q to u
        }
        // Close but not equal: probably one misread digit, which the solver can put right.
        for (u in units.asReversed()) for (q in qtys) if (abs(lineOf(q, u) - total) * 30 <= total) return q to u
        if (pending != null && abs(lineOf(pending.first, pending.second) - total) <= 1) return pending
        val times = TIMES.find(before)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }?.let(::toMilli) ?: LEADING_QTY.find(before)?.let { toMilli(it.groupValues[1]) }
        if (times != null && times in 1000..200_000) return times to (units.lastOrNull()?.takeIf { it < total } ?: Allocation.scale(total, 1000, times))
        return 1000L to total
    }

    private fun quantityRow(r: Row): Pair<Long, Sen>? {
        val u = r.nums.lastOrNull()?.sen ?: return null
        val q = QTY.find(r.text)?.groupValues?.get(1)?.let(::toMilli) ?: return null
        return q to u
    }

    /** The words a person would call it, without codes, quantities and tax letters. Null when there are none. */
    private fun tidyName(label: String): String? {
        val s = label.replace(TIMES, " ").replace(LONG_CODE, " ").replace(PERCENT, " ")
            .replace(LEADING_NOISE, "").replace(TRAILING_NOISE, "").replace(Regex("\\s+"), " ")
            .trim().trim('-', '.', ':', '*', '#', ',', '@', '/', '=', '_').trim()
        val words = s.split(' ').filter { w -> w.count { it.isLetter() } >= 2 && !UNIT_WORD.matches(w) && !CODE_WORD.matches(w) }
        return if (words.isEmpty() || s.count { it.isLetter() } < 3) null else s.take(80)
    }

    // ---- Shop, payment, tax rate ----

    private fun findMerchant(rows: List<Row>, end: Int): String? {
        fun tidy(s: String) = s.replace(COMPANY_NO, "").trim().trim('-', '*', '.', ',', ':', '(').trim()
        val firstPrice = rows.indexOfFirst { it.endsWithAmount }.let { if (it < 0) rows.size else it }
        val lines = rows.take(minOf(firstPrice, 9)).map { tidy(it.text) }.filter { it.count(Char::isLetter) >= 3 && !HEADER.containsMatchIn(it) }
        val (owners, header) = lines.partition { OWNER.containsMatchIn(it) }
        val footer = rows.drop(maxOf(end, rows.indexOfLast { it.endsWithAmount } + 1)).map { tidy(it.text) }
        val top = header.take(4)
        // Shop headers are the most faded and folded part, so a known name in the footer beats an unreadable header.
        return top.firstOrNull { COMPANY.containsMatchIn(it) }
            ?: header.firstOrNull { BRAND.containsMatchIn(it) && !ADDRESS.containsMatchIn(it) }
            ?: footer.firstOrNull { BRAND.containsMatchIn(it) && it.length <= 40 }
            ?: header.firstOrNull { COMPANY.containsMatchIn(it) }
            // An address is worse than leaving it blank.
            ?: header.firstOrNull { !ADDRESS.containsMatchIn(it) && !META.containsMatchIn(it) && findDate(it) == null }
            ?: owners.firstOrNull()?.replace(OWNER, "")?.trim()
    }

    /** Only looks below the items, so a shop called "Cash & Carry" doesn't count as paying cash. */
    private fun findPayment(rows: List<Row>, kinds: List<Kind>, end: Int): PaymentMethod? {
        val tail = rows.indices.filter { it >= end }.map { rows[it] to kinds[it] }
        for ((pattern, method) in PAYMENTS) if (tail.any { (r, _) -> pattern.containsMatchIn(r.text) }) return method
        val cash = tail.any { (r, k) -> CASH.containsMatchIn(r.label) && r.amount != null && k == Kind.PAID } ||
            tail.any { (r, k) -> k == Kind.CHANGE && (r.amount ?: 0) > 0 }
        return if (cash) PaymentMethod.CASH else null
    }

    private fun inferRate(tax: Sen, base: Sen, service: Sen): Int? {
        if (tax <= 0 || base <= 0) return null
        // Some outlets charge SST on the food only, others on food plus service charge.
        for (b in listOf(base, base + service)) {
            for (rate in listOf(600, 800, 1000, 500)) {
                if (abs(Allocation.scale(b, rate.toLong(), 10_000) - tax) <= 1) return rate
            }
        }
        return null
    }

    private fun printedRate(label: String): Int? =
        PERCENT.find(label)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 100).toInt() }?.takeIf { it in 1..3000 }

    companion object {
        fun lineOf(quantityMilli: Long, unitSen: Sen): Sen = Allocation.scale(unitSen, quantityMilli, 1000)

        private fun ci(p: String) = Regex(p, RegexOption.IGNORE_CASE)

        private val TOTALS = setOf(Kind.ROUNDED_TOTAL, Kind.PAYABLE, Kind.TOTAL_INC, Kind.TOTAL)
        private val CLOSING = TOTALS + setOf(Kind.COUNT, Kind.ROUNDING, Kind.SUBTOTAL, Kind.TAX, Kind.SERVICE, Kind.CHANGE, Kind.PAID)

        // Numbers. A minus counts only when it touches the amount, so "TEA - 5.00" stays positive.
        private val MONEY = ci("""(?<![\d.,/])(-(?=\d|rm|\$)|\((?=[\d.,]+\)))?(?:(?<![a-z])(?:rm|myr)\s?|\$\s?)?-?(\d{1,3}(?:,\d{3})+|\d{1,6})\.(\d{2})(?![\d.]|\s?%|\s?(?:l|ml|ltr|kg|gm?|mm|cm|m|oz|w|v|inch)\b)(-(?!\d)|\))?""")
        private val AFTER_AMOUNT = ci("""^[\s*#)]*(?:\(?[a-z0-9]{1,3}[\-*)]?\s*){0,2}[\s*#.]*$""")
        private val PERCENT = Regex("""(\d{1,2}(?:\.\d{1,2})?)\s*%""")
        private val QTY = Regex("""(?<![\w.,/])(\d{1,4}(?:\.\d{1,3})?)(?![\d/%]|\.\d)""")
        private val TIMES = ci("""(?<![\w.])(\d{1,4}(?:\.\d{1,3})?)\s*(?:kg|pcs?|nos?|unit|ea|btl|pkt)?\s*[x@*](?![a-z0-9]*[a-z])|(?<![a-z0-9])x\s?(\d{1,2})(?![\d.])""")
        private val LEADING_QTY = ci("""^(\d{1,2})\s*(?:x\s*|\s)(?=\D*[a-z]|\d{6})""")
        private val QTY_ROW = ci("""^[\s@(]*(?:\d{5,14}\s+)?\d{1,4}(?:\.\d{1,3})?\s*(?:kg|pcs?|nos?|unit|ea)?\s*[x@*]\s*(?:rm\s*)?\d{1,6}\.\d{2}\s*$""")

        /** "(S) @15.90" or "@89.21": a unit price for information, not a line of its own. */
        private val UNIT_PRICE_ONLY = ci("""^[^\d]{0,12}(?:\(\d+\s*pcs\)\s*)?@\s*(?:rm\s*)?\d{1,6}\.\d{2}\s*$""")

        private val ENDS_AT_PRICE = ci("""@\s*(?:rm\s*)?\d{1,6}\.\d{2}\s*$""")

        // Row labels
        private val COUNT_PREFIX = ci("""^\W*(?:items?|qty)\s*:?\s*\d+\s+(?=(?:total|round|sub|grand|nett?)\b)""")
        private val COUNT = ci("""^\W*(?:qty|items?)\s*\d*\s*$|^\W*\d+\s+items?\b|^\W*(?:total\s*|no\.?\s*(?:of)?\s*|jumlah\s*|bil\.?\s*)(?:sold\s*)?(?:qty|quantity|items?|pcs|kuantiti|barang|pax|units?)\b|^\W*(?:qty|quantity|ite[mn]s?|kuantiti)\s*(?:\(s\)|count|sold|s)?\s*[:=]\s*\d*|\bite[mn]s?\s*(?:\(s\))?\s*(?:count|sold)\b|\bqty\s*(?:\(s\)|sold|s)?\s*:|\btotal\s+sav|\byou\s+save|\bpoints?\b""")
        private val ROUNDING = ci("""\br[o0]u[nr]{0,2}\s?d(?:ing|ed|\b)|\brounding|\bround\b|\brnd\s*(?:adj|g)|\bpembundaran|\bpelarasan|\bpenggenapan|\bbundar""")
        private val CHANGE = ci("""\bchange\b|\bbaki\b|\bkembali\b|\bbalance\s*(?:returned|given)\b""")
        private val SERVICE_CHARGE = ci("""\b(?:service|serv|svc|svr|srv|ser)\.?\s*(?:charges?|chg|chrg|chgs|c\b)|\bcaj\s+(?:perkhidmatan|servis)|^\W*s/?c\b|\bsv[cr]\.?\s*tax\b|\bserv\.?\s*\d+\s*%|\bs\.?\s?chg\b""")
        private val SUBTOTAL = ci("""\bsub\W*t[o0]ta[l1]\b|\bjumlah\s+kecil\b|\bt[o0]ta[l1]\b[^a-z]*(?:\w+\s+){0,3}\(?\s*(?:excl|exc\b|ex\b|before|w/?o\b|without)|\bexcluding\s+(?:gst|sst|tax)|\bbefore\s+(?:tax|sst|gst|disc)|\btaxable\b""")
        private val DISCOUNT = ci("""\bdisc(?:ount)?s?\b|\bdiskaun\b|\bvouchers?\b|\brebate\b|\bpromo(?:tion)?\s*(?:disc|off|saving)|\bmember\s+(?:sav|disc)|\bcoupon\b""")
        private val TOTAL_AFTER_DISCOUNT = ci("""\bafter\s+disc""")
        private val TAX = ci("""\b(?:sst|gst|tax|cukai|s\.?tax|ttx|tourism)\b|(?:service|sales|gov(?:t|ernment)?)\s*\.?\s*tax\b|\bgst(?=\d|@)""")
        private val GOV = ci("""\bgov(?:t|ernment|'t)?\b|\bcukai kerajaan\b""")
        private val TAX_NOT_AMOUNT = ci("""\btax\s*invoice\b|\b(?:sst|gst|tax)\s*(?:reg|id|no)\b|\binvois\s*cukai\b""")
        private val INCLUSIVE = ci("""\bincl?(?:usive|uding|uded|udes?|\.)?\b|\btermasuk\b|\bwith\s+(?:gst|sst|tax)\b""")
        /** A total that merely mentions tax. */
        private val TOTAL_WITH_TAX = ci("""\b(?:total|jumlah|amount|amt|nett?|sales)\b.*\b(?:incl?(?:usive|uding|uded)?|with|after|w/|termasuk|payable|due)\b""")
        private val SALES_TOTAL = ci("""\b(?:sales|amount|amt|nett?|due|payable)\b""")
        private val PAYABLE = ci("""\bgrand\s*t[o0]ta[l1]|\bnett?\s*(?:t[o0]ta[l1]|amt|amount|sales|due|bill)?\b(?!\s*w)|\b(?:amount|amt|total|balance|bill)\s*(?:\(?rm\)?\s*)?(?:due|payable|to\s*pay)|\bto\s+pay\b|\bpayable\b|^\W*due\b|\bjumlah\s+(?:perlu|besar|bersih|dibayar)|\bamaun\b""")
        private val TOTAL = ci("""\bt[o0]ta[l1]s?\b|\bttl\b|\bbill\s+(?:amount|amt)\b|\bjumlah\b|\btota(?=\W)""")
        private val PAID = ci("""^\W*(?:by\s+)?(?:cash|tunai|visa|master(?:card)?|my\s?debit|amex|debit|credit|card|tender(?:ed)?|paid|payment|pay|bayaran|bayar|received|e-?wallet|t\s?n\s?g|touch\s*'?n\s*go|grab\s?pay|shopee\s?pay|duit\s?now|qr\s*pay|mae|boost|setel|edc|acs)\b|\b(?:amount|amt)\s+(?:paid|tendered|received)\b|\b(?:visa|master\s?card)\b""")
        private val SUMMARY_LABEL = ci("""\bt[o0]ta[l1]\b|\bjumlah\b|\bround|\bpayable\b|\bchange\b|^\W*(?:cash|paid|tunai)\W*$|\bservice\s*(?:charge|tax)\b|^\W*(?:sst|gst)\b[^a-z]*$""")
        private val COUNTISH = ci("""\bqty\b|\bitems?\b|\bcount\b|\btotal\b|\bbalance\b|\bpoints?\b""")
        /** Discounts on the whole bill rather than the item above. */
        private val BILL_DISCOUNT = ci("""\b(?:total|bill|cash|e-?voucher|vouchers?|coupon|staff)\b""")
        private val MEMBER = ci("""\bmember""")
        private val TAX_TABLE = ci("""\b(?:gst|sst|tax|serv\S*)\b.*\b(?:summary|sunnary|analysis|breakdown)|\b(?:tax|gst|sst)\s*(?:code|rate)\b|\bsummary\b|\bcode\b.*\btax\b""")
        private val COLUMN_HEADING = ci("""\b(?:qty|quantity|description|desc|item|particulars?|kuantiti|butiran)\b.*\b(?:amount|amt|price|u/?p|rm|total|harga|jumlah)\b|\b(?:price|harga)\b.*\b(?:amount|amt|total|jumlah)\b|\bqty\b\W+\bitem""")
        private val SPARE_HEADING = ci("""^[\W\d]*(?:(?:rm|myr|qty|item|price|amount|amt|disc|code|u/p|total|tax|gst|sst|sr|description|desc|unit|no|uom)\W*)+$""")

        // Names
        private val LONG_CODE = ci("""(?<![a-z0-9])[a-z]{0,4}\d{5,}(?:-\d+)?(?![a-z0-9])[-:]?""")
        private val LEADING_NOISE = ci("""^[\s*#.\-]*(?:(?:sr|zr|s|z)\s+)?(?:(?:\d{1,2}|\d{4})[.):]?\s+(?=\S*[a-z]))?""")
        private val TRAILING_NOISE = ci("""(?:\s+(?:\*\s?[a-z]{0,2}|[a-z]\s?\*|sr|zr|zrl|tx|[stze]|\d{1,3}|rm))+\s*$|\s*\*+\s*[a-z]?\s*$""")
        private val UNIT_WORD = ci("""^\W*(?:kg|pcs?|nos?|units?|ea|btl|pkt|rm|sr|zr|zrl|ctn|set|each|x)\W*$""")
        private val CODE_WORD = ci("""^(?=\S*\d)[a-z0-9\-/#.]+$""")

        private val ITEM_COUNT = ci("""\bite[mn]s?\s*(?:\(s\)|count|sold)\s*:?\s*(\d{1,3})(?![\d.])""")
        private val COMPANY_NO = ci("""\(?\b\d{5,12}\s*-\s*[a-z0-9]\b\)?|\(\d{6,14}[^)]*\)|\(?\bco\.?\s*(?:reg\.?)?\s*(?:no)?\W*\d{5,}\S*""")
        private val COMPANY = ci("""\bs(?:dn|on|ON)\.?\s*b(?:hd|nd)|\bberhad\b|\benterprise\b|\btrading\b|\brestoran\b|\brest(?:au|a|o|u)rant\b|\bkedai\b|\bkafe\b|\bcafe\b|\bpasar\s?(?:aya|mini)\b|\bmart\b|\bstationer|\bhardware\b|\bmachinery\b|\bpharmacy\b|\bfarmasi\b|\bbakery\b|\bclinic\b|\bklinik\b|\bhotel\b|\bventures?\b|\bresources\b""")
        /** The company behind a shop, not the name anyone knows it by. */
        private val OWNER = ci("""^\W*(?:owned|managed|operated)\s*by\b""")
        private val BRAND = ci("""\b(?:aeon|lotus'?s|tesco|mydin|econsave|giant|jaya grocer|village grocer|nsk|hero market|99 ?speed ?mart|kk (?:super)?mart|family ?mart|7-?eleven|watsons?|guardian|caring pharmacy|mr\.? ?d\.?i\.?y|ikea|uniqlo|petronas|petron|shell|caltex|bhpetrol|mcdonald'?s|kfc|tealive|zus coffee|starbucks|old ?town|secret recipe|popular)\b""")
        private val ADDRESS = ci("""\b(?:level|lot|no\.?\s*\d+|ground floor|jalan|jln|lorong|taman|persiaran|lebuh|lebuhraya|seksyen|section|bandar|\d{5}|darul|selangor|kuala lumpur|wilayah|putrajaya|johor|penang|pulau pinang|perak|kedah|kelantan|terengganu|pahang|negeri sembilan|melaka|perlis|sabah|sarawak|malaysia|customer|member|sst|gst)\b""")
        private val HEADER = ci("""\b(?:tax\s+invoice|invoice|receipt|resit|invois|welcome|selamat\s+datang|official|cash\s+(?:bill|sales?))\b|^\W*$|^\W*cash\W*$""")
        private val META = ci("""\b(?:tel|fax|phone|reg(?:\.|istration)?\s*no|co\.?\s*(?:reg|no)|table|meja|cashier|juruwang|pax|bill\s*no|receipt\s*(?:no|#)|in[vu](?:oice)?\.?\s*(?:no|#)|order\s*no|doc(?:ument)?\s*no|trans(?:action)?\s*no|trn|jalan|jln|lorong|taman|salesperson|s/p|member\s*(?:id|no)|ref\b|operator|server|counter|www\.|http|@\w+\.|\d{5}\s+[a-z]{4,})\b|\(\d{6,12}-?[a-z]?\)|\b(?:sst|gst|tax)\s*(?:reg|id|no)\b""")

        private val META_START = ci("""^\W*(?:tel|fax|table|cashier|pax|cover|bill\s*(?:no|date|start)|receipt|in[vu]\w*\W*no|order|doc|date|time|points?|member\s*(?:id|no|point)|gst\s*(?:id|no|reg)|sst\s*(?:id|no|reg)|co\W*reg|no\W*\d)\b""")
        private val CASH = ci("""\b(?:cash|tunai)\b""")
        private val PAYMENTS = listOf(
            ci("""\bt\s?n\s?g\b|\btouch\s*'?\s*n\s*go\b""") to PaymentMethod.TNG_EWALLET,
            ci("""\bgrab\s?pay\b""") to PaymentMethod.GRABPAY,
            ci("""\bshopee\s?pay\b""") to PaymentMethod.SHOPEEPAY,
            ci("""\bduit\s?now\b""") to PaymentMethod.DUITNOW_QR,
            ci("""\bmae\b(?!\w)""") to PaymentMethod.MAE,
            ci("""\bmy\s?debit\b|\bdebit\s+card\b""") to PaymentMethod.DEBIT_CARD,
            ci("""\bvisa\b|\bmaster\s?card\b|\bamex\b|\bcredit\s+card\b|^\W*(?:card|edc)\b|\d{4,6}[x*]{4,}\d{4}""") to PaymentMethod.CREDIT_CARD,
        )

        private val ACCENTS = Regex("""\p{Mn}+""")
        private val SLASHED_ZERO = Regex("""(?<![\w.])(\d{1,6}|[oOQD])([.,])([\deoOQD]{2})(?![\w])""")

        private fun clean(s: String): String = Normalizer.normalize(s.replace('Ø', '0').replace('ø', '0'), Normalizer.Form.NFD).replace(ACCENTS, "") // "Dìscount"
            .replace('\u00A0', ' ').replace('\uFF08', '(').replace('\uFF09', ')').replace('\uFF1A', ':')
            .replace(Regex("""(?<=[A-Za-z])0(?=[A-Za-z])"""), "O") // "SUB-T0TAL"
            .replace(Regex("""^[lIi|!]\s?[xX]\s?(?=\d{6})"""), "1x ") // "lx 9556669702997"
            .replace(Regex("""(?<=\d)\s*[.,]\s+(?=\d{2}\b(?!\s*%))|(?<=\d)\s+[.](?=\d{2}\b(?!\s*%))"""), ".") // "12. 50" -> "12.50"
            .replace(Regex("""(?<=\d),(?=\d{2}(?:\s*[A-Z]{0,2})?$)"""), ".") // "12,50" at the end of a row
            .replace(Regex("""(?<![\d.])\.(?=\d{2}(?!\d))"""), "0.") // "RM .01"
            // Printers that slash their zeros get read as "1.0e" or "0.O1".
            .replace(SLASHED_ZERO) { m -> m.value.map { if (it in "eoOQD") '0' else it }.joinToString("") }
            .trim()

        private fun toMilli(s: String): Long {
            val p = s.split('.')
            return p[0].toLong() * 1000 + (p.getOrNull(1)?.padEnd(3, '0')?.toLong() ?: 0)
        }

        private val DMY = Regex("""(?<!\d)(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4}|\d{2})(?!\d)""")
        private val YMD = Regex("""(?<!\d)(\d{4})[/\-.](\d{1,2})[/\-.](\d{1,2})(?!\d)""")
        private val D_MON_Y = ci("""(?<!\d)(\d{1,2})[\s\-/]*(jan|feb|mar|mac|apr|may|mei|jun|jul|aug|ogos|ogo|sep|oct|okt|nov|dec|dis)[a-z]*[\s\-/,]*(\d{4}|\d{2})(?!\d)""")
        private val MONTHS = mapOf(
            "jan" to 1, "feb" to 2, "mar" to 3, "mac" to 3, "apr" to 4, "may" to 5, "mei" to 5, "jun" to 6, "jul" to 7,
            "aug" to 8, "ogos" to 8, "ogo" to 8, "sep" to 9, "oct" to 10, "okt" to 10, "nov" to 11, "dec" to 12, "dis" to 12,
        )
        private val TIME = ci("""(?<![\d:.])(\d{1,2}):(\d{2})(?::(\d{2}))?\s*([ap]m)?(?![\d:])""")

        /** Malaysian receipts are day-first. */
        internal fun findDate(s: String): LocalDate? {
            YMD.find(s)?.destructured?.let { (y, m, d) -> return date(y.toInt(), m.toInt(), d.toInt()) }
            DMY.find(s)?.destructured?.let { (d, m, y) -> return date(year(y), m.toInt(), d.toInt()) }
            D_MON_Y.find(s)?.destructured?.let { (d, m, y) -> return date(year(y), MONTHS.getValue(m.lowercase()), d.toInt()) }
            return null
        }

        internal fun findTime(s: String): LocalTime? {
            val (h, m, sec, ap) = TIME.find(s)?.destructured ?: return null
            var hour = h.toInt()
            if (ap.equals("pm", true) && hour < 12) hour += 12
            if (ap.equals("am", true) && hour == 12) hour = 0
            return try { LocalTime.of(hour, m.toInt(), sec.toIntOrNull() ?: 0) } catch (_: DateTimeException) { null }
        }

        private fun year(y: String) = if (y.length == 2) 2000 + y.toInt() else y.toInt()
        private fun date(y: Int, m: Int, d: Int): LocalDate? =
            try { LocalDate.of(y, m, d).takeIf { y in 2000..2100 } } catch (_: DateTimeException) { null }
    }
}
