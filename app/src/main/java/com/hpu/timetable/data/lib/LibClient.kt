package com.hpu.timetable.data.lib

import android.content.Context
import com.hpu.timetable.AppLog
import com.hpu.timetable.data.HttpClients
import com.hpu.timetable.data.auth.PersistCookieJar
import com.hpu.timetable.data.auth.SessionExpiredException
import com.hpu.timetable.data.catching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 图书馆座位系统（seatlib.hpu.edu.cn / libseat）客户端：查询 + 用户最终确认的预约管理。
 *
 * 登录复用 App 的 CAS 会话：GET /remote/static/sso/login 会被带回 libseat 的 token，
 * 再 POST /rest/ssoAuth 换座位系统自己的 token + hmacKey；
 * 之后每个请求带 token 查询参数和 LibSign 的 HMAC 头。
 * 查询接口由 SessionGate 管理会话；freeBook 与当前部署开放的管理操作仅在用户最终确认后调用，
 * 走独立的严格单次传输，不放入可重放的 SessionGate。暂离/续约受部署能力策略阻止。
 *
 * 调用方需要套 SessionGate.run(...) 处理 CAS 登录过期后的自动重登。
 */
class LibClient(private val ctx: Context) {
    private val appCtx = ctx.applicationContext
    private val cookieJar = PersistCookieJar(ctx)
    private val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val authLock = Mutex()

    private val jsonClient: OkHttpClient = HttpClients.base.newBuilder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /** SSO 要逐跳看 Location 找 token，不能自动跟随 */
    private val ssoClient: OkHttpClient = HttpClients.base.newBuilder()
        .cookieJar(cookieJar)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /** 写请求专用：禁止 OkHttp 连接失败重试、重定向跟随与跨请求重放。 */
    private val bookingClient: OkHttpClient = HttpClients.base.newBuilder()
        .cookieJar(cookieJar)
        .addNetworkInterceptor(OneShotAttemptInterceptor())
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val bookingExecutor = LibReservationHttpExecutor(
        baseUrl = BASE.toHttpUrl(),
        client = bookingClient,
        responseParser = LibBookingResponseParser { LibParser.parseBookingResponseFields(it) },
        userAgent = UA,
        onSessionExpired = {
            prefs.edit().remove("token").remove("hmac_key").apply()
        },
    )

    private val managementExecutor = LibManagementHttpExecutor(
        baseUrl = BASE.toHttpUrl(),
        client = bookingClient,
        responseParser = LibBookingResponseParser { LibParser.parseBookingResponseFields(it) },
        userAgent = UA,
        onSessionExpired = {
            prefs.edit().remove("token").remove("hmac_key").apply()
        },
    )

    private fun token(): String = prefs.getString("token", "").orEmpty()

    private fun hmacKey(): String =
        prefs.getString("hmac_key", "").orEmpty().ifBlank { LibSign.DEFAULT_HMAC_KEY }

    private suspend fun ensureToken(force: Boolean): String = authLock.withLock {
        val saved = token()
        if (!force && saved.isNotBlank()) return@withLock saved
        prefs.edit().remove("token").remove("hmac_key").apply()
        val ssoToken = fetchSsoToken()
        val pair = exchangeSso(ssoToken)
        prefs.edit()
            .putString("token", pair.first)
            .putString("hmac_key", pair.second)
            .putLong("token_at", System.currentTimeMillis())
            .apply()
        AppLog.event(
            "HPU_LIB",
            "sso ok tokenLen=" + pair.first.length +
                " customHmac=" + (pair.second != LibSign.DEFAULT_HMAC_KEY),
        )
        pair.first
    }

