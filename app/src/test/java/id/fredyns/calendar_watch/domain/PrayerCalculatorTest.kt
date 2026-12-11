package id.fredyns.calendar_watch.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Fixture dari jadwal Kemenag (via api EQuran, diambil 4 Des 2026). Koordinat = pusat kota.
 * Target rencana: selisih <= 1 menit. Koordinat acuan Kemenag per kota tidak diketahui persis,
 * jadi selisih 1 menit masih wajar.
 */
class PrayerCalculatorTest {

    private data class Ref(
        val city: String,
        val point: GeoPoint,
        val zone: String,
        val date: String,
        val times: List<String>,
    )

    private val refs = listOf(
        Ref("Jakarta", GeoPoint(-6.1754, 106.8272), "Asia/Jakarta", "2026-12-04",
            listOf("04:07", "11:46", "15:11", "18:00", "19:15")),
        Ref("Jakarta", GeoPoint(-6.1754, 106.8272), "Asia/Jakarta", "2026-06-15",
            listOf("04:39", "11:57", "15:18", "17:49", "19:04")),
        Ref("Makassar", GeoPoint(-5.1477, 119.4327), "Asia/Makassar", "2026-12-04",
            listOf("04:19", "11:56", "15:21", "18:08", "19:22")),
        Ref("Jayapura", GeoPoint(-2.5337, 140.7181), "Asia/Jayapura", "2026-03-20",
            listOf("04:27", "11:48", "14:52", "17:51", "18:59")),
        Ref("Banda Aceh", GeoPoint(5.5483, 95.3238), "Asia/Jakarta", "2026-09-01",
            listOf("05:17", "12:42", "15:48", "18:48", "19:58")),
        Ref("Kupang", GeoPoint(-10.1772, 123.6070), "Asia/Makassar", "2026-01-10",
            listOf("04:09", "11:57", "15:21", "18:17", "19:33")),
    )

    @Test
    fun matchesKemenagWithinOneMinute() {
        val calc = PrayerCalculator()
        val report = StringBuilder()
        var worst = 0L
        for (ref in refs) {
            val zone = ZoneId.of(ref.zone)
            val date = LocalDate.parse(ref.date)
            val got = calc.timesFor(date, ref.point)
            Prayer.entries.forEachIndexed { i, prayer ->
                val expected = date.atTime(LocalTime.parse(ref.times[i])).atZone(zone).toInstant()
                val actual = got.first { it.prayer == prayer }.time
                val diff = Duration.between(expected, actual).toMinutes()
                worst = maxOf(worst, kotlin.math.abs(diff))
                report.append("${ref.city} ${ref.date} $prayer diff=$diff\n")
            }
        }
        println(report)
        assertTrue("selisih terburuk $worst menit\n$report", worst <= 1)
    }

    @Test
    fun zonePlausibility() {
        val wib = 7 * 3600
        assertTrue(isPlausibleForZone(GeoPoint(-6.18, 106.83), wib))
        assertTrue(isPlausibleForZone(GeoPoint(5.55, 95.32), wib)) // Banda Aceh
        assertTrue(isPlausibleForZone(GeoPoint(-2.53, 140.72), 9 * 3600)) // Jayapura, WIT
        // Lokasi bawaan emulator (Mountain View) dengan zona WIB: ditolak.
        assertTrue(!isPlausibleForZone(GeoPoint(37.42, -122.08), wib))
    }

    @Test
    fun distanceIsReasonable() {
        val jakarta = GeoPoint(-6.1754, 106.8272)
        val bogor = GeoPoint(-6.5950, 106.8166)
        val d = distanceKm(jakarta, bogor)
        assertTrue("$d", d in 45.0..48.0)
    }
}
