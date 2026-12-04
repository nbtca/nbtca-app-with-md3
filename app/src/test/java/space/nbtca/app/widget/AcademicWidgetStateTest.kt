package space.nbtca.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import space.nbtca.app.core.academic.AcademicSnapshot
import space.nbtca.app.core.academic.ExamItem
import space.nbtca.app.core.academic.TimetableCourse
import space.nbtca.app.core.academic.TimetableDay
import space.nbtca.app.core.academic.TimetablePeriod
import space.nbtca.app.core.parse.SchoolWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AcademicWidgetStateTest {
    private val monday = "2026-09-14"
    private fun at(time: String, date: String = monday) =
        ZonedDateTime.parse("${date}T${time}+08:00[Asia/Shanghai]")

    private val morning = TimetableCourse("高等数学", "王老师", "教三 201", 1, 1, 2, listOf(1, 3))
    private val afternoon = TimetableCourse("线性代数", "张老师", "教一 102", 1, 5, 5)
    private val snapshot = AcademicSnapshot(
        termLabel = "2026-2027 · 第一学期",
        timetable = listOf(
            afternoon, morning,
            morning.copy(name = "双周课程", weeks = listOf(2)),
            morning.copy(name = "周三课程", weekday = 3)
        ),
        timetableDays = listOf(TimetableDay(1, 1, monday)),
        timetablePeriods = mapOf(
            1 to TimetablePeriod("08:05", "08:50"),
            2 to TimetablePeriod("09:00", "09:45"),
            5 to TimetablePeriod("13:30", "14:15")
        )
    )

    @Test fun switchesAtThirtyMinutesAndReturnsToTimetableAtTheStart() {
        fun state(time: String) = academicWidgetState(listOf(snapshot), at(time))
        val before = state("07:34:59")
        assertEquals(listOf(morning, afternoon), (before.content as WidgetContent.Timetable).courses.map { it.course })
        assertEquals(at("07:35"), before.nextRefresh)

        val upcoming = state("07:35")
        val expected = WidgetCourse(morning, LocalTime.of(8, 5), LocalTime.of(9, 45))
        assertEquals(WidgetContent.Upcoming(expected), upcoming.content)
        assertEquals(at("08:05"), upcoming.nextRefresh)
        assertEquals(upcoming, state("08:04:59"))

        val started = state("08:05")
        assertEquals(before.content, started.content)
        assertEquals(at("09:45"), started.nextRefresh)
        assertEquals(afternoon, (state("13:29").content as WidgetContent.Upcoming).course.course)
        assertEquals(at("14:15"), state("13:30").nextRefresh)
    }

    @Test fun removesCoursesAtTheirLastPeriodEndAndRefreshesAtTheNextChange() {
        fun state(time: String) = academicWidgetState(listOf(snapshot), at(time))
        fun courses(state: AcademicWidgetState) =
            (state.content as WidgetContent.Timetable).courses.map { it.course }

        // The morning course spans two periods and stays visible through the break.
        assertEquals(listOf(morning, afternoon), courses(state("08:50")))
        assertEquals(listOf(morning, afternoon), courses(state("09:44:59")))

        val morningEnded = state("09:45")
        assertEquals(listOf(afternoon), courses(morningEnded))
        assertEquals(at("13:00"), morningEnded.nextRefresh)
        assertEquals(listOf(afternoon), courses(state("14:14:59")))

        val dayEnded = state("14:15")
        assertEquals(emptyList<TimetableCourse>(), courses(dayEnded))
        assertEquals(at("00:00", "2026-09-15"), dayEnded.nextRefresh)
    }

    @Test fun removesACourseWithAnEndTimeAndKeepsCoursesWithMissingEndTimes() {
        val partialTimes = snapshot.copy(timetablePeriods = mapOf(
            2 to TimetablePeriod("", "09:45"),
            5 to TimetablePeriod("13:30", "")
        ))
        val before = academicWidgetState(listOf(partialTimes), at("09:44:59"))
        assertEquals(at("09:45"), before.nextRefresh)
        val after = academicWidgetState(listOf(partialTimes), at("15:00"))
        assertEquals(afternoon, (after.content as WidgetContent.Timetable).courses.single().course)
        assertEquals(at("00:00", "2026-09-15"), after.nextRefresh)
    }

    @Test fun examsFromAllTermsStayVisibleAllDayInTimeOrder() {
        val first = ExamItem("大学物理", timeText = "第1周 2026年9月14日（9：00-11：00）", location = "SC301", seat = "013")
        val later = ExamItem("线性代数", timeText = "2026/09/14(14:00-15:30)", location = "SC402", seat = "26")
        val otherTerm = AcademicSnapshot(termLabel = "2025-2026 · 第二学期", exams = listOf(first))
        val exams = listOf(
            later, first.copy(timeText = "时间待定"), first.copy(timeText = "2025-09-14 08:00"),
            first.copy(timeText = "2026-09-15 08:00")
        )
        val snapshots = listOf(snapshot.copy(exams = exams), otherTerm)
        val expected = WidgetContent.Exams(listOf(
            WidgetExam(first, otherTerm.termKey),
            WidgetExam(later, snapshot.termKey)
        ))
        for (time in listOf("00:00", "07:35", "23:59:59")) {
            val state = academicWidgetState(snapshots, at(time))
            assertEquals(expected, state.content)
            assertEquals(at("00:00", "2026-09-15"), state.nextRefresh)
        }
        val nextDay = academicWidgetState(snapshots, at("00:00", "2026-09-15"))
        assertEquals(listOf(WidgetExam(exams.last(), snapshot.termKey)), (nextDay.content as WidgetContent.Exams).exams)
        val afterExams = academicWidgetState(snapshots, at("09:00", "2026-09-16"))
        assertEquals("周三课程", (afterExams.content as WidgetContent.Timetable).courses.single().course.name)
    }

    @Test fun filtersHistoricalTermsAndUsesCampusDateAndLegacyCalendar() {
        val legacy = snapshot.copy(timetableDays = emptyList())
        val old = snapshot.copy(
            termLabel = "2025-2026 · 第一学期",
            timetableDays = listOf(TimetableDay(1, 1, "2025-09-15"))
        )
        val weekInfo = SchoolWeek(termMondays = mapOf("2026-fall" to monday))
        // The device is still on Sunday, but it is Monday morning on campus.
        val deviceNow = at("07:50").withZoneSameInstant(ZoneId.of("America/Los_Angeles"))
        val state = academicWidgetState(listOf(old, legacy), deviceNow, weekInfo)
        assertEquals(1, state.week)
        assertEquals(at("07:50").toLocalDate(), state.date)
        assertEquals(morning, (state.content as WidgetContent.Upcoming).course.course)
        val quietDay = academicWidgetState(listOf(legacy), at("08:00", "2026-09-15"), weekInfo)
        assertEquals(WidgetContent.Timetable(emptyList()), quietDay.content)
    }

    @Test fun usesAnExplicitTeachingDayOnTheMappedDateOnly() {
        val changed = snapshot.copy(timetableDays = listOf(
            TimetableDay(1, 1, "2026-09-19"),
            TimetableDay(1, 2, "2026-09-15")
        ))
        val calendar = SchoolWeek(termMondays = mapOf("2026-fall" to monday))
        val saturday = academicWidgetState(listOf(changed), at("07:35", "2026-09-19"), calendar)
        assertEquals(morning, (saturday.content as WidgetContent.Upcoming).course.course)
        val originalMonday = academicWidgetState(listOf(changed), at("07:35"), calendar)
        assertEquals(WidgetContent.Timetable(emptyList()), originalMonday.content)
    }

    @Test fun missingMetadataKeepsPeriodRowsAndUnknownWeeksDoNotShowOldCourses() {
        val noTimes = snapshot.copy(timetablePeriods = mapOf(1 to TimetablePeriod("待定", "")))
        val state = academicWidgetState(listOf(noTimes), at("07:35"))
        val row = (state.content as WidgetContent.Timetable).courses.first()
        assertEquals(morning, row.course)
        assertNull(row.start)
        assertNull(row.end)
        assertEquals(at("00:00", "2026-09-15"), state.nextRefresh)

        val unknown = academicWidgetState(listOf(snapshot.copy(timetableDays = emptyList())), at("07:35"))
        assertEquals(WidgetContent.Unavailable(WidgetUnavailableReason.UNKNOWN_WEEK), unknown.content)
        val past = academicWidgetState(listOf(snapshot), at("07:35", "2027-09-14"))
        assertEquals(WidgetContent.Unavailable(WidgetUnavailableReason.OUTSIDE_TERM), past.content)
        val noData = academicWidgetState(emptyList(), at("07:35"))
        assertEquals(WidgetContent.Unavailable(WidgetUnavailableReason.NO_DATA), noData.content)
    }
}
