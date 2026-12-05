package id.fredyns.arc_calendar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import id.fredyns.arc_calendar.domain.AllDayOccurrence
import id.fredyns.arc_calendar.domain.CalendarOccurrence
import id.fredyns.arc_calendar.domain.DialPlanner
import id.fredyns.arc_calendar.domain.PrayerTime
import id.fredyns.arc_calendar.domain.RenderPlan
import id.fredyns.arc_calendar.render.Backdrop
import id.fredyns.arc_calendar.render.DialPalette
import id.fredyns.arc_calendar.render.DialLayer
import id.fredyns.arc_calendar.render.DialRenderer
import id.fredyns.arc_calendar.render.DialSurface
import java.time.Clock
import java.time.ZoneId

/**
 * Halaman jam di dalam aplikasi: jarum detik tampil, tick tiap 1 detik saat berjalan.
 *
 * Bagian dial yang diam (dasar, kaca, busur, teks, tick, angka) digambar ke bitmap cache dan hanya diperbarui
 * saat menit berganti, data/tema/latar berubah, atau ukuran berubah. Tiap detik cukup menempel cache lalu
 * menggambar jarum, tutup pusat, dan titik salat di atasnya.
 */
class ClockView(context: Context, private val clock: Clock = Clock.systemUTC()) : View(context) {

    private val planner = DialPlanner()
    private val renderer = DialRenderer(resources.displayMetrics.density, DialSurface.APP)

    private var timed: List<CalendarOccurrence> = emptyList()
    private var allDay: List<AllDayOccurrence> = emptyList()
    private var prayers: List<PrayerTime> = emptyList()
    private var plan: RenderPlan? = null
    private var running = false

    /** Dipanggil tiap tick dengan plan terbaru; dipakai Activity untuk pemicu cek lokasi. */
    var onTick: ((RenderPlan) -> Unit)? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            rebuild()
            val millis = clock.millis()
            val delay = 1000L - millis % 1000L
            postDelayed(this, delay)
        }
    }

    private var palette = DialPalette.DARK
    private var backdrop: Backdrop? = null
    private var backdropHost: View? = null
    private val hostLocation = IntArray(2)
    private val ownLocation = IntArray(2)

    /** Cache bagian dial yang diam; [cacheKey] menyimpan menit dan geometri saat cache digambar. */
    private var cache: Bitmap? = null
    private var cacheKey: CacheKey? = null
    private var cacheDirty = true

    private data class CacheKey(val minute: Long, val cx: Float, val cy: Float, val radius: Float)

    init {
        setPalette(DialPalette.DARK)
    }

    fun setPalette(palette: DialPalette) {
        this.palette = palette
        renderer.palette = palette
        updateBackground()
    }

    /**
     * Gambar latar yang dipasang di [host] (centerCrop, memenuhi host). Dial memakai versi buramnya
     * sebagai kaca, disejajarkan dengan posisi view ini di dalam host. Null = dial dan latar warna solid.
     */
    fun setBackdrop(backdrop: Backdrop?, host: View?) {
        this.backdrop = backdrop
        backdropHost = host
        updateBackground()
    }

    private fun updateBackground() {
        // Dengan gambar latar, view ini transparan agar gambar di host terlihat.
        if (backdrop != null) setBackgroundColor(Color.TRANSPARENT) else setBackgroundColor(palette.background)
        cacheDirty = true
        invalidate()
    }

    private fun glassFor(b: Backdrop, host: View): DialRenderer.Glass {
        host.getLocationInWindow(hostLocation)
        getLocationInWindow(ownLocation)
        val matrix = Backdrop.centerCrop(b.blurred.width, b.blurred.height, host.width.toFloat(), host.height.toFloat())
        matrix.postTranslate((hostLocation[0] - ownLocation[0]).toFloat(), (hostLocation[1] - ownLocation[1]).toFloat())
        return DialRenderer.Glass(b.blurred, matrix)
    }

    fun setData(timed: List<CalendarOccurrence>, allDay: List<AllDayOccurrence>, prayers: List<PrayerTime>) {
        this.timed = timed
        this.allDay = allDay
        this.prayers = prayers
        cacheDirty = true
        rebuild()
    }

    fun start() {
        if (running) return
        running = true
        removeCallbacks(ticker)
        post(ticker)
    }

    fun stop() {
        running = false
        removeCallbacks(ticker)
    }

    private fun rebuild() {
        val now = clock.instant()
        val p = planner.plan(now, ZoneId.systemDefault(), timed, allDay, prayers)
        plan = p
        onTick?.invoke(p)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val p = plan ?: return
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom)
        val radius = size / 2f * 0.94f
        val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        val cy = paddingTop + (height - paddingTop - paddingBottom) / 2f
        if (width <= 0 || height <= 0) return
        val key = CacheKey(p.now.epochSecond / 60, cx, cy, radius)
        val bitmap = staticLayer(p, key, cx, cy, radius)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        renderer.draw(canvas, p, cx, cy, radius, DialLayer.HANDS_AND_OVER)
    }

    /** Bitmap bagian dial yang diam, digambar ulang hanya bila [key] berubah atau cache ditandai kotor. */
    private fun staticLayer(p: RenderPlan, key: CacheKey, cx: Float, cy: Float, radius: Float): Bitmap {
        var bitmap = cache
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            bitmap?.recycle()
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            cache = bitmap
            cacheDirty = true
        }
        if (cacheDirty || key != cacheKey) {
            bitmap.eraseColor(Color.TRANSPARENT)
            val b = backdrop
            val host = backdropHost
            renderer.glass = if (b != null && host != null && host.width > 0) glassFor(b, host) else null
            renderer.draw(Canvas(bitmap), p, cx, cy, radius, DialLayer.UNDER_HANDS)
            cacheKey = key
            cacheDirty = false
        }
        return bitmap
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Posisi view di host ikut berubah, jadi kaca buram perlu disejajarkan ulang.
        cacheDirty = true
    }

    override fun onDetachedFromWindow() {
        stop()
        cache?.recycle()
        cache = null
        cacheKey = null
        super.onDetachedFromWindow()
    }
}
