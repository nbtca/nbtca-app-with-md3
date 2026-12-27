package space.nbtca.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import space.nbtca.app.core.auth.AuthManager
import space.nbtca.app.core.data.CalendarRepository
import space.nbtca.app.core.data.NewsRepository
import space.nbtca.app.core.data.StatusRepository
import space.nbtca.app.core.model.AssociationCalendar
import space.nbtca.app.core.model.NewsArticle
import space.nbtca.app.core.model.NewsFeedResult
import space.nbtca.app.core.model.RepairTicket
import space.nbtca.app.core.model.ServiceStatus
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 维修工单客户端（Saturday 直连）。
 * 资讯 / 校历 / 协会日历 / 服务状态已改为各自 Repository 直连上游，不再经过 BFF。
 */
class ApiClient(
    private val authManager: AuthManager,
    private val newsRepository: NewsRepository,
    private val calendarRepository: CalendarRepository,
    private val statusRepository: StatusRepository
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // ==========================================================
    // 基础请求
    // ==========================================================

    private suspend fun tokenOrNull(): String? = authManager.getValidAccessToken()

    private fun saturdayUrl(path: String): String = AuthManager.SATURDAY_ENDPOINT + path

    private fun execute(
        url: String,
        method: String = "GET",
        token: String? = null,
        body: String? = null,
        contentType: okhttp3.MediaType = jsonMedia
    ): Result<String> {
        return try {
            val builder = Request.Builder().url(url).addHeader("Accept", "application/json")
            if (!token.isNullOrEmpty()) builder.addHeader("Authorization", "Bearer $token")
            when (method) {
                "POST" -> builder.post((body ?: "{}").toRequestBody(contentType))
                "PATCH" -> builder.patch((body ?: "{}").toRequestBody(contentType))
                "DELETE" -> builder.delete((body ?: "{}").toRequestBody(contentType))
                else -> builder.get()
            }
            http.newCall(builder.build()).execute().use { res ->
                val text = res.body?.string().orEmpty()
                if (res.isSuccessful) Result.success(text)
                else Result.failure(ApiException(decodeError(text, res.code), res.code))
            }
        } catch (e: Exception) {
            Result.failure(ApiException(e.message ?: "网络请求失败", null))
        }
    }

    private fun decodeError(body: String, code: Int): String {
        val detail = runCatching {
            val obj = json.parseToJsonElement(body).jsonObject
            listOf("detail", "message", "title", "error")
                .firstNotNullOfOrNull { key -> obj[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } }
        }.getOrNull()
        if (!detail.isNullOrBlank()) return detail
        return when (code) {
            401, 403 -> "登录凭证缺失或已失效，请重新登录"
            404 -> "请求的资源不存在"
            in 500..599 -> "服务暂时不可用 ($code)"
            else -> "请求失败 ($code)"
        }
    }

    // ==========================================================
    // 资讯 / 工具：全部直连上游 Repository
    // ==========================================================

    suspend fun getNewsFeed(force: Boolean = false): NewsFeedResult = newsRepository.getFeed(force)

    suspend fun getArticle(id: String, forceRefresh: Boolean = false): Result<NewsArticle> = newsRepository.getArticle(id, forceRefresh)

    suspend fun getAssociationCalendar(forceRefresh: Boolean = false): Result<AssociationCalendar> =
        calendarRepository.getAssociationCalendar(forceRefresh)

    /** 校历：当前教学周与总周数（用于课表按周翻页）。 */
    suspend fun getSchoolWeek() = calendarRepository.getSchoolWeek()

    suspend fun getServiceStatus(forceRefresh: Boolean = false): ServiceStatus = statusRepository.get(forceRefresh)

    // ==========================================================
    // 维修工单（Saturday 直连）
    // ==========================================================

    suspend fun getClientTickets(limit: Int = 100): List<RepairTicket> = withContext(Dispatchers.IO) {
        requestTickets(saturdayUrl("/client/events?limit=$limit&offset=0&order=desc"), requireAuth = true)
    }

    suspend fun getMemberTickets(limit: Int = 100): List<RepairTicket> = withContext(Dispatchers.IO) {
        requestTickets(saturdayUrl("/member/events?limit=$limit&offset=0&order=desc"), requireAuth = true)
    }

    /** 公开队列按建立时间倒序，保证最新的报修单先出现。 */
    suspend fun getPublicTickets(limit: Int = 100): List<RepairTicket> = withContext(Dispatchers.IO) {
        requestTickets(saturdayUrl("/events?limit=$limit&offset=0&order=desc"), requireAuth = false)
    }

    private suspend fun requestTickets(url: String, requireAuth: Boolean): List<RepairTicket> {
        val token = tokenOrNull()
        if (requireAuth && token.isNullOrEmpty()) return emptyList()
        val res = execute(url, token = token)
        val body = res.getOrNull() ?: return emptyList()
        return parseTicketList(body)
    }

    suspend fun getTicketDetail(id: String): Result<RepairTicket> = withContext(Dispatchers.IO) {
        val staff = authManager.state.value.isRepairStaff
        // Keep the same viewer across the summary, evidence and contact requests.
        val token = tokenOrNull()
        runCatching {
            loadTicketDetail(id, staff, !token.isNullOrBlank()) { path ->
                execute(saturdayUrl(path), token = token)
            }
        }
    }

    suspend fun createTicket(
        problem: String,
        model: String,
        phone: String,
        qq: String
    ): Result<RepairTicket> = withContext(Dispatchers.IO) {
        if (problem.isBlank()) return@withContext Result.failure(ApiException("问题描述不能为空", null))
        if (phone.isBlank()) return@withContext Result.failure(ApiException("电话号码不能为空", null))
        val token = tokenOrNull()
        if (token.isNullOrEmpty()) {
            return@withContext Result.failure(ApiException("登录凭证缺失或已失效，请重新登录", 401))
        }
        val payload = buildJsonObject {
            put("problem", problem.trim())
            put("model", model.ifBlank { "设备" })
            put("phone", phone.trim())
            put("qq", qq.trim())
            put("contactPreference", "phone")
        }.toString()
        val res = execute(saturdayUrl("/client/event"), "POST", token, payload)
        res.fold(
            onSuccess = { body ->
                val ticket = parseTicket(body)
                if (ticket != null) Result.success(ticket)
                else Result.failure(ApiException("工单提交成功但返回数据无法解析", null))
            },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun updateClientEvent(id: String, problem: String, model: String, phone: String, qq: String):
        Result<RepairTicket> = withContext(Dispatchers.IO) {
        val payload = ticketUpdateBody(problem, model, phone, qq)
        val res = execute(
            saturdayUrl("/client/events/${URLEncoder.encode(id, "UTF-8")}"),
            "PATCH", tokenOrNull(), payload
        )
        res.fold(
            onSuccess = { body -> parseTicket(body)?.let { Result.success(it) } ?: Result.failure(ApiException("更新失败", null)) },
            onFailure = { Result.failure(it) }
        )
    }

    suspend fun cancelClientEvent(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        execute(saturdayUrl("/client/events/${URLEncoder.encode(id, "UTF-8")}"), "DELETE", tokenOrNull())
            .map { }
    }

    suspend fun acceptEvent(id: String): Result<RepairTicket> = withContext(Dispatchers.IO) {
        execute(saturdayUrl("/member/events/${URLEncoder.encode(id, "UTF-8")}/accept"), "POST", tokenOrNull())
            .mapCatching { body -> parseTicket(body) ?: throw ApiException("接单返回数据无法解析", null) }
    }

    suspend fun dropEvent(id: String): Result<RepairTicket> = withContext(Dispatchers.IO) {
        execute(saturdayUrl("/member/events/${URLEncoder.encode(id, "UTF-8")}/accept"), "DELETE", tokenOrNull())
            .mapCatching { body -> parseTicket(body) ?: throw ApiException("放弃工单返回数据无法解析", null) }
    }

    suspend fun commitEvent(id: String, content: String, size: String?): Result<RepairTicket> =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("content", content)
                if (!size.isNullOrBlank()) put("size", size)
            }.toString()
            execute(
                saturdayUrl("/member/events/${URLEncoder.encode(id, "UTF-8")}/commit"),
                "POST", tokenOrNull(), payload
            ).mapCatching { body -> parseTicket(body) ?: throw ApiException("提交维修报告返回数据无法解析", null) }
        }

    /**
     * 上传现场照片：POST /member/events/{id}/photos，multipart 字段名 photos。
     * 逐张上传并在失败时返回服务端原始错误，便于定位（服务端仅接受 jpeg/webp）。
     */
    suspend fun uploadEventPhotos(id: String, photos: List<PhotoPayload>): Result<RepairTicket> =
        withContext(Dispatchers.IO) {
            if (photos.isEmpty()) return@withContext Result.success(RepairTicket(id = id))
            val token = tokenOrNull()
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(ApiException("登录凭证缺失或已失效，请重新登录", 401))
            }
            var latest: RepairTicket? = null
            for (photo in photos) {
                try {
                    val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
                        .addFormDataPart(
                            "photos",
                            photo.fileName,
                            photo.bytes.toRequestBody(photo.contentType.toMediaType())
                        )
                    val request = Request.Builder()
                        .url(saturdayUrl("/member/events/${URLEncoder.encode(id, "UTF-8")}/photos"))
                        .addHeader("Accept", "application/json")
                        .addHeader("Authorization", "Bearer $token")
                        .post(builder.build())
                        .build()
                    http.newCall(request).execute().use { res ->
                        val text = res.body?.string().orEmpty()
                        if (!res.isSuccessful) {
                            val detail = runCatching {
                                val o = json.parseToJsonElement(text).jsonObject
                                (o["detail"] ?: o["message"] ?: o["title"])?.jsonPrimitive?.contentOrNull
                            }.getOrNull()
                            return@withContext Result.failure(
                                ApiException(
                                    "照片上传失败(${res.code})${if (detail.isNullOrBlank()) "" else ": $detail"}",
                                    res.code
                                )
                            )
                        }
                        latest = parseTicket(text) ?: latest
                    }
                } catch (e: Exception) {
                    return@withContext Result.failure(
                        ApiException("照片上传失败: ${e.message ?: "网络异常"}", null)
                    )
                }
            }
            Result.success(latest ?: RepairTicket(id = id))
        }

    suspend fun closeEvent(id: String): Result<RepairTicket> = withContext(Dispatchers.IO) {
        execute(saturdayUrl("/events/${URLEncoder.encode(id, "UTF-8")}/close"), "POST", tokenOrNull())
            .mapCatching { body -> parseTicket(body) ?: throw ApiException("结单返回数据无法解析", null) }
    }

    suspend fun rejectCommitEvent(id: String): Result<RepairTicket> = withContext(Dispatchers.IO) {
        execute(saturdayUrl("/events/${URLEncoder.encode(id, "UTF-8")}/commit"), "DELETE", tokenOrNull())
            .mapCatching { body -> parseTicket(body) ?: throw ApiException("退回工单返回数据无法解析", null) }
    }

}

/** 一张待上传的现场照片（已读入内存，避免缓存文件重名/被回收）。 */
class PhotoPayload(
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String = "image/jpeg"
)
