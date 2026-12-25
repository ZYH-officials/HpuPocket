package com.hpu.timetable.data.lib

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 预约交互状态机测试：只使用内存 fake gateway/store，不创建 LibClient、不读取会话、无网络。
 * 专门锁住：无最终确认不提交、双击只提交一次、切座/切开始时间丢弃旧结果、
 * 不明结果跨页面实例持久拦截，以及发送前二次核验。
 */
class LibReservationControllerTest {

    private val start1 = LibTimeOption("srv-start-native", "08:30", 8 * 60 + 30)
    private val start2 = LibTimeOption("srv-start-0900", "09:00", 9 * 60)
    private val end1 = LibTimeOption("srv-end-1000", "10:00", 10 * 60)
    private val end2 = LibTimeOption("srv-end-1100", "11:00", 11 * 60)

    @Test
    fun 选择阶段零提交且只有最终确认发一次() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        val store = FakeStore()
        gateway.storeForObservation = store
        val controller = LibReservationController(gateway, store, clock = { 1000L })

        controller.selectSeat(sampleSeat(), "room-7", "七层自习区", 7, "2026-12-25")
        controller.chooseStart(start1)
        controller.chooseEnd(end1)
        assertNull(controller.state.selectionMessage)
        assertEquals(0, gateway.submitCalls)

