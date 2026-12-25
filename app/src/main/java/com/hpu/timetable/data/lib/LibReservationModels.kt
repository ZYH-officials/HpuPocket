package com.hpu.timetable.data.lib

import com.hpu.timetable.data.auth.ReloginCooldownException
import com.hpu.timetable.data.auth.SessionExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** 服务端返回的一个可选时段。id 是原生选项标识，提交时必须保持服务端原值。 */
data class LibTimeOption(
    val id: String,
    val label: String,
    /** 具体钟点换算出的当天分钟数；“现在”等非具体时刻为 null。 */
    val minutes: Int?,
) {
    /** freeBook 的表单值：使用服务端原生 id；“现在”统一为 -1，不能从展示钟点换算。 */
    val submissionValue: String?
        get() = when {
            label == "现在" || id.equals("now", ignoreCase = true) || id == "-1" -> "-1"
            id.isNotBlank() -> id
            else -> null
        }
    val selectableForStart: Boolean get() = submissionValue != null
    val selectableForSubmit: Boolean get() = submissionValue != null

    companion object {
        fun fromRaw(rawId: Any?, rawValue: Any?): LibTimeOption? {
            val id = rawScalar(rawId).trim()
            val raw = rawScalar(rawValue).trim()
            if (id.isBlank() && raw.isBlank()) return null
            val label = normalizeLabel(raw.ifBlank { id })
            val minutes = when {
                label == "现在" -> null
                else -> parseClockMinutes(label)
            }
            return LibTimeOption(id = id, label = label.ifBlank { id }, minutes = minutes)
        }

        fun normalizeLabel(value: String): String {
            val trimmed = value.trim().replace('：', ':')
            val minutes = parseClockMinutes(trimmed)
            if (minutes != null) {
                return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)
            }
            if (trimmed.lowercase(Locale.ROOT) in setOf("now", "current") ||
                trimmed in setOf("当前", "现在")
            ) {
                return "现在"
            }
            return trimmed
        }

        fun parseClockMinutes(value: String): Int? {
            val match = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(value.trim()) ?: return null
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: return null
            if (hour !in 0..23 || minute !in 0..59) return null
            return hour * 60 + minute
        }

        private fun rawScalar(value: Any?): String = when (value) {
            null -> ""
            is String -> value
            is Number, is Boolean -> value.toString()
            else -> ""
        }
    }
}

/**
 * 从纯 Map/List JSON 树中解析时段选项，生产端由 org.json 转成该结构，JVM 测试可用 Gson 解析真实 JSON。
 * 服务端把选项放在 data.startTimes / data.endTimes，且允许若干层对象包装。
 */
object LibTimeOptionsParser {
    fun parse(root: Any?, key: String): List<LibTimeOption> {
        val records = findOptionList(root, key, 0) ?: return emptyList()
        return records.asSequence().mapNotNull { item ->
            when (item) {
                is Map<*, *> -> {
                    val id = item["id"] ?: item["key"]
                    val label = item["value"] ?: item["label"] ?: item["name"] ?: item["text"]
                    LibTimeOption.fromRaw(id, label)
                }
                is String, is Number -> LibTimeOption.fromRaw(item, item)
                else -> null
            }
        }.distinctBy { it.id to it.label }.toList()
    }

    private fun findOptionList(node: Any?, key: String, depth: Int): List<*>? {
        if (node == null || depth > 6) return null
        if (node is Map<*, *>) {
            val direct = node[key]
            if (direct is List<*>) return direct
            if (direct is Map<*, *>) {
                val nested = findOptionList(direct, key, depth + 1)
                if (nested != null) return nested
            }
            for (value in node.values) {
                if (value is Map<*, *> || value is List<*>) {
                    val found = findOptionList(value, key, depth + 1)
                    if (found != null) return found
                }
            }
        } else if (node is List<*>) {
            for (item in node) {
                if (item is Map<*, *> || item is List<*>) {
                    val found = findOptionList(item, key, depth + 1)
                    if (found != null) return found
                }
            }
        }
        return null
    }

    private fun scalar(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> ""
    }
}

