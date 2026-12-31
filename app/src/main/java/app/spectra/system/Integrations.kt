package app.spectra.system

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import android.service.quicksettings.*
import android.widget.RemoteViews
import android.widget.Toast
import app.spectra.*
import app.spectra.R
import app.spectra.data.Records
import app.spectra.domain.*
import app.spectra.ui.decimal
import app.spectra.ui.title
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val NEXT = "app.spectra.NEXT"
private const val UP = "app.spectra.PLUS"
private const val DOWN = "app.spectra.MINUS"
private const val PROFILE = "app.spectra.PROFILE"
private val operation = Mutex()

fun Spectra.integrations() {
    launchIO {
        repo.state.filter { it.ready }.map { it.catalog.profiles to it.prefs.language }.distinctUntilChanged()
            .collect { (profiles,_) ->
                runCatching {
                    val limit = ShortcutManagerCompat.getMaxShortcutCountPerActivity(this)
                    val favorites = profiles.filter { it.favorite }.take((limit-1).coerceAtLeast(0))
                    val shortcuts = favorites.map { p ->
                        ShortcutInfoCompat.Builder(this,p.id).setShortLabel(p.title(this))
                            .setIcon(IconCompat.createWithResource(this,R.drawable.ic_palette))
                            .setIntent(Intent(this,MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                                .putExtra("favorite",p.id)).build()
                    }
                    val open = ShortcutInfoCompat.Builder(this,"profiles").setShortLabel(getString(R.string.profiles))
                        .setIcon(IconCompat.createWithResource(this,R.drawable.ic_layers))
                        .setIntent(Intent(this,MainActivity::class.java).setAction("app.spectra.PROFILES")).build()
                    ShortcutManagerCompat.setDynamicShortcuts(this, listOf(open) + shortcuts)
                }
            }
    }
    launchIO {
        combine(repo.state.filter { it.ready },controller.state.map { it.current to it.active }
            .distinctUntilChanged()) { d,_ -> d }.collect { render(this,it) }
    }
}

internal fun nextEligible(pool: List<Profile>, display: DisplayState, approved: (Tuning) -> Boolean): Profile? {
    val index = pool.indexOfFirst { it.id == display.active }
    for (offset in 1..pool.size) {
        val candidate = pool[(index + offset) % pool.size]
        if (display.connection.local) return candidate
        if (!display.canRestore(candidate)) continue
        val tuning = display.colors.profileTuning(candidate)
        if (tuning == null || display.colors.supports(AppColors(candidate.value,tuning),approved)) return candidate
    }
    return null
}

private suspend fun Spectra.invokeControl(action: String?, id: String? = null) =
    operation.withLock {
        val records = repo.ready()
        val c = records.catalog
        start(false)
        val d = controller.state.value
        val live = d.current
        val pool = c.profiles.filter { it.favorite }.ifEmpty { c.profiles }
        val p = when (action) {
            NEXT -> nextEligible(pool,d,journal::approved)
            PROFILE -> c.find(id)
            else -> null
        }
        val target = when (action) {
            UP -> live?.let { d.colors.step(it,1) }
            DOWN -> live?.let { d.colors.step(it,-1) }
            else -> p?.value
        }
        val success = target != null && controller.apply(target,p?.id)
        withContext(Dispatchers.Main) {
            val text = when {
                action == NEXT && p == null && d.connection.usable && pool.isNotEmpty() ->
                    getString(R.string.no_eligible_profile)
                target == null || !success -> getString(R.string.unavailable)
                d.connection.local -> getString(R.string.demo_applied)
                else -> getString(R.string.applied_toast,decimal(controller.state.value.current ?: target,resources.configuration.locales[0]))
            }
            Toast.makeText(this@invokeControl,text,Toast.LENGTH_SHORT).show()
        }
        render(this,repo.ready())
    }

private fun render(app: Spectra, records: Records) {
    val manager = AppWidgetManager.getInstance(app) ?: return
    val current = app.controller.state.value
    val mode = if (current.connection.local) app.getString(R.string.demo) else app.getString(R.string.saturation)
    val ids = listOf(R.id.first,R.id.second,R.id.third)
    for (provider in listOf(ProfileWidget::class.java,SaturationWidget::class.java)) {
        val widgets = manager.getAppWidgetIds(ComponentName(app,provider))
        if (widgets.isEmpty()) continue
        val profiles = provider == ProfileWidget::class.java
        val views = RemoteViews(app.packageName,R.layout.widget)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        views.setOnClickPendingIntent(R.id.open,PendingIntent.getActivity(app,0,Intent(app,MainActivity::class.java),flags))
        val value = current.current?.let { decimal(it,app.resources.configuration.locales[0]) }
        views.setTextViewText(R.id.open, if (profiles) app.getString(R.string.profile_widget)
            else listOfNotNull(mode,value).joinToString(" · "))
        val pool = records.catalog.profiles.sortedByDescending { it.favorite }
        ids.forEachIndexed { index, viewId ->
            val profile = pool.getOrNull(index)
            val action = if (profiles) PROFILE else listOf(DOWN,NEXT,UP)[index]
            val name = if (profiles) profile?.title(app) else app.getString(
                listOf(R.string.decrement,R.string.next,R.string.increment)[index])
            views.setViewVisibility(viewId, if (name == null) android.view.View.GONE else android.view.View.VISIBLE)
            val text = if (profiles || index == 1) name else if (index == 0) "−" else "+"
            views.setTextViewText(viewId,text)
            views.setContentDescription(viewId,name)
            views.setTextColor(viewId,if (profiles && current.active == profile?.id) 0xFFC1FF00.toInt() else -1)
            val intent = Intent(app,provider).setAction(action)
            if (profiles) intent.putExtra("id",profile?.id)
            views.setOnClickPendingIntent(viewId,PendingIntent.getBroadcast(app,index,intent,flags))
        }
        manager.updateAppWidget(widgets,views)
    }
}

open class ControlWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as Spectra
        if (intent.action !in listOf(NEXT,UP,DOWN,PROFILE,AppWidgetManager.ACTION_APPWIDGET_UPDATE)) {
            super.onReceive(context,intent)
            return
        }
        val pending = goAsync()
        app.launchIO {
            try {
                withTimeoutOrNull(8500) {
                    if (intent.action == AppWidgetManager.ACTION_APPWIDGET_UPDATE) render(app,app.repo.ready())
                    else app.invokeControl(intent.action,intent.getStringExtra("id"))
                }
            } finally { pending.finish() }
        }
    }
}
class ProfileWidget : ControlWidget()
class SaturationWidget : ControlWidget()

