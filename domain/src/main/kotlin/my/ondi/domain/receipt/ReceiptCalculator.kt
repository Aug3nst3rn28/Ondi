package my.ondi.domain.receipt

import my.ondi.domain.money.Allocation
import my.ondi.domain.money.Sen

enum class TaxMode {
    /** Spread tax and service charge over the chosen items, so each category carries its share. */
    PROPORTIONAL,
    /** Keep tax and service charge as one entry in its own category. */
    SEPARATE,
    /** Save item prices only. */
    OFF,
}

data class ReviewItem(
    val name: String,
    val quantityMilli: Long,
    val unitPriceSen: Sen,
    /** Before discount. */
    val lineTotalSen: Sen,
    val selected: Boolean,
    val categoryId: Long,
    /** This item's own discount, as a positive number. */
    val discountSen: Sen = 0,
) {
    /** The amount paid, and what is saved for this item before tax. */
    val netSen: Sen get() = (lineTotalSen - discountSen).coerceAtLeast(0)
}

/** Bill-level amounts as printed for the whole receipt. */
data class BillCharges(
    val discountSen: Sen = 0,
    val serviceChargeSen: Sen = 0,
    val taxSen: Sen = 0,
    val roundingSen: Sen = 0,
    val taxInclusive: Boolean = false,
)

data class ReceiptSummary(
    /** Ticked items at their original prices. */
    val subtotalSen: Sen,
    /** Item discounts plus the share of any bill discount. */
    val discountSen: Sen,
    val serviceChargeSen: Sen,
    val taxSen: Sen,
    val roundingSen: Sen,
    val totalSen: Sen,
    /** Final cost per input item; 0 when unticked. Sums with [separateChargeSen] to [totalSen]. */
    val itemShares: List<Sen>,
    /** Service charge + tax, only in SEPARATE mode. */
    val separateChargeSen: Sen,
) {
    /** What gets saved: one amount per category, tax category included. Never negative or zero. */
    fun byCategory(items: List<ReviewItem>, taxCategoryId: Long): Map<Long, Sen> {
        val out = linkedMapOf<Long, Sen>()
        items.forEachIndexed { i, it -> if (it.selected) out.merge(it.categoryId, itemShares[i], Long::plus) }
        if (separateChargeSen > 0) out.merge(taxCategoryId, separateChargeSen, Long::plus)
        return out.filterValues { it > 0 }
    }
}

object ReceiptCalculator {
    /**
     * Unticked items take their share of discount, service charge and tax with them. Rounding belongs
     * to the bill as a whole, so it only applies when every item is kept.
     */
    fun calculate(items: List<ReviewItem>, charges: BillCharges, mode: TaxMode): ReceiptSummary {
        val full = items.sumOf { it.netSen }
        val picked = items.map { if (it.selected) it.netSen else 0L }
        val net = picked.sum()
        val gross = items.sumOf { if (it.selected) it.lineTotalSen else 0L }
        if (full <= 0 || net <= 0) return ReceiptSummary(0, 0, 0, 0, 0, 0, items.map { 0L }, 0)

        fun share(v: Sen) = if (net == full) v else Allocation.scale(v, net, full)
        val discount = share(charges.discountSen).coerceIn(0, net)
        val taxable = mode != TaxMode.OFF
        val service = if (taxable) share(charges.serviceChargeSen) else 0
        val tax = if (taxable && !charges.taxInclusive) share(charges.taxSen) else 0
        val base = net - discount
        val extra = service + tax
        // With charges left out the printed rounding no longer means anything.
        val roundingApplies = net == full && (taxable || (charges.serviceChargeSen == 0L && (charges.taxSen == 0L || charges.taxInclusive)))
        val rounding = if (roundingApplies && base + extra + charges.roundingSen >= 0) charges.roundingSen else 0
        val total = base + extra + rounding

        val separate = mode == TaxMode.SEPARATE && extra > 0
        val overItems = if (separate) base + rounding else total
        // Rounding of 1-2 sen rides on the items; if a 100% discount leaves nothing there, it goes with the charges.
        val (itemTotal, chargeTotal) = if (overItems < 0) 0L to total else overItems to total - overItems
        return ReceiptSummary(
            subtotalSen = gross,
            discountSen = gross - net + discount,
            serviceChargeSen = service,
            taxSen = tax,
            roundingSen = rounding,
            totalSen = total,
            itemShares = Allocation.proportional(itemTotal, picked),
            separateChargeSen = chargeTotal,
        )
    }
}