/** 最终确认时冻结的预约内容。提交只能使用该对象，后续界面状态变化不能改写它。 */
data class LibBookingRequest(
    val roomId: String,
    val roomName: String,
    val floor: Int,
    val date: String,
    val seatId: String,
    val seatNumber: String,
    val startOptionId: String,
    val startLabel: String,
    val startTimeValue: String,
    val endOptionId: String,
    val endLabel: String,
    val endTimeValue: String,
)

data class LibSettings(
    val captchaRequired: Boolean,
)

object LibSettingsParser {
    /** 当前 SPA 只有布尔 false 才不显示验证码；true、字符串、缺失值一律按需要验证处理。 */
    fun parse(data: Any?): LibSettings {
        val map = data as? Map<*, *> ?: error("图书馆设置缺少 data")
        if (!map.containsKey("isCaptchaOpen")) error("图书馆设置缺少 isCaptchaOpen")
        val raw = map["isCaptchaOpen"]
        return LibSettings(captchaRequired = raw != false)
    }
}

data class LibBookingPrerequisites(
    val captchaRequired: Boolean,
    val userId: String,
    val username: String,
)

data class LibBookingResponseFields(
    val code: String,
    val status: String?,
    val message: String,
)

fun interface LibBookingResponseParser {
    fun parse(body: String): LibBookingResponseFields?
}

sealed interface LibSubmitOutcome {
    data class Success(val message: String) : LibSubmitOutcome
    data class BusinessFailure(val message: String) : LibSubmitOutcome
    /** 写请求收到服务端明确的登录过期响应；绝不自动重发。 */
    data class SessionExpired(val message: String) : LibSubmitOutcome
    /** 请求尚未发出，例如写请求前获取会话失败。 */
    data class NotSent(val message: String) : LibSubmitOutcome
    /** 网络超时、取消、重定向或响应不明，不能断定成功或失败。 */
    data class Uncertain(val message: String) : LibSubmitOutcome
}

object LibReservationProtocol {
    const val FREE_BOOK_PATH = "/rest/v2/freeBook"

    fun startTimesPath(seatId: String, date: String): String =
        "/rest/v2/startTimesForSeat/" + encodeSegment(seatId) + "/" + encodeSegment(date)

    fun endTimesPath(seatId: String, date: String, startOptionId: String): String =
        "/rest/v2/endTimesForSeat/" + encodeSegment(seatId) + "/" + encodeSegment(date) +
            "/" + encodeSegment(startOptionId)

    fun bookingForm(
        request: LibBookingRequest,
        userId: String,
        username: String,
        authid: String,
    ): List<Pair<String, String>> = listOf(
        "startTime" to request.startTimeValue,
        "endTime" to request.endTimeValue,
        "seat" to request.seatId,
        "date" to request.date,
        "userId" to userId,
        "username" to username,
        "authid" to authid,
    )

    fun matchesFrozenStart(option: LibTimeOption, request: LibBookingRequest): Boolean =
        option.id == request.startOptionId &&
            LibTimeOption.normalizeLabel(option.label) == LibTimeOption.normalizeLabel(request.startLabel) &&
            option.submissionValue == request.startTimeValue

    fun matchesFrozenEnd(option: LibTimeOption, request: LibBookingRequest): Boolean =
        option.id == request.endOptionId &&
            LibTimeOption.normalizeLabel(option.label) == LibTimeOption.normalizeLabel(request.endLabel) &&
            option.submissionValue == request.endTimeValue

