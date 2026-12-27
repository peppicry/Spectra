package app.spectra.system

import app.spectra.domain.*
import kotlinx.coroutines.delay

sealed class ColorRequest(private vararg val tokens: String) {
    val args get() = arrayOf(*tokens)
    object Screen : ColorRequest("/system/bin/dumpsys","SurfaceFlinger")
    object Report : ColorRequest("/system/bin/dumpsys","color_display")
    object Help : ColorRequest("/system/bin/cmd","color_display","help")
    object Mode : ColorRequest("/system/bin/getprop","persist.sys.sf.native_mode")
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
    val layers: Map<String,Int> = emptyMap()
) {
    fun snap(value: Int) = shellMax?.let { RelativeSaturation.snap(value,it) } ?: value
    fun step(value: Int, direction: Int) = shellMax?.let { RelativeSaturation.step(value,it,direction) }
        ?: (value+direction).coerceIn(0,200)
}

interface ColorStore {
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
            matrix = !shell && config != null && config.percent == 100,
            relative = shell || config?.percent?.let { it < 100 } == true,
            shellMax = config?.base?.saturation?.takeIf {
                (shell || config.percent < 100) && relativeAvailable && config.tuning.neutral
            },
            percent = config?.percent ?: 100,
            perApp = layersAvailable && info != null,
            layers = info?.layers.orEmpty()
        )
    }

    private fun parse(text: String, info: TintReport?, gain: Float?): Reading {
        val raw = MatrixReader.raw(text)
        val saved = journal.owned
        if (saved != null && saved.matches(raw) && gain == saved.base.dim &&
            info?.active == (saved.percent < 100)) {
            update(saved,info)
            return Reading(saved.factor,Problem.NONE)
        }
        val simple = MatrixReader.read(text)
        val clean = if (gain != null && info?.active == false && simple.value != null)
            Composition(DisplayBase(simple.value,gain)).takeIf { it.matches(raw) } else null
        // Never reconstruct the OS matrix by copying the composite readback.
        if (saved != null && clean != null && !saved.matches(raw)) {
            journal.owned = null
            journal.trialBase = null
        }
        update(clean,info)
        if (clean == null && (info?.active == true || saved != null || shell)) {
            return Reading(problem = Problem.FILTER)
        }
        return simple
    }

    override suspend fun read(): Reading {
        val info = report()
        val gain = dim(info)
        val text = safely { port.query(ColorRequest.Screen) }.orEmpty()
        return parse(text,info,gain)
    }

    private suspend fun verify(target: Composition): Boolean {
        repeat(10) { i ->
            delay(if (i == 0) 85 else 110)
            if (target.matches(MatrixReader.raw(port.query(ColorRequest.Screen)))) return true
        }
        return false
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
