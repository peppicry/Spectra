package app.spectra.shell

import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.os.Process
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.util.concurrent.*

/** No generic command interface. Decode a small set of typed requests from the signed app. */
internal object DisplayRequests {
    private val keys=mapOf("reduce_bright_colors_activated" to 1,"reduce_bright_colors_level" to 100,
        "accessibility_display_inversion_enabled" to 1,"vividness_intensity" to 2,
        "ead_enabled" to 1,"blue_light_filter" to 1)
    fun args(method:String, param:String?, value:Int?, user:Int):Array<String> {
        fun percent()=requireNotNull(value).also { require(it in 0..100) }.toString()
        return when(method) {
            "help" -> arrayOf("/system/bin/cmd","color_display","help")
            "layer" -> {
                require(param!=null && param.length<=255 && param.matches(Regex("[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)*")))
                arrayOf("/system/bin/cmd","color_display","set-layer-saturation",percent(),"app.spectra",param)
            }
            "reduce" -> arrayOf("/system/bin/cmd","color_display","set-saturation",percent())
            "get","put","delete" -> {
                val key=requireNotNull(param)
                val limit=requireNotNull(keys[key])
                val secure=key.startsWith("reduce_") || key.startsWith("accessibility_")
                require(method!="delete" || secure)
                val fields=arrayOf("/system/bin/settings","--user",user.toString(),method,if(secure)"secure" else "system",key)
                if(method=="put") fields+requireNotNull(value).also {require(it in 0..limit)}.toString() else fields
            }
            else -> throw IllegalArgumentException()
        }
    }
}

class DisplayProvider: ContentProvider() {
    private val io=ThreadPoolExecutor(0,4,10,TimeUnit.SECONDS,SynchronousQueue())
    override fun onCreate()=true

    private fun checkCaller() {
        val pm=requireNotNull(context).packageManager
        val uid=Binder.getCallingUid()
        check(callingPackage=="app.spectra" && pm.getApplicationInfo("app.spectra",0).uid==uid &&
            pm.checkSignatures(Process.myUid(),uid)==PackageManager.SIGNATURE_MATCH)
    }
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle {
        checkCaller()
        val token=Binder.clearCallingIdentity()
        try {
            val binder=requireNotNull(Shizuku.getBinder())
            val server=IShizukuService.Stub.asInterface(binder)
            check(binder.pingBinder() && server.checkSelfPermission() && server.uid==2000)
            if(method=="identify") return Bundle().apply { putInt("uid",server.uid) }
            val value=if(extras?.containsKey("value")==true) extras.getInt("value",-1) else null
            val args=DisplayRequests.args(method,arg,value,Process.myUserHandle().hashCode())
            val output=execute(server,args,method=="help")
            require(binder===Shizuku.getBinder() && server.checkSelfPermission() && server.uid==2000)
            return Bundle().apply {putInt("uid",2000); putString("output",output)}
        } finally { Binder.restoreCallingIdentity(token) }
    }
    private fun execute(server:IShizukuService,args:Array<String>,help:Boolean):String {
        val remote=server.newProcess(args,null,null)
        fun collect(fd:ParcelFileDescriptor)=io.submit<String> {
            ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { reader ->
                val data=CharArray(4096)
                val result=StringBuilder()
                while(true) {
                    val count=reader.read(data)
                    if(count<0) break
                    check(result.length+count<=32768)
                    result.append(data,0,count)
                }
                result.toString()
            }
        }
        try {
            remote.outputStream.close()
            val out=collect(remote.inputStream)
            val err=collect(remote.errorStream)
            try {
                check(remote.waitForTimeout(4,"SECONDS"))
                val text=out.get(600,TimeUnit.MILLISECONDS)
                val error=err.get(600,TimeUnit.MILLISECONDS)
                if(help) return (text+"\n"+error).lineSequence().map { it.trim() }
                    .filter { it.startsWith("set-saturation ") || it.startsWith("set-layer-saturation ") }.joinToString("\n")
                check(remote.exitValue()==0 && error.isBlank())
                return text
            } finally {out.cancel(true);err.cancel(true)}
        } finally {runCatching {remote.destroy()}}
    }
    override fun query(uri:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,o:String?)=null
    override fun getType(uri:Uri)=null
    override fun insert(uri:Uri,values:ContentValues?)=null
    override fun delete(uri:Uri,s:String?,a:Array<out String>?)=0
    override fun update(uri:Uri,v:ContentValues?,s:String?,a:Array<out String>?)=0
}
