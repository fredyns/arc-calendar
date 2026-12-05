package id.fredyns.arc_calendar.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import id.fredyns.arc_calendar.domain.AgendaMarker
import id.fredyns.arc_calendar.domain.DialConfig
import id.fredyns.arc_calendar.domain.RenderPlan
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bagian dial yang digambar satu panggilan [DialRenderer.draw]:
 * - [ALL]: semuanya (wallpaper).
 * - [UNDER_HANDS]: bagian yang diam (dasar, busur, rim, teks, tick, angka). Widget memakainya sebagai dial
 *   AnalogClock; aplikasi meng-cache-nya per menit.
 * - [HANDS_AND_OVER]: jarum (termasuk jarum detik bila [DialSurface.showSecondHand]), tutup pusat, titik salat.
 *   Digambar aplikasi tiap detik di atas cache.
 * - [OVER_HANDS]: tutup pusat dan titik salat saja; widget, karena jarumnya diputar sistem.
 */
enum class DialLayer { ALL, UNDER_HANDS, HANDS_AND_OVER, OVER_HANDS }

/** Renderer Canvas bersama aplikasi, wallpaper, dan widget (rencana bagian 10). Tidak melakukan I/O. */
class DialRenderer(
    private val density: Float,
    private val surface: DialSurface,
    private val config: DialConfig = DialConfig(),
) {

    private val dialFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glassTintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x26FFFFFF
    }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.BUTT
    }
    /** Titik-titik di tengah busur kalender Outlook; warna dasar dial agar tampak seperti lubang. */
    private val arcDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFF000000.toInt()
    }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PRAYER_GREEN }
    /** Bayangan gelap di bawah titik salat agar kontras di atas busur; shader dipasang per titik. */
    private val dotShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val minuteTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF808080.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val secondPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE5262B.toInt()
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = AGENDA_TEXT }
    private val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt() }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }

    /** Warna dial; ganti sebelum [draw] bila tema berubah. */
    var palette: DialPalette = DialPalette.DARK
        set(value) {
            field = value
            dialFill.color = value.dialFill
            glassTintPaint.color = value.dialGlass
            arcDotPaint.color = value.dialFill
            rimPaint.color = value.rim
            tickPaint.color = value.tick
            minuteTickPaint.color = value.minuteTick
            numberPaint.color = value.number
            handPaint.color = value.hand
            textPaint.color = value.agendaText
            mutedPaint.color = value.mutedText
            datePaint.color = value.dateText
        }

    /**
     * Kaca buram untuk dasar dial: gambar latar buram dan matrix yang memetakannya ke koordinat kanvas
     * (sejajar dengan gambar latar di belakang dial). Null = dasar dial warna solid.
     */
    class Glass(val blurred: Bitmap, val matrix: Matrix)

    var glass: Glass? = null
        set(value) {
            field = value
            glassPaint.shader = value?.let {
                BitmapShader(it.blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(it.matrix) }
            }
        }

    private val oval = RectF()
    private val matrix = Matrix()
    private var maskShader: SweepGradient? = null
    private var maskCenter = Float.NaN to Float.NaN

    /** Panjang (dari pusat), ekor, dan tebal jarum dalam px. */
    data class HandSpec(val length: Float, val tail: Float, val width: Float)

    /** Tepi luar tick: dial angka seukuran jam, tepat di dalam rim (busur kalender ada di bawahnya). */
    private fun innerRadius(radius: Float) = radius - config.edgeStrokeDp * density - 3 * density

    private fun numbersRadius(rInner: Float) = rInner - rInner * NUMBER_SIZE * 0.85f

    fun hourHand(radius: Float) = HandSpec(numbersRadius(innerRadius(radius)) * 0.55f, 0f, 5f * density)

    fun minuteHand(radius: Float) = HandSpec(numbersRadius(innerRadius(radius)) * 0.92f, 0f, 3.5f * density)

    /** Menggambar satu jarum jam/menit dengan warna jarum dial (dipakai juga untuk bitmap jarum widget). */
    fun drawHand(canvas: Canvas, cx: Float, cy: Float, angle: Float, spec: HandSpec) =
        drawHand(canvas, cx, cy, angle, spec.length, spec.tail, spec.width, handPaint)

    /**
     * Urutan: dasar → busur kalender → rim/edge → teks → tick dan angka → jarum → tutup pusat → titik salat.
     * [layer] memilih bagiannya (lihat [DialLayer]).
     */
    fun draw(
        canvas: Canvas,
        plan: RenderPlan,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: DialLayer = DialLayer.ALL,
    ) {
        val showSecondHand = surface.showSecondHand
        val dp = density
        val edgeStroke = config.edgeStrokeDp * dp
        val ringStroke = config.ringStrokeDp * dp
        val ringGap = config.ringGapDp * dp
        val dotRadius = config.dotDiameterDp * dp / 2f

        val rEdge = radius - edgeStroke
        val rRing0 = rEdge - dotRadius - 2 * dp
        fun ringRadius(i: Int) = rRing0 - i * (ringStroke + ringGap)
        val rInner = innerRadius(radius)
        val rNumbers = numbersRadius(rInner)

        if (layer == DialLayer.ALL || layer == DialLayer.UNDER_HANDS) {
            // 1. Dasar dial: kaca buram bila ada gambar latar, kaca tembus untuk widget, selain itu warna solid.
            if (glass != null) {
                canvas.drawCircle(cx, cy, rEdge, glassPaint)
                canvas.drawCircle(cx, cy, rEdge, glassTintPaint)
            } else if (surface.translucentBase) {
                canvas.drawCircle(cx, cy, rEdge, glassTintPaint)
            } else {
                canvas.drawCircle(cx, cy, rEdge, dialFill)
            }

            // 2. Busur kalender paling bawah (di bawah tick dan angka), lalu mask SweepGradient
            //    (1 s.d. +6h, 0 di +12h).
            if (plan.arcs.isNotEmpty()) {
                val saved = canvas.saveLayer(cx - radius, cy - radius, cx + radius, cy + radius, null)
                arcPaint.strokeWidth = ringStroke
                // Titik bulat: garis putus-putus sepanjang 0 dengan ujung ROUND.
                val dotSize = ringStroke * ARC_DOT_SIZE
                if (arcDotPaint.strokeWidth != dotSize) {
                    arcDotPaint.strokeWidth = dotSize
                    arcDotPaint.pathEffect = DashPathEffect(floatArrayOf(0f, ringStroke * ARC_DOT_GAP), 0f)
                }
                for (arc in plan.arcs) {
                    val r = ringRadius(arc.ring)
                    oval.set(cx - r, cy - r, cx + r, cy + r)
                    arcPaint.color = arc.color or 0xFF000000.toInt()
                    canvas.drawArc(oval, arc.startAngle, arc.sweepAngle, false, arcPaint)
                    if (arc.isOutlook) canvas.drawArc(oval, arc.startAngle, arc.sweepAngle, false, arcDotPaint)
                }
                maskPaint.shader = mask(cx, cy).also {
                    matrix.setRotate(plan.nowAngle, cx, cy)
                    it.setLocalMatrix(matrix)
                }
                canvas.drawCircle(cx, cy, radius, maskPaint)
                canvas.restoreToCount(saved)
            }

            // 3. Rim halus dan edge all-day (alpha tetap).
            rimPaint.strokeWidth = edgeStroke
            canvas.drawCircle(cx, cy, rEdge, rimPaint)
            plan.allDayEdgeColor?.let {
                edgePaint.color = it or 0xFF000000.toInt()
                edgePaint.strokeWidth = edgeStroke * 1.5f
                canvas.drawCircle(cx, cy, rEdge, edgePaint)
            }

            // 4. Teks di dalam dial: daftar agenda dan tanggal.
            drawAgenda(canvas, plan, cx, cy, rNumbers)
            drawDate(canvas, plan, cx, cy, rNumbers)

            // 5. Dial angka seukuran jam, di atas busur: tick menit (abu-abu), tick jam, dan angka 1-12.
            tickPaint.strokeWidth = 1.5f * dp
            minuteTickPaint.strokeWidth = 1f * dp
            numberPaint.textSize = rInner * NUMBER_SIZE
            val tickOuter = rInner
            val tickInner = rInner - rInner * 0.05f
            val minuteTickInner = rInner - rInner * 0.025f
            for (m in 0 until 60) {
                if (m % 5 == 0) continue
                val a = Math.toRadians(m * 6.0 - 90.0)
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                canvas.drawLine(
                    cx + ca * minuteTickInner, cy + sa * minuteTickInner,
                    cx + ca * tickOuter, cy + sa * tickOuter, minuteTickPaint,
                )
            }
            val numberBaseline = (numberPaint.descent() + numberPaint.ascent()) / 2f
            for (h in 1..12) {
                val a = Math.toRadians(h * 30.0 - 90.0)
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                canvas.drawLine(cx + ca * tickInner, cy + sa * tickInner, cx + ca * tickOuter, cy + sa * tickOuter, tickPaint)
                canvas.drawText(h.toString(), cx + ca * rNumbers, cy + sa * rNumbers - numberBaseline, numberPaint)
            }
        }

        // 6. Jarum (tidak di OVER_HANDS: di widget jarum digerakkan AnalogClock sistem).
        if (layer == DialLayer.ALL || layer == DialLayer.HANDS_AND_OVER) {
            drawHand(canvas, cx, cy, plan.hourAngle, hourHand(radius))
            drawHand(canvas, cx, cy, plan.minuteAngle, minuteHand(radius))
            if (showSecondHand) {
                drawHand(canvas, cx, cy, plan.secondAngle, rNumbers * 0.98f, rNumbers * 0.18f, 1.5f * dp, secondPaint)
            }
        }
        if (layer == DialLayer.UNDER_HANDS) return
        canvas.drawCircle(cx, cy, 5f * dp, handPaint)
        if (showSecondHand) canvas.drawCircle(cx, cy, 2f * dp, secondPaint)

        // 7. Titik salat di atas semuanya (boleh menutupi tick, angka, dan busur); alpha per titik.
        val prayerRadius = config.prayerDotDiameterDp * dp / 2f
        val rDots = (ringRadius(0) + ringRadius(1)) / 2f
        for (dot in plan.dots) {
            val a = Math.toRadians(dot.angle.toDouble())
            val alpha = (dot.alpha * 255).toInt().coerceIn(0, 255)
            val x = cx + cos(a).toFloat() * rDots
            val y = cy + sin(a).toFloat() * rDots
            // Gradien radial, bukan setShadowLayer: bayangan setShadowLayer tidak digambar kanvas
            // hardware sebelum API 28.
            val shadowRadius = prayerRadius + SHADOW_BLUR_DP * dp
            val sy = y + SHADOW_OFFSET_DP * dp
            dotShadowPaint.shader = RadialGradient(
                x, sy, shadowRadius,
                intArrayOf(SHADOW_COLOR, SHADOW_COLOR, Color.TRANSPARENT),
                floatArrayOf(0f, prayerRadius / shadowRadius, 1f),
                Shader.TileMode.CLAMP,
            )
            dotShadowPaint.alpha = alpha
            dotPaint.alpha = alpha
            canvas.drawCircle(x, sy, shadowRadius, dotShadowPaint)
            canvas.drawCircle(x, y, prayerRadius, dotPaint)
        }
    }

    private fun mask(cx: Float, cy: Float): SweepGradient {
        maskShader?.let { if (maskCenter == (cx to cy)) return it }
        return SweepGradient(
            cx, cy,
            intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
            floatArrayOf(0f, 0.5f, 1f),
        ).also {
            maskShader = it
            maskCenter = cx to cy
        }
    }

    private fun drawHand(canvas: Canvas, cx: Float, cy: Float, angle: Float, length: Float, tail: Float, width: Float, paint: Paint) {
        val a = Math.toRadians(angle.toDouble())
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        paint.strokeWidth = width
        canvas.drawLine(cx - ca * tail, cy - sa * tail, cx + ca * length, cy + sa * length, paint)
    }

    /**
     * Daftar agenda rata tengah. Tiap baris diapit penanda berwarna kalender di kiri dan kanan, dan lebar
     * teksnya mengikuti ruang kosong di dalam lingkaran angka pada ketinggian baris itu.
     */
    private fun drawAgenda(canvas: Canvas, plan: RenderPlan, cx: Float, cy: Float, rNumbers: Float) {
        if (plan.agendaRows.isEmpty()) return
        val size = rNumbers * 0.105f
        textPaint.textSize = size
        mutedPaint.textSize = size * 0.9f
        val lineHeight = size * 1.45f
        val markerRadius = size * 0.16f
        val markerGap = size * 0.45f
        val markerSpace = markerGap + 2 * markerRadius
        // Batas ruang kosong: sedikit di dalam sisi dalam angka jam.
        val free = rNumbers * 0.82f
        var y = cy - rNumbers * 0.48f
        for (row in plan.agendaRows) {
            val textWidth = (chordHalf(free, cy, y - size, y + size * 0.3f) - markerSpace) * 2f
            // Berjadwal: "hh:mm judul"; sepanjang hari: judul saja.
            val label = listOf(row.timeLabel, row.title.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val shown = TextUtils.ellipsize(label, textPaint, textWidth.coerceAtLeast(0f), TextUtils.TruncateAt.END)
            if (shown.isNotEmpty()) {
                val w = textPaint.measureText(shown, 0, shown.length)
                val markerY = y - size * 0.35f
                canvas.drawText(shown, 0, shown.length, cx - w / 2f, y, textPaint)
                drawMarker(canvas, row.marker, row.color, cx - w / 2f - markerGap - markerRadius, markerY, markerRadius)
                drawMarker(canvas, row.marker, row.color, cx + w / 2f + markerGap + markerRadius, markerY, markerRadius)
            }
            y += lineHeight
        }
        if (plan.agendaMoreCount > 0) {
            val more = "+${plan.agendaMoreCount} lainnya…"
            canvas.drawText(more, cx - mutedPaint.measureText(more) / 2f, y, mutedPaint)
        }
    }

    /** Setengah lebar lingkaran berjari-jari [r] (pusat [cy]) yang muat untuk seluruh pita [top]..[bottom]. */
    private fun chordHalf(r: Float, cy: Float, top: Float, bottom: Float): Float {
        val dy = maxOf(abs(top - cy), abs(bottom - cy))
        return if (dy >= r) 0f else sqrt(r * r - dy * dy)
    }

    private fun drawMarker(canvas: Canvas, marker: AgendaMarker, color: Int, x: Float, y: Float, r: Float) {
        markerPaint.color = color or 0xFF000000.toInt()
        markerPaint.strokeWidth = r * 0.45f
        when (marker) {
            AgendaMarker.ALL_DAY -> {
                markerPaint.style = Paint.Style.STROKE
                canvas.drawRect(x - r, y - r, x + r, y + r, markerPaint)
            }
            AgendaMarker.CURRENT -> {
                markerPaint.style = Paint.Style.FILL
                canvas.drawCircle(x, y, r * 1.1f, markerPaint)
            }
            AgendaMarker.FUTURE -> {
                markerPaint.style = Paint.Style.STROKE
                canvas.drawCircle(x, y, r, markerPaint)
            }
        }
    }

    private fun drawDate(canvas: Canvas, plan: RenderPlan, cx: Float, cy: Float, rNumbers: Float) {
        datePaint.textSize = rNumbers * 0.13f
        val lines = plan.dateLabel.split('\n')
        var y = cy + rNumbers * 0.42f
        for (line in lines) {
            canvas.drawText(line, cx, y, datePaint)
            y += datePaint.textSize * 1.25f
        }
    }

    companion object {
        const val PRAYER_GREEN = 0xFF2EE05A.toInt()
        const val SHADOW_COLOR = 0x99000000.toInt()
        /** Diameter titik busur Outlook dan jarak antartitik, relatif terhadap tebal busur. */
        const val ARC_DOT_SIZE = 0.35f
        const val ARC_DOT_GAP = 0.9f
        const val SHADOW_BLUR_DP = 5f
        const val SHADOW_OFFSET_DP = 0.75f
        /** Tinggi angka jam relatif terhadap jari-jari dial angka. */
        private const val NUMBER_SIZE = 0.2f
        const val AGENDA_TEXT = 0xFFCFCFCF.toInt()
    }
}
