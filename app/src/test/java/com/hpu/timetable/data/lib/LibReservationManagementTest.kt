package com.hpu.timetable.data.lib

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 只使用 127.0.0.1 本地模拟服务器与内存 fake；不接触真实账号、会话或生产接口。 */
class LibReservationManagementTest {

    @Test
    fun 管理操作按状态开放且路径参数正确编码() {
        assertEquals(
            listOf(LibManagementOperation.CANCEL),
            LibReservationManagementProtocol.supportedOperations("RESERVE"),
        )
        assertEquals(
            listOf(LibManagementOperation.END),
            LibReservationManagementProtocol.supportedOperations("CHECK_IN"),
        )
        assertEquals(
            listOf(LibManagementOperation.RETURN, LibManagementOperation.END),
            LibReservationManagementProtocol.supportedOperations("AWAY"),
        )
        assertTrue(LibReservationManagementProtocol.supportedOperations("CANCEL").isEmpty())
        assertTrue(LibReservationManagementProtocol.supportedOperations("COMPLETE").isEmpty())
        assertTrue(LibReservationDeploymentPolicy.allows(LibManagementOperation.CANCEL))
        assertTrue(LibReservationDeploymentPolicy.allows(LibManagementOperation.RETURN))
        assertTrue(LibReservationDeploymentPolicy.allows(LibManagementOperation.END))
        assertTrue(!LibReservationDeploymentPolicy.allows(LibManagementOperation.LEAVE))
        assertTrue(!LibReservationDeploymentPolicy.allows(LibManagementOperation.RENEW))

        val base = "https://example.invalid".toHttpUrl()
        val id = "res 1/2"
        val cancel = LibReservationManagementProtocol.writeUrl(
            base,
            "fake-token",
            request(LibManagementOperation.CANCEL, id),
        )
        assertEquals("/rest/v2/cancel/res%201%2F2", cancel.encodedPath)
        assertEquals("fake-token", cancel.queryParameter("token"))
        assertEquals(id, cancel.queryParameter("id"))

        val end = LibReservationManagementProtocol.writeUrl(
            base,
            "fake-token",
            request(LibManagementOperation.END, id),
        )
        assertEquals("/rest/v2/stop/res%201%2F2", end.encodedPath)
        assertNull(end.queryParameter("id"))

        val renew = LibReservationManagementProtocol.writeUrl(
            base,
            "fake-token",
            request(LibManagementOperation.RENEW, id, renewId = "end 21:30"),
        )
        assertEquals("/rest/v2/extend/", renew.encodedPath)
        assertEquals("end 21:30", renew.queryParameter("endTime"))
        assertEquals(
            "/rest/v2/timeExtend/res%201%2F2",
            LibReservationManagementProtocol.renewOptionsPath(id),
        )
    }

