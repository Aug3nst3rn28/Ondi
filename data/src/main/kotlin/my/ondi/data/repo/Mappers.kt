package my.ondi.data.repo

import java.time.LocalDate
import java.time.YearMonth
import my.ondi.data.db.CaptureStatus
import my.ondi.data.db.CardReloadEntity
import my.ondi.data.db.CardWithRules
import my.ondi.data.db.CategoryEntity
import my.ondi.data.db.CreditCardEntity
import my.ondi.data.db.ExpenseWithTags
import my.ondi.data.db.InstallmentPlanEntity
import my.ondi.data.db.MonthlyBillEntity
import my.ondi.data.db.PendingCaptureEntity
import my.ondi.data.db.PlanWithPostingsEntity
import my.ondi.domain.bill.MonthlyBill
import my.ondi.domain.card.CashbackRule
import my.ondi.domain.card.CreditCard
import my.ondi.domain.card.Reload
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.Posting
import my.ondi.domain.model.Category
import my.ondi.domain.model.Expense
import my.ondi.domain.repository.PendingCapture
import my.ondi.domain.repository.PlanWithPostings

internal fun nameKey(name: String) = name.trim().lowercase()

internal fun CategoryEntity.toDomain() = Category(id, name, icon, colorArgb, archived, sortOrder)

internal fun Category.toEntity() = CategoryEntity(id, name.trim(), nameKey(name), icon, colorArgb, archived, sortOrder)

internal fun ExpenseWithTags.toDomain() = expense.run {
    Expense(id, amountSen, categoryId, paymentMethod, occurredAt, merchant, note, tags.map { it.tag }.sorted(), source, receiptId, cardId, unrecordedSen)
}

internal fun InstallmentPlanEntity.toDomain() = InstallmentPlan(
    id, title, totalPayableSen, principalSen, feeMode, feeValue, LocalDate.parse(startDate), billingDay, totalMonths,
    categoryId, paymentMethod, status, pausedOn?.let(LocalDate::parse), note,
)

internal fun InstallmentPlan.toEntity() = InstallmentPlanEntity(
    id, title, totalPayableSen, principalSen, feeMode, feeValue, startDate.toString(), billingDay, totalMonths,
    categoryId, paymentMethod, status, pausedOn?.toString(), note,
)

internal fun PlanWithPostingsEntity.toDomain() =
    PlanWithPostings(plan.toDomain(), postings.map { Posting(YearMonth.parse(it.month), it.kind, it.amountSen) })

internal fun MonthlyBillEntity.toDomain() =
    MonthlyBill(
        id, name, amountSen, categoryId, paymentMethod, cardId, day, YearMonth.parse(nextMonth), paused, foundExpenseId,
        remindDays, remindedOn?.let(LocalDate::parse), paidMonth?.let(YearMonth::parse), cardBill,
    )

internal fun MonthlyBill.toEntity() =
    MonthlyBillEntity(
        id, name.trim(), amountSen, categoryId, paymentMethod, cardId, day, nextMonth.toString(), paused, foundExpenseId,
        remindDays, remindedOn?.toString(), paidMonth?.toString(), cardBill,
    )

internal fun PendingCapture.toEntity(status: CaptureStatus) =
    PendingCaptureEntity(id, packageName, appLabel, amountSen, merchant, reference, paymentMethod, postedAt, fingerprint, status, cardId)

internal fun PendingCaptureEntity.toDomain() =
    PendingCapture(id, packageName, appLabel, amountSen, merchant, reference, paymentMethod, cardId, postedAt, fingerprint)

internal fun CardWithRules.toDomain() = card.run {
    CreditCard(
        id, name, colorArgb, minSpendSen,
        rules.sortedBy { it.rule.position }.map { r ->
            r.rule.run { CashbackRule(name, weekdayBps, weekendBps, capSen, r.categories.map { it.categoryId }.toSet(), shops.lines().filter { it.isNotBlank() }, takesReloads) }
        },
        otherBps, otherCapSen, lowBps, lowCapSen, totalCapSen, yearlyFeeSen, startDay, preset,
    )
}

internal fun CreditCard.toEntity() = CreditCardEntity(
    id, name.trim(), colorArgb, minSpendSen, otherBps, otherCapSen, lowBps, lowCapSen, totalCapSen, yearlyFeeSen, startDay, preset,
)

internal fun CardReloadEntity.toDomain() = Reload(id, cardId, LocalDate.parse(day), amountSen)
