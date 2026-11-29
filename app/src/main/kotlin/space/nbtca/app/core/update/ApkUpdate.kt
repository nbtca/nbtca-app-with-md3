package space.nbtca.app.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.DigestOutputStream
import java.security.MessageDigest

internal object ApkUpdate {
    private val http = OkHttpClient.Builder().followSslRedirects(false).build()

    @Suppress("DEPRECATION")
    suspend fun download(context: Context, release: ReleaseInfo): File = withContext(Dispatchers.IO) {
        val url = requireNotNull(release.apkUrl)
        require(url.startsWith("https://github.com/nbtca/nbtca-app-with-md3/releases/download/")) { "安装包地址无效" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val temp = File.createTempFile("download-", ".apk", dir)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                check(response.isSuccessful) { "下载安装包失败（HTTP ${response.code}）" }
                val body = checkNotNull(response.body) { "安装包为空" }
                DigestOutputStream(temp.outputStream(), hash).use { out ->
                    val input = body.byteStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                    }
                }
            }
            val digest = hash.digest().joinToString("") { "%02x".format(it) }
            check(release.digest == null || release.digest.equals("sha256:$digest", true)) { "下载校验失败，请重试" }
            val pm = context.packageManager
            val apk = checkNotNull(pm.getPackageArchiveInfo(temp.path, PackageManager.GET_SIGNATURES)) { "安装包无法读取" }
            val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            check(apk.packageName == installed.packageName && apk.versionName == release.version &&
                PackageInfoCompat.getLongVersionCode(apk) > PackageInfoCompat.getLongVersionCode(installed)) {
                "安装包与当前应用或更新版本不匹配"
            }
            val signers = apk.signatures.orEmpty().toSet()
            check(signers.isNotEmpty() && signers == installed.signatures.orEmpty().toSet()) {
                "安装包签名与当前应用不一致"
            }
            val file = File(dir, "$digest.apk")
            check(temp.renameTo(file)) { "保存安装包失败" }
            dir.listFiles()?.filter { it != file && it.extension == "apk" && !it.name.startsWith("download-") }
                ?.forEach { it.delete() }
            file
        } finally {
            temp.delete()
        }
    }

    fun install(context: Context, file: File) {
        check(file.isFile) { "安装包已清理，请重新下载" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        context.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
