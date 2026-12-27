package app.spectra.system

import android.content.pm.PackageManager
import android.os.Parcel
import android.os.ParcelFileDescriptor
import app.spectra.domain.*
import kotlinx.coroutines.*
import moe.shizuku.server.IShizukuService
import rikka.shizuku.*
import java.io.InputStream
import java.io.IOException
import kotlin.coroutines.EmptyCoroutineContext

data class Connection(
    val method: Access = Access.DEMO, val uid: Int? = null, val online: Boolean = false,
    val problem: Problem = Problem.NONE, val read: Reading = Reading(),
    val write: Write = Write.UNKNOWN, val busy: Boolean = false, val canRequest: Boolean = false,
    val colors: ColorStatus = ColorStatus(), val recoveryPending: Boolean = false
) {
    val local get() = method == Access.DEMO
    val usable get() = !busy && (local || online && !recoveryPending && read.problem != Problem.FILTER &&
        (!colors.relative || colors.shellMax != null))
}

interface Transport {
    suspend fun probe(): Connection
    suspend fun read(): Reading
    suspend fun send(value: Int)
    // Called only if a diagnostic read failed. Never reconnect or request access here.
    suspend fun accessIssue(): Problem? = null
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
private fun InputStream.collectOutput(matrixOnly: Boolean, report: Boolean = false): String =
    object : java.io.FilterInputStream(this) {
        private var remaining = 8 * 1024 * 1024
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) throw IOException("Output limit exceeded")
            return super.read(b,off,minOf(len,remaining)).also { if (it > 0) remaining -= it }
        }
    }.bufferedReader().useLines { lines ->
    buildString {
        lines.forEach { line ->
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

// A descendant may keep a pipe open after the process exits. Never join a blocked
// reader on the display queue. Closing the raw descriptors unblocks the workers.
private fun dispatchIo(block: () -> Unit) = Dispatchers.IO.dispatch(EmptyCoroutineContext, Runnable(block))

// Binder can outlive the caller's deadline. Limit stalled workers and release a handle
// even if it arrives after cancellation. Never run descriptor cleanup on the display lock.
private val commandIo = Dispatchers.IO.limitedParallelism(8)
private suspend fun <T> blockingIo(discard: (T) -> Unit = {}, block: () -> T): T =
    suspendCancellableCoroutine { result ->
        commandIo.dispatch(EmptyCoroutineContext, Runnable {
            if (!result.isActive) return@Runnable
            val value = try { block() } catch (e: Throwable) {
                result.resumeWith(Result.failure(e))
                return@Runnable
            }
            result.resume(value) { _, late, _ -> dispatchIo { runCatching { discard(late) } } }
        })
    }

private suspend fun <T> commandDeadline(timeoutMs: Long, block: suspend () -> T): T {
    val result = withTimeoutOrNull(timeoutMs) { Result.success(block()) }
        ?: throw IOException("Command timed out")
    return result.getOrThrow()
}

internal suspend fun <T> boundedIo(timeoutMs: Long = 5_000, discard: (T) -> Unit = {}, block: () -> T): T =
    commandDeadline(timeoutMs) { blockingIo(discard,block) }

internal suspend fun processOutput(
    args: Array<String>, matrix: Boolean, timeoutMs: Long,
    stdout: InputStream, stderr: InputStream, destroy: () -> Unit, wait: () -> Int
): String {
    try {
        return withTimeoutOrNull(timeoutMs) {
            val out = async { blockingIo { stdout.collectOutput(matrix,args.last() == "color_display") } }
            val err = async { blockingIo { stderr.collectOutput(false) } }
            val exit = blockingIo(block = wait)
            checkedOutput(args,exit,out.await(),err.await())
        } ?: throw IOException("Command timed out")
    } finally {
        dispatchIo { runCatching(destroy) }
        dispatchIo { runCatching { stdout.close() } }
        dispatchIo { runCatching { stderr.close() } }
    }
}

internal suspend fun localOutput(builder: ProcessBuilder, args: Array<String>, matrix: Boolean,
                                 timeoutMs: Long): String = commandDeadline(timeoutMs) {
    val process = blockingIo(Process::destroy) { builder.start() }
    processOutput(args,matrix,timeoutMs,process.inputStream,process.errorStream,process::destroy) {
        process.outputStream.close()
        process.waitFor()
    }
}

private suspend fun remote(args: Array<String>, matrix: Boolean): String = commandDeadline(5_000) {
    val remote = blockingIo(discard = { it.destroy() }) {
        IShizukuService.Stub.asInterface(Shizuku.getBinder()).newProcess(args, null, null)
    }
    var output: InputStream? = null
    val errors: InputStream
    try {
        output = blockingIo(InputStream::close) { ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream) }
        errors = blockingIo(InputStream::close) { ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream) }
    } catch (e: Exception) {
        dispatchIo { runCatching { output?.close() } }
        dispatchIo { runCatching { remote.destroy() } }
        throw e
    }
    processOutput(args,matrix,5000,output,errors,remote::destroy) {
        remote.outputStream.close()
        check(remote.waitForTimeout(5, "SECONDS"))
        remote.exitValue()
    }
}

open class ShizukuAccess(private val systemOnly: Boolean = false) : Transport, ColorPort {
    private var identity: Int? = null
    private fun authorized() = Shizuku.pingBinder() &&
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    private suspend fun service() = boundedIo {
        SystemServiceHelper.getSystemService(SERVICE)?.takeIf { it.pingBinder() }?.also {
            check(it.interfaceDescriptor == TOKEN)
        }
    }
    override suspend fun probe(): Connection {
        val initial = Connection(if (systemOnly) Access.SYSTEM else Access.SHIZUKU)
        val verified = boundedIo {
            when {
                !Shizuku.pingBinder() -> initial.copy(problem = Problem.NO_SERVICE)
                !authorized() -> initial.copy(problem = Problem.PERMISSION, canRequest = true)
                else -> initial.copy(uid = Shizuku.getUid())
            }
        }
        val uid = verified.uid ?: return verified
        identity = uid
        if (systemOnly && uid != 1000) return initial.copy(uid = uid, problem = Problem.WRONG_UID)
        val c = initial.copy(method = if (uid == 1000) Access.SYSTEM else Access.SHIZUKU, uid = uid)
        val raw = safely { service() }
        val status = read()
        if (raw == null && status.value == null && status.problem != Problem.FILTER) {
            val check = safely { remote(arrayOf("/system/bin/service", "check", SERVICE), false) }
            if (check?.contains("SurfaceFlinger: found") != true) return c.copy(problem = Problem.NO_COMPOSITOR)
        }
        return c.copy(online = true, read = status)
    }
    private suspend fun guard() = boundedIo { check(authorized() && Shizuku.getUid() == identity) }
    override suspend fun accessIssue(): Problem? = boundedIo {
        when {
            !Shizuku.pingBinder() -> Problem.NO_SERVICE
            !authorized() -> Problem.PERMISSION
            Shizuku.getUid() != identity -> Problem.LOST
            else -> null
        }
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
        boundedIo {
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
}
class SystemAccess : ShizukuAccess(true)

internal suspend fun <T> safely(block: suspend () -> T): T? = try { block() }
catch (e: CancellationException) { throw e }
catch (_: Exception) { null }

/** Only closed operations, with validated numeric values and package identifiers. */
class RootAccess : Transport, ColorPort {
    private var lost = false
    override suspend fun accessIssue() = if (lost) Problem.LOST else null
    private suspend fun call(args: Array<String>, matrix: Boolean = false): String {
        require(args.all { it.matches(Regex("[a-zA-Z0-9_./:+-]+")) })
        val command = "test \"$(/system/bin/id -u)\" = 0 && exec " + args.joinToString(" ")
        return try {
            localOutput(ProcessBuilder("su", "-c", command),args,matrix,12_000)
                .also { if (matrix) lost = false }
        } catch (e: Exception) {
            if (matrix && e !is CancellationException) lost = true
            throw e
        }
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
