package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.domain.analytics.Analytics
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.card.CardBill
import my.ondi.domain.card.CardPreset
import my.ondi.domain.model.Expense
import my.ondi.domain.model.ExpenseSource
import my.ondi.domain.model.PaymentMethod
import my.ondi.domain.model.spentSen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardBillTest {
    private fun e(day: String, sen: Long, method: PaymentMethod = PaymentMethod.CREDIT_CARD, card: Long? = null, source: ExpenseSource = ExpenseSource.MANUAL) =
        Expense(amountSen = sen, categoryId = 1, paymentMethod = method, occurredAt = AppTime.noon(LocalDate.parse(day)), source = source, cardId = card)

    @Test fun `paying the bill doesn't count last month's purchases again`() {
        val bill = e("2026-12-05", 300_00, PaymentMethod.BANK_TRANSFER, source = ExpenseSource.CARD_BILL)
        val list = listOf(e("2026-11-03", 100_00), e("2026-11-20", 200_00), e("2026-12-02", 50_00), bill)
        val s = Analytics.monthSummary(YearMonth.of(2026, 12), LocalDate.parse("2026-12-10"), list, 1000_00, emptyList())
        assertEquals(50_00L, s.spentSen)
        assertEquals(listOf(50_00L), s.byCategory.map { it.amountSen })
        assertEquals(listOf(PaymentMethod.CREDIT_CARD), s.byPayment.map { it.key })
        assertEquals(listOf(0L, 300_00L, 50_00L), s.trend.map { it.amountSen })
        assertEquals(350_00L, list.spentSen)
    }

    @Test fun `a card bill is known by its name`() {
        for (name in listOf("Credit card", "Maybank credit card bill", "CC payment", "Card repayment", "Bil kad kredit", "Bayar kad", "信用卡", "还信用卡账单", "hlb wise "))
            assertTrue(name, CardBill.isNamedIn(name, listOf("HLB Wise")))
        for (name in listOf("", "CC Cafe", "Birthday card", "Credit card annual fee", "Caj kad kredit", "信用卡年费", "Unifi bill", "HLB"))
            assertFalse(name, CardBill.isNamedIn(name, listOf("HLB Wise")))
    }

    @Test fun `card bills are told apart by the card`() {
        for ((a, b) in listOf("HLB credit card" to "HLB Wise", "Credit card" to "Bil kad kredit", "Maybank credit card" to "Bayar kad Maybank", "招商信用卡" to "招商信用卡还款"))
            assertTrue("$a, $b", CardBill.isSameCard(a, b))
        for ((a, b) in listOf("HLB credit card" to "Maybank credit card", "Hong Leong Bank credit card" to "Public Bank credit card", "HLB credit card" to ""))
            assertFalse("$a, $b", CardBill.isSameCard(a, b))
    }

    @Test fun `a card bill that is still to come isn't money set aside`() {
        val bill = MonthlyBill(1, "HLB credit card", 500_00, 1, PaymentMethod.BANK_TRANSFER, day = 28, nextMonth = YearMonth.of(2026, 12))
        fun due(b: MonthlyBill) = Analytics.monthSummary(YearMonth.of(2026, 12), LocalDate.parse("2026-12-10"), emptyList(), 1000_00, emptyList(), listOf(b)).stillDueSen
        assertEquals(500_00L, due(bill)); assertEquals(0L, due(bill.copy(cardBill = true)))
    }

    @Test fun `a card bill is known by the total of a month that is over`() {
        val card = CardPreset.HLB_WISE.create { null }.copy(id = 7, startDay = 15)
        val day = LocalDate.parse("2026-12-20")
        // 15 November to 14 December, on the user's own card.
        val own = listOf(e("2026-11-14", 9_00, card = 7), e("2026-11-15", 100_00, card = 7), e("2026-12-14", 20_50, card = 7), e("2026-12-15", 5_00, card = 7))
        assertTrue(CardBill.isMonthTotal(120_50, day, own, listOf(card)))
        assertFalse(CardBill.isMonthTotal(120_51, day, own, listOf(card)))
        assertFalse("still running", CardBill.isMonthTotal(5_00, day, own, listOf(card)))
        // Without a card in the app, calendar months go.
        val other = listOf(e("2026-11-01", 30_00), e("2026-11-30", 40_00), e("2026-11-30", 1_00, PaymentMethod.CASH))
        assertTrue(CardBill.isMonthTotal(70_00, day, other, emptyList()))
        assertFalse("one purchase may simply be made again", CardBill.isMonthTotal(30_00, day, other.take(1), emptyList()))
    }
}
