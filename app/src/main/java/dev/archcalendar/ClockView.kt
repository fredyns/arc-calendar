package dev.archcalendar

import android.content.Context
import android.graphics.Canvas
import android.view.View
import dev.archcalendar.domain.AllDayOccurrence
import dev.archcalendar.domain.CalendarOccurrence
import dev.archcalendar.domain.DialPlanner
import dev.archcalendar.domain.PrayerTime
import dev.archcalendar.domain.RenderPlan
import dev.archcalendar.render.DialPalette
import dev.archcalendar.render.DialRenderer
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

    init {
        setPalette(DialPalette.DARK)
    }

    fun setPalette(palette: DialPalette) {
        renderer.palette = palette
        setBackgroundColor(palette.background)
        invalidate()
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
        renderer.draw(canvas, p, cx, cy, radius, showSecondHand = true)
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
