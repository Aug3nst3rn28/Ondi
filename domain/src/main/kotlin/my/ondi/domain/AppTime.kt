package my.ondi.domain

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Days and months are always counted in Malaysian time, even while travelling,
 * so a purchase never jumps to another month and billing days stay deterministic.
 */
object AppTime {
    val ZONE: ZoneId = ZoneId.of("Asia/Kuala_Lumpur")
    fun today(clock: Clock): LocalDate = clock.instant().atZone(ZONE).toLocalDate()
    fun dateOf(epochMillis: Long): LocalDate = Instant.ofEpochMilli(epochMillis).atZone(ZONE).toLocalDate()
    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(ZONE).toInstant().toEpochMilli()
    fun noon(date: LocalDate): Long = date.atTime(12, 0).atZone(ZONE).toInstant().toEpochMilli()
}
