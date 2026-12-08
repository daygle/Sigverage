package com.sigverage.app.model

import java.text.SimpleDateFormat
import java.util.Locale

/** User-selectable time display mode. */
enum class TimeFormat {
    System,
    TwelveHour,
    TwentyFourHour;

    companion object {
        fun fromString(s: String?): TimeFormat =
            entries.firstOrNull { it.name == s } ?: System
    }
}

/**
 * Returns a [SimpleDateFormat] based on the user's preferred formats.
 *
 * [TimeFormat.System] needs [systemUses24Hour] from the caller - the platform
 * setting it stands for isn't reachable from this pure helper - so pass
 * `android.text.format.DateFormat.is24HourFormat(context)`. It defaults to the
 * 24-hour form for callers without a context.
 */
fun getUiDateTimeFormatter(
    timeFormat: TimeFormat,
    dateFormat: DateFormat,
    includeSeconds: Boolean = false,
    systemUses24Hour: Boolean = true,
    locale: Locale = Locale.getDefault(),
): SimpleDateFormat {
    val datePattern = dateFormat.pattern ?: "dd MMM yyyy"
    val use24Hour = when (timeFormat) {
        TimeFormat.System -> systemUses24Hour
        TimeFormat.TwelveHour -> false
        TimeFormat.TwentyFourHour -> true
    }
    val timePattern = when {
        use24Hour -> if (includeSeconds) "HH:mm:ss" else "HH:mm"
        else -> if (includeSeconds) "h:mm:ss a" else "h:mm a"
    }
    return SimpleDateFormat("$datePattern, $timePattern", locale)
}

/** User-selectable date display mode. */
enum class DateFormat(val pattern: String?) {
    System(null),
    DayMonthYearSlash("dd/MM/yyyy"),
    MonthDayYearSlash("MM/dd/yyyy"),
    YearMonthDayDash("yyyy-MM-dd"),
    DayMonthYearText("dd MMM yyyy");

    companion object {
        fun fromString(s: String?): DateFormat =
            entries.firstOrNull { it.name == s } ?: System
    }
}
