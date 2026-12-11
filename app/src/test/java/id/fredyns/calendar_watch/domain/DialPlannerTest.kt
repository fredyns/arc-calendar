package id.fredyns.calendar_watch.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class DialPlannerTest {

    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(time: String, day: Int = 4): Instant =
        LocalDateTime.parse("2026-12-%02dT%s".format(day, time)).atZone(zone).toInstant()

    private fun ev(key: String, b: Instant, e: Instant) = CalendarOccurrence(key, b, e, key, 0xFF0000FF.toInt())

    private fun plan(
        now: Instant,
        timed: List<CalendarOccurrence> = emptyList(),
        allDay: List<AllDayOccurrence> = emptyList(),
        prayers: List<PrayerTime> = emptyList(),
        planner: DialPlanner = DialPlanner(),
    ) = planner.plan(now, zone, timed, allDay, prayers)

    @Test
    fun requiredExample_clipsToNowAndFades() {
        val now = at("10:00")
        val p = plan(now, listOf(ev("a", at("08:00"), at("20:00"))))
        val arc = p.arcs.single()
        assertEquals(now, arc.start)
        assertEquals(at("20:00"), arc.end)
        assertEquals(300f, arc.sweepAngle, 0.01f) // 10 jam pada dial 12 jam
        val planner = DialPlanner()
        assertEquals(1f, planner.alphaAt(at("16:00"), now), 1e-4f)
        assertEquals(2f / 3f, planner.alphaAt(at("18:00"), now), 1e-4f)
        assertEquals(1f / 3f, planner.alphaAt(at("20:00"), now), 1e-4f)
        assertEquals(0.5f, planner.alphaAt(at("19:00"), now), 1e-4f)
    }

    @Test
    fun horizonBoundaries() {
        val now = at("10:00")
        val p = plan(
            now,
            listOf(
                ev("endsAtNow", at("08:00"), now),
                ev("startsAtNow", now, at("11:00")),
                ev("startsAtH", at("22:00"), at("23:00")),
                ev("crossesH", at("21:00"), at("23:00")),
            ),
        )
        val keys = p.arcs.map { it.key }.toSet()
        assertEquals(setOf("startsAtNow", "crossesH"), keys)
        assertEquals(at("22:00"), p.arcs.first { it.key == "crossesH" }.end)
    }

    @Test
    fun prayerDotsUpcomingPastAndExpired() {
        val now = at("10:00")
        val prayers = listOf(
            PrayerTime(Prayer.SUBUH, at("09:00")),   // tepat 1 jam lalu -> hilang
            PrayerTime(Prayer.DZUHUR, at("09:01")),  // 59 menit lalu -> past
            PrayerTime(Prayer.ASHAR, now),           // tepat N -> upcoming
            PrayerTime(Prayer.MAGHRIB, at("22:00")), // tepat H -> hilang
            PrayerTime(Prayer.ISYA, at("19:00")),    // +9h -> alpha 0.5
        )
        val dots = plan(now, prayers = prayers).dots.associateBy { it.prayer }
        assertNull(dots[Prayer.SUBUH])
        assertTrue(dots.getValue(Prayer.DZUHUR).past)
        assertEquals(false, dots.getValue(Prayer.ASHAR).past)
        assertEquals(1f, dots.getValue(Prayer.ASHAR).alpha, 1e-4f)
        assertNull(dots[Prayer.MAGHRIB])
        assertEquals(0.5f, dots.getValue(Prayer.ISYA).alpha, 1e-4f)
    }

    @Test
    fun overlappingEventsUseTwoRings() {
        val now = at("09:00")
        val p = plan(
            now,
            listOf(
                ev("A", at("10:00"), at("12:00")),
                ev("B", at("11:00"), at("13:00")),
                ev("C", at("12:00"), at("14:00")),
            ),
        )
        val rings = p.arcs.associate { it.key to it.ring }
        assertEquals(0, rings["A"])
        assertEquals(1, rings["B"])
        assertEquals(0, rings["C"])
    }

    @Test
    fun fifthConcurrentEventOverflows() {
        val now = at("09:00")
        val events = (1..5).map { ev("E$it", at("10:00"), at("12:00")) }
        val p = plan(now, events)
        assertEquals(4, p.arcs.size)
        assertEquals(1, p.overflowCount)
        assertTrue(p.arcs.all { it.ring < 4 })
    }

    @Test
    fun activeEventKeepsPreviousRing() {
        val planner = DialPlanner()
        val a = ev("A", at("09:00"), at("10:30"))
        val b = ev("B", at("09:30"), at("12:00"))
        val first = plan(at("09:45"), listOf(a, b), planner = planner)
        assertEquals(1, first.arcs.first { it.key == "B" }.ring)
        // A selesai; B tetap di ring 1 karena ring 1 masih bebas pada frame berikutnya.
        val newcomer = ev("C", at("11:00"), at("11:30"))
        val second = plan(at("10:45"), listOf(a, b, newcomer), planner = planner)
        assertEquals(1, second.arcs.first { it.key == "B" }.ring)
        assertEquals(0, second.arcs.first { it.key == "C" }.ring)
    }

    @Test
    fun allDayGivesEdgeAndRowButNoArc() {
        val now = at("23:00")
        val allDay = listOf(
            AllDayOccurrence("x", LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6), "Libur", 0xFF8800FF.toInt()),
        )
        val p = plan(now, allDay = allDay)
        assertTrue(p.arcs.isEmpty())
        assertEquals(0xFF8800FF.toInt(), p.allDayEdgeColor)
        assertEquals(AgendaMarker.ALL_DAY, p.agendaRows.single().marker)

        val ended = plan(at("10:00", day = 6), allDay = allDay)
        assertNull(ended.allDayEdgeColor)
    }

    @Test
    fun crossingMidnightAndTwelveSeam() {
        val now = at("23:00")
        val p = plan(now, listOf(ev("late", at("22:00"), at("02:00", day = 5))))
        val arc = p.arcs.single()
        assertEquals(now, arc.start)
        assertEquals(90f, arc.sweepAngle, 0.01f) // 3 jam, tidak negatif melewati 12
        assertEquals(DialPlanner.angleOf(now, zone), arc.startAngle, 0.01f)
    }

    @Test
    fun angleConvention() {
        assertEquals(-90f, DialPlanner.angleOf(at("12:00"), zone), 0.01f)
        assertEquals(0f, DialPlanner.angleOf(at("15:00"), zone), 0.01f)
        assertEquals(90f, DialPlanner.angleOf(at("06:00"), zone), 0.01f)
    }

    @Test
    fun nextBoundaryPicksEarliest() {
        val now = at("10:00:30")
        val p = plan(now, listOf(ev("a", at("09:00"), at("10:00:45"))))
        assertEquals(at("10:00:45"), p.nextBoundary)
        val q = plan(now)
        assertEquals(at("10:01"), q.nextBoundary)
    }

    @Test
    fun agendaRowsLimitedWithMoreCount() {
        val now = at("09:00")
        val events = (1..5).map { ev("E$it", at("%02d:00".format(9 + it)), at("%02d:30".format(9 + it))) }
        val p = plan(now, events)
        assertEquals(3, p.agendaRows.size)
        assertEquals(2, p.agendaMoreCount)
    }
}
