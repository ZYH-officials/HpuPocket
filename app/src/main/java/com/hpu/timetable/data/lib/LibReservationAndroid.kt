package com.hpu.timetable.data.lib

import android.content.Context
import com.hpu.timetable.data.auth.SessionGate

/** 提交日志存在既有 hpu_lib prefs，退出登录/切账号时随会话一起清空。 */
class LibSharedPrefsSubmissionStore(ctx: Context) : LibSubmissionStore {
    private val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): LibSubmissionGuard? =
        LibSubmissionGuardCodec.decode(prefs.getString(KEY_SUBMISSION_GUARD, null))

    override fun save(guard: LibSubmissionGuard): Boolean {
        // 写请求前必须先落盘，确保异常退出或重启后仍能拦截重复提交。
        return prefs.edit()
            .putString(KEY_SUBMISSION_GUARD, LibSubmissionGuardCodec.encode(guard))
            .commit()
    }

    override fun clear(): Boolean {
        return prefs.edit().remove(KEY_SUBMISSION_GUARD).commit()
    }

    companion object {
        const val PREFS = "hpu_lib"
        const val KEY_SUBMISSION_GUARD = "reservation_submit_guard"
    }
}

/**
 * 时段读取继续交给 SessionGate（纯只读，可重登重放）；写提交直接走 LibClient 的严格单次路径，
 * 绝不放进 SessionGate.run 的 block。
 */
class LibCampusReservationGateway(
    private val ctx: Context,
    private val lib: LibClient,
) : LibReservationGateway {
    override suspend fun fetchStartTimes(seatId: String, date: String): Result<List<LibTimeOption>> =
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchStartTimesForSeat(seatId, date).getOrThrow()
        }

    override suspend fun fetchEndTimes(
        seatId: String,
        date: String,
        startOptionId: String,
    ): Result<List<LibTimeOption>> =
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchEndTimesForSeat(seatId, date, startOptionId).getOrThrow()
        }

    override suspend fun fetchBookingPrerequisites(): Result<LibBookingPrerequisites> =
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            val user = lib.fetchUser().getOrThrow()
            val settings = lib.fetchSettings().getOrThrow()
            LibBookingPrerequisites(
                captchaRequired = settings.captchaRequired,
                userId = user.id,
                username = user.username,
            )
        }

    override suspend fun submit(
        request: LibBookingRequest,
        prerequisites: LibBookingPrerequisites,
        authid: String,
    ): LibSubmitOutcome {
        if (prerequisites.captchaRequired) {
            return LibSubmitOutcome.NotSent("预约系统要求验证码，未发送预约请求")
        }
        return lib.submitReservation(request, prerequisites)
    }
}

/** 管理操作日志与预约提交日志同在 hpu_lib prefs，退出登录或切账号时一并清空。 */
class LibSharedPrefsManagementStore(ctx: Context) : LibManagementStore {
    private val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): LibManagementGuard? =
        LibManagementGuardCodec.decode(prefs.getString(KEY_MANAGEMENT_GUARD, null))

    override fun save(guard: LibManagementGuard): Boolean =
        prefs.edit()
            .putString(KEY_MANAGEMENT_GUARD, LibManagementGuardCodec.encode(guard))
            .commit()

    override fun clear(): Boolean =
        prefs.edit().remove(KEY_MANAGEMENT_GUARD).commit()

    companion object {
        const val PREFS = "hpu_lib"
        const val KEY_MANAGEMENT_GUARD = "reservation_management_guard"
    }
}

/** 预检与续约选项读取允许只读重登；最终写请求直接走 LibClient 的严格单次路径。 */
class LibCampusReservationManagementGateway(
    private val ctx: Context,
    private val lib: LibClient,
) : LibReservationManagementGateway {
    override suspend fun fetchCurrentReservations(): Result<List<LibReservation>> =
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchCurrentReservations().getOrThrow()
        }

    override suspend fun fetchRenewOptions(reservationId: String): Result<List<LibTimeOption>> =
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchRenewOptions(reservationId).getOrThrow()
        }

    override suspend fun execute(request: LibManagementRequest): LibSubmitOutcome =
        lib.submitManagement(request)
}
