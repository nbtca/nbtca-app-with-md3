package space.nbtca.app.core.academic

import android.webkit.WebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.UUID

internal class DormitoryWebSession(private val view: WebView) {
    private val target = SchoolWebTarget.Dormitory

    suspend fun waitForService() = withTimeoutOrNull(15_000) {
        while (target.isServicePage(view.url)) {
            if (view.evaluateSchoolScript(
                """location.origin === "${target.origin}" &&
                    Boolean(document.querySelector("#sswsxs_grid, #grwsxs_grid")?.childElementCount)"""
            ) == "true") return@withTimeoutOrNull true
            delay(300)
        }
        false
    } == true

    suspend fun loadReports(): List<DormitoryReport> = DormitoryReports.load(::fetchPage)

    private suspend fun fetchPage(path: String, page: Int, size: Int): String {
        if (!target.isServicePage(view.url)) throw DormitorySessionExpired()
        val slot = JsonPrimitive("__nbtcaDormitory_" + UUID.randomUUID().toString())
        val origin = JsonPrimitive(target.origin)
        val start = view.evaluateSchoolScript(
            """
            (() => {
              if (location.origin !== $origin || !location.pathname.startsWith('/xsfw/sys/sswsapp/')) return false;
              const key = $slot;
              const controller = new AbortController();
              const slot = { controller, data:null };
              window[key] = slot;
              const timer = setTimeout(() => controller.abort(), 20000);
              fetch(${JsonPrimitive(path)}, {
                method:'POST', credentials:'same-origin', cache:'no-store', redirect:'manual',
                headers:{'Content-Type':'application/x-www-form-urlencoded; charset=UTF-8', 'X-Requested-With':'XMLHttpRequest'},
                body:'pageSize=$size&pageNumber=$page', signal:controller.signal
              }).then(async response => {
                const text = await response.text();
                slot.data = {status:response.status, url:response.url, text:text.length <= 4194304 ? text : null};
              }).catch(() => { slot.data = {status:-1}; }).finally(() => clearTimeout(timer));
              return true;
            })()
            """.trimIndent()
        )
        if (start != "true") throw DormitorySessionExpired()

        val result = try {
            withTimeoutOrNull(23_000) {
                var packet: String? = null
                while (packet == null) {
                    if (!target.isServicePage(view.url)) throw DormitorySessionExpired()
                    val raw = view.evaluateSchoolScript("location.origin === $origin ? JSON.stringify(window[$slot]?.data) : null")
                    packet = raw?.let { runCatching { Json.decodeFromString<String?>(it) }.getOrNull() }
                        ?.takeUnless { it == "null" }
                    if (packet == null) delay(120)
                }
                Json.parseToJsonElement(packet) as? JsonObject
            } ?: error("学工系统查询超时，请重试。")
        } finally {
            if (target.isServicePage(view.url)) {
                runCatching {
                    view.evaluateJavascript(
                        "if (location.origin === $origin) { window[$slot]?.controller.abort(); delete window[$slot]; }",
                        null
                    )
                }
            }
        }

        val status = result.value("status")?.toIntOrNull()
        if (status in listOf(0, 401, 403)) throw DormitorySessionExpired()
        check(status != null && status in 200..299) { "学工系统暂时无法完成查询，请重试。" }
        check(target.isServicePage(result.value("url"))) { "学工系统返回了未识别的地址。" }
        return result.value("text") ?: error("学工系统返回的检查记录过大。")
    }

    private fun JsonObject.value(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

}
