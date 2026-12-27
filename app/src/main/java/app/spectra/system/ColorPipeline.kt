package app.spectra.system

import app.spectra.domain.*
import kotlinx.coroutines.delay

sealed class ColorRequest(private vararg val tokens: String) {
    val args get() = arrayOf(*tokens)
    object Screen : ColorRequest("/system/bin/dumpsys","SurfaceFlinger")
    object Report : ColorRequest("/system/bin/dumpsys","color_display")
    object Help : ColorRequest("/system/bin/cmd","color_display","help")
    object Mode : ColorRequest("/system/bin/getprop","persist.sys.sf.native_mode")
    class Setting(user: Int, key: DisplaySetting, write: Boolean = false, value: Int? = null) :
        ColorRequest(*key.arguments(user,write,value))
    class Coefficients(linear: Boolean) : ColorRequest("/system/bin/cmd","overlay","lookup","android",
        "android:array/config_reduceBrightColorsCoefficients" + if (linear) "" else "Nonlinear")
    class Relative(percent: Int) : ColorRequest("/system/bin/cmd","color_display","set-saturation",percent.toString()) {
        init { require(percent in 0..100) }
    }
    class Layer(pkg: String, percent: Int) : ColorRequest("/system/bin/cmd","color_display","set-layer-saturation",
        percent.toString(),TintReport.OWNER,pkg) {
        init { require(percent in 0..100 && pkg.length <= 255 && TintReport.packageName.matches(pkg)) }
    }
}

interface ColorPort {
    suspend fun query(request: ColorRequest): String
    suspend fun matrix(values: List<Float>)
}

internal fun matrixArgs(values: List<Float>): Array<String> {
    require(values.size == 16 && values.all { it.isFinite() && it in -8f..8f })
    require(values.takeLast(4) == listOf(0f,0f,0f,1f))
    return buildList {
        addAll(listOf("/system/bin/service","call","SurfaceFlinger","1015","i32","1"))
        for (c in 0..3) for (r in 0..3) {
            add("f")
            add(values[r*4+c].toString())
        }
    }.toTypedArray()
}

data class ColorStatus(
    val tuning: Tuning = Tuning(),
    val matrix: Boolean = false,
    val relative: Boolean = false,
    val shellMax: Int? = null,
    val percent: Int = 100,
    val perApp: Boolean = false,
    val layers: Map<String,Int> = emptyMap(),
    val native: NativeColors? = null
) {
    fun snap(value: Int) = shellMax?.let { RelativeSaturation.snap(value,it) } ?: value
    fun step(value: Int, direction: Int) = shellMax?.let { RelativeSaturation.step(value,it,direction) }
        ?: (value+direction).coerceIn(0,200)
}

interface ColorStore {
    var pendingNative: NativeTrial?
        get() = null
        set(value) { require(value == null) }
    var owned: Composition?
    var trialBase: Tuning?
    fun approved(tuning: Tuning): Boolean
    fun approve(tuning: Tuning)

    fun finishTrial() {
        trialBase = null
        if (owned?.modified == false) owned = null
    }
}

class ColorFailure(val reason: Problem) : Exception()

