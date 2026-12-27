package app.spectra.system

import android.content.pm.PackageManager
import android.os.Parcel
import android.os.ParcelFileDescriptor
import app.spectra.domain.*
import kotlinx.coroutines.*
import moe.shizuku.server.IShizukuService
import rikka.shizuku.*
import java.io.InputStream

data class Connection(
    val method: Access = Access.DEMO, val uid: Int? = null, val online: Boolean = false,
    val problem: Problem = Problem.NONE, val read: Reading = Reading(),
    val write: Write = Write.UNKNOWN, val busy: Boolean = false, val canRequest: Boolean = false,
    val colors: ColorStatus = ColorStatus()
) {
    val local get() = method == Access.DEMO
    val usable get() = !busy && (local || online && read.problem != Problem.FILTER &&
        (!colors.relative || colors.shellMax != null))
}

interface Transport {
    suspend fun probe(): Connection
    suspend fun read(): Reading
    suspend fun send(value: Int)
    // Called only if a diagnostic read failed. Never reconnect or request access here.
    fun accessIssue(): Problem? = null
}

object Demo : Transport {
    override suspend fun probe() = Connection(write = Write.LOCAL)
    override suspend fun read() = Reading()
    override suspend fun send(value: Int) { require(value in 0..200) }
}

private const val SERVICE = "SurfaceFlinger"
private const val TOKEN = "android.ui.ISurfaceComposer"
private const val SATURATION = 1022
private val dumpArgs = arrayOf("/system/bin/dumpsys", SERVICE)
private fun writeArgs(value: Int): Array<String> {
    require(value in 0..200)
    return arrayOf("/system/bin/service", "call", SERVICE, "$SATURATION", "f", (value / 100f).toString())
}

/** Drain both pipes concurrently. Do not retain other apps' layer names or save dumps. */
private fun InputStream.collectOutput(matrixOnly: Boolean, report: Boolean = false): String = bufferedReader().useLines { lines ->
    buildString {
        var size = 0
        lines.forEach { line ->
            size += line.length
            check(size < 8 * 1024 * 1024)
            if (report) {
                check(length + line.length < 1_048_576)
                appendLine(line)
            } else if ((!matrixOnly || line.contains("colorTransformMatrix")) && length < 8192) appendLine(line.take(8192))
        }
    }
}

internal fun verifyReply(text: String) {
    val reply = text.substringAfter("Result: Parcel(", "missing").substringBefore(')').trim()
    check(text.contains("Result: Parcel(") && text.trimEnd().endsWith(")"))
    check(reply == "NULL" || reply == "" || reply == "00000000 00000000" || reply.matches(Regex("0+(?:\\s+0+)*\\s*'\\.*'")))
}

internal fun checkedOutput(args: Array<String>, exit: Int, out: String, err: String): String {
    // Android's default help handler can print a valid command list and return -1 (255).
    // A usage page is evidence of an interface only. Every write still needs a successful exit.
    if (args.contentEquals(ColorRequest.Help.args)) {
        return (out + "\n" + err).lineSequence().map { it.trim() }
            .filter { it.startsWith("set-saturation ") || it.startsWith("set-layer-saturation ") }
            .joinToString("\n")
    }
    check(exit == 0 && err.isBlank())
    return out
}

private suspend fun remote(args: Array<String>, matrix: Boolean): String = coroutineScope {
    val remote = IShizukuService.Stub.asInterface(Shizuku.getBinder()).newProcess(args, null, null)
    try {
        remote.outputStream.close()
        val output = async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream)
            .collectOutput(matrix,args.last() == "color_display") }
        val errors = async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream).collectOutput(false) }
        check(remote.waitForTimeout(5, "SECONDS"))
        checkedOutput(args,remote.exitValue(),output.await(),errors.await())
    } finally { runCatching { remote.destroy() } }
}

