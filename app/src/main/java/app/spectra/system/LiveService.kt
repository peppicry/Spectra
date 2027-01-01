package app.spectra.system

import android.app.*
import android.content.*
import android.hardware.*
import android.os.*
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.spectra.R
import app.spectra.Spectra
import app.spectra.MainActivity
import app.spectra.domain.*
import app.spectra.ui.PanelWindow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.roundToInt

internal data class LiveState(val light: Boolean=false,val panel: Boolean=false,val hdr: Boolean=false,
    val hdrState: HdrState=HdrState.CHECKING,
    val lux: Int?=null,val zone: LightBand?=null,val problem: Int?=null)

internal class LiveService : Service(),SensorEventListener {
    companion object {
        const val PANEL="panel"
        const val LIGHT="ambient"
        const val HDR="hdr"
        const val STOP="stop"
        private const val CHANNEL="live_controls"
        private val mutable=MutableStateFlow(LiveState())
        val state=mutable.asStateFlow()
        fun set(context:Context, mode:String, enabled:Boolean) {
            val request=Intent(context,LiveService::class.java).setAction(mode).putExtra("enabled",enabled)
            try {
                if(enabled) ContextCompat.startForegroundService(context,request)
                else context.startService(request)
            } catch(_:RuntimeException) { mutable.update {it.copy(problem=R.string.live_error)} }
        }
    }

