package app.spectra.updates

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.AtomicFile
import app.spectra.BuildConfig
import app.spectra.Spectra
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/** A failed first DataStore read must not occupy a worker indefinitely. */
internal suspend fun Deferred<Unit>.awaitUpdateSettings() =
    withTimeoutOrNull(7_000L) { await() } != null

enum class Stage {
    IDLE, CHECKING, DOWNLOADING, WIFI, READY, INSTALLING, CONFIRM, NO_ACCESS,
    NETWORK_ERROR, RATE_LIMIT, INVALID, INSTALL_ERROR, STORAGE, PENDING_ASSET
}
data class UpdateState(
    val history: List<Release> = emptyList(),
    val offer: Release? = null,
    val checked: Long = 0,
    val stage: Stage = Stage.IDLE,
    val progress: Int = 0,
    val confirmation: Intent? = null,
    val scheduleFailed: Boolean = false
) {
    val busy get() = stage in setOf(Stage.CHECKING,Stage.DOWNLOADING,Stage.INSTALLING)
    val downloaded get() = stage in setOf(Stage.READY,Stage.INSTALLING,Stage.CONFIRM,Stage.NO_ACCESS,Stage.INSTALL_ERROR)
}

class UpdateController(private val app: Spectra) {
    private val source = GitHub(app)
    private val gate = Mutex()
    private val initial = CompletableDeferred<Unit>()
    private val mutable = MutableStateFlow(UpdateState())
    val state = mutable.asStateFlow()
    private val meta by lazy { app.getSharedPreferences("release_state",Context.MODE_PRIVATE) }
    private val feed by lazy { AtomicFile(File(app.noBackupFilesDir,"releases.json")) }
    private val apk by lazy { File(app.cacheDir,"spectra-update.apk") }
    private val prefs get() = app.repo.state.value.prefs.updates

    fun start() {
        app.scope.launch {
            app.repo.state.filter { it.ready }.map { it.prefs.updates }.distinctUntilChanged().collect { opt ->
                val scheduled = runCatching { app.scheduleChecks(opt.automatic) }.isSuccess
                gate.withLock {
                    try {
                        mutable.update { it.copy(scheduleFailed = !scheduled) }
                        if (!initial.isCompleted) {
                            val history = runCatching { Releases.read(feed.readFully().toString(Charsets.UTF_8)) }.getOrDefault(emptyList())
                            mutable.update { it.copy(history = history,
                                checked = if (history.isEmpty()) 0 else meta.getLong("checked",0)) }
                        }
                        if (state.value.stage != Stage.INSTALLING) select(opt)
                        if (!opt.automatic) app.clearUpdateNotice()
                    } catch (_: Exception) { stage(Stage.INVALID) }
                    finally { initial.complete(Unit) }
                }
            }
        }
    }

    private fun stage(value: Stage) {
        mutable.update { it.copy(stage = value,progress = 0,confirmation = null) }
    }

    private fun select(options: UpdateOptions) {
        val offer = Releases.next(state.value.history,BuildConfig.VERSION_NAME,options.beta)
        val valid = offer != null && apk.exists() && source.verified(apk,offer)
        if (!valid) {
            apk.delete()
            if (meta.contains(SESSION)) {
                val id = meta.getInt(SESSION,-1)
                runCatching { app.packageManager.packageInstaller.abandonSession(id) }
                meta.edit().remove(SESSION).remove(CONFIRMATION).apply()
            }
        }
        if (offer == null || state.value.offer != offer) app.clearUpdateNotice()
        val previous = state.value
        val mode = when {
            offer?.pendingAsset == true -> Stage.PENDING_ASSET
            offer != null && offer.asset == null -> Stage.INVALID
            !valid -> Stage.IDLE
            meta.getBoolean(CONFIRMATION,false) -> Stage.CONFIRM
            else -> Stage.READY
        }
        mutable.update { it.copy(offer = offer, stage = mode, progress = 0, confirmation =
            previous.confirmation.takeIf { previous.offer == offer && mode == Stage.CONFIRM }) }
    }

    private suspend fun awaitSettings(): Boolean {
        if (initial.awaitUpdateSettings()) return true
        // A later successful repository retry will select the offer and clear this state.
        mutable.update { if (initial.isCompleted) it else it.copy(stage = Stage.STORAGE) }
        return initial.isCompleted
    }

    fun onForeground() {
        app.launchIO {
            if (!awaitSettings()) return@launchIO
            val old = state.value
            val elapsed = System.currentTimeMillis() - maxOf(old.checked,meta.getLong("attempt",0))
            if (prefs.automatic && (elapsed >= PERIOD || elapsed < 0 || old.stage == Stage.WIFI)) check(true)
        }
    }

    private fun saveFeed(text: String) {
        val stream = feed.startWrite()
        try {
            stream.write(text.toByteArray(Charsets.UTF_8))
            feed.finishWrite(stream)
        } catch (e: Exception) { feed.failWrite(stream); throw e }
    }

