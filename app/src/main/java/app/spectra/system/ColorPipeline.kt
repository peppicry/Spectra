package app.spectra.system

import app.spectra.domain.*
import kotlinx.coroutines.delay

sealed class ColorRequest(private vararg val tokens: String) {
    val args get() = arrayOf(*tokens)
    object Screen : ColorRequest("/system/bin/dumpsys","SurfaceFlinger")
    object Report : ColorRequest("/system/bin/dumpsys","color_display")
    object Help : ColorRequest("/system/bin/cmd","color_display","help")
    object Mode : ColorRequest("/system/bin/getprop","persist.sys.sf.native_mode")
    class Setting(user: Int, val key: DisplaySetting, val write: Boolean = false, val value: Int? = null) :
        ColorRequest(*key.arguments(user,write,value))
    class Coefficients(linear: Boolean) : ColorRequest("/system/bin/cmd","overlay","lookup","android",
        "android:array/config_reduceBrightColorsCoefficients" + if (linear) "" else "Nonlinear")
    class Relative(val percent: Int) : ColorRequest("/system/bin/cmd","color_display","set-saturation",percent.toString()) {
        init { require(percent in 0..100) }
    }
    class Layer(val pkg: String, val percent: Int) : ColorRequest("/system/bin/cmd","color_display","set-layer-saturation",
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
    val native: NativeColors? = null,
    val base: DisplayBase? = null
) {
    fun readable(tuning: Tuning) = tuning.readable(base ?: DisplayBase(100,1f))
    fun snap(value: Int) = shellMax?.let { RelativeSaturation.snap(value,it) } ?: value
    fun step(value: Int, direction: Int) = shellMax?.let { RelativeSaturation.step(value,it,direction) }
        ?: (value+direction).coerceIn(0,200)
}

/** Effective route for a single unfinished operation. This is never an access grant. */
data class RecoveryAccess(val method: Access, val uid: Int) {
    init { require(method != Access.AUTO && method != Access.DEMO && uid >= 0) }
    fun matches(link: Connection) = link.online && method == link.method && uid == link.uid
    companion object {
        fun from(link: Connection): RecoveryAccess? {
            if (!link.online || link.local || link.method == Access.AUTO) return null
            return link.uid?.takeIf { it >= 0 }?.let { RecoveryAccess(link.method, it) }
        }
    }
}

/** Only these exact states can belong to a two-step write or a live trial. */
data class DisplayChange(val original: Composition, val start: Composition, val target: Composition,
                         val access: RecoveryAccess? = null) {
    init {
        require(listOf(original,start,target).all { it.percent == 100 && !it.androidInversion &&
            it.base.dim == original.base.dim })
        require(start.base == original.base)
    }
    val intermediate get() = start.copy(tuning=target.tuning)
    fun identify(raw: List<Double>?) = listOf(original,start,intermediate,target).firstOrNull { it.matches(raw) }
}

interface ColorStore {
    var pendingChange: DisplayChange?
    var pendingNative: NativeTrial?
        get() = null
        set(value) { require(value == null) }
    var owned: Composition?
    var trialBase: Tuning?
    val hasPending get() = pendingChange != null || pendingNative != null || trialBase != null
    val recoveryAccess get() = pendingChange?.access ?: pendingNative?.access
    fun approved(tuning: Tuning): Boolean
    fun approve(tuning: Tuning)

