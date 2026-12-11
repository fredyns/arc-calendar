package id.fredyns.calendar_watch.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import id.fredyns.calendar_watch.render.Backdrop
import java.io.File
import kotlin.math.max

/**
 * Gambar latar pilihan pengguna untuk aplikasi dan lockscreen. Gambar disalin (diperkecil ke ukuran layar,
 * orientasi EXIF diterapkan) ke penyimpanan aplikasi, sehingga tidak bergantung pada izin akses ke file aslinya.
 * Jalankan [save] dan [backdrop] di luar main thread.
 */
class BackgroundStore(context: Context) {

    private val app = context.applicationContext
    private val file get() = File(app.filesDir, FILE_NAME)
    private val prefs = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    /** Naik setiap gambar diganti atau dihapus; dipakai wallpaper untuk tahu kapan memuat ulang. */
    val version: Long get() = prefs.getLong(KEY_VERSION, 0L)

    val hasImage: Boolean get() = file.exists()

    /** Salin gambar dari [uri] dengan sisi terpanjang paling besar [maxSide] px. */
    fun save(uri: Uri, maxSide: Int): Boolean {
        val bitmap = runCatching { decode(uri, maxSide) }.getOrNull() ?: return false
        val tmp = File(app.filesDir, "$FILE_NAME.tmp")
        val ok = runCatching {
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }.getOrDefault(false)
        bitmap.recycle()
        if (!ok || !tmp.renameTo(file)) {
            tmp.delete()
            return false
        }
        bump()
        return true
    }

    fun clear() {
        file.delete()
        bump()
    }

    /** Gambar dan versi buramnya; dibagi antara aplikasi dan wallpaper (satu proses) agar tidak dimuat dua kali. */
    fun backdrop(): Backdrop? = synchronized(Cache) {
        val v = version
        if (Cache.version == v) return Cache.backdrop
        val loaded = if (file.exists()) {
            runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.let { Backdrop(it) }
        } else {
            null
        }
        Cache.version = v
        Cache.backdrop = loaded
        loaded
    }

    private fun bump() {
        prefs.edit().putLong(KEY_VERSION, System.currentTimeMillis()).apply()
    }

    private fun decode(uri: Uri, maxSide: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(app.contentResolver, uri)
            // ImageDecoder menerapkan orientasi EXIF sendiri.
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSide) {
                    val scale = maxSide.toFloat() / longest
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        }
        val resolver = app.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val longest = max(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= maxSide) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val rotation = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val scale = minOf(1f, maxSide.toFloat() / max(decoded.width, decoded.height))
        if (rotation == 0f && scale == 1f) return decoded
        val m = Matrix().apply {
            postScale(scale, scale)
            postRotate(rotation)
        }
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
            if (it !== decoded) decoded.recycle()
        }
    }

    private object Cache {
        var version = -1L
        var backdrop: Backdrop? = null
    }

    private companion object {
        const val FILE_NAME = "background.jpg"
        const val KEY_VERSION = "background_version"
    }
}