    private val app get()=application as Spectra
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private var panel:PanelWindow?=null
    private val monitor by lazy { HdrMonitor(app,scope) { state -> mutable.update { it.copy(hdrState=state) } } }
    private var waiting:Job?=null
    @Volatile private var generation=0L
    private var lastBand:LightBand?=null
    private var sensorOn=false
    private var stopped=false
    private fun awake()=getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private val receiver=object: BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) {
            if(intent.action==Intent.ACTION_SCREEN_OFF) suspendScreen() else synchronize()
        }
    }
    private fun suspendScreen() {
        monitor.stop()
        generation++
        waiting?.cancel()
        panel?.hide()
        sensors.unregisterListener(this)
        sensorOn=false
        lastBand=null
        mutable.update { it.copy(lux=null,zone=null) }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this,receiver,IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON)
        },ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            val online = app.controller.state.map {
                it.connection.usable && !it.connection.local && it.identified != null
            }.distinctUntilChanged()
            combine(app.controller.paused, app.controller.pinned, online,
                app.repo.state.map { it.prefs.light }.distinctUntilChanged()) { paused, pin, ready, _ ->
                ready && !paused && pin == null
            }.collect { eligible ->
                generation++
                waiting?.cancel()
                lastBand=null
                if (eligible) state.value.lux?.let { sample(it.toFloat()) }
            }
        }
    }

    override fun onBind(intent:Intent?)=null
    override fun onStartCommand(intent:Intent?, flags:Int,startId:Int):Int {
        val enable=intent?.getBooleanExtra("enabled",false)==true
        val wasMonitoring=state.value.hdr
        when(intent?.action) {
            PANEL -> mutable.update {it.copy(panel=enable,problem=null)}
            LIGHT -> mutable.update {it.copy(light=enable,problem=null)}
            HDR -> mutable.update {it.copy(hdr=enable,problem=null,hdrState=HdrState.CHECKING)}
            else -> mutable.value=LiveState()
        }
        if(state.value.panel || state.value.light || state.value.hdr) {
            try { foreground() }
            catch(_:RuntimeException) { mutable.value=LiveState(problem=R.string.live_error) }
        }
        synchronize()
        if (wasMonitoring && !state.value.hdr) {
            app.launchIO {
                if (app.controller.stopHdr { !state.value.hdr } == PauseResult.FAILED)
                    app.notices.tryEmit(R.string.pause_failed)
            }
        }
        return START_NOT_STICKY
    }

    private fun foreground() {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.studio)).build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),flags)
        val stop=PendingIntent.getService(this,1,Intent(this,LiveService::class.java).setAction(STOP),flags)
        val now=state.value
        val message=listOfNotNull(getString(R.string.overlay_title).takeIf {now.panel},
            getString(R.string.hdr_title).takeIf {now.hdr},
            getString(R.string.ambient_auto_title).takeIf {now.light}).joinToString(" · ")
        startForeground(7131,NotificationCompat.Builder(this,CHANNEL).setSmallIcon(R.drawable.prism_mono)
            .setContentTitle(getString(R.string.app_name)).setContentText(message).setOngoing(true)
            .setOnlyAlertOnce(true).setContentIntent(open).addAction(0,getString(R.string.stop_live),stop).build())
    }

    private fun synchronize() {
        if(stopped) return
        if(!state.value.hdr) monitor.stop()
        if(!state.value.panel) { panel?.dispose(); panel=null }
        if(!state.value.light) {
            generation++
            waiting?.cancel()
            if(sensorOn) sensors.unregisterListener(this)
            sensorOn=false
            lastBand=null
            mutable.update { it.copy(lux=null,zone=null) }
        }
        if(awake()) {
            if(state.value.hdr) monitor.start()
            if(state.value.panel) {
                try {
                    check(Settings.canDrawOverlays(this))
                    if(panel==null) panel=PanelWindow(this,app) { set(this,PANEL,false) }
                    panel?.show()
                } catch(_:RuntimeException) {
                    panel?.dispose(); panel=null
                    mutable.update { it.copy(panel=false,problem=R.string.overlay_missing) }
                }
            }
            if(state.value.light && !sensorOn) {
                sensorOn=sensors.getDefaultSensor(Sensor.TYPE_LIGHT)?.let {
                    sensors.registerListener(this,it,500_000)
                }==true
                if(!sensorOn) mutable.update {it.copy(light=false,problem=R.string.no_light)}
            }
        } else suspendScreen()
        if(!state.value.panel && !state.value.light && !state.value.hdr) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    override fun onSensorChanged(event:SensorEvent) {
        if(sensorOn) sample(event.values[0])
    }
    private fun sample(lux:Float) {
        if(!state.value.light || !lux.isFinite() || lux<0 || !awake()) return
        val plan=app.repo.state.value.prefs.light
        val band=plan.band(lux,lastBand)
        mutable.update { it.copy(lux=lux.roundToInt(),zone=band) }
        if(lastBand==band || app.controller.paused.value || app.controller.pinned.value!=null) return
        lastBand=band
        val stamp=++generation
        waiting?.cancel()
        val id=plan.profiles[band.ordinal] ?: return
        // Only a stable change in illumination starts a request. Manual edits win during the wait.
        val before=Adjustment.from(app.controller.state.value.connection) ?: return
        val first=app.controller.state.value
        waiting=scope.launch {
            delay(3500)
            if(stamp!=generation) return@launch
            app.launchIO {
                val data=app.repo.ready()
                val choice=data.catalog.find(id) ?: return@launchIO
                fun eligible():Boolean {
                    val now=app.repo.state.value
                    val c=app.controller
                    val rule=now.catalog.rules[app.timetable.focus]
                    return generation==stamp && state.value.light && awake() && !c.paused.value && c.pinned.value==null &&
                        !app.journal.hasPending && now.prefs.light==plan && now.catalog.find(id)==choice &&
                        !(now.prefs.automation && rule?.active(System.currentTimeMillis())==true) &&
                        app.timetable.active(now)==null
                }
                val d=app.controller.state.value
                if(!eligible() || app.repo.session()!=null || !d.canRestore(choice) ||
                    d.requested!=first.requested || before!=Adjustment.from(d.connection)) return@launchIO
                if(choice.tuning!=null && (!d.colors.matrix || !app.journal.approved(choice.tuning))) {
                    mutable.update {it.copy(problem=R.string.review_tuning)}
                    return@launchIO
                }
                if(d.identified==d.colors.snap(choice.value) && (choice.tuning==null || choice.tuning==d.colors.tuning)) return@launchIO
                app.controller.applyLight(choice,before,::eligible)
            }
        }
    }
    override fun onDestroy() {
        stopped=true
        suspendScreen()
        panel?.dispose()
        unregisterReceiver(receiver)
        scope.cancel()
        mutable.update { LiveState(problem=it.problem) }
        super.onDestroy()
    }
}
