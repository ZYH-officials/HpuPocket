package com.hpu.timetable.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * 分块规划（参考 MobileGH 的 SegmentPlan / aria2 的最小分块规则）。
 * 文件切成固定大小的分块，多个连接从同一个队列领取，快的连接会多领几块。
 * 纯 Kotlin，可在 JVM 单测里直接测。
 */
internal object SegmentPlan {
    const val MIN_PIECE = 1L * 1024 * 1024
    const val MAX_PIECE = 16L * 1024 * 1024
    const val DEFAULT_SEGMENTS = 8
    const val MAX_SEGMENTS = 16

    /** 至少两个最小分块才值得并行（同 aria2 的 2 × min-split-size） */
    fun worthSplitting(total: Long): Boolean = total >= 2 * MIN_PIECE

    /** 让每个连接大约分到两块，夹在 [MIN_PIECE, MAX_PIECE] 之间 */
    fun pieceSize(total: Long, connections: Int): Long {
        val target = total / (connections.coerceIn(1, MAX_SEGMENTS) * 2L)
        return target.coerceIn(MIN_PIECE, MAX_PIECE)
    }

    fun pieces(total: Long, pieceSize: Long): List<LongRange> {
        require(pieceSize > 0)
        val out = ArrayList<LongRange>(((total + pieceSize - 1) / pieceSize).toInt())
        var start = 0L
        while (start < total) {
            val end = minOf(total, start + pieceSize) - 1
            out.add(start..end)
            start = end + 1
        }
        return out
    }
}

internal data class ByteRange(val start: Long, val end: Long, val total: Long?)

/** 解析 "bytes start-end/total"；total 为 "*" 时第三项为 null。 */
internal fun parseByteRange(value: String?): ByteRange? {
    val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        .matchEntire(value?.trim().orEmpty()) ?: return null
    val start = m.groupValues[1].toLongOrNull() ?: return null
    val end = m.groupValues[2].toLongOrNull() ?: return null
    if (end < start) return null
    return ByteRange(start, end, m.groupValues[3].toLongOrNull())
}

/** 这个源不能用于分段下载（忽略 Range、返回网页、404 等），应换下一个源；与可重试的 IO 中断区分。 */
internal class SourceUnusableException(message: String, val httpCode: Int? = null) : IOException(message)

/**
 * 多连接分段下载（思路来自 MobileGH SegmentedTransfer）：
 * - 所有分块写入预分配的 `<name>.part.mt`，每块已写字节记录在 `<name>.part.mt.plan`；
 * - 取消、断网、低速换节点后保留下载计划，下一次只补没写完的分块/字节；
 * - 单块失败从块内已写位置续传并按退避重试，重试耗尽才换节点；
 * - 某个源不支持 Range（返回 200）、返回 HTML、Content-Range 不符等直接判定该源不可用；
 * - 还有下一个候选节点时：6 秒无进展或 12 秒平均速度低于 64 KB/s 就中止这个源换下一个；
 * - 全部分块完成后把工作文件改名为 `.part`，交给外层做 SHA-256 与签名校验。
 */
