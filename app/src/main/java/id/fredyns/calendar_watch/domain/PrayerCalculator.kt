package id.fredyns.calendar_watch.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

enum class Prayer { SUBUH, DZUHUR, ASHAR, MAGHRIB, ISYA }

data class PrayerTime(val prayer: Prayer, val time: Instant)

data class GeoPoint(val lat: Double, val lon: Double)

/**
 * Parameter metode. Default mendekati jadwal Kemenag: Subuh -20°, Isya -18°, Ashar Syafi'i,
 * plus ihtiyat lalu dibulatkan ke atas ke menit. Dikalibrasi terhadap fixture di PrayerCalculatorTest.
 */
data class PrayerParams(
    val fajrAngle: Double = 20.0,
    val ishaAngle: Double = 18.0,
    val asrShadowFactor: Double = 1.0,
    val sunsetAltitude: Double = -0.8333,
    val ihtiyatMinutes: Map<Prayer, Int> = mapOf(
        Prayer.SUBUH to 2,
        Prayer.DZUHUR to 3,
        Prayer.ASHAR to 2,
        Prayer.MAGHRIB to 2,
        Prayer.ISYA to 2,
    ),
)

/** Perhitungan astronomis lokal, tanpa jaringan. Waktu yang tidak terdefinisi (lintang ekstrem) dilewati. */
class PrayerCalculator(private val params: PrayerParams = PrayerParams()) {

    fun timesFor(date: LocalDate, location: GeoPoint): List<PrayerTime> {
        val jd0 = julianDay(date) // 00:00 UTC pada tanggal tersebut
        val dayStart = date.atStartOfDay().toInstant(ZoneOffset.UTC)
        val lat = location.lat
        val lon = location.lon

        // Transit, diulang dua kali agar posisi matahari dihitung mendekati waktunya.
        var transit = 12.0 - lon / 15.0
        repeat(2) { transit = 12.0 - lon / 15.0 - sun(jd0 + transit / 24.0).eqtHours }

        fun hourAngle(altitude: Double, approx: Double): Double? {
            val d = sun(jd0 + approx / 24.0).declination
            val cosH = (sinD(altitude) - sinD(d) * sinD(lat)) / (cosD(d) * cosD(lat))
            if (cosH < -1.0 || cosH > 1.0) return null
            return acosD(cosH) / 15.0
        }

        fun refine(altitudeOf: (Double) -> Double, sign: Int): Double? {
            var t = transit + sign * 6.0
            repeat(3) {
                val decl = sun(jd0 + t / 24.0).declination
                val h = hourAngle(altitudeOf(decl), t) ?: return null
                t = transit + sign * h
            }
            return t
        }

        val asrAltitude = { decl: Double ->
            atanD(1.0 / (params.asrShadowFactor + tanD(abs(lat - decl))))
        }

        val raw = listOf(
            Prayer.SUBUH to refine({ -params.fajrAngle }, -1),
            Prayer.DZUHUR to transit,
            Prayer.ASHAR to refine(asrAltitude, +1),
            Prayer.MAGHRIB to refine({ params.sunsetAltitude }, +1),
            Prayer.ISYA to refine({ -params.ishaAngle }, +1),
        )

        return raw.mapNotNull { (prayer, hours) ->
            hours ?: return@mapNotNull null
            val seconds = hours * 3600.0 + (params.ihtiyatMinutes[prayer] ?: 0) * 60.0
            val minutesUp = ceil(seconds / 60.0 - 1e-9).toLong()
            PrayerTime(prayer, dayStart.plus(Duration.ofMinutes(minutesUp)))
        }
    }

    private class SunPosition(val declination: Double, val eqtHours: Double)

    private fun sun(jd: Double): SunPosition {
        val d = jd - 2451545.0
        val g = fixAngle(357.529 + 0.98560028 * d)
        val q = fixAngle(280.459 + 0.98564736 * d)
        val l = fixAngle(q + 1.915 * sinD(g) + 0.020 * sinD(2 * g))
        val e = 23.439 - 0.00000036 * d
        val ra = fixHour(atan2D(cosD(e) * sinD(l), cosD(l)) / 15.0)
        val eqt = q / 15.0 - ra
        return SunPosition(asinD(sinD(e) * sinD(l)), wrapHours(eqt))
    }

    private fun julianDay(date: LocalDate): Double {
        var y = date.year
        var m = date.monthValue
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + date.dayOfMonth + b - 1524.5
    }

    private fun wrapHours(h: Double): Double {
        var x = h % 24.0
        if (x > 12) x -= 24 else if (x < -12) x += 24
        return x
    }

    private fun fixAngle(a: Double) = ((a % 360.0) + 360.0) % 360.0
    private fun fixHour(h: Double) = ((h % 24.0) + 24.0) % 24.0
    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun sinD(d: Double) = sin(rad(d))
    private fun cosD(d: Double) = cos(rad(d))
    private fun tanD(d: Double) = tan(rad(d))
    private fun asinD(x: Double) = deg(asin(x))
    private fun acosD(x: Double) = deg(acos(x))
    private fun atanD(x: Double) = deg(atan(x))
    private fun atan2D(y: Double, x: Double) = deg(atan2(y, x))
}

/** Jarak great-circle dalam kilometer. */
fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
    val r = 6371.0
    val dLat = Math.toRadians(b.lat - a.lat)
    val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * asin(minOf(1.0, kotlin.math.sqrt(h)))
}

/**
 * Apakah lokasi masuk akal untuk zona waktu perangkat: selisih antara bujur/15 dan offset zona maksimal
 * [toleranceHours]. Lokasi yang tidak cocok (misalnya emulator di Amerika dengan zona WIB) menghasilkan
 * jadwal salat yang bergeser berjam-jam, jadi lebih baik diabaikan.
 */
fun isPlausibleForZone(point: GeoPoint, zoneOffsetSeconds: Int, toleranceHours: Double = 3.5): Boolean =
    abs(point.lon / 15.0 - zoneOffsetSeconds / 3600.0) <= toleranceHours
