package com.goodybox.mobile.data.remote

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.goodybox.mobile.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 自托管 APK 热更新下载器：复用钉扎自建 CA 与 Bearer 令牌，
 * 下载完成后做 SHA-256 完整性校验再经 FileProvider 唤起系统安装器。
 */
object AppUpdater {

    suspend fun downloadAndInstall(context: Context, manifest: UpdateManifest): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = Graph.prefs.serverUrl().trim().trimEnd('/')
                val url = if (manifest.downloadPath.startsWith("http")) {
                    manifest.downloadPath
                } else {
                    "$base${manifest.downloadPath}"
                }
                val client = Network.createHttpClient(Graph.prefs) {
                    kotlinx.coroutines.runBlocking { Graph.prefs.token() }
                } ?: error("无法初始化 HTTPS 客户端，请检查 CA 证书配置")

                val req = Request.Builder().url(url).get().build()
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val target = File(dir, "GoodyBox-update.apk")

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("下载失败（HTTP ${resp.code}）")
                    val body = resp.body ?: error("响应体为空")
                    val digest = MessageDigest.getInstance("SHA-256")
                    body.byteStream().use { input ->
                        FileOutputStream(target).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                digest.update(buf, 0, n)
                            }
                        }
                    }
                    val expected = manifest.sha256.trim().lowercase()
                    if (expected.isNotEmpty()) {
                        val actual = digest.digest().joinToString("") { "%02x".format(it) }
                        if (actual != expected) {
                            target.delete()
                            error("安装包 SHA-256 校验失败，已拒绝安装")
                        }
                    }
                }

                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    target,
                )
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }
}
