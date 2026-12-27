package app.spectra.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.net.URI
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal class InvalidUpdate : IOException()
internal class WifiRequired : IOException()
internal class RateLimited : IOException()

internal fun ByteArray.sha256Text() = joinToString("") { "%02x".format(it.toInt() and 255) }

internal class GitHub(private val context: Context) {
    private val network get() = context.getSystemService(ConnectivityManager::class.java)

    private fun wifi(): Network {
        val active = network.activeNetwork ?: throw WifiRequired()
        if (network.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true)
            throw WifiRequired()
        return active
    }

    private suspend fun read(url: String, onWifi: Boolean, block: suspend (InputStream) -> Unit) {
        val binding = if (onWifi) wifi() else null
        var uri = URI(url)
        repeat(4) {
            currentCoroutineContext().ensureActive()
            val connection = (binding?.openConnection(uri.toURL()) ?: uri.toURL().openConnection()) as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 25_000
                connection.useCaches = false
                connection.setRequestProperty("User-Agent","Spectra-Android")
                connection.setRequestProperty("Accept",if (url == FEED) "application/vnd.github+json" else "application/octet-stream")
                when (connection.responseCode) {
                    301,302,303,307,308 -> {
                        if (url == FEED) throw InvalidUpdate()
                        val location = connection.getHeaderField("Location") ?: throw InvalidUpdate()
                        uri = URI(location)
                        if (!Releases.trustedRedirect(uri)) throw InvalidUpdate()
                    }
                    403,429 -> throw RateLimited()
                    200 -> {
                        connection.inputStream.buffered().use { block(it) }
                        return
                    }
                    else -> throw IOException()
                }
            } finally { connection.disconnect() }
        }
        throw InvalidUpdate()
    }

    suspend fun history(): String {
        val output = ByteArrayOutputStream()
        read(FEED,false) { source ->
            val bytes = ByteArray(16384)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = source.read(bytes)
                if (count < 0) break
                if (output.size()+count > 4_194_304) throw IOException()
                output.write(bytes,0,count)
            }
        }
        return output.toString("UTF-8")
    }

    suspend fun download(release: Release, destination: File, wifiOnly: Boolean, progress: (Int) -> Unit) {
        val asset = release.asset ?: throw InvalidUpdate()
        val tmp = File(destination.parentFile, "download.part.apk")
        try {
            read(asset.url,wifiOnly) { source ->
                val buffer = ByteArray(65536)
                var downloaded = 0L
                tmp.outputStream().use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = source.read(buffer)
                        if (n < 0) break
                        downloaded += n
                        if (downloaded > asset.size) throw InvalidUpdate()
                        out.write(buffer,0,n)
                        progress((100L * downloaded / asset.size).toInt())
                    }
                    out.fd.sync()
                }
            }
            if (!verified(tmp,release)) throw InvalidUpdate()
            if (!tmp.renameTo(destination)) throw IOException()
        } finally { tmp.delete() }
    }

    // The signing API is optional. If absent, getPackageArchiveInfo also collected legacy signatures.
    @android.annotation.SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val actual = try { info.signingInfo?.apkContentsSigners }
        catch (_: LinkageError) { null }
        return (actual ?: info.signatures)?.map { it.toCharsString() }?.toSet().orEmpty()
    }

    /** Recheck private storage before every install. Android also checks the signature on commit. */
    @Suppress("DEPRECATION")
    fun verified(apk: File, release: Release): Boolean {
        val asset = release.asset ?: return false
        if (!apk.isFile || apk.length() != asset.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().buffered().use { stream ->
            val bytes = ByteArray(65536)
            while (true) {
                val n = stream.read(bytes)
                if (n < 0) break
                digest.update(bytes,0,n)
            }
        }
        if (digest.digest().sha256Text() != asset.hash) return false
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
        val offered = pm.getPackageArchiveInfo(apk.absolutePath,flags) ?: return false
        val installed = pm.getPackageInfo(context.packageName,flags)
        return isSelfUpdate(offered.packageName,context.packageName,offered.versionName,release.name,
            PackageInfoCompat.getLongVersionCode(offered),PackageInfoCompat.getLongVersionCode(installed),
            signers(offered),signers(installed))
    }
}
