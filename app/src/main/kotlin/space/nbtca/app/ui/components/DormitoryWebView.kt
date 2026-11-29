package space.nbtca.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import space.nbtca.app.core.academic.AcademicWebSync
import space.nbtca.app.core.academic.SchoolCookieSession
import space.nbtca.app.core.academic.SchoolWebTarget
import space.nbtca.app.core.academic.evaluateSchoolScript

internal sealed interface DormitoryPage {
    data object Connecting : DormitoryPage
    data object AcademicLoginRequired : DormitoryPage
    class Service(val view: WebView) : DormitoryPage
    data class Failure(val message: String) : DormitoryPage
}

/** Navigate to Student Affairs using the existing Academic Affairs browser session. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
internal fun DormitoryWebView(
    visible: Boolean,
    modifier: Modifier = Modifier,
    onPage: (DormitoryPage) -> Unit
) {
    val callback = rememberUpdatedState(onPage)
    val scope = rememberCoroutineScope()
    val target = SchoolWebTarget.Dormitory
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                SchoolCookieSession.configure(this)
                webViewClient = object : WebViewClient() {
                    private var navigation: Job? = null
                    private var failed = false
                    private var triedPortal = false
                    private var resumedService = false

                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame || target.allowedUrl(request.url.toString()) != null) return false
                        fail("学校服务跳转到了未识别的地址。")
                        return true
                    }

                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                        navigation?.cancel()
                        failed = false
                        if (target.allowedUrl(url) == null) {
                            view.stopLoading()
                            fail("学校服务跳转到了未识别的地址。")
                            return
                        }
                        callback.value(DormitoryPage.Connecting)
                        navigation = scope.launch {
                            delay(35_000)
                            fail("连接学校服务超时，请重试。")
                        }
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        if (failed || view.url?.substringBefore('#') != url.substringBefore('#')) return
                        val page = target.allowedUrl(url) ?: return
                        navigation?.cancel()
                        when {
                            target.isServicePage(url) -> callback.value(DormitoryPage.Service(view))
                            SchoolWebTarget.isCasHost(page.host) -> {
                                // Let an existing CAS session finish its redirects before asking the user to sign in.
                                navigation = scope.launch {
                                    delay(1200)
                                    if (view.url?.substringBefore('#') == url.substringBefore('#')) {
                                        callback.value(DormitoryPage.AcademicLoginRequired)
                                    }
                                }
                            }
                            page.host == SchoolWebTarget.Portal.host -> {
                                navigation = scope.launch {
                                    delay(1500)
                                    repeat(8) {
                                        if (view.url?.substringBefore('#') != url.substringBefore('#')) return@launch
                                        if (view.evaluateSchoolScript(AcademicWebSync.PORTAL_READY_SCRIPT) == "true") {
                                            if (resumedService) {
                                                fail("WebVPN 已连通，暂时无法进入学工系统。")
                                            } else {
                                                resumedService = true
                                                view.loadUrl(target.entry)
                                            }
                                            return@launch
                                        }
                                        delay(500)
                                    }
                                    when {
                                        !triedPortal && page.encodedPath != "/" -> {
                                            triedPortal = true
                                            view.loadUrl(SchoolWebTarget.Portal.entry)
                                        }
                                        page.encodedPath in listOf("/users/sign_in", "/login") ->
                                            callback.value(DormitoryPage.AcademicLoginRequired)
                                        else -> fail("WebVPN 未能恢复学校会话，请重试。")
                                    }
                                }
                            }
                            else -> fail("学工系统返回了未识别的页面。")
                        }
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) fail("无法连接学校服务，请检查网络后重试。")
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                        if (!request.isForMainFrame) return
                        if (error.statusCode in listOf(401, 403) && target.isServicePage(request.url.toString())) {
                            navigation?.cancel()
                            failed = true
                            callback.value(DormitoryPage.AcademicLoginRequired)
                        } else fail("学校服务暂时不可用，请稍后重试。")
                    }

                    private fun fail(message: String) {
                        navigation?.cancel()
                        failed = true
                        callback.value(DormitoryPage.Failure(message))
                    }
                }
                loadUrl(target.entry)
            }
        },
        update = { view ->
            view.alpha = if (visible) 1f else 0f
            view.importantForAccessibility =
                if (visible) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            view.setOnTouchListener { _, _ -> !visible }
        },
        onRelease = { view ->
            view.stopLoading()
            view.destroy()
        }
    )
}
