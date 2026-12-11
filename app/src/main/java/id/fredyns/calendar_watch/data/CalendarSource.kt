package id.fredyns.calendar_watch.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import id.fredyns.calendar_watch.domain.AllDayOccurrence
import id.fredyns.calendar_watch.domain.CalendarOccurrence
import java.time.Instant
import java.time.ZoneOffset

/** Membaca occurrence dari Calendar Provider (rencana bagian 8). Tidak menulis dan tidak menyimpan ke disk. */
class CalendarSource(private val context: Context) {

    data class Result(val timed: List<CalendarOccurrence>, val allDay: List<AllDayOccurrence>, val granted: Boolean)

    fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Memuat semua kalender di perangkat kecuali [hiddenCalendarIds] (diatur di panel Akun & kalender). */
    fun load(from: Instant, to: Instant, hiddenCalendarIds: Set<Long> = emptySet()): Result {
        if (!hasPermission()) return Result(emptyList(), emptyList(), granted = false)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, to.toEpochMilli())
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DISPLAY_COLOR,
            CalendarContract.Calendars.ACCOUNT_TYPE,
        )
        val calendarFilter = if (hiddenCalendarIds.isEmpty()) {
            ""
        } else {
            "${CalendarContract.Instances.CALENDAR_ID} NOT IN (${hiddenCalendarIds.joinToString(",")}) AND "
        }
        val selection = calendarFilter +
            "(${CalendarContract.Instances.STATUS} IS NULL OR " +
            "${CalendarContract.Instances.STATUS} != ${CalendarContract.Events.STATUS_CANCELED})"

        val timed = mutableListOf<CalendarOccurrence>()
        val allDay = mutableListOf<AllDayOccurrence>()
        try {
            context.contentResolver.query(uri, projection, selection, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val eventId = c.getLong(0)
                    val begin = c.getLong(1)
                    val end = c.getLong(2)
                    val title = c.getString(3)
                    val isAllDay = c.getInt(4) == 1
                    val color = if (c.isNull(5)) DEFAULT_COLOR else c.getInt(5)
                    val key = "$eventId@$begin"
                    val isOutlook = CalendarAccounts.isMicrosoftType(c.getString(6))
                    if (isAllDay) {
                        // Provider menyimpan all-day sebagai tengah malam UTC; akhir eksklusif.
                        val start = Instant.ofEpochMilli(begin).atOffset(ZoneOffset.UTC).toLocalDate()
                        var endDate = Instant.ofEpochMilli(end).atOffset(ZoneOffset.UTC).toLocalDate()
                        if (!endDate.isAfter(start)) endDate = start.plusDays(1)
                        allDay += AllDayOccurrence(key, start, endDate, title, color)
                    } else {
                        timed += CalendarOccurrence(
                            key, Instant.ofEpochMilli(begin), Instant.ofEpochMilli(end), title, color, isOutlook,
                        )
                    }
                }
            }
        } catch (_: SecurityException) {
            return Result(emptyList(), emptyList(), granted = false)
        }
        return Result(timed, allDay, granted = true)
    }

    companion object {
        const val DEFAULT_COLOR = 0xFF1E78FF.toInt()
    }
}
