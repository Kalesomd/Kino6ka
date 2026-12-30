package io.github.kalesomd.hdrezka

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Управляемый кэш уменьшенных обложек (FR-11, FR-14).
 * Хранит только собственные файлы в cacheDir/library_posters, лимит 50 МиБ,
 * загрузка без cookies с проверкой каждого редиректа и лимитов.
 */
class PosterCache(
    private val dir: File,
    private val limitBytes: Long = POSTER_CACHE_LIMIT_BYTES,
) {
    /** Поколение очистки: загрузки, начатые до clear(), не дописывают файлы после неё. */
    private var generation = 0L

    @Synchronized
    fun dir(): File = dir

    @Synchronized
    fun sizeBytes(): Long {
        val files = dir.listFiles() ?: return 0L
        var total = 0L
        for (file in files) {
            if (file.isFile) total += file.length().coerceAtLeast(0L)
        }
        return total
    }

    @Synchronized
    fun fileCount(): Int = dir.listFiles()?.count { it.isFile } ?: 0

    @Synchronized
    fun fileFor(url: String): File = File(dir, sha256(url) + ".thumb")

    fun load(url: String): Bitmap? {
        val safeUrl = UrlPolicy.validatePosterUrl(url) ?: return null
        val file = fileFor(safeUrl)
        var loadGeneration = 0L
        synchronized(this) {
            loadGeneration = generation
            if (file.isFile) {
                val cached = decodeBitmap(file)
                if (cached != null) {
                    file.setLastModified(System.currentTimeMillis())
                    return cached
                }
                // Повреждённая миниатюра не должна делать запись недоступной.
                file.delete()
            }
        }
        val bytes = download(safeUrl) ?: return null
        val bitmap = decodeThumbnail(bytes) ?: return null
        synchronized(this) {
            if (loadGeneration != generation) return null
            return storeThumbnailLocked(file, bitmap)
        }
    }

    /** Декодирует и сохраняет уже полученные байты изображения; используется и в тестах. */
    fun storeThumbnail(url: String, bytes: ByteArray): Bitmap? {
        val safeUrl = UrlPolicy.validatePosterUrl(url) ?: return null
        val bitmap = decodeThumbnail(bytes) ?: return null
        val target = fileFor(safeUrl)
        synchronized(this) {
            return storeThumbnailLocked(target, bitmap)
        }
    }

    private fun storeThumbnailLocked(target: File, bitmap: Bitmap): Bitmap? {
        try {
            if (!dir.exists()) dir.mkdirs()
            val temp = File(dir, target.name + ".tmp")
            FileOutputStream(temp).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                return null
            }
            target.setLastModified(System.currentTimeMillis())
        } catch (e: Exception) {
            return null
        }
        trimToLimitLocked()
        return bitmap
    }

    @Synchronized
    internal fun trimToLimit(): Boolean = trimToLimitLocked()

    private fun trimToLimitLocked(): Boolean {
        val files = dir.listFiles()?.filter { it.isFile }?.toMutableList() ?: return true
        var total = files.sumOf { it.length().coerceAtLeast(0L) }
        if (total <= limitBytes) return true
        files.sortBy { it.lastModified() }
        var ok = true
        for (file in files) {
            if (total <= limitBytes) break
            val length = file.length().coerceAtLeast(0L)
            if (file.delete()) total -= length else ok = false
        }
        return ok
    }

    /** Удаляет только файлы в собственном подкаталоге; не трогает корневые каталоги. */
    @Synchronized
    fun clear(): Boolean {
        generation++
        val files = dir.listFiles() ?: return true
        var ok = true
        for (file in files) {
            if (file.isFile) {
                if (!file.delete()) ok = false
            }
        }
        return ok
    }

    internal fun decodeThumbnail(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        } catch (e: Throwable) {
            return null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth > POSTER_MAX_DIMENSION || bounds.outHeight > POSTER_MAX_DIMENSION) return null
        var sample = 1
        while (bounds.outWidth / sample > POSTER_THUMB_MAX_SIDE * 2 ||
            bounds.outHeight / sample > POSTER_THUMB_MAX_SIDE * 2
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (e: Throwable) {
            return null
        } ?: return null
        val maxSide = maxOf(decoded.width, decoded.height)
        if (maxSide <= POSTER_THUMB_MAX_SIDE) return decoded
        val ratio = POSTER_THUMB_MAX_SIDE.toFloat() / maxSide.toFloat()
        val width = (decoded.width * ratio).toInt().coerceAtLeast(1)
        val height = (decoded.height * ratio).toInt().coerceAtLeast(1)
        return try {
            Bitmap.createScaledBitmap(decoded, width, height, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } catch (e: Throwable) {
            null
        }
    }

    private fun decodeBitmap(file: File): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            if (bounds.outWidth > POSTER_THUMB_MAX_SIDE * 2 || bounds.outHeight > POSTER_THUMB_MAX_SIDE * 2) return null
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (e: Throwable) {
            null
        }
    }

    private fun download(startUrl: String): ByteArray? {
        var current = startUrl
        var redirects = 0
        while (true) {
            val connection = try {
                URL(current).openConnection() as HttpURLConnection
            } catch (e: Exception) {
                return null
            }
            try {
                connection.connectTimeout = POSTER_TIMEOUT_CONNECT_MS
                connection.readTimeout = POSTER_TIMEOUT_READ_MS
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "image/*")
                connection.setRequestProperty("User-Agent", "HDrezkaTV/${BuildConfig.VERSION_NAME}")
                val code = connection.responseCode
                if (code in 300..399) {
                    if (++redirects > POSTER_MAX_REDIRECTS) return null
                    val location = connection.getHeaderField("Location") ?: return null
                    val resolved = runCatching { URL(URL(current), location).toString() }.getOrNull() ?: return null
                    val safeNext = UrlPolicy.validatePosterUrl(resolved) ?: return null
                    current = safeNext
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) return null
                val contentLength = connection.contentLengthLong
                if (contentLength > POSTER_MAX_BYTES) return null
                connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > POSTER_MAX_BYTES) return null
                        out.write(buffer, 0, read)
                    }
                    return out.toByteArray()
                }
            } catch (e: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        const val DIRECTORY_NAME = "library_posters"

        fun from(context: Context): PosterCache =
            PosterCache(File(context.applicationContext.cacheDir, DIRECTORY_NAME))
    }
}
