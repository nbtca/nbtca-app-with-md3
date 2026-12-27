package space.nbtca.app.core.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import space.nbtca.app.core.model.RepairTicket
import space.nbtca.app.core.model.TicketTimeline
import space.nbtca.app.core.util.epochMillis
import java.net.URLEncoder

private val json = Json { isLenient = true }

// PATCH requires the phone key. Blank fields preserve the hidden channel and preference.
internal fun ticketUpdateBody(problem: String, model: String, phone: String, qq: String) =
    buildJsonObject {
        put("problem", problem.trim())
        put("model", model.trim())
        put("phone", phone.trim())
        put("qq", qq.trim())
    }.toString()

/** Only the authenticated summary contains viewer-specific actions. Lists never fetch contacts. */
internal fun loadTicketDetail(
    id: String,
    staff: Boolean,
    authenticated: Boolean,
    get: (String) -> Result<String>
): RepairTicket {
    val path = "/events/${URLEncoder.encode(id, "UTF-8")}"
    val summary = parseTicket(get(path).getOrThrow())?.takeIf { it.id == id }
        ?: throw ApiException("无法解析工单详情", null)
    if (!authenticated) return summary.copy(availableActions = emptySet(), isOwner = false, isAssignee = false)

    val detail = if ("viewDetail" in summary.availableActions) {
        val prefix = if (staff) "/member" else "/client"
        get(prefix + path).getOrNull()?.let(::parseTicket)?.takeIf { it.id == summary.id }
    } else null
    // If status changed between calls, discard stale actions and contact access.
    if (detail != null && detail.status != summary.status) return detail
    val ticket = if (detail == null) summary else summary.copy(
        photos = detail.photos, timeline = detail.timeline
    )
    if (!ticket.canViewContact) return ticket
    val contact = get("$path/contact").mapCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
    val value = (contact?.get("value") as? JsonPrimitive)?.contentOrNull.orEmpty()
    return when ((contact?.get("channel") as? JsonPrimitive)?.contentOrNull) {
        "phone" -> ticket.copy(phone = value)
        "qq" -> ticket.copy(qq = value)
        else -> ticket
    }
}

internal fun parseTicketList(body: String): List<RepairTicket> {
    return try {
        val flat = body.trim()
        if (flat.startsWith("{")) {
            val obj = json.parseToJsonElement(flat).jsonObject
            val array = obj["data"] as? JsonArray ?: return emptyList()
            array.mapNotNull { parseTicketElement(it) }
        } else {
            val array = json.parseToJsonElement(flat) as? JsonArray ?: return emptyList()
            array.mapNotNull { parseTicketElement(it) }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun parseTicket(body: String): RepairTicket? = runCatching {
    val root = json.parseToJsonElement(body.trim())
    val element = if (root is JsonObject && root["data"] is JsonObject) root["data"]!! else root
    parseTicketElement(element)
}.getOrNull()

private fun parseTicketElement(element: JsonElement): RepairTicket? {
    val obj = element as? JsonObject ?: return null
    fun str(vararg keys: String): String {
        for (key in keys) {
            val value = obj[key]
            if (value is JsonPrimitive) {
                val content = value.contentOrNull
                if (!content.isNullOrBlank()) return content
            }
        }
        return ""
    }

    val eventId = str("eventId", "number").takeIf { it.isNotBlank() } ?: return null
    val model = str("model", "deviceType")
    val problem = str("problem", "description")
    val status = str("status").ifBlank { "open" }

    val assignee = obj["assignee"] as? JsonObject
    val logs = obj["logs"] as? JsonArray

    val photos = mutableListOf<String>()
    (obj["photos"] as? JsonArray)?.forEach { item ->
        when (item) {
            is JsonPrimitive -> item.contentOrNull?.takeIf { it.isNotBlank() }?.let { photos.add(it) }
            is JsonObject -> item["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { photos.add(it) }
            else -> Unit
        }
    }

    val timeline = mutableListOf<TicketTimeline>()
    logs?.forEach { item ->
        val log = item as? JsonObject ?: return@forEach
        fun logStr(vararg keys: String): String {
            for (key in keys) {
                val v = log[key]
                if (v is JsonPrimitive) {
                    val c = v.contentOrNull
                    if (!c.isNullOrBlank() && c != "          ") return c
                }
            }
            return ""
        }
        val action = logStr("action", "status")
        timeline.add(
            TicketTimeline(
                status = action,
                title = logStr("actionText", "title").ifBlank { statusTitle(action) },
                detail = logStr("description", "content", "detail"),
                timestamp = logStr("gmtCreate", "createdAt")
            )
        )
    }

    val firstLine = problem.lineSequence().firstOrNull()?.trim().orEmpty()
    return RepairTicket(
        id = eventId,
        title = firstLine.ifEmpty { model },
        deviceType = model.ifEmpty { "设备" },
        description = problem,
        status = status,
        isOwner = (obj["isOwner"] as? JsonPrimitive)?.booleanOrNull == true,
        isAssignee = (obj["isAssignee"] as? JsonPrimitive)?.booleanOrNull == true,
        availableActions = (obj["availableActions"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty(),
        size = str("size"),
        photos = photos,
        timeline = timeline,
        createdAt = str("gmtCreate", "created_at"),
        createdEpoch = epochMillis(str("gmtCreate", "created_at")),
        updatedAt = str("gmtModified", "updated_at"),
        memberName = assignee?.let { it["alias"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "未设置昵称" } },
        memberAvatar = assignee?.get("avatar")?.jsonPrimitive?.contentOrNull,
        closedByName = (obj["closedBy"] as? JsonObject)?.get("alias")?.jsonPrimitive?.contentOrNull
    )
}

/** Saturday 日志 action 与工单 status 两套词表都要覆盖。 */
private fun statusTitle(status: String): String = when (status.lowercase()) {
    "create", "open" -> "提交报修"
    "accept", "accepted" -> "技术员接单"
    "commit", "committed" -> "提交维修报告"
    "close", "closed", "completed" -> "结单归档"
    "cancel", "cancelled", "canceled" -> "取消预约"
    "reject" -> "退回返工"
    "drop" -> "放弃工单"
    "photo" -> "上传现场照片"
    else -> status
}

class ApiException(message: String, val statusCode: Int? = null) : Exception(message)