open class ShizukuAccess(private val systemOnly: Boolean = false) : Transport, ColorPort {
    private var identity: Int? = null
    private fun authorized() = Shizuku.pingBinder() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    private fun service() = runCatching {
        SystemServiceHelper.getSystemService(SERVICE)?.takeIf { it.pingBinder() && it.interfaceDescriptor == TOKEN }
    }.getOrNull()
    override suspend fun probe(): Connection {
        val initial = Connection(if (systemOnly) Access.SYSTEM else Access.SHIZUKU)
        if (!Shizuku.pingBinder()) return initial.copy(problem = Problem.NO_SERVICE)
        if (!authorized()) return initial.copy(problem = Problem.PERMISSION, canRequest = true)
        val uid = Shizuku.getUid()
        identity = uid
        if (systemOnly && uid != 1000) return initial.copy(uid = uid, problem = Problem.WRONG_UID)
        val c = initial.copy(method = if (uid == 1000) Access.SYSTEM else Access.SHIZUKU, uid = uid)
        val raw = service()
        val status = read()
        if (raw == null && status.value == null && status.problem != Problem.FILTER) {
            val check = safely { remote(arrayOf("/system/bin/service", "check", SERVICE), false) }
            if (check?.contains("SurfaceFlinger: found") != true) return c.copy(problem = Problem.NO_COMPOSITOR)
        }
        return c.copy(online = true, read = status)
    }
    private fun guard() = check(authorized() && Shizuku.getUid() == identity)
    override fun accessIssue(): Problem? = when {
        !Shizuku.pingBinder() -> Problem.NO_SERVICE
        !authorized() -> Problem.PERMISSION
        Shizuku.getUid() != identity -> Problem.LOST
        else -> null
    }
    override suspend fun read(): Reading {
        guard()
        return safely { MatrixReader.read(remote(dumpArgs, true)) } ?: Reading()
    }
    override suspend fun query(request: ColorRequest): String {
        guard()
        return remote(request.args,request == ColorRequest.Screen)
    }
    override suspend fun send(value: Int) {
        require(value in 0..200)
        surface(SATURATION,writeArgs(value)) { writeFloat(value/100f) }
    }
    override suspend fun matrix(values: List<Float>) {
        surface(1015,matrixArgs(values)) {
            writeInt(1)
            for (c in 0..3) for (r in 0..3) writeFloat(values[4*r+c])
        }
    }
    private suspend fun surface(code: Int, fallback: Array<String>, payload: Parcel.() -> Unit) {
        guard()
        val raw = service()
        if (raw == null) {
            verifyReply(remote(fallback, false))
            return
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(TOKEN)
            data.payload()
            check(ShizukuBinderWrapper(raw).transact(code, data, reply, 0))
            if (reply.dataAvail() >= 4) reply.readException()
        } finally { reply.recycle(); data.recycle() }
    }
}
class SystemAccess : ShizukuAccess(true)

internal suspend fun <T> safely(block: suspend () -> T): T? = try { block() }
catch (e: CancellationException) { throw e }
catch (_: Exception) { null }

/** Only closed operations, with validated numeric values and package identifiers. */
class RootAccess : Transport, ColorPort {
    private suspend fun call(args: Array<String>, matrix: Boolean = false): String = coroutineScope {
        require(args.all { it.matches(Regex("[a-zA-Z0-9_./:+-]+")) })
        val command = "test \"$(/system/bin/id -u)\" = 0 && exec " + args.joinToString(" ")
        val process = ProcessBuilder("su", "-c", command).start()
        try {
            process.outputStream.close()
            val out = async(Dispatchers.IO) { process.inputStream.collectOutput(matrix,args.last()=="color_display") }
            val err = async(Dispatchers.IO) { process.errorStream.collectOutput(false) }
            check(withTimeoutOrNull(12_000) {
                while (runCatching { process.exitValue() }.isFailure) delay(30)
                true
            } == true)
            checkedOutput(args,process.exitValue(),out.await(),err.await())
        } finally { process.destroy() }
    }
    override suspend fun probe(): Connection {
        val c = Connection(Access.ROOT)
        val uid = safely { call(arrayOf("/system/bin/id", "-u")).trim().toInt() }
        if (uid != 0) return c.copy(problem = Problem.NO_SU)
        val result = safely { call(arrayOf("/system/bin/service", "check", SERVICE)) }
        if (result?.contains("SurfaceFlinger: found") != true) return c.copy(uid = uid, problem = Problem.NO_COMPOSITOR)
        return c.copy(uid = uid, online = true, read = read())
    }
    override suspend fun read() = safely { MatrixReader.read(call(dumpArgs, true)) } ?: Reading()
    override suspend fun send(value: Int) = verifyReply(call(writeArgs(value)))
    override suspend fun query(request: ColorRequest) = call(request.args,request == ColorRequest.Screen)
    override suspend fun matrix(values: List<Float>) = verifyReply(call(matrixArgs(values)))
}
