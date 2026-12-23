package com.hpu.timetable.ui.score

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.ScoreItem
import com.hpu.timetable.data.ScoreResult
import com.hpu.timetable.data.SemesterInfo
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.filterSemestersForEnrollYear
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
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** 成绩页：学期可切换，数据来自教务 person!search.action */
@Composable
fun ScoreScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = MiuixTheme.colorScheme
    val client = remember { JwClient(PersistCookieJar(ctx)) }
    var semesters by remember { mutableStateOf<List<SemesterInfo>>(emptyList()) }
    var selected by remember { mutableStateOf<SemesterInfo?>(null) }
    var result by remember { mutableStateOf<ScoreResult?>(null) }
    var semestersLoading by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }

    // 进页面自动加载：只读，不触发登录
    LaunchedEffect(Unit) {
        com.hpu.timetable.data.auth.SessionGate
            .run(ctx, allowLogin = false, notifyGlobal = false) { client.fetchSemesters().getOrThrow() }
            .onSuccess { list ->
                val filtered = filterSemestersForEnrollYear(list, Settings.enrollYear(ctx))
                semesters = filtered
                semestersLoading = false
                if (selected == null) {
                    selected = filtered.lastOrNull { it.isCurrent } ?: filtered.lastOrNull()
                }
            }
            .onFailure { e ->
                semestersLoading = false
                result = ScoreResult.Fail(
                    if (e is com.hpu.timetable.data.auth.SessionExpiredException)
                        "登录已过期，点刷新重登"
                    else "学期列表读取失败：" + (e.message ?: "未知错误")
                )
            }
    }

    // 刷新时若还没有学期列表，先补一次（只有刷新允许自动重登）
    LaunchedEffect(tick) {
        if (tick > 0 && semesters.isEmpty()) {
            semestersLoading = true
            result = null
            com.hpu.timetable.data.auth.SessionGate
                .run(ctx, allowLogin = true, notifyGlobal = false) { client.fetchSemesters().getOrThrow() }
                .onSuccess { list ->
                    val filtered = filterSemestersForEnrollYear(list, Settings.enrollYear(ctx))
                    semesters = filtered
                    semestersLoading = false
                    if (filtered.isEmpty()) result = null
                    if (selected == null) selected = filtered.lastOrNull { it.isCurrent } ?: filtered.lastOrNull()
                }
                .onFailure { e ->
                    semestersLoading = false
                    result = ScoreResult.Fail(
                        if (e is com.hpu.timetable.data.auth.SessionExpiredException)
                            "登录已过期，点刷新重登"
                        else "学期列表读取失败：" + (e.message ?: "未知错误")
                    )
                }
        }
    }

    // 切学期 / 手动刷新取成绩（只有刷新允许自动重登）。
    // 这里不能顺带拉学期列表：那样会在同一轮里先写 selected、再继续发成绩请求，
    // 而 selected 又是本 effect 的 key，重启后旧的一轮也会把请求发完，
    // 一次点击就打两个成绩请求，教务回「请不要过快点击」（1448 字节 actionError）。
    LaunchedEffect(selected?.id, tick) {
        val s = selected ?: return@LaunchedEffect
        val allowLogin = tick > 0
        loading = true
        result = null
        com.hpu.timetable.data.auth.SessionGate
            .run(ctx, allowLogin = allowLogin, notifyGlobal = false) { client.fetchScores(s.id).getOrThrow() }
            .onSuccess { result = it }
            .onFailure { e ->
                result = ScoreResult.Fail(
                    when (e) {
                        is com.hpu.timetable.data.auth.ReloginCooldownException ->
                            "刚重登过，" + e.waitSeconds + " 秒后再试"
                        is com.hpu.timetable.data.auth.SessionExpiredException ->
                            "登录已过期，点刷新重登"
                        else -> "成绩读取失败：" + (e.message ?: "未知错误")
                    }
                )
            }
        loading = false
    }

    val semesterList = semesters.reversed()
    val semesterItems = if (semesterList.isEmpty()) {
        listOf(
            when {
                semestersLoading -> "加载中…"
                result is ScoreResult.Fail -> "加载失败"
                else -> "暂不可用"
            }
        )
    } else {
        semesterList.map { it.label + if (it.isCurrent) "（当前）" else "" }
    }

    MiuixPageScaffold(
        title = "成绩",
        onBack = onBack,
        actions = {
            IconButton(
                onClick = { tick++ },
                enabled = !loading,
            ) {
                if (loading || com.hpu.timetable.data.auth.SessionGate.relogging) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新成绩",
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
            // 学期选择器
            Card(Modifier.fillMaxWidth()) {
                OverlayDropdownPreference(
                    title = "学年学期",
                    items = semesterItems,
                    selectedIndex = semesterList.indexOfFirst { it.id == selected?.id }.coerceAtLeast(0),
                    enabled = semesterList.isNotEmpty(),
                    onSelectedIndexChange = { i ->
                        semesterList.getOrNull(i)?.let { selected = it }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))

            when (val r = result) {
                null -> when {
                    loading || semestersLoading -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (com.hpu.timetable.data.auth.SessionGate.relogging)
                                "登录已过期，正在重登…"
                            else "正在读取成绩…",
                            fontSize = 12.sp,
                            color = c.onBackgroundVariant,
                        )
                    }
                    semesters.isEmpty() -> ScoreNoticeCard(
                        title = "暂无学期信息",
                        body = "点右上角刷新重试。",
                        action = "重试",
                        onAction = { tick++ },
                    )
                    else -> ScoreEmptyCard("请选择学期")
                }

                is ScoreResult.Ok -> if (r.items.isEmpty()) {
                    ScoreEmptyCard("本学期没有成绩")
                } else {
                    r.items.forEachIndexed { i, s ->
                        ScoreRow(s)
                        if (i != r.items.lastIndex) Spacer(Modifier.height(8.dp))
                    }
                }

                is ScoreResult.EvalRequired -> ScoreNoticeCard(
                    title = "需要先完成评教",
                    body = "先在教务完成评教，再点刷新。",
                )

                is ScoreResult.Fail -> ScoreNoticeCard(
                    title = "成绩没取到",
                    body = r.message,
                    action = "重试",
                    onAction = { tick++ },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ScoreRow(s: ScoreItem) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    s.course,
                    fontSize = 14.sp,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (s.credit.isNotBlank()) {
                    Text(
                        "学分 " + s.credit,
                        fontSize = 11.sp,
                        color = c.onSurfaceVariantSummary,
                    )
                }
            }
            Text(
                s.score,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (s.score.toDoubleOrNull()?.let { it < 60 } == true) c.error else c.primary,
            )
        }
    }
}

@Composable
private fun ScoreEmptyCard(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().padding(vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun ScoreNoticeCard(
    title: String,
    body: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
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
            if (action != null && onAction != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    action,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    modifier = Modifier
                        .clickable(onClick = onAction)
                        .padding(vertical = 4.dp),
                )
            }
        }
    }
}
