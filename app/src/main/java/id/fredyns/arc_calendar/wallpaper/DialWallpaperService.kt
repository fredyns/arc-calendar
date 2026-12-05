package id.fredyns.arc_calendar.wallpaper

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import id.fredyns.arc_calendar.MainActivity
import id.fredyns.arc_calendar.data.AppTheme
import id.fredyns.arc_calendar.data.BackgroundStore
import id.fredyns.arc_calendar.data.DialDataLoader
import id.fredyns.arc_calendar.domain.DialConfig
import id.fredyns.arc_calendar.domain.DialPlanner
import id.fredyns.arc_calendar.render.Backdrop
import id.fredyns.arc_calendar.render.DialRenderer
import id.fredyns.arc_calendar.render.DialSurface
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlin.math.hypot

/**
 * Live wallpaper untuk lockscreen dan/atau home (rencana bagian 11): dial tanpa jarum detik.
 *
 * Hanya bekerja saat terlihat: frame berikutnya dijadwalkan di [DialPlanner.nextBoundary] (ganti menit,
 * awal/akhir event, salat, tanggal), data dimuat ulang saat terlihat dan saat kalender berubah. Saat
 * tersembunyi semua jadwal dan observer dibatalkan. Tap di dalam dial membuka aplikasi; bila HP terkunci,
 * aplikasi meminta buka kunci dulu ([MainActivity.EXTRA_FROM_WALLPAPER]).
 */
class DialWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = DialEngine()

    private inner class DialEngine : Engine() {
        private val config = DialConfig()
        private val planner = DialPlanner(config)
        private val renderer = DialRenderer(resources.displayMetrics.density, DialSurface.WALLPAPER, config)
        private val loader = DialDataLoader(applicationContext, config)
        private val main = Handler(Looper.getMainLooper())
        private val io = Executors.newSingleThreadExecutor()

        private var data: DialDataLoader.Snapshot? = null
        private val backgroundStore = BackgroundStore(applicationContext)
        private var backdrop: Backdrop? = null
        /** Versi gambar latar yang sudah (atau sedang) dimuat; -1 = belum pernah. */
        private var backdropVersion = -1L
        private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private var palette = AppTheme.palette(applicationContext)
        private var visible = false
        private var width = 0
        private var height = 0
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L

        private val frameTask = Runnable { drawFrame() }
        private val reloadTask = Runnable { reload() }
        private val calendarObserver = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                main.removeCallbacks(reloadTask)
                main.postDelayed(reloadTask, 1000)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
        }

        override fun onDestroy() {
            stopUpdates()
            io.shutdownNow()
            super.onDestroy()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                runCatching {
                    contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, calendarObserver)
                }
                drawFrame() // Data lama dulu, lalu digambar ulang setelah data baru dimuat.
                reload()
            } else {
                stopUpdates()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width
            this.height = height
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            stopUpdates()
            super.onSurfaceDestroyed(holder)
        }

        override fun onComputeColors(): WallpaperColors? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
            val p = AppTheme.palette(applicationContext)
            val primary = Color.valueOf(p.background)
            val secondary = Color.valueOf(p.dialFill)
            // Tema gelap: tanpa HINT_SUPPORTS_DARK_TEXT, jam dan notifikasi sistem memakai teks terang.
            // Tema terang: minta teks gelap.
            return if (!p.isDark && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                WallpaperColors(primary, secondary, null, WallpaperColors.HINT_SUPPORTS_DARK_TEXT)
            } else {
                WallpaperColors(primary, secondary, null)
            }
        }

        /** Tap dari launcher (home) dikirim sebagai perintah, bukan MotionEvent. */
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) onTap(x.toFloat(), y.toFloat())
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        /** Tap yang sampai langsung ke wallpaper (misalnya di lockscreen, bila sistem meneruskannya). */
        override fun onTouchEvent(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downAt = SystemClock.uptimeMillis()
                }
                MotionEvent.ACTION_UP -> {
                    val slop = ViewConfiguration.get(applicationContext).scaledTouchSlop
                    val quick = SystemClock.uptimeMillis() - downAt < ViewConfiguration.getLongPressTimeout()
                    if (quick && hypot(event.x - downX, event.y - downY) < slop) onTap(event.x, event.y)
                }
            }
            super.onTouchEvent(event)
        }

        private fun onTap(x: Float, y: Float) {
            if (isPreview) return
            val (cx, cy, radius) = dialGeometry()
            if (hypot(x - cx, y - cy) > radius) return
            startActivity(
                Intent(applicationContext, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_FROM_WALLPAPER, true),
            )
        }

        private fun reload() {
            if (!visible) return
            io.execute {
                val snapshot = runCatching { loader.load() }.getOrNull() ?: return@execute
                main.post {
                    data = snapshot
                    drawFrame()
                }
            }
        }

        private fun stopUpdates() {
            main.removeCallbacks(frameTask)
            main.removeCallbacks(reloadTask)
            runCatching { contentResolver.unregisterContentObserver(calendarObserver) }
        }

        /** Pusat dan jari-jari dial: di tengah layar, lebar 90% sisi terpendek. */
        private fun dialGeometry(): Triple<Float, Float, Float> {
            val size = minOf(width, height) * DIAL_FRACTION
            return Triple(width / 2f, height * DIAL_CENTER_Y, size / 2f)
        }

        private fun drawFrame() {
            main.removeCallbacks(frameTask)
            if (!visible || width == 0 || height == 0) return
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val snapshot = data
            // Jadwal salat dihitung per tanggal; muat ulang saat tanggal berganti.
            if (snapshot != null && snapshot.prayerDate != now.atZone(zone).toLocalDate()) reload()

            val plan = planner.plan(
                now, zone,
                snapshot?.timed.orEmpty(), snapshot?.allDay.orEmpty(), snapshot?.prayers.orEmpty(),
            )
            // Tema dapat berubah dari aplikasi atau dari mode gelap sistem.
            val current = AppTheme.palette(applicationContext)
            if (current != palette) {
                palette = current
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) notifyColorsChanged()
            }
            renderer.palette = palette
            // Gambar latar bisa diganti dari aplikasi kapan saja; muat ulang di thread io bila versinya berubah.
            val version = backgroundStore.version
            if (version != backdropVersion) {
                backdropVersion = version
                io.execute {
                    val loaded = backgroundStore.backdrop()
                    main.post {
                        backdrop = loaded
                        drawFrame()
                    }
                }
            }
            val image = backdrop
            renderer.glass = image?.let {
                DialRenderer.Glass(it.blurred, Backdrop.centerCrop(it.blurred.width, it.blurred.height, width.toFloat(), height.toFloat()))
            }
            val holder = surfaceHolder
            val canvas: Canvas? = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) holder.lockHardwareCanvas() else holder.lockCanvas()
            }.getOrNull()
            if (canvas != null) {
                try {
                    if (image != null) {
                        val m = Backdrop.centerCrop(image.image.width, image.image.height, width.toFloat(), height.toFloat())
                        canvas.drawBitmap(image.image, m, imagePaint)
                        canvas.drawColor(palette.backgroundScrim)
                    } else {
                        canvas.drawColor(palette.background)
                    }
                    val (cx, cy, radius) = dialGeometry()
                    renderer.draw(canvas, plan, cx, cy, radius * 0.94f)
                } finally {
                    holder.unlockCanvasAndPost(canvas)
                }
            }
            val delay = Duration.between(Instant.now(), plan.nextBoundary).toMillis().coerceAtLeast(0) + 20
            main.postDelayed(frameTask, delay)
        }
    }

    private companion object {
        const val DIAL_FRACTION = 0.9f
        const val DIAL_CENTER_Y = 0.5f
    }
}
