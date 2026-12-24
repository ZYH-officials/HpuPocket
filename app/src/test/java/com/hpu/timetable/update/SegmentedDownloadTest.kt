package com.hpu.timetable.update

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 分段并行下载的纯 JVM 测试：本地起一个支持 Range 的 HTTP 服务，真正走 OkHttp 并发传输。
 * 覆盖：分块规划、并发 Range 下载完整落盘、忽略 Range 的源判为不可用、按计划跳过已完成分块续传。
 */
class SegmentedDownloadTest {

    private class RangeServer(private val data: ByteArray) {
        val ranges = CopyOnWriteArrayList<String>()
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        private val executor = Executors.newFixedThreadPool(8)
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        init {
            server.executor = executor
            server.createContext("/asset.apk") { exchange -> handle(exchange) }
            server.start()
        }

        val url: String get() = "http://127.0.0.1:${server.address.port}/asset.apk"

        private fun handle(exchange: HttpExchange) {
            try {
                val range = exchange.requestHeaders.getFirst("Range").orEmpty()
                ranges += range
                val m = Regex("""bytes=(\d+)-(\d+)""").matchEntire(range)
                if (m == null) {
                    exchange.sendResponseHeaders(400, -1)
                    exchange.close()
                    return
                }
                val start = m.groupValues[1].toLong()
                val end = m.groupValues[2].toLong()
                val now = active.incrementAndGet()
                maxActive.updateAndGet { maxOf(it, now) }
                try {
                    // 稍微拖一下，让多个分块请求真正重叠
                    Thread.sleep(30)
                    exchange.responseHeaders.add("Content-Type", "application/vnd.android.package-archive")
                    exchange.responseHeaders.add("Content-Range", "bytes $start-$end/${data.size}")
                    exchange.sendResponseHeaders(206, end - start + 1)
                    exchange.responseBody.use { out ->
                        out.write(data, start.toInt(), (end - start + 1).toInt())
                    }
                } finally {
                    active.decrementAndGet()
                }
            } catch (_: Exception) {
                try {
                    exchange.close()
                } catch (_: Exception) {
                }
            }
        }

        fun stop() {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private fun tempDir(): File = File.createTempFile("hpupocket-seg-", "").apply {
        delete()
        mkdirs()
    }

    private fun testClient(): OkHttpClient = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .dispatcher(Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 32
        })
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun sample(total: Int): ByteArray = ByteArray(total) { (it % 251).toByte() }

    @Test
    fun 分块规划覆盖完整文件且不重叠() {
        assertFalse(SegmentPlan.worthSplitting(2L * 1024 * 1024 - 1))
        assertTrue(SegmentPlan.worthSplitting(2L * 1024 * 1024))
        assertEquals(1L * 1024 * 1024, SegmentPlan.pieceSize(10202983L, 8))
        assertEquals(16L * 1024 * 1024, SegmentPlan.pieceSize(900L * 1024 * 1024, 8))

        val total = 10202983L
        val pieceSize = SegmentPlan.pieceSize(total, 8)
        val pieces = SegmentPlan.pieces(total, pieceSize)
        assertEquals(10, pieces.size)
        assertEquals(0L, pieces.first().first)
        assertEquals(total - 1, pieces.last().last)
        for (i in 1 until pieces.size) assertEquals(pieces[i - 1].last + 1, pieces[i].first)
        assertEquals(total, pieces.sumOf { it.last - it.first + 1 })
        // 分块大小固定后再切，仍得到同样的分块数
        assertEquals(pieces.size, SegmentPlan.pieces(total, pieceSize).size)
    }

    @Test
    fun 分段解析() {
        assertEquals(ByteRange(100L, 199L, 200L), parseByteRange(" bytes 100-199/200 "))
        assertEquals(ByteRange(0L, 65535L, null), parseByteRange("bytes 0-65535/*"))
        assertEquals(null, parseByteRange("bytes 100-99/200"))
        assertEquals(null, parseByteRange(null))
    }

