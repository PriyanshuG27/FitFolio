package com.fitfolio.feature.morningfeed.calendar

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

internal data class CalendarDayCellSeed(
    val dateIso: String,
    val dayOfMonth: Int,
    val dayOfWeekShort: String,
    val isToday: Boolean,
    val isPast: Boolean,
    val isInDisplayedMonth: Boolean,
)

/**
 * API-24-safe (`java.util.Calendar`) ISO-8601 (`YYYY-MM-DD`) date arithmetic and formatting
 * shared across Morning Feed Card #0 promotion and Outfit Calendar.
 */
internal object CalendarDateUtil {

    const val ONE_DAY_MS: Long = 24L * 60L * 60L * 1000L

    private val ISO_DATE_REGEX = Regex("^(\\d{4})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$")

    private val MONTH_NAMES = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    private val MONTH_SHORT = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    private val DOW_SHORT = mapOf(
        Calendar.MONDAY to "Mon",
        Calendar.TUESDAY to "Tue",
        Calendar.WEDNESDAY to "Wed",
        Calendar.THURSDAY to "Thu",
        Calendar.FRIDAY to "Fri",
        Calendar.SATURDAY to "Sat",
        Calendar.SUNDAY to "Sun",
    )

    val WEEKDAY_HEADERS: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun epochMsToIsoDate(
        epochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = epochMs }
        return formatIsoDate(
            year = cal.get(Calendar.YEAR),
            monthZeroBased = cal.get(Calendar.MONTH),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun formatIsoDate(year: Int, monthZeroBased: Int, dayOfMonth: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, monthZeroBased + 1, dayOfMonth)

    /** Returns `(year, monthZeroBased, dayOfMonth)` or null when invalid. */
    fun parseIsoDateParts(dateIso: String): Triple<Int, Int, Int>? {
        val match = ISO_DATE_REGEX.matchEntire(dateIso.trim()) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val monthOneBased = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return Triple(year, monthOneBased - 1, day)
    }

    fun calendarAtMidnight(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Calendar {
        val (year, month, day) = parseIsoDateParts(dateIso)
            ?: throw IllegalArgumentException("Invalid ISO date: $dateIso")
        return Calendar.getInstance(timeZone).apply {
            clear()
            set(year, month, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }

    fun addDays(
        dateIso: String,
        deltaDays: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val cal = calendarAtMidnight(dateIso, timeZone)
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        return formatIsoDate(
            year = cal.get(Calendar.YEAR),
            monthZeroBased = cal.get(Calendar.MONTH),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun addMonths(
        year: Int,
        monthZeroBased: Int,
        deltaMonths: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Pair<Int, Int> {
        val cal = Calendar.getInstance(timeZone).apply {
            clear()
            set(year, monthZeroBased, 1, 12, 0, 0)
            add(Calendar.MONTH, deltaMonths)
        }
        return cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
    }

    /** Signed number of days from [fromDateIso] to [toDateIso]. */
    fun daysBetween(
        fromDateIso: String,
        toDateIso: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Int {
        val fromCal = calendarAtMidnight(fromDateIso, timeZone)
        val toCal = calendarAtMidnight(toDateIso, timeZone)
        val diffMs = toCal.timeInMillis - fromCal.timeInMillis
        return (diffMs.toDouble() / ONE_DAY_MS.toDouble()).roundToInt()
    }

    fun projectedEpochMsForDate(
        targetDateIso: String,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val todayIso = epochMsToIsoDate(nowEpochMs, timeZone)
        val deltaDays = daysBetween(todayIso, targetDateIso, timeZone)
        return if (deltaDays <= 0) nowEpochMs else nowEpochMs + deltaDays * ONE_DAY_MS
    }

    fun dayOfWeekShort(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val cal = calendarAtMidnight(dateIso, timeZone)
        return DOW_SHORT[cal.get(Calendar.DAY_OF_WEEK)] ?: "Day"
    }

    fun monthTitle(year: Int, monthZeroBased: Int): String {
        val name = MONTH_NAMES.getOrElse(monthZeroBased) { "Month" }
        return "$name $year"
    }

    fun formatShortDate(
        dateIso: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val parts = parseIsoDateParts(dateIso) ?: return dateIso
        val dow = dayOfWeekShort(dateIso, timeZone)
        val monthName = MONTH_SHORT.getOrElse(parts.second) { "" }
        return "$dow, $monthName ${parts.third}"
    }

    /** Builds the 7-day Monday..Sunday week containing [anchorDateIso]. */
    fun buildWeekCells(
        anchorDateIso: String,
        todayIso: String,
        displayedMonthZeroBased: Int? = null,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<CalendarDayCellSeed> {
        val cal = calendarAtMidnight(anchorDateIso, timeZone)
        val mondayOffset = mondayZeroBasedOffset(cal.get(Calendar.DAY_OF_WEEK))
        cal.add(Calendar.DAY_OF_MONTH, -mondayOffset)
        return List(7) {
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH)
            val d = cal.get(Calendar.DAY_OF_MONTH)
            val iso = formatIsoDate(y, m, d)
            val cell = CalendarDayCellSeed(
                dateIso = iso,
                dayOfMonth = d,
                dayOfWeekShort = DOW_SHORT[cal.get(Calendar.DAY_OF_WEEK)] ?: "",
                isToday = iso == todayIso,
                isPast = iso < todayIso,
                isInDisplayedMonth = displayedMonthZeroBased == null || m == displayedMonthZeroBased,
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
            cell
        }
    }

    /** Builds a Monday-aligned month grid (35 or 42 cells) for ([year], [monthZeroBased]). */
    fun buildMonthCells(
        year: Int,
        monthZeroBased: Int,
        todayIso: String,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<CalendarDayCellSeed> {
        val firstOfMonth = Calendar.getInstance(timeZone).apply {
            clear()
            set(year, monthZeroBased, 1, 12, 0, 0)
        }
        val daysInMonth = firstOfMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
        val leadingBlanks = mondayZeroBasedOffset(firstOfMonth.get(Calendar.DAY_OF_WEEK))
        val totalCells = if (leadingBlanks + daysInMonth > 35) 42 else 35

        val cursor = (firstOfMonth.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -leadingBlanks)
        }
        return List(totalCells) {
            val y = cursor.get(Calendar.YEAR)
            val m = cursor.get(Calendar.MONTH)
            val d = cursor.get(Calendar.DAY_OF_MONTH)
            val iso = formatIsoDate(y, m, d)
            val cell = CalendarDayCellSeed(
                dateIso = iso,
                dayOfMonth = d,
                dayOfWeekShort = DOW_SHORT[cursor.get(Calendar.DAY_OF_WEEK)] ?: "",
                isToday = iso == todayIso,
                isPast = iso < todayIso,
                isInDisplayedMonth = m == monthZeroBased && y == year,
            )
            cursor.add(Calendar.DAY_OF_MONTH, 1)
            cell
        }
    }

    private fun mondayZeroBasedOffset(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> 0
    }
}