    fun classify(
        httpCode: Int,
        location: String?,
        body: String,
        fields: LibBookingResponseFields?,
    ): LibSubmitOutcome {
        val code = fields?.code?.trim().orEmpty()
        val status = fields?.status?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val message = fields?.message?.trim().orEmpty()

        if (code == "12") {
            return LibSubmitOutcome.SessionExpired(message.ifBlank { "登录已过期" })
        }
        if (httpCode in 300..399) {
            return LibSubmitOutcome.Uncertain(
                "服务器要求跳转，已停止跟随，提交结果不确定（HTTP $httpCode）"
            )
        }
        if (httpCode in 500..599 || httpCode == 408) {
            return LibSubmitOutcome.Uncertain("服务器响应异常（HTTP $httpCode），提交结果不确定")
        }
        if (httpCode !in 200..299) {
            if (httpCode in 400..499) {
                return LibSubmitOutcome.BusinessFailure(
                    message.ifBlank { "预约请求被拒绝（HTTP $httpCode）" }
                )
            }
            return LibSubmitOutcome.Uncertain("服务器响应异常（HTTP $httpCode），提交结果不确定")
        }

        val explicitFailure = status in setOf("fail", "failure", "false") ||
            (code.isNotBlank() && code != "0")
        if (explicitFailure) {
            return LibSubmitOutcome.BusinessFailure(
                message.ifBlank { if (code.isNotBlank()) "预约失败（code $code）" else "预约失败" }
            )
        }
        val explicitSuccess = code == "0" || status in setOf("success", "true", "ok")
        if (explicitSuccess) {
            return LibSubmitOutcome.Success(message.ifBlank { "预约成功" })
        }

        return LibSubmitOutcome.Uncertain(
            message.ifBlank { "服务器已响应，但没有返回明确的预约结果" }
        )
    }

    fun isLoginResponse(location: String?, body: String): Boolean {
        val loc = location.orEmpty()
        if (loc.contains("uia.hpu.edu.cn/cas/login", ignoreCase = true) ||
            loc.contains("webvpn.hpu.edu.cn/login", ignoreCase = true) ||
            loc.contains("/remote/static/sso/login", ignoreCase = true)
        ) return true
        if (body.contains("uia.hpu.edu.cn/cas/login", ignoreCase = true)) return true
        return body.contains("统一身份认证") &&
            (body.contains("name=\"lt\"") || body.contains("name=\"execution\""))
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

/**
 * 单次写入传输：固定方法/路径/表单，严格禁用 OkHttp 连接失败重试与重定向跟随。
 * 它只执行一次 newCall(...).execute()，不会把提交包装进可重放的 SessionGate。
 */
class LibReservationHttpExecutor(
    private val baseUrl: HttpUrl,
    private val client: OkHttpClient,
    private val responseParser: LibBookingResponseParser,
    private val userAgent: String,
    private val onSessionExpired: () -> Unit = {},
) {
    suspend fun submit(
        token: String,
        hmacKey: String,
        request: LibBookingRequest,
        prerequisites: LibBookingPrerequisites,
        authid: String,
    ): LibSubmitOutcome = withContext(Dispatchers.IO) {
        val url = baseUrl.newBuilder()
            .encodedPath(LibReservationProtocol.FREE_BOOK_PATH)
            .addQueryParameter("token", token)
            .build()
        val form = FormBody.Builder().apply {
            LibReservationProtocol.bookingForm(
                request = request,
                userId = prerequisites.userId,
                username = prerequisites.username,
                authid = authid,
            ).forEach { (key, value) -> add(key, value) }
        }.build()
        val httpRequest = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .apply { LibSign.headers("POST", hmacKey).forEach { (key, value) -> header(key, value) } }
            .tag(OneShotRequestTag::class.java, OneShotRequestTag())
            .post(OneShotFormBody(form))
            .build()

        try {
            client.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val fields = try {
                    responseParser.parse(body)
                } catch (_: Exception) {
                    null
                }
                val outcome = LibReservationProtocol.classify(
                    httpCode = response.code,
                    location = response.header("Location"),
                    body = body,
                    fields = fields,
                )
                if (outcome is LibSubmitOutcome.SessionExpired) onSessionExpired()
                outcome
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            LibSubmitOutcome.Uncertain(
                "网络连接中断或超时，提交结果不确定" +
                    (error.message?.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "")
            )
        }
    }
}

/** FormBody 默认可重放；写请求用一次性包装阻止 OkHttp 对 503 等响应自动 follow-up。 */
internal class OneShotFormBody(private val delegate: FormBody) : RequestBody() {
    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun isOneShot(): Boolean = true

    override fun writeTo(sink: BufferedSink) {
        delegate.writeTo(sink)
    }
}

/** GET 写请求没有 body，用请求级标记与网络拦截器保证一次写入最多进行一次网络尝试。 */
internal class OneShotRequestTag {
    private val attempted = AtomicBoolean(false)

    fun claim(): Boolean = attempted.compareAndSet(false, true)
}

internal class OneShotAttemptInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val tag = chain.request().tag(OneShotRequestTag::class.java)
        if (tag != null && !tag.claim()) {
            throw IOException("重复的图书馆写请求已被阻止")
        }
        return chain.proceed(chain.request())
    }
}

