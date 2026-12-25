package com.hpu.timetable.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.hpu.timetable.AppLog
import com.hpu.timetable.data.HttpClients
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.catching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 应用内更新下载。
 *
 * 网络加速参考 MobileGH 的做法（v0.43.0 的 MirrorCatalog / Net / SegmentedTransfer）：
 * - 内置镜像来自 MobileGH 维护的节点清单，只取能转发 Release 资产的 Prefix 节点；
 * - 下载前并发探测所有候选（自定义优先，内置 14 个 + GitHub 直连），按实测耗时挑最快的，直连与最快
 *   代理差距小于 80ms 时优先直连；
 * - 大文件用 HTTP/1.1 + 8 个连接分段并行 Range 下载（HTTP/2 会把 Range 复用在同一 TCP 连接，
 *   镜像按单连接限速时没有加速效果）；快的连接从共享队列多领分块；
 * - 有下一个候选时，6 秒无进展或 12 秒平均速度低于 64 KB/s 就换下一个源；失败过的节点排最后；
 * - 分段计划、取消保留、整包哈希校验、签名校验等安全约束保持之前实现不变。
 */
object UpdateDownloader {
    data class MirrorNode(val id: String, val name: String, val base: String)

    /**
     * 取自 MobileGH `Mirror/nodes.txt`（2026-12-21，v0.43.0）里的 Prefix 转发节点。
     * 旧的内置 ghproxy.net 已从该清单移除（实测国内经常很慢/不可用）。
     */
    private val builtInNodes = listOf(
        MirrorNode("gh-proxy", "gh-proxy.com", "https://gh-proxy.com/"),
        MirrorNode("ghgo", "ghgo.de5.net", "https://ghgo.de5.net/"),
        MirrorNode("acmsz", "gh.acmsz.top", "https://gh.acmsz.top/"),
        MirrorNode("gitproxy-dev", "api.gitproxy.dev", "https://api.gitproxy.dev/"),
        MirrorNode("ghfast", "ghfast.top", "https://ghfast.top/"),
        MirrorNode("gh-proxy-cdn", "cdn.gh-proxy.org", "https://cdn.gh-proxy.org/"),
        MirrorNode("gh-proxy-edge", "edgeone.gh-proxy.org", "https://edgeone.gh-proxy.org/"),
        MirrorNode("gh-proxy-org", "gh-proxy.org", "https://gh-proxy.org/"),
        MirrorNode("monlor", "gh.monlor.com", "https://gh.monlor.com/"),
        MirrorNode("sixyin", "gh.sixyin.com", "https://gh.sixyin.com/"),
        MirrorNode("dpik", "gh.dpik.top", "https://gh.dpik.top/"),
        MirrorNode("noki", "gh.noki.icu", "https://gh.noki.icu/"),
        MirrorNode("gh-proxy-hk", "hk.gh-proxy.org", "https://hk.gh-proxy.org/"),
        MirrorNode("ghm", "ghm.078465.xyz", "https://ghm.078465.xyz/"),
    )
    val builtInMirrors: List<String> get() = builtInNodes.map { it.base }
    private val DIRECT = MirrorNode("direct", "直连 GitHub", "")

    private const val PROBE_BYTES = 128L * 1024
    private const val PROBE_TIMEOUT_MS = 4500L

    /** 同一时间只允许一个下载任务碰 updates 目录（取消后立刻重下时避免两个协程抢同一份临时文件） */
    private val mutex = Mutex()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * 专用传输客户端：
     * - 只用 HTTP/1.1，多个 Range 请求才会上多条 TCP 连接（HTTP/2 复用单连接，限速镜像不会变快）；
     * - 放开 OkHttp 默认的每主机 5 个请求，8 个分块才能真正并行。
     */
    private val transferClient: OkHttpClient by lazy {
        HttpClients.base.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .dispatcher(Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 32
            })
            .connectionPool(ConnectionPool(32, 5, TimeUnit.MINUTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.MINUTES)
            .build()
    }

    /** `.part`/分段计划的内容或长度已确定不可用，必须丢弃 */
    private class PartInvalid(message: String) : IOException(message)

    /** 单个源本身的 HTTP/响应格式错误（重试同一个源通常没用，直接换下一个） */
    private class SourceError(message: String) : IOException(message)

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

    private fun nodeUrl(node: MirrorNode, url: String): String =
        if (node.base.isEmpty()) url else applyMirror(node.base, url)

