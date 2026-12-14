package space.nbtca.app.core.academic

import android.webkit.CookieManager
import android.webkit.WebView
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Both services use the default WebView profile's cookie jar, with the server's domain and path scopes. */
internal object SchoolCookieSession {
    private val manager get() = CookieManager.getInstance()

    fun configure(view: WebView) {
        manager.setAcceptCookie(true)
        manager.setAcceptThirdPartyCookies(view, true)
    }

    fun hasAcademicCookies(): Boolean = requestCookies(AcademicWebSync.TIMETABLE_URL.toHttpUrl()) != null

    fun academicEntry(store: AcademicStore): String = when {
        hasAcademicCookies() -> AcademicWebSync.TIMETABLE_URL
        store.studentId.isNotBlank() -> AcademicWebSync.JWXT_SSO_URL
        else -> AcademicWebSync.PORTAL_URL
    }

    fun requestCookies(url: HttpUrl): String? =
        manager.getCookie(url.toString())?.takeIf { it.isNotBlank() }

    fun saveResponseCookies(url: HttpUrl, values: List<String>) {
        values.forEach { manager.setCookie(url.toString(), it) }
    }

    fun persist() = manager.flush()
}
