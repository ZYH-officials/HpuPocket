package com.hpu.timetable.ui.room

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.Building
import com.hpu.timetable.data.RoomDay
import com.hpu.timetable.data.auth.PersistCookieJar
import com.hpu.timetable.data.jw.JwClient
import com.hpu.timetable.ui.MiuixPageScaffold
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.LocalTime

private val WEEK_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val SLOT_LABELS = listOf("1-2", "3-4", "6-7", "8-9", "10-11")
private val SLOT_TIMES = listOf(
    "08:00", "10:00", "14:30", "16:30", "19:00",
)
private val SLOT_RANGES = listOf(
    8 * 60..9 * 60 + 40,
    10 * 60..11 * 60 + 40,
    14 * 60 + 30..16 * 60 + 10,
    16 * 60 + 30..18 * 60 + 10,
    19 * 60..20 * 60 + 40,
)

/** 空闲教室：先选楼，再看那天这栋楼每间教室哪几节空 */
@Composable
fun FreeRoomScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = MiuixTheme.colorScheme
    val client = remember { JwClient(PersistCookieJar(ctx)) }
    var buildings by remember { mutableStateOf<List<Building>>(emptyList()) }
    var building by remember { mutableStateOf<Building?>(null) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var rooms by remember { mutableStateOf<List<RoomDay>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    // 本次请求是否绕过缓存：只有点「刷新」才置 true，换楼/换日期都用 10 分钟内的缓存
    var force by remember { mutableStateOf(false) }

    fun errText(e: Throwable): String = when (e) {
        is com.hpu.timetable.data.auth.ReloginCooldownException ->
            "刚重登过，" + e.waitSeconds + " 秒后再试"
        is com.hpu.timetable.data.auth.SessionExpiredException ->
            "登录已过期，点刷新重登"
        is com.hpu.timetable.data.auth.RateLimitedException ->
            "教务限流，请 30 秒后再试"
        else -> e.message ?: "未知错误"
    }

    // 一次刷新 = 串行做完「楼列表 → 房间数据」，只用一个 effect，避免两个 effect 互相覆盖。
    // 换教学楼 / 换日期都是改状态 + tick++，统一从这里重跑。
    LaunchedEffect(tick) {
        loading = true
        error = null
        rooms = null
        val allowLogin = tick > 0
        val bypassCache = force
        force = false

        if (buildings.isEmpty()) {
            val r = com.hpu.timetable.data.auth.SessionGate
                .run(ctx, allowLogin = allowLogin, notifyGlobal = false) {
                    client.fetchBuildings().getOrThrow()
                }
            r.onSuccess { list ->
                buildings = list
                if (building == null) {
                    building = list.firstOrNull { it.name.contains("3号教学楼") } ?: list.firstOrNull()
                }
            }.onFailure { e ->
                error = errText(e)
                loading = false
                return@LaunchedEffect
            }
        }

        val b = building
        if (b == null) {
            error = "没取到教学楼列表，点刷新重试"
            loading = false
            return@LaunchedEffect
        }

        com.hpu.timetable.data.auth.SessionGate
            .run(ctx, allowLogin = true, notifyGlobal = false) {
                client.fetchRoomDay(b.id, date, force = bypassCache).getOrThrow()
            }
            .onSuccess { rooms = it }
            .onFailure { e -> error = errText(e) }
        loading = false
    }

    val buildingItems = if (buildings.isEmpty()) {
        listOf(
            when {
                loading -> "加载中…"
                error != null -> "加载失败"
                else -> "暂不可用"
            }
        )
    } else {
        buildings.map { it.name }
    }

    MiuixPageScaffold(
        title = "空闲教室",
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { force = true; tick++ },
                enabled = !loading,
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新空闲教室",
                        tint = c.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { padding, scrollMod ->
        Column(
            Modifier
                .fillMaxSize()
                .then(scrollMod)
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(4.dp))

            // 教学楼
            Card(Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    title = "教学楼",
                    items = buildingItems,
                    selectedIndex = buildings.indexOfFirst { it.id == building?.id }.coerceAtLeast(0),
                    enabled = buildings.isNotEmpty(),
                    onSelectedIndexChange = { i ->
                        buildings.getOrNull(i)?.let { building = it; tick++ }
                    },
                )
            }
            Spacer(Modifier.height(8.dp))

            // 日期
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { date = date.minusDays(1); tick++ },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("‹", fontSize = 20.sp, color = c.primary)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            date.monthValue.toString() + " 月 " + date.dayOfMonth + " 日 · " +
                                WEEK_CN[date.dayOfWeek.value - 1],
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.onSurface,
                        )
                        Text(
                            "按 5 个大节",
                            fontSize = 10.sp,
                            color = c.onSurfaceVariantSummary,
                        )
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { date = date.plusDays(1); tick++ },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("›", fontSize = 20.sp, color = c.primary)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            when {
                loading -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在查询…", fontSize = 12.sp, color = c.onBackgroundVariant)
                }

                error != null -> RoomNoticeCard("查询失败", error ?: "", { tick++ })

                rooms != null && rooms!!.isEmpty() -> RoomNoticeCard(
                    "这天没有空闲教室",
                    "换个日期或楼看看",
                    null,
                )

                rooms != null -> Matrix(rooms!!, isToday = date == LocalDate.now())
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Matrix(rooms: List<RoomDay>, isToday: Boolean = false) {
    val c = MiuixTheme.colorScheme
    val nowSlot = if (isToday) {
        val minutes = LocalTime.now().let { it.hour * 60 + it.minute }
        SLOT_RANGES.indexOfFirst { minutes in it }
    } else -1
    val totalFreeSlots = rooms.sumOf { r -> r.free.count { it } }
    val fullFree = rooms.count { r -> r.free.isNotEmpty() && r.free.all { it } }

    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        rooms.size.toString() + " 间教室有空",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        totalFreeSlots.toString() + " 个空闲节次" +
                            if (fullFree > 0) " · " + fullFree + " 间全天空闲" else "",
                        fontSize = 11.sp,
                        color = c.onSurfaceVariantSummary,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(c.primary),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("空闲", fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(c.surfaceContainerHigh),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("有课", fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                }
            }
            Spacer(Modifier.height(12.dp))

            // 表头
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(
                    "教室",
                    fontSize = 10.sp,
                    color = c.onSurfaceVariantSummary,
                    modifier = Modifier.weight(2.6f).padding(start = 4.dp),
                )
                SLOT_LABELS.forEachIndexed { i, label ->
                    val active = i == nowSlot
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) c.primary else c.onSurface,
                        )
                        Text(
                            SLOT_TIMES[i],
                            fontSize = 10.sp,
                            color = if (active) c.primary else c.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

            rooms.forEachIndexed { index, r ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .height(1.dp)
                            .background(c.dividerLine.copy(alpha = 0.25f)),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(2.6f).padding(start = 4.dp, end = 4.dp)) {
                        // 教室名里的括号备注（如「高级型智慧教室」）挪到副标题，主标题只留房号
                        val note = if (r.name.contains("（")) r.name.substringAfter("（").removeSuffix("）") else ""
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                r.name.substringBefore("（"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (r.free.isNotEmpty() && r.free.all { it }) {
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(c.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text("全空", fontSize = 10.sp, color = c.primary)
                                }
                            }
                        }
                        Spacer(Modifier.height(1.dp))
                        val sub = listOfNotNull(
                            "空 " + r.free.count { it } + " 节",
                            r.capacity.takeIf { it.isNotBlank() && it != "0" }?.let { it + " 座" },
                            note.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        Text(
                            sub,
                            fontSize = 10.sp,
                            color = c.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    r.free.forEach { free ->
                        Box(Modifier.weight(1f).padding(horizontal = 2.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (free) c.primary else c.surfaceContainerHigh),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "共 " + rooms.size + " 间 · 只列有空的教室" +
                    if (nowSlot >= 0) " · 当前第 " + (nowSlot + 1) + " 大节" else "",
                fontSize = 11.sp,
                color = c.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun RoomNoticeCard(title: String, body: String, onRetry: (() -> Unit)?) {
    val c = MiuixTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = c.secondaryContainer.copy(alpha = 0.6f),
            contentColor = c.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                body,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = c.onSecondaryContainer.copy(alpha = 0.85f),
            )
            if (onRetry != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "重试",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    modifier = Modifier
                        .clickable(onClick = onRetry)
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}
