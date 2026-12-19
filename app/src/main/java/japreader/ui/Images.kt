package japreader.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Pictures from the web (news photos), kept in memory and in the app's cache
 * folder (cache/images, at most [DISK_LIMIT]; Android may also clear it), so each is
 * downloaded once. Fetched only for screens you open.
 */
object Images {
    private val memory = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val downloads = Semaphore(4)
    /** One lock per picture, so two screens asking for it at once download it once. */
    private val locks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private const val DISK_LIMIT = 40L * 1024 * 1024

    suspend fun load(context: Context, url: String, maxWidthPx: Int): ImageBitmap? {
        val key = "$url@$maxWidthPx"
        memory.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val file = file(context, url)
                if (!file.exists()) locks.getOrPut(url) { kotlinx.coroutines.sync.Mutex() }.withLock {
                    if (!file.exists()) downloads.withPermit { download(url, file) }
                }
                decode(file, maxWidthPx)?.also { memory.put(key, it) }
            }.getOrNull()
        }
    }

    private fun file(context: Context, url: String): File {
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.cacheDir, "images").apply { mkdirs() }, name)
    }

    private fun download(url: String, file: File) {
        val conn = japreader.openHttp(url)
        val tmp = File.createTempFile(file.name, ".part", file.parentFile)
        try {
            if (conn.responseCode != 200) return
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(file)
        } finally {
            tmp.delete()
            conn.disconnect()
        }
        trim(file.parentFile ?: return)
    }

    /** Oldest pictures go first once the folder is over [DISK_LIMIT]. */
    private fun trim(dir: File) {
        val files = dir.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= DISK_LIMIT) break
            total -= f.length()
            f.delete()
        }
    }

    private fun decode(file: File, maxWidthPx: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) {
            file.delete()
            return null
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidthPx) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        return bitmap?.asImageBitmap()
    }
}

/** A web picture; a plain grey box while it loads (or if it can't). */
@Composable
fun NetImage(url: String, modifier: Modifier = Modifier, maxWidthPx: Int = 1080, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, url, maxWidthPx) { value = Images.load(context, url, maxWidthPx) }
    val img = image
    if (img != null) Image(img, contentDescription = null, contentScale = contentScale, modifier = modifier)
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}
