package com.example.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateTimeUtils {
    private val indonesiaLocale = Locale("id", "ID")

    fun todayDateKey(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun currentMonthPrefix(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun formatClockWithSeconds(nowMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return fmt.format(Date(nowMs))
    }

    fun formatTimeShort(epochMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm", Locale.US)
        return fmt.format(Date(epochMs))
    }

    fun formatFullDateIndonesian(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("EEEE, dd MMMM yyyy", indonesiaLocale)
        return fmt.format(Date(nowMs))
    }

    fun formatDateKeyIndonesian(dateKey: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val date = parser.parse(dateKey) ?: return dateKey
            val formatter = SimpleDateFormat("EEE, dd MMM yyyy", indonesiaLocale)
            formatter.format(date)
        } catch (_: Exception) {
            dateKey
        }
    }

    fun formatMonthYearIndonesian(nowMs: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("MMMM yyyy", indonesiaLocale)
        return fmt.format(Date(nowMs))
    }

    fun formatDuration(startMs: Long, endMs: Long): String {
        val diffMs = (endMs - startMs).coerceAtLeast(0L)
        val totalMinutes = diffMs / 60_000L
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) "${hours}j ${minutes}m" else "${minutes}m"
    }

    fun formatDurationTimer(startMs: Long, nowMs: Long): String {
        val diffSec = ((nowMs - startMs).coerceAtLeast(0L)) / 1000L
        val h = diffSec / 3600L
        val m = (diffSec % 3600L) / 60L
        val s = diffSec % 60L
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
    }

    fun formatShiftTime(hour: Int, minute: Int): String {
        return String.format(Locale.US, "%02d:%02d", hour, minute)
    }

    fun isLateCheckIn(checkInMs: Long, shiftStartHour: Int, shiftStartMinute: Int): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = checkInMs }
        val checkHour = cal.get(Calendar.HOUR_OF_DAY)
        val checkMinute = cal.get(Calendar.MINUTE)
        return (checkHour * 60 + checkMinute) > (shiftStartHour * 60 + shiftStartMinute)
    }

    fun greetingResourceIndex(nowMs: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 4..10 -> 0 // Pagi
            in 11..14 -> 1 // Siang
            in 15..18 -> 2 // Sore
            else -> 3 // Malam
        }
    }

    fun addDaysToDateKey(dateKey: String, daysToAdd: Int): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val date = parser.parse(dateKey) ?: return dateKey
            val cal = Calendar.getInstance().apply {
                time = date
                add(Calendar.DAY_OF_MONTH, daysToAdd)
            }
            parser.format(cal.time)
        } catch (_: Exception) {
            dateKey
        }
    }
}
