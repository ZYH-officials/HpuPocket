package com.hpu.timetable.ui.exam

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.ui.MiuixAlertDialog
import com.hpu.timetable.data.ExamItem
import com.hpu.timetable.data.auth.PersistCookieJar
import com.hpu.timetable.data.jw.JwClient
import com.hpu.timetable.ui.MiuixPageScaffold
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** 考试安排页（从首页快捷入口进入） */
@Composable
fun ExamScreen(
    exams: List<ExamItem>,
    onBack: () -> Unit,
    onUpdate: (List<ExamItem>) -> Unit,
) {
    val ctx = LocalContext.current
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pasting by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }

    suspend fun refresh(allowLogin: Boolean) {
        if (refreshing) return
        refreshing = true
        notice = null
        try {
            com.hpu.timetable.data.auth.SessionGate.run(ctx, allowLogin, notifyGlobal = false) {
                JwClient(PersistCookieJar(ctx)).fetchExams().getOrThrow()
            }.onSuccess { list ->
                if (list.isNotEmpty()) onUpdate(list)
                else notice = if (exams.isEmpty()) "本次未获取到考试安排" else "本次未获取到考试安排，仍显示上次数据"
            }.onFailure { e ->
                notice = when (e) {
                    is com.hpu.timetable.data.auth.SessionExpiredException -> "登录验证未通过，请点刷新重试"
                    is com.hpu.timetable.data.auth.RateLimitedException -> "教务请求较频繁，请稍后重试"
                    else -> "考试安排加载失败，请稍后重试"
                }
            }
        } finally { refreshing = false }
    }
    LaunchedEffect(Unit) { refresh(false) }

    MiuixPageScaffold(
        title = "考试安排",
        onBack = onBack,
        actions = {
            IconButton(onClick = { input = ""; pasting = true }) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Edit),
                    contentDescription = "粘贴",
                    tint = c.onSurfaceVariantSummary,
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(
                onClick = { scope.launch { refresh(true) } },
                enabled = !refreshing,
            ) {
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新",
                        tint = c.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { padding, scrollMod ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().overScrollVertical().then(scrollMod),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 28.dp,
                start = 12.dp,
                end = 12.dp,
            ),
        ) {
            notice?.let { text ->
                item(key = "notice") {
                    Text(
                        text,
                        fontSize = 12.sp,
                        color = c.onBackgroundVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
            if (exams.isEmpty()) {
                item(key = "empty") {
                    Card(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (refreshing) "正在加载考试安排…" else "尚无可显示的考试安排",
                                fontSize = 13.sp,
                                color = c.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            } else {
                items(exams) { e ->
                    val days = runCatching {
                        java.time.temporal.ChronoUnit.DAYS.between(
                            java.time.LocalDate.now(), java.time.LocalDate.parse(e.date),
                        )
                    }.getOrNull()
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    e.course,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = c.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (days != null && days in 0..10) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                if (days <= 3) c.errorContainer
                                                else c.primary.copy(alpha = 0.14f)
                                            )
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            if (days == 0L) "今天" else "还有 " + days + " 天",
                                            fontSize = 10.sp,
                                            color = if (days <= 3) c.onErrorContainer else c.primary,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                e.type,
                                fontSize = 12.sp,
                                color = c.onSurfaceVariantSummary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (e.isScheduled) e.date + " " + e.timeRange + " · " + e.place
                                else "时间地点待安排",
                                fontSize = 12.sp,
                                color = c.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }

    if (pasting) {
        MiuixAlertDialog(
            show = true,
            title = "粘贴考试页面 HTML",
            summary = "浏览器打开「我的考试」→ 查看网页源代码 → 全选复制 → 粘到这里",
            confirmText = "解析",
            onConfirm = {
                val parsed = com.hpu.timetable.data.jw.ExamParser.parse(input)
                if (parsed.isNotEmpty()) {
                    onUpdate(parsed)
                    notice = "已从粘贴内容更新 " + parsed.size + " 条考试"
                } else {
                    notice = "没解析到考试数据"
                }
                pasting = false
            },
            onDismissRequest = { pasting = false },
        ) {
            TextField(
                value = input,
                onValueChange = { input = it },
                label = "HTML",
                minLines = 4,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
