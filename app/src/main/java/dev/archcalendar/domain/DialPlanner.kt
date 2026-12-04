package dev.archcalendar.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.PriorityQueue
import java.util.TreeSet

/**
 * Mengubah data mentah menjadi RenderPlan untuk satu N (rencana bagian 9 dan 10).
 * Menyimpan ring frame sebelumnya agar busur tidak melompat antar-frame.
 */
class DialPlanner(private val config: DialConfig = DialConfig()) {

    private var previousRings: Map<String, Int> = emptyMap()

    fun plan(
        now: Instant,
        zone: ZoneId,
        timed: List<CalendarOccurrence>,
        allDay: List<AllDayOccurrence>,
        prayers: List<PrayerTime>,
    ): RenderPlan {
        val horizonEnd = now.plus(config.horizon)

        // Clipping ke [N, H).
        val clipped = timed
            .filter { it.begin < it.end }
            .mapNotNull { ev ->
                val s = maxOf(ev.begin, now)
                val e = minOf(ev.end, horizonEnd)
                if (s < e) Clipped(ev, s, e) else null
            }
            .sortedWith(compareBy<Clipped>({ it.s }, { it.e }, { it.ev.key }))

        val (assigned, overflow) = allocateRings(clipped)
        previousRings = assigned.mapValues { it.value }

        val arcs = clipped.mapNotNull { c ->
            val ring = assigned[c.ev.key] ?: return@mapNotNull null
            PlannedArc(
                key = c.ev.key,
                ring = ring,
                start = c.s,
                end = c.e,
                startAngle = angleOf(c.s, zone),
                sweepAngle = sweepOf(c.s, c.e),
                color = c.ev.color,
            )
        }

        val dots = prayers.mapNotNull { p ->
            when {
                p.time >= now && p.time < horizonEnd ->
                    PlannedDot(p.prayer, p.time, angleOf(p.time, zone), alphaAt(p.time, now), past = false)
                p.time < now && now < p.time.plus(config.prayerPastVisible) ->
                    PlannedDot(p.prayer, p.time, angleOf(p.time, zone), config.prayerPastAlpha, past = true)
                else -> null
            }
        }

        val today = now.atZone(zone).toLocalDate()
        val lastDate = horizonEnd.minusNanos(1).atZone(zone).toLocalDate()
        val relevantAllDay = allDay
            .filter { it.startDate <= lastDate && it.endDateExclusive > today }
            .sortedWith(compareBy({ it.startDate }, { it.key }))

        val rows = buildList {
            relevantAllDay.forEach {
                val label = if (it.startDate > today) "Besok · sepanjang hari" else "Sepanjang hari"
                add(AgendaRow(AgendaMarker.ALL_DAY, it.color, label, it.title))
            }
            clipped.forEach { c ->
                val marker = if (c.ev.begin <= now) AgendaMarker.CURRENT else AgendaMarker.FUTURE
                add(AgendaRow(marker, c.ev.color, timeRange(c.ev.begin, c.ev.end, zone, today), c.ev.title))
            }
        }

        val local = now.atZone(zone)
        val seconds = local.second
        val minuteAngle = ((local.minute * 60 + seconds) / 3600f) * 360f - 90f

        return RenderPlan(
            now = now,
            nowAngle = angleOf(now, zone),
            hourAngle = angleOf(now, zone),
            minuteAngle = minuteAngle,
            secondAngle = seconds * 6f - 90f,
            arcs = arcs,
            overflowCount = overflow,
            dots = dots,
            allDayEdgeColor = relevantAllDay.firstOrNull()?.color,
            agendaRows = rows.take(config.agendaMaxRows),
            agendaMoreCount = (rows.size - config.agendaMaxRows).coerceAtLeast(0),
            dateLabel = DATE_FORMAT.format(local),
            nextBoundary = nextBoundary(now, zone, timed, prayers),
        )
    }

    /** Alpha global D05: 1 sampai +6h, turun linear ke 0 di +12h. */
    fun alphaAt(t: Instant, now: Instant): Float {
        val horizonEnd = now.plus(config.horizon)
        val fade = now.plus(config.fadeStart)
        return when {
            t < now || t >= horizonEnd -> 0f
            t <= fade -> 1f
            else -> Duration.between(t, horizonEnd).toMillis().toFloat() /
                Duration.between(fade, horizonEnd).toMillis().toFloat()
        }
    }

    private data class Clipped(val ev: CalendarOccurrence, val s: Instant, val e: Instant)

    /**
     * Interval partitioning atas ring 0..max-1 yang selalu tersedia (ruangnya sudah dicadangkan).
     * Ring sebelumnya diutamakan bila bebas, sehingga busur yang sedang berjalan tidak melompat.
     * Overflow hanya terjadi bila lebih dari max event berjalan bersamaan.
     */
    private fun allocateRings(sorted: List<Clipped>): Pair<Map<String, Int>, Int> {
        val active = PriorityQueue<Pair<Instant, Int>>(compareBy({ it.first }, { it.second }))
        val free = TreeSet<Int>((0 until config.maxCalendarRings).toList())
        var overflow = 0
        val result = LinkedHashMap<String, Int>()
        for (c in sorted) {
            while (active.isNotEmpty() && active.peek()!!.first <= c.s) free.add(active.poll()!!.second)
            if (free.isEmpty()) {
                overflow++
                continue
            }
            val prev = previousRings[c.ev.key]
            val ring = if (prev != null && prev in free) prev else free.first()
            free.remove(ring)
            active.add(c.e to ring)
            result[c.ev.key] = ring
        }
        return result to overflow
    }

    private fun nextBoundary(
        now: Instant,
        zone: ZoneId,
        timed: List<CalendarOccurrence>,
        prayers: List<PrayerTime>,
    ): Instant {
        val candidates = mutableListOf(
            now.truncatedTo(ChronoUnit.MINUTES).plus(Duration.ofMinutes(1)),
            now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant(),
        )
        timed.forEach { candidates += it.begin; candidates += it.end }
        prayers.forEach { candidates += it.time; candidates += it.time.plus(config.prayerPastVisible) }
        return candidates.filter { it > now }.min()
    }

    private fun timeRange(begin: Instant, end: Instant, zone: ZoneId, today: LocalDate): String {
        val b = begin.atZone(zone)
        val e = end.atZone(zone)
        val prefix = if (b.toLocalDate() > today) "Besok " else ""
        return prefix + TIME_FORMAT.format(b) + "–" + TIME_FORMAT.format(e)
    }

    companion object {
        private val ID = Locale.forLanguageTag("id-ID")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE\nd MMMM", ID)
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", ID)

        /** theta(t) bagian 9: 0° di kanan, searah jarum jam, 12 di atas. */
        fun angleOf(t: Instant, zone: ZoneId): Float {
            val local = t.atZone(zone).toLocalTime()
            val secondsOfDay = local.toSecondOfDay() + local.nano / 1e9
            return ((secondsOfDay % 43200.0) / 43200.0 * 360.0 - 90.0).toFloat()
        }

        fun sweepOf(s: Instant, e: Instant): Float =
            (Duration.between(s, e).toMillis() / 1000.0 / 43200.0 * 360.0).toFloat()
    }
}