/** All calls are serialized by DisplayController, including reads during automation. */
class ColorPipeline(private val device: Transport, private val port: ColorPort,
                    private val journal: ColorStore, private val user: Int) : Transport {
    var status = ColorStatus()
        private set
    private var shell = false
    private var relativeAvailable = false
    private var layersAvailable = false
    private var current: Composition? = null
    private var native: NativeColors? = null
    private var cachedCoefficients: Pair<Boolean,List<Float>>? = null

    private suspend fun report() = safely {
        TintReport.parse(port.query(ColorRequest.Report), user)
    }
    private suspend fun dim(info: TintReport?): Float? = safely {
        val strength = info?.strength ?: return@safely null
        if (strength == -1) return@safely 1f
        val mode = port.query(ColorRequest.Mode).trim()
        val linear = mode.isNotEmpty() && mode != "0"
        val values = cachedCoefficients?.takeIf { it.first == linear }?.second ?:
            port.query(ColorRequest.Coefficients(linear)).trim().split(Regex("\\s+")).map { it.toFloat() }
                .also { cachedCoefficients = linear to it }
        dimFactor(strength,values)
    }
    override suspend fun probe(): Connection {
        val link = device.probe()
        if (!link.online) return link
        shell = link.uid == 2000
        if (shell) native = safely { nativeState() }
        if (shell && journal.pendingNative != null && native != null) {
            safely { endNative(false) }
        }
        val help = safely { port.query(ColorRequest.Help) }.orEmpty()
        relativeAvailable = help.contains("set-saturation ")
        layersAvailable = help.contains("set-layer-saturation ")
        val read = read()
        return link.copy(read = read, colors = status)
    }

    private fun update(config: Composition?, info: TintReport?) {
        current = config
        status = ColorStatus(
            tuning = config?.tuning ?: Tuning(),
            matrix = !shell && config != null && config.percent == 100 && !config.androidInversion,
            relative = shell || config?.percent?.let { it < 100 } == true,
            shellMax = config?.base?.saturation?.takeIf {
                (shell || config.percent < 100) && relativeAvailable && config.tuning.neutral
            },
            percent = config?.percent ?: 100,
            perApp = layersAvailable && info != null,
            layers = info?.layers.orEmpty(),
            native = native?.takeIf { shell && config?.tuning?.neutral == true && info?.strength != null }
        )
    }

    private fun parse(text: String, info: TintReport?, gain: Float?, inspecting: Boolean = false): Reading {
        val raw = MatrixReader.raw(text)
        val saved = journal.owned
        if (saved != null && saved.matches(raw) && gain == saved.base.dim &&
            info?.active == (saved.percent < 100) && (!saved.androidInversion || native?.inverted == true)) {
            update(saved,info)
            return Reading(saved.factor,Problem.NONE)
        }
        val simple = MatrixReader.read(text)
        val clean = when {
            gain == null || info?.active != false || raw == null -> null
            native?.inverted == true -> current?.takeIf { it.androidInversion && it.percent == 100 &&
                it.base.dim == gain && it.matches(raw) } ?: (0..200).asSequence().map {
                Composition(DisplayBase(it,gain),androidInversion=true)
            }.filter { it.matches(raw) }.singleOrNull()
            simple.value != null -> Composition(DisplayBase(simple.value,gain)).takeIf { it.matches(raw) }
            else -> null
        }
        // Never reconstruct the OS matrix by copying the composite readback.
        if (!inspecting && saved != null && clean != null && !saved.matches(raw)) {
            journal.owned = null
            journal.trialBase = null
        }
        update(clean,info)
        if (clean == null && (info?.active == true || saved != null || shell)) {
            return Reading(problem = Problem.FILTER)
        }
        return if (clean != null) Reading(clean.factor,Problem.NONE) else simple
    }

    override suspend fun read(): Reading {
        val info = report()
        val gain = dim(info)
        val text = safely { port.query(ColorRequest.Screen) }.orEmpty()
        return parse(text,info,gain)
    }

    // A diagnostic read must never recover a pending trial or edit the recovery journal.
    override fun accessIssue() = device.accessIssue()

    suspend fun inspect(): Reading {
        if (shell) native = safely { nativeState() }
        val info = report()
        val gain = dim(info)
        return parse(port.query(ColorRequest.Screen),info,gain,inspecting=true)
    }

    private suspend fun verify(target: Composition): Boolean {
        // Android can animate a native saturation change for several seconds.
        repeat(if (shell || status.relative) 20 else 10) { i ->
            delay(if (i == 0) 85 else if (i < 6) 110 else 220)
            if (target.matches(MatrixReader.raw(port.query(ColorRequest.Screen)))) return true
        }
        return false
    }

    private suspend fun setting(key: DisplaySetting): Int? {
        val raw = port.query(ColorRequest.Setting(user,key)).trim()
        if (raw == "null") return null
        return raw.toIntOrNull()?.takeIf { it in 0..key.max } ?: throw ColorFailure(Problem.UNREADABLE)
    }

    private suspend fun nativeState() = NativeColors(setting(DisplaySetting.DIM),
        setting(DisplaySetting.LEVEL),setting(DisplaySetting.INVERSION),
        safely { setting(DisplaySetting.VIVIDNESS) }, safely { setting(DisplaySetting.ADAPTIVE) },
        safely { setting(DisplaySetting.COMFORT) })

    private suspend fun changeSettings(from: NativeColors, to: NativeColors, restoring: Boolean = false) {
        // Set intensity before enabling. Disable before restoring a stored intensity.
        val order = DisplaySetting.entries.sortedBy { if (to.enabled && it == DisplaySetting.LEVEL) -1 else it.ordinal }
        for (key in order) {
            if (from[key] == to[key]) continue
            if (key.panel && (from[key] == null || to[key] == null)) throw ColorFailure(Problem.DENIED)
            val actual = setting(key)
            if (actual == to[key]) continue
            if (actual != from[key]) {
                if (restoring) continue
                throw ColorFailure(Problem.EXTERNAL)
            }
            port.query(ColorRequest.Setting(user,key,true,to[key]))
        }
    }

    private suspend fun verifyNative(target: NativeColors, reference: Composition): Reading {
        val found = nativeState()
        native = found
        if (found != target) throw ColorFailure(Problem.MISMATCH)
        repeat(5) {
            delay(if (it == 0) 180 else 360)
            val info = report()
            val gain = dim(info)
            if (gain != null && info?.active == (reference.percent < 100) &&
                (info.strength != -1) == target.enabled) {
                val next = reference.copy(base=reference.base.copy(dim=gain),androidInversion=target.inverted)
                if (next.matches(MatrixReader.raw(port.query(ColorRequest.Screen)))) {
                    journal.owned = next.takeIf { it.modified }
                    update(next,info)
                    return Reading(next.factor,Problem.NONE)
                }
            }
        }
        throw ColorFailure(Problem.MISMATCH)
    }

    suspend fun previewNative(target: NativeColors): Reading {
        val before = status.native ?: throw ColorFailure(Problem.DENIED)
        val reference = current ?: throw ColorFailure(Problem.FILTER)
        if (!shell || journal.pendingNative != null || before == target ||
            DisplaySetting.entries.any { it.panel && (target[it] == null) != (before[it] == null) } ||
            nativeState() != before || !reference.matches(MatrixReader.raw(port.query(ColorRequest.Screen))))
            throw ColorFailure(Problem.EXTERNAL)
        journal.pendingNative = NativeTrial(before,target,reference)
        try {
            changeSettings(before,target)
            return verifyNative(target,reference)
        } catch (e: Exception) {
            safely { endNative(false) }
            throw e
        }
    }

    suspend fun endNative(keep: Boolean): Reading {
        val trial = journal.pendingNative ?: throw ColorFailure(Problem.EXTERNAL)
        if (!shell) throw ColorFailure(Problem.DENIED)
        val currentKeys = nativeState()
        val conflict = DisplaySetting.entries.any {
            currentKeys[it] != trial.test[it] && currentKeys[it] != trial.previous[it]
        }
        if (!keep || conflict) changeSettings(trial.test,trial.previous,restoring=true)
        if (conflict) {
            // Preserve a setting edited elsewhere. Roll back the other fields from this trial.
            native = nativeState()
            journal.pendingNative = null
            throw ColorFailure(Problem.EXTERNAL)
        }
        val verified = verifyNative(if (keep) trial.test else trial.previous,trial.base)
        journal.pendingNative = null
        return verified
    }

    suspend fun setLayer(pkg: String, percent: Int) {
        if (!status.perApp) throw ColorFailure(Problem.DENIED)
        val request = ColorRequest.Layer(pkg,percent)
        val before = report() ?: throw ColorFailure(Problem.UNREADABLE)
        if (before.layers[pkg] != status.layers[pkg]) {
            status = status.copy(layers = before.layers)
            throw ColorFailure(Problem.EXTERNAL)
        }
        port.query(request)
        val after = report() ?: throw ColorFailure(Problem.UNREADABLE)
        status = status.copy(layers = after.layers)
        if ((after.layers[pkg] ?: 100) != percent) throw ColorFailure(Problem.MISMATCH)
    }

    suspend fun setTuning(tuning: Tuning) {
        if (!tuning.readable()) throw ColorFailure(Problem.UNSAFE)
        val old = current ?: throw ColorFailure(Problem.FILTER)
        if (!status.matrix) throw ColorFailure(Problem.NEEDS_MATRIX)
        if (old.tuning == tuning) return
        val next = old.copy(tuning = tuning)
        transition(old,next) { port.matrix(tuning.affine(old.base.dim)) }
    }

    override suspend fun send(value: Int) {
        require(value in 0..200)
        val old = current
        if (status.relative) {
            val max = status.shellMax ?: throw ColorFailure(Problem.FILTER)
            if (value > max || old == null) throw ColorFailure(Problem.SHELL_RANGE)
            val requested = RelativeSaturation.percent(value,max)
            val next = old.copy(percent = requested)
            transition(old,next) { port.query(ColorRequest.Relative(requested)) }
        } else if (old != null && !old.tuning.neutral) {
            val next = old.copy(base = old.base.copy(saturation = value))
            transition(old,next) { device.send(value) }
        } else device.send(value)
    }

    private suspend fun transition(old: Composition, next: Composition, write: suspend () -> Unit) {
        if (!old.matches(MatrixReader.raw(port.query(ColorRequest.Screen)))) throw ColorFailure(Problem.EXTERNAL)
        // A temporary reset is still our write. Preserve that fact until the timer or
        // confirmation finishes, so a reconnect can restore the previous custom colors.
        val receipt = next.takeIf { it.modified || journal.trialBase != null }
        if (receipt != null) journal.owned = receipt
        try {
            write()
            if (!verify(next)) throw ColorFailure(Problem.MISMATCH)
            journal.owned = receipt
            current = next
        } catch (e: Exception) {
            // A lost response does not imply a failed write. Keep a recoverable record.
            val raw = safely { MatrixReader.raw(port.query(ColorRequest.Screen)) }
            if (old.matches(raw)) journal.owned = old.takeIf { it.modified }
            throw e
        }
    }
}