    internal fun candidateNodesFor(url: String, customMirrors: List<String>): List<MirrorNode> {
        if (!url.contains("github.com")) return listOf(DIRECT)
        val out = LinkedHashMap<String, MirrorNode>()
        val seen = HashSet<String>()
        fun add(node: MirrorNode) {
            val key = node.base.trim().trimEnd('/').ifEmpty { "direct" }
            if (seen.add(key)) out[node.id] = node
        }
        customMirrors.forEachIndexed { index, raw ->
            val value = raw.trim()
            if (value.isNotEmpty()) {
                val name = value.removePrefix("https://").removePrefix("http://").trimEnd('/').take(40)
                add(MirrorNode("custom-" + (index + 1), name.ifBlank { "自定义镜像" }, value))
            }
        }
        builtInNodes.forEach { add(it) }
        add(DIRECT)
        return out.values.toList()
    }

    /** 未测速时的候选顺序：自定义（按用户填写顺序）→ 内置节点 → GitHub 官方兜底 */
    internal fun candidateUrlsFor(url: String, customMirrors: List<String>): List<String> =
        candidateNodesFor(url, customMirrors).map { nodeUrl(it, url) }

    fun candidateUrls(ctx: Context, url: String): List<String> =
        candidateUrlsFor(url, Settings.updateMirrors(ctx))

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
                        len < 100_000L -> {
                            part.delete()
                            SegmentedDownloader.cleanup(part)
                        }
                        wantSize > 0L && len > wantSize -> {
                            part.delete()
                            SegmentedDownloader.cleanup(part)
                        }
                        wantSize > 0L && len == wantSize -> {
                            if (isUsableApk(part, wantSize, wantSha)) {
                                finish(part, target)
                                reportProgress(onProgress, target.length(), wantSize)
                                cleanup(dir, target)
                                return@catching target
                            }
                            part.delete()
                            SegmentedDownloader.cleanup(part)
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

                val (nodes, probed) = rankMirrors(ctx, url, wantSize)
                val legacyPartial = part.isFile && part.length() > 0L
                val wantSegmented = url.contains("github.com") &&
                    SegmentPlan.worthSplitting(wantSize) && !legacyPartial && probed

                if (wantSegmented) {
                    var lastError: Exception? = null
                    var index = 0
                    val userAgent = "HpuPocket/" + UpdateChecker.currentVersion()
                    while (index < nodes.size) {
                        val node = nodes[index]
                        val nodeTarget = nodeUrl(node, url)
                        val host = runCatching { Uri.parse(nodeTarget).host }.getOrNull().orEmpty()
                        val hasNext = index < nodes.size - 1
                        val engine = SegmentedDownloader(transferClient, SegmentPlan.DEFAULT_SEGMENTS)
                        val outcome = engine.run(
                            url = nodeTarget,
                            userAgent = userAgent,
                            partial = part,
                            total = wantSize,
                            abortWhenSlow = hasNext,
                        ) { done, total ->
                            mainHandler.post { onProgress(done, total) }
                        }
                        when (outcome) {
                            is SegmentedDownloader.Outcome.Complete -> {
                                try {
                                    if (part.length() != wantSize) {
                                        throw PartInvalid("安装包大小不符（" + part.length() + "/" + wantSize + "）")
                                    }
                                    if (wantSha != null &&
                                        !ApkVerifier.sha256Hex(part).equals(wantSha, ignoreCase = true)
                                    ) {
                                        throw PartInvalid("SHA-256 校验失败")
                                    }
                                    if (!looksLikeApk(part)) throw PartInvalid("返回的不是 APK")
                                    finish(part, target)
                                    AppLog.event(
                                        "update",
                                        "download ok segmented node=" + node.name + " host=" + host +
                                            " bytes=" + wantSize + " resumed=" + legacyPartial,
                                    )
                                    cleanup(dir, target)
                                    return@catching target
                                } catch (e: PartInvalid) {
                                    // 内容校验失败：丢包和分段计划，换下一个源从头下载
                                    part.delete()
                                    SegmentedDownloader.cleanup(part)
                                    lastError = e
                                    AppLog.event(
                                        "update",
                                        "segment verify fail node=" + node.name + " err=" +
                                            (e.message ?: e.javaClass.simpleName).take(80),
                                    )
                                }
                            }
                            is SegmentedDownloader.Outcome.Failed -> {
                                lastError = IOException(outcome.message.ifBlank { "分段下载失败" })
                                AppLog.event(
                                    "update",
                                    "segment fail node=" + node.name + " host=" + host + " err=" +
                                        outcome.message.ifBlank { "unknown" }.take(80),
                                )
                            }
                        }
                        index++
                    }
                    // 全部分段源失败：保留 .mt/.mt.plan，下次重试可续传，不必从头下
                    throw lastError ?: error("所有下载源均失败")
                }

                // 小文件、未测到支持分段的节点、或续传旧的单连接 .part：走原来的单连接断点续传
                val candidates = nodes.map { nodeUrl(it, url) }.ifEmpty { listOf(url) }
                var lastError: Exception? = null
                var index = 0
                var freshRetryLeft = 1
                var sameSourceRetryLeft = 1
                while (index < candidates.size) {
                    val candidate = candidates[index]
                    val host = runCatching { Uri.parse(candidate).host }.getOrNull().orEmpty()
                    val existing = if (part.isFile) part.length() else 0L
                    val resumed = existing > 0L
                    val call = transferClient.newCall(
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
                                if (contentRange == null) throw IOException("断点响应缺少 Content-Range")
                                if (contentRange.first != existing) {
                                    throw IOException("断点响应起点不对（" + contentRange.first + "，应为 " + existing + "）")
                                }
                                if (wantSize > 0L && contentRange.second != null && contentRange.second != wantSize) {
                                    throw IOException("断点响应总大小不符")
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
                            try {
                                part.delete()
                            } catch (_: Exception) {
                            }
                            SegmentedDownloader.cleanup(part)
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
                        // 同源传输中途断了但已经写下新字节：隔一会儿带 Range 续传重试一次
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

    /**
     * 并发探测所有候选节点：对真实 Release 资产发 `Range: bytes=0-131071`，读完 128 KB 记耗时。
     * 失败（超时、非 206、忽略 Range、HTML 错误页、总大小不符）的节点排到最后；
     * 直连与最快代理相差不足 80ms 时优先直连（MobileGH 的选优规则）。
     */
    private suspend fun rankMirrors(
        ctx: Context,
        url: String,
        expectedSize: Long,
    ): Pair<List<MirrorNode>, Boolean> {
        val nodes = candidateNodesFor(url, Settings.updateMirrors(ctx))
        if (nodes.size <= 1 || expectedSize <= 0L || !SegmentPlan.worthSplitting(expectedSize)) {
            return nodes to false
        }
        val results = coroutineScope {
            nodes.map { node ->
                async(Dispatchers.IO) { node to probeNode(node, url, expectedSize) }
            }.awaitAll()
        }
        val ok = results.filter { it.second != null }.sortedBy { it.second }
        if (ok.isEmpty()) return nodes to false
        val failed = results.filter { it.second == null }.map { it.first }
        var ordered = ok.map { it.first }
        val directEntry = ok.firstOrNull { it.first.id == DIRECT.id }
        if (directEntry != null && ordered.first().id != DIRECT.id) {
            val bestMs = ok.first().second!!
            val directMs = directEntry.second!!
            if (directMs - bestMs < 80L) {
                ordered = listOf(directEntry.first) + ordered.filter { it.id != DIRECT.id }
            }
        }
        AppLog.event(
            "update",
            "probe best=" + ordered.first().name + " ms=" + ok.first().second + " ok=" + ok.size + "/" + nodes.size,
        )
        return (ordered + failed) to true
    }

    private suspend fun probeNode(node: MirrorNode, url: String, expectedSize: Long): Long? =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            val call = transferClient.newCall(
                Request.Builder()
                    .url(nodeUrl(node, url))
                    .header("User-Agent", "HpuPocket/" + UpdateChecker.currentVersion())
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=0-" + (PROBE_BYTES - 1))
                    .build()
            )
            call.timeout().timeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            val handle = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            try {
                var elapsed: Long? = null
                call.execute().use { resp ->
                    if (resp.code == 206) {
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        val cr = parseByteRange(resp.header("Content-Range"))
                        val need = minOf(PROBE_BYTES, expectedSize)
                        if (!contentType.startsWith("text/html") &&
                            !contentType.startsWith("application/xhtml") &&
                            cr != null && cr.start == 0L && cr.total == expectedSize
                        ) {
                            val body = resp.body
                            if (body != null) {
                                var read = 0L
                                body.byteStream().use { input ->
                                    val buf = ByteArray(16 * 1024)
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        read += n
                                    }
                                }
                                if (read >= need) elapsed = (System.nanoTime() - start) / 1_000_000L
                            }
                        }
                    }
                }
                elapsed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                null
            } finally {
                handle.dispose()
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

    /** 只保留刚下好的那一个安装包，清掉旧版本 APK、`.part` 与残留分段文件 */
    private fun cleanup(dir: File, keep: File) {
        dir.listFiles()?.forEach { f ->
            val name = f.name
            val temp = name.endsWith(".part", ignoreCase = true) ||
                name.endsWith(".apk", ignoreCase = true) ||
                name.endsWith(".mt", ignoreCase = true) ||
                name.contains(".mt.plan", ignoreCase = true)
            if (f != keep && temp) {
                try {
                    f.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** 解析 "bytes start-end/total"；total 为 "*" 时第二项为 null */
    internal fun parseContentRange(value: String?): Pair<Long, Long?>? {
        val range = parseByteRange(value) ?: return null
        return range.start to range.total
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
