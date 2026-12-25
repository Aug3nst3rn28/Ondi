package my.ondi.domain

import java.time.LocalDate
import java.time.YearMonth

/** Only three months of records are kept. Everything here follows from that one number. */
object Retention {
    const val MONTHS = 3
    private const val MAX_GAP_DAYS = 45L

    /** The oldest day still kept. Records from before it are deleted. */
    fun oldestDay(today: LocalDate): LocalDate = today.minusMonths(MONTHS.toLong())

    /**
     * The months the home screen sums up: this one and the two before it, oldest first. [oldestDay] falls partway through the
     * month before these, and a total for half a month would only mislead.
     */
    fun fullMonths(today: LocalDate): List<YearMonth> = YearMonth.from(today).let { now -> (MONTHS - 1 downTo 0).map { now.minusMonths(it.toLong()) } }

    enum class CleanUp { DONE_TODAY, ONLY_NOTE_THE_DAY, DELETE }

    /**
     * What the daily clean-up should do, given the day it last ran. Deleting can't be undone and depends on the phone's clock,
     * so the clock has to look right first: on the first run, or after a long jump, deleting waits for the next day. That also
     * leaves a day to export something from a backup that was just restored.
     */
    fun cleanUp(lastRun: LocalDate?, today: LocalDate): CleanUp = when {
        lastRun == today -> CleanUp.DONE_TODAY
        lastRun == null || today > lastRun.plusDays(MAX_GAP_DAYS) -> CleanUp.ONLY_NOTE_THE_DAY
        else -> CleanUp.DELETE
    }
}
