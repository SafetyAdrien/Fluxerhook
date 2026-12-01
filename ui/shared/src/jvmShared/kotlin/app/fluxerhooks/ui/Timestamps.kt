package app.fluxerhooks.ui

import java.text.DateFormat
import java.util.Date
import kotlin.math.abs

/** Langue de l'app pour les dates (et non celle de l'appareil). */
private fun locale(): java.util.Locale = java.util.Locale.forLanguageTag(if (I18n.lang == "pt") "pt-BR" else I18n.lang)

actual fun formatFluxerTimestamp(seconds: Long, style: String): String {
    val ms = seconds * 1000
    val date = Date(ms)
    val l = locale()
    return when (style) {
        "t" -> DateFormat.getTimeInstance(DateFormat.SHORT, l).format(date)
        "T" -> DateFormat.getTimeInstance(DateFormat.MEDIUM, l).format(date)
        "d" -> DateFormat.getDateInstance(DateFormat.SHORT, l).format(date)
        "D" -> DateFormat.getDateInstance(DateFormat.LONG, l).format(date)
        "F" -> DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT, l).format(date)
        "R" -> relative(ms - System.currentTimeMillis())
        else -> DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, l).format(date)
    }
}

/** « dans 3 heures », « il y a 2 jours » (la traduction suivra la langue de l'app avec l'i18n). */
/** Comme `formatRelativeTime` de Fluxer : années (365 j), mois (30 j), semaines, jours, heures, minutes, secondes. */
private fun relative(deltaMs: Long): String {
    val ms = abs(deltaMs)
    val days = ms / 86_400_000
    val (n, unit) = when {
        days >= 365 -> days / 365 to "an"
        days >= 30 -> days / 30 to "mois"
        days >= 7 -> days / 7 to "semaine"
        days > 0 -> days to "jour"
        ms >= 3_600_000 -> ms / 3_600_000 to "heure"
        ms >= 60_000 -> ms / 60_000 to "minute"
        else -> ms / 1000 to "seconde"
    }
    val plural = tr(if (n > 1 && unit != "mois") "${unit}s" else unit)
    return if (deltaMs >= 0) tr("dans {0} {1}", "0" to n, "1" to plural) else tr("il y a {0} {1}", "0" to n, "1" to plural)
}

actual fun previewTimeLabel(ms: Long): String {
    // comme Fluxer (Intl, heure « numeric ») : « 0:39 » sur 24 h, « 12:39 AM » sinon
    val time = java.text.SimpleDateFormat(if (is24HourClock()) "H:mm" else "h:mm a", locale()).format(Date(ms))
    val day = { t: Long -> java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
    val today = day(System.currentTimeMillis())
    return when (day(ms)) {
        today -> tr("Aujourd'hui à {0}", "0" to time)
        today.minusDays(1) -> tr("Hier à {0}", "0" to time)
        else -> DateFormat.getDateInstance(DateFormat.SHORT, locale()).format(Date(ms)) + " $time"
    }
}

private fun calendar(ms: Long, tz: java.util.TimeZone = java.util.TimeZone.getDefault()) =
    java.util.Calendar.getInstance(tz).apply { timeInMillis = ms }

actual fun localDateParts(ms: Long): IntArray = calendar(ms).let {
    intArrayOf(it[java.util.Calendar.YEAR], it[java.util.Calendar.MONTH], it[java.util.Calendar.DAY_OF_MONTH], it[java.util.Calendar.HOUR_OF_DAY], it[java.util.Calendar.MINUTE])
}

actual fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
    java.util.Calendar.getInstance().apply { set(year, month, day, hour, minute, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis

private val UTC = java.util.TimeZone.getTimeZone("UTC")

actual fun utcDayMillis(year: Int, month: Int, day: Int): Long =
    java.util.Calendar.getInstance(UTC).apply { clear(); set(year, month, day) }.timeInMillis

actual fun utcDayParts(ms: Long): IntArray = calendar(ms, UTC).let {
    intArrayOf(it[java.util.Calendar.YEAR], it[java.util.Calendar.MONTH], it[java.util.Calendar.DAY_OF_MONTH])
}

actual fun is24HourClock(): Boolean =
    ((DateFormat.getTimeInstance(DateFormat.SHORT) as? java.text.SimpleDateFormat)?.toPattern() ?: "H").let { 'H' in it || 'k' in it }

actual fun systemLanguage(): String =
    java.util.Locale.getDefault().language.lowercase().let { code -> if (LANGUAGES.any { it.first == code }) code else "en" }
