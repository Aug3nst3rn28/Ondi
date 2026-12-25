package my.ondi.domain.usecase

import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.ondi.domain.AppTime
import my.ondi.domain.Retention
import my.ondi.domain.installment.InstallmentEngine
import my.ondi.domain.installment.InstallmentPlan
import my.ondi.domain.installment.PlanProblem
import my.ondi.domain.installment.PlanStatus
import my.ondi.domain.money.Sen
import my.ondi.domain.repository.InstallmentRepository

class InvalidPlanException(val problem: PlanProblem) : Exception("$problem")

/**
 * The only way installments change. The background worker and the app-open pass both call [reconcile];
 * the lock keeps them from interleaving with a pause or edit, and the database's unique
 * (plan, month) index is the final guarantee against duplicates.
 */
class InstallmentManager(private val repo: InstallmentRepository, private val clock: Clock) {
    private val lock = Mutex()
    private fun today(): LocalDate = AppTime.today(clock)

    /** Posts everything due up to today. Safe to call any number of times. Returns how many were posted. */
    suspend fun reconcile(): Int = lock.withLock { repo.all().sumOf { postDue(it.plan.id) } }

    suspend fun create(plan: InstallmentPlan, alreadyPaid: Int): Long = lock.withLock {
        if (alreadyPaid !in 0 until plan.totalMonths) throw InvalidPlanException(PlanProblem.AlreadyFullyPaid)
        val id = repo.insert(plan.copy(id = 0, status = PlanStatus.ACTIVE, pausedOn = null), InstallmentEngine.priorPostings(plan, alreadyPaid))
        postDue(id)
        id
    }

    suspend fun edit(new: InstallmentPlan) = lock.withLock {
        val old = repo.get(new.id) ?: return@withLock
        InstallmentEngine.validateEdit(old.plan, new, old.postings)?.let { throw InvalidPlanException(it) }
        val paid = old.postings.count { it.kind.countsAsPaid }
        // Status is not part of the edit form, but a finished plan that gets longer must run again.
        val status = when {
            old.plan.status == PlanStatus.COMPLETED && new.totalMonths > paid -> PlanStatus.ACTIVE
            old.plan.status == PlanStatus.ACTIVE && new.totalMonths == paid -> PlanStatus.COMPLETED
            else -> old.plan.status
        }
        repo.update(new.copy(status = status, pausedOn = old.plan.pausedOn))
        postDue(new.id)
    }

    suspend fun pause(id: Long) = lock.withLock {
        postDue(id) // anything already due is still owed
        val p = repo.get(id)?.plan ?: return@withLock
        if (p.status == PlanStatus.ACTIVE) repo.update(p.copy(status = PlanStatus.PAUSED, pausedOn = today()))
    }

    suspend fun resume(id: Long) = lock.withLock {
        val (p, postings) = repo.get(id) ?: return@withLock
        if (p.status != PlanStatus.PAUSED) return@withLock
        repo.resume(p.copy(status = PlanStatus.ACTIVE, pausedOn = null), InstallmentEngine.monthsSkippedByPause(p, postings, today()))
        postDue(id)
    }

    /** Settles the plan with one payment, which may differ from the balance if the bank gives a rebate. */
    suspend fun payOff(id: Long, amountSen: Sen, note: String): Boolean = lock.withLock {
        require(amountSen > 0)
        val p = repo.get(id)?.plan ?: return@withLock false
        if (p.status != PlanStatus.ACTIVE && p.status != PlanStatus.PAUSED) return@withLock false
        repo.payOff(p.copy(status = PlanStatus.PAID_OFF, pausedOn = null), amountSen, clock.millis(), note)
    }

    suspend fun delete(id: Long) = lock.withLock { repo.delete(id) }

    private suspend fun postDue(id: Long): Int {
        val (plan, postings) = repo.get(id) ?: return 0
        val keptFrom = Retention.oldestDay(today())
        val posted = InstallmentEngine.duePostings(plan, postings, today()).count { repo.post(plan, it, withExpense = it.dueDate >= keptFrom) }
        if (plan.status == PlanStatus.ACTIVE && posted > 0) {
            val now = repo.get(id) ?: return posted
            if (now.postings.count { it.kind.countsAsPaid } >= plan.totalMonths) repo.update(plan.copy(status = PlanStatus.COMPLETED))
        }
        return posted
    }
}
