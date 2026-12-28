package app.spectra.domain

import java.util.Calendar
import java.util.TimeZone

data class Daily(val minute: Int, val profile: String) {
    init { require(minute in 0..1439 && profile.isNotBlank()) }
}
data class Window(val entry: Daily, val start: Long, val next: Long)

/** Construct local wall times afresh each day, including short and long DST days. */
fun List<Daily>.window(now: Long, zone: TimeZone = TimeZone.getDefault()): Window? {
    if (isEmpty()) return null
    val slots = flatMap { slot ->
        (-1..1).map { day ->
            val calendar = Calendar.getInstance(zone).apply {
                timeInMillis = now
                add(Calendar.DAY_OF_MONTH,day)
                set(Calendar.HOUR_OF_DAY,slot.minute/60)
                set(Calendar.MINUTE,slot.minute%60)
                set(Calendar.SECOND,0)
                set(Calendar.MILLISECOND,0)
            }
            slot to calendar.timeInMillis
        }
    }.sortedBy { it.second }
    val start = slots.lastOrNull { it.second <= now } ?: return null
    return Window(start.first,start.second,slots.firstOrNull { it.second > now }?.second ?: return null)
}

fun suggestProfile(lux: Float, profiles: List<Profile>): Profile? {
    require(lux >= 0f && lux.isFinite())
    val symbol = when {
        lux < 50f -> Symbol.READ
        lux >= 1000f -> Symbol.VIVID
        else -> Symbol.ORIGINAL
    }
    return profiles.firstOrNull { it.symbol.family == symbol } ?: profiles.minByOrNull {
        kotlin.math.abs(it.value - when (symbol) { Symbol.READ -> 60; Symbol.VIVID -> 120; else -> 100 })
    }
}
