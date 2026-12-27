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
import java.io.ByteArrayOutputStream

private val Context.store by preferencesDataStore("spectra")

data class Records(val prefs: Preferences = Preferences(), val catalog: Catalog = Catalog(),
                   val original: Int? = null, val ready: Boolean = false)

class Repository(private val context: Context, scope: CoroutineScope) {
    private val options = stringPreferencesKey("settings")
    private val collection = stringPreferencesKey("catalog")
    private val captured = intPreferencesKey("original")
    private val autoBase = intPreferencesKey("auto_base")
    private val autoOwned = intPreferencesKey("auto_owned")
    private val beforeColors = stringPreferencesKey("auto_before_colors")
    private val ownedColors = stringPreferencesKey("auto_owned_colors")
    private val db = context.store
    suspend fun session(): Session? {
        val d = db.data.first()
        return Session(d[autoBase] ?: return null, d[autoOwned] ?: return null,
            d[beforeColors]?.let { Json.tuning(org.json.JSONObject(it)) } ?: Tuning(),
            d[ownedColors]?.let { Json.tuning(org.json.JSONObject(it)) } ?: Tuning())
    }
    suspend fun session(s: Session?) {
        db.edit {
            if (s == null) {
                it.remove(autoBase); it.remove(autoOwned); it.remove(beforeColors); it.remove(ownedColors)
            } else {
                it[autoBase] = s.baseline; it[autoOwned] = s.owned
                it[beforeColors] = Json.tuning(s.beforeColors).toString()
                it[ownedColors] = Json.tuning(s.ownedColors).toString()
            }
        }
    }
    val error = MutableStateFlow(false)
    val state = db.data.map { data ->
        Records(data[options]?.let(Json::preferences) ?: Preferences(),
            data[collection]?.let(Json::catalog) ?: Catalog(), data[captured], true)
    }.catch { error.value = true }.flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, Records())

    suspend fun ready() = state.first { it.ready }
    suspend fun preferences(edit: (Preferences) -> Preferences) {
        db.edit { it[options] = Json.encode(edit(it[options]?.let(Json::preferences) ?: Preferences())) }
    }
    suspend fun catalog(edit: (Catalog) -> Catalog) {
        db.edit { it[collection] = Json.encode(edit(it[collection]?.let(Json::catalog) ?: Catalog())) }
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
                    require(out.size() + count <= 2_097_152)
                    out.write(block, 0, count)
                }
                out.toString("UTF-8")
            }
            if (profiles) {
                val c = Json.catalog(text)
                catalog { c }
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
