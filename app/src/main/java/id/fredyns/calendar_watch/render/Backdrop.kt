package id.fredyns.calendar_watch.render

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.max

/** Gambar latar pilihan pengguna, digambar centerCrop di belakang dial. */
class Backdrop(val image: Bitmap) {

    companion object {
        /** Matrix yang memetakan bitmap [w]×[h] ke area [dstW]×[dstH] seperti scaleType centerCrop. */
        fun centerCrop(w: Int, h: Int, dstW: Float, dstH: Float): Matrix {
            val scale = max(dstW / w, dstH / h)
            return Matrix().apply {
                setScale(scale, scale)
                postTranslate((dstW - w * scale) / 2f, (dstH - h * scale) / 2f)
            }
        }
    }
}
