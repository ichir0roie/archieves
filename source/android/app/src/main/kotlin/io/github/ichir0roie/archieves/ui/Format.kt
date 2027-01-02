package io.github.ichir0roie.archieves.ui

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

// 日付・数の出し方。端末の言語の書き方で出す(Web の lib/formatDateTime.ts などと同じ役)

/**
 * API の日時(ISO 8601)を、手元の時刻の Instant にする。時間帯の付かない日時は UTC とみなす
 * (API は UTC で返す)。読めなければ null
 */
fun parseInstant(iso: String): Instant? =
    try {
        OffsetDateTime.parse(iso).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC)
        } catch (_: DateTimeParseException) {
            null
        }
    }

/** API の日時を、手元の時刻で「日付 時:分」にする。読めなければそのまま返す */
fun formatDateTime(
    iso: String,
    locale: Locale = Locale.getDefault(),
    zone: ZoneId = ZoneId.systemDefault(),
): String =
    parseInstant(iso)?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(it.atZone(zone))
    } ?: iso

/** API の日付(yyyy-MM-dd。日時でもよい)を「日付」にする。読めなければそのまま返す */
fun formatDate(
    date: String,
    locale: Locale = Locale.getDefault(),
): String =
    try {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(LocalDate.parse(date.take(10)))
    } catch (_: DateTimeParseException) {
        date
    }

/** API の月(yyyy-MM)を「2026年12月」「December 2026」にする */
fun formatMonth(
    month: String,
    locale: Locale = Locale.getDefault(),
): String =
    try {
        val pattern = if (locale.language == "ja") "y年M月" else "MMMM y"
        DateTimeFormatter.ofPattern(pattern, locale).format(YearMonth.parse(month))
    } catch (_: DateTimeParseException) {
        month
    }

/** ドルの額。料金は 1 ドル単位なので小数を省き、AI の一回分のような細かい額はセントの下まで出す */
fun formatUsd(
    usd: Double,
    digits: Int = 3,
    locale: Locale = Locale.getDefault(),
): String =
    NumberFormat.getCurrencyInstance(locale).run {
        // 日本語でも US$ でなく $ で出す
        currency = Currency.getInstance("USD")
        minimumFractionDigits = if (usd == Math.floor(usd)) 0 else 2
        maximumFractionDigits = digits
        format(usd).replace("US$", "$")
    }

/** 小数を一桁で出す(平均など) */
fun oneDecimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

/** 手元の今日(yyyy-MM-dd) */
fun today(zone: ZoneId = ZoneId.systemDefault()): String = LocalDate.now(zone).toString()
