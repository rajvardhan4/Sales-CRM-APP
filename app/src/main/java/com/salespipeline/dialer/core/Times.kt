package com.salespipeline.dialer.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Dates in words, always English whatever language the phone uses. */
object Times {
    private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val DAY_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

    fun show(ms: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        return "${day(t.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())}, ${t.format(CLOCK)}"
    }

    private fun day(d: LocalDate, today: LocalDate) = when {
        d == today -> "Today"
        d == today.plusDays(1) -> "Tomorrow"
        d == today.minusDays(1) -> "Yesterday"
        d.year == today.year -> d.format(DAY)
        else -> d.format(DAY_YEAR)
    }

    fun isPast(ms: Long, now: Long = System.currentTimeMillis()) = ms < now

    fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()

    /** Common follow-up times. "Tomorrow" and later mean 11 in the morning, like the CRM's own follow-ups. */
    fun followUps(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, Long>> {
        val t = Instant.ofEpochMilli(now).atZone(zone)
        fun morning(days: Long) = ZonedDateTime.of(t.toLocalDate().plusDays(days), LocalTime.of(11, 0), zone).toInstant().toEpochMilli()
        val evening = ZonedDateTime.of(t.toLocalDate(), LocalTime.of(18, 0), zone).toInstant().toEpochMilli()
        return listOfNotNull("In 2 hours" to now + 2 * 3_600_000L, ("This evening" to evening).takeIf { now < evening }, "Tomorrow" to morning(1), "In 3 days" to morning(3), "Next week" to morning(7))
    }
}
