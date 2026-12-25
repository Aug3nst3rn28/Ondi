package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth
import kotlin.random.Random
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.PaymentMethod.*
import my.ondi.domain.money.Sen

/** Made-up but realistic fixtures. Same date in, same data out. Used by tests and the debug-only loader. */
object SampleData {
    const val BUDGET_SEN: Sen = 3_500_00

    private class Habit(val category: String, val merchant: String, val pay: PaymentMethod, val sen: LongRange, val everyDays: Int)

    private val habits = listOf(
        Habit("Mamak", "Mamak Corner", TNG_EWALLET, 700L..1800L, 2),
        Habit("Dining", "Kopitiam Lane", CASH, 850L..2200L, 5),
        Habit("Groceries", "Pasaraya Harian", DUITNOW_QR, 4500L..14000L, 6),
        Habit("Tolls", "Highway toll", TNG_EWALLET, 210L..760L, 3),
        Habit("Fuel", "Petrol station", CREDIT_CARD, 4000L..8000L, 9),
        Habit("Shopping", "Online shop", SHOPEEPAY, 1990L..12900L, 12),
        Habit("Healthcare", "Farmasi", DEBIT_CARD, 1500L..6000L, 26),
    )
    private class Monthly(val category: String, val merchant: String, val pay: PaymentMethod, val sen: Sen, val day: Int)

    private val monthly = listOf(
        Monthly("Rent", "Room rental", BANK_TRANSFER, 850_00, 1),
        Monthly("Telco", "Mobile plan", MAE, 68_00, 7),
        Monthly("Family Support", "Parents", BANK_TRANSFER, 300_00, 3),
        Monthly("Subscriptions", "Streaming", CREDIT_CARD, 54_90, 14),
    )

    fun expenses(today: LocalDate, months: Int = Retention.MONTHS, categoryId: (String) -> Long): List<Expense> {
        val rnd = Random(20_240_831)
        val start = today.minusMonths(months - 1L).withDayOfMonth(1)
        val out = mutableListOf<Expense>()
        generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }.forEachIndexed { i, day ->
            monthly.filter { it.day == day.dayOfMonth }.forEach {
                out += Expense(0, it.sen, categoryId(it.category), it.pay, AppTime.noon(day), it.merchant, source = ExpenseSource.BILL)
            }
            habits.forEachIndexed { h, it ->
                if ((i + h) % it.everyDays == 0) {
                    out += Expense(0, rnd.nextLong(it.sen.first, it.sen.last + 1), categoryId(it.category), it.pay, AppTime.startOfDay(day) + (8 + h * 2) * HOUR, it.merchant)
                }
            }
        }
        return out
    }

    /** The bills behind the monthly payments in [expenses]. */
    fun bills(today: LocalDate, categoryId: (String) -> Long): List<MonthlyBill> = monthly.map {
        val now = YearMonth.from(today)
        MonthlyBill(0, it.merchant, it.sen, categoryId(it.category), it.pay, day = it.day, nextMonth = if (it.day <= today.dayOfMonth) now.plusMonths(1) else now, remindDays = 1)
    }

    fun plans(today: LocalDate, categoryId: (String) -> Long): List<InstallmentPlan> {
        val c = categoryId("Installments")
        return listOf(
            InstallmentPlan(0, "Phone (0% 12 months)", 4_299_00, 4_299_00, startDate = today.minusMonths(4).withDayOfMonth(1), billingDay = 15, totalMonths = 12, categoryId = c, paymentMethod = CREDIT_CARD),
            InstallmentPlan(0, "Laptop", 3_199_00, 3_199_00, startDate = today.minusMonths(2).withDayOfMonth(1), billingDay = 31, totalMonths = 24, categoryId = c, paymentMethod = CREDIT_CARD),
        )
    }

    private const val HOUR = 3_600_000L
}
