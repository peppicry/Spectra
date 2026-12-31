package app.spectra.domain

import java.util.TimeZone

enum class Variant { BASE, DAY, NIGHT, PORTRAIT, LANDSCAPE }

enum class Parameter(val range: IntRange = -100..100) {
    SATURATION(0..200), CONTRAST(0..200), RED(0..200), GREEN(0..200), BLUE(0..200),
    WARMTH, TINT, HUE(-180..180), BLUE_LIGHT(0..100),
    BRIGHTNESS, BLACK, WHITE, DIM(0..80),
    LOW_RED, LOW_GREEN, LOW_BLUE, HIGH_RED, HIGH_GREEN, HIGH_BLUE,
    FILTER(Effect.entries.indices), AMOUNT(0..100)
}

data class DayTimes(val day: Int = 420, val night: Int = 1200) {
    init { require(day in 0..1439 && night in 0..1439 && day != night) }
    fun period(now: Long, zone: TimeZone = TimeZone.getDefault()): Window =
        requireNotNull(listOf(Daily(day, "day"), Daily(night, "night")).window(now, zone))
}

/** Only overrides are stored. A missing key inherits, even when the inherited number is zero. */
data class Link(
    val profile: String? = null, val enabled: Boolean = true,
    val changes: Map<Variant, Map<Parameter, Int>> = emptyMap(),
    val delayMs: Int? = null, val enterMs: Int? = null, val leaveMs: Int? = null,
    val exit: Exit? = null, val lock: Lock? = null,
    val times: DayTimes? = null, val rotate: Boolean = false, val pauseUntil: Long = 0
) {
    init {
        require(delayMs == null || delayMs in 80..1500)
        require(enterMs == null || enterMs in 500..10000)
        require(leaveMs == null || leaveMs in 500..10000)
        require(pauseUntil >= 0)
        require(changes.values.all { fields -> fields.isNotEmpty() && fields.all { it.value in it.key.range } })
    }

    val empty get() = profile == null && changes.isEmpty() && delayMs == null && enterMs == null &&
        leaveMs == null && exit == null && lock == null && times == null && !rotate
    fun active(now: Long) = enabled && now >= pauseUntil && !empty
    fun withField(group: Variant, key: Parameter, value: Int?): Link {
        val old = changes[group].orEmpty()
        val next = if (value == null) old - key else old + (key to value)
        return copy(changes = if (next.isEmpty()) changes - group else changes + (group to next))
    }
    fun layers(now: Long, landscape: Boolean, zone: TimeZone = TimeZone.getDefault()) = buildList {
        add(Variant.BASE)
        times?.let { add(if (it.period(now, zone).entry.minute == it.day) Variant.DAY else Variant.NIGHT) }
        if (rotate) add(if (landscape) Variant.LANDSCAPE else Variant.PORTRAIT)
    }
    fun variants(): List<List<Variant>> {
        val periods = if (times != null) listOf(Variant.DAY, Variant.NIGHT) else listOf(null)
        val layouts = if (rotate) listOf(Variant.PORTRAIT, Variant.LANDSCAPE) else listOf(null)
        return periods.flatMap { p -> layouts.map { listOfNotNull(Variant.BASE, p, it) } }
    }
    fun activeDelay(now: Long) = delayMs?.takeIf { active(now) }
    fun nextBoundary(now: Long): Long? = when {
        !enabled -> null
        pauseUntil > now -> pauseUntil
        else -> times?.period(now)?.next
    }

    /** Resolve against the entry snapshot, never the last frame sent to the display. */
    fun resolve(base: Profile?, initial: AppColors, layers: List<Variant>): AppColors {
        val source = AppColors(base?.value ?: initial.value, base?.tuning ?: initial.tuning)
        if (changes.isEmpty()) return source
        val fields = buildMap { for (layer in layers) changes[layer]?.let { putAll(it) } }
        if (fields.isEmpty()) return source
        fun get(p: Parameter) = fields[p] ?: source[p]
        val filter = Effect.entries[get(Parameter.FILTER)]
        val amount = when (filter) {
            Effect.NONE -> 100
            Effect.NEGATIVE -> if (Parameter.FILTER !in fields) source.tuning.edits.amount else 100
            else -> get(Parameter.AMOUNT)
        }
        val e = ColorEdits(get(Parameter.WARMTH),get(Parameter.TINT),get(Parameter.HUE),
            get(Parameter.BLUE_LIGHT),get(Parameter.BRIGHTNESS),get(Parameter.BLACK),get(Parameter.WHITE),
            get(Parameter.DIM),filter,amount,
            listOf(get(Parameter.LOW_RED),get(Parameter.LOW_GREEN),get(Parameter.LOW_BLUE)),
            listOf(get(Parameter.HIGH_RED),get(Parameter.HIGH_GREEN),get(Parameter.HIGH_BLUE)))
        return AppColors(get(Parameter.SATURATION), source.tuning.copy(
            levels = listOf(get(Parameter.CONTRAST),get(Parameter.RED),get(Parameter.GREEN),get(Parameter.BLUE)),
            edits = e))
    }
}

data class AppColors(val value: Int, val tuning: Tuning) {
    init { require(value in 0..200) }
    operator fun get(p: Parameter): Int = with(tuning.edits) {
        when (p) {
            Parameter.SATURATION -> value
            Parameter.CONTRAST,Parameter.RED,Parameter.GREEN,Parameter.BLUE ->
                tuning.levels[p.ordinal - Parameter.CONTRAST.ordinal]
            Parameter.WARMTH -> warmth
            Parameter.TINT -> tint
            Parameter.HUE -> hue
            Parameter.BLUE_LIGHT -> blue
            Parameter.BRIGHTNESS -> brightness
            Parameter.BLACK -> black
            Parameter.WHITE -> white
            Parameter.DIM -> dim
            Parameter.FILTER -> effect.ordinal
            Parameter.AMOUNT -> amount
            Parameter.LOW_RED,Parameter.LOW_GREEN,Parameter.LOW_BLUE -> shadows[p.ordinal - Parameter.LOW_RED.ordinal]
            Parameter.HIGH_RED,Parameter.HIGH_GREEN,Parameter.HIGH_BLUE -> highlights[p.ordinal - Parameter.HIGH_RED.ordinal]
        }
    }
}

fun Catalog.setLink(pkg: String, link: Link) = copy(
    links = if (link.empty) links - pkg else links + (pkg to link)
)