    /** 走一遍 CAS SSO 跳转链，从回跳地址里拿 libseat 的一次性 token */
    private fun fetchSsoToken(): String {
        val redirect = URLEncoder.encode(REDIRECT_URL, "UTF-8")
        var url = "$BASE/remote/static/sso/login?redirectUrl=$redirect"
        repeat(12) { hop ->
            val resp = ssoClient.newCall(
                Request.Builder().url(url).header("User-Agent", UA).build()
            ).execute()
            val code = resp.code
            val loc = resp.header("Location")
            val body = resp.body?.string().orEmpty()
            resp.close()
            if (loc != null) {
                val next = resolveUrl(url, loc)
                extractLibToken(next)?.let { sso ->
                    AppLog.event("HPU_LIB", "sso hop=" + (hop + 1) + " tokenLen=" + sso.length)
                    return sso
                }
                url = next
                return@repeat
            }
            if (code == 200 && body.contains("统一身份认证") &&
                (body.contains("name=\"lt\"") || body.contains("name=\"execution\""))
            ) {
                throw SessionExpiredException()
            }
            extractLibToken(body)?.let { return it }
            error("图书馆登录未拿到 token（HTTP " + code + "，host " + hostOf(url) + "）")
        }
        error("图书馆登录跳转次数过多")
    }

    private fun exchangeSso(ssoToken: String): Pair<String, String> {
        val url = "$BASE/rest/ssoAuth?token=" + URLEncoder.encode(ssoToken, "UTF-8")
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .post("".toRequestBody(FORM))
        LibSign.headers("POST").forEach { (k, v) -> builder.header(k, v) }
        jsonClient.newCall(builder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            AppLog.event("HPU_LIB", "ssoAuth http=" + resp.code + " len=" + body.length)
            val json = runCatching { JSONObject(body) }.getOrNull()
                ?: error("图书馆登录返回异常（HTTP " + resp.code + "）")
            if (json.optString("status") != "success") {
                val msg = json.optString("message").ifBlank { "code " + json.optString("code") }
                error("图书馆登录失败：" + msg)
            }
            val data = json.optJSONObject("data") ?: error("图书馆登录返回缺少 data")
            val token = data.optString("token").trim()
            if (token.isBlank()) error("图书馆登录返回缺少 token")
            val hmac = if (data.isNull("hmacKey")) "" else data.optString("hmacKey").trim()
            return token to hmac.ifBlank { LibSign.DEFAULT_HMAC_KEY }
        }
    }

    private suspend fun authedJson(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
    ): JSONObject {
        var retried = false
        while (true) {
            val token = ensureToken(force = retried)
            val url = (BASE + path).toHttpUrl().newBuilder().apply {
                query.forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("token", token)
            }.build()
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept", "application/json")
            LibSign.headers(method, hmacKey()).forEach { (k, v) -> builder.header(k, v) }
            if (method.equals("POST", ignoreCase = true)) {
                builder.post("".toRequestBody(FORM))
            } else {
                builder.get()
            }
            val resp = jsonClient.newCall(builder.build()).execute()
            val code = resp.code
            val body = resp.body?.string().orEmpty()
            resp.close()
            if (body.trimStart().startsWith("{")) {
                val json = JSONObject(body)
                val bizCode = json.optString("code")
                if (bizCode == "12") {
                    prefs.edit().remove("token").remove("hmac_key").apply()
                    if (!retried) {
                        retried = true
                        continue
                    }
                    throw SessionExpiredException()
                }
                if (isSuccess(json)) return json
                val msg = json.optString("message").ifBlank { "code " + bizCode }
                error("图书馆返回失败：" + msg)
            }
            if (body.contains("统一身份认证") || body.contains("uia.hpu.edu.cn/cas/login")) {
                throw SessionExpiredException()
            }
            error("图书馆返回异常（HTTP " + code + "，长度 " + body.length + "）")
        }
    }

    private fun isSuccess(json: JSONObject): Boolean {
        val status = json.opt("status")
        return when (status) {
            is Boolean -> status
            is String -> status.equals("success", ignoreCase = true) || status == "0"
            else -> {
                val code = json.optString("code")
                code.isBlank() || code == "0"
            }
        }
    }

    // ---------- 只读接口 ----------

    suspend fun fetchFilters(): Result<LibFilters> = withContext(Dispatchers.IO) {
        catching {
            val data = authedJson("GET", "/rest/v2/free/filters").optJSONObject("data") ?: JSONObject()
            LibParser.parseFilters(data)
        }
    }

