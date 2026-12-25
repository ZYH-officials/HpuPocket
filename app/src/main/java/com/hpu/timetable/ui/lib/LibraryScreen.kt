package com.hpu.timetable.ui.lib

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.auth.ReloginCooldownException
import com.hpu.timetable.data.auth.SessionExpiredException
import com.hpu.timetable.data.auth.SessionGate
import com.hpu.timetable.data.lib.LibClient
import com.hpu.timetable.data.lib.LibCampusReservationManagementGateway
import com.hpu.timetable.data.lib.LibCampusReservationGateway
import com.hpu.timetable.data.lib.LibFilters
import com.hpu.timetable.data.lib.LibHistory
import com.hpu.timetable.data.lib.LibLayout
import com.hpu.timetable.data.lib.LibManagementGuard
import com.hpu.timetable.data.lib.LibManagementGuardState
import com.hpu.timetable.data.lib.LibManagementOperation
import com.hpu.timetable.data.lib.LibManagementOutcome
import com.hpu.timetable.data.lib.LibManagementSelection
import com.hpu.timetable.data.lib.LibManagementState
import com.hpu.timetable.data.lib.LibReservation
import com.hpu.timetable.data.lib.LibReservationController
import com.hpu.timetable.data.lib.LibReservationManagementController
import com.hpu.timetable.data.lib.LibReservationManagementProtocol
import com.hpu.timetable.data.lib.LibReservationOutcome
import com.hpu.timetable.data.lib.LibReservationState
import com.hpu.timetable.data.lib.LibRoomStats
import com.hpu.timetable.data.lib.LibSeat
import com.hpu.timetable.data.lib.LibSharedPrefsManagementStore
import com.hpu.timetable.data.lib.LibSharedPrefsSubmissionStore
import com.hpu.timetable.data.lib.LibSubmissionGuard
import com.hpu.timetable.data.lib.LibSubmissionGuardState
import com.hpu.timetable.data.lib.LibTimeOption
import com.hpu.timetable.data.lib.LibUser
import com.hpu.timetable.data.lib.LibViolation
import com.hpu.timetable.ui.MiuixAlertDialog
import com.hpu.timetable.ui.MiuixPageScaffold
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

private data class MineBundle(
    val user: LibUser,
    val current: List<LibReservation>,
    val history: LibHistory,
    val violations: List<LibViolation>,
)

/** 进入阅览室时冻结的“阅览室 + 日期”快照，防止切日期后旧座位图串入。 */
private data class RoomView(
    val room: LibRoomStats,
    val date: String,
)

