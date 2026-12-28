package com.example.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Injectable server clock so acceptance tests can deterministically verify
 * IST midnight cutoffs, missed-day resets, and device-clock tampering.
 */
interface ServerClock {
    fun nowEpochMillis(): Long
}

object IstDateUtil {
    val IST_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    const val DATE_FORMAT = "yyyy-MM-dd"
    const val DISPLAY_DATE_FORMAT = "dd MMM yyyy"

    fun formatDateIst(epochMillis: Long): String {
        val sdf = SimpleDateFormat(DATE_FORMAT, Locale.US).apply {
            timeZone = IST_TIME_ZONE
        }
        return sdf.format(Date(epochMillis))
    }

    fun formatDisplayDate(dateStr: String): String {
        return try {
            val parser = SimpleDateFormat(DATE_FORMAT, Locale.US).apply {
                timeZone = IST_TIME_ZONE
                isLenient = false
            }
            val parsed = parser.parse(dateStr) ?: return dateStr
            val formatter = SimpleDateFormat(DISPLAY_DATE_FORMAT, Locale.US).apply {
                timeZone = IST_TIME_ZONE
            }
            formatter.format(parsed)
        } catch (_: Exception) {
            dateStr
        }
    }

    fun addDays(dateStr: String, days: Int): String {
        val parser = SimpleDateFormat(DATE_FORMAT, Locale.US).apply {
            timeZone = IST_TIME_ZONE
            isLenient = false
        }
        val date = parser.parse(dateStr) ?: error("Invalid yyyy-MM-dd date: $dateStr")
        val cal = Calendar.getInstance(IST_TIME_ZONE).apply {
            time = date
            add(Calendar.DAY_OF_YEAR, days)
        }
        return parser.format(cal.time)
    }

    fun isBefore(a: String, b: String): Boolean = a < b
    fun isAfter(a: String, b: String): Boolean = a > b
}

object InrFormatter {
    /**
     * Deterministic Indian digit grouping (e.g., 101000 -> "₹1,01,000", 1000000 -> "₹10,00,000").
     */
    fun format(amount: Long, includeSymbol: Boolean = true): String {
        val negative = amount < 0
        val digits = kotlin.math.abs(amount).toString()
        val grouped = if (digits.length <= 3) {
            digits
        } else {
            val lastThree = digits.takeLast(3)
            val rest = digits.dropLast(3)
            val sb = StringBuilder()
            var count = 0
            for (i in rest.length - 1 downTo 0) {
                sb.append(rest[i])
                count++
                if (count % 2 == 0 && i != 0) {
                    sb.append(',')
                }
            }
            sb.reverse().append(',').append(lastThree).toString()
        }
        val prefix = if (negative) "-" else ""
        val symbol = if (includeSymbol) "₹" else ""
        return "$prefix$symbol$grouped"
    }

    fun format(amount: Int, includeSymbol: Boolean = true): String = format(amount.toLong(), includeSymbol)

    /**
     * Compact label for tiny 10x10 grid cells when amounts exceed 5 digits.
     * Exact amounts remain visible in accessibility descriptions and dialogs.
     */
    fun formatCellCompact(amount: Long): String {
        return when {
            amount >= 100_000L -> {
                val lakhs = amount / 100_000.0
                if (lakhs % 1.0 == 0.0) "${lakhs.toInt()}L" else String.format(Locale.US, "%.1fL", lakhs)
            }
            amount >= 10_000L -> {
                val k = amount / 1_000.0
                if (k % 1.0 == 0.0) "${k.toInt()}k" else String.format(Locale.US, "%.1fk", k)
            }
            else -> amount.toString()
        }
    }
}
