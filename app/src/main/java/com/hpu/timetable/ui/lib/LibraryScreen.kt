package com.hpu.timetable.ui.lib

import androidx.compose.foundation.background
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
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
import com.hpu.timetable.data.lib.LibFilters
import com.hpu.timetable.data.lib.LibHistory
import com.hpu.timetable.data.lib.LibLayout
import com.hpu.timetable.data.lib.LibReservation
import com.hpu.timetable.data.lib.LibRoomStats
import com.hpu.timetable.data.lib.LibSeat
import com.hpu.timetable.data.lib.LibUser
import com.hpu.timetable.data.lib.LibViolation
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
import java.time.LocalDate
import java.time.LocalTime

private data class MineBundle(
    val user: LibUser,
    val current: List<LibReservation>,
    val history: LibHistory,
    val violations: List<LibViolation>,
)

/** 图书馆只读页：空闲座位查询 + 我的预约/历史/违约 */
@Composable
fun LibraryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = MiuixTheme.colorScheme
    val lib = remember { LibClient(ctx) }
    var tab by remember { mutableIntStateOf(0) }

    var filters by remember { mutableStateOf<LibFilters?>(null) }
    var buildingId by remember { mutableStateOf<String?>(null) }
    var date by remember { mutableStateOf<String?>(null) }
    var rooms by remember { mutableStateOf<List<LibRoomStats>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    var detailRoom by remember { mutableStateOf<LibRoomStats?>(null) }
    var seatFilter by remember { mutableIntStateOf(0) }
    var layout by remember { mutableStateOf<LibLayout?>(null) }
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

    fun errText(e: Throwable): String = when (e) {
        is ReloginCooldownException -> "刚重登过，" + e.waitSeconds + " 秒后再试"
        is SessionExpiredException -> "登录已过期，点刷新重试"
        else -> e.message ?: "未知错误"
    }

    // 场馆/日期 → 阅览室概况
    LaunchedEffect(tick, buildingId, date) {
        if (buildingId == null || date == null) {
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
        loading = true
        error = null
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchRoomStats(buildingId!!, date!!).getOrThrow()
        }.onSuccess { rooms = it }.onFailure { e -> error = errText(e) }
        loading = false
    }

    // 座位图
    LaunchedEffect(detailRoom?.roomId, layoutTick) {
        val room = detailRoom ?: return@LaunchedEffect
        val d = date ?: LocalDate.now().toString()
        layoutLoading = true
        layoutError = null
        layout = null
        SessionGate.run(ctx, allowLogin = true, notifyGlobal = false) {
            lib.fetchLayout(room.roomId, d, layoutBeginMinutes(d)).getOrThrow()
        }.onSuccess { layout = it }.onFailure { e -> layoutError = errText(e) }
        layoutLoading = false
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
        }.onFailure { e -> mineError = errText(e) }
        mineLoading = false
    }

    val busy = if (detailRoom != null) layoutLoading else if (tab == 0) loading else mineLoading

    MiuixPageScaffold(
        title = detailRoom?.room?.ifBlank { "座位图" } ?: "图书馆",
        onBack = {
            if (detailRoom != null) detailRoom = null else onBack()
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
        val room = detailRoom
        if (room != null) {
            val allSeats = layout?.seats.orEmpty()
            val shownSeats = when (seatFilter) {
                1 -> allSeats.filter { it.window }
                2 -> allSeats.filter { it.power }
                3 -> allSeats.filter { it.computer }
                else -> allSeats
            }
            val hasAttrs = allSeats.any { it.window || it.power || it.computer }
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
                            room.room.ifBlank { "阅览室" },
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (layout != null) {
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
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LegendDot("空闲", c.primary.copy(alpha = 0.16f), c.primary)
                            LegendDot("暂离", c.secondaryContainer, c.onSecondaryContainer)
                            LegendDot("占用", c.surfaceContainerHigh, c.onSurfaceVariantSummary)
                            LegendDot("停用", c.surfaceContainerHigh, c.disabledOnSurface)
                        }
                    }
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
                    layout == null || allSeats.isEmpty() ->
                        NoticeCard("暂无座位信息", "这个阅览室当天没有座位图") { layoutTick++ }
                    shownSeats.isEmpty() -> EmptyCard("没有符合条件的座位")
                    else -> {
                        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                            ChunkedSeatGrid(shownSeats)
                        }
                        if (hasAttrs) {
                            Spacer(Modifier.height(10.dp))
                            AttrLegend()
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "仅查看座位状态，不支持预约",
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
                                    buildings.getOrNull(i)?.let { buildingId = it.id }
                                },
                            )
                            OverlayDropdownPreference(
                                title = "日期",
                                items = if (dates.isEmpty()) listOf("加载中…") else dates.map { shortDateLabel(it) },
                                selectedIndex = dates.indexOfFirst { it == date }.coerceAtLeast(0),
                                enabled = dates.isNotEmpty(),
                                onSelectedIndexChange = { i ->
                                    dates.getOrNull(i)?.let { date = it }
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
                                        seatFilter = 0
                                        detailRoom = r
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
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    current.forEach { CurrentReservationCard(it) }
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
private fun ChunkedSeatGrid(seats: List<LibSeat>) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        seats.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { seat -> SeatCell(seat, Modifier.weight(1f)) }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SeatCell(seat: LibSeat, modifier: Modifier = Modifier) {
    SeatTile(seat, modifier.height(42.dp))
}

@Composable
private fun SeatTile(seat: LibSeat, modifier: Modifier) {
    val c = MiuixTheme.colorScheme
    val away = seat.status == "AWAY"
    val bg = when {
        !seat.enabled -> c.surfaceContainerHigh
        seat.available -> c.primary.copy(alpha = 0.16f)
        away -> c.secondaryContainer
        else -> c.surfaceContainerHigh
    }
    val fg = when {
        !seat.enabled -> c.disabledOnSurface
        seat.available -> c.primary
        away -> c.onSecondaryContainer
        else -> c.onSurfaceVariantSummary
    }
    val hasAttr = seat.window || seat.power || seat.computer
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            seat.number,
            fontSize = 11.sp,
            fontWeight = if (seat.available) FontWeight.Medium else FontWeight.Normal,
            color = fg,
            maxLines = 1,
        )
        if (hasAttr) {
            Spacer(Modifier.height(1.dp))
            SeatAttrIcons(seat, fg.copy(alpha = 0.82f), iconSize = 12.dp, gap = 2.dp)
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
private fun LegendDot(label: String, bg: Color, fg: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(bg),
        )
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 11.sp, color = fg)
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
private fun CurrentReservationCard(r: LibReservation) {
    val c = MiuixTheme.colorScheme
    val s = r.status.uppercase()
    val active = s.isBlank() || s in setOf("RESERVE", "CHECK_IN", "AWAY")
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
            if (r.message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(r.message, fontSize = 12.sp, lineHeight = 18.sp, color = c.onSurfaceVariantSummary)
            }
        }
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

private fun reservationTitle(r: LibReservation): String =
    r.location.ifBlank { if (r.seatNumber.isNotBlank()) "座位 " + r.seatNumber else "图书馆座位" }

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
