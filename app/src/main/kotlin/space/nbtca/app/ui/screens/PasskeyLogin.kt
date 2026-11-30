package space.nbtca.app.ui.screens

import android.webkit.WebView
import android.util.Log
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import space.nbtca.app.core.auth.LogtoAuth

internal fun WebView.enableAppPasskeys() {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
        WebSettingsCompat.setWebAuthenticationSupport(
            settings,
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
        )
    }
}

internal fun WebView.configureLogtoPasskeys() {
    enableAppPasskeys()
    val available = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION) &&
        WebSettingsCompat.getWebAuthenticationSupport(settings) == WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
    Log.i("LogtoPasskey", "WebView app authentication enabled: $available")
    if (!available) {
        Toast.makeText(context, "当前系统 WebView 不支持应用内通行密钥，请更新 Android System WebView。", Toast.LENGTH_LONG).show()
        return
    }
    val origins = setOf(LogtoAuth.ENDPOINT)
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        WebViewCompat.addWebMessageListener(this, "NbtcaPasskeyStatus", origins) { _, event, _, mainFrame, _ ->
            if (!mainFrame || event.type != androidx.webkit.WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val status = event.data
            val message = when (status) {
                "started", "returned", "AbortError" -> null
                "TimeoutError" -> "系统未在规定时间内返回通行密钥，可以在此页重试。"
                "NotAllowedError" -> "未选择可用的通行密钥或已取消。"
                "SecurityError" -> "系统未允许此应用使用该网站的通行密钥。"
                "NotSupportedError", "failed" -> "系统无法完成通行密钥验证，可以重试或选择其他登录方式。"
                else -> return@addWebMessageListener
            }
            Log.i("LogtoPasskey", "WebView credential request: $status")
            if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val script = resources.assets.open("logto-passkey.js").bufferedReader().use { it.readText() }
    WebViewCompat.addDocumentStartJavaScript(this, script, origins)
}

@Composable
internal fun LoginHelpButton(browserSignInAvailable: Boolean = false) {
    var showHelp by remember { mutableStateOf(false) }
    IconButton(onClick = { showHelp = true }) {
        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = "登录帮助")
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("通行密钥不可用时") },
            text = {
                Text(
                    if (browserSignInAvailable) {
                        "使用 GitHub 通行密钥时，可以从右上角打开浏览器登录，再选择 GitHub。" +
                            "也可以在当前网页选择账号已绑定的其他验证方式。"
                    } else {
                        "遇到通行密钥不可用时，请在网页登录页选择账号已绑定的其他验证方式。"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("返回登录") } }
        )
    }
}
