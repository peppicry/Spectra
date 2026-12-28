package app.spectra.data

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream

/** No broad media permission or persisted URI grants. */
fun ContentResolver.document(uri: Uri, limit: Int): ByteArray {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    return requireNotNull(openInputStream(uri)).use { input ->
        val output = ByteArrayOutputStream()
        val block = ByteArray(8192)
        while (true) {
            val count = input.read(block)
            if (count < 0) break
            require(count > 0 && output.size()+count <= limit)
            output.write(block,0,count)
        }
        output.toByteArray()
    }
}
