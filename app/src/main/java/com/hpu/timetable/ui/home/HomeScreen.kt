package com.hpu.timetable.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.R
import com.hpu.timetable.data.CourseInstance
import com.hpu.timetable.data.ExamItem
import com.hpu.timetable.data.Notice
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.BadgedBox
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.time.LocalDate
import java.time.LocalTime

private val DAY_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val BIG_TIME = listOf("08:00", "10:00", "14:30", "16:30", "19:00")
private val BIG_END = listOf("09:40", "11:40", "16:10", "18:10", "20:40")

@Composable
fun HomeScreen(
    name: String,
    courses: List<CourseInstance>,
    currentWeek: Int,
    onOpenSchedule: () -> Unit,
    onOpenProfile: () -> Unit,
    exams: List<ExamItem> = emptyList(),
    onOpenExams: () -> Unit = {},
    onOpenScores: () -> Unit = {},
    onOpenRooms: () -> Unit = {},
    onOpenHomework: () -> Unit = {},
    onOpenElectricity: () -> Unit = {},
    /** 是否已经配置过作业平台 */
    hwConfigured: Boolean = false,
    /** 未完成作业数；null 表示还没统计过 */
    hwPending: Int? = null,
    hwRefreshing: Boolean = false,
    onRefreshHomework: () -> Unit = {},
    notice: Notice? = null,
    noticeUnread: Boolean = false,
    onOpenNotice: () -> Unit = {},
) {
    val c = MiuixTheme.colorScheme
    var minuteTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            minuteTick++
        }
    }
    val today = remember(minuteTick) { LocalDate.now() }
    val now = remember(minuteTick) { LocalTime.now() }
    val todayDay = today.dayOfWeek.value
    val todayCourses = courses.filter { it.week == currentWeek && it.day == todayDay }.sortedBy { it.big }
    val currentCourse = todayCourses.firstOrNull { courseStart(it) <= now && courseEnd(it) > now }
    val nextCourse = todayCourses.firstOrNull { courseStart(it) > now }
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = "河理课表",
                largeTitle = greeting() + "，" + name.ifBlank { "同学" },
                subtitle = "第 " + currentWeek + " 周 · " + DAY_CN[todayDay - 1] + " · " +
                    today.monthValue + " 月 " + today.dayOfMonth + " 日",
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = onRefreshHomework, enabled = !hwRefreshing) {
                        if (hwRefreshing) {
                            CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                        } else {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "刷新作业",
                                tint = c.onSurfaceVariantSummary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                    if (notice != null) {
                        IconButton(onClick = onOpenNotice) {
                            BadgedBox(
                                badge = {
                                    if (noticeUnread) Badge(containerColor = c.error)
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_campaign),
                                    contentDescription = "公告",
                                    tint = if (noticeUnread) c.primary else c.onSurfaceVariantSummary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
                start = 12.dp,
                end = 12.dp,
            ),
        ) {
        item(key = "today") {
            SmallTitle(
                text = "今天",
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            )
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                if (todayCourses.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 30.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("今天没课", fontSize = 14.sp, color = c.onSurfaceVariantSummary)
                    }
                } else {
                    todayCourses.forEachIndexed { i, course ->
                        val status = when {
                            course == currentCourse -> "进行中"
                            course == nextCourse -> "下一节"
                            courseEnd(course) <= now -> "已结束"
                            else -> ""
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .background(
                                    if (course == currentCourse) c.primary.copy(alpha = 0.08f)
                                    else Color.Transparent,
                                )
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.width(3.dp).height(34.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(courseColor(course.course)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    course.course,
                                    fontSize = 15.sp,
                                    fontWeight = if (course == currentCourse) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (course == currentCourse) c.primary else c.onSurface,
                                )
                                Spacer(Modifier.height(1.dp))
                                Text(
                                    listOfNotNull(
                                        course.room.ifBlank { null },
                                        course.teacher.ifBlank { null },
                                    ).joinToString(" · "),
                                    fontSize = 12.sp,
                                    color = c.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                if (status.isNotBlank()) {
                                    Text(
                                        status,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (course == currentCourse) c.primary else c.onSurfaceVariantSummary,
                                    )
                                }
                                Text(
                                    BIG_TIME[(course.big - 1).coerceIn(0, 4)],
                                    fontSize = 13.sp,
                                    color = c.onSurfaceVariantSummary,
                                )
                            }
                        }
                        if (i != todayCourses.lastIndex) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 31.dp).height(0.6.dp)
                                    .background(c.dividerLine.copy(alpha = 0.5f)),
                            )
                        }
                    }
                }
            }
        }

        item(key = "reminder") {
            SmallTitle(
                text = "提醒",
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            )
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                ReminderContent(
                    hwConfigured = hwConfigured,
                    hwPending = hwPending,
                    exams = exams,
                    onOpenHomework = onOpenHomework,
                    onOpenExams = onOpenExams,
                )
            }
        }

        item(key = "quick") {
            SmallTitle(
                text = "快捷入口",
                insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
            )
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
                    QuickCell("考试", onOpenExams, Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).height(30.dp).background(c.dividerLine.copy(alpha = 0.5f)))
                    QuickCell("成绩", onOpenScores, Modifier.weight(1f))
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.dividerLine.copy(alpha = 0.5f)))
                Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
                    QuickCell("空闲教室", onOpenRooms, Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).height(30.dp).background(c.dividerLine.copy(alpha = 0.5f)))
                    QuickCell("作业", onOpenHomework, Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).height(30.dp).background(c.dividerLine.copy(alpha = 0.5f)))
                    QuickCell("宿舍电量", onOpenElectricity, Modifier.weight(1f))
                }
            }
        }
        }
    }
}

