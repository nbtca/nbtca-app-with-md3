package space.nbtca.app.core.academic

import java.time.LocalDate
import java.time.ZoneId

internal fun academicToday(): LocalDate = LocalDate.now(ZoneId.of("Asia/Shanghai"))

internal data class TermPeriod(val year: Int, val semester: Int) {
    val sequence: Int get() = year * 3 + semester

    companion object {
        fun forDate(date: LocalDate) = when (date.monthValue) {
            in 9..12 -> TermPeriod(date.year, 1)
            1 -> TermPeriod(date.year - 1, 1)
            else -> TermPeriod(date.year - 1, 2)
        }
    }
}

private val yearPattern = Regex("""(?<!\d)(20\d{2})(?!\d)""")
internal fun academicYear(value: String, label: String): Int? =
    yearPattern.find(value)?.value?.toInt() ?: yearPattern.find(label)?.value?.toInt()

internal fun semesterNumber(value: String, label: String): Int? = when (value) {
    "3" -> 1
    "12" -> 2
    "16" -> 3
    else -> when (label.trim()) {
        "1", "第一学期", "第1学期", "秋季学期" -> 1
        "2", "第二学期", "第2学期", "春季学期" -> 2
        "3", "第三学期", "第3学期", "夏季学期" -> 3
        else -> null
    }
}

private fun AcademicSnapshot.period(): TermPeriod? {
    val year = academicYear(term?.academicYear.orEmpty(), termLabel) ?: return null
    val label = term?.semesterLabel ?: termLabel.substringAfterLast('·').substringAfterLast('-')
    val number = semesterNumber(term?.semester.orEmpty(), label) ?: return null
    return TermPeriod(year, number)
}

internal fun defaultSnapshot(snapshots: List<AcademicSnapshot>, today: LocalDate): AcademicSnapshot? {
    val expected = TermPeriod.forDate(today)
    val dated = snapshots.filter { snapshot ->
        val monday = timetableWeekOne(snapshot.timetableDays, null)
        timetableCurrentWeek(today, monday, snapshot.timetableDays.maxOfOrNull { it.week } ?: 0) != null
    }
    val candidates = dated.ifEmpty { snapshots }
    val periods = candidates.mapNotNull { snapshot -> snapshot.period()?.let { it.sequence to snapshot } }
    return periods.filter { it.first <= expected.sequence }.maxByOrNull { it.first }?.second
        ?: periods.minByOrNull { it.first }?.second
        ?: candidates.maxByOrNull { it.updatedAt }
}
