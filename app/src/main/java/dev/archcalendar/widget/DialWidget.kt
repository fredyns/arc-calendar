package dev.archcalendar.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import dev.archcalendar.MainActivity
import dev.archcalendar.R
import dev.archcalendar.data.CalendarAccounts
import dev.archcalendar.data.CalendarSource
import dev.archcalendar.data.LocationSource
import dev.archcalendar.domain.DialConfig
import dev.archcalendar.domain.DialPlanner
import dev.archcalendar.domain.PrayerCalculator
import dev.archcalendar.domain.RenderPlan
import dev.archcalendar.render.DialLayer
import dev.archcalendar.render.DialRenderer
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlin.math.ceil

/**
 * Widget layar utama (rencana bagian 11): dial tanpa jarum detik.
 *
 * Lapisan: bitmap bawah (dasar, busur kalender, rim, teks, tick, angka) dipasang sebagai dial `AnalogClock`,
 * jarum jam dan menit digerakkan sistem sehingga selalu tepat, lalu bitmap atas (tutup pusat, titik salat)
 * di ImageView.
 * Bitmap diperbarui di batas berikutnya (event, salat, tanggal) atau tiap 5 menit, memakai alarm inexact
 * non-wakeup: tidak membangunkan HP saat layar mati.
 */
class DialWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        refresh(context)

    override fun onDisabled(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(refreshIntent(context))
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> refresh(context)
            else -> super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context) {
        val pending = goAsync()
        executor.execute {
            try {
                updateAll(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_REFRESH = "dev.archcalendar.widget.REFRESH"
        private val WIDGET_STEP: Duration = Duration.ofMinutes(5)
        private const val DEFAULT_SIZE_DP = 220
        /** Batas sisi bitmap agar total bitmap RemoteViews jauh di bawah batas memori widget. */
        private const val MAX_SIZE_PX = 720

        private val executor = Executors.newSingleThreadExecutor()

        /** Minta widget menggambar ulang, misalnya setelah aplikasi memuat ulang kalender. */
        fun requestRefresh(context: Context) {
            if (ids(context).isEmpty()) return
            context.sendBroadcast(Intent(context, DialWidget::class.java).setAction(ACTION_REFRESH))
        }

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, DialWidget::class.java))

        private fun updateAll(context: Context) {
            // Jarum kustom AnalogClock lewat RemoteViews baru ada sejak API 31; receiver juga hanya aktif di 31+.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val manager = AppWidgetManager.getInstance(context)
            val ids = ids(context)
            if (ids.isEmpty()) return

            val config = DialConfig()
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val calendar = CalendarSource(context).load(
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(2)),
                CalendarAccounts(context).hiddenCalendarIds,
            )
            val point = LocationSource(context, config).saved().point
            val today = LocalDate.now(zone)
            val calculator = PrayerCalculator()
            val prayers = (-1L..1L).flatMap { calculator.timesFor(today.plusDays(it), point) }
            val planner = DialPlanner(config)
            val plan = planner.plan(now, zone, calendar.timed, calendar.allDay, prayers)
            val renderer = DialRenderer(context.resources.displayMetrics.density, config)

            for (id in ids) {
                manager.updateAppWidget(id, views(context, renderer, plan, sizePx(context, manager.getAppWidgetOptions(id))))
            }
            schedule(context, planner.nextBoundary(now, zone, calendar.timed, prayers, WIDGET_STEP))
        }

        private fun views(context: Context, renderer: DialRenderer, plan: RenderPlan, size: Int): RemoteViews {
            val center = size / 2f
            val radius = size / 2f * 0.94f
            val densityDpi = context.resources.displayMetrics.densityDpi

            fun layer(layer: DialLayer) = bitmap(size, size, densityDpi) {
                renderer.draw(it, plan, center, center, radius, showSecondHand = false, layer = layer)
            }

            // Jarum digambar tegak (jam 12) di bitmap sempit setinggi dial; AnalogClock memutarnya di pusat.
            fun hand(spec: DialRenderer.HandSpec): Bitmap {
                val width = even(ceil(spec.width + 4f).toInt())
                return bitmap(width, size, densityDpi) {
                    renderer.drawHand(it, width / 2f, center, -90f, spec)
                }
            }

            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return RemoteViews(context.packageName, R.layout.widget_dial).apply {
                setIcon(R.id.widget_clock, "setDial", Icon.createWithBitmap(layer(DialLayer.UNDER_HANDS)))
                setIcon(R.id.widget_clock, "setHourHand", Icon.createWithBitmap(hand(renderer.hourHand(radius))))
                setIcon(R.id.widget_clock, "setMinuteHand", Icon.createWithBitmap(hand(renderer.minuteHand(radius))))
                setImageViewBitmap(R.id.widget_over, layer(DialLayer.OVER_HANDS))
                setOnClickPendingIntent(R.id.widget_root, open)
            }
        }

        private inline fun bitmap(width: Int, height: Int, densityDpi: Int, draw: (Canvas) -> Unit): Bitmap =
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                // Ukuran intrinsik drawable = ukuran px, sehingga dial, jarum, dan lapisan atas sejajar.
                it.density = densityDpi
                draw(Canvas(it))
            }

        /** Sisi dial dalam px: sisi terpendek widget, dibatasi [MAX_SIZE_PX], genap agar pusatnya tepat. */
        private fun sizePx(context: Context, options: Bundle): Int {
            val portrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val widthDp = options.getInt(
                if (portrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
            )
            val heightDp = options.getInt(
                if (portrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
            )
            val dp = minOf(widthDp, heightDp).takeIf { it > 0 } ?: DEFAULT_SIZE_DP
            val px = (dp * context.resources.displayMetrics.density).toInt()
            return even(px.coerceIn(2, MAX_SIZE_PX))
        }

        private fun even(v: Int) = v - v % 2

        private fun schedule(context: Context, at: Instant) {
            // RTC (bukan RTC_WAKEUP) dan inexact: dikirim saat HP bangun, tanpa izin exact alarm.
            context.getSystemService(AlarmManager::class.java)
                .set(AlarmManager.RTC, at.toEpochMilli(), refreshIntent(context))
        }

        private fun refreshIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, DialWidget::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
