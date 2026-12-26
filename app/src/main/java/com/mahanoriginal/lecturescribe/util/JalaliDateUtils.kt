package com.mahanoriginal.lecturescribe.util

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class JalaliDate(
    val year: Int,
    val month: Int, // 1..12
    val day: Int    // 1..31
)

object JalaliDateUtils {

    val PERSIAN_MONTHS = listOf(
        "فروردین", "اردیبهشت", "خرداد",
        "تیر", "مرداد", "شهریور",
        "مهر", "آبان", "آذر",
        "دی", "بهمن", "اسفند"
    )

    private val PERSIAN_DIGITS = charArrayOf('۰', '۱', '۲', '۳', '۴', '۵', '۶', '۷', '۸', '۹')
    private val GREGORIAN_DISPLAY = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun toPersianDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '0'..'9') sb.append(PERSIAN_DIGITS[ch - '0']) else sb.append(ch)
        }
        return sb.toString()
    }

    fun gregorianToJalali(gy: Int, gm: Int, gd: Int): JalaliDate {
        val gDaysInMonth = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        val jDaysInMonth = intArrayOf(31, 31, 31, 31, 31, 31, 30, 30, 30, 30, 30, 29)

        val gy2 = gy - 1600
        val gm2 = gm - 1
        val gd2 = gd - 1

        var gDayNo = 365 * gy2 + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400
        for (i in 0 until gm2) gDayNo += gDaysInMonth[i]
        if (gm2 > 1 && ((gy2 % 4 == 0 && gy2 % 100 != 0) || (gy2 % 400 == 0))) {
            gDayNo++
        }
        gDayNo += gd2

        var jDayNo = gDayNo - 79
        val jNp = jDayNo / 12053
        jDayNo %= 12053

        var jy = 979 + 33 * jNp + 4 * (jDayNo / 1461)
        jDayNo %= 1461

        if (jDayNo >= 366) {
            jy += (jDayNo - 1) / 365
            jDayNo = (jDayNo - 1) % 365
        }

        var i = 0
        while (i < 11 && jDayNo >= jDaysInMonth[i]) {
            jDayNo -= jDaysInMonth[i]
            i++
        }
        val jm = i + 1
        val jd = jDayNo + 1
        return JalaliDate(jy, jm, jd)
    }

    fun jalaliToGregorian(jy: Int, jm: Int, jd: Int): LocalDate {
        val gDaysInMonth = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        val jDaysInMonth = intArrayOf(31, 31, 31, 31, 31, 31, 30, 30, 30, 30, 30, 29)

        val jy2 = jy - 979
        val jm2 = jm - 1
        val jd2 = jd - 1

        var jDayNo = 365 * jy2 + (jy2 / 33) * 8 + (jy2 % 33 + 3) / 4
        for (i in 0 until jm2) jDayNo += jDaysInMonth[i]
        jDayNo += jd2

        var gDayNo = jDayNo + 79
        var gy = 1600 + 400 * (gDayNo / 146097)
        gDayNo %= 146097

        var leap = true
        if (gDayNo >= 36525) {
            gDayNo--
            gy += 100 * (gDayNo / 36524)
            gDayNo %= 36524
            if (gDayNo >= 365) gDayNo++ else leap = false
        }

        gy += 4 * (gDayNo / 1461)
        gDayNo %= 1461

        if (gDayNo >= 366) {
            leap = false
            gDayNo--
            gy += gDayNo / 365
            gDayNo %= 365
        }

        var i = 0
        while (gDayNo >= gDaysInMonth[i] + (if (i == 1 && leap) 1 else 0)) {
            gDayNo -= gDaysInMonth[i] + (if (i == 1 && leap) 1 else 0)
            i++
        }
        val gm = i + 1
        val gd = gDayNo + 1
        return LocalDate.of(gy, gm, gd)
    }

    fun isJalaliLeapYear(jy: Int): Boolean {
        val nextYearStart = jalaliToGregorian(jy + 1, 1, 1)
        val thisYearStart = jalaliToGregorian(jy, 1, 1)
        return (nextYearStart.toEpochDay() - thisYearStart.toEpochDay()) == 366L
    }

    fun daysInJalaliMonth(jy: Int, jm: Int): Int = when (jm) {
        in 1..6 -> 31
        in 7..11 -> 30
        12 -> if (isJalaliLeapYear(jy)) 30 else 29
        else -> 30
    }

    fun isoToJalali(isoDate: String): JalaliDate {
        val ld = runCatching { LocalDate.parse(isoDate) }.getOrElse { LocalDate.now() }
        return gregorianToJalali(ld.year, ld.monthValue, ld.dayOfMonth)
    }

    fun formatSessionDate(isoDate: String, useJalali: Boolean): String {
        val ld = runCatching { LocalDate.parse(isoDate) }.getOrElse { return isoDate }
        return if (useJalali) {
            val j = gregorianToJalali(ld.year, ld.monthValue, ld.dayOfMonth)
            val monthName = PERSIAN_MONTHS.getOrElse(j.month - 1) { j.month.toString() }
            toPersianDigits("${j.day} $monthName ${j.year}")
        } else {
            ld.format(GREGORIAN_DISPLAY)
        }
    }

    fun todayIso(): String = LocalDate.now().toString()
}