    fun finishTrial() {
        trialBase = null
        if (owned?.modified == false) owned = null
        pendingChange = null
    }
}

class ColorFailure(val reason: Problem) : Exception()

/** All calls are serialized by DisplayController, including reads during automation. */
class ColorPipeline(private val device: Transport, private val port: ColorPort,
                    private val journal: ColorStore, private val user: Int,
                    private val auxiliary: (suspend (Connection,Transport) -> ShellColors?)? = null) : Transport {
    var status = ColorStatus()
        private set
    private var shell = false
    private var recoverySettings: ShellColors? = null
    private suspend fun settingQuery(request: ColorRequest.Setting): String =
        recoverySettings?.query(request) ?: port.query(request)
    private var access: RecoveryAccess? = null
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
    override suspend fun probe() = probe(readOnly = false)

    suspend fun probe(readOnly: Boolean): Connection {
        val link = device.probe()
        if (!link.online) return link
        access = RecoveryAccess.from(link)
        if (journal.recoveryAccess?.matches(link) == false)
            return link.copy(recoveryPending = true, problem = Problem.WRONG_UID)
        shell = link.uid == 2000
        if (journal.pendingNative?.hybrid == true) {
            // Only a previously recorded trial may use the old route, and only for rollback.
            if (readOnly) return link.copy(recoveryPending = true)
            if (link.uid != 1000) return link.copy(recoveryPending = true, problem = Problem.WRONG_UID)
            recoverySettings = auxiliary?.invoke(link, device)
                ?: return link.copy(recoveryPending = true, problem = Problem.WRONG_UID)
            try {
                safely { endNative(false) }
            } finally {
                recoverySettings = null
                native = null
            }
            if (journal.pendingNative != null)
                return link.copy(recoveryPending = true, problem = Problem.MISMATCH)
        } else if (shell && !readOnly) {
            native = safely { nativeState() }
            if (journal.pendingNative != null && native != null) safely { endNative(false) }
        }
        val help = safely { port.query(ColorRequest.Help) }.orEmpty()
        relativeAvailable = help.contains("set-saturation ")
        layersAvailable = help.contains("set-layer-saturation ")
        val read = observe(inspecting = readOnly)
        return link.copy(read = read, colors = status)
    }

    private fun update(config: Composition?, info: TintReport?) {
        current = config
        status = ColorStatus(
            base = config?.base,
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
        val pending = journal.pendingChange
        val saved = pending?.identify(raw) ?: journal.owned
        if (saved != null && gain == saved.base.dim &&
            info?.confirms(saved,raw) == true && (!saved.androidInversion || native?.inverted == true)) {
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
        if (!inspecting && pending == null && saved != null && clean != null && !saved.matches(raw)) {
            journal.owned = null
            journal.trialBase = null
        }
        update(clean,info)
        if (raw == null) return simple
        if (clean == null && (info?.active == true || saved != null || pending != null || shell)) {
            return Reading(problem = Problem.FILTER)
        }
        return if (clean != null) Reading(clean.factor,Problem.NONE) else simple
    }

    override suspend fun read() = observe(inspecting=false)

    override suspend fun accessIssue() = device.accessIssue()
    override suspend fun focusReport() = device.focusReport()
    override suspend fun hdrPresent() = device.hdrPresent()

    // A diagnostic read must never recover a pending trial or edit the recovery journal.
    suspend fun inspect() = observe(inspecting=true)

    private suspend fun observe(inspecting: Boolean): Reading {
        if (shell && inspecting) native = safely { nativeState() }
        val info = report()
        val gain = dim(info)
        val text = safely { port.query(ColorRequest.Screen) }.orEmpty()
        return parse(text,info,gain,inspecting)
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
        val raw = settingQuery(ColorRequest.Setting(user,key)).trim()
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
            settingQuery(ColorRequest.Setting(user,key,true,to[key]))
        }
    }

    private suspend fun verifyNative(target: NativeColors, reference: Composition,
                                     checkLegibility: Boolean = false): Reading {
        val found = nativeState()
        native = found
        if (found != target) throw ColorFailure(Problem.MISMATCH)
        repeat(5) {
            delay(if (it == 0) 180 else 360)
            val info = report()
            val gain = dim(info)
            if (gain != null && info != null && (info.strength != -1) == target.enabled) {
                val next = reference.copy(base=reference.base.copy(dim=gain),androidInversion=target.inverted)
                val raw = MatrixReader.raw(port.query(ColorRequest.Screen))
                if (info.confirms(next,raw)) {
                    if (checkLegibility && !next.readable()) throw ColorFailure(Problem.UNSAFE)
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
        if (target.enabled && (!before.enabled || target.level != before.level || target.inverted != before.inverted)) {
            val strength = target.level ?: report()?.strength?.takeIf { it >= 0 }
            if (strength != null) {
                val gain = dim(TintReport(false,strength,emptyMap())) ?: throw ColorFailure(Problem.UNREADABLE)
                if (!reference.copy(base=reference.base.copy(dim=gain),androidInversion=target.inverted).readable())
                    throw ColorFailure(Problem.UNSAFE)
            }
        }
        journal.pendingNative = NativeTrial(before,target,reference, requireNotNull(access))
        try {
            changeSettings(before,target)
            // The service's effective dim strength can differ from the stored slider position.
            return verifyNative(target,reference,checkLegibility = true)
        } catch (e: Exception) {
            safely { endNative(false) }
            throw e
        }
    }

    suspend fun endNative(keep: Boolean): Reading {
        val trial = journal.pendingNative ?: throw ColorFailure(Problem.EXTERNAL)
        val correctRoute = if (trial.hybrid) !keep && recoverySettings != null else shell && recoverySettings == null
        if (!correctRoute || trial.access != null && trial.access != access) throw ColorFailure(Problem.DENIED)
        val currentKeys = nativeState()
        val conflict = DisplaySetting.entries.any {
            currentKeys[it] != trial.test[it] && currentKeys[it] != trial.previous[it]
        }
        if (!keep || conflict) changeSettings(trial.test,trial.previous,restoring=true)
        if (conflict) {
            // Preserve a setting edited elsewhere. Roll back the other fields from this trial.
            val after = nativeState()
            native = after
            if (DisplaySetting.entries.any { key ->
                    trial.test[key] != trial.previous[key] && (after[key] == trial.test[key] ||
                        key.panel && after[key] == null)
                }) throw ColorFailure(Problem.MISMATCH)
            journal.pendingNative = null
            throw ColorFailure(Problem.EXTERNAL)
        }
        val verified = verifyNative(if (keep) trial.test else trial.previous,trial.base,checkLegibility = keep)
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

    fun beginChange(tuning: Tuning, value: Int, trial: Boolean = false) {
        val start = current ?: throw ColorFailure(Problem.FILTER)
        if (!status.matrix) throw ColorFailure(Problem.NEEDS_MATRIX)
        val prior = journal.pendingChange
        if (journal.pendingNative != null || prior != null && !trial) throw ColorFailure(Problem.EXTERNAL)
        val target = start.copy(tuning=tuning,base=start.base.copy(saturation=value))
        if (!tuning.neutral && (!start.copy(tuning=tuning).readable() || !target.readable()))
            throw ColorFailure(Problem.UNSAFE)
        journal.pendingChange = DisplayChange(prior?.original ?: start,start,target,requireNotNull(access))
    }

    /** Restore only an observed step of our own operation. Never copy a foreign matrix. */
    suspend fun rollback(): Reading {
        val change = journal.pendingChange ?: throw ColorFailure(Problem.EXTERNAL)
        if (change.access != null && change.access != access) throw ColorFailure(Problem.WRONG_UID)
        val baseline = change.original
        val read = read()
        val observed = current ?: throw ColorFailure(Problem.UNREADABLE)
        if (read.value == null || !status.matrix) throw ColorFailure(Problem.NEEDS_MATRIX)
        if (observed !in listOf(change.start,change.target,change.intermediate,baseline)) {
            // A new, identifiable OS baseline supersedes a stale display change (e.g. reboot).
            if (!observed.modified) {
                journal.owned = null
                journal.finishTrial()
            }
            throw ColorFailure(Problem.EXTERNAL)
        }
        if (observed.base.saturation != baseline.base.saturation) {
            val intermediate = observed.copy(base=baseline.base)
            transition(observed,intermediate) { device.send(baseline.base.saturation) }
        }
        setTuning(baseline.tuning,restoring=true)
        val verified = read()
        if (verified.value != baseline.factor || current != baseline) throw ColorFailure(Problem.MISMATCH)
        journal.owned = baseline.takeIf { it.modified }
        journal.finishTrial()
        return verified
    }

    suspend fun setTuning(tuning: Tuning, restoring: Boolean = false) {
        val old = current ?: throw ColorFailure(Problem.FILTER)
        if (!restoring && !tuning.readable(old.base)) throw ColorFailure(Problem.UNSAFE)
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
        } else if (old != null && (!old.tuning.neutral || journal.pendingChange != null)) {
            val next = old.copy(base = old.base.copy(saturation = value))
            if (!next.tuning.neutral && !next.readable()) throw ColorFailure(Problem.UNSAFE)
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