        assertNull(controller.beginConfirmation())
        assertTrue(controller.state.awaitingConfirmation)
        assertEquals(0, gateway.submitCalls)

        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.Submitted)
        assertEquals(1, gateway.submitCalls)
        assertEquals(LibSubmissionGuardState.IN_FLIGHT, gateway.observedGuardOnSubmit?.state)
        assertNull(store.guard)
        assertNull(controller.state.guard)
    }

    @Test
    fun 未经过最终确认直接调用confirm不会提交() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        val controller = LibReservationController(gateway, FakeStore())
        controller.selectSeat(sampleSeat(), "room-7", "七层自习区", 7, "2026-12-25")
        controller.chooseStart(start1)
        controller.chooseEnd(end1)

        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.NotSubmitted)
        assertTrue((outcome as LibReservationOutcome.NotSubmitted).message.contains("最终确认"))
        assertEquals(0, gateway.submitCalls)
        assertFalse(controller.state.awaitingConfirmation)
    }

    @Test
    fun 提交保护记录落盘失败时终止且零写入() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        val store = FakeStore().apply { saveResult = false }
        val controller = LibReservationController(gateway, store)
        prepare(controller, start1, end1, freeze = false)
        assertNull(controller.beginConfirmation())

        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.NotSubmitted)
        assertTrue((outcome as LibReservationOutcome.NotSubmitted).message.contains("保护记录"))
        assertEquals(0, gateway.submitCalls)
        assertNull(store.guard)
    }

    @Test
    fun 提交中双击与跨页面实例都只允许一次写入() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        val store = FakeStore()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        gateway.submitEntered = entered
        gateway.releaseSubmit = release
        val firstController = LibReservationController(gateway, store)
        prepare(firstController, start1, end1)

        val firstOutcome = CompletableDeferred<LibReservationOutcome>()
        val job = launch { firstOutcome.complete(firstController.confirm()) }
        entered.await()

        val secondController = LibReservationController(gateway, store)
        assertEquals(LibReservationOutcome.AlreadySubmitting, secondController.confirm())
        assertEquals(1, gateway.submitCalls)

        release.complete(Unit)
        assertTrue(firstOutcome.await() is LibReservationOutcome.Submitted)
        job.join()
        assertEquals(1, gateway.submitCalls)
    }

    @Test
    fun 结果不确定后重开页面仍被持久拦截直到用户核验解除() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        gateway.submitOutcome = LibSubmitOutcome.Uncertain("网络超时，提交结果不确定")
        val store = FakeStore()
        val first = LibReservationController(gateway, store, clock = { 2000L })
        prepare(first, start1, end1)
        val firstOutcome = first.confirm()

        assertTrue(firstOutcome is LibReservationOutcome.Uncertain)
        assertEquals(1, gateway.submitCalls)
        assertEquals(LibSubmissionGuardState.UNCERTAIN, store.guard?.state)
        assertEquals("seat-42", store.guard?.request?.seatId)

        val reopened = LibReservationController(gateway, store)
        assertEquals(LibSubmissionGuardState.UNCERTAIN, reopened.state.guard?.state)
        prepare(reopened, start1, end1, freeze = false)
        assertNotNull(reopened.beginConfirmation())
        val blocked = reopened.confirm()
        assertTrue(blocked is LibReservationOutcome.BlockedByGuard)
        assertEquals(1, gateway.submitCalls)

        reopened.acknowledgeUncertainGuard()
        gateway.submitOutcome = LibSubmitOutcome.Success("预约成功")
        prepare(reopened, start1, end1, freeze = false)
        assertNull(reopened.beginConfirmation())
        assertTrue(reopened.confirm() is LibReservationOutcome.Submitted)
        assertEquals(2, gateway.submitCalls)
    }

    @Test
    fun 遗留进行中日志在重启后被当作未核验拦截() = runBlocking {
        val gateway = FakeGateway()
        val seeded = LibSubmissionGuard(
            request = sampleRequest(start1, end1),
            state = LibSubmissionGuardState.IN_FLIGHT,
            recordedAt = 3000L,
            message = "上次进程中断",
        )
        val store = FakeStore(seeded)
        val controller = LibReservationController(gateway, store)
        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.BlockedByGuard)
        assertEquals(0, gateway.submitCalls)
    }

    @Test
    fun 发送前重新核验冻结时段且结束时间变化时不提交() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        val store = FakeStore()
        val controller = LibReservationController(gateway, store)
        prepare(controller, start1, end1)
        gateway.endQueue.add(
            Result.success(listOf(end1.copy(id = "srv-end-changed", minutes = 630, label = "10:30")))
        )

        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.NotSubmitted)
        assertTrue((outcome as LibReservationOutcome.NotSubmitted).message.contains("结束时段已不可用"))
        assertEquals(0, gateway.submitCalls)
        assertEquals(listOf("srv-start-native", "srv-start-native"), gateway.endStartIds)
        assertTrue(gateway.endStartIds.none { it == start1.minutes.toString() })
    }

    @Test
    fun 切换开始时间立即清空旧结束并丢弃旧异步结果() = runBlocking {
        val gateway = DelayedStartSwitchGateway(start1, start2, end1, end2)
        val store = FakeStore()
        val controller = LibReservationController(gateway, store)
        controller.selectSeat(sampleSeat(), "room-7", "七层自习区", 7, "2026-12-25")
        controller.chooseStart(start1)
        controller.chooseEnd(end1)
        assertEquals(end1, controller.state.selectedEnd)

        val oldJob = launch { controller.chooseStart(start1) }
        gateway.firstEndEntered.await()
        assertEquals(null, controller.state.selectedEnd)

        val secondJob = launch { controller.chooseStart(start2) }
        secondJob.join()
        assertEquals(start2.id, controller.state.selectedStart?.id)
        assertEquals(listOf(end2), controller.state.endOptions)
        assertNull(controller.state.selectedEnd)

        gateway.releaseFirstEnd.complete(Unit)
        oldJob.join()
        assertEquals(start2.id, controller.state.selectedStart?.id)
        assertEquals(listOf(end2), controller.state.endOptions)
        assertNull(controller.state.selectedEnd)
    }

    @Test
    fun 切换座位后旧开始时段响应不会回填() = runBlocking {
        val gateway = DelayedSeatSwitchGateway(start1, start2)
        val store = FakeStore()
        val controller = LibReservationController(gateway, store)
        val seat1 = sampleSeat(number = "41", id = "seat-41")
        val seat2 = sampleSeat(number = "42", id = "seat-42")

        val oldJob = launch {
            controller.selectSeat(seat1, "room-7", "七层自习区", 7, "2026-12-25")
        }
        gateway.firstSeatEntered.await()
        controller.selectSeat(seat2, "room-7", "七层自习区", 7, "2026-12-25")
        assertEquals("seat-42", controller.state.seat?.id)
        assertEquals(listOf(start2), controller.state.startOptions)

        gateway.releaseFirstSeat.complete(Unit)
        oldJob.join()
        assertEquals("seat-42", controller.state.seat?.id)
        assertEquals(listOf(start2), controller.state.startOptions)
    }

    @Test
    fun 现在使用负一原生值提交且倒序时段不能确认() = runBlocking {
        val now = LibTimeOption("-1", "现在", null)
        val gateway = FakeGateway(defaultStarts = listOf(now), defaultEnds = listOf(end1))
        val controller = LibReservationController(gateway, FakeStore())
        prepare(controller, now, end1, freeze = false)
        assertNull(controller.beginConfirmation())
        assertTrue(controller.confirm() is LibReservationOutcome.Submitted)
        assertEquals("-1", gateway.lastSubmitted?.startTimeValue)
        assertEquals(1, gateway.submitCalls)

        val equalEnd = LibTimeOption("srv-end-0830", "08:30", start1.minutes!!)
        val gateway2 = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(equalEnd))
        val controller2 = LibReservationController(gateway2, FakeStore())
        prepare(controller2, start1, equalEnd, freeze = false)
        val orderError = controller2.beginConfirmation()
        assertNotNull(orderError)
        assertTrue(orderError!!.contains("结束时间必须晚于开始时间"))
    }

    @Test
    fun 业务失败与登录过期均不自动重试() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        gateway.submitOutcome = LibSubmitOutcome.BusinessFailure("当天已有预约")
        val controller = LibReservationController(gateway, FakeStore())
        prepare(controller, start1, end1)
        val failed = controller.confirm()
        assertTrue(failed is LibReservationOutcome.BusinessFailure)
        assertEquals("当天已有预约", (failed as LibReservationOutcome.BusinessFailure).message)
        assertEquals(1, gateway.submitCalls)

        gateway.submitOutcome = LibSubmitOutcome.SessionExpired("登录已过期")
        prepare(controller, start1, end1)
        val expired = controller.confirm()
        assertTrue(expired is LibReservationOutcome.NeedsReconfirm)
        assertTrue((expired as LibReservationOutcome.NeedsReconfirm).message.contains("未自动重试"))
        assertEquals(2, gateway.submitCalls)
    }

    @Test
    fun 验证码开启时提交前停止且不发预约请求() = runBlocking {
        val gateway = FakeGateway(defaultStarts = listOf(start1), defaultEnds = listOf(end1))
        gateway.prerequisites = fakePrerequisites().copy(captchaRequired = true)
        val store = FakeStore()
        val controller = LibReservationController(gateway, store)
        prepare(controller, start1, end1)

        val outcome = controller.confirm()
        assertTrue(outcome is LibReservationOutcome.CaptchaRequired)
        assertTrue((outcome as LibReservationOutcome.CaptchaRequired).message.contains("验证码"))
        assertEquals(0, gateway.submitCalls)
        assertNull(store.guard)
    }

    @Test
    fun 馆内触屏专属座位不可在线提交且不读取时段() = runBlocking {
        val gateway = FakeGateway()
        val controller = LibReservationController(gateway, FakeStore())
        controller.selectSeat(
            sampleSeat(local = true, available = false),
            "room-7",
            "七层自习区",
            7,
            "2026-12-25",
        )
        assertTrue(controller.state.startError.orEmpty().contains("触屏机"))
        assertEquals(0, gateway.startCalls)
        assertEquals(0, gateway.submitCalls)
    }

    private suspend fun prepare(
        controller: LibReservationController,
        start: LibTimeOption,
        end: LibTimeOption,
        freeze: Boolean = true,
    ) {
        controller.selectSeat(sampleSeat(), "room-7", "七层自习区", 7, "2026-12-25")
        controller.chooseStart(start)
        controller.chooseEnd(end)
        if (freeze) assertNull(controller.beginConfirmation())
    }

    private fun sampleSeat(
        number: String = "42",
        id: String = "seat-42",
        local: Boolean = false,
        available: Boolean = true,
    ) = LibSeat(
        id = id,
        number = number,
        status = "FREE",
        enabled = true,
        floor = "7",
        available = available,
        local = local,
    )

    private fun sampleRequest(start: LibTimeOption, end: LibTimeOption) = LibBookingRequest(
        roomId = "room-7",
        roomName = "七层自习区",
        floor = 7,
        date = "2026-12-25",
        seatId = "seat-42",
        seatNumber = "42",
        startOptionId = start.id,
        startLabel = start.label,
        startTimeValue = start.submissionValue ?: "510",
        endOptionId = end.id,
        endLabel = end.label,
        endTimeValue = end.submissionValue ?: "600",
    )

    private fun fakePrerequisites() = LibBookingPrerequisites(
        captchaRequired = false,
        userId = "user-7",
        username = "fake-user",
    )

    private class FakeStore(initial: LibSubmissionGuard? = null) : LibSubmissionStore {
        var guard: LibSubmissionGuard? = initial
        var saveResult = true
        var clearResult = true
        override fun load(): LibSubmissionGuard? = guard
        override fun save(guard: LibSubmissionGuard): Boolean {
            if (!saveResult) return false
            this.guard = guard
            return true
        }
        override fun clear(): Boolean {
            if (!clearResult) return false
            guard = null
            return true
        }
    }

    private class FakeGateway(
        var defaultStarts: List<LibTimeOption> = emptyList(),
        var defaultEnds: List<LibTimeOption> = emptyList(),
    ) : LibReservationGateway {
        val startQueue = ArrayDeque<Result<List<LibTimeOption>>>()
        val endQueue = ArrayDeque<Result<List<LibTimeOption>>>()
        val endStartIds = CopyOnWriteArrayList<String>()
        var startCalls = 0
        var submitCalls = 0
        var submitOutcome: LibSubmitOutcome = LibSubmitOutcome.Success("预约成功")
        var prerequisites = LibBookingPrerequisites(false, "user-7", "fake-user")
        var lastSubmitted: LibBookingRequest? = null
        var storeForObservation: LibSubmissionStore? = null
        var observedGuardOnSubmit: LibSubmissionGuard? = null
        var submitEntered: CompletableDeferred<Unit>? = null
        var releaseSubmit: CompletableDeferred<Unit>? = null

        override suspend fun fetchStartTimes(seatId: String, date: String): Result<List<LibTimeOption>> {
            startCalls++
            return if (startQueue.isNotEmpty()) startQueue.removeFirst() else Result.success(defaultStarts)
        }

        override suspend fun fetchEndTimes(
            seatId: String,
            date: String,
            startOptionId: String,
        ): Result<List<LibTimeOption>> {
            endStartIds += startOptionId
            return if (endQueue.isNotEmpty()) endQueue.removeFirst() else Result.success(defaultEnds)
        }

        override suspend fun fetchBookingPrerequisites(): Result<LibBookingPrerequisites> =
            Result.success(prerequisites)

        override suspend fun submit(
            request: LibBookingRequest,
            prerequisites: LibBookingPrerequisites,
            authid: String,
        ): LibSubmitOutcome {
            submitCalls++
            lastSubmitted = request
            observedGuardOnSubmit = storeForObservation?.load()
            submitEntered?.complete(Unit)
            releaseSubmit?.await()
            return submitOutcome
        }
    }

    private class DelayedStartSwitchGateway(
        private val start1: LibTimeOption,
        private val start2: LibTimeOption,
        private val end1: LibTimeOption,
        private val end2: LibTimeOption,
    ) : LibReservationGateway {
        val firstEndEntered = CompletableDeferred<Unit>()
        val releaseFirstEnd = CompletableDeferred<Unit>()
        private var start1Calls = 0

        override suspend fun fetchStartTimes(seatId: String, date: String): Result<List<LibTimeOption>> =
            Result.success(listOf(start1, start2))

        override suspend fun fetchEndTimes(
            seatId: String,
            date: String,
            startOptionId: String,
        ): Result<List<LibTimeOption>> = if (startOptionId == start1.id) {
            start1Calls++
            if (start1Calls > 1) {
                firstEndEntered.complete(Unit)
                releaseFirstEnd.await()
            }
            Result.success(listOf(end1))
        } else {
            Result.success(listOf(end2))
        }

        override suspend fun fetchBookingPrerequisites(): Result<LibBookingPrerequisites> =
            Result.success(LibBookingPrerequisites(false, "user-7", "fake-user"))

        override suspend fun submit(
            request: LibBookingRequest,
            prerequisites: LibBookingPrerequisites,
            authid: String,
        ): LibSubmitOutcome =
            LibSubmitOutcome.BusinessFailure("测试不应提交")
    }

    private class DelayedSeatSwitchGateway(
        private val start1: LibTimeOption,
        private val start2: LibTimeOption,
    ) : LibReservationGateway {
        val firstSeatEntered = CompletableDeferred<Unit>()
        val releaseFirstSeat = CompletableDeferred<Unit>()

        override suspend fun fetchStartTimes(seatId: String, date: String): Result<List<LibTimeOption>> =
            if (seatId == "seat-41") {
                firstSeatEntered.complete(Unit)
                releaseFirstSeat.await()
                Result.success(listOf(start1))
            } else {
                Result.success(listOf(start2))
            }

        override suspend fun fetchEndTimes(
            seatId: String,
            date: String,
            startOptionId: String,
        ): Result<List<LibTimeOption>> = Result.success(emptyList())

        override suspend fun fetchBookingPrerequisites(): Result<LibBookingPrerequisites> =
            Result.success(LibBookingPrerequisites(false, "user-7", "fake-user"))

        override suspend fun submit(
            request: LibBookingRequest,
            prerequisites: LibBookingPrerequisites,
            authid: String,
        ): LibSubmitOutcome =
            LibSubmitOutcome.BusinessFailure("测试不应提交")
    }
}