enum class LibSubmissionGuardState { IN_FLIGHT, UNCERTAIN }

data class LibSubmissionGuard(
    val request: LibBookingRequest,
    val state: LibSubmissionGuardState,
    val recordedAt: Long,
    val message: String = "",
)

interface LibSubmissionStore {
    fun load(): LibSubmissionGuard?
    /** 返回是否确实落盘；写请求前返回 false 时必须终止提交。 */
    fun save(guard: LibSubmissionGuard): Boolean
    fun clear(): Boolean
}

/** 跨页面/旋转仍有效的进程内提交锁；进程重启后由持久化 journal 继续拦截。 */
object LibReservationSubmitGate {
    private val mutex = Mutex()

    fun tryAcquire(): Boolean = mutex.tryLock()

    fun release() {
        mutex.unlock()
    }
}

object LibSubmissionGuardCodec {
    private const val VERSION = "1"
    private const val FIELD_COUNT = 16

    fun encode(guard: LibSubmissionGuard): String {
        val r = guard.request
        return listOf(
            VERSION,
            guard.state.name,
            r.roomId,
            r.roomName,
            r.floor.toString(),
            r.date,
            r.seatId,
            r.seatNumber,
            r.startOptionId,
            r.startLabel,
            r.startTimeValue,
            r.endOptionId,
            r.endLabel,
            r.endTimeValue,
            guard.recordedAt.toString(),
            guard.message,
        ).joinToString("|") { encodePart(it) }
    }