/** 图书馆页：空闲座位查询、用户最终确认的新建预约 + 我的预约/历史/违约 */
@Composable
fun LibraryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val c = MiuixTheme.colorScheme
    val lib = remember { LibClient(ctx) }
    val scope = rememberCoroutineScope()
    val reservationStore = remember(ctx) { LibSharedPrefsSubmissionStore(ctx) }
    val reservationGateway = remember(ctx, lib) { LibCampusReservationGateway(ctx, lib) }
    val reservationController = remember(reservationGateway, reservationStore) {
        LibReservationController(reservationGateway, reservationStore)
    }
    val managementStore = remember(ctx) { LibSharedPrefsManagementStore(ctx) }
    val managementGateway = remember(ctx, lib) { LibCampusReservationManagementGateway(ctx, lib) }
    val managementController = remember(managementGateway, managementStore) {
        LibReservationManagementController(managementGateway, managementStore)
    }
    var bookingState by remember(reservationController) { mutableStateOf(reservationController.state) }
    var managementState by remember(managementController) { mutableStateOf(managementController.state) }
    var bookingDialogOpen by remember { mutableStateOf(false) }
    DisposableEffect(reservationController) {
        reservationController.onStateChanged = { bookingState = it }
        onDispose { reservationController.onStateChanged = null }
    }
    DisposableEffect(managementController) {
        managementController.onStateChanged = { managementState = it }
        onDispose { managementController.onStateChanged = null }
    }
    var tab by remember { mutableIntStateOf(0) }

    var filters by remember { mutableStateOf<LibFilters?>(null) }
    var buildingId by remember { mutableStateOf<String?>(null) }
    var date by remember { mutableStateOf<String?>(null) }
    var rooms by remember { mutableStateOf<List<LibRoomStats>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    var detailRoom by remember { mutableStateOf<RoomView?>(null) }
    var seatFilter by remember { mutableIntStateOf(0) }
    var layout by remember { mutableStateOf<LibLayout?>(null) }
    var layoutSnapshot by remember { mutableStateOf<RoomView?>(null) }
    var layoutLoading by remember { mutableStateOf(false) }
    var layoutError by remember { mutableStateOf<String?>(null) }
    var layoutTick by remember { mutableIntStateOf(0) }

    var mineLoading by remember { mutableStateOf(false) }
    var mineError by remember { mutableStateOf<String?>(null) }
    var user by remember { mutableStateOf<LibUser?>(null) }
    var current by remember { mutableStateOf<List<LibReservation>>(emptyList()) }
    var history by remember { mutableStateOf<LibHistory?>(null) }
    var violations by remember { mutableStateOf<List<LibViolation>>(emptyList()) }
    var mineTick by remember { mutableIntStateOf(0) }
    var mineLoaded by remember { mutableStateOf(false) }
    var verifiedGuardAt by remember { mutableStateOf<Long?>(null) }
    var verifiedManagementGuardAt by remember { mutableStateOf<Long?>(null) }

    fun errText(e: Throwable): String = when (e) {
        is ReloginCooldownException -> "刚重登过，" + e.waitSeconds + " 秒后再试"
        is SessionExpiredException -> "登录已过期，点刷新重试"
        else -> e.message ?: "未知错误"
    }

    // 场馆/日期 → 阅览室概况
    LaunchedEffect(tick, buildingId, date) {
        if (buildingId == null || date == null) {
            rooms = null
            loading = true
            error = null
            SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
                lib.fetchFilters().getOrThrow()
            }.onSuccess { f ->
                filters = f
                val firstBuilding = f.buildings.firstOrNull()
                if (firstBuilding == null) {
                    error = "没有可选场馆"
                    loading = false
                } else {
                    buildingId = firstBuilding.id
                    date = f.dates.firstOrNull() ?: LocalDate.now().toString()
                }
            }.onFailure { e ->
                error = errText(e)
                loading = false
            }
            return@LaunchedEffect
        }
        val targetBuilding = buildingId!!
        val targetDate = date!!
        rooms = null
        loading = true
        error = null
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchRoomStats(targetBuilding, targetDate).getOrThrow()
        }.onSuccess { result ->
            if (buildingId == targetBuilding && date == targetDate) rooms = result
        }.onFailure { e ->
            if (buildingId == targetBuilding && date == targetDate) error = errText(e)
        }
        if (buildingId == targetBuilding && date == targetDate) loading = false
    }

    // 座位图
    LaunchedEffect(detailRoom, layoutTick) {
        val target = detailRoom ?: return@LaunchedEffect
        val d = target.date
        layoutLoading = true
        layoutError = null
        layout = null
        layoutSnapshot = null
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchLayout(target.room.roomId, d, layoutBeginMinutes(d)).getOrThrow()
        }.onSuccess { loaded ->
            if (detailRoom == target) {
                layout = loaded
                layoutSnapshot = target
            }
        }.onFailure { e ->
            if (detailRoom == target) layoutError = errText(e)
        }
        if (detailRoom == target) layoutLoading = false
    }

    // 我的预约 / 历史 / 违约
    LaunchedEffect(tab, mineTick) {
        if (tab != 1) return@LaunchedEffect
        mineLoading = true
        mineError = null
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            val u = lib.fetchUser().getOrThrow()
            val cur = lib.fetchCurrentReservations().getOrThrow()
            val his = lib.fetchHistory(1, 20).getOrThrow()
            val vio = lib.fetchViolations().getOrThrow()
            MineBundle(u, cur, his, vio)
        }.onSuccess { b ->
            user = b.user
            current = b.current
            history = b.history
            violations = b.violations
            mineLoaded = true
            verifiedGuardAt = reservationController.state.guard?.recordedAt
            verifiedManagementGuardAt = managementController.state.guard?.recordedAt
        }.onFailure { e ->
            mineError = errText(e)
            verifiedGuardAt = null
            verifiedManagementGuardAt = null
        }
        mineLoading = false
    }

    val busy = bookingState.submitting || managementState.submitting ||
        if (detailRoom != null) layoutLoading else if (tab == 0) loading else mineLoading

    fun openMineForVerification() {
        if (!bookingState.submitting && !managementState.submitting) {
            bookingDialogOpen = false
            reservationController.clearOutcome()
            reservationController.dismissSelection()
            managementController.clearOutcome()
            managementController.dismiss()
            detailRoom = null
            layout = null
            layoutSnapshot = null
            layoutError = null
            tab = 1
            mineTick++
        }
    }

    MiuixPageScaffold(
        title = detailRoom?.room?.room?.ifBlank { "座位图" } ?: "图书馆",
        onBack = {
            if (!bookingState.submitting && !managementState.submitting) {
                if (detailRoom != null) {
                    reservationController.dismissSelection()
                    bookingDialogOpen = false
                    detailRoom = null
                    layout = null
                    layoutSnapshot = null
                    layoutError = null
                } else {
                    onBack()
                }
            }
        },
        actions = {
            IconButton(
                onClick = {
                    if (detailRoom != null) layoutTick++
                    else if (tab == 0) tick++
                    else mineTick++
                },
                enabled = !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新图书馆",
                        tint = c.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { padding, scrollMod ->
        val roomView = detailRoom
        if (roomView != null) {
            val room = roomView.room
            val layoutReady = layoutSnapshot == roomView && layout != null &&
                !layoutLoading && layoutError == null
            val allSeats = if (layoutReady) layout?.seats.orEmpty() else emptyList()
            val shownSeats = when (seatFilter) {
                1 -> allSeats.filter { it.window }
                2 -> allSeats.filter { it.power }
                3 -> allSeats.filter { it.computer }
                else -> allSeats
            }
            val hasAttrs = allSeats.any { it.window || it.power || it.computer }
            val hasLocalOnly = allSeats.any { it.local }
            Column(
                Modifier
                    .fillMaxSize()
                    .then(scrollMod)
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(
                            room.room.ifBlank { "阅览室" } + " · " + shortDateLabel(roomView.date),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (layoutReady) {
                                floorPrefix(room.floor) + "空闲 " +
                                    shownSeats.count { it.available } + " / 共 " + shownSeats.size + " 座"
                            } else {
                                floorPrefix(room.floor) + "空闲 " + room.free + " / 共 " + room.totalSeats + " 座"
                            },
                            fontSize = 12.sp,
                            color = c.onSurfaceVariantSummary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LegendDot("空闲", SeatVisualState.FREE)
                            LegendDot("暂离", SeatVisualState.AWAY)
                            LegendDot("占用", SeatVisualState.OCCUPIED)
                            LegendDot("停用", SeatVisualState.DISABLED)
                            if (hasLocalOnly) LegendDot("馆内", SeatVisualState.LOCAL)
                        }
                    }
                }
                bookingState.guard?.let { guard ->
                    Spacer(Modifier.height(10.dp))
                    UncertainGuardCard(
                        guard = guard,
                        canClear = false,
                        onQuery = { openMineForVerification() },
                        onClear = {},
                    )
                }
                managementState.guard?.let { guard ->
                    Spacer(Modifier.height(10.dp))
                    ManagementGuardCard(
                        guard = guard,
                        canClear = false,
                        onQuery = { openMineForVerification() },
                        onClear = {},
                    )
                }
                if (hasAttrs) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SeatFilterChip("全部", seatFilter == 0, { seatFilter = 0 }, Modifier.weight(1f))
                        SeatFilterChip("靠窗", seatFilter == 1, { seatFilter = 1 }, Modifier.weight(1f))
                        SeatFilterChip("电源", seatFilter == 2, { seatFilter = 2 }, Modifier.weight(1f))
                        SeatFilterChip("电脑", seatFilter == 3, { seatFilter = 3 }, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(10.dp))
                when {
                    layoutLoading -> LoadingRow("正在读取座位图…")
                    layoutError != null -> NoticeCard("座位图读取失败", layoutError ?: "") { layoutTick++ }
                    !layoutReady || layout == null || allSeats.isEmpty() ->
                        NoticeCard("暂无座位信息", "这个阅览室当天没有座位图") { layoutTick++ }
                    shownSeats.isEmpty() -> EmptyCard("没有符合条件的座位")
                    else -> {
                        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                            ChunkedSeatGrid(
                                seats = shownSeats,
                                bookingEnabled = bookingState.guard == null &&
                                    managementState.guard == null &&
                                    !bookingState.submitting && !managementState.submitting,
                                onSeatClick = { seat ->
                                    bookingDialogOpen = true
                                    scope.launch {
                                        reservationController.selectSeat(
                                            seat = seat,
                                            roomId = room.roomId,
                                            roomName = room.room,
                                            floor = room.floor,
                                            date = roomView.date,
                                        )
                                    }
                                },
                            )
                        }
                        if (hasAttrs) {
                            Spacer(Modifier.height(10.dp))
                            AttrLegend()
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "点选可预约空闲座位选择时段；只有最终确认后才会提交预约" +
                                if (hasLocalOnly) "，馆内触屏机专属座位不可在线预约" else "",
                            fontSize = 11.sp,
                            color = c.onSurfaceVariantSummary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(scrollMod)
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TabChip("空闲座位", tab == 0, { tab = 0 }, Modifier.weight(1f))
                    TabChip("我的预约", tab == 1, { tab = 1 }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                bookingState.guard?.let { guard ->
                    UncertainGuardCard(
                        guard = guard,
                        canClear = tab == 1 && mineLoaded && !mineLoading &&
                            verifiedGuardAt == guard.recordedAt,
                        onQuery = { openMineForVerification() },
                        onClear = { reservationController.acknowledgeUncertainGuard() },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                managementState.guard?.let { guard ->
                    ManagementGuardCard(
                        guard = guard,
                        canClear = tab == 1 && mineLoaded && !mineLoading &&
                            verifiedManagementGuardAt == guard.recordedAt,
                        onQuery = { openMineForVerification() },
                        onClear = { managementController.acknowledgeGuard() },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (tab == 0) {
                    Card(Modifier.fillMaxWidth()) {
                        val buildings = filters?.buildings.orEmpty()
                        val dates = filters?.dates.orEmpty()
                        Column {
                            OverlayDropdownPreference(
                                title = "场馆",
                                items = if (buildings.isEmpty()) listOf("加载中…") else buildings.map { it.name },
                                selectedIndex = buildings.indexOfFirst { it.id == buildingId }.coerceAtLeast(0),
                                enabled = buildings.isNotEmpty(),
                                onSelectedIndexChange = { i ->
                                    buildings.getOrNull(i)?.let { selected ->
                                        if (selected.id != buildingId) {
                                            reservationController.dismissSelection()
                                            bookingDialogOpen = false
                                            buildingId = selected.id
                                            rooms = null
                                            detailRoom = null
                                            layout = null
                                            layoutSnapshot = null
                                            layoutError = null
                                        }
                                    }
                                },
                            )
                            OverlayDropdownPreference(
                                title = "日期",
                                items = if (dates.isEmpty()) listOf("加载中…") else dates.map { shortDateLabel(it) },
                                selectedIndex = dates.indexOfFirst { it == date }.coerceAtLeast(0),
                                enabled = dates.isNotEmpty(),
                                onSelectedIndexChange = { i ->
                                    dates.getOrNull(i)?.let { selected ->
                                        if (selected != date) {
                                            reservationController.dismissSelection()
                                            bookingDialogOpen = false
                                            date = selected
                                            rooms = null
                                            detailRoom = null
                                            layout = null
                                            layoutSnapshot = null
                                            layoutError = null
                                        }
                                    }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    val roomList = rooms
                    when {
                        loading && roomList == null -> LoadingRow("正在查询阅览室…")
                        error != null -> NoticeCard("查询失败", error ?: "") { tick++ }
                        roomList == null -> LoadingRow("正在查询阅览室…")
                        roomList.isEmpty() -> NoticeCard("没有可选阅览室", "换个场馆或日期试试") { tick++ }
                        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                roomList.size.toString() + " 个阅览室 · 空闲 " +
                                    roomList.sumOf { it.free } + " 座",
                                fontSize = 12.sp,
                                color = c.onSurfaceVariantSummary,
                                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                            )
                            roomList.groupBy { it.floor }.toSortedMap().forEach { (floor, list) ->
                                if (floor > 0) {
                                    Text(
                                        floor.toString() + " 层",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = c.onSurfaceVariantSummary,
                                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                    )
                                }
                                list.forEach { r ->
                                    RoomCard(r) {
                                        val snapshotDate = date
                                        if (snapshotDate != null) {
                                            reservationController.dismissSelection()
                                            bookingDialogOpen = false
                                            seatFilter = 0
                                            layout = null
                                            layoutSnapshot = null
                                            layoutError = null
                                            layoutLoading = true
                                            detailRoom = RoomView(r, snapshotDate)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val bundleReady = mineLoaded
                    when {
                        mineLoading && !bundleReady -> LoadingRow("正在读取预约信息…")
                        mineError != null && !bundleReady -> NoticeCard("读取失败", mineError ?: "") { mineTick++ }
                        else -> {
                            if (mineError != null) {
                                NoticeCard("刷新失败", mineError ?: "") { mineTick++ }
                                Spacer(Modifier.height(8.dp))
                            }
                            val u = user
                            if (u != null) {
                                LibraryProfileCard(
                                    user = u,
                                    currentCount = current.size,
                                    historyCount = history?.total ?: history?.reservations?.size ?: 0,
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            SectionTitle("当前预约")
                            if (current.isEmpty()) {
                                EmptyCard("当前没有有效预约")
                            } else {
                                val managementEnabled = managementState.guard == null &&
                                    bookingState.guard == null &&
                                    !managementState.submitting && !bookingState.submitting &&
                                    !mineLoading
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    current.forEach { reservation ->
                                        CurrentReservationCard(
                                            r = reservation,
                                            actionsEnabled = managementEnabled,
                                            onAction = { operation ->
                                                scope.launch {
                                                    managementController.begin(reservation, operation)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            val his = history
                            SectionTitle(
                                "最近预约" + if (his?.total != null) "（共 " + his.total + " 条）" else ""
                            )
                            if (his == null || his.reservations.isEmpty()) {
                                EmptyCard("没有预约记录")
                            } else {
                                val rows = his.reservations.take(20)
                                Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                                    Column(Modifier.fillMaxWidth()) {
                                        rows.forEachIndexed { index, r ->
                                            ReservationRow(r)
                                            if (index < rows.lastIndex) RowDivider()
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            SectionTitle(
                                "违约记录" + if (violations.isNotEmpty()) "（" + violations.size + " 条）" else ""
                            )
                            if (violations.isEmpty()) {
                                EmptyCard("没有违约记录")
                            } else {
                                Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                                    Column(Modifier.fillMaxWidth()) {
                                        violations.forEachIndexed { index, v ->
                                            ViolationRow(v)
                                            if (index < violations.lastIndex) RowDivider()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (bookingDialogOpen && bookingState.seat != null) {
        if (bookingState.awaitingConfirmation) {
            BookingConfirmDialog(
                state = bookingState,
                onReturn = { reservationController.returnToSelection() },
                onDismissRequest = {
                    if (!bookingState.submitting) reservationController.returnToSelection()
                },
                onConfirm = {
                    if (!bookingState.submitting) {
                        scope.launch {
                            val outcome = reservationController.confirm()
                            bookingDialogOpen = false
                            if (outcome is LibReservationOutcome.Submitted) {
                                layoutTick++
                                mineTick++
                            }
                        }
                    }
                },
            )
        } else {
            BookingTimeDialog(
                state = bookingState,
                onStartSelected = { option ->
                    scope.launch { reservationController.chooseStart(option) }
                },
                onEndSelected = { option -> reservationController.chooseEnd(option) },
                onRetryStart = { scope.launch { reservationController.retryStartTimes() } },
                onRetryEnd = { scope.launch { reservationController.retryEndTimes() } },
                onNext = { reservationController.beginConfirmation() },
                onDismissRequest = {
                    if (!bookingState.submitting) {
                        reservationController.dismissSelection()
                        bookingDialogOpen = false
                    }
                },
            )
        }
    }

    managementState.selection?.let { selection ->
        if (managementState.awaitingConfirmation) {
            ManagementConfirmDialog(
                state = managementState,
                selection = selection,
                onReturn = { managementController.returnToSelection() },
                onDismissRequest = {
                    if (!managementState.submitting) managementController.returnToSelection()
                },
                onConfirm = {
                    if (!managementState.submitting) {
                        scope.launch {
                            val outcome = managementController.confirm()
                            if (outcome is LibManagementOutcome.Succeeded) {
                                tick++
                                mineTick++
                                layoutTick++
                            }
                        }
                    }
                },
            )
        } else {
            ManagementRenewOptionsDialog(
                selection = selection,
                submitting = managementState.submitting,
                onSelect = { option -> managementController.chooseRenewOption(option) },
                onRetry = { scope.launch { managementController.retryRenewOptions() } },
                onDismissRequest = {
                    if (!managementState.submitting) managementController.dismiss()
                },
            )
        }
    }

    bookingState.lastOutcome?.let { outcome ->
        when (outcome) {
            LibReservationOutcome.AlreadySubmitting -> Unit
            is LibReservationOutcome.Submitted -> MiuixAlertDialog(
                show = true,
                title = "预约成功",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { reservationController.clearOutcome() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = null,
            )
            is LibReservationOutcome.BusinessFailure -> MiuixAlertDialog(
                show = true,
                title = "预约失败",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { reservationController.clearOutcome() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = null,
            )
            is LibReservationOutcome.NotSubmitted -> MiuixAlertDialog(
                show = true,
                title = "未提交预约",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { reservationController.clearOutcome() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = null,
            )
            is LibReservationOutcome.NeedsReconfirm -> MiuixAlertDialog(
                show = true,
                title = "需要重新确认",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { reservationController.clearOutcome() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = null,
            )
            is LibReservationOutcome.CaptchaRequired -> MiuixAlertDialog(
                show = true,
                title = "需要人工验证",
                summary = outcome.message,
                confirmText = "打开官网",
                onConfirm = {
                    reservationController.clearOutcome()
                    uriHandler.openUri("https://seatlib.hpu.edu.cn/libseat/#/login")
                },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = "关闭",
            )
            is LibReservationOutcome.Uncertain -> MiuixAlertDialog(
                show = true,
                title = "提交结果不确定",
                summary = outcome.message + "\n\n已阻止重复提交。请只读查询“我的预约”核验；解除拦截前不会再次发送预约请求。",
                confirmText = "查询我的预约",
                onConfirm = { openMineForVerification() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = "稍后处理",
            )
            is LibReservationOutcome.BlockedByGuard -> MiuixAlertDialog(
                show = true,
                title = "上次预约待核验",
                summary = "有一条提交结果尚未核验。请只读查询“我的预约”，确认后在页面中手动解除拦截。",
                confirmText = "查询我的预约",
                onConfirm = { openMineForVerification() },
                onDismissRequest = { reservationController.clearOutcome() },
                dismissText = "关闭",
            )
        }
    }

    managementState.lastOutcome?.let { outcome ->
        when (outcome) {
            LibManagementOutcome.AlreadySubmitting -> Unit
            is LibManagementOutcome.Succeeded -> MiuixAlertDialog(
                show = true,
                title = outcome.operation.title + "成功",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { managementController.clearOutcome() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = null,
            )
            is LibManagementOutcome.BusinessFailure -> MiuixAlertDialog(
                show = true,
                title = outcome.operation.title + "失败",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { managementController.clearOutcome() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = null,
            )
            is LibManagementOutcome.NotSent -> MiuixAlertDialog(
                show = true,
                title = "未提交操作",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { managementController.clearOutcome() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = null,
            )
            is LibManagementOutcome.NeedsReconfirm -> MiuixAlertDialog(
                show = true,
                title = "需要重新确认",
                summary = outcome.message,
                confirmText = "知道了",
                onConfirm = { managementController.clearOutcome() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = null,
            )
            is LibManagementOutcome.Uncertain -> MiuixAlertDialog(
                show = true,
                title = "操作结果不确定",
                summary = outcome.message +
                    "\n\n已阻止重复操作。请只读查询“我的预约”核验；解除拦截前不会再次发送管理操作或预约请求。",
                confirmText = "查询我的预约",
                onConfirm = { openMineForVerification() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = "稍后处理",
            )
            is LibManagementOutcome.BlockedByGuard -> MiuixAlertDialog(
                show = true,
                title = "上次操作待核验",
                summary = "有一条操作结果尚未核验。请只读查询“我的预约”，确认后在页面中手动解除拦截。",
                confirmText = "查询我的预约",
                onConfirm = { openMineForVerification() },
                onDismissRequest = { managementController.clearOutcome() },
                dismissText = "关闭",
            )
        }
    }
}

@Composable
private fun UncertainGuardCard(
    guard: LibSubmissionGuard,
    canClear: Boolean,
    onQuery: () -> Unit,
    onClear: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val r = guard.request
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                if (guard.state == LibSubmissionGuardState.IN_FLIGHT) "上次预约提交尚未确认"
                else "上次预约结果待核验",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = c.onSurface,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                shortDateLabel(r.date) + " · " + floorPrefix(r.floor) + r.roomName +
                    " · 座位 " + r.seatNumber + " · " + r.startLabel + " – " + r.endLabel,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = c.onSurfaceVariantSummary,
            )
            if (guard.message.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(guard.message, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "为避免重复预约，解除拦截前不会再次发送预约请求。请先只读查询“我的预约”核验。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = c.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(
                    if (canClear) "重新查询我的预约" else "查询我的预约",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onQuery)
                        .padding(vertical = 4.dp),
                )
                if (canClear) {
                    Text(
                        "已核对，解除提交拦截",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onClear)
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ManagementGuardCard(
    guard: LibManagementGuard,
    canClear: Boolean,
    onQuery: () -> Unit,
    onClear: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val r = guard.request
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                if (guard.state == LibManagementGuardState.IN_FLIGHT) "上次操作尚未确认"
                else "上次操作结果待核验",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = c.onSurface,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                r.operation.title + " · " + shortDateLabel(r.date) + " · " + r.begin + " – " + r.end,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = c.onSurfaceVariantSummary,
            )
            val target = r.location.ifBlank {
                if (r.seatNumber.isNotBlank()) "座位 " + r.seatNumber else "预约 " + r.reservationId
            }
            Spacer(Modifier.height(2.dp))
            Text(target, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            if (r.operation == LibManagementOperation.RENEW && r.renewEndLabel.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "续约至 " + r.renewEndLabel,
                    fontSize = 12.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
            if (guard.message.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(guard.message, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "为避免重复操作，解除拦截前不会再次发送管理操作或预约请求。请先只读查询“我的预约”核验。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = c.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(
                    if (canClear) "重新查询我的预约" else "查询我的预约",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onQuery)
                        .padding(vertical = 4.dp),
                )
                if (canClear) {
                    Text(
                        "已核对，解除操作拦截",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onClear)
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ManagementRenewOptionsDialog(
    selection: LibManagementSelection,
    submitting: Boolean,
    onSelect: (LibTimeOption) -> Unit,
    onRetry: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val r = selection.reservation
    MiuixAlertDialog(
        show = true,
        title = "选择续约时间",
        summary = reservationTargetSummary(r),
        confirmText = "关闭",
        onConfirm = onDismissRequest,
        dismissText = null,
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "以下时间由图书馆系统返回，请选择续约后的结束时间。",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = c.onSurfaceVariantSummary,
            )
            when {
                selection.loadingRenewOptions -> LoadingRow("正在读取可续约时间…")
                selection.renewOptionsError != null -> DialogRetryMessage(
                    message = selection.renewOptionsError,
                    onRetry = onRetry,
                )
                selection.renewOptions.isEmpty() -> DialogHint("暂无可续约时间")
                else -> TimeOptionGrid(
                    options = selection.renewOptions,
                    selected = selection.selectedRenewOption,
                    enabled = { option ->
                        !submitting && option.id.isNotBlank() && option.submissionValue != "-1" &&
                            option.label != "现在"
                    },
                    onSelect = onSelect,
                )
            }
        }
    }
}

@Composable
private fun ManagementConfirmDialog(
    state: LibManagementState,
    selection: LibManagementSelection,
    onReturn: () -> Unit,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val r = selection.reservation
    val op = selection.operation
    MiuixAlertDialog(
        show = true,
        title = managementConfirmTitle(op),
        summary = "请核对本次操作的对象和结果。",
        confirmText = if (state.submitting) "提交中…" else managementConfirmButton(op),
        onConfirm = onConfirm,
        dismissText = if (state.submitting) null else if (op == LibManagementOperation.RENEW) "返回修改" else "取消",
        onDismissClick = onReturn,
        onDismissRequest = onDismissRequest,
        danger = op == LibManagementOperation.CANCEL || op == LibManagementOperation.END,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            ConfirmRow("操作", op.title)
            ConfirmRow("座位", reservationLocationText(r))
            ConfirmRow("日期", shortDateLabel(r.date))
            ConfirmRow("时段", listOf(r.begin, r.end).filter { it.isNotBlank() }.joinToString(" – "))
            if (op == LibManagementOperation.RENEW) {
                ConfirmRow("续约至", selection.selectedRenewOption?.label.orEmpty())
            }
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    managementConfirmNotice(op),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
            if (state.submitting) {
                LoadingRow("正在核验并提交一次操作，请勿重复点击…")
            }
        }
    }
}

@Composable
private fun BookingTimeDialog(
    state: LibReservationState,
    onStartSelected: (LibTimeOption) -> Unit,
    onEndSelected: (LibTimeOption) -> Unit,
    onRetryStart: () -> Unit,
    onRetryEnd: () -> Unit,
    onNext: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val seat = state.seat
    val summary = listOf(
        shortDateLabel(state.date),
        floorPrefix(state.floor) + state.roomName.ifBlank { "阅览室" },
        "座位 " + seat?.number.orEmpty(),
    ).filter { it.isNotBlank() }.joinToString(" · ")
    MiuixAlertDialog(
        show = true,
        title = "选择预约时段",
        summary = summary,
        confirmText = "下一步",
        onConfirm = onNext,
        dismissText = "取消",
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text("开始时间", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.onSurfaceVariantSummary)
            when {
                state.startLoading -> LoadingRow("正在读取开始时间…")
                state.startError != null -> DialogRetryMessage(
                    message = state.startError,
                    onRetry = onRetryStart,
                )
                state.startOptions.isEmpty() -> DialogHint("暂无可选开始时间")
                else -> TimeOptionGrid(
                    options = state.startOptions,
                    selected = state.selectedStart,
                    enabled = { it.submissionValue != null },
                    onSelect = onStartSelected,
                )
            }

            if (state.selectedStart != null) {
                Spacer(Modifier.height(2.dp))
                Text("结束时间", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.onSurfaceVariantSummary)
                when {
                    state.endLoading -> LoadingRow("正在读取结束时间…")
                    state.endError != null -> DialogRetryMessage(
                        message = state.endError,
                        onRetry = onRetryEnd,
                    )
                    state.endOptions.isEmpty() -> DialogHint("暂无可选结束时间")
                    else -> TimeOptionGrid(
                        options = state.endOptions,
                        selected = state.selectedEnd,
                        enabled = { option ->
                            option.submissionValue != null && option.submissionValue != "-1"
                        },
                        onSelect = onEndSelected,
                    )
                }
            }

            state.selectionMessage?.let { message ->
                Text(message, fontSize = 12.sp, lineHeight = 18.sp, color = c.error)
            }
        }
    }
}

@Composable
private fun BookingConfirmDialog(
    state: LibReservationState,
    onReturn: () -> Unit,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    MiuixAlertDialog(
        show = true,
        title = "确认预约",
        summary = "请核对日期、阅览室、座位和时段。",
        confirmText = if (state.submitting) "提交中…" else "确认预约",
        onConfirm = onConfirm,
        dismissText = if (state.submitting) null else "返回修改",
        onDismissRequest = onDismissRequest,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            ConfirmRow("日期", shortDateLabel(state.date))
            ConfirmRow("阅览室", floorPrefix(state.floor) + state.roomName.ifBlank { "阅览室" })
            ConfirmRow("座位", state.seat?.number.orEmpty())
            ConfirmRow(
                "时段",
                (state.selectedStart?.label.orEmpty() + " – " + state.selectedEnd?.label.orEmpty()).trim(),
            )
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    "预约成功后，请在预约开始后到馆通过闸机或自助预约机线下签到。本应用不提供代签到；未按时签到可能产生违约记录。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
            if (state.submitting) {
                LoadingRow("正在校验并提交，请勿重复操作…")
            }
        }
    }
}

@Composable
private fun ConfirmRow(label: String, value: String) {
    val c = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 12.sp, color = c.onSurfaceVariantSummary, modifier = Modifier.width(52.dp))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = c.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TimeOptionGrid(
    options: List<LibTimeOption>,
    selected: LibTimeOption?,
    enabled: (LibTimeOption) -> Boolean,
    onSelect: (LibTimeOption) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { option ->
                    TimeOptionChip(
                        label = option.label,
                        selected = selected?.id == option.id && selected.label == option.label,
                        enabled = enabled(option),
                        onClick = { onSelect(option) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TimeOptionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.primary else c.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                !enabled -> c.disabledOnSurface
                selected -> c.onPrimary
                else -> c.onSurface
            },
        )
    }
}

@Composable
private fun DialogRetryMessage(message: String, onRetry: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(message, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
        Text(
            "重试",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = c.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRetry)
                .padding(vertical = 3.dp),
        )
    }
}

@Composable
private fun DialogHint(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
private fun TabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    Box(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.primary else c.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) c.onPrimary else c.onSurface,
        )
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun NoticeCard(title: String, body: String, onRetry: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
            if (body.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(body, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "重试",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = c.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRetry)
                    .padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun RoomCard(room: LibRoomStats, onClick: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp), onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        room.room.ifBlank { "阅览室" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        floorPrefix(room.floor) + "共 " + room.totalSeats + " 座",
                        fontSize = 11.sp,
                        color = c.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    if (room.free > 0) "空闲 " + room.free else "已满",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (room.free > 0) c.primary else c.onSurfaceVariantSummary,
                )
                Text(" ›", fontSize = 14.sp, color = c.onSurfaceVariantSummary)
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(c.surfaceContainerHigh),
            ) {
                val fraction = if (room.totalSeats > 0) {
                    (room.free.toFloat() / room.totalSeats.toFloat()).coerceIn(0f, 1f)
                } else 0f
                if (fraction > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(c.primary),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeatFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    Box(
        modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.primary else c.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) c.onPrimary else c.onSurface,
        )
    }
}

@Composable
private fun ChunkedSeatGrid(
    seats: List<LibSeat>,
    bookingEnabled: Boolean,
    onSeatClick: (LibSeat) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        seats.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { seat ->
                    SeatCell(
                        seat = seat,
                        enabled = bookingEnabled && seat.available && !seat.local,
                        onClick = { onSeatClick(seat) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SeatCell(
    seat: LibSeat,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SeatTile(seat, enabled, onClick, modifier.height(58.dp))
}

private enum class SeatVisualState {
    FREE,
    AWAY,
    OCCUPIED,
    DISABLED,
    LOCAL,
}

private data class SeatAppearance(
    val background: Color,
    val foreground: Color,
    val border: Color,
    val statusText: String?,
    val hatched: Boolean = false,
)

private fun seatVisualState(seat: LibSeat): SeatVisualState = when {
    !seat.enabled -> SeatVisualState.DISABLED
    seat.local -> SeatVisualState.LOCAL
    seat.available -> SeatVisualState.FREE
    seat.status == "AWAY" -> SeatVisualState.AWAY
    else -> SeatVisualState.OCCUPIED
}

@Composable
private fun seatAppearance(state: SeatVisualState): SeatAppearance {
    val c = MiuixTheme.colorScheme
    val dark = c.surface.luminance() < 0.5f
    return when (state) {
        SeatVisualState.FREE -> SeatAppearance(
            background = c.primary.copy(alpha = if (dark) 0.24f else 0.16f),
            foreground = c.primary,
            border = c.primary.copy(alpha = 0.55f),
            statusText = null,
        )
        SeatVisualState.AWAY -> SeatAppearance(
            background = if (dark) Color(0xFF4A3700) else Color(0xFFFFEAB0),
            foreground = if (dark) Color(0xFFFFD166) else Color(0xFF7A4A00),
            border = if (dark) Color(0xFFE1AB24) else Color(0xFFC98A00),
            statusText = "暂离",
        )
        SeatVisualState.OCCUPIED -> SeatAppearance(
            background = c.errorContainer,
            foreground = c.onErrorContainer,
            border = c.error.copy(alpha = 0.72f),
            statusText = "占用",
        )
        SeatVisualState.DISABLED -> SeatAppearance(
            background = c.surfaceContainerHigh,
            foreground = c.onSurfaceVariantSummary,
            border = c.onSurfaceVariantSummary.copy(alpha = 0.55f),
            statusText = "停用",
            hatched = true,
        )
        SeatVisualState.LOCAL -> SeatAppearance(
            background = c.surfaceContainerHigh,
            foreground = c.onSurfaceVariantSummary,
            border = c.onSurfaceVariantSummary.copy(alpha = 0.38f),
            statusText = "馆内",
        )
    }
}

@Composable
private fun SeatTile(
    seat: LibSeat,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val state = seatVisualState(seat)
    val appearance = seatAppearance(state)
    val shape = RoundedCornerShape(8.dp)
    val hasAttr = seat.window || seat.power || seat.computer
    Box(
        modifier
            .clip(shape)
            .background(appearance.background)
            .border(1.dp, appearance.border, shape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        if (appearance.hatched) {
            SeatHatch(Modifier.fillMaxSize(), appearance.border.copy(alpha = 0.24f))
        }
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                seat.number,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = if (state == SeatVisualState.FREE) FontWeight.SemiBold else FontWeight.Medium,
                color = appearance.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            appearance.statusText?.let { status ->
                Spacer(Modifier.height(1.dp))
                Text(
                    status,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = appearance.foreground,
                    maxLines = 1,
                )
            }
            if (hasAttr) {
                Spacer(Modifier.height(1.dp))
                SeatAttrIcons(seat, appearance.foreground.copy(alpha = 0.86f), iconSize = 12.dp, gap = 2.dp)
            }
        }
    }
}

@Composable
private fun SeatHatch(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val stroke = 1.dp.toPx()
        val gap = 7.dp.toPx()
        var x = -size.height
        while (x <= size.width) {
            drawLine(
                color = color,
                start = Offset(x, size.height),
                end = Offset(x + size.height, 0f),
                strokeWidth = stroke,
            )
            x += gap
        }
    }
}

/** 座位属性小图标：窗户=靠窗，电源，电脑 */
@Composable
private fun SeatAttrIcons(seat: LibSeat, tint: Color, iconSize: Dp, gap: Dp) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (seat.window) WindowGlyph(Modifier.size(iconSize), tint)
        if (seat.power) Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Power),
            contentDescription = "电源",
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
        if (seat.computer) Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Computer),
            contentDescription = "电脑",
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 窗户矢量小图标：外框 + 十字窗格 */
@Composable
private fun WindowGlyph(modifier: Modifier = Modifier, tint: Color) {
    Canvas(modifier) {
        val stroke = 1.15.dp.toPx()
        val w = size.width
        val h = size.height
        val inset = stroke / 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(inset, inset),
            size = Size(w - stroke, h - stroke),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
            style = Stroke(stroke),
        )
        drawLine(tint, Offset(w / 2f, inset), Offset(w / 2f, h - inset), strokeWidth = stroke)
        drawLine(tint, Offset(inset, h / 2f), Offset(w - inset, h / 2f), strokeWidth = stroke)
    }
}

@Composable
private fun AttrLegend() {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WindowGlyph(Modifier.size(12.dp), c.onSurfaceVariantSummary)
        Spacer(Modifier.width(4.dp))
        Text("靠窗", fontSize = 10.sp, color = c.onSurfaceVariantSummary)
        Spacer(Modifier.width(14.dp))
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Power),
            contentDescription = null,
            tint = c.onSurfaceVariantSummary,
            modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text("电源", fontSize = 10.sp, color = c.onSurfaceVariantSummary)
        Spacer(Modifier.width(14.dp))
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Computer),
            contentDescription = null,
            tint = c.onSurfaceVariantSummary,
            modifier = Modifier.size(12.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text("电脑", fontSize = 10.sp, color = c.onSurfaceVariantSummary)
    }
}

@Composable
private fun LegendDot(label: String, state: SeatVisualState) {
    val appearance = seatAppearance(state)
    val shape = RoundedCornerShape(4.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(14.dp)
                .clip(shape)
                .background(appearance.background)
                .border(1.dp, appearance.border, shape),
        ) {
            if (appearance.hatched) {
                SeatHatch(Modifier.fillMaxSize(), appearance.border.copy(alpha = 0.24f))
            }
        }
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 10.sp, color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.3f)),
    )
}

@Composable
private fun EmptyCard(text: String) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Text(
            text,
            fontSize = 13.sp,
            color = c.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        )
    }
}

@Composable
private fun LibraryProfileCard(user: LibUser, currentCount: Int, historyCount: Int) {
    val c = MiuixTheme.colorScheme
    val displayName = user.name.ifBlank { user.username }.ifBlank { "同学" }
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(c.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        displayName.take(1),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.primary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        displayName,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (user.username.isNotBlank() && user.username != displayName) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            user.username,
                            fontSize = 12.sp,
                            color = c.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(c.dividerLine.copy(alpha = 0.3f)),
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                ProfileStat("当前预约", currentCount.toString(), Modifier.weight(1f))
                ProfileStat("历史记录", historyCount.toString(), Modifier.weight(1f))
                ProfileStat(
                    "违约次数",
                    user.violationCount.toString(),
                    Modifier.weight(1f),
                    warn = user.violationCount > 0,
                )
            }
        }
    }
}

@Composable
private fun ProfileStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    warn: Boolean = false,
) {
    val c = MiuixTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (warn) c.error else c.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 11.sp, color = c.onSurfaceVariantSummary)
    }
}

@Composable
private fun StatusBadge(status: String, large: Boolean = false) {
    val c = MiuixTheme.colorScheme
    val s = status.uppercase()
    val active = s in setOf("RESERVE", "CHECK_IN", "AWAY")
    val warn = s in setOf("MISS", "INCOMPLETE")
    val bg = when {
        active -> c.primary.copy(alpha = 0.16f)
        warn -> c.error.copy(alpha = 0.12f)
        else -> c.surfaceContainerHigh
    }
    val fg = when {
        active -> c.primary
        warn -> c.error
        else -> c.onSurfaceVariantSummary
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(if (large) 8.dp else 6.dp))
            .background(bg)
            .padding(
                horizontal = if (large) 10.dp else 8.dp,
                vertical = if (large) 5.dp else 3.dp,
            ),
    ) {
        Text(
            reservationStatusLabel(status),
            fontSize = if (large) 12.sp else 11.sp,
            fontWeight = if (large) FontWeight.Medium else FontWeight.Normal,
            color = fg,
        )
    }
}

@Composable
private fun CurrentReservationCard(
    r: LibReservation,
    actionsEnabled: Boolean,
    onAction: (LibManagementOperation) -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val s = r.status.uppercase()
    val active = s.isBlank() || s in setOf("RESERVE", "CHECK_IN", "AWAY")
    val operations = if (r.id.isBlank()) {
        emptyList()
    } else {
        LibReservationManagementProtocol.supportedOperations(r.status)
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = if (active) c.primary.copy(alpha = 0.10f) else c.surfaceContainer,
            contentColor = c.onSurface,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    reservationTitle(r),
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (r.status.isNotBlank()) {
                    Spacer(Modifier.width(10.dp))
                    StatusBadge(r.status, large = true)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                reservationTimeText(r),
                fontSize = 13.sp,
                color = c.onSurfaceVariantSummary,
            )
            val awayText = listOf(
                if (r.awayBegin.isNotBlank()) "暂离 " + r.awayBegin else "",
                if (r.awayEnd.isNotBlank()) "返回 " + r.awayEnd else "",
            ).filter { it.isNotBlank() }.joinToString(" · ")
            if (awayText.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    awayText,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
            if (r.message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(r.message, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            }
            if (operations.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    operations.forEach { operation ->
                        ManagementActionChip(
                            operation = operation,
                            enabled = actionsEnabled,
                            onClick = { onAction(operation) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagementActionChip(
    operation: LibManagementOperation,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    val destructive = operation == LibManagementOperation.CANCEL ||
        operation == LibManagementOperation.END
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            operation.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = when {
                !enabled -> c.disabledOnSurface
                destructive -> c.error
                else -> c.primary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun ReservationRow(r: LibReservation) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                reservationTitle(r),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                reservationTimeText(r),
                fontSize = 12.sp,
                color = c.onSurfaceVariantSummary,
            )
        }
        if (r.status.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            StatusBadge(r.status)
        }
    }
}

@Composable
private fun ViolationRow(v: LibViolation) {
    val c = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            violationTypeLabel(v.type),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = c.onSurface,
        )
        val sub = listOf(if (v.date.isNotBlank()) shortDateLabel(v.date) else "", v.reason)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(sub, fontSize = 12.sp, lineHeight = 17.sp, color = c.onSurfaceVariantSummary)
        }
    }
}

private fun reservationLocationText(r: LibReservation): String =
    r.location.ifBlank { if (r.seatNumber.isNotBlank()) "座位 " + r.seatNumber else "图书馆座位" }

private fun reservationTargetSummary(r: LibReservation): String =
    listOf(
        shortDateLabel(r.date),
        listOf(r.begin, r.end).filter { it.isNotBlank() }.joinToString(" – "),
        reservationLocationText(r),
    ).filter { it.isNotBlank() }.joinToString(" · ")

private fun managementConfirmTitle(operation: LibManagementOperation): String = when (operation) {
    LibManagementOperation.CANCEL -> "确认取消预约"
    LibManagementOperation.LEAVE -> "确认暂离"
    LibManagementOperation.RETURN -> "确认返回场馆"
    LibManagementOperation.END -> "确认提前结束"
    LibManagementOperation.RENEW -> "确认续约"
}

private fun managementConfirmButton(operation: LibManagementOperation): String = when (operation) {
    LibManagementOperation.CANCEL -> "确认取消预约"
    LibManagementOperation.LEAVE -> "确认暂离"
    LibManagementOperation.RETURN -> "确认返回"
    LibManagementOperation.END -> "确认结束使用"
    LibManagementOperation.RENEW -> "确认续约"
}

private fun managementConfirmNotice(operation: LibManagementOperation): String = when (operation) {
    LibManagementOperation.CANCEL ->
        "取消后该预约将失效，如需使用需重新预约。首次到馆签到仍需通过闸机或自助预约机完成。"
    LibManagementOperation.LEAVE ->
        "暂离后请留意场馆暂离时限，超时可能产生违约记录。本应用不代签到。"
    LibManagementOperation.RETURN ->
        "返回用于暂离后恢复使用；首次到馆签到仍需通过闸机或自助预约机完成。"
    LibManagementOperation.END ->
        "提前结束后本时段预约将关闭。首次到馆签到仍需通过闸机或自助预约机完成。"
    LibManagementOperation.RENEW ->
        "续约结束时间来自图书馆系统当前有效选项；首次到馆签到仍需线下完成。"
}

private fun reservationTitle(r: LibReservation): String =
    reservationLocationText(r)

private fun reservationTimeText(r: LibReservation): String {
    val date = if (r.date.isNotBlank()) shortDateLabel(r.date) else ""
    val time = listOf(r.begin, r.end).filter { it.isNotBlank() }.joinToString(" – ")
    return listOf(date, time).filter { it.isNotBlank() }.joinToString("  ")
}

private fun floorPrefix(floor: Int): String = if (floor > 0) floor.toString() + " 层 · " else ""

/** 和 SPA 一样带 begin：今天从当前时刻起算，其它日期从开馆 06:00 起算 */
private fun layoutBeginMinutes(date: String): Int {
    if (date != LocalDate.now().toString()) return 6 * 60
    val now = LocalTime.now()
    return maxOf(6 * 60, now.hour * 60 + now.minute)
}

private fun shortDateLabel(raw: String): String = runCatching {
    val d = LocalDate.parse(raw)
    val week = "周" + "一二三四五六日"[d.dayOfWeek.value - 1]
    d.monthValue.toString().padStart(2, '0') + "-" + d.dayOfMonth.toString().padStart(2, '0') + " " + week
}.getOrDefault(raw)

private fun reservationStatusLabel(stat: String): String = when (stat.uppercase()) {
    "RESERVE" -> "已预约"
    "CHECK_IN" -> "履约中"
    "AWAY" -> "暂离"
    "COMPLETE" -> "已完成"
    "STOP" -> "已结束"
    "MISS" -> "失约"
    "CANCEL" -> "已取消"
    "INCOMPLETE" -> "早退"
    else -> stat.ifBlank { "—" }
}

private fun violationTypeLabel(type: String): String = when (type.uppercase()) {
    "RETURN_WITHOUT_AWAY" -> "单向闸机违约"
    "NO_USER_MANUAL_END" -> "未强制签退"
    "MISS" -> "迟到"
    "INCOMPLETE" -> "早退"
    "GENERAL" -> "其他违约"
    else -> type.ifBlank { "违约记录" }
}