    suspend fun fetchFloors(buildingId: String): Result<List<LibFloor>> = withContext(Dispatchers.IO) {
        catching {
            val json = authedJson("POST", "/rest/v2/room/floors/" + enc(buildingId))
            LibParser.parseFloors(json.optJSONArray("data"))
        }
    }

    suspend fun fetchRoomStats(buildingId: String, date: String): Result<List<LibRoomStats>> =
        withContext(Dispatchers.IO) {
            catching {
                val json = authedJson("GET", "/rest/v2/room/stats2/" + enc(buildingId) + "/" + enc(date))
                LibParser.parseRoomStats(json.optJSONArray("data"))
            }
        }

    suspend fun fetchLayout(
        roomId: String,
        date: String,
        beginMinutes: Int? = null,
    ): Result<LibLayout> = withContext(Dispatchers.IO) {
        catching {
            val query = if (beginMinutes != null) mapOf("begin" to beginMinutes.coerceAtLeast(0).toString()) else emptyMap()
            val json = authedJson(
                "GET",
                "/rest/v2/room/layoutByDate/" + enc(roomId) + "/" + enc(date),
                query,
            )
            LibParser.parseLayout(json.optJSONObject("data") ?: JSONObject())
        }
    }

    suspend fun searchSeats(
        roomId: String,
        date: String,
        begin: Int,
        end: Int,
        page: Int = 1,
        batch: Int = 999,
    ): Result<List<LibSeat>> = withContext(Dispatchers.IO) {
        catching {
            val json = authedJson(
                "GET",
                "/rest/v2/searchSeats/" + enc(date) + "/" + begin + "/" + end,
                mapOf("roomId" to roomId, "batch" to batch.toString(), "page" to page.toString()),
            )
            LibParser.parseSearchSeats(json.optJSONObject("data") ?: JSONObject())
        }
    }

    suspend fun fetchUser(): Result<LibUser> = withContext(Dispatchers.IO) {
        catching {
            val data = authedJson("GET", "/rest/v2/user").optJSONObject("data") ?: JSONObject()
            LibParser.parseUser(data)
        }
    }

    suspend fun fetchCurrentReservations(): Result<List<LibReservation>> = withContext(Dispatchers.IO) {
        catching {
            val json = authedJson("GET", "/rest/v2/user/reservations")
            LibParser.parseCurrentReservations(json)
        }
    }

    suspend fun fetchHistory(page: Int = 1, pageSize: Int = 100): Result<LibHistory> =
        withContext(Dispatchers.IO) {
            catching {
                val json = authedJson(
                    "GET",
                    "/rest/v2/history/$page/$pageSize",
                    mapOf("page" to page.toString(), "pageSize" to pageSize.toString()),
                )
                LibParser.parseHistory(json)
            }
        }

    suspend fun fetchViolations(): Result<List<LibViolation>> = withContext(Dispatchers.IO) {
        catching {
            val json = authedJson("GET", "/rest/v2/violations")
            LibParser.parseViolations(json)
        }
    }

    /** 只读：提交前检查当前预约设置是否要求验证码。 */
    suspend fun fetchSettings(): Result<LibSettings> = withContext(Dispatchers.IO) {
        catching {
            LibParser.parseSettings(authedJson("GET", "/rest/v2/settings"))
        }
    }

    /** 只读：点击座位后读取服务端可选开始时段，保留原生选项 id。 */
    suspend fun fetchStartTimesForSeat(seatId: String, date: String): Result<List<LibTimeOption>> =
        withContext(Dispatchers.IO) {
            catching {
                val json = authedJson("GET", LibReservationProtocol.startTimesPath(seatId, date))
                LibParser.parseTimeOptions(json, "startTimes")
            }
        }

    /** 只读：必须传服务端 startTimes 返回的原生 id，不能由展示时间自行换算。 */
    suspend fun fetchEndTimesForSeat(
        seatId: String,
        date: String,
        startOptionId: String,
    ): Result<List<LibTimeOption>> = withContext(Dispatchers.IO) {
        catching {
            val json = authedJson(
                "GET",
                LibReservationProtocol.endTimesPath(seatId, date, startOptionId),
            )
            LibParser.parseTimeOptions(json, "endTimes")
        }
    }

