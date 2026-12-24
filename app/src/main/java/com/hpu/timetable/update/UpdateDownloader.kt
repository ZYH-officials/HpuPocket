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
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 内置更新下载：按顺序试镜像（自定义优先 → 内置 → GitHub 官方），支持断点续传。
 *
 * 参考 AutoJs6 download-kit / Novi 的做法：
 * - 校验过（大小 + SHA-256）的缓存包直接复用，复用前重新算哈希；
 * - 下载中的 `.part` 在取消或网络中断时保留，下次带 `Range` 续传；
 * - 换镜像时 `.part` 继续用（最终以 SHA-256 兜底）；206 响应必须从已有字节处开始；
 * - 续传得到的包若大小/哈希不符，删掉 `.part` 并从当前源整包重下一次；
 * - 镜像返回 HTML、206 起点不对等异常不污染已有的 `.part`。
 */
object UpdateDownloader {
    val builtInMirrors = listOf(
        "https://ghproxy.net/",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
    )

    fun isApkUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#')
        return (path.startsWith("https://") || path.startsWith("http://")) &&
            path.contains("/releases/download/") &&
            path.endsWith(".apk", ignoreCase = true)
    }

    fun applyMirror(mirror: String, url: String): String {
        val m = mirror.trim()
        if (m.contains("{url}")) return m.replace("{url}", url)
        return if (m.endsWith("/")) m + url else "$m/$url"
    }

    /** 用户显式配置的镜像优先，其次内置镜像，最后 GitHub 官方地址 */
    internal fun candidateUrlsFor(url: String, customMirrors: List<String>): List<String> {
        if (!url.contains("github.com")) return listOf(url)
        val out = LinkedHashSet<String>()
        (customMirrors + builtInMirrors).forEach { m ->
            if (m.isNotBlank()) out += applyMirror(m, url)
        }
        out += url
        return out.toList()
    }

    fun candidateUrls(ctx: Context, url: String): List<String> =
        candidateUrlsFor(url, Settings.updateMirrors(ctx))

    private val client: OkHttpClient by lazy {
        HttpClients.base.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            // 单个源最多给 10 分钟，防止坏镜像用极慢的速度无限拖住
            .callTimeout(10, TimeUnit.MINUTES)
            .build()
    }

    /** 同一时间只允许一个下载任务碰 updates 目录（取消后立刻重下时避免两个协程抢同一个 .part） */
    private val mutex = Mutex()

    /** `.part` 的内容或长度已经确定不可用，必须丢弃（区别于可续传的网络中断/源返回异常） */
    private class PartInvalid(message: String) : IOException(message)

    /** 源本身的 HTTP/响应格式错误（重试同一个源通常没用，直接换下一个） */
    private class SourceError(message: String) : IOException(message)

    private suspend fun reportProgress(onProgress: (Long, Long) -> Unit, done: Long, total: Long) {
        withContext(Dispatchers.Main) { onProgress(done, total) }
    }

    /**
     * 下载 APK。onProgress 在主线程回调（已下载字节, 总字节；总字节未知时为 0）。
     * 返回落盘的 apk 文件；全部候选源失败时返回失败。
     */
    suspend fun download(
        ctx: Context,
        url: String,
        fileName: String,
        onProgress: (Long, Long) -> Unit,
        expectedSha256: String? = null,
        expectedSize: Long = 0L,
    ): Result<File> = withContext(Dispatchers.IO) {
        mutex.withLock {
            catching {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                val safeName = fileName.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "update.apk" }
                val target = File(dir, safeName)
                val part = File(dir, safeName + ".part")
                val wantSha = expectedSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                if (wantSha != null && !isSha256Hex(wantSha)) error("校验摘要格式不正确")
                val wantSize = expectedSize.coerceAtLeast(0L)

                // 上一次已完整下载并通过校验的包直接复用（旧缓存每次重算哈希）
                if (target.isFile) {
                    if (isUsableApk(target, wantSize, wantSha)) {
                        reportProgress(onProgress, target.length(), wantSize)
                        cleanup(dir, target)
                        return@catching target
                    }
                    target.delete()
                }

                // `.part` 恰好已经下满：先验一遍，通过就直接完成；不通过就丢掉
                if (part.isFile) {
                    val len = part.length()
                    when {
                        len < 100_000L -> part.delete()
                        wantSize > 0L && len > wantSize -> part.delete()
                        wantSize > 0L && len == wantSize -> {
                            if (isUsableApk(part, wantSize, wantSha)) {
                                finish(part, target)
                                reportProgress(onProgress, target.length(), wantSize)
                                cleanup(dir, target)
                                return@catching target
                            }
                            part.delete()
                        }
                        // 没有大小信息但摘要可用：整包提前收尾，否则交给 Range 请求
                        wantSize == 0L && wantSha != null && isUsableApk(part, 0L, wantSha) -> {
                            finish(part, target)
                            reportProgress(onProgress, target.length(), 0L)
                            cleanup(dir, target)
                            return@catching target
                        }
                    }
                }

                val candidates = candidateUrls(ctx, url)
                var lastError: Exception? = null
                var index = 0
                var freshRetryLeft = 1
                var sameSourceRetryLeft = 1
                while (index < candidates.size) {
                    val candidate = candidates[index]
                    val host = runCatching { Uri.parse(candidate).host }.getOrNull().orEmpty()
                    val existing = if (part.isFile) part.length() else 0L
                    val resumed = existing > 0L
                    val call = client.newCall(
                        Request.Builder()
                            .url(candidate)
                            .header("User-Agent", "HpuPocket/" + UpdateChecker.currentVersion())
                            // 明确不要压缩：Range 偏移量和长度都按原始字节算
                            .header("Accept-Encoding", "identity")
                            .apply { if (resumed) header("Range", "bytes=" + existing + "-") }
                            .build()
                    )
                    val handle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                        if (cause != null) call.cancel()
                    }
                    var done = false
                    try {
                        call.execute().use { resp ->
                            val code = resp.code
                            if (code == 416) throw PartInvalid("断点续传范围无效（HTTP 416）")
                            if (!resp.isSuccessful) throw SourceError("HTTP " + code)
                            val body = resp.body ?: throw SourceError("响应为空")
                            val contentType = body.contentType()?.toString()?.lowercase().orEmpty()
                            if (contentType.contains("text/html") || contentType.contains("application/xhtml")) {
                                throw SourceError("下载源返回了网页")
                            }
                            // GitHub 资产忽略 If-Range 也会回 206，所以自己逐项核对 Content-Range
                            val contentRange = if (code == 206) parseContentRange(resp.header("Content-Range")) else null
                            if (code == 206) {
                                if (contentRange == null) throw SourceError("断点响应缺少 Content-Range")
                                if (contentRange.first != existing) {
                                    throw SourceError("断点响应起点不对（" + contentRange.first + "，应为 " + existing + "）")
                                }
                                if (wantSize > 0L && contentRange.second != null && contentRange.second != wantSize) {
                                    throw SourceError("断点响应总大小不符")
                                }
                            }
                            // 200：服务器不支持 Range 或首次下载，从头覆盖写。
                            // 只有确认响应正常后才打开 FileOutputStream，避免伪 200 把已有进度截掉。
                            val append = code == 206 && existing > 0L
                            val startAt = if (append) existing else 0L
                            val total = when {
                                wantSize > 0L -> wantSize
                                contentRange?.second != null -> contentRange.second!!
                                body.contentLength() >= 0L -> startAt + body.contentLength()
                                else -> 0L
                            }
                            try {
                                var written = startAt
                                body.byteStream().use { input ->
                                    FileOutputStream(part, append).use { out ->
                                        val buf = ByteArray(16 * 1024)
                                        var lastReport = 0L
                                        while (true) {
                                            val read = input.read(buf)
                                            if (read == -1) break
                                            out.write(buf, 0, read)
                                            written += read
                                            if (wantSize > 0L && written > wantSize) {
                                                throw PartInvalid("安装包大小超出预期")
                                            }
                                            val now = System.currentTimeMillis()
                                            if (now - lastReport >= 150 || (wantSize > 0L && written >= wantSize)) {
                                                lastReport = now
                                                reportProgress(onProgress, written, total)
                                            }
                                        }
                                        out.flush()
                                        reportProgress(onProgress, written, total)
                                    }
                                }
                            } catch (e: PartInvalid) {
                                throw e
                            } catch (e: IOException) {
                                // 读取中断：已经写进 .part 的字节留着，下次从断点继续
                                throw e
                            }
                            if (wantSize > 0L && part.length() != wantSize) {
                                throw PartInvalid("安装包大小不符（" + part.length() + "/" + wantSize + "）")
                            }
                            if (wantSha != null && !ApkVerifier.sha256Hex(part).equals(wantSha, ignoreCase = true)) {
                                throw PartInvalid("SHA-256 校验失败")
                            }
                            if (!looksLikeApk(part)) throw PartInvalid("返回的不是 APK")
                            finish(part, target)
                            AppLog.event(
                                "update",
                                "download ok source=" + index + " host=" + host +
                                    " resumed=" + resumed + " sha=" + (if (wantSha != null) "match" else "none"),
                            )
                            done = true
                        }
                    } catch (cancelled: CancellationException) {
                        // 取消时保留 .part，下次可以续传
                        throw cancelled
                    } catch (e: Exception) {
                        // 任务已被取消时，底层网络异常只是取消的副作用，不能当成“该源失败”继续试下一个
                        currentCoroutineContext().ensureActive()
                        val invalid = e is PartInvalid
                        if (invalid) {
                            // 已验证到手的字节坏了：删掉；只有开头是续传来的才在同一源整包重下一次
                            try {
                                part.delete()
                            } catch (_: Exception) {
                            }
                        }
                        lastError = e
                        AppLog.event(
                            "update",
                            "download fail source=" + index + " host=" + host + " resumed=" + resumed +
                                " err=" + (e.message ?: e.javaClass.simpleName).take(80),
                        )
                        if (invalid && resumed && freshRetryLeft > 0) {
                            freshRetryLeft--
                            continue
                        }
                        // 同一源传输中途断了但已经写下新字节：隔一会儿带 Range 续传重试一次，
                        // 不因为一次断流就换源重来（对齐 AutoJs6 download-kit 的断流续传场景）
                        val wroteNewBytes = part.isFile && part.length() > existing
                        if (!invalid && e !is SourceError && wroteNewBytes && sameSourceRetryLeft > 0) {
                            sameSourceRetryLeft--
                            delay(800)
                            continue
                        }
                    } finally {
                        handle.dispose()
                    }
                    if (done) {
                        cleanup(dir, target)
                        return@catching target
                    }
                    index++
                    sameSourceRetryLeft = 1
                }
                throw lastError ?: error("所有下载源均失败")
            }
        }
    }

    /** 复用缓存或 `.part` 恰好下满时的完整性检查（不校验签名，签名在安装前统一校验） */
    private fun isUsableApk(file: File, wantSize: Long, wantSha: String?): Boolean {
        if (!file.isFile || file.length() < 100_000L) return false
        if (wantSize > 0L && file.length() != wantSize) return false
        if (wantSha != null && !ApkVerifier.sha256Hex(file).equals(wantSha, ignoreCase = true)) return false
        return looksLikeApk(file)
    }

    private fun finish(part: File, target: File) {
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    /** 只保留刚下好的那一个安装包，清掉旧版本 APK 和残留 .part */
    private fun cleanup(dir: File, keep: File) {
        dir.listFiles()?.forEach { f ->
            if (f != keep && (f.name.endsWith(".part", ignoreCase = true) ||
                    f.name.endsWith(".apk", ignoreCase = true))
            ) {
                try {
                    f.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** 解析 "bytes start-end/total"；total 为 "*" 时第二项为 null */
    internal fun parseContentRange(value: String?): Pair<Long, Long?>? {
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").matchEntire(value?.trim().orEmpty()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        val total = m.groupValues[3].toLongOrNull()
        return start to total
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

internal fun isSha256Hex(value: String): Boolean =
    value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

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
