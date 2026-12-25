package com.hpu.timetable.data.lib

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 图书馆预约协议的纯 JVM 测试。所有 HTTP 只连接 127.0.0.1 本地模拟服务器；
 * 不读取真实会话，不访问生产域名，真实预约/取消/暂离/签到/续约请求为零。
 */
class LibReservationProtocolTest {

    @Test
    fun 时间列表解析保留原生id并识别现在() {
        val response = """
            {"code":0,"data":{"payload":{"startTimes":[
              {"id":-1,"value":"现在"},
              {"id":"srv-510","value":"8：30"},
              {"id":600,"value":"10:00"},
              "11:00"
            ]}}}
        """.trimIndent()
        val root = TestJson.parse(response)
        val options = LibTimeOptionsParser.parse(root, "startTimes")

        assertEquals(4, options.size)
        assertEquals("-1", options[0].id)
        assertEquals("现在", options[0].label)
        assertNull(options[0].minutes)
        assertTrue(options[0].selectableForSubmit)
        assertEquals("-1", options[0].submissionValue)

        assertEquals("srv-510", options[1].id)
        assertEquals("08:30", options[1].label)
        assertEquals(510, options[1].minutes)
        assertEquals("600", options[2].id)
        assertEquals("10:00", options[2].label)
        assertEquals(600, options[2].minutes)
        assertEquals("11:00", options[3].id)
        assertEquals(660, options[3].minutes)
    }

    @Test
    fun 结束时间路径必须使用服务端原生开始id() {
        assertEquals(
            "/rest/v2/endTimesForSeat/42/2026-12-25/-1",
            LibReservationProtocol.endTimesPath("42", "2026-12-25", "-1"),
        )
        assertEquals(
            "/rest/v2/endTimesForSeat/42/2026-12-25/srv-start-77",
            LibReservationProtocol.endTimesPath("42", "2026-12-25", "srv-start-77"),
        )
        assertEquals(
            "/rest/v2/startTimesForSeat/42/2026-12-25",
            LibReservationProtocol.startTimesPath("42", "2026-12-25"),
        )
    }

    @Test
    fun 预约表单字段与方法路径固定() = runBlocking {
        val server = LocalServer { Reply(200, "{\"code\":\"0\",\"status\":\"success\",\"message\":\"\"}") }
        try {
            val expired = AtomicInteger(0)
            val executor = executor(server, expired)
            val outcome = executor.submit(
                token = "fake-token-only",
                hmacKey = LibSign.DEFAULT_HMAC_KEY,
                request = sampleRequest(),
                prerequisites = fakePrerequisites(),
                authid = "",
            )

            assertTrue(outcome is LibSubmitOutcome.Success)
            assertEquals(1, server.requests.size)
            val request = server.requests.single()
            assertEquals("POST", request.method)
            assertEquals("/rest/v2/freeBook", request.path)
            assertEquals(mapOf("token" to "fake-token-only"), parseQuery(request.query))
            assertEquals(
                mapOf(
                    "startTime" to "510",
                    "endTime" to "600",
                    "seat" to "seat-42",
                    "date" to "2026-12-25",
                    "userId" to "user-7",
                    "username" to "fake-user",
                    "authid" to "",
                ),
                parseForm(request.body),
            )
            assertFalse(parseForm(request.body).containsKey("token"))
            assertEquals("application/x-www-form-urlencoded", request.headers["content-type"]?.substringBefore(';'))
            assertFalse(request.headers["x-request-id"].isNullOrBlank())
            assertFalse(request.headers["x-request-date"].isNullOrBlank())
            assertFalse(request.headers["x-hmac-request-key"].isNullOrBlank())
            assertEquals("MOBILE", request.headers["logintype"])
            assertEquals(0, expired.get())
        } finally {
            server.close()
        }
    }