@Composable
private fun QuickCell(label: String, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

/** 作业 / 考试合并成一张提醒卡；每格进入对应页面 */
@Composable
private fun ReminderContent(
    hwConfigured: Boolean,
    hwPending: Int?,
    exams: List<ExamItem>,
    onOpenHomework: () -> Unit,
    onOpenExams: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val nearest = exams.filter { it.isScheduled }.mapNotNull { e ->
        val d = runCatching {
            java.time.temporal.ChronoUnit.DAYS.between(
                LocalDate.now(), LocalDate.parse(e.date),
            )
        }.getOrNull()
        if (d != null && d >= 0) e to d else null
    }.minByOrNull { it.second }

    val hwValue = when {
        hwPending != null && hwPending > 0 -> hwPending.toString() + " 项未交"
        hwPending != null -> "全部完成"
        hwConfigured -> "点刷新"
        else -> "未接入"
    }
    val examValue: String
    val examNote: String?
    var examUrgent = false
    if (nearest == null) {
        examValue = "暂无考试"
        examNote = null
    } else {
        val (e, d) = nearest
        examUrgent = d <= 3
        examValue = if (d == 0L) "今天" else d.toString() + " 天后"
        examNote = e.course
    }

    Row(
        Modifier.fillMaxWidth().heightIn(min = 112.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReminderCell(
            label = "作业",
            value = hwValue,
            note = null,
            valueColor = if (hwPending != null && hwPending > 0) c.primary else c.onSurface,
            modifier = Modifier.weight(1f),
            onClick = onOpenHomework,
        )
        Box(
            Modifier.width(0.5.dp).height(64.dp)
                .background(c.dividerLine.copy(alpha = 0.5f)),
        )
        ReminderCell(
            label = "考试",
            value = examValue,
            note = examNote,
            valueColor = if (examUrgent) c.error else c.onSurface,
            modifier = Modifier.weight(1f),
            onClick = onOpenExams,
        )
    }
}

@Composable
private fun ReminderCell(
    label: String,
    value: String,
    note: String?,
    valueColor: Color,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    Column(
        modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 18.dp),
    ) {
        Text(label, fontSize = 12.sp, color = c.onSurfaceVariantSummary)
        Spacer(Modifier.height(8.dp))
        Text(
            value,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (note != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                note,
                fontSize = 11.sp,
                color = c.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..10 -> "早上好"
    in 11..13 -> "中午好"
    in 14..17 -> "下午好"
    in 18..22 -> "晚上好"
    else -> "夜深了"
}

@Composable
private fun courseColor(name: String): Color =
    com.hpu.timetable.ui.schedule.courseColor(name)

private fun courseStart(course: CourseInstance): LocalTime =
    LocalTime.parse(BIG_TIME[(course.big - 1).coerceIn(0, BIG_TIME.lastIndex)])

private fun courseEnd(course: CourseInstance): LocalTime =
    LocalTime.parse(BIG_END[(course.big + course.span - 2).coerceIn(0, BIG_END.lastIndex)])
