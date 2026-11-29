package space.nbtca.app.core.academic

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DormitoryReportsTest {
    @Test
    fun joinsOnlyMatchingSchoolRecordsAndKeepsOfficialScores() = runBlocking {
        val result = DormitoryReports.load { path, page, size ->
            assertEquals(50, size)
            assertEquals(1, page)
            if (path == DormitoryInspectionKind.Room.path) {
                response(DormitoryInspectionKind.Room, """${row("room")},"FS":"92","BZ":"宿舍备注"}""")
            } else {
                response(
                    DormitoryInspectionKind.Personal,
                    """${row("personal")},"DZ_GGFS":91,"DZ_GRFS":0,"JCFS":null}"""
                )
            }
        }.single()
        assertEquals("91", result.roomScore)
        assertEquals("0", result.personalScore)
        assertEquals("", result.totalScore)
        assertEquals("宿舍备注", result.roomInspection?.remark)
    }

    @Test
    fun checksEveryPageAndRejectsDuplicateRecords() = runBlocking {
        val error = runCatching {
            DormitoryReports.load { path, page, _ ->
                assertEquals(DormitoryInspectionKind.Personal.path, path)
                response(DormitoryInspectionKind.Personal, row("duplicate") + "}", total = 2, page = page)
            }
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    @Test
    fun sharesTheAcademicPortalAndCasWhileKeepingServicesSeparate() = runBlocking {
        val academic = SchoolWebTarget.Academic
        val dormitory = SchoolWebTarget.Dormitory
        val portal = SchoolWebTarget.Portal.entry
        val login = "https://authserver-443.webvpn.nbt.edu.cn/authserver/login?service=school"
        for (target in listOf(academic, dormitory)) {
            assertEquals(portal, target.allowedUrl(portal)?.toString())
            assertTrue(target.isLoginPage(login))
            assertTrue(target.isServicePage(target.entry))
            assertFalse(target.isServicePage(login))
            assertFalse(target.isServicePage(portal))
            assertNull(target.allowedUrl("https://${target.host}:444/"))
            assertNull(target.allowedUrl("https://${target.host}.example.org/"))
        }
        assertNull(academic.allowedUrl(dormitory.entry))
        assertNull(dormitory.allowedUrl(academic.entry))
        val error = runCatching { DormitoryReports.load { _, _, _ -> """{"code":"401"}""" } }.exceptionOrNull()
        assertTrue(error is DormitorySessionExpired)
    }

    private fun row(id: String) =
        """{"WID":"$id","SSLMC":"模拟楼","FJH":"101","JCRQ":"2026-11-01","ZC":"8","JCBM":"batch","SSDM":"room-101","XN":"2026","XQ":"1","JCLXDM":1"""

    private fun response(kind: DormitoryInspectionKind, rows: String, total: Int = 1, page: Int = 1) =
        """{"datas":{"${kind.action}":{"totalSize":"$total","pageNumber":"$page","pageSize":50,"rows":[$rows]}}}"""
}
