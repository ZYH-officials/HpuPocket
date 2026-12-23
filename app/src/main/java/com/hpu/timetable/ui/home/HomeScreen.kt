package com.hpu.timetable.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.R
import com.hpu.timetable.data.CourseInstance
import com.hpu.timetable.data.ExamItem
import com.hpu.timetable.data.Notice
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.TimetableRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.basic.Badge
import top.yukonga.miuix.kmp.basic.BadgedBox
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Battery
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.NotificationReminders
import top.yukonga.miuix.kmp.icon.symbol.PaperTexture
import top.yukonga.miuix.kmp.icon.symbol.QuotationMarks
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Smile
import top.yukonga.miuix.kmp.icon.symbol.Speaker
import top.yukonga.miuix.kmp.icon.symbol.Starred
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit

private val DAY_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val BIG_TIME = listOf("08:00", "10:00", "14:30", "16:30", "19:00")
private val BIG_END = listOf("09:40", "11:40", "16:10", "18:10", "20:40")

/** 没有提醒时轮换的闲话 */
private val IDLE_LINES = listOf(
    "作业都交了，也没有要准备的考试，给自己放个小假。",
    "提醒箱是空的，说明事情都安排得不错。",
    "今天没有要操心的事，去操场走两圈吧。",
    "没有待办的一天，适合早点睡。",
    "一切正常，把时间花在喜欢的事上吧。",
)

