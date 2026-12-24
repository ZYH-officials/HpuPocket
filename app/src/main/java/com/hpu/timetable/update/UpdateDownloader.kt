package com.hpu.timetable.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.hpu.timetable.AppLog
import com.hpu.timetable.data.HttpClients
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.catching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 内置更新下载：先按顺序试镜像（内置 ghproxy 等 + 用户自定义），全部失败再回退 GitHub 官方地址。
 * 下载到 cacheDir/updates，校验是 APK（PK 头）后才算成功。
 */
object UpdateDownloader {
    val builtInMirrors = listOf(
        "https://ghproxy.net/",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
    )

    fun isApkUrl(url: String): Boolean =
        url.contains("/releases/download/") && url.endsWith(".apk", ignoreCase = true)

    fun applyMirror(mirror: String, url: String): String {
        val m = mirror.trim()
        if (m.contains("{url}")) return m.replace("{url}", url)
        return if (m.endsWith("/")) m + url else "$m/$url"
    }

    fun candidateUrls(ctx: Context, url: String): List<String> {
        if (!url.contains("github.com")) return listOf(url)
        val mirrors = builtInMirrors + Settings.updateMirrors(ctx)
        val out = LinkedHashSet<String>()
        mirrors.forEach { m ->
            if (m.isNotBlank()) out += applyMirror(m, url)
        }
        out += url
        return out.toList()
    }

    private fun httpClient(): OkHttpClient = HttpClients.base.newBuilder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    /**
     * 下载 APK。onProgress 在主线程回调（已下载字节, 总字节；总字节未知时为 0）。
     * 返回落盘的 apk 文件；全部候选源失败时返回失败。
     */
    suspend fun download(
        ctx: Context,
        url: String,
        fileName: String,
        onProgress: (Long, Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        catching {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val safeName = fileName.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "update.apk" }
            val target = File(dir, safeName)
            val candidates = candidateUrls(ctx, url)
            var lastError: Exception? = null
            for ((index, candidate) in candidates.withIndex()) {
                val host = runCatching { Uri.parse(candidate).host }.getOrNull().orEmpty()
                val client = httpClient()
                val call = client.newCall(
                    Request.Builder()
                        .url(candidate)
                        .header("User-Agent", "HpuPocket/" + UpdateChecker.currentVersion())
                        .build()
                )
                val handle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                    if (cause != null) call.cancel()
                }
                val part = File(dir, safeName + ".part")
                try {
                    part.delete()
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) error("HTTP " + resp.code)
                        val body = resp.body ?: error("响应为空")
                        val total = body.contentLength().coerceAtLeast(0L)
                        body.byteStream().use { input ->
                            part.outputStream().use { out ->
                                val buf = ByteArray(16 * 1024)
                                var done = 0L
                                var lastReport = 0L
                                while (true) {
                                    val read = input.read(buf)
                                    if (read == -1) break
                                    out.write(buf, 0, read)
                                    done += read
                                    val now = System.currentTimeMillis()
                                    if (now - lastReport >= 150 || (total > 0 && done >= total)) {
                                        lastReport = now
                                        withContext(Dispatchers.Main) { onProgress(done, total) }
                                    }
                                }
                                withContext(Dispatchers.Main) { onProgress(done, total) }
                            }
                        }
                        if (total > 0 && part.length() != total) {
                            error("下载不完整（" + part.length() + "/" + total + "）")
                        }
                        if (!looksLikeApk(part)) error("返回的不是 APK")
                        if (target.exists()) target.delete()
                        if (!part.renameTo(target)) {
                            part.copyTo(target, overwrite = true)
                            part.delete()
                        }
                    }
                    AppLog.event("update", "download ok source=" + index + " host=" + host)
                    return@catching target
                } catch (cancelled: CancellationException) {
                    part.delete()
                    throw cancelled
                } catch (e: Exception) {
                    part.delete()
                    lastError = e
                    AppLog.event(
                        "update",
                        "download fail source=" + index + " host=" + host + " err=" + (e.message ?: e.javaClass.simpleName).take(80),
                    )
                } finally {
                    handle.dispose()
                }
            }
            // 所有源都失败：保留最后一个错误
            throw lastError ?: error("所有下载源均失败")
        }
    }

    private fun looksLikeApk(file: File): Boolean {
        if (!file.exists() || file.length() < 100_000L) return false
        return runCatching {
            file.inputStream().use { input ->
                val a = input.read()
                val b = input.read()
                a == 'P'.code && b == 'K'.code
            }
        }.getOrDefault(false)
    }
}

/** 调用系统安装器安装已下载的 APK；没有未知来源权限时跳到授权页并返回 false */
object ApkInstaller {
    fun canInstall(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun openPermissionSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(
                    AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + ctx.packageName),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(ctx: Context, file: File): Boolean {
        if (!canInstall(ctx)) {
            openPermissionSettings(ctx)
            return false
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
            true
        }.getOrElse { false }
    }
}
