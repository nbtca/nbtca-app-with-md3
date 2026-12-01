package space.nbtca.app.core.academic

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class AcademicTermSelectionTest {
    private fun snapshot(year: Int, code: String, label: String): AcademicSnapshot {
        val term = AcademicTerm("$year", code, "$year-${year + 1}", label)
        return AcademicSnapshot(termLabel = term.label, term = term)
    }

    @Test fun currentSemesterWinsRegardlessOfSyncOrder() {
        val old = snapshot(2025, "16", "第三学期")
        val autumn = snapshot(2026, "3", "第一学期")
        val spring = snapshot(2026, "12", "第二学期")
        val snapshots = listOf(old, spring, autumn)
        for (order in listOf(snapshots, snapshots.reversed())) {
            assertEquals(autumn, defaultSnapshot(order, LocalDate.of(2026, 11, 30)))
            assertEquals(autumn, defaultSnapshot(order, LocalDate.of(2027, 1, 15)))
            assertEquals(spring, defaultSnapshot(order, LocalDate.of(2027, 3, 1)))
        }
    }

    @Test fun missingCurrentTermFallsBackToNearestPastTermIncludingLegacySnapshots() {
        val past = AcademicSnapshot(termLabel = "2025-2026 · 第三学期")
        assertEquals(past, defaultSnapshot(listOf(snapshot(2024, "3", "第一学期"), past,
            snapshot(2027, "3", "第一学期")), LocalDate.of(2026, 11, 30)))
    }
}
