package id.fredyns.arc_calendar.render

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Gambar latar beserta versi buramnya untuk kaca dial. Blur dibuat sekali: gambar diperkecil lalu
 * di-box-blur tiga kali (mendekati Gaussian), dan saat digambar diperbesar dengan filter bilinear.
 */
class Backdrop(val image: Bitmap) {

    val blurred: Bitmap = blur(image)

    companion object {
        /** Lebar gambar buram terhadap gambar asli. */
        private const val DOWNSCALE = 10
        private const val BLUR_RADIUS = 3
        private const val BLUR_PASSES = 3

        /** Matrix yang memetakan bitmap [w]×[h] ke area [dstW]×[dstH] seperti scaleType centerCrop. */
        fun centerCrop(w: Int, h: Int, dstW: Float, dstH: Float): Matrix {
            val scale = max(dstW / w, dstH / h)
            return Matrix().apply {
                setScale(scale, scale)
                postTranslate((dstW - w * scale) / 2f, (dstH - h * scale) / 2f)
            }
        }

        private fun blur(source: Bitmap): Bitmap {
            val w = (source.width / DOWNSCALE).coerceAtLeast(1)
            val h = (source.height.toFloat() * w / source.width).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(source, w, h, true).copy(Bitmap.Config.ARGB_8888, true)
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            val tmp = IntArray(w * h)
            repeat(BLUR_PASSES) {
                boxBlur(pixels, tmp, w, h, horizontal = true)
                boxBlur(tmp, pixels, w, h, horizontal = false)
            }
            small.setPixels(pixels, 0, w, 0, 0, w, h)
            return small
        }

        /** Rata-rata bergerak sepanjang baris atau kolom; tepi memakai piksel terdekat. */
        private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val length = if (horizontal) w else h
            val r = BLUR_RADIUS
            val count = 2 * r + 1
            for (line in 0 until lines) {
                fun at(i: Int): Int {
                    val c = i.coerceIn(0, length - 1)
                    return if (horizontal) src[line * w + c] else src[c * w + line]
                }
                var a = 0; var red = 0; var g = 0; var b = 0
                for (i in -r..r) {
                    val p = at(i)
                    a += p ushr 24; red += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
                }
                for (i in 0 until length) {
                    val out = ((a / count) shl 24) or ((red / count) shl 16) or ((g / count) shl 8) or (b / count)
                    if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                    val add = at(i + r + 1)
                    val remove = at(i - r)
                    a += (add ushr 24) - (remove ushr 24)
                    red += ((add shr 16) and 0xFF) - ((remove shr 16) and 0xFF)
                    g += ((add shr 8) and 0xFF) - ((remove shr 8) and 0xFF)
                    b += (add and 0xFF) - (remove and 0xFF)
                }
            }
        }
    }
}