internal class SegmentedDownloader(
    private val client: OkHttpClient,
    private val maxSegments: Int = SegmentPlan.DEFAULT_SEGMENTS,
    private val retryBaseMillis: Long = 800L,
    private val maxAttemptsPerPiece: Int = 4,
    private val slowWindowMillis: Long = 12_000L,
    private val slowBytesPerSecond: Long = 64L * 1024,
    private val stallMillis: Long = 6_000L,
) {
    sealed interface Outcome {
        data object Complete : Outcome
        data class Failed(val message: String, val httpCode: Int? = null) : Outcome
    }

    suspend fun run(
        url: String,
        userAgent: String,
        partial: File,
        total: Long,
        abortWhenSlow: Boolean,
        onProgress: (Long, Long) -> Unit,
    ): Outcome = withContext(Dispatchers.IO) {
        if (total <= 0L) return@withContext Outcome.Failed("文件大小未知")
        val dir = partial.parentFile ?: return@withContext Outcome.Failed("临时目录不可用")
        if (!dir.exists()) dir.mkdirs()
        val work = File(dir, partial.name + ".mt")
        val plan = File(dir, partial.name + ".mt.plan")
        val state = openState(work, plan, total, onProgress)
        state.reportInitial()
        try {
            fetchAll(url, userAgent, work, state, abortWhenSlow)
        } catch (e: CancellationException) {
            state.save(plan)
            throw e
        } catch (e: SourceUnusableException) {
            state.save(plan)
            currentCoroutineContext().ensureActive()
            return@withContext Outcome.Failed(e.message ?: "下载源不可用", e.httpCode)
        } catch (e: IOException) {
            state.save(plan)
            currentCoroutineContext().ensureActive()
            return@withContext Outcome.Failed(e.message ?: "分段下载失败")
        }
        state.finish()
        if (!state.complete()) return@withContext Outcome.Failed("下载未完成")
        if (!publish(work, partial, plan)) return@withContext Outcome.Failed("无法写入安装包")
        Outcome.Complete
    }

    private suspend fun fetchAll(
        url: String,
        userAgent: String,
        work: File,
        state: PieceState,
        abortWhenSlow: Boolean,
    ) = coroutineScope {
        val pending = state.pending()
        if (pending.isEmpty()) return@coroutineScope
        val queue = ConcurrentLinkedQueue(pending)
        val workers = minOf(maxSegments.coerceAtLeast(1), pending.size)
        val jobs = List(workers) {
            launch(Dispatchers.IO) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val index = queue.poll() ?: break
                    if (state.isDone(index)) continue
                    downloadPiece(url, userAgent, work, index, state)
                }
            }
        }
        val watchdog = if (abortWhenSlow) {
            launch(Dispatchers.IO) { watchPace(state) }
        } else null
        try {
            jobs.forEach { it.join() }
        } finally {
            watchdog?.cancel()
        }
    }

    /** 聚合速度看门狗：有下一个候选节点时才放弃慢源，最后一个（通常是直连）只提示不中止 */
    private suspend fun watchPace(state: PieceState) {
        var lastBytes = state.totalDone()
        var lastProgress = System.nanoTime()
        var windowStart = lastProgress
        var windowBytes = 0L
        while (true) {
            delay(500)
            val now = System.nanoTime()
            val bytes = state.totalDone()
            val added = (bytes - lastBytes).coerceAtLeast(0L)
            if (added > 0) lastProgress = now
            windowBytes += added
            lastBytes = bytes
            if (now - lastProgress >= stallMillis * 1_000_000L) throw IOException("下载节点没有响应")
            val winMs = (now - windowStart) / 1_000_000L
            if (winMs >= slowWindowMillis) {
                val bytesPerSec = windowBytes * 1000.0 / winMs
                val remaining = (state.total - bytes).coerceAtLeast(0L)
                if (bytesPerSec < slowBytesPerSecond &&
                    remaining > bytesPerSec * slowWindowMillis / 1000.0
                ) {
                    throw IOException("下载速度过慢")
                }
                windowStart = now
                windowBytes = 0L
            }
        }
    }

    private suspend fun downloadPiece(
        url: String,
        userAgent: String,
        work: File,
        index: Int,
        state: PieceState,
    ) {
        var failures = 0
        while (true) {
            if (state.isDone(index)) return
            try {
                fetchPieceOnce(url, userAgent, work, index, state)
                return
            } catch (e: SourceUnusableException) {
                throw e
            } catch (e: IOException) {
                if (state.isDone(index)) return
                currentCoroutineContext().ensureActive()
                if (++failures >= maxAttemptsPerPiece) throw e
                delay(retryBaseMillis shl (failures - 1))
            }
        }
    }

    private suspend fun fetchPieceOnce(
        url: String,
        userAgent: String,
        work: File,
        index: Int,
        state: PieceState,
    ) {
        val range = state.pieces[index]
        val have = state.done(index)
        val pieceLength = range.last - range.first + 1
        if (have >= pieceLength) return
        val offset = range.first + have
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=$offset-${range.last}")
            .build()
        val call = client.newCall(request)
        val handle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        try {
            call.execute().use { resp ->
                val code = resp.code
                when {
                    code == 206 -> {
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        if (contentType.startsWith("text/html") || contentType.startsWith("application/xhtml")) {
                            throw SourceUnusableException("下载源返回了网页")
                        }
                        val cr = parseByteRange(resp.header("Content-Range"))
                            ?: throw SourceUnusableException("缺少 Content-Range")
                        if (cr.start != offset) throw SourceUnusableException("Content-Range 起始位置不符")
                        if (cr.total == null || cr.total != state.total) {
                            throw SourceUnusableException("Content-Range 总大小不符")
                        }
                    }
                    code == 200 -> throw SourceUnusableException("下载源不支持分段下载")
                    code == 416 -> {
                        // 计划和远端文件对不上：本块从头重来（不算换源的错误）
                        state.reset(index)
                        throw IOException("HTTP 416")
                    }
                    code == 408 || code == 425 || code == 429 || code in 500..599 -> {
                        throw IOException("HTTP $code")
                    }
                    else -> throw SourceUnusableException("HTTP $code", code)
                }
                val body = resp.body ?: throw SourceUnusableException("响应为空")
                body.byteStream().use { input ->
                    RandomAccessFile(work, "rw").use { raf ->
                        raf.seek(offset)
                        val buf = ByteArray(128 * 1024)
                        var position = offset
                        while (position <= range.last && !state.isDone(index)) {
                            val want = minOf(buf.size.toLong(), range.last - position + 1).toInt()
                            val n = input.read(buf, 0, want)
                            if (n < 0) break
                            raf.write(buf, 0, n)
                            position += n
                            state.set(index, position - range.first)
                        }
                    }
                }
                if (!state.isDone(index)) throw IOException("分块提前结束")
            }
        } finally {
            handle.dispose()
        }
    }

    private fun openState(work: File, plan: File, total: Long, onProgress: (Long, Long) -> Unit): PieceState {
        val saved = readPlan(plan)
        val savedPieceSize = saved?.pieceSize?.takeIf { it > 0L }
        val usable = saved != null && saved.total == total && savedPieceSize != null &&
            work.isFile && work.length() == total &&
            saved.done.size == SegmentPlan.pieces(total, savedPieceSize).size
        val usablePlan = if (usable) saved else null
        val pieceSize = usablePlan?.pieceSize ?: SegmentPlan.pieceSize(total, maxSegments)
        val count = SegmentPlan.pieces(total, pieceSize).size
        val done = usablePlan?.done?.copyOf() ?: LongArray(count)
        if (!usable) {
            try {
                plan.delete()
            } catch (_: Exception) {
            }
        }
        // 预分配：分块可以按任意顺序写进对应位置（稀疏文件不会立刻占满磁盘）
        RandomAccessFile(work, "rw").use { it.setLength(total) }
        val lengths = SegmentPlan.pieces(total, pieceSize).map { it.last - it.first + 1 }
        for (i in done.indices) {
            if (done[i] < 0L || done[i] > lengths[i]) done[i] = 0L
        }
        return PieceState(total, pieceSize, done, onProgress)
    }

    private fun publish(work: File, partial: File, plan: File): Boolean {
        return try {
            partial.delete()
            val ok = if (work.renameTo(partial)) {
                true
            } else {
                work.copyTo(partial, overwrite = true)
                work.delete()
                true
            }
            if (ok) plan.delete()
            ok
        } catch (_: Exception) {
            false
        }
    }

    private class PieceState(
        val total: Long,
        val pieceSize: Long,
        private val done: LongArray,
        private val onProgress: (Long, Long) -> Unit,
    ) {
        val pieces: List<LongRange> = SegmentPlan.pieces(total, pieceSize)
        private var lastReportNanos = 0L
        private val lengths = pieces.map { it.last - it.first + 1 }

        @Synchronized fun done(index: Int): Long = done[index]

        @Synchronized fun isDone(index: Int): Boolean = done[index] >= lengths[index]

        @Synchronized fun reset(index: Int) {
            done[index] = 0L
        }

        @Synchronized fun pending(): List<Int> = pieces.indices.filter { !isDone(it) }

        @Synchronized fun complete(): Boolean = pieces.indices.all { isDone(it) }

        @Synchronized fun totalDone(): Long = done.sum()

        /** 返回该块是否刚刚写完 */
        @Synchronized fun set(index: Int, bytes: Long): Boolean {
            val clamped = bytes.coerceAtMost(lengths[index])
            if (clamped > done[index]) {
                done[index] = clamped
                val now = System.nanoTime()
                if (now - lastReportNanos >= 150_000_000L) {
                    lastReportNanos = now
                    onProgress(done.sum(), total)
                }
            }
            return done[index] >= lengths[index]
        }

        @Synchronized fun reportInitial() {
            lastReportNanos = System.nanoTime()
            onProgress(done.sum(), total)
        }

        @Synchronized fun finish() {
            onProgress(done.sum(), total)
        }

        @Synchronized fun save(plan: File) {
            writePlan(plan, total, pieceSize, done.copyOf())
        }
    }

    companion object {
        private const val PLAN_VERSION = "v1"

        private class Plan(val total: Long, val pieceSize: Long, val done: LongArray)

        private fun readPlan(file: File): Plan? = runCatching {
            val lines = file.readLines()
            require(lines.size >= 4 && lines[0] == PLAN_VERSION)
            val done = if (lines[3].isEmpty()) LongArray(0) else lines[3].split(',').map { it.toLong() }.toLongArray()
            Plan(lines[1].toLong(), lines[2].toLong(), done)
        }.getOrNull()

        private fun writePlan(file: File, total: Long, pieceSize: Long, done: LongArray) {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(
                buildString {
                    append(PLAN_VERSION).append('\n')
                    append(total).append('\n')
                    append(pieceSize).append('\n')
                    append(done.joinToString(",")).append('\n')
                }
            )
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }

        /** 删除某个 partial 对应的分段工作文件与计划（取消下载、哈希失败、换用单连接时调用） */
        fun cleanup(partial: File) {
            val dir = partial.parentFile ?: return
            try {
                File(dir, partial.name + ".mt").delete()
                File(dir, partial.name + ".mt.plan").delete()
                File(dir, partial.name + ".mt.plan.tmp").delete()
            } catch (_: Exception) {
            }
        }
    }
}