    @Test
    fun 业务失败展示服务端真实错误且只请求一次() = runBlocking {
        val server = LocalServer {
            Reply(200, "{\"status\":false,\"code\":\"21\",\"message\":\"座位已被占用\"}")
        }
        try {
            val outcome = executor(server).submitSample()
            assertTrue(outcome is LibSubmitOutcome.BusinessFailure)
            assertEquals("座位已被占用", (outcome as LibSubmitOutcome.BusinessFailure).message)
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 写请求明确登录过期后不回退重放() = runBlocking {
        val server = LocalServer {
            Reply(200, "{\"code\":\"12\",\"message\":\"登录已失效\"}")
        }
        try {
            val expired = AtomicInteger(0)
            val outcome = executor(server, expired).submitSample()
            assertTrue(outcome is LibSubmitOutcome.SessionExpired)
            assertEquals("登录已失效", (outcome as LibSubmitOutcome.SessionExpired).message)
            assertEquals(1, expired.get())
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 网络超时标为不确定且不自动重试() = runBlocking {
        val server = LocalServer { Reply(200, "{\"code\":\"0\"}", delayMs = 500) }
        try {
            val client = strictClient(readTimeoutMillis = 120)
            val executor = executor(server, client = client)
            val outcome = executor.submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 重定向不跟随也不重放() = runBlocking {
        val server = LocalServer { request ->
            if (request.path == "/rest/v2/freeBook") {
                Reply(307, "", headers = mapOf("Location" to "/must-not-follow"))
            } else {
                Reply(200, "{\"code\":\"0\"}")
            }
        }
        try {
            val outcome = executor(server).submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(1, server.requests.size)
            assertEquals("/rest/v2/freeBook", server.requests.single().path)
        } finally {
            server.close()
        }
    }

    @Test
    fun 没有明确业务结论的200不当成成功() = runBlocking {
        val server = LocalServer { Reply(200, "{\"message\":\"ok\"}") }
        try {
            val outcome = executor(server).submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 服务器5xx即使带code0也必须保守标为不确定() = runBlocking {
        val server = LocalServer { Reply(503, "{\"code\":\"0\",\"message\":\"ok\"}") }
        try {
            val outcome = executor(server).submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 五零三带零秒RetryAfter也绝不自动重发POST() = runBlocking {
        val attempts = AtomicInteger(0)
        val server = LocalServer {
            if (attempts.incrementAndGet() == 1) {
                Reply(
                    503,
                    "{\"code\":\"0\",\"status\":\"success\"}",
                    headers = mapOf("Retry-After" to "0"),
                )
            } else {
                Reply(200, "{\"code\":\"0\",\"status\":\"success\"}")
            }
        }
        try {
            val outcome = executor(server).submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(1, attempts.get())
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 登录跳转重定向也必须保守标为不确定() = runBlocking {
        val server = LocalServer {
            Reply(
                302,
                "",
                headers = mapOf("Location" to "https://uia.hpu.edu.cn/cas/login?service=x"),
            )
        }
        try {
            val expired = AtomicInteger(0)
            val outcome = executor(server, expired).submitSample()
            assertTrue(outcome is LibSubmitOutcome.Uncertain)
            assertEquals(0, expired.get())
            assertEquals(1, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 提交记录编解码完整往返() {
        val guard = LibSubmissionGuard(
            request = sampleRequest(),
            state = LibSubmissionGuardState.UNCERTAIN,
            recordedAt = 1796646576294L,
            message = "超时|待核验",
        )
        assertEquals(guard, LibSubmissionGuardCodec.decode(LibSubmissionGuardCodec.encode(guard)))
        assertNull(LibSubmissionGuardCodec.decode("broken"))
        assertNull(LibSubmissionGuardCodec.decode("%E0%A4%A"))
    }

    @Test
    fun 设置只有布尔false才关闭验证码() {
        fun captchaRequired(json: String): Boolean {
            val root = TestJson.parse(json) as Map<*, *>
            return LibSettingsParser.parse(root["data"]).captchaRequired
        }
        assertFalse(captchaRequired("{\"data\":{\"isCaptchaOpen\":false}}"))
        assertTrue(captchaRequired("{\"data\":{\"isCaptchaOpen\":true}}"))
        assertTrue(captchaRequired("{\"data\":{\"isCaptchaOpen\":\"false\"}}"))
    }

    private fun executor(
        server: LocalServer,
        expired: AtomicInteger = AtomicInteger(0),
        client: OkHttpClient = strictClient(),
    ): LibReservationHttpExecutor = LibReservationHttpExecutor(
        baseUrl = "http://127.0.0.1:${server.port}".toHttpUrl(),
        client = client,
        responseParser = LibBookingResponseParser { parseBookingFields(it) },
        userAgent = "HpuPocket-local-test",
        onSessionExpired = { expired.incrementAndGet() },
    )

    private fun strictClient(readTimeoutMillis: Long = 2_000): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LocalOnlyInterceptor())
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .build()

    private suspend fun LibReservationHttpExecutor.submitSample(
        request: LibBookingRequest = sampleRequest(),
    ): LibSubmitOutcome = submit(
        token = "fake-token",
        hmacKey = LibSign.DEFAULT_HMAC_KEY,
        request = request,
        prerequisites = fakePrerequisites(),
        authid = "",
    )

    private fun fakePrerequisites() = LibBookingPrerequisites(
        captchaRequired = false,
        userId = "user-7",
        username = "fake-user",
    )

    private class LocalOnlyInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val host = chain.request().url.host
            if (host !in setOf("127.0.0.1", "localhost", "::1")) {
                throw IOException("测试禁止访问外部主机：$host")
            }
            return chain.proceed(chain.request())
        }
    }

    private fun sampleRequest() = LibBookingRequest(
        roomId = "room-7",
        roomName = "七层自习区",
        floor = 7,
        date = "2026-12-25",
        seatId = "seat-42",
        seatNumber = "42",
        startOptionId = "510",
        startLabel = "08:30",
        startTimeValue = "510",
        endOptionId = "600",
        endLabel = "10:00",
        endTimeValue = "600",
    )

    private fun parseBookingFields(body: String): LibBookingResponseFields? {
        val json = try {
            TestJson.parse(body) as? Map<*, *>
        } catch (_: Exception) {
            return null
        } ?: return null
        val code = json["code"]?.toString()?.trim().orEmpty()
        val status = when (val value = json["status"]) {
            is Boolean -> if (value) "success" else "failure"
            is String -> value.trim().lowercase()
            else -> null
        }
        val message = (json["message"] ?: json["msg"])?.toString().orEmpty()
        return LibBookingResponseFields(code, status, message)
    }

    private fun parseForm(raw: String): Map<String, String> = raw.split('&')
        .filter { it.isNotBlank() }
        .associate { part ->
            val pair = part.split('=', limit = 2)
            URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        }

    private fun parseQuery(raw: String?): Map<String, String> = parseForm(raw.orEmpty())

    /** 测试专用的最小 JSON 解析器，避免依赖 Android org.json stub 或额外下载测试库。 */
    private object TestJson {
        fun parse(text: String): Any? {
            val parser = Parser(text)
            val value = parser.readValue()
            parser.finish()
            return value
        }

        private class Parser(private val text: String) {
            private var pos = 0

            fun readValue(): Any? {
                skipWs()
                require(pos < text.length)
                return when (val ch = text[pos]) {
                    '{' -> readObject()
                    '[' -> readArray()
                    '"' -> readString()
                    't' -> {
                        expect("true")
                        true
                    }
                    'f' -> {
                        expect("false")
                        false
                    }
                    'n' -> {
                        expect("null")
                        null
                    }
                    else -> {
                        require(ch == '-' || ch.isDigit())
                        readNumber()
                    }
                }
            }

            fun finish() {
                skipWs()
                require(pos == text.length)
            }

            private fun readObject(): Map<String, Any?> {
                expect('{')
                val out = linkedMapOf<String, Any?>()
                skipWs()
                if (peek('}')) {
                    pos++
                    return out
                }
                while (true) {
                    skipWs()
                    val key = readString()
                    skipWs()
                    expect(':')
                    out[key] = readValue()
                    skipWs()
                    when {
                        peek(',') -> pos++
                        peek('}') -> {
                            pos++
                            return out
                        }
                        else -> error("JSON 对象缺少逗号或右花括号")
                    }
                }
            }

            private fun readArray(): List<Any?> {
                expect('[')
                val out = ArrayList<Any?>()
                skipWs()
                if (peek(']')) {
                    pos++
                    return out
                }
                while (true) {
                    out += readValue()
                    skipWs()
                    when {
                        peek(',') -> pos++
                        peek(']') -> {
                            pos++
                            return out
                        }
                        else -> error("JSON 数组缺少逗号或右方括号")
                    }
                }
            }

            private fun readString(): String {
                expect('"')
                val out = StringBuilder()
                while (pos < text.length) {
                    val ch = text[pos++]
                    if (ch == '"') return out.toString()
                    if (ch != '\\') {
                        out.append(ch)
                        continue
                    }
                    require(pos < text.length)
                    when (val escaped = text[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            require(pos + 4 <= text.length)
                            out.append(text.substring(pos, pos + 4).toInt(16).toChar())
                            pos += 4
                        }
                        else -> error("未知 JSON 转义：$escaped")
                    }
                }
                error("JSON 字符串未闭合")
            }

            private fun readNumber(): String {
                val start = pos
                if (text[pos] == '-') pos++
                while (pos < text.length && text[pos].isDigit()) pos++
                if (pos < text.length && text[pos] == '.') {
                    pos++
                    while (pos < text.length && text[pos].isDigit()) pos++
                }
                if (pos < text.length && text[pos] in setOf('e', 'E')) {
                    pos++
                    if (pos < text.length && text[pos] in setOf('+', '-')) pos++
                    while (pos < text.length && text[pos].isDigit()) pos++
                }
                return text.substring(start, pos)
            }

            private fun skipWs() {
                while (pos < text.length && text[pos].isWhitespace()) pos++
            }

            private fun peek(ch: Char): Boolean = pos < text.length && text[pos] == ch

            private fun expect(ch: Char) {
                require(pos < text.length && text[pos] == ch)
                pos++
            }

            private fun expect(value: String) {
                require(text.startsWith(value, pos))
                pos += value.length
            }
        }
    }

    private data class CapturedRequest(
        val method: String,
        val path: String,
        val query: String?,
        val headers: Map<String, String>,
        val body: String,
    )

    private data class Reply(
        val code: Int,
        val body: String,
        val headers: Map<String, String> = emptyMap(),
        val delayMs: Long = 0,
    )

    private class LocalServer(private val handler: (CapturedRequest) -> Reply) : AutoCloseable {
        private val executor = Executors.newCachedThreadPool()
        private val http: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = CopyOnWriteArrayList<CapturedRequest>()
        val port: Int get() = http.address.port

        init {
            http.executor = executor
            http.createContext("/") { exchange -> handle(exchange) }
            http.start()
        }

        private fun handle(exchange: HttpExchange) {
            try {
                val rawBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val captured = CapturedRequest(
                    method = exchange.requestMethod,
                    path = exchange.requestURI.rawPath,
                    query = exchange.requestURI.rawQuery,
                    headers = exchange.requestHeaders.entries.associate {
                        it.key.lowercase() to it.value.joinToString(",")
                    },
                    body = rawBody,
                )
                requests += captured
                val reply = handler(captured)
                if (reply.delayMs > 0) Thread.sleep(reply.delayMs)
                reply.headers.forEach { (key, value) -> exchange.responseHeaders.add(key, value) }
                exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
                val bytes = reply.body.toByteArray(Charsets.UTF_8)
                exchange.sendResponseHeaders(reply.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
            } catch (_: Exception) {
                try {
                    exchange.close()
                } catch (_: Exception) {
                }
            }
        }

        override fun close() {
            http.stop(0)
            executor.shutdownNow()
        }
    }
}
