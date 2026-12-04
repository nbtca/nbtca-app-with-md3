package space.nbtca.app.core.card

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

open class CardAuthorizationException(message: String) : Exception(message)
class CardLoginRequired : CardAuthorizationException("Card 登录会话已失效，请重新授权")
internal class CardMembershipRequired : CardAuthorizationException(
    "Card 未在这次登录中识别到社员角色。已有权限时，请重新授权以更新会话。"
)
private class CardAccessDenied(message: String) : CardAuthorizationException(message)

internal data class CardCacheSession(val key: String, val legacyKey: String = key) {
    companion object {
        fun fromCookies(cookies: String): CardCacheSession? {
            val entries = cookies.split(';').map(String::trim).sorted()
            val authorization = entries.singleOrNull { it.startsWith("CF_Authorization=") }
                ?.takeIf { it.substringAfter('=').isNotBlank() } ?: return null
            return CardCacheSession(hash(authorization), hash(entries.joinToString(";")))
        }

        private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
}

object CardClient {
    const val ORIGIN = "https://card.nbtca.space"
    private val eventPath = Regex("/e/[A-Za-z0-9_-]+")
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS).build()

    internal suspend fun cacheSession(): CardCacheSession? = withContext(Dispatchers.Main) {
        CookieManager.getInstance().getCookie(ORIGIN)?.let(CardCacheSession::fromCookies)
    }

    suspend fun page(path: String, fields: Map<String, String>? = null): Document {
        require(path == "/me" || path == "/members" || path == "/e" || memberDetailPath.matches(path) || eventPath.matches(path))
        return withContext(Dispatchers.IO) {
            var url = ORIGIN + path
            var body = fields?.let { values -> FormBody.Builder().apply { values.forEach { (k,v) -> add(k,v) } }.build() }
            repeat(6) {
                val cookie = withContext(Dispatchers.Main) { CookieManager.getInstance().getCookie(url).orEmpty() }
                val request = Request.Builder().url(url).header("Cookie", cookie).header("Accept", "text/html")
                    .header("Cache-Control", "no-cache")
                body?.let { request.header("Origin", ORIGIN).header("Referer", url).post(it) }
                http.newCall(request.build()).execute().use { response ->
                    val setCookies = response.headers.values("Set-Cookie")
                    if (setCookies.isNotEmpty()) withContext(Dispatchers.Main) {
                        setCookies.forEach { CookieManager.getInstance().setCookie(url,it) }
                        CookieManager.getInstance().flush()
                    }
                    if (response.code in listOf(301,302,303,307,308)) {
                        val next = response.header("Location")?.let { response.request.url.resolve(it) }
                            ?: error("Card 返回了无效跳转")
                        if (next.scheme != "https" || next.host != "card.nbtca.space" || next.port != 443 || next.encodedPath.startsWith("/cdn-cgi/") || next.encodedPath == "/login") throw CardLoginRequired()
                        if (next.encodedPath == "/forbidden") throw CardMembershipRequired()
                        url = next.toString()
                        if (response.code in listOf(301,302,303)) body = null
                    } else {
                        if (response.code == 401) throw CardLoginRequired()
                        if (response.code == 403) throw CardAccessDenied("当前 Card 账号没有访问权限，或登录需要重新验证")
                        if (response.code in 500..599) throw IOException("Card 请求失败（${response.code}）")
                        check(response.isSuccessful) { "Card 请求失败（${response.code}）" }
                        val doc = Jsoup.parse(response.body?.string().orEmpty(), url)
                        if (doc.selectFirst("nav .brand") == null) throw CardLoginRequired()
                        return@withContext doc
                    }
                }
            }
            error("Card 跳转次数过多，请重新登录")
        }
    }
}
