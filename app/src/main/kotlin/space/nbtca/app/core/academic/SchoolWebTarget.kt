package space.nbtca.app.core.academic

import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.coroutines.resume

internal enum class SchoolWebTarget(val host: String, path: String) {
    Portal("webvpn.nbt.edu.cn", "/"),
    Academic("jwxt-443.webvpn.nbt.edu.cn", "/sso/jziotlogin"),
    Dormitory("xsgl-443.webvpn.nbt.edu.cn", "/xsfw/sys/sswsapp/*default/index.do?THEME=indigo#/dorm_health_student");

    val origin = "https://$host"
    val entry = origin + path

    fun allowedUrl(value: String?): HttpUrl? = value?.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
            (it.host == host || it.host == Portal.host || isCasHost(it.host))
    }

    fun isLoginPage(value: String?): Boolean = allowedUrl(value)?.let {
        isCasHost(it.host) && it.encodedPath.trimEnd('/') == "/authserver/login"
    } == true

    fun isServicePage(value: String?): Boolean = allowedUrl(value)?.let {
        it.host == host && when (this) {
            Portal -> false
            Academic -> !it.encodedPath.endsWith("/login_slogin.html")
            Dormitory -> it.encodedPath.startsWith("/xsfw/sys/sswsapp/")
        }
    } == true

    companion object {
        const val CAS_HOST = "authserver-443.webvpn.nbt.edu.cn"
        fun isCasHost(host: String) = host == CAS_HOST || host == "authserver.nbt.edu.cn"
    }
}

internal suspend fun WebView.evaluateSchoolScript(script: String): String? =
    suspendCancellableCoroutine { continuation ->
        try {
            evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        } catch (_: RuntimeException) {
            if (continuation.isActive) continuation.resume(null)
        }
    }
