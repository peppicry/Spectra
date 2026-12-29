package app.spectra.system

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ApplicationStartInfo
import android.content.Context
import android.os.Process
import androidx.core.content.edit
import app.spectra.BuildConfig
import app.spectra.R
import app.spectra.Spectra
import app.spectra.domain.Access
import app.spectra.domain.Problem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

internal enum class ServiceRestore { PRESENT, ADDED, SKIPPED }

/** Never replace a list we cannot parse, or one that changed between the two reads. */
internal suspend fun restoreFocusService(
    appId: String, allowed: () -> Boolean, read: suspend () -> String, write: suspend (String) -> Unit
): ServiceRestore {
    if (!allowed()) return ServiceRestore.SKIPPED
    val before = read()
    val services = if (before == "null" || before.isEmpty()) emptyList() else before.split(':')
    val own = "$appId/app.spectra.system.FocusService"
    if (own in services || "$appId/.system.FocusService" in services) return ServiceRestore.PRESENT
    if (!services.all { component.matches(it) } || !allowed() || read() != before) return ServiceRestore.SKIPPED
    val next = (services + own).joinToString(":")
    currentCoroutineContext().ensureActive()
    if (!allowed()) return ServiceRestore.SKIPPED
    write(next)
    val result = read().split(':')
    return if (own in result && result.containsAll(services)) ServiceRestore.ADDED else ServiceRestore.SKIPPED
}

private val component = Regex("""[a-zA-Z0-9_][a-zA-Z0-9_.]*/[a-zA-Z0-9_.$]+""")

/** Consent belongs to this installation. Backups and profile imports cannot enable it. */
internal class AccessibilityRecovery(private val app: Spectra) {
    private val store = app.getSharedPreferences("accessibility_recovery", Context.MODE_PRIVATE)
    private val consent = MutableStateFlow(store.getBoolean("restore", false))
    val enabled = consent.asStateFlow()
    private val firstResume = AtomicBoolean(true)
    // Some platforms have process history but omit the force-stop flag.
    val canDetectStop by lazy { supportsForceStopInfo() }

    @SuppressLint("NewApi")
    private fun supportsForceStopInfo() = runCatching {
        ActivityManager::class.java.getMethod("getHistoricalProcessStartReasons", Integer.TYPE)
        ApplicationStartInfo::class.java.getMethod("wasForceStopped")
    }.isSuccess

    fun configure(value: Boolean) {
        if (value && (!canDetectStop || !FocusService.connected.value || !app.repo.state.value.prefs.automation)) return
        if (consent.value == value) return
        consent.value = value
        store.edit { putBoolean("restore", value) }
    }

    // Test the actual public startup record. Missing or incomplete information is not consent.
    @SuppressLint("NewApi")
    private fun afterForceStop(): Boolean = try {
        val info = app.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessStartReasons(1).firstOrNull()
        info != null && info.packageUid == Process.myUid() && info.processName == app.packageName &&
            (info.pid == 0 || info.pid == Process.myPid()) &&
            info.startType == ApplicationStartInfo.START_TYPE_COLD && info.wasForceStopped()
    } catch (_: LinkageError) { false }
      catch (_: Exception) { false }

    suspend fun onForeground() {
        if (!firstResume.compareAndSet(true, false) || !consent.value || FocusService.connected.value) return
        if (!canDetectStop || !afterForceStop()) return
        val prefs = app.repo.ready().prefs
        if (!prefs.automation || prefs.access == Access.DEMO) return
        // Use the connection Spectra has already opened. Never request a different method here.
        val route = withTimeoutOrNull(12_000) {
            val link = app.controller.state.first { it.connection.canRestoreService(prefs.access) }.connection
            RecoveryAccess.from(link)
        } ?: return
        val user = Process.myUserHandle().hashCode()
        fun allowed(): Boolean {
            val now = app.repo.state.value
            val active = app.controller.state.value.connection
            return consent.value && now.ready && now.prefs.automation && now.prefs.access == prefs.access &&
                active.canRestoreService(prefs.access) && route.matches(active) && !FocusService.connected.value
        }
        val result = safely {
            withTimeoutOrNull(if (route.method == Access.ROOT) 15_000L else 8_000L) {
                val port = FocusServiceSettings(user, route)
                restoreFocusService(BuildConfig.APPLICATION_ID, ::allowed, port::read, port::write)
            }
        }
        if (!consent.value || result == ServiceRestore.PRESENT) return
        val bound = withTimeoutOrNull(4_000) { FocusService.connected.first { it } } == true
        if (consent.value) app.notices.tryEmit(if (bound) R.string.service_restored else R.string.service_required)
    }
}

internal fun Connection.canRestoreService(configured: Access = Access.AUTO): Boolean {
    if (busy || !online || uid == null || uid < 0 || problem != Problem.NONE || recoveryPending) return false
    // A Shizuku server can itself have UID 0. Keep it separate from a direct su session.
    return when (method) {
        Access.ROOT -> uid == 0 && (configured == Access.ROOT || configured == Access.AUTO)
        Access.SYSTEM -> uid == 1000 && (configured == Access.SYSTEM || configured == Access.SHIZUKU || configured == Access.AUTO)
        Access.SHIZUKU -> configured == Access.SHIZUKU || configured == Access.AUTO
        Access.AUTO, Access.DEMO -> false
    }
}
