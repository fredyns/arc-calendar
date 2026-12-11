package id.fredyns.calendar_watch.data

import android.content.Context
import id.fredyns.calendar_watch.domain.AllDayOccurrence
import id.fredyns.calendar_watch.domain.CalendarOccurrence
import id.fredyns.calendar_watch.domain.DialConfig
import id.fredyns.calendar_watch.domain.PrayerCalculator
import id.fredyns.calendar_watch.domain.PrayerTime
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Data dial untuk permukaan di luar aplikasi (widget, wallpaper): agenda dari Calendar Provider dan jadwal
 * salat dari lokasi tersimpan. Jalankan di luar main thread. Tidak meminta lokasi baru; lokasi diperbarui
 * oleh aplikasi.
 */
class DialDataLoader(private val context: Context, private val config: DialConfig = DialConfig()) {

    data class Snapshot(
        val timed: List<CalendarOccurrence>,
        val allDay: List<AllDayOccurrence>,
        val prayers: List<PrayerTime>,
        /** Tanggal lokal saat jadwal salat dihitung; hitung ulang bila tanggal berganti. */
        val prayerDate: LocalDate,
    )

    private val calculator = PrayerCalculator()

    fun load(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Snapshot {
        val calendar = CalendarSource(context).load(
            now.minus(Duration.ofDays(1)),
            now.plus(Duration.ofDays(2)),
            CalendarAccounts(context).hiddenCalendarIds,
        )
        val point = LocationSource(context, config).saved().point
        val today = now.atZone(zone).toLocalDate()
        val prayers = (-1L..1L).flatMap { calculator.timesFor(today.plusDays(it), point) }
        return Snapshot(calendar.timed, calendar.allDay, prayers, today)
    }
}
