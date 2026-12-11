package id.fredyns.calendar_watch.domain

import java.time.Duration

/** Semua konstanta dial di satu tempat (rencana bagian 3). Nilai dp dikonversi di renderer. */
data class DialConfig(
    val horizon: Duration = Duration.ofHours(12),
    val fadeStart: Duration = Duration.ofHours(6),
    val maxCalendarRings: Int = 4,
    val prayerPastVisible: Duration = Duration.ofHours(1),
    val prayerPastAlpha: Float = 1f,
    val prayerRecheckWindow: Duration = Duration.ofMinutes(30),
    val locationRecalcDistanceKm: Double = 25.0,
    val locationMaxAge: Duration = Duration.ofMinutes(15),
    val agendaMaxRows: Int = 3,
    val ringStrokeDp: Float = 10f,
    val ringGapDp: Float = 2f,
    val edgeStrokeDp: Float = 1f,
    /** Dasar tata letak tepi: ring kalender pertama berpusat di jari-jari titik berukuran ini. */
    val dotDiameterDp: Float = 10f,
    /** Diameter titik salat; pusatnya di antara ring kalender 1 dan 2 sehingga menutupi keduanya. */
    val prayerDotDiameterDp: Float = 12f,
)