    /** 只读：续约结束时间必须使用服务端 timeExtend 返回的原生 id。 */
    suspend fun fetchRenewOptions(reservationId: String): Result<List<LibTimeOption>> =
        withContext(Dispatchers.IO) {
            catching {
                val json = authedJson(
                    "GET",
                    LibReservationManagementProtocol.renewOptionsPath(reservationId),
                    mapOf("id" to reservationId),
                )
                LibParser.parseTimeOptions(json, "endTimes")
            }
        }

    /**
     * 用户最终确认后的唯一写入口。每次调用最多发送一次 POST，绝不重试或跟随重定向。
     * 会话过期只清除 token 并返回 SessionExpired，由界面要求用户重新确认。
     */
    suspend fun submitReservation(
        request: LibBookingRequest,
        prerequisites: LibBookingPrerequisites,
    ): LibSubmitOutcome =
        withContext(Dispatchers.IO) {
            if (prerequisites.captchaRequired) {
                return@withContext LibSubmitOutcome.NotSent("预约系统要求验证码，未发送预约请求")
            }
            val token = try {
                ensureToken(force = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@withContext LibSubmitOutcome.NotSent(
                    if (error is SessionExpiredException) "登录已过期，尚未提交预约"
                    else error.message?.takeIf { it.isNotBlank() } ?: "未能取得图书馆会话，尚未提交预约"
                )
            }
            bookingExecutor.submit(token, hmacKey(), request, prerequisites, authid = "")
        }

    /**
     * 最终确认后的管理写入口。只使用预检已经取得的 token；token 缺失直接不发送，
     * 发送后过期也绝不在本方法内重新登录或重放。
     */
    suspend fun submitManagement(request: LibManagementRequest): LibSubmitOutcome =
        withContext(Dispatchers.IO) {
            if (!LibReservationDeploymentPolicy.allows(request.operation)) {
                return@withContext LibSubmitOutcome.NotSent(
                    LibReservationDeploymentPolicy.unavailableMessage(request.operation)
                )
            }
            val savedToken = token()
            if (savedToken.isBlank()) {
                return@withContext LibSubmitOutcome.NotSent("登录已过期，未发送操作，请刷新后重新确认")
            }
            managementExecutor.execute(savedToken, hmacKey(), request)
        }

    /** 公告是公开接口，不需要 token；返回原始 HTML 文本 */
    suspend fun fetchAnnounce(): Result<String> = withContext(Dispatchers.IO) {
        catching {
            val req = Request.Builder()
                .url("$BASE/rest/v2/announce")
                .header("User-Agent", UA)
                .build()
            jsonClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("图书馆公告 HTTP " + resp.code)
                JSONObject(body).optJSONObject("data")?.optString("announce").orEmpty()
            }
        }
    }

    private fun extractLibToken(url: String): String? {
        if (!url.contains("seatlib.hpu.edu.cn") || url.contains("/remote/")) return null
        val idx = url.indexOf("token=")
        if (idx < 0) return null
        val value = url.substring(idx + 6).substringBefore('&').substringBefore('#')
        return value.takeIf { it.isNotBlank() }
    }

    private fun resolveUrl(base: String, loc: String): String {
        if (loc.startsWith("http://") || loc.startsWith("https://")) return loc
        return runCatching { URI(base).resolve(loc).toString() }.getOrElse { loc }
    }

    private fun hostOf(url: String): String = runCatching { URI(url).host }.getOrNull() ?: "?"

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        private const val BASE = "https://seatlib.hpu.edu.cn"
        private const val REDIRECT_URL = "https://seatlib.hpu.edu.cn/libseat/#/login"
        private const val PREFS = "hpu_lib"
        private const val UA = "Mozilla/5.0 (Linux; Android 14; 25113PN0EC) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private val FORM = "application/x-www-form-urlencoded".toMediaType()

        /** 退出登录/切换账号时清掉图书馆会话 */
        fun clearSession(ctx: Context) {
            ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().clear().apply()
        }
    }
}
