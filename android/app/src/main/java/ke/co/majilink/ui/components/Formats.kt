package ke.co.majilink.ui.components

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Display helpers. The API sends times as UTC "yyyy-MM-dd HH:mm:ss" and money as
 * decimal strings; customers read them in Kenyan time and whole shillings.
 */
object Formats {

    private val nairobi: ZoneId = ZoneId.of("Africa/Nairobi")
    private val apiFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val dayMonthYear = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    private val grouping = NumberFormat.getNumberInstance(Locale.ENGLISH)

    /** "Today 14:05", "Yesterday 09:30", "3 Dec 18:20", or the raw text if it does not parse. */
    fun time(utc: String?): String {
        if (utc.isNullOrBlank()) return ""
        val local = runCatching {
            LocalDateTime.parse(utc.take(19).replace('T', ' '), apiFormat)
                .atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(nairobi)
        }.getOrNull() ?: return utc
        val today = LocalDate.now(nairobi)
        val day = local.toLocalDate()
        return when {
            day == today -> "Today ${local.format(clock)}"
            day == today.minusDays(1) -> "Yesterday ${local.format(clock)}"
            day.year == today.year -> "${local.format(dayMonth)} ${local.format(clock)}"
            else -> local.format(dayMonthYear)
        }
    }

    /** "KES 1,250" for whole amounts, "KES 1,250.50" otherwise; negatives keep their sign. */
    fun kes(amount: String?): String {
        val value = amount?.toBigDecimalOrNull() ?: return "KES ${amount ?: "0"}"
        val abs = value.abs()
        val whole = abs.stripTrailingZeros().scale() <= 0
        grouping.minimumFractionDigits = if (whole) 0 else 2
        grouping.maximumFractionDigits = if (whole) 0 else 2
        val sign = if (value.signum() < 0) "-" else ""
        return "${sign}KES ${grouping.format(abs)}"
    }

    fun isNegative(amount: String?): Boolean = (amount?.toBigDecimalOrNull() ?: BigDecimal.ZERO).signum() < 0

    /** "08:00" from the API's "08:00:00". */
    fun hour(value: String?): String? = value?.take(5)?.takeIf { it.length == 5 }
}
