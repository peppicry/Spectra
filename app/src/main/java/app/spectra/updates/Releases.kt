package app.spectra.updates

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

const val REPOSITORY = "https://github.com/peppicry/Spectra"
internal const val FEED = "https://api.github.com/repos/peppicry/Spectra/releases?per_page=100"
internal const val MAX_BYTES = 128L * 1024 * 1024

data class UpdateOptions(
    val automatic: Boolean = true,
    val download: Boolean = true,
    val wifiOnly: Boolean = true,
    val install: Boolean = false,
    val beta: Boolean = false
)

private val tagPattern = Regex("""v?(\d{1,9})\.(\d{1,9})\.(\d{1,9})(?:-([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*))?""")
data class Version(val numbers: List<Int>, val suffix: List<String>) : Comparable<Version> {
    override fun compareTo(other: Version): Int {
        for (i in 0..2) {
            val result = numbers[i].compareTo(other.numbers[i])
            if (result != 0) return result
        }
        if (suffix.isEmpty() || other.suffix.isEmpty()) return suffix.isEmpty().compareTo(other.suffix.isEmpty())
        for ((a,b) in suffix.zip(other.suffix)) {
            val numericA = a.all { it in '0'..'9' }
            val numericB = b.all { it in '0'..'9' }
            val result = when {
                numericA && numericB && a.length != b.length -> a.length.compareTo(b.length)
                numericA != numericB -> numericB.compareTo(numericA)
                else -> a.compareTo(b)
            }
            if (result != 0) return result
        }
        return suffix.size.compareTo(other.suffix.size)
    }

    companion object {
        fun parse(tag: String): Version? {
            if (tag.length > 72) return null
            val v = tagPattern.matchEntire(tag)?.groupValues ?: return null
            val suffix = v[4].takeIf(String::isNotBlank)?.split('.') ?: emptyList()
            return Version((1..3).map { v[it].toInt() },suffix)
        }
    }
}

data class UpdateAsset(val url: String, val size: Long, val hash: String)
data class Release(val tag: String, val beta: Boolean, val notes: String, val asset: UpdateAsset?,
                   val pendingAsset: Boolean = false) {
    val name get() = tag.removePrefix("v")
    val version = requireNotNull(Version.parse(tag))
    val link get() = "$REPOSITORY/releases/tag/$tag"
}

object Releases {
    fun read(text: String): List<Release> {
        val array = JSONArray(text)
        return (0 until array.length()).mapNotNull { i ->
            val item = array.getJSONObject(i)
            val tag = item.optString("tag_name")
            val version = Version.parse(tag) ?: return@mapNotNull null
            if (item.optBoolean("draft", true)) return@mapNotNull null
            val beta = item.optBoolean("prerelease",true) || version.suffix.isNotEmpty()
            val notes = item.optString("body","").lineSequence()
                .filterNot { it.startsWith("~~~") || it.matches(Regex("[a-fA-F0-9]{64}")) }
                .map { it.trim().trimStart('#').trim().replace("**","") }
                .filter { it.isNotBlank() && !it.startsWith("[") && !it.startsWith("SHA-256") && !it.startsWith("```") }
                .take(6).joinToString("\n").take(1100)
            val name = "Spectra-" + tag.removePrefix("v") + "-release.apk"
            val entries = item.optJSONArray("assets") ?: JSONArray()
            val files = (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
                .filter { it.optString("name") == name && it.optString("state") == "uploaded" }
            Release(tag,beta,notes,files.singleOrNull()?.let { asset(it,tag,name) },pendingAsset=files.isEmpty())
        }.distinctBy { it.tag }.sortedByDescending { it.version }
    }

    private fun asset(file: JSONObject, tag: String, name: String): UpdateAsset? {
        val expected = "$REPOSITORY/releases/download/$tag/$name"
        val size = file.optLong("size")
        val digest = file.optString("digest")
        if (size !in 1..MAX_BYTES || !digest.matches(Regex("sha256:[0-9a-f]{64}")) ||
            file.optString("browser_download_url") != expected) return null
        return UpdateAsset(expected,size,digest.substringAfter(':'))
    }

    fun next(history: List<Release>, installed: String, beta: Boolean): Release? {
        val current = Version.parse(installed) ?: return null
        return history.filter { it.version > current && (beta || !it.beta) }.maxByOrNull { it.version }
    }

    fun trustedRedirect(destination: URI): Boolean =
        destination.scheme == "https" && destination.userInfo == null && destination.fragment == null &&
            destination.port in listOf(-1,443) &&
            destination.host in setOf("release-assets.githubusercontent.com","objects.githubusercontent.com",
                "github-releases.githubusercontent.com")
}

internal fun isSelfUpdate(actualPackage: String?, expectedPackage: String, name: String?, expectedName: String,
                          offeredCode: Long, installedCode: Long, signatures: Set<String>, current: Set<String>): Boolean =
    actualPackage == expectedPackage && name == expectedName && offeredCode > installedCode &&
        current.isNotEmpty() && signatures == current
