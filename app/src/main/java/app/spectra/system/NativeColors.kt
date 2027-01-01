package app.spectra.system

import app.spectra.domain.Composition

/** Panel settings are offered only if the device supplies the key and a recognized value. */
enum class DisplaySetting(val key: String, val max: Int, val panel: Boolean = false) {
    DIM("reduce_bright_colors_activated",1),
    LEVEL("reduce_bright_colors_level",100),
    INVERSION("accessibility_display_inversion_enabled",1),
    VIVIDNESS("vividness_intensity",2,true),
    ADAPTIVE("ead_enabled",1,true),
    COMFORT("blue_light_filter",1,true);

    fun arguments(user: Int, write: Boolean, value: Int?): Array<String> {
        require(user >= 0 && (value == null || (write && value in 0..max)))
        val verb = when {
            !write -> "get"
            value == null -> "delete"
            else -> "put"
        }
        require(!panel || !write || value != null)
        val fields = arrayOf("/system/bin/settings","--user",user.toString(),verb,
            if (panel) "system" else "secure",key)
        return if (value == null) fields else fields + value.toString()
    }
}

/** A missing key and an explicit zero are different states when restoring settings. */
data class NativeColors(val dim: Int?, val level: Int?, val inversion: Int?,
                        val vivid: Int? = null, val adaptive: Int? = null, val comfort: Int? = null) {
    init {
        require(dim == null || dim in 0..1)
        require(inversion == null || inversion in 0..1)
        require(level == null || level in 0..100)
        require(vivid == null || vivid in 0..2)
        require(adaptive == null || adaptive in 0..1)
        require(comfort == null || comfort in 0..1)
    }
    val inverted get() = inversion == 1
    val enabled get() = dim == 1
    operator fun get(setting: DisplaySetting): Int? = when(setting) {
        DisplaySetting.DIM -> dim
        DisplaySetting.LEVEL -> level
        DisplaySetting.INVERSION -> inversion
        DisplaySetting.VIVIDNESS -> vivid
        DisplaySetting.ADAPTIVE -> adaptive
        DisplaySetting.COMFORT -> comfort
    }
}

data class NativeTrial(val previous: NativeColors, val test: NativeColors, val base: Composition,
                       val access: RecoveryAccess? = null,val hybrid:Boolean = false)
