package com.hpu.timetable.data.lib

import com.hpu.timetable.data.auth.ReloginCooldownException
import com.hpu.timetable.data.auth.SessionExpiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

enum class LibManagementOperation(val title: String) {
    CANCEL("取消预约"),
    LEAVE("暂离"),
    RETURN("返回场馆"),
    END("结束使用"),
    RENEW("续约");

    fun supports(status: String): Boolean =
        LibReservationDeploymentPolicy.allows(this) && when (this) {
            CANCEL -> status.normalizedLibStatus() == "RESERVE"
            LEAVE -> status.normalizedLibStatus() == "CHECK_IN"
            RETURN -> status.normalizedLibStatus() == "AWAY"
            END -> status.normalizedLibStatus() in setOf("CHECK_IN", "AWAY")
            RENEW -> status.normalizedLibStatus() == "CHECK_IN"
        }

    fun succeededMessage(): String = when (this) {
        CANCEL -> "预约已取消"
        LEAVE -> "已暂离"
        RETURN -> "已返回场馆"
        END -> "已结束使用"
        RENEW -> "续约成功"
    }
}

/**
 * 当前官网部署能力快照。
 *
 * 来源：seatlib.hpu.edu.cn/libseat/static/baseUrl.js 当前公开静态配置
 * AWAYBACK=false、CONTINUESEAT=false。它们控制首页入口是否显示：
 * - AWAYBACK=false：隐藏 CHECK_IN 状态的“暂离”入口；
 * - CONTINUESEAT=false：隐藏 CHECK_IN 状态的“续约”入口。
 * “返回”入口在 SPA 中仅按 status=AWAY 显示，不乘以 AWAYBACK，因此保留。
 *
 * 这些开关说明当前官网界面未开放对应入口，不代表服务端一定拒绝该协议请求。
 * 当前部署下不让界面、控制器或 LibClient 发起暂离/续约写入。
 */
object LibReservationDeploymentPolicy {
    private const val AWAYBACK_ENABLED = false
    private const val CONTINUESEAT_ENABLED = false

    fun allows(operation: LibManagementOperation): Boolean = when (operation) {
        LibManagementOperation.CANCEL,
        LibManagementOperation.RETURN,
        LibManagementOperation.END -> true
        LibManagementOperation.LEAVE -> AWAYBACK_ENABLED
        LibManagementOperation.RENEW -> CONTINUESEAT_ENABLED
    }

    fun unavailableMessage(operation: LibManagementOperation): String = when (operation) {
        LibManagementOperation.LEAVE -> "当前图书馆官网部署未开放暂离入口，未发送操作"
        LibManagementOperation.RENEW -> "当前图书馆官网部署未开放续约入口，未发送操作"
        else -> "当前图书馆官网部署未开放" + operation.title + "入口，未发送操作"
    }
}

object LibReservationManagementProtocol {
    fun supportedOperations(status: String): List<LibManagementOperation> =
        (when (status.normalizedLibStatus()) {
            "RESERVE" -> listOf(LibManagementOperation.CANCEL)
            "CHECK_IN" -> listOf(
                LibManagementOperation.LEAVE,
                LibManagementOperation.RENEW,
                LibManagementOperation.END,
            )
            "AWAY" -> listOf(
                LibManagementOperation.RETURN,
                LibManagementOperation.END,
            )
            else -> emptyList()
        }).filter { LibReservationDeploymentPolicy.allows(it) }

    fun renewOptionsPath(reservationId: String): String =
        "/rest/v2/timeExtend/" + encodeSegment(reservationId)

