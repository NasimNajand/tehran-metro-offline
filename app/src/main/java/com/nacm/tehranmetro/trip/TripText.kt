package com.nacm.tehranmetro.trip

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.nacm.tehranmetro.R
import java.text.Collator
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ceil

internal val LocalLineChoices = staticCompositionLocalOf<List<LineChoice>> { emptyList() }

/** Resolve retained IDs and numeric values against the current Activity locale, never the Application. */
internal class TripText(private val context: Context, val locale: Locale) {
    val isPersian = locale.language == "fa"
    private val integers = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }
    private val percentages = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 }
    fun text(@StringRes resource: Int, vararg args: Any): String = context.getString(resource, *args)
    fun number(value: Int): String = integers.format(value)
    fun percent(value: Double): String = percentages.format(value)
    fun interval(value: String): String = "\u2066${digits(value)}\u2069"
    fun count(@PluralsRes resource: Int, value: Int): String = context.resources.getQuantityString(resource, value, number(value))
    fun station(station: StationChoice?): String = station?.let { if (isPersian) it.nameFa else it.nameEn } ?: text(R.string.choose_station)
    fun line(id: String, choices: List<LineChoice>): String = choices.firstOrNull { it.id == id }?.let {
        digits(if (isPersian) it.nameFa else it.nameEn)
    } ?: text(R.string.line_name, number(id.removePrefix("L").toInt()))
    fun towards(details: RideDetails): String = if (isPersian) details.towardsNameFa else details.towardsNameEn
    fun crowd(value: Double): String = text(when { value < .4 -> R.string.crowd_low; value < .7 -> R.string.crowd_moderate; else -> R.string.crowd_high })
    fun duration(seconds: Int): String = if (seconds in 1..59) text(R.string.duration_sec, number(seconds))
        else text(R.string.duration_min, number(ceil(seconds / 60.0).toInt()))
    fun digits(value: String): String = buildString {
        value.forEach { char ->
            val digit = Character.digit(char, 10)
            append(if (digit >= 0) ((if (isPersian) '۰' else '0').code + digit).toChar() else char)
        }
    }
    fun sorted(stations: List<StationChoice>): List<StationChoice> {
        val collator = Collator.getInstance(locale)
        return stations.sortedWith { a, b -> collator.compare(station(a), station(b)) }
    }
}

@Composable
internal fun tripText(): TripText {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    return remember(context, locale) { TripText(context, locale) }
}