    private fun showNotice(offer: Release, ready: Boolean) {
        val key = offer.tag + "/" + ready
        if (meta.getString("notice",null) != key && runCatching { app.notifyUpdate(offer,ready) }.getOrDefault(false))
            meta.edit().putString("notice",key).apply()
    }

    fun refresh() = app.launchIO { check(false) }

    /** Return true when a scheduled check can be retried after a network failure. */
    suspend fun check(automatic: Boolean): Boolean {
        if (!awaitSettings()) return true
        if (!gate.tryLock()) return false
        try {
            val options = prefs
            if (automatic && !options.automatic || state.value.busy || state.value.confirmation != null) return false
            stage(Stage.CHECKING)
            meta.edit().putLong("attempt",System.currentTimeMillis()).apply()
            val json = source.history()
            val releases = Releases.read(json)
            currentCoroutineContext().ensureActive()
            if (prefs != options) return false
            saveFeed(json)
            val now = System.currentTimeMillis()
            meta.edit().putLong("checked",now).apply()
            mutable.update { it.copy(history = releases,checked = now) }
            select(options)
            val release = state.value.offer ?: return false
            if (release.asset == null) return false
            if (options.automatic && options.download) {
                prepare(release,options)
                if (options.install && prefs == options && state.value.downloaded &&
                    meta.getString(AUTO_ATTEMPT,null) != release.asset.hash && app.mayInstall()) {
                    submit(release,options,true)
                }
            }
            if (prefs.automatic && state.value.stage != Stage.INSTALLING) showNotice(release,state.value.downloaded)
            return false
        } catch (e: CancellationException) {
            stage(Stage.IDLE)
            throw e
        } catch (e: Exception) {
            failure(e)
            return e is IOException && e !is InvalidUpdate && e !is WifiRequired && e !is RateLimited
        } finally { gate.unlock() }
    }

    private fun failure(e: Exception) {
        stage(when (e) {
            is WifiRequired -> Stage.WIFI
            is RateLimited -> Stage.RATE_LIMIT
            is InvalidUpdate -> Stage.INVALID
            is IOException -> Stage.NETWORK_ERROR
            else -> Stage.INVALID
        })
    }

    private suspend fun prepare(release: Release, options: UpdateOptions) {
        if (source.verified(apk,release)) {
            if (state.value.stage != Stage.CONFIRM) stage(Stage.READY)
            return
        }
        stage(Stage.DOWNLOADING)
        source.download(release,apk,options.wifiOnly) { percent ->
            if (prefs != options) throw CancellationException("Update choices changed")
            mutable.update { it.copy(progress = percent) }
        }
        stage(Stage.READY)
    }

    fun download() = app.launchIO {
        if (!awaitSettings()) return@launchIO
        gate.withLock {
            val release = state.value.offer ?: return@withLock
            if (!state.value.busy && (prefs.beta || !release.beta)) {
                try { prepare(release,prefs) }
                catch (cancel: CancellationException) { stage(Stage.IDLE); throw cancel }
                catch (e: Exception) { failure(e) }
            }
        }
    }

    fun install() = app.launchIO {
        if (!awaitSettings()) return@launchIO
        gate.withLock {
            val release = state.value.offer ?: return@withLock
            if (state.value.downloaded && !state.value.busy && (prefs.beta || !release.beta)) {
                submit(release,prefs,false)
            }
        }
    }

    private suspend fun submit(release: Release, options: UpdateOptions, automatic: Boolean) {
        if (prefs != options) return
        if (!app.mayInstall()) { stage(Stage.NO_ACCESS); return }
        stage(Stage.INSTALLING)
        try {
            if (!source.verified(apk,release)) {
                apk.delete()
                stage(Stage.INVALID)
                return
            }
            app.installSelf(apk,automatic,meta,requireNotNull(release.asset).hash) { prefs == options }
        } catch (e: CancellationException) {
            stage(Stage.READY)
            throw e
        } catch (_: Exception) { stage(Stage.INSTALL_ERROR) }
    }

    suspend fun onInstallResult(id: Int, status: Int, confirmation: Intent?) {
        if (!awaitSettings()) return
        gate.withLock {
            if (meta.getInt(SESSION,-1) != id) return
            val release = state.value.offer ?: return
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && confirmation != null) {
                meta.edit().putBoolean(CONFIRMATION,true).apply()
                mutable.update { it.copy(stage = Stage.CONFIRM,confirmation = confirmation) }
                if (prefs.automatic) showNotice(release,true)
                return
            }
            meta.edit().remove(SESSION).remove(CONFIRMATION).apply()
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> {
                    apk.delete()
                    app.clearUpdateNotice()
                    mutable.update { it.copy(offer = null,stage = Stage.IDLE,confirmation = null) }
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> stage(Stage.READY)
                else -> stage(Stage.INSTALL_ERROR)
            }
        }
    }

    fun confirmationOpened(intent: Intent) {
        mutable.update { if (intent === it.confirmation) it.copy(confirmation = null) else it }
    }
}