    @Test
    fun 协议基础管理写请求的方法路径参数和签名固定且各发送一次() = runBlocking {
        val server = LocalServer { Reply(200, "{\"status\":\"success\",\"code\":\"0\"}") }
        try {
            val executor = executor(server)
            val operations = listOf(
                LibManagementOperation.CANCEL,
                LibManagementOperation.LEAVE,
                LibManagementOperation.RETURN,
                LibManagementOperation.END,
                LibManagementOperation.RENEW,
            )
            operations.forEach { operation ->
                val outcome = executor.execute(
                    token = "fake-token-only",
                    hmacKey = LibSign.DEFAULT_HMAC_KEY,
                    request = request(operation, renewId = "srv-end-21", renewLabel = "21:00"),
                )
                assertTrue(operation.name, outcome is LibSubmitOutcome.Success)
            }

            assertEquals(operations.size, server.requests.size)
            val expectedPaths = mapOf(
                LibManagementOperation.CANCEL to "/rest/v2/cancel/res-42",
                LibManagementOperation.LEAVE to "/rest/v2/leave/res-42",
                LibManagementOperation.RETURN to "/rest/v2/checkIn/res-42",
                LibManagementOperation.END to "/rest/v2/stop/res-42",
                LibManagementOperation.RENEW to "/rest/v2/extend/",
            )
            server.requests.forEachIndexed { index, captured ->
                val operation = operations[index]
                assertEquals(operation.name, expectedPaths[operation], captured.path)
                val expectedMethod = if (operation == LibManagementOperation.RENEW) "POST" else "GET"
                assertEquals(operation.name, expectedMethod, captured.method)
                val query = parseForm(captured.query.orEmpty())
                assertEquals("fake-token-only", query["token"])
                if (operation == LibManagementOperation.RENEW) {
                    assertEquals("srv-end-21", query["endTime"])
                    assertEquals("", captured.body)
                } else if (operation != LibManagementOperation.END) {
                    assertEquals("res-42", query["id"])
                } else {
                    assertNull(query["id"])
                }
                assertTrue(captured.headers["x-request-id"].orEmpty().isNotBlank())
                assertTrue(captured.headers["x-request-date"].orEmpty().isNotBlank())
                assertTrue(captured.headers["x-hmac-request-key"].orEmpty().isNotBlank())
                assertEquals("MOBILE", captured.headers["logintype"])
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun GET与POST写请求遇五零三都不隐式重放() = runBlocking {
        val server = LocalServer {
            Reply(
                503,
                "{\"status\":\"success\",\"code\":\"0\"}",
                headers = mapOf("Retry-After" to "0"),
            )
        }
        try {
            val executor = executor(server)
            val getOutcome = executor.execute(
                "fake-token",
                LibSign.DEFAULT_HMAC_KEY,
                request(LibManagementOperation.CANCEL),
            )
            val postOutcome = executor.execute(
                "fake-token",
                LibSign.DEFAULT_HMAC_KEY,
                request(LibManagementOperation.RENEW, renewId = "srv-end-21"),
            )

            assertTrue(getOutcome is LibSubmitOutcome.Uncertain)
            assertTrue(postOutcome is LibSubmitOutcome.Uncertain)
            assertEquals(2, server.requests.size)
        } finally {
            server.close()
        }
    }

    @Test
    fun 当前部署关闭暂离续约时控制器不进入确认且零写入() = runBlocking {
        val active = reservation(LibReservationStatus.CHECK_IN)
        val gateway = FakeGateway(listOf(active)).apply {
            renewOptions = listOf(LibTimeOption("srv-end-21", "21:00", 21 * 60))
        }
        val store = FakeStore()
        val controller = LibReservationManagementController(gateway, store)

        controller.begin(active, LibManagementOperation.LEAVE)
        assertNull(controller.state.selection)
        assertTrue(controller.state.lastOutcome is LibManagementOutcome.NotSent)

        controller.begin(active, LibManagementOperation.RENEW)
        assertNull(controller.state.selection)
        assertTrue(controller.state.lastOutcome is LibManagementOutcome.NotSent)
        assertEquals(0, gateway.renewFetchCalls)
        assertEquals(0, gateway.executeCalls)
        assertNull(store.guard)
    }

    @Test
    fun 发送前状态变化时不写入() = runBlocking {
        val initial = reservation(LibReservationStatus.RESERVE)
        val gateway = FakeGateway(listOf(initial))
        val store = FakeStore()
        val controller = LibReservationManagementController(gateway, store)

        controller.begin(initial, LibManagementOperation.CANCEL)
        assertTrue(controller.state.awaitingConfirmation)
        gateway.current = listOf(reservation(LibReservationStatus.CHECK_IN))

        val outcome = controller.confirm()
        assertTrue(outcome is LibManagementOutcome.NotSent)
        assertEquals(0, gateway.executeCalls)
        assertNull(store.guard)
    }

    @Test
    fun 结果不确定时持久拦截且重开后不可重复操作() = runBlocking {
        val active = reservation(LibReservationStatus.CHECK_IN)
        val gateway = FakeGateway(listOf(active))
        gateway.executeOutcome = LibSubmitOutcome.Uncertain("超时，结果不确定")
        val store = FakeStore()
        val controller = LibReservationManagementController(gateway, store, clock = { 2000L })

        controller.begin(active, LibManagementOperation.END)
        val outcome = controller.confirm()
        assertTrue(outcome is LibManagementOutcome.Uncertain)
        assertEquals(1, gateway.executeCalls)
        assertEquals(LibManagementGuardState.UNCERTAIN, store.guard?.state)

        val encoded = LibManagementGuardCodec.encode(store.guard!!)
        val decoded = LibManagementGuardCodec.decode(encoded)
        assertEquals(store.guard, decoded)
        val reopened = LibReservationManagementController(gateway, FakeStore(decoded))
        val blocked = reopened.confirm()
        assertTrue(blocked is LibManagementOutcome.BlockedByGuard)
        assertEquals(1, gateway.executeCalls)
        assertNotNull(reopened.state.guard)
    }

    private fun executor(server: LocalServer): LibManagementHttpExecutor =
        LibManagementHttpExecutor(
            baseUrl = "http://127.0.0.1:${server.port}".toHttpUrl(),
            client = strictClient(),
            responseParser = LibBookingResponseParser { parseFields(it) },
            userAgent = "HpuPocket-local-test",
        )

    private fun strictClient(): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(LocalOnlyInterceptor())
        .addNetworkInterceptor(OneShotAttemptInterceptor())
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .build()

    private fun request(
        operation: LibManagementOperation,
        id: String = "res-42",
        renewId: String = "",
        renewLabel: String = "",
    ) = LibManagementRequest(
        operation = operation,
        reservationId = id,
        date = "2026-12-25",
        begin = "18:00",
        end = "20:00",
        location = "南校区第二图书馆七层",
        seatNumber = "42",
        expectedStatus = "CHECK_IN",
        renewEndOptionId = renewId,
        renewEndLabel = renewLabel,
    )

    private fun reservation(status: String) = LibReservation(
        id = "res-42",
        date = "2026-12-25",
        begin = "18:00",
        end = "20:00",
        location = "南校区第二图书馆七层 座位号 42",
        seatNumber = "42",
        status = status,
    )

    private object LibReservationStatus {
        const val RESERVE = "RESERVE"
        const val CHECK_IN = "CHECK_IN"
    }

    private fun parseFields(body: String): LibBookingResponseFields? {
        fun field(key: String): String? = Regex("\"$key\"\\s*:\\s*\"?([^\",}]+)\"?")
            .find(body)?.groupValues?.get(1)?.trim()
        val code = field("code") ?: return null
        return LibBookingResponseFields(
            code = code,
            status = field("status"),
            message = field("message").orEmpty(),
        )
    }

    private fun parseForm(raw: String): Map<String, String> = raw.split('&')
        .filter { it.isNotBlank() }
        .associate { part ->
            val pair = part.split('=', limit = 2)
            URLDecoder.decode(pair[0], "UTF-8") to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        }

    private class FakeGateway(initial: List<LibReservation>) : LibReservationManagementGateway {
        var current = initial
        var renewOptions: List<LibTimeOption> = emptyList()
        var executeOutcome: LibSubmitOutcome = LibSubmitOutcome.Success("操作成功")
        var executeCalls = 0
        var renewFetchCalls = 0
        var executed: LibManagementRequest? = null
        var guardWhileExecuting: LibManagementGuard? = null
        var storeForObservation: FakeStore? = null

        override suspend fun fetchCurrentReservations(): Result<List<LibReservation>> =
            Result.success(current)

        override suspend fun fetchRenewOptions(reservationId: String): Result<List<LibTimeOption>> {
            renewFetchCalls++
            return Result.success(renewOptions)
        }

        override suspend fun execute(request: LibManagementRequest): LibSubmitOutcome {
            executeCalls++
            executed = request
            guardWhileExecuting = storeForObservation?.guard
            return executeOutcome
        }
    }

    private class FakeStore(initial: LibManagementGuard? = null) : LibManagementStore {
        var guard: LibManagementGuard? = initial
        override fun load(): LibManagementGuard? = guard
        override fun save(guard: LibManagementGuard): Boolean {
            this.guard = guard
            return true
        }
        override fun clear(): Boolean {
            guard = null
            return true
        }
    }

    private class LocalOnlyInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val host = chain.request().url.host
            if (host !in setOf("127.0.0.1", "localhost", "::1")) {
                throw IOException("测试禁止访问外部主机：$host")
            }
            return chain.proceed(chain.request())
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
