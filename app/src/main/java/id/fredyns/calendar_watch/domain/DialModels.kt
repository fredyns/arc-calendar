package id.fredyns.calendar_watch.domain

import java.time.Instant
import java.time.LocalDate

data class CalendarOccurrence(
    val key: String,
    val begin: Instant,
    val end: Instant,
    val title: String?,
    val color: Int,
    /** Dari akun Outlook/Exchange; busurnya diberi titik-titik di tengah sebagai pembeda. */
    val isOutlook: Boolean = false,
)

data class AllDayOccurrence(
    val key: String,
    val startDate: LocalDate,
    val endDateExclusive: LocalDate,
    val title: String?,
    val color: Int,
)

data class PlannedArc(
    val key: String,
    val ring: Int,
    val start: Instant,
    val end: Instant,
    val startAngle: Float,
    val sweepAngle: Float,
    val color: Int,
    val isOutlook: Boolean = false,
)

data class PlannedDot(val prayer: Prayer, val time: Instant, val angle: Float, val alpha: Float, val past: Boolean)

enum class AgendaMarker { ALL_DAY, CURRENT, FUTURE }

data class AgendaRow(val marker: AgendaMarker, val color: Int, val timeLabel: String, val title: String?)

data class RenderPlan(
    val now: Instant,
    val nowAngle: Float,
    val hourAngle: Float,
    val minuteAngle: Float,
    val secondAngle: Float,
    val arcs: List<PlannedArc>,
    val overflowCount: Int,
    val dots: List<PlannedDot>,
    val allDayEdgeColor: Int?,
    val agendaRows: List<AgendaRow>,
    val agendaMoreCount: Int,
    val dateLabel: String,
    val nextBoundary: Instant,
)
