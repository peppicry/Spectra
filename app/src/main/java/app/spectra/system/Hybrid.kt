package app.spectra.system

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.Bundle
import android.os.Process
import app.spectra.domain.Access
import kotlinx.coroutines.withTimeoutOrNull

internal const val SHELL_APP = "app.spectra.shell"
private const val AUTHORITY = "app.spectra.shell.display"
internal fun Context.hasCompanion(): Boolean {
    val pm=packageManager
    val info=pm.resolveContentProvider(AUTHORITY,0) ?: return false
    return info.packageName==SHELL_APP && pm.checkSignatures(Process.myUid(),info.applicationInfo.uid)==PackageManager.SIGNATURE_MATCH
}

internal class Hybrid(private val context: Context) {
    private val store=context.getSharedPreferences("hybrid",Context.MODE_PRIVATE)
    var enabled:Boolean
        get()=store.getBoolean("enabled",false)
        set(value){store.edit { putBoolean("enabled",value) }}

    private suspend fun call(op:String, arg:String?=null, value:Int?=null): Bundle = boundedIo(6_000) {
        check(enabled && context.hasCompanion())
        val extras=Bundle()
        if(value!=null) extras.putInt("value",value)
        val reply=requireNotNull(context.contentResolver.call(("content://"+AUTHORITY).toUri(),op,arg,extras))
        check(reply.getInt("uid",-1)==2000)
        reply
    }

    suspend fun open(link:Connection, primary:Transport): ShellColors? {
        if(!enabled || link.method!=Access.SYSTEM || link.uid!=1000 || !link.online) return null
        if(withTimeoutOrNull(2500) { safely { call("identify") } }==null) return null
        return ShellColors { request ->
            check(primary.accessIssue()==null)
            val reply=when(request) {
                ColorRequest.Help -> call("help")
                is ColorRequest.Layer -> call("layer",request.pkg,request.percent)
                is ColorRequest.Relative -> call("reduce",value=request.percent)
                is ColorRequest.Setting -> call(if(!request.write) "get" else if(request.value==null) "delete" else "put",
                    request.key.key,request.value)
                else -> error("Unsupported route")
            }
            requireNotNull(reply.getString("output"))
        }
    }
}

fun interface ShellColors {
    suspend fun query(request: ColorRequest): String
}
