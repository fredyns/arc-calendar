package id.fredyns.arc_calendar

import android.content.Context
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
import id.fredyns.arc_calendar.render.DialRenderer
import java.time.Clock
import java.time.ZoneId

/** Halaman jam di dalam aplikasi: jarum detik tampil, tick tiap 1 detik saat berjalan. */
class ClockView(context: Context, private val clock: Clock = Clock.systemUTC()) : View(context) {

    private val planner = DialPlanner()
    private val renderer = DialRenderer(resources.displayMetrics.density)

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
        val b = backdrop
        val host = backdropHost
        renderer.glass = if (b != null && host != null && host.width > 0) glassFor(b, host) else null
        renderer.draw(canvas, p, cx, cy, radius, showSecondHand = true)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
