package app.spectra.shell

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import rikka.shizuku.Shizuku
import moe.shizuku.server.IShizukuService
import java.util.concurrent.Executors

class SetupActivity:Activity() {
    private val worker=Executors.newSingleThreadExecutor()
    private lateinit var status:TextView
    private lateinit var allow:Button
    private val arrival=Shizuku.OnBinderReceivedListener { refresh() }
    private val death=Shizuku.OnBinderDeadListener { refresh() }
    private val result=Shizuku.OnRequestPermissionResultListener { _,_->refresh() }
    private val Int.dp get()=(resources.displayMetrics.density*this).toInt()
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val stack=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER_HORIZONTAL
            setPadding(24.dp,72.dp,24.dp,60.dp)
            addView(ImageView(context).apply {setImageResource(R.drawable.ic_prism)},86.dp,86.dp)
        }
        fun label(textValue:String,size:Float,bold:Boolean=false)=TextView(this).apply {
            text=textValue
            textSize=size
            setTextColor(if(bold) Color.WHITE else 0xffc7c9c5.toInt())
            if(bold) setTypeface(typeface,Typeface.BOLD)
            gravity=Gravity.CENTER
            setPadding(0,12.dp,0,12.dp)
            stack.addView(this)
        }
        label("Spectra Shell",28f,true)
        label(getString(R.string.note),16f)
        status=label("…",18f,true)
        allow=Button(this).apply {
            text=getString(R.string.grant)
            isAllCaps=false
            minHeight=54.dp
            setPadding(20.dp,8.dp,20.dp,8.dp)
            background=GradientDrawable().apply { setColor(0xffc1ff00.toInt());cornerRadius=48.dp.toFloat() }
            setTextColor(Color.BLACK)
            setOnClickListener {
                if(isGranted) finish()
                else if(Shizuku.pingBinder()) runCatching { Shizuku.requestPermission(31) }.onFailure {refresh()}
                else refresh()
            }
        }
        stack.addView(allow)
        setContentView(ScrollView(this).apply {setBackgroundColor(Color.BLACK);addView(stack)})
        Shizuku.addBinderReceivedListener(arrival)
        Shizuku.addBinderDeadListener(death)
        Shizuku.addRequestPermissionResultListener(result)
    }
    private var isGranted=false
    private fun refresh() {
        if(worker.isShutdown) return
        worker.execute {
            val uid=runCatching {
                val server=IShizukuService.Stub.asInterface(requireNotNull(Shizuku.getBinder()))
                if(server.checkSelfPermission()) server.uid else -1
            }.getOrNull()
            runOnUiThread {
                if(isDestroyed) return@runOnUiThread
                isGranted=uid!=null && uid>=0
                status.text=when(uid) {
                    null -> getString(R.string.off)
                    -1 -> getString(R.string.need)
                    2000 -> "ADB Shell · UID 2000"
                    else -> getString(R.string.route,uid)
                }
                allow.setText(if(isGranted) android.R.string.ok else if(uid==null) R.string.retry else R.string.grant)
            }
        }
    }
    override fun onResume() {super.onResume();refresh()}
    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(arrival)
        Shizuku.removeBinderDeadListener(death)
        Shizuku.removeRequestPermissionResultListener(result)
        worker.shutdownNow()
        super.onDestroy()
    }
}
