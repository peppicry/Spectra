package app.spectra.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.spectra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import java.io.ByteArrayOutputStream
import java.io.IOException

private val Context.store by preferencesDataStore("spectra")

data class Records(val prefs: Preferences = Preferences(), val catalog: Catalog = Catalog(),
                   val original: Int? = null, val ready: Boolean = false, val failed: Boolean = false,
                   val schedule: List<Daily> = emptyList())

/** Recollect the same store. Never replace unreadable data with defaults. */
internal class RecordReader(source: Flow<Records>, scope: CoroutineScope) {
    private val retry = Channel<Unit>(Channel.CONFLATED)
    private val records = MutableStateFlow(Records())
    val state = records.asStateFlow()
    init {
        scope.launch {
            var failures = 0
            while (isActive) {
                try {
                    coroutineScope {
                        val deadline = launch {
                            delay(6_000)
                            throw IOException("Storage unavailable")
                        }
                        source.collect {
                            deadline.cancel()
                            if (records.value.ready) failures = 0
                            records.value = it
                        }
                    }
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    records.update { it.copy(ready=false,failed=true) }
                    val delayMs = listOf(300L,1_000L,3_000L).getOrNull(failures++)
                    val manual = if (delayMs == null) retry.receive()
                        else withTimeoutOrNull(delayMs) { retry.receive() }
                    if (manual != null) failures = 0
                    records.update { it.copy(failed=false) }
                }
            }
        }
    }
    fun retry() { if (state.value.failed) retry.trySend(Unit) }
    suspend fun ready(): Records = withTimeoutOrNull(7_000) {
        state.first { it.ready || it.failed }.takeIf { it.ready }
    } ?: throw IOException("Storage unavailable")
}

class Repository(private val context: Context, scope: CoroutineScope) {
    private val options = stringPreferencesKey("settings")
    private val collection = stringPreferencesKey("catalog")
    private val captured = intPreferencesKey("original")
    // Local automation is deliberately excluded from both kinds of backup.
    private val slots = stringPreferencesKey("daily")
    private fun schedule(raw: String?): List<Daily> {
        val obj = org.json.JSONObject(raw ?: "{}")
        return obj.keys().asSequence().map { Daily(it.toInt(),obj.getString(it)) }.sortedBy { it.minute }.toList()
    }
    suspend fun schedule(minute: Int, profile: String?) {
        db.edit { data ->
            val book = data[collection]?.let(Json::catalog) ?: Catalog()
            require(minute in 0..1439 && (profile == null || book.find(profile) != null))
            val items = org.json.JSONObject(data[slots] ?: "{}")
            if (profile == null) items.remove(minute.toString()) else items.put(minute.toString(),profile)
            data[slots] = items.toString()
        }
    }
    private val autoBase = intPreferencesKey("auto_base")
    private val autoOwner = stringPreferencesKey("auto_owner")
    private val pendingStep = stringPreferencesKey("auto_step")
    private val autoOwned = intPreferencesKey("auto_owned")
    private val beforeColors = stringPreferencesKey("auto_before_colors")
    private val ownedColors = stringPreferencesKey("auto_owned_colors")
    private val db = context.store
    suspend fun session(): Session? {
        val d = db.data.first()
        return Session(d[autoBase] ?: return null, d[autoOwned] ?: return null,
            d[beforeColors]?.let { Json.tuning(org.json.JSONObject(it)) } ?: Tuning(),
            d[ownedColors]?.let { Json.tuning(org.json.JSONObject(it)) } ?: Tuning(), d[autoOwner],
            d[pendingStep]?.let {
                val obj = org.json.JSONObject(it)
                AppColors(obj.getInt("value"),Json.tuning(obj))
            })
    }
    suspend fun session(s: Session?) {
        db.edit {
            if (s?.owner == null) it.remove(autoOwner) else it[autoOwner] = s.owner
            if (s?.inFlight == null) it.remove(pendingStep)
            else it[pendingStep] = Json.tuning(s.inFlight.tuning).put("value",s.inFlight.value).toString()
            if (s == null) {
                it.remove(autoBase); it.remove(autoOwned); it.remove(beforeColors); it.remove(ownedColors)
            } else {
                it[autoBase] = s.baseline; it[autoOwned] = s.owned
                it[beforeColors] = Json.tuning(s.beforeColors).toString()
                it[ownedColors] = Json.tuning(s.ownedColors).toString()
            }
        }
    }
    // Transition checkpoints share this store. Decode the catalog only when the user data changes.
    private data class Payload(val options: String?, val profiles: String?, val original: Int?, val schedule: String?)
    private val reader = RecordReader(db.data.map { data ->
        Payload(data[options],data[collection],data[captured],data[slots])
    }.distinctUntilChanged().map { data ->
        Records(data.options?.let(Json::preferences) ?: Preferences(),
            data.profiles?.let(Json::catalog) ?: Catalog(), data.original, true,
            schedule=schedule(data.schedule))
    }.flowOn(Dispatchers.IO),scope)
    val state = reader.state

    suspend fun ready() = reader.ready()
    fun retry() = reader.retry()
    suspend fun preferences(edit: (Preferences) -> Preferences) {
        db.edit { it[options] = Json.encode(edit(it[options]?.let(Json::preferences) ?: Preferences())) }
    }
    suspend fun catalog(edit: (Catalog) -> Catalog) {
        db.edit { data ->
            val next = edit(data[collection]?.let(Json::catalog) ?: Catalog())
            data[collection] = Json.encode(next)
            if (data[slots] != null) {
                val valid = schedule(data[slots]).filter { next.find(it.profile) != null }
                data[slots] = org.json.JSONObject(valid.associate { it.minute.toString() to it.profile }).toString()
            }
        }
    }
    suspend fun capture(value: Int?) {
        db.edit { if (value == null) it.remove(captured) else it[captured] = value }
    }
    suspend fun transfer(uri: Uri, importing: Boolean, profiles: Boolean) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        if (importing) {
            val text = requireNotNull(resolver.openInputStream(uri)).use { input ->
                val out = ByteArrayOutputStream()
                val block = ByteArray(8192)
                while (true) {
                    val count = input.read(block)
                    if (count < 0) break
                    require(out.size() + count <= if (profiles) 16_777_216 else 2_097_152)
                    out.write(block, 0, count)
                }
                out.toString("UTF-8")
            }
            if (profiles) {
                val c = Json.catalog(text)
                db.edit { it[collection] = Json.encode(c); it.remove(slots) }
            } else {
                val p = Json.preferences(text)
                // A backup is not consent to install packages or join a new release channel.
                preferences { current -> p.copy(updates = current.updates) }
            }
        } else {
            val data = ready()
            val json = if (profiles) Json.encode(data.catalog) else
                org.json.JSONObject(Json.encode(data.prefs)).apply { remove("updates") }.toString()
            requireNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(json) }
        }
    }
}
