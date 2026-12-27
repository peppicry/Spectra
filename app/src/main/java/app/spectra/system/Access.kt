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
    val write: Write = Write.UNKNOWN, val busy: Boolean = false, val canRequest: Boolean = false
) {
    val local get() = method == Access.DEMO
    val usable get() = !busy && (local || online && read.problem != Problem.FILTER)
}

interface Transport {
    suspend fun probe(): Connection
    suspend fun read(): Reading
    suspend fun send(value: Int)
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
private fun InputStream.collectOutput(matrixOnly: Boolean): String = bufferedReader().useLines { lines ->
    buildString {
        var size = 0
        lines.forEach { line ->
            size += line.length
            check(size < 8 * 1024 * 1024)
            if ((!matrixOnly || line.contains("colorTransformMatrix")) && length < 8192) appendLine(line.take(8192))
        }
    }
}

internal fun verifyReply(text: String) {
    val reply = text.substringAfter("Result: Parcel(", "missing").substringBefore(')').trim()
    check(text.contains("Result: Parcel(") && text.trimEnd().endsWith(")"))
    check(reply == "NULL" || reply == "" || reply == "00000000 00000000" || reply.matches(Regex("0+(?:\\s+0+)*\\s*'\\.*'")))
}

private suspend fun remote(args: Array<String>, matrix: Boolean): String = coroutineScope {
    val remote = IShizukuService.Stub.asInterface(Shizuku.getBinder()).newProcess(args, null, null)
    try {
        remote.outputStream.close()
        val output = async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream).collectOutput(matrix) }
        val errors = async(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream).collectOutput(false) }
        check(remote.waitForTimeout(5, "SECONDS") && remote.exitValue() == 0 && errors.await().isBlank())
        output.await()
    } finally { runCatching { remote.destroy() } }
}

open class ShizukuAccess(private val systemOnly: Boolean = false) : Transport {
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
    override suspend fun read(): Reading {
        guard()
        return safely { MatrixReader.read(remote(dumpArgs, true)) } ?: Reading()
    }
    override suspend fun send(value: Int) {
        require(value in 0..200)
        guard()
        val raw = service()
        if (raw == null) {
            verifyReply(remote(writeArgs(value), false))
            return
        }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(TOKEN)
            data.writeFloat(value / 100f)
            check(ShizukuBinderWrapper(raw).transact(SATURATION, data, reply, 0))
            if (reply.dataAvail() >= 4) reply.readException()
        } finally { reply.recycle(); data.recycle() }
    }
}
class SystemAccess : ShizukuAccess(true)

internal suspend fun <T> safely(block: suspend () -> T): T? = try { block() }
catch (e: CancellationException) { throw e }
catch (_: Exception) { null }

/** Only commands defined here are passed to su. No profile text, intents or package names. */
class RootAccess : Transport {
    private suspend fun call(args: Array<String>, matrix: Boolean = false): String = coroutineScope {
        val command = "test \"$(/system/bin/id -u)\" = 0 && exec " + args.joinToString(" ")
        val process = ProcessBuilder("su", "-c", command).start()
        try {
            process.outputStream.close()
            val out = async(Dispatchers.IO) { process.inputStream.collectOutput(matrix) }
            val err = async(Dispatchers.IO) { process.errorStream.collectOutput(false) }
            check(withTimeoutOrNull(12_000) {
                while (runCatching { process.exitValue() }.isFailure) delay(30)
                true
            } == true)
            check(process.exitValue() == 0 && err.await().isBlank())
            out.await()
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
}
