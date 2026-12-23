package com.hpu.timetable.ui.room

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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

private val WEEK_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val SLOT_LABELS = listOf("1-2", "3-4", "6-7", "8-9", "10-11")
private val SLOT_TIMES = listOf(
    "08:00", "10:00", "14:30", "16:30", "19:00",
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

                rooms != null -> Matrix(rooms!!)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Matrix(rooms: List<RoomDay>) {
    val c = MiuixTheme.colorScheme
    // 表头
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            "教室",
            fontSize = 10.sp,
            color = c.onBackgroundVariant,
            modifier = Modifier.weight(2.3f),
        )
        SLOT_LABELS.forEachIndexed { i, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = c.onBackground)
                Text(
                    SLOT_TIMES[i],
                    fontSize = 10.sp,
                    color = c.onBackgroundVariant,
                )
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.dividerLine.copy(alpha = 0.4f)))
    Spacer(Modifier.height(4.dp))

    rooms.forEach { r ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(2.3f)) {
                // 教室名里的括号备注（如「高级型智慧教室」）挪到副标题，主标题只留房号
                val note = if (r.name.contains("（")) r.name.substringAfter("（").removeSuffix("）") else ""
                Text(
                    r.name.substringBefore("（"),
                    fontSize = 11.sp,
                    color = c.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    r.capacity.takeIf { it.isNotBlank() && it != "0" }?.let { it + " 座" },
                    note.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        sub,
                        fontSize = 10.sp,
                        color = c.onBackgroundVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            r.free.forEach { free ->
                Box(Modifier.weight(1f).padding(horizontal = 2.dp)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (free) Color(0xFF5FB878).copy(alpha = 0.85f)
                                else c.surfaceContainerHigh
                            )
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF5FB878).copy(alpha = 0.85f))
        )
        Spacer(Modifier.width(5.dp))
        Text("空闲", fontSize = 10.sp, color = c.onBackgroundVariant)
        Spacer(Modifier.width(14.dp))
        Box(
            Modifier.size(10.dp).clip(RoundedCornerShape(3.dp))
                .background(c.surfaceContainerHigh)
        )
        Spacer(Modifier.width(5.dp))
        Text("有课", fontSize = 10.sp, color = c.onBackgroundVariant)
    }
    Spacer(Modifier.height(4.dp))
    Text(
        "共 " + rooms.size + " 间 · 只列有空的教室",
        fontSize = 11.sp,
        color = c.onBackgroundVariant,
    )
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