private data class NowCardData(
    val tag: String,
    val title: String,
    val detail: String,
    val foot: String,
    val highlight: Boolean,
)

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
    quote: Quote? = null,
    onRefreshQuote: () -> Unit = {},
) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current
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
    val whqSummary = remember(ctx) { Settings.whqSummary(ctx) }
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())

    // 正在上/下节课：没课或已上完时预览明天第一节课
    val tomorrow = today.plusDays(1)
    val tomorrowWeek = remember(today) { TimetableRepository.currentWeek(tomorrow) }
    val tomorrowFirst = remember(today, courses) {
        courses.filter { it.week == tomorrowWeek && it.day == tomorrow.dayOfWeek.value }
            .sortedBy { it.big }
            .firstOrNull()
    }
    val nowCard: NowCardData = when {
        currentCourse != null -> NowCardData(
            tag = "正在上课",
            title = currentCourse.course,
            detail = courseTimeText(currentCourse),
            foot = nextCourse?.let {
                "下节 " + it.course + " " + BIG_TIME[(it.big - 1).coerceIn(0, 4)]
            } ?: "今天没有下节课了",
            highlight = true,
        )
        nextCourse != null -> {
            val mins = Duration.between(now, courseStart(nextCourse)).toMinutes()
            NowCardData(
                tag = "下节课",
                title = nextCourse.course,
                detail = listOf(nextCourse.room.ifBlank { "地点待定" }, courseTimeText(nextCourse))
                    .joinToString(" · "),
                foot = if (mins <= 0) "马上开始" else "还有 " + mins + " 分钟",
                highlight = false,
            )
        }
        else -> {
            val doneAll = todayCourses.isNotEmpty()
            val tomorrowText = tomorrowFirst?.let {
                "明天 " + BIG_TIME[(it.big - 1).coerceIn(0, 4)] + " · " +
                    it.room.ifBlank { "地点待定" }
            }
            when {
                tomorrowFirst != null -> NowCardData(
                    tag = if (doneAll) "今天已上完" else "今天没课",
                    title = tomorrowFirst.course,
                    detail = tomorrowText.orEmpty(),
                    foot = if (doneAll) "今天的课全上完了" else "今天没有课，放松一下",
                    highlight = false,
                )
                doneAll -> NowCardData(
                    tag = "今天已上完",
                    title = "明天也没课",
                    detail = "好好休息一下",
                    foot = "",
                    highlight = false,
                )
                else -> NowCardData(
                    tag = "今天没课",
                    title = "这两天都没课",
                    detail = "好好休息，或者去图书馆转转",
                    foot = "",
                    highlight = false,
                )
            }
        }
    }

    // 提醒中心：只列真正需要处理的提醒；没有就显示闲话
    val nearestExam = exams.filter { it.isScheduled }.mapNotNull { e ->
        val d = runCatching {
            java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(e.date))
        }.getOrNull()
        if (d != null && d >= 0) e to d else null
    }.minByOrNull { it.second }
    val hwAlerts = hwPending != null && hwPending > 0
    val reminderCount = (if (hwAlerts) 1 else 0) + (if (nearestExam != null) 1 else 0) +
        (if (notice != null && noticeUnread) 1 else 0)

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
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
                start = 12.dp,
                end = 12.dp,
            ),
        ) {
            item(key = "top") {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NowCard(
                        data = nowCard,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    ReminderCenterCard(
                        reminderCount = reminderCount,
                        hwAlerts = hwAlerts,
                        hwPending = hwPending ?: 0,
                        onOpenHomework = onOpenHomework,
                        nearestExam = nearestExam,
                        onOpenExams = onOpenExams,
                        notice = notice,
                        noticeUnread = noticeUnread,
                        onOpenNotice = onOpenNotice,
                        idleLine = IDLE_LINES[today.dayOfYear % IDLE_LINES.size],
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }

            item(key = "quick") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickCard("考试", MiuixIcons.Symbol.PaperTexture, onOpenExams, Modifier.weight(1f))
                        QuickCard("成绩", MiuixIcons.Symbol.Starred, onOpenScores, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickCard("作业", MiuixIcons.Symbol.Tasks, onOpenHomework, Modifier.weight(1f))
                        QuickCard("空闲教室", MiuixIcons.Symbol.Book, onOpenRooms, Modifier.weight(1f))
                    }
                }
            }

            item(key = "electricity") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    insideMargin = PaddingValues(0.dp),
                    onClick = onOpenElectricity,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TintedIcon(MiuixIcons.Symbol.Battery, size = 42.dp, iconSize = 22.dp, tint = c.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "宿舍电量",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.onSurface,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                whqSummary.ifBlank { "查看电费余额与用电记录" },
                                fontSize = 12.sp,
                                color = c.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text("›", fontSize = 18.sp, color = c.onSurfaceVariantSummary)
                    }
                }
            }

            item(key = "quote") {
                Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TintedIcon(MiuixIcons.Symbol.QuotationMarks, size = 28.dp, iconSize = 16.dp, tint = c.primary)
                            Spacer(Modifier.width(6.dp))
                            Text("一言", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
                            Spacer(Modifier.weight(1f))
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "换一句",
                                tint = c.onSurfaceVariantSummary,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onRefreshQuote)
                                    .padding(7.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            quote?.text ?: "正在加载…",
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.onSurface,
                        )
                        val source = quoteSource(quote)
                        if (source.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "—— " + source,
                                fontSize = 11.sp,
                                color = c.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 圆角方形浅色底 + 主题色图标 */
@Composable
private fun TintedIcon(
    symbol: VariableSymbol,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    tint: Color,
    background: Color = tint.copy(alpha = 0.12f),
) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberSymbolPainter(symbol),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 左上大卡：正在上/下节课、或没课/上完后的明天预告 */
@Composable
private fun NowCard(data: NowCardData, modifier: Modifier = Modifier) {
    val c = MiuixTheme.colorScheme
    val mainColor = if (data.highlight) c.onPrimary else c.onSurface
    val subColor = if (data.highlight) c.onPrimary.copy(alpha = 0.86f) else c.onSurfaceVariantSummary
    Card(
        modifier = modifier,
        insideMargin = PaddingValues(0.dp),
        colors = CardDefaults.defaultColors(
            color = if (data.highlight) c.primary else c.primary.copy(alpha = 0.10f),
            contentColor = mainColor,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    data.tag,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (data.highlight) c.onPrimary else c.primary,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Schedule),
                    contentDescription = null,
                    tint = if (data.highlight) c.onPrimary.copy(alpha = 0.8f) else c.primary.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                data.title,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = mainColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                data.detail,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = subColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (data.foot.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    data.foot,
                    fontSize = 11.sp,
                    color = subColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 右上大卡：统一提醒中心，只列需要处理的提醒；没有就显示一句闲话 */
@Composable
private fun ReminderCenterCard(
    reminderCount: Int,
    hwAlerts: Boolean,
    hwPending: Int,
    onOpenHomework: () -> Unit,
    nearestExam: Pair<ExamItem, Long>?,
    onOpenExams: () -> Unit,
    notice: Notice?,
    noticeUnread: Boolean,
    onOpenNotice: () -> Unit,
    idleLine: String,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    Card(modifier = modifier, insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = rememberSymbolPainter(MiuixIcons.Symbol.NotificationReminders),
                    contentDescription = null,
                    tint = c.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (reminderCount > 0) "提醒中心 · $reminderCount" else "提醒中心",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.onSurface,
                )
            }
            if (reminderCount == 0) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(c.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Smile),
                        contentDescription = null,
                        tint = c.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("今天没有提醒", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    idleLine,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = c.onSurfaceVariantSummary,
                )
            } else {
                Spacer(Modifier.height(2.dp))
                if (hwAlerts) {
                    ReminderCenterRow(
                        icon = MiuixIcons.Symbol.Tasks,
                        iconTint = c.primary,
                        label = "作业",
                        value = "$hwPending 项未交",
                        valueColor = c.primary,
                        note = null,
                        onClick = onOpenHomework,
                    )
                }
                if (nearestExam != null) {
                    if (hwAlerts) CenterDivider()
                    val (e, d) = nearestExam
                    ReminderCenterRow(
                        icon = MiuixIcons.Symbol.PaperTexture,
                        iconTint = if (d <= 3) c.error else c.primary,
                        label = "考试",
                        value = if (d == 0L) "今天" else "$d 天后",
                        valueColor = if (d <= 3) c.error else c.onSurface,
                        note = e.course,
                        onClick = onOpenExams,
                    )
                }
                if (notice != null && noticeUnread) {
                    if (hwAlerts || nearestExam != null) CenterDivider()
                    ReminderCenterRow(
                        icon = MiuixIcons.Symbol.Speaker,
                        iconTint = c.primary,
                        label = "公告",
                        value = "有新公告",
                        valueColor = c.primary,
                        note = notice.title.takeIf { it.isNotBlank() },
                        onClick = onOpenNotice,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReminderCenterRow(
    icon: VariableSymbol,
    iconTint: Color,
    label: String,
    value: String,
    valueColor: Color,
    note: String?,
    onClick: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, size = 30.dp, iconSize = 16.dp, tint = iconTint)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 11.sp, color = c.onSurfaceVariantSummary)
            Text(
                value,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!note.isNullOrBlank()) {
                Text(
                    note,
                    fontSize = 10.sp,
                    color = c.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text("›", fontSize = 15.sp, color = c.onSurfaceVariantSummary)
    }
}

@Composable
private fun CenterDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(0.5.dp)
            .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f)),
    )
}

/** 2×2 快捷入口中的一格：浅色圆角图标 + 文字 */
@Composable
private fun QuickCard(
    label: String,
    icon: VariableSymbol,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    Card(modifier = modifier, insideMargin = PaddingValues(0.dp), onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TintedIcon(icon, size = 36.dp, iconSize = 20.dp, tint = c.primary)
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = c.onSurface,
                maxLines = 1,
            )
        }
    }
}