    fun decode(raw: String?): LibSubmissionGuard? {
        if (raw.isNullOrBlank()) return null
        val parts = try {
            raw.split('|').map { decodePart(it) }
        } catch (_: Exception) {
            return null
        }
        if (parts.size != FIELD_COUNT || parts[0] != VERSION) return null
        return try {
            val state = LibSubmissionGuardState.valueOf(parts[1])
            val request = LibBookingRequest(
                roomId = parts[2],
                roomName = parts[3],
                floor = parts[4].toInt(),
                date = parts[5],
                seatId = parts[6],
                seatNumber = parts[7],
                startOptionId = parts[8],
                startLabel = parts[9],
                startTimeValue = parts[10],
                endOptionId = parts[11],
                endLabel = parts[12],
                endTimeValue = parts[13],
            )
            LibSubmissionGuard(
                request = request,
                state = state,
                recordedAt = parts[14].toLong(),
                message = parts[15],
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun encodePart(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun decodePart(value: String): String =
        URLDecoder.decode(value, "UTF-8")
}

data class LibReservationState(
    val roomId: String = "",
    val roomName: String = "",
    val floor: Int = 0,
    val date: String = "",
    val seat: LibSeat? = null,
    val startOptions: List<LibTimeOption> = emptyList(),
    val selectedStart: LibTimeOption? = null,
    val startLoading: Boolean = false,
    val startError: String? = null,
    val endOptions: List<LibTimeOption> = emptyList(),
    val selectedEnd: LibTimeOption? = null,
    val endLoading: Boolean = false,
    val endError: String? = null,
    val awaitingConfirmation: Boolean = false,
    val submitting: Boolean = false,
    val selectionMessage: String? = null,
    val guard: LibSubmissionGuard? = null,
    val lastOutcome: LibReservationOutcome? = null,
)

sealed interface LibReservationOutcome {
    data object AlreadySubmitting : LibReservationOutcome
    data class BlockedByGuard(val guard: LibSubmissionGuard) : LibReservationOutcome
    data class NotSubmitted(val message: String) : LibReservationOutcome
    data class Submitted(val message: String) : LibReservationOutcome
    data class BusinessFailure(val message: String) : LibReservationOutcome
    data class NeedsReconfirm(val message: String) : LibReservationOutcome
    data class CaptchaRequired(val message: String) : LibReservationOutcome
    data class Uncertain(val message: String) : LibReservationOutcome
}

interface LibReservationGateway {
    suspend fun fetchStartTimes(seatId: String, date: String): Result<List<LibTimeOption>>
    suspend fun fetchEndTimes(seatId: String, date: String, startOptionId: String): Result<List<LibTimeOption>>
    suspend fun fetchBookingPrerequisites(): Result<LibBookingPrerequisites>
    suspend fun submit(
        request: LibBookingRequest,
        prerequisites: LibBookingPrerequisites,
        authid: String,
    ): LibSubmitOutcome
}

/**
 * 预约页面状态机。选座、选开始时间、选结束时间都只读；只有 confirm() 会在重新核验后提交一次。
 * 所有异步结果都带代次，切座/切开始时间后旧结果不能回填。
 */
class LibReservationController(
    private val gateway: LibReservationGateway,
    private val store: LibSubmissionStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    var onStateChanged: ((LibReservationState) -> Unit)? = null

    var state: LibReservationState = LibReservationState(guard = store.load())
        private set

    private var startGeneration = 0L
    private var endGeneration = 0L
    private var frozenRequest: LibBookingRequest? = null

    suspend fun selectSeat(
        seat: LibSeat,
        roomId: String,
        roomName: String,
        floor: Int,
        date: String,
    ) {
        if (state.submitting) return
        val startGen = ++startGeneration
        val endGen = ++endGeneration
        frozenRequest = null
        val localBlocked = seat.local
        publish {
            it.copy(
                roomId = roomId,
                roomName = roomName,
                floor = floor,
                date = date,
                seat = seat,
                startOptions = emptyList(),
                selectedStart = null,
                startLoading = !localBlocked && seat.id.isNotBlank(),
                startError = when {
                    localBlocked -> "该座位仅限馆内触屏机预约，不能在线提交"
                    seat.id.isBlank() -> "该座位缺少服务端标识"
                    else -> null
                },
                endOptions = emptyList(),
                selectedEnd = null,
                endLoading = false,
                endError = null,
                awaitingConfirmation = false,
                selectionMessage = null,
                lastOutcome = null,
            )
        }
        if (localBlocked || seat.id.isBlank()) return

        val result = gateway.fetchStartTimes(seat.id, date)
        if (startGen != startGeneration || endGen != endGeneration ||
            state.seat?.id != seat.id || state.date != date
        ) return
        result.fold(
            onSuccess = { options ->
                publish { it.copy(startOptions = options, startLoading = false, startError = null) }
            },
            onFailure = { error ->
                publish { it.copy(startOptions = emptyList(), startLoading = false, startError = describeError(error)) }
            },
        )
    }

    suspend fun retryStartTimes() {
        val seat = state.seat ?: return
        if (state.submitting) return
        selectSeat(seat, state.roomId, state.roomName, state.floor, state.date)
    }

    suspend fun chooseStart(option: LibTimeOption) {
        if (state.submitting) return
        if (state.startOptions.none { it.id == option.id && it.label == option.label }) return
        val seat = state.seat ?: return
        val endGen = ++endGeneration
        frozenRequest = null
        publish {
            it.copy(
                selectedStart = option,
                endOptions = emptyList(),
                selectedEnd = null,
                endLoading = option.id.isNotBlank(),
                endError = if (option.id.isBlank()) "该开始时间缺少服务端选项 ID" else null,
                awaitingConfirmation = false,
                selectionMessage = null,
                lastOutcome = null,
            )
        }
        if (option.id.isBlank()) return

        val result = gateway.fetchEndTimes(seat.id, state.date, option.id)
        if (endGen != endGeneration || state.selectedStart?.id != option.id || state.seat?.id != seat.id) return
        result.fold(
            onSuccess = { options ->
                publish { it.copy(endOptions = options, endLoading = false, endError = null) }
            },
            onFailure = { error ->
                publish { it.copy(endOptions = emptyList(), endLoading = false, endError = describeError(error)) }
            },
        )
    }

    suspend fun retryEndTimes() {
        val start = state.selectedStart ?: return
        val seat = state.seat ?: return
        if (state.submitting || start.id.isBlank()) return
        val endGen = ++endGeneration
        frozenRequest = null
        publish {
            it.copy(
                endOptions = emptyList(),
                selectedEnd = null,
                endLoading = true,
                endError = null,
                awaitingConfirmation = false,
                selectionMessage = null,
            )
        }
        val result = gateway.fetchEndTimes(seat.id, state.date, start.id)
        if (endGen != endGeneration || state.selectedStart?.id != start.id || state.seat?.id != seat.id) return
        result.fold(
            onSuccess = { options ->
                publish { it.copy(endOptions = options, endLoading = false, endError = null) }
            },
            onFailure = { error ->
                publish { it.copy(endOptions = emptyList(), endLoading = false, endError = describeError(error)) }
            },
        )
    }

    fun chooseEnd(option: LibTimeOption) {
        if (state.submitting) return
        if (state.endOptions.none { it.id == option.id && it.label == option.label }) return
        publish {
            it.copy(
                selectedEnd = option,
                awaitingConfirmation = false,
                selectionMessage = null,
                lastOutcome = null,
            )
        }
    }

    /** 只冻结并进入最终确认页，不发送任何提交请求。 */
    fun beginConfirmation(): String? {
        if (state.submitting) return "正在提交，请稍候"
        val guard = store.load() ?: state.guard
        if (guard != null) {
            val message = "上次预约结果待核验，请先查询我的预约并手动解除拦截"
            publish { it.copy(guard = guard, selectionMessage = message) }
            return message
        }
        val request = buildFrozenRequest()
        if (request == null) return state.selectionMessage ?: "请先选择有效的开始和结束时间"
        frozenRequest = request
        publish { it.copy(awaitingConfirmation = true, selectionMessage = null, lastOutcome = null) }
        return null
    }

    fun returnToSelection() {
        if (state.submitting) return
        frozenRequest = null
        publish { it.copy(awaitingConfirmation = false, selectionMessage = null) }
    }

    fun dismissSelection() {
        if (state.submitting) return
        startGeneration++
        endGeneration++
        frozenRequest = null
        publish {
            it.copy(
                roomId = "",
                roomName = "",
                floor = 0,
                date = "",
                seat = null,
                startOptions = emptyList(),
                selectedStart = null,
                startLoading = false,
                startError = null,
                endOptions = emptyList(),
                selectedEnd = null,
                endLoading = false,
                endError = null,
                awaitingConfirmation = false,
                selectionMessage = null,
                lastOutcome = null,
            )
        }
    }

    fun clearOutcome() {
        publish { it.copy(lastOutcome = null) }
    }

    /** 只有用户查看“我的预约”后明确操作才能解除持久化拦截。 */
    fun acknowledgeUncertainGuard() {
        if (state.submitting) return
        if (!store.clear()) {
            publish { it.copy(selectionMessage = "无法清除提交拦截记录，请稍后重试") }
            return
        }
        publish { it.copy(guard = null) }
    }

    /** 最终确认：先把冻结内容重新读取核验，再一次性提交；不重试。 */
    suspend fun confirm(): LibReservationOutcome {
        if (state.submitting) return LibReservationOutcome.AlreadySubmitting
        if (!LibReservationSubmitGate.tryAcquire()) return LibReservationOutcome.AlreadySubmitting
        try {
            val guard = store.load() ?: state.guard
            if (guard != null) {
                val outcome = LibReservationOutcome.BlockedByGuard(guard)
                publish { it.copy(guard = guard, lastOutcome = outcome) }
                return outcome
            }
            val request = frozenRequest
            if (!state.awaitingConfirmation || request == null) {
                val result = LibReservationOutcome.NotSubmitted("请先核对预约信息并完成最终确认")
                publish { it.copy(selectionMessage = "请先核对预约信息并完成最终确认") }
                return result
            }

            publish { it.copy(submitting = true, selectionMessage = null, lastOutcome = null) }
            try {
                val startResult = gateway.fetchStartTimes(request.seatId, request.date)
                val starts = startResult.getOrElse { error ->
                    val result = LibReservationOutcome.NotSubmitted("发送前校验开始时间失败，未提交预约：" + describeError(error))
                    finishOutcome(result, null)
                    return result
                }
                val nativeStart = starts.firstOrNull { LibReservationProtocol.matchesFrozenStart(it, request) }
                if (nativeStart == null) {
                    val result = LibReservationOutcome.NotSubmitted("所选开始时段已不可用，未提交预约")
                    finishOutcome(result, null)
                    return result
                }

                val endResult = gateway.fetchEndTimes(request.seatId, request.date, nativeStart.id)
                val ends = endResult.getOrElse { error ->
                    val result = LibReservationOutcome.NotSubmitted("发送前校验结束时间失败，未提交预约：" + describeError(error))
                    finishOutcome(result, null)
                    return result
                }
                val nativeEnd = ends.firstOrNull { LibReservationProtocol.matchesFrozenEnd(it, request) }
                val concreteOrderInvalid = if (nativeEnd == null) false else {
                    val startMinutes = nativeStart.minutes
                    val endMinutes = nativeEnd.minutes
                    nativeStart.submissionValue != "-1" && startMinutes != null &&
                        endMinutes != null && endMinutes <= startMinutes
                }
                if (nativeEnd == null || nativeEnd.submissionValue == null ||
                    nativeEnd.submissionValue == "-1" || concreteOrderInvalid
                ) {
                    val result = LibReservationOutcome.NotSubmitted("所选结束时段已不可用，未提交预约")
                    finishOutcome(result, null)
                    return result
                }

                val prerequisites = gateway.fetchBookingPrerequisites().getOrElse { error ->
                    val result = LibReservationOutcome.NotSubmitted(
                        "发送前读取预约设置或用户信息失败，未提交预约：" + describeError(error)
                    )
                    finishOutcome(result, null)
                    return result
                }
                if (prerequisites.captchaRequired) {
                    val result = LibReservationOutcome.CaptchaRequired(
                        "预约系统当前启用了验证码，应用内未实现验证码处理，已停止自动提交。" +
                            "请打开学校图书馆官网完成人工验证和预约。"
                    )
                    finishOutcome(result, null)
                    return result
                }
                if (prerequisites.userId.isBlank() || prerequisites.username.isBlank()) {
                    val result = LibReservationOutcome.NotSubmitted("用户信息不完整，未提交预约")
                    finishOutcome(result, null)
                    return result
                }

                // 先持久化 in-flight，再发出唯一一次写请求；进程意外退出时重开仍会被拦截。
                val inFlightGuard = LibSubmissionGuard(
                    request = request,
                    state = LibSubmissionGuardState.IN_FLIGHT,
                    recordedAt = clock(),
                    message = "预约请求已发出，结果待核验",
                )
                if (!store.save(inFlightGuard)) {
                    val result = LibReservationOutcome.NotSubmitted("无法保存提交保护记录，未发送预约请求")
                    finishOutcome(result, null, persist = false)
                    return result
                }
                publish { it.copy(guard = inFlightGuard) }

                val submitOutcome = try {
                    gateway.submit(request, prerequisites, authid = "")
                } catch (cancelled: CancellationException) {
                    val uncertain = LibSubmissionGuard(
                        request = request,
                        state = LibSubmissionGuardState.UNCERTAIN,
                        recordedAt = clock(),
                        message = "提交被取消，结果不确定",
                    )
                    store.save(uncertain)
                    publish { it.copy(submitting = false, guard = uncertain) }
                    throw cancelled
                } catch (error: Exception) {
                    val uncertain = LibSubmissionGuard(
                        request = request,
                        state = LibSubmissionGuardState.UNCERTAIN,
                        recordedAt = clock(),
                        message = "提交异常，结果不确定：" + describeError(error),
                    )
                    val result = LibReservationOutcome.Uncertain(uncertain.message)
                    finishOutcome(result, uncertain)
                    return result
                }

                return when (submitOutcome) {
                    is LibSubmitOutcome.Success -> {
                        finishOutcome(LibReservationOutcome.Submitted(submitOutcome.message), null)
                        state.lastOutcome ?: LibReservationOutcome.Submitted(submitOutcome.message)
                    }
                    is LibSubmitOutcome.BusinessFailure -> {
                        finishOutcome(LibReservationOutcome.BusinessFailure(submitOutcome.message), null)
                        state.lastOutcome ?: LibReservationOutcome.BusinessFailure(submitOutcome.message)
                    }
                    is LibSubmitOutcome.NotSent -> {
                        finishOutcome(LibReservationOutcome.NotSubmitted(submitOutcome.message), null)
                        state.lastOutcome ?: LibReservationOutcome.NotSubmitted(submitOutcome.message)
                    }
                    is LibSubmitOutcome.SessionExpired -> {
                        val message = submitOutcome.message.ifBlank { "登录已过期" } +
                            "；本次未自动重试，请刷新登录后重新选择并确认"
                        finishOutcome(LibReservationOutcome.NeedsReconfirm(message), null)
                        state.lastOutcome ?: LibReservationOutcome.NeedsReconfirm(message)
                    }
                    is LibSubmitOutcome.Uncertain -> {
                        val uncertain = LibSubmissionGuard(
                            request = request,
                            state = LibSubmissionGuardState.UNCERTAIN,
                            recordedAt = clock(),
                            message = submitOutcome.message,
                        )
                        finishOutcome(LibReservationOutcome.Uncertain(submitOutcome.message), uncertain)
                        state.lastOutcome ?: LibReservationOutcome.Uncertain(submitOutcome.message)
                    }
                }
            } finally {
                if (state.submitting) publish { it.copy(submitting = false) }
            }
        } finally {
            LibReservationSubmitGate.release()
        }
    }

    private fun finishOutcome(
        outcome: LibReservationOutcome,
        guard: LibSubmissionGuard?,
        persist: Boolean = true,
    ) {
        if (persist) {
            if (guard == null) store.clear() else store.save(guard)
        }
        frozenRequest = null
        publish {
            it.copy(
                roomId = "",
                roomName = "",
                floor = 0,
                date = "",
                seat = null,
                startOptions = emptyList(),
                selectedStart = null,
                startLoading = false,
                startError = null,
                endOptions = emptyList(),
                selectedEnd = null,
                endLoading = false,
                endError = null,
                awaitingConfirmation = false,
                submitting = false,
                selectionMessage = null,
                guard = guard,
                lastOutcome = outcome,
            )
        }
    }

    private fun buildFrozenRequest(): LibBookingRequest? {
        val seat = state.seat
        val start = state.selectedStart
        val end = state.selectedEnd
        val startValue = start?.submissionValue
        val endValue = end?.submissionValue
        val startMinutes = start?.minutes
        val endMinutes = end?.minutes
        val message = when {
            seat == null || seat.id.isBlank() -> "请选择有效座位"
            seat.local -> "该座位仅限馆内触屏机预约，不能在线提交"
            !seat.available -> "该座位当前不可预约"
            state.roomId.isBlank() || state.date.isBlank() -> "阅览室或日期缺失"
            start == null || start.id.isBlank() -> "请选择开始时间"
            startValue == null -> "所选开始时间缺少服务端原生值"
            end == null -> "请选择结束时间"
            end.id.isBlank() || endValue == null -> "所选结束时间缺少服务端原生值"
            endValue == "-1" -> "结束时间不能选择“现在”"
            startValue != "-1" && startMinutes != null && endMinutes != null &&
                endMinutes <= startMinutes -> "结束时间必须晚于开始时间"
            else -> null
        }
        if (message != null) {
            publish { it.copy(selectionMessage = message) }
            return null
        }
        return LibBookingRequest(
            roomId = state.roomId,
            roomName = state.roomName,
            floor = state.floor,
            date = state.date,
            seatId = seat!!.id,
            seatNumber = seat.number,
            startOptionId = start!!.id,
            startLabel = start.label,
            startTimeValue = startValue!!,
            endOptionId = end!!.id,
            endLabel = end.label,
            endTimeValue = endValue!!,
        )
    }

    private fun publish(transform: (LibReservationState) -> LibReservationState) {
        state = transform(state)
        onStateChanged?.invoke(state)
    }

    private fun describeError(error: Throwable): String = when (error) {
        is SessionExpiredException -> "登录已过期，请刷新后重试"
        is ReloginCooldownException -> "刚重登过，" + error.waitSeconds + " 秒后再试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "读取失败"
    }
}
