package space.nbtca.app.widget

import space.nbtca.app.core.academic.AcademicSnapshot
import space.nbtca.app.core.academic.ExamItem
import space.nbtca.app.core.academic.TimetableCourse
import space.nbtca.app.core.academic.calendarMonday
import space.nbtca.app.core.academic.currentWeek
import space.nbtca.app.core.academic.defaultSnapshot
import space.nbtca.app.core.academic.timetableWeekOne
import space.nbtca.app.core.parse.SchoolWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal data class AcademicWidgetState(
    val date: LocalDate,
    val week: Int?,
    val content: WidgetContent,
    val nextRefresh: ZonedDateTime
)

internal sealed interface WidgetContent {
    data class Timetable(val courses: List<WidgetCourse>) : WidgetContent
    data class Upcoming(val course: WidgetCourse) : WidgetContent
    data class Exams(val exams: List<WidgetExam>) : WidgetContent
    data class Unavailable(val reason: WidgetUnavailableReason) : WidgetContent
}

internal enum class WidgetUnavailableReason { NO_DATA, UNKNOWN_WEEK, OUTSIDE_TERM }

internal data class WidgetCourse(val course: TimetableCourse, val start: LocalTime?, val end: LocalTime?)

internal data class WidgetExam(val exam: ExamItem, val termKey: String)

private val campusZone = ZoneId.of("Asia/Shanghai")
private val bellTimeFormat = DateTimeFormatter.ofPattern("H:mm[:ss]")
private val examDate = Regex("""(?<!\d)(\d{4})\s*[-/.年]\s*(\d{1,2})\s*[-/.月]\s*(\d{1,2})(?!\d)""")
private val examTime = Regex("""(?<!\d)(?:[01]?\d|2[0-3])[:：][0-5]\d(?!\d)""")

private fun String.bellTime(): LocalTime? =
    runCatching { LocalTime.parse(trim().replace('：', ':'), bellTimeFormat) }.getOrNull()

private fun ExamItem.isOn(date: LocalDate): Boolean {
    val match = examDate.find(timeText) ?: return false
    val (year, month, day) = match.destructured
    return year.toInt() == date.year && month.toInt() == date.monthValue && day.toInt() == date.dayOfMonth
}

private fun examsOn(snapshots: List<AcademicSnapshot>, date: LocalDate): WidgetContent.Exams? {
    val exams = snapshots.sortedByDescending { it.updatedAt }.flatMap { snapshot ->
        snapshot.exams.filter { it.isOn(date) }.map { WidgetExam(it, snapshot.termKey) }
    }.distinctBy { it.exam }.sortedBy {
        examTime.find(it.exam.timeText)?.value?.bellTime() ?: LocalTime.MAX
    }
    return if (exams.isEmpty()) null else WidgetContent.Exams(exams)
}

private fun AcademicSnapshot.coursesOn(week: Int, date: LocalDate): List<WidgetCourse> {
    val weekDays = timetableDays.filter { it.week == week }
    val mapped = weekDays.firstOrNull { it.date == date.toString() }
    val weekday = mapped?.weekday ?: date.dayOfWeek.value
    if (mapped == null && weekDays.any { it.weekday == weekday }) return emptyList()
    return timetable.filter { it.weekday == weekday && (it.weeks.isEmpty() || week in it.weeks) }
        .sortedBy { it.startPeriod }
        .map { course ->
            WidgetCourse(
                course,
                timetablePeriods[course.startPeriod]?.start?.bellTime(),
                timetablePeriods[course.endPeriod]?.end?.bellTime()
            )
        }
}

internal fun academicWidgetState(
    snapshots: List<AcademicSnapshot>,
    now: ZonedDateTime,
    schoolWeek: SchoolWeek? = null
): AcademicWidgetState {
    val campusNow = now.withZoneSameInstant(campusZone)
    val today = campusNow.toLocalDate()
    val midnight = today.plusDays(1).atStartOfDay(campusZone)
    val active = snapshots.filter { it.currentWeek(today, schoolWeek) != null }
    val snapshot = defaultSnapshot(active.ifEmpty { snapshots }, today)
    val week = snapshot?.currentWeek(today, schoolWeek)

    examsOn(snapshots, today)?.let { exams ->
        return AcademicWidgetState(today, week, exams, midnight)
    }

    if (snapshot == null || week == null) {
        val reason = when {
            snapshot == null -> WidgetUnavailableReason.NO_DATA
            snapshot.calendarMonday(schoolWeek) != null || timetableWeekOne(snapshot.timetableDays, null) != null ->
                WidgetUnavailableReason.OUTSIDE_TERM
            else -> WidgetUnavailableReason.UNKNOWN_WEEK
        }
        return AcademicWidgetState(today, null, WidgetContent.Unavailable(reason), midnight)
    }

    val campusTime = campusNow.toLocalTime()
    val courses = snapshot.coursesOn(week, today).filter { it.end == null || it.end > campusTime }
    val next = courses.mapNotNull { course ->
        course.start?.let { today.atTime(it).atZone(campusZone) to course }
    }.filter { (start, _) -> start > campusNow }.minByOrNull { it.first }
    val reminder = next?.first?.minusMinutes(30)
    if (next != null && reminder != null && campusNow >= reminder) {
        val (start, course) = next
        return AcademicWidgetState(today, week, WidgetContent.Upcoming(course), start)
    }

    val nextEnd = courses.mapNotNull { it.end }.minOrNull()?.let { today.atTime(it).atZone(campusZone) }
    val nextRefresh = listOfNotNull(reminder, nextEnd, midnight).min()
    return AcademicWidgetState(today, week, WidgetContent.Timetable(courses), nextRefresh)
}