private fun courseTimeText(course: CourseInstance): String {
    val start = BIG_TIME[(course.big - 1).coerceIn(0, 4)]
    val end = BIG_END[(course.big + course.span - 2).coerceIn(0, BIG_END.lastIndex)]
    return start + "-" + end
}

private fun greeting(): String = when (LocalTime.now().hour) {
    in 5..10 -> "早上好"
    in 11..13 -> "中午好"
    in 14..17 -> "下午好"
    in 18..22 -> "晚上好"
    else -> "夜深了"
}

private fun courseStart(course: CourseInstance): LocalTime =
    LocalTime.parse(BIG_TIME[(course.big - 1).coerceIn(0, BIG_TIME.lastIndex)])

private fun courseEnd(course: CourseInstance): LocalTime =
    LocalTime.parse(BIG_END[(course.big + course.span - 2).coerceIn(0, BIG_END.lastIndex)])

/** 一条一言：正文 + 出处 + 作者 */
data class Quote(val text: String, val from: String = "", val who: String = "")

private val LOCAL_QUOTES = listOf(
    Quote("人生如逆旅，我亦是行人。", "临江仙·送钱穆父", "苏轼"),
    Quote("凡是过往，皆为序章。", "暴风雨", "莎士比亚"),
    Quote("路漫漫其修远兮，吾将上下而求索。", "离骚", "屈原"),
    Quote("Slow is smooth, smooth is fast.", "", ""),
    Quote("不要因为走得太远，而忘记为什么出发。", "", ""),
)

private val HITOKOTO_CLIENT: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()
}

/** 按来源取一条一言：hitokoto / hitokoto:i(诗词) / hitokoto:d(文学) / hitokoto:j(网易云) / local */
suspend fun fetchQuote(source: String = "hitokoto"): Quote = withContext(Dispatchers.IO) {
    if (source == "local") return@withContext LOCAL_QUOTES.random()
    val category = source.substringAfter(":", "").takeIf { it.isNotBlank() }
    runCatching {
        val client = HITOKOTO_CLIENT
        val url = "https://v1.hitokoto.cn/?max_length=30" +
            if (category != null) "&c=" + category else ""
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@use null
            val o = org.json.JSONObject(body)
            val text = o.optString("hitokoto").trim()
            if (text.isBlank()) return@use null
            Quote(
                text = text,
                from = o.optString("from").trim(),
                who = o.optString("from_who").trim().takeIf { it != "null" }.orEmpty(),
            )
        }
    }.getOrNull() ?: LOCAL_QUOTES.random()
}

private fun quoteSource(quote: Quote?): String {
    if (quote == null) return ""
    return buildString {
        if (quote.from.isNotBlank()) append("《").append(quote.from).append("》")
        if (quote.who.isNotBlank()) {
            if (isNotEmpty()) append(" ")
            append(quote.who)
        }
    }
}