    @Test
    fun 八路分块并发下载最终字节一致() = runBlocking {
        val total = 2 * 1024 * 1024 + 12345
        val data = sample(total)
        val srv = RangeServer(data)
        val dir = tempDir()
        val part = File(dir, "update.apk.part")
        try {
            val engine = SegmentedDownloader(
                testClient(), maxSegments = 4, slowWindowMillis = 60_000L, stallMillis = 60_000L,
            )
            var lastDone = -1L
            val outcome = engine.run(
                url = srv.url,
                userAgent = "HpuPocket-test",
                partial = part,
                total = total.toLong(),
                abortWhenSlow = true,
            ) { done, _ -> lastDone = done }
            assertEquals(SegmentedDownloader.Outcome.Complete, outcome)
            assertTrue(part.isFile)
            assertEquals(total.toLong(), part.length())
            assertArrayEquals(data, part.readBytes())
            assertTrue("应发出多个 Range 请求", srv.ranges.size >= 3)
            assertTrue("应真的并发（maxActive=${srv.maxActive.get()}）", srv.maxActive.get() >= 2)
            assertEquals(total.toLong(), lastDone)
            assertFalse(File(dir, part.name + ".mt.plan").exists())
            assertFalse(File(dir, part.name + ".mt").exists())
        } finally {
            srv.stop()
            dir.deleteRecursively()
        }
    }

    @Test
    fun 忽略Range的源判为不可用并保留分段计划() = runBlocking {
        val total = 2 * 1024 * 1024 + 100
        val data = sample(total)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newSingleThreadExecutor()
        server.executor = executor
        server.createContext("/no-range.apk") { exchange ->
            exchange.responseHeaders.add("Content-Type", "application/octet-stream")
            exchange.sendResponseHeaders(200, total.toLong())
            exchange.responseBody.use { it.write(data) }
        }
        server.start()
        val dir = tempDir()
        val part = File(dir, "update.apk.part")
        try {
            val url = "http://127.0.0.1:${server.address.port}/no-range.apk"
            val outcome = SegmentedDownloader(
                testClient(), maxSegments = 4, slowWindowMillis = 60_000L, stallMillis = 60_000L,
            ).run(url, "HpuPocket-test", part, total.toLong(), abortWhenSlow = true) { _, _ -> }
            assertTrue(outcome is SegmentedDownloader.Outcome.Failed)
            assertEquals("下载源不支持分段下载", (outcome as SegmentedDownloader.Outcome.Failed).message)
            assertFalse("未完成的包不能以 .part 出现", part.exists())
            assertTrue("计划应保留供下次续传", File(dir, part.name + ".mt.plan").isFile)
            assertTrue("工作文件应保留", File(dir, part.name + ".mt").isFile)
        } finally {
            server.stop(0)
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun 按计划跳过已完成分块只续传剩余字节() = runBlocking {
        val total = 2 * 1024 * 1024 + 12345
        val data = sample(total)
        val pieceSize = SegmentPlan.pieceSize(total.toLong(), 4)
        val srv = RangeServer(data)
        val dir = tempDir()
        val part = File(dir, "update.apk.part")
        val work = File(dir, part.name + ".mt")
        val plan = File(dir, part.name + ".mt.plan")
        try {
            // 模拟上一次下完了第一块后被取消：预分配工作文件，填入第一块，写好计划
            RandomAccessFile(work, "rw").use { raf ->
                raf.setLength(total.toLong())
                raf.seek(0)
                raf.write(data, 0, pieceSize.toInt())
            }
            val firstDone = data.copyOfRange(0, pieceSize.toInt())
            plan.writeText("v1\n$total\n$pieceSize\n$pieceSize,0,0\n")
            val engine = SegmentedDownloader(
                testClient(), maxSegments = 4, slowWindowMillis = 60_000L, stallMillis = 60_000L,
            )
            val outcome = engine.run(srv.url, "HpuPocket-test", part, total.toLong(), abortWhenSlow = true) { _, _ -> }
            assertEquals(SegmentedDownloader.Outcome.Complete, outcome)
            assertArrayEquals(data, part.readBytes())
            assertArrayEquals(firstDone, part.readBytes().copyOfRange(0, pieceSize.toInt()))
            assertTrue("不应重新请求已完成的第一块：${srv.ranges}", srv.ranges.none { it.startsWith("bytes=0-") })
            assertTrue(srv.ranges.any { it.startsWith("bytes=$pieceSize-") })
            assertTrue(srv.ranges.any { it.startsWith("bytes=${pieceSize * 2}-") })
            assertFalse(plan.exists())
            assertFalse(work.exists())
        } finally {
            srv.stop()
            dir.deleteRecursively()
        }
    }
}