class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as Spectra
        val pending = goAsync()
        app.launchIO {
            try {
                withTimeoutOrNull(8500) {
                    if (app.journal.hasPending) RecoveryReceiver.enqueue(app)
                    if (app.repo.ready().schedule.isNotEmpty()) {
                        app.timetable.enqueue()
                        return@withTimeoutOrNull
                    }
                    if (intent.action != Intent.ACTION_BOOT_COMPLETED) return@withTimeoutOrNull
                    val records = app.repo.ready()
                    if (app.controller.paused.value) return@withTimeoutOrNull
                    val profile = records.bootProfile() ?: return@withTimeoutOrNull
                    app.scheduleBootProfile(profile, records.prefs.access)
                }
            } finally { pending.finish() }
        }
    }
}

class ProfileTile : TileService() {
    private var observing: Job? = null
    override fun onStartListening() {
        super.onStartListening()
        val app = application as Spectra
        observing?.cancel()
        observing = app.launchIO {
            combine(app.repo.state,app.controller.state) { records,d ->
                records.catalog.find(d.active)?.title(app)
            }.collect { title ->
                withContext(Dispatchers.Main) {
                    qsTile?.apply {
                        label = title ?: getString(R.string.app_name)
                        contentDescription = getString(R.string.next)
                        state = if (title == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
                        updateTile()
                    }
                }
            }
        }
    }
    override fun onClick() {
        super.onClick()
        val app = application as Spectra
        unlockAndRun { app.launchIO { app.invokeControl(NEXT) } }
    }
    override fun onStopListening() { observing?.cancel(); super.onStopListening() }
}
