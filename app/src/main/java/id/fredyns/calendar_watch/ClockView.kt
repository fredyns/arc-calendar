package id.fredyns.calendar_watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import id.fredyns.calendar_watch.domain.AllDayOccurrence
import id.fredyns.calendar_watch.domain.CalendarOccurrence
import id.fredyns.calendar_watch.domain.DialPlanner
import id.fredyns.calendar_watch.domain.PrayerTime
import id.fredyns.calendar_watch.domain.RenderPlan
import id.fredyns.calendar_watch.render.Backdrop
import id.fredyns.calendar_watch.render.DialPalette
import id.fredyns.calendar_watch.render.DialLayer
import id.fredyns.calendar_watch.render.DialRenderer
import id.fredyns.calendar_watch.render.DialSurface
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

    /** Cache bagian dial yang diam; [cacheKey] menyimpan menit dan geometri saat cache digambar. */
    private var cache: Bitmap? = null
    private var cacheKey: CacheKey? = null
    private var cacheDirty = true

    private data class CacheKey(val minute: Long, val cx: Float, val cy: Float, val radius: Float)

    /**
     * Tinggi di atas paddingTop yang tidak boleh ditimpa dial (baris tombol). Dial tetap di tengah area
     * selama muat; bila area pendek, dial mengecil dan turun agar tidak berada di bawah tombol.
     */
    var topReserve: Int = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    init {
        setPalette(DialPalette.DARK)
    }

    fun setPalette(palette: DialPalette) {
        this.palette = palette
        renderer.palette = palette
        updateBackground()
    }

    /**
     * Gambar latar yang dipasang di belakang view ini. Bila ada, view transparan dan dasar dial hanya
     * lapisan warna tembus tanpa blur. Null = dial dan latar warna solid.
     */
    fun setBackdrop(backdrop: Backdrop?) {
        this.backdrop = backdrop
        updateBackground()
    }

    private fun updateBackground() {
        // Dengan gambar latar, view ini transparan agar gambar di host terlihat.
        if (backdrop != null) setBackgroundColor(Color.TRANSPARENT) else setBackgroundColor(palette.background)
        cacheDirty = true
        invalidate()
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
        val minTop = paddingTop + topReserve
        val size = minOf(width - paddingLeft - paddingRight, height - minTop - paddingBottom)
        val radius = size / 2f * 0.94f
        val cx = paddingLeft + (width - paddingLeft - paddingRight) / 2f
        val cy = maxOf(paddingTop + (height - paddingTop - paddingBottom) / 2f, minTop + size / 2f)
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
            renderer.hasBackdrop = backdrop != null
            renderer.draw(Canvas(bitmap), p, cx, cy, radius, DialLayer.UNDER_HANDS)
            cacheKey = key
            cacheDirty = false
        }
        return bitmap
    }

    override fun onDetachedFromWindow() {
        stop()
        cache?.recycle()
        cache = null
        cacheKey = null
        super.onDetachedFromWindow()
    }
}
