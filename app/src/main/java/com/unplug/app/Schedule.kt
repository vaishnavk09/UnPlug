package com.unplug.app

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * A repeating time window during which the block list is enforced.
 * [days] is a bit mask: bit 0 = Monday ... bit 6 = Sunday.
 * If [endMin] <= [startMin] the window runs past midnight into the next day.
 */
data class Schedule(
    val id: Long,
    val name: String,
    val days: Int,
    val startMin: Int,
    val endMin: Int,
    val enabled: Boolean = true,
) {
    private val overnight get() = endMin <= startMin

    fun activeAt(t: ZonedDateTime): Boolean {
        if (!enabled || days == 0 || startMin == endMin) return false
        val m = t.hour * 60 + t.minute
        val today = 1 shl (t.dayOfWeek.value - 1)
        val yesterday = 1 shl ((t.dayOfWeek.value + 5) % 7)
        return if (!overnight) {
            (days and today) != 0 && m >= startMin && m < endMin
        } else {
            (m >= startMin && (days and today) != 0) || (m < endMin && (days and yesterday) != 0)
        }
    }

    fun activeAt(epochMs: Long): Boolean =
        activeAt(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

    /** When the window that is active at [now] ends. */
    fun endAfter(now: Long): Long {
        val t = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        var end = t.toLocalDate().atTime(endMin / 60, endMin % 60).atZone(t.zone)
        if (!end.isAfter(t)) end = end.plusDays(1)
        return end.toInstant().toEpochMilli()
    }

    companion object {
        const val WEEKDAYS = 0b0011111
        const val WEEKENDS = 0b1100000
        const val EVERY_DAY = 0b1111111
        val DAY_LETTERS = listOf("M", "T", "W", "T", "F", "S", "S")
        private val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        fun daysLabel(days: Int): String = when (days) {
            EVERY_DAY -> "Every day"
            WEEKDAYS -> "Weekdays"
            WEEKENDS -> "Weekends"
            0 -> "No days"
            else -> DAY_NAMES.filterIndexed { i, _ -> (days and (1 shl i)) != 0 }.joinToString(", ")
        }

        fun formatMinuteOfDay(m: Int): String =
            LocalTime.of(m / 60, m % 60).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    }
}
