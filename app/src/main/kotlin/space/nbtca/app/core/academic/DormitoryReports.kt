package space.nbtca.app.core.academic

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class DormitoryInspectionKind(module: String, val action: String) {
    Room("dorm_health_student", "sswsxs_sswsxsbg"),
    Personal("person_health_student", "grwsxs_grwsxsbg");

    val path = "/xsfw/sys/sswsapp/modules/$module/$action.do"
}

internal data class DormitoryInspection(
    val id: String,
    val kind: DormitoryInspectionKind,
    val building: String,
    val room: String,
    val date: String,
    val week: String,
    val type: String,
    val typeCode: String,
    val year: String,
    val semester: String,
    val yearLabel: String,
    val semesterLabel: String,
    val batchId: String,
    val dormitoryId: String,
    val roomScore: String,
    val personalScore: String,
    val totalScore: String,
    val remark: String,
    val deductions: String,
    val hasAttachments: Boolean
) {
    val location: String
        get() = listOfNotNull(
            building.takeIf(String::isNotBlank)?.let { "$it 幢" },
            room.takeIf(String::isNotBlank)?.let { "$it 室" }
        ).joinToString(" · ")

    val correlationKey: List<String>?
        get() = if (batchId.isBlank() || dormitoryId.isBlank()) null
        else listOf(batchId, dormitoryId, year, semester, date, typeCode, week)
}

internal data class DormitoryReport(val inspection: DormitoryInspection, val roomInspection: DormitoryInspection?) {
    val id get() = "${inspection.kind}:${inspection.id}"
    val roomScore get() = inspection.roomScore.ifBlank { roomInspection?.roomScore.orEmpty() }
    val personalScore get() = inspection.personalScore
    val totalScore get() = inspection.totalScore
    val hasAttachments get() = inspection.hasAttachments || roomInspection?.hasAttachments == true

    fun matches(keyword: String): Boolean = keyword.isBlank() || listOf(
        inspection.date, inspection.location, inspection.type, inspection.remark, inspection.deductions,
        roomScore, personalScore, totalScore, roomInspection?.remark.orEmpty(), roomInspection?.deductions.orEmpty()
    ).any { it.contains(keyword, ignoreCase = true) }
}

internal class DormitorySessionExpired : Exception("学校登录已失效，请完成认证后继续查询。")

internal object DormitoryReports {
    private const val PAGE_SIZE = 50
    private const val MAX_PAGES = 100
    private const val MAX_RECORDS = 5000

    suspend fun load(fetch: suspend (path: String, page: Int, size: Int) -> String): List<DormitoryReport> {
        val personal = loadInspections(DormitoryInspectionKind.Personal, fetch)
        val rooms = loadInspections(DormitoryInspectionKind.Room, fetch)
        val roomGroups = rooms.mapNotNull { row -> row.correlationKey?.let { it to row } }
            .groupBy({ it.first }, { it.second })
        val personalGroups = personal.groupingBy { it.correlationKey }.eachCount()
        val matched = mutableSetOf<String>()
        val reports = personal.map { row ->
            val key = row.correlationKey
            val room = if (key != null && personalGroups[key] == 1) roomGroups[key]?.singleOrNull() else null
            if (room != null) matched.add(room.id)
            DormitoryReport(row, room)
        } + rooms.filter { it.id !in matched }.map { DormitoryReport(it, it) }
        return reports.sortedWith(compareByDescending<DormitoryReport> { it.inspection.date }.thenBy { it.id })
    }

    private suspend fun loadInspections(
        kind: DormitoryInspectionKind,
        fetch: suspend (String, Int, Int) -> String
    ): List<DormitoryInspection> {
        val records = mutableListOf<DormitoryInspection>()
        val ids = mutableSetOf<String>()
        var total: Int? = null
        for (page in 1..MAX_PAGES) {
            currentCoroutineContext().ensureActive()
            val result = parsePage(fetch(kind.path, page, PAGE_SIZE), kind, page)
            check(result.number == page && (total == null || total == result.total) &&
                records.size + result.rows.size <= result.total && result.rows.all { ids.add(it.id) }) {
                "学校返回的检查记录分页不完整，请重新查询。"
            }
            total = result.total
            records.addAll(result.rows)
            if (records.size == total) return records
            check(result.rows.isNotEmpty()) { "学校返回的检查记录分页不完整，请重新查询。" }
        }
        error("学校返回的检查记录分页不完整，请重新查询。")
    }

    private data class Page(val rows: List<DormitoryInspection>, val number: Int, val total: Int)

    private fun parsePage(raw: String, kind: DormitoryInspectionKind, requestedPage: Int): Page {
        val response = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: error("学工系统返回了网页或无法识别的响应，请在学校页面确认登录后重试。")
        if (response.text("code") in setOf("401", "403", "-1")) throw DormitorySessionExpired()
        check((response["success"] as? JsonPrimitive)?.booleanOrNull != false) {
            "学工系统未接受查询，请在学校页面确认登录后重试。"
        }
        val values = (response["datas"] as? JsonObject)?.get(kind.action) as? JsonObject
            ?: error("学工系统响应缺少检查数据，请在学校页面确认登录后重试。")
        val total = values.number("totalSize")
        val number = values.number("pageNumber", requestedPage)
        val size = values.number("pageSize", PAGE_SIZE)
        check(total != null && total in 0..MAX_RECORDS && number != null && number > 0 && size != null && size in 1..100) {
            "学工系统返回了异常分页，请重新查询。"
        }
        val rawRows = values["rows"] as? JsonArray
            ?: if (total == 0 && (values["rows"] == null || values["rows"] == JsonNull)) JsonArray(emptyList())
            else error("学工系统返回了无法识别的检查记录。")
        check(rawRows.size <= size && rawRows.size <= total) { "学工系统返回了异常分页，请重新查询。" }
        val rows = rawRows.map { element ->
            val row = element as? JsonObject ?: error("学工系统返回了无法识别的检查记录。")
            val id = row.text("WID")
            check(id.isNotBlank()) { "学工系统返回的记录缺少标识，请重新查询。" }
            DormitoryInspection(
                id = id, kind = kind, building = row.text("SSLMC"), room = row.text("FJH"),
                date = row.text("JCRQ"), week = row.text("ZC"), type = row.text("JCLXDM_DISPLAY"), typeCode = row.text("JCLXDM"),
                year = row.text("XN"), semester = row.text("XQ"), yearLabel = row.text("XN_DISPLAY"),
                semesterLabel = row.text("XQ_DISPLAY"), batchId = row.text("JCBM"), dormitoryId = row.text("SSDM"),
                roomScore = row.text(if (kind == DormitoryInspectionKind.Personal) "DZ_GGFS" else "FS"),
                personalScore = if (kind == DormitoryInspectionKind.Personal) row.text("DZ_GRFS") else "",
                totalScore = if (kind == DormitoryInspectionKind.Personal) row.text("JCFS") else "",
                remark = row.text("BZ"), deductions = row.text("WGLXDM_DISPLAY"),
                hasAttachments = row.text("FJ").isNotBlank()
            )
        }
        return Page(rows, number, total)
    }

    private fun JsonObject.text(key: String): String =
        (get(key) as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.number(key: String, missing: Int? = null): Int? {
        val value = get(key)
        if (value == null || value == JsonNull) return missing
        return text(key).takeIf { digits -> digits.isNotEmpty() && digits.all { it in '0'..'9' } }?.toIntOrNull()
    }
}