    fun writeUrl(
        baseUrl: HttpUrl,
        token: String,
        request: LibManagementRequest,
    ): HttpUrl {
        val builder = if (request.operation == LibManagementOperation.RENEW) {
            baseUrl.newBuilder()
                .encodedPath("/rest/v2/extend/")
                .addQueryParameter("token", token)
                .addQueryParameter("endTime", request.renewEndOptionId)
        } else {
            baseUrl.newBuilder()
                .addPathSegment("rest")
                .addPathSegment("v2")
                .apply {
                    when (request.operation) {
                        LibManagementOperation.CANCEL -> addPathSegment("cancel")
                        LibManagementOperation.LEAVE -> addPathSegment("leave")
                        LibManagementOperation.RETURN -> addPathSegment("checkIn")
                        LibManagementOperation.END -> addPathSegment("stop")
                        LibManagementOperation.RENEW -> Unit
                    }
                }
                .addPathSegment(request.reservationId)
                .addQueryParameter("token", token)
                .apply {
                    // 当前 SPA 在路径之外也把原对象 id 作为查询参数传给除 stop 外的接口。
                    if (request.operation != LibManagementOperation.END) {
                        addQueryParameter("id", request.reservationId)
                    }
                }
        }
        return builder.build()
    }

    fun classify(
        operation: LibManagementOperation,
        httpCode: Int,
        location: String?,
        fields: LibBookingResponseFields?,
    ): LibSubmitOutcome {
        val code = fields?.code?.trim().orEmpty()
        val status = fields?.status?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val message = fields?.message?.trim().orEmpty()

        if (code == "12" || httpCode == 401) {
            return LibSubmitOutcome.SessionExpired(message.ifBlank { "登录已过期" })
        }
        if (httpCode in 300..399 || location?.contains("login", true) == true) {
            return LibSubmitOutcome.Uncertain(
                "服务器要求跳转，已停止跟随，操作结果不确定（HTTP $httpCode）"
            )
        }
        if (httpCode in 500..599 || httpCode == 408) {
            return LibSubmitOutcome.Uncertain("服务器响应异常（HTTP $httpCode），操作结果不确定")
        }
        if (httpCode !in 200..299) {
            if (httpCode in 400..499) {
                return LibSubmitOutcome.BusinessFailure(
                    message.ifBlank { operation.title + "请求被拒绝（HTTP $httpCode）" }
                )
            }
            return LibSubmitOutcome.Uncertain("服务器响应异常（HTTP $httpCode），操作结果不确定")
        }

        val explicitFailure = status in setOf("fail", "failure", "false") ||
            (code.isNotBlank() && code != "0")
        if (explicitFailure) {
            return LibSubmitOutcome.BusinessFailure(
                message.ifBlank {
                    if (code.isNotBlank()) operation.title + "失败（code " + code + "）"
                    else operation.title + "失败"
                }
            )
        }
        val explicitSuccess = code == "0" || status in setOf("success", "true", "ok")
        if (explicitSuccess) {
            return LibSubmitOutcome.Success(message.ifBlank { operation.succeededMessage() })
        }
        return LibSubmitOutcome.Uncertain(
            message.ifBlank { "服务器已响应，但没有返回明确的" + operation.title + "结果" }
        )
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

data class LibManagementRequest(
    val operation: LibManagementOperation,
    val reservationId: String,
    val date: String,
    val begin: String,
    val end: String,
    val location: String,
    val seatNumber: String,
    val expectedStatus: String,
    val renewEndOptionId: String = "",
    val renewEndLabel: String = "",
)

enum class LibManagementGuardState { IN_FLIGHT, UNCERTAIN }

data class LibManagementGuard(
    val request: LibManagementRequest,
    val state: LibManagementGuardState,
    val recordedAt: Long,
    val message: String = "",
)

interface LibManagementStore {
    fun load(): LibManagementGuard?
    fun save(guard: LibManagementGuard): Boolean
    fun clear(): Boolean
}

object LibManagementGuardCodec {
    private const val VERSION = "1"
    private const val FIELD_COUNT = 14

    fun encode(guard: LibManagementGuard): String {
        val r = guard.request
        return listOf(
            VERSION,
            guard.state.name,
            r.operation.name,
            r.reservationId,
            r.date,
            r.begin,
            r.end,
            r.location,
            r.seatNumber,
            r.expectedStatus,
            r.renewEndOptionId,
            r.renewEndLabel,
            guard.recordedAt.toString(),
            guard.message,
        ).joinToString("|") { encodePart(it) }
    }

    fun decode(raw: String?): LibManagementGuard? {
        if (raw.isNullOrBlank()) return null
        val parts = try {
            raw.split('|').map { decodePart(it) }
        } catch (_: Exception) {
            return null
        }
        if (parts.size != FIELD_COUNT || parts[0] != VERSION) return null
        return try {
            LibManagementGuard(
                request = LibManagementRequest(
                    operation = LibManagementOperation.valueOf(parts[2]),
                    reservationId = parts[3],
                    date = parts[4],
                    begin = parts[5],
                    end = parts[6],
                    location = parts[7],
                    seatNumber = parts[8],
                    expectedStatus = parts[9],
                    renewEndOptionId = parts[10],
                    renewEndLabel = parts[11],
                ),
                state = LibManagementGuardState.valueOf(parts[1]),
                recordedAt = parts[12].toLong(),
                message = parts[13],
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun encodePart(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun decodePart(value: String): String = URLDecoder.decode(value, "UTF-8")
}

data class LibManagementSelection(
    val reservation: LibReservation,
    val operation: LibManagementOperation,
    val renewOptions: List<LibTimeOption> = emptyList(),
    val loadingRenewOptions: Boolean = false,
    val renewOptionsError: String? = null,
    val selectedRenewOption: LibTimeOption? = null,
)

data class LibManagementState(
    val selection: LibManagementSelection? = null,
    val awaitingConfirmation: Boolean = false,
    val submitting: Boolean = false,
    val guard: LibManagementGuard? = null,
    val lastOutcome: LibManagementOutcome? = null,
)

sealed interface LibManagementOutcome {
    data object AlreadySubmitting : LibManagementOutcome
    data class BlockedByGuard(val guard: LibManagementGuard) : LibManagementOutcome
    data class NotSent(val operation: LibManagementOperation?, val message: String) : LibManagementOutcome
    data class Succeeded(val operation: LibManagementOperation, val message: String) : LibManagementOutcome
    data class BusinessFailure(val operation: LibManagementOperation, val message: String) : LibManagementOutcome
    data class NeedsReconfirm(val operation: LibManagementOperation, val message: String) : LibManagementOutcome
    data class Uncertain(val operation: LibManagementOperation, val message: String) : LibManagementOutcome
}

interface LibReservationManagementGateway {
    suspend fun fetchCurrentReservations(): Result<List<LibReservation>>
    suspend fun fetchRenewOptions(reservationId: String): Result<List<LibTimeOption>>
    suspend fun execute(request: LibManagementRequest): LibSubmitOutcome
}

class LibManagementHttpExecutor(
    private val baseUrl: HttpUrl,
    private val client: OkHttpClient,
    private val responseParser: LibBookingResponseParser,
    private val userAgent: String,
    private val onSessionExpired: () -> Unit = {},
) {
    suspend fun execute(
        token: String,
        hmacKey: String,
        request: LibManagementRequest,
    ): LibSubmitOutcome = withContext(Dispatchers.IO) {
        val method = if (request.operation == LibManagementOperation.RENEW) "POST" else "GET"
        val url = LibReservationManagementProtocol.writeUrl(baseUrl, token, request)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            .apply { LibSign.headers(method, hmacKey).forEach { (key, value) -> header(key, value) } }
            .tag(OneShotRequestTag::class.java, OneShotRequestTag())
        if (method == "POST") {
            builder.post(OneShotFormBody(FormBody.Builder().build()))
        } else {
            builder.get()
        }

        try {
            client.newCall(builder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                val fields = try {
                    responseParser.parse(body)
                } catch (_: Exception) {
                    null
                }
                val outcome = LibReservationManagementProtocol.classify(
                    operation = request.operation,
                    httpCode = response.code,
                    location = response.header("Location"),
                    fields = fields,
                )
                if (outcome is LibSubmitOutcome.SessionExpired) onSessionExpired()
                outcome
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            LibSubmitOutcome.Uncertain("网络连接中断或超时，操作结果不确定")
        }
    }
}

class LibReservationManagementController(
    private val gateway: LibReservationManagementGateway,
    private val store: LibManagementStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    var onStateChanged: ((LibManagementState) -> Unit)? = null

    var state: LibManagementState = LibManagementState(guard = store.load())
        private set

    private var generation = 0L

    /** 只读取续约选项；非续约仅冻结目标并等待用户最终确认，不发送写请求。 */
    suspend fun begin(reservation: LibReservation, operation: LibManagementOperation) {
        if (state.submitting) return
        val guard = store.load() ?: state.guard
        if (guard != null) {
            publish { it.copy(lastOutcome = LibManagementOutcome.BlockedByGuard(guard)) }
            return
        }
        if (!LibReservationDeploymentPolicy.allows(operation)) {
            publish {
                it.copy(
                    lastOutcome = LibManagementOutcome.NotSent(
                        operation,
                        LibReservationDeploymentPolicy.unavailableMessage(operation),
                    )
                )
            }
            return
        }
        if (reservation.id.isBlank() || !operation.supports(reservation.status)) {
            publish {
                it.copy(
                    lastOutcome = LibManagementOutcome.NotSent(
                        operation,
                        "当前预约状态不支持该操作，请先刷新我的预约",
                    )
                )
            }
            return
        }

        val currentGeneration = ++generation
        val selection = LibManagementSelection(
            reservation = reservation,
            operation = operation,
            loadingRenewOptions = operation == LibManagementOperation.RENEW,
        )
        publish {
            it.copy(
                selection = selection,
                awaitingConfirmation = operation != LibManagementOperation.RENEW,
                lastOutcome = null,
            )
        }
        if (operation != LibManagementOperation.RENEW) return

        val result = gateway.fetchRenewOptions(reservation.id)
        if (currentGeneration != generation ||
            state.selection?.reservation?.id != reservation.id ||
            state.selection?.operation != LibManagementOperation.RENEW
        ) return
        result.fold(
            onSuccess = { rawOptions ->
                val options = rawOptions.filter {
                    it.id.isNotBlank() && it.submissionValue != "-1" && it.label != "现在"
                }.distinctBy { it.id to it.label }
                publish {
                    it.copy(
                        selection = it.selection?.copy(
                            renewOptions = options,
                            loadingRenewOptions = false,
                            renewOptionsError = if (options.isEmpty()) "服务端暂无可续约时间" else null,
                        ),
                    )
                }
            },
            onFailure = { error ->
                publish {
                    it.copy(
                        selection = it.selection?.copy(
                            renewOptions = emptyList(),
                            loadingRenewOptions = false,
                            renewOptionsError = describeError(error),
                        ),
                    )
                }
            },
        )
    }

    suspend fun retryRenewOptions() {
        val selection = state.selection ?: return
        if (selection.operation != LibManagementOperation.RENEW) return
        begin(selection.reservation, LibManagementOperation.RENEW)
    }

    fun chooseRenewOption(option: LibTimeOption) {
        if (state.submitting) return
        val selection = state.selection ?: return
        if (selection.operation != LibManagementOperation.RENEW) return
        if (selection.renewOptions.none { it.id == option.id && it.label == option.label }) return
        publish {
            it.copy(
                selection = selection.copy(selectedRenewOption = option),
                awaitingConfirmation = true,
                lastOutcome = null,
            )
        }
    }

    fun returnToSelection() {
        if (state.submitting) return
        val selection = state.selection ?: return
        if (selection.operation == LibManagementOperation.RENEW &&
            selection.selectedRenewOption != null
        ) {
            publish {
                it.copy(
                    selection = selection.copy(selectedRenewOption = null),
                    awaitingConfirmation = false,
                )
            }
        } else {
            dismiss()
        }
    }

    fun dismiss() {
        if (state.submitting) return
        generation++
        publish { it.copy(selection = null, awaitingConfirmation = false) }
    }

    fun clearOutcome() {
        publish { it.copy(lastOutcome = null) }
    }

    fun acknowledgeGuard(): Boolean {
        if (state.submitting) return false
        if (!store.clear()) return false
        publish { it.copy(guard = null) }
        return true
    }

    /** 最终确认：先只读核验当前预约与续约选项，再持久化日志并严格单次发送。 */
    suspend fun confirm(): LibManagementOutcome {
        if (state.submitting) return LibManagementOutcome.AlreadySubmitting
        if (!LibReservationSubmitGate.tryAcquire()) return LibManagementOutcome.AlreadySubmitting
        try {
            val guard = store.load() ?: state.guard
            if (guard != null) {
                val outcome = LibManagementOutcome.BlockedByGuard(guard)
                publish { it.copy(guard = guard, lastOutcome = outcome) }
                return outcome
            }
            val selection = state.selection
            if (!state.awaitingConfirmation || selection == null) {
                val outcome = LibManagementOutcome.NotSent(null, "请先核对操作对象并完成最终确认")
                publish { it.copy(lastOutcome = outcome) }
                return outcome
            }

            val operation = selection.operation
            val snapshot = selection.reservation
            if (!LibReservationDeploymentPolicy.allows(operation)) {
                return finish(
                    LibManagementOutcome.NotSent(
                        operation,
                        LibReservationDeploymentPolicy.unavailableMessage(operation),
                    ),
                    guard = null,
                )
            }
            publish { it.copy(submitting = true, lastOutcome = null) }
            try {
                val current = gateway.fetchCurrentReservations().getOrElse { error ->
                    return finish(
                        LibManagementOutcome.NotSent(
                            operation,
                            "发送前核验预约失败，未提交操作：" + describeError(error),
                        ),
                        guard = null,
                    )
                }
                val fresh = current.firstOrNull { it.id == snapshot.id }
                if (fresh == null) {
                    return finish(
                        LibManagementOutcome.NotSent(operation, "该预约已不存在或已结束，未提交操作"),
                        guard = null,
                    )
                }
                if (!operation.supports(fresh.status)) {
                    return finish(
                        LibManagementOutcome.NotSent(operation, "预约状态已变化，未提交操作"),
                        guard = null,
                    )
                }
                if (!sameTarget(snapshot, fresh)) {
                    return finish(
                        LibManagementOutcome.NotSent(operation, "预约信息已变化，未提交操作"),
                        guard = null,
                    )
                }

                var renewOption: LibTimeOption? = null
                if (operation == LibManagementOperation.RENEW) {
                    val selected = selection.selectedRenewOption
                    if (selected == null || selected.id.isBlank()) {
                        return finish(
                            LibManagementOutcome.NotSent(operation, "请先选择服务端提供的续约时间"),
                            guard = null,
                        )
                    }
                    val latestOptions = gateway.fetchRenewOptions(snapshot.id).getOrElse { error ->
                        return finish(
                            LibManagementOutcome.NotSent(
                                operation,
                                "发送前核验续约时间失败，未提交操作：" + describeError(error),
                            ),
                            guard = null,
                        )
                    }
                    val freshOption = latestOptions.firstOrNull {
                        it.id == selected.id && it.label == selected.label &&
                            it.submissionValue != "-1" && it.label != "现在"
                    }
                    if (freshOption == null) {
                        return finish(
                            LibManagementOutcome.NotSent(operation, "所选续约时间已不可用，未提交操作"),
                            guard = null,
                        )
                    }
                    renewOption = freshOption
                }

                val request = LibManagementRequest(
                    operation = operation,
                    reservationId = fresh.id,
                    date = fresh.date,
                    begin = fresh.begin,
                    end = fresh.end,
                    location = fresh.location,
                    seatNumber = fresh.seatNumber,
                    expectedStatus = fresh.status,
                    renewEndOptionId = renewOption?.id.orEmpty(),
                    renewEndLabel = renewOption?.label.orEmpty(),
                )
                val inFlight = LibManagementGuard(
                    request = request,
                    state = LibManagementGuardState.IN_FLIGHT,
                    recordedAt = clock(),
                    message = "操作已发出，结果待核验",
                )
                if (!store.save(inFlight)) {
                    return finish(
                        LibManagementOutcome.NotSent(operation, "无法保存操作保护记录，未发送请求"),
                        guard = null,
                        persist = false,
                    )
                }
                publish { it.copy(guard = inFlight) }

                val submitOutcome = try {
                    gateway.execute(request)
                } catch (cancelled: CancellationException) {
                    val uncertain = LibManagementGuard(
                        request = request,
                        state = LibManagementGuardState.UNCERTAIN,
                        recordedAt = clock(),
                        message = "操作被取消，结果不确定",
                    )
                    store.save(uncertain)
                    finish(
                        LibManagementOutcome.Uncertain(operation, uncertain.message),
                        guard = uncertain,
                    )
                    throw cancelled
                } catch (_: Exception) {
                    val uncertain = LibManagementGuard(
                        request = request,
                        state = LibManagementGuardState.UNCERTAIN,
                        recordedAt = clock(),
                        message = "操作异常，结果不确定",
                    )
                    return finish(
                        LibManagementOutcome.Uncertain(operation, uncertain.message),
                        guard = uncertain,
                    )
                }

                return when (submitOutcome) {
                    is LibSubmitOutcome.Success -> finish(
                        LibManagementOutcome.Succeeded(operation, submitOutcome.message),
                        guard = null,
                    )
                    is LibSubmitOutcome.BusinessFailure -> finish(
                        LibManagementOutcome.BusinessFailure(operation, submitOutcome.message),
                        guard = null,
                    )
                    is LibSubmitOutcome.NotSent -> finish(
                        LibManagementOutcome.NotSent(operation, submitOutcome.message),
                        guard = null,
                    )
                    is LibSubmitOutcome.SessionExpired -> {
                        val message = submitOutcome.message.ifBlank { "登录已过期" } +
                            "；本次未自动重试，请刷新登录后重新确认"
                        finish(
                            LibManagementOutcome.NeedsReconfirm(operation, message),
                            guard = null,
                        )
                    }
                    is LibSubmitOutcome.Uncertain -> {
                        val uncertain = LibManagementGuard(
                            request = request,
                            state = LibManagementGuardState.UNCERTAIN,
                            recordedAt = clock(),
                            message = submitOutcome.message,
                        )
                        finish(
                            LibManagementOutcome.Uncertain(operation, submitOutcome.message),
                            guard = uncertain,
                        )
                    }
                }
            } finally {
                if (state.submitting) publish { it.copy(submitting = false) }
            }
        } finally {
            LibReservationSubmitGate.release()
        }
    }

    private fun finish(
        outcome: LibManagementOutcome,
        guard: LibManagementGuard?,
        persist: Boolean = true,
    ): LibManagementOutcome {
        if (persist) {
            if (guard == null) store.clear() else store.save(guard)
        }
        publish {
            it.copy(
                selection = null,
                awaitingConfirmation = false,
                submitting = false,
                guard = guard,
                lastOutcome = outcome,
            )
        }
        return outcome
    }

    private fun sameTarget(snapshot: LibReservation, fresh: LibReservation): Boolean =
        (snapshot.date.isBlank() || snapshot.date == fresh.date) &&
            (snapshot.begin.isBlank() || snapshot.begin == fresh.begin) &&
            (snapshot.end.isBlank() || snapshot.end == fresh.end) &&
            (snapshot.seatNumber.isBlank() || fresh.seatNumber.isBlank() ||
                snapshot.seatNumber == fresh.seatNumber)

    private fun publish(transform: (LibManagementState) -> LibManagementState) {
        state = transform(state)
        onStateChanged?.invoke(state)
    }

    private fun describeError(error: Throwable): String = when (error) {
        is SessionExpiredException -> "登录已过期，请刷新后重试"
        is ReloginCooldownException -> "刚重登过，" + error.waitSeconds + " 秒后再试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "读取失败"
    }
}

private fun String.normalizedLibStatus(): String = trim().uppercase(Locale.ROOT)
