package space.nbtca.app.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.webkit.WebView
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
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import space.nbtca.app.core.auth.LogtoAuth

internal fun WebView.enableAppPasskeys() {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
        WebSettingsCompat.setWebAuthenticationSupport(
            settings,
            WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
        )
    }
}

internal fun WebView.configureLogtoPasskeys(scope: CoroutineScope): () -> Unit {
    enableAppPasskeys()
    val available = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION) &&
        WebSettingsCompat.getWebAuthenticationSupport(settings) == WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
    Log.i("LogtoPasskey", "WebView app authentication enabled: $available")
    if (!available) {
        Toast.makeText(context, "当前系统 WebView 不支持应用内通行密钥，请更新 Android System WebView。", Toast.LENGTH_LONG).show()
        return {}
    }
    val origins = setOf(LogtoAuth.ENDPOINT)
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return {}
    var cancelRequest: () -> Unit = {}
    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
        cancelRequest = installLogtoCredentialRequests(scope)
        WebViewCompat.addWebMessageListener(this, "NbtcaPasskeyStatus", origins) { _, event, _, mainFrame, _ ->
            if (!mainFrame || event.type != androidx.webkit.WebMessageCompat.TYPE_STRING) return@addWebMessageListener
            val status = event.data
            val message = when (status) {
                "started", "returned", "AbortError" -> null
                "TimeoutError" -> "系统未返回通行密钥。请点右上角登录帮助，检查保存密钥的密码管理器是否已启用。"
                "NotAllowedError" -> "未选择可用的通行密钥或已取消。"
                "SecurityError" -> "系统未允许此应用使用该网站的通行密钥。"
                "DataError" -> "密码管理器无法校验登录请求。请联系管理员检查应用签名与登录域名的关联。"
                "NotSupportedError", "failed" -> "系统无法完成通行密钥验证，可以重试或选择其他登录方式。"
                else -> return@addWebMessageListener
            }
            Log.i("LogtoPasskey", "WebView credential request: $status")
            if (message != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val script = resources.assets.open("logto-passkey.js").bufferedReader().use { it.readText() }
    WebViewCompat.addDocumentStartJavaScript(this, script, origins)
    return cancelRequest
}

@Composable
internal fun LoginHelpButton(browserSignInAvailable: Boolean = false) {
    val context = LocalContext.current
    var showHelp by remember { mutableStateOf(false) }
    IconButton(onClick = { showHelp = true }) {
        Icon(Icons.AutoMirrored.Outlined.HelpOutline, contentDescription = "登录帮助")
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("通行密钥不可用时") },
            text = {
                val providerHelp = "请在系统中启用保存这把通行密钥的密码管理器，然后返回登录页重试。"
                val otherOptions =
                    if (browserSignInAvailable) {
                        "使用 GitHub 通行密钥时，可以从右上角打开浏览器登录，再选择 GitHub。" +
                            "也可以在当前网页选择账号已绑定的其他验证方式。"
                    } else {
                        "遇到通行密钥不可用时，请在网页登录页选择账号已绑定的其他验证方式。"
                    }
                Text("$providerHelp\n\n$otherOptions")
            },
            dismissButton = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    TextButton(onClick = {
                        val intent = Intent(Settings.ACTION_CREDENTIAL_PROVIDER, Uri.fromParts("package", context.packageName, null))
                        try {
                            context.startActivity(intent)
                            showHelp = false
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "请在系统设置中搜索通行密钥。", Toast.LENGTH_LONG).show()
                        }
                    }) { Text("打开凭据服务设置") }
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("返回登录") } }
        )
    }
}
