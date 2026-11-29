package space.nbtca.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import space.nbtca.app.core.update.ApkUpdate
import space.nbtca.app.core.update.ReleaseInfo
import space.nbtca.app.core.update.UpdateChannel
import space.nbtca.app.core.update.UpdateChecker
import java.io.File

@Composable
internal fun AppUpdateDialog(current: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var channel by rememberSaveable { mutableStateOf(UpdateChannel.STABLE) }
    var release by remember { mutableStateOf<ReleaseInfo?>(null) }
    var checked by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var downloaded by rememberSaveable { mutableStateOf<String?>(null) }

    fun install() {
        val file = downloaded?.let(::File) ?: return
        if (!file.exists()) downloaded = null
        runCatching { ApkUpdate.install(context, file) }.onFailure { error = it.message ?: "无法打开系统安装程序" }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) install()
        else error = "需要允许此应用安装更新，授权后可继续安装。"
    }

    fun requestInstall() {
        error = null
        if (context.packageManager.canRequestPackageInstalls()) install()
        else runCatching {
            permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        }.onFailure { error = "请在系统设置中允许此应用安装未知应用，再继续安装。" }
    }

    AlertDialog(onDismissRequest = onClose, title = { Text("检查更新") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("当前版本 $current")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UpdateChannel.entries.forEach { option ->
                    FilterChip(selected = channel == option, enabled = status == null, onClick = {
                        channel = option
                        release = null
                        checked = false
                        error = null
                        downloaded = null
                    }, label = { Text(if (option == UpdateChannel.STABLE) "稳定版" else "Beta") })
                }
            }
            release?.let {
                Text("发现新版本 ${it.version}", style = MaterialTheme.typography.titleMedium)
                if (it.notes.isNotBlank()) Text(it.notes.take(600), style = MaterialTheme.typography.bodySmall)
                if (it.apkUrl == null) Text("该版本暂未提供 APK，可稍后重新检查。")
            }
            when {
                status != null -> { LinearProgressIndicator(); Text(status.orEmpty()) }
                downloaded != null -> Text("安装包已就绪")
                checked && release == null -> Text("已是所选渠道的最新版本")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        val info = release
        val ready = downloaded != null
        TextButton(enabled = status == null, onClick = {
            error = null
            when {
                ready -> requestInstall()
                info?.apkUrl != null -> {
                    status = "正在下载并校验安装包…"
                    scope.launch {
                        try {
                            downloaded = ApkUpdate.download(context, info).path
                            lifecycle.withResumed { requestInstall() }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.localizedMessage ?: "下载失败，请重试"
                        } finally {
                            status = null
                        }
                    }
                }
                else -> {
                    status = "正在检查…"
                    scope.launch {
                        UpdateChecker.check(current, channel).onSuccess {
                            release = it
                            checked = true
                        }.onFailure { error = it.localizedMessage ?: "检查更新失败" }
                        status = null
                    }
                }
            }
        }) { Text(if (ready) "继续安装" else if (info?.apkUrl != null) "下载并安装" else "检查") }
    }, dismissButton = { TextButton(onClick = onClose) { Text("关闭") } })
}
