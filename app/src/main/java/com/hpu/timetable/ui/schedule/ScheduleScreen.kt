package com.hpu.timetable.ui.schedule

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.CourseInstance
import com.hpu.timetable.data.SemesterInfo
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.TimetableRepository
import com.hpu.timetable.data.filterSemestersForEnrollYear
import com.hpu.timetable.data.auth.PersistCookieJar
import com.hpu.timetable.data.auth.SessionExpiredException
import com.hpu.timetable.data.auth.SessionGate
import com.hpu.timetable.data.jw.JwClient
import com.hpu.timetable.ui.MiuixAlertDialog
import com.materialkolor.blend.Blend
import com.materialkolor.hct.Hct
import com.materialkolor.utils.ColorUtils
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val DAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")
private val BIG_TIMES = listOf("08:00", "10:00", "14:30", "16:30", "19:00")
private val BIG_ENDS = listOf("09:40", "11:40", "16:10", "18:10", "20:40")
private val SLOT_STARTS = listOf(
    LocalTime.of(8, 0), LocalTime.of(10, 0), LocalTime.of(14, 30),
    LocalTime.of(16, 30), LocalTime.of(19, 0),
)
private val SLOT_ENDS = listOf(
    LocalTime.of(9, 40), LocalTime.of(11, 40), LocalTime.of(16, 10),
    LocalTime.of(18, 10), LocalTime.of(20, 40),
)

/** 当前时刻在 5 个大节网格里的纵向比例（0..1）；课间停在上一节底部，08:00 前/20:40 后返回 null */
private fun nowLineFraction(now: LocalTime): Float? {
    if (now < SLOT_STARTS.first() || now > SLOT_ENDS.last()) return null
    val n = now.toSecondOfDay()
    for (i in 0 until 5) {
        val s = SLOT_STARTS[i].toSecondOfDay()
        val e = SLOT_ENDS[i].toSecondOfDay()
        when {
            n <= e -> {
                val frac = ((n - s).toFloat() / (e - s).coerceAtLeast(1)).coerceIn(0f, 1f)
                return (i + frac) / 5f
            }
            i < 4 && n < SLOT_STARTS[i + 1].toSecondOfDay() -> return (i + 1) / 5f
        }
    }
    return null
}
private val TIME_COL_W = 36.dp
private val HEADER_H = 22.dp
private const val TOTAL_WEEKS = 20
private val SHEET_PEEK = 120.dp

@Composable
fun ScheduleScreen(
    instances: List<CourseInstance>,
) {
    val ctx = LocalContext.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    var nowTime by remember { mutableStateOf(LocalTime.now()) }
    // 整点分钟对齐刷新：页面挂着跨天时，日期/周次也要跟着走
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
            today = LocalDate.now()
            nowTime = LocalTime.now()
        }
    }
    val currentWeek = remember(today) { TimetableRepository.currentWeek(today) }
    val todayDay = today.dayOfWeek.value
    val nowFraction = remember(nowTime) { nowLineFraction(nowTime) }
    val scope = rememberCoroutineScope()
    val c = MiuixTheme.colorScheme

    val pagerState = rememberPagerState(
        initialPage = (currentWeek - 1).coerceIn(0, TOTAL_WEEKS - 1),
    ) { TOTAL_WEEKS }
    val week = pagerState.currentPage + 1
    var selected by remember { mutableStateOf<CourseInstance?>(null) }

    val todayItems = remember(currentWeek, instances) {
        instances.filter { it.week == currentWeek && it.day == todayDay }.sortedBy { it.big }
    }

    // 学期切换：只影响课表页；非当前学期按需拉取并缓存教务课表，不合并实验课
    var semesters by remember { mutableStateOf<List<SemesterInfo>>(emptyList()) }
    var semestersLoading by remember { mutableStateOf(false) }
    var semestersError by remember { mutableStateOf<String?>(null) }
    var showSemesterPicker by remember { mutableStateOf(false) }
    var selectedSemester by remember { mutableStateOf<SemesterInfo?>(null) }
    var altCourses by remember { mutableStateOf<List<CourseInstance>>(emptyList()) }
    var altLoading by remember { mutableStateOf(false) }
    val currentSemester = semesters.firstOrNull { it.isCurrent }
    val viewingOther = selectedSemester != null &&
        (currentSemester == null || selectedSemester?.id != currentSemester.id)
    val displayCourses = if (viewingOther) altCourses else instances

    suspend fun loadSemesters() {
        if (semestersLoading) return
        semestersLoading = true
        semestersError = null
        SessionGate.run(ctx, allowLogin = false, notifyGlobal = false) {
            JwClient(PersistCookieJar(ctx)).fetchSemesters().getOrThrow()
        }.onSuccess { list ->
            semesters = filterSemestersForEnrollYear(list, Settings.enrollYear(ctx))
        }.onFailure { e ->
            semestersError = when (e) {
                is SessionExpiredException -> "登录已过期，请先到「我的」更新课表"
                else -> "学期列表读取失败：" + (e.message ?: "未知错误")
            }
        }
        semestersLoading = false
    }

    fun selectSemester(sem: SemesterInfo) {
        showSemesterPicker = false
        selected = null
        val cur = semesters.firstOrNull { it.isCurrent }
        if (cur == null || sem.id == cur.id) {
            selectedSemester = null
            altCourses = emptyList()
            altLoading = false
            scope.launch { pagerState.scrollToPage((currentWeek - 1).coerceIn(0, TOTAL_WEEKS - 1)) }
            return
        }
        selectedSemester = sem
        val cached = TimetableRepository.loadSemesterCourses(ctx, sem.id)
        if (cached != null) {
            altCourses = cached
            altLoading = false
            scope.launch { pagerState.scrollToPage(0) }
            return
        }
        altCourses = emptyList()
        altLoading = true
        scope.launch {
            SessionGate.run(ctx, allowLogin = false, notifyGlobal = false) {
                JwClient(PersistCookieJar(ctx)).fetchCourses(sem.id).getOrThrow()
            }.onSuccess { list ->
                if (selectedSemester?.id != sem.id) return@onSuccess
                TimetableRepository.saveSemesterCourses(ctx, sem.id, list)
                altCourses = list
                altLoading = false
                pagerState.scrollToPage(0)
            }.onFailure { e ->
                if (selectedSemester?.id != sem.id) return@onFailure
                altLoading = false
                selectedSemester = null
                val msg = when (e) {
                    is SessionExpiredException -> "登录已过期，请先到「我的」更新课表"
                    else -> "拉取该学期课表失败：" + (e.message ?: "未知错误")
                }
                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    // 首次进页面静默拉一次学期列表，用于显示当前学期名称
    LaunchedEffect(Unit) {
        if (semesters.isEmpty()) loadSemesters()
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = SHEET_PEEK)
                .padding(horizontal = 6.dp),
        ) {
            // 学期切换入口
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = if (viewingOther) {
                    selectedSemester?.label.orEmpty()
                } else {
                    currentSemester?.label ?: "当前学期"
                }
                Text(
                    label + " ▾",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            showSemesterPicker = true
                            if (semesters.isEmpty() && !semestersLoading) {
                                scope.launch { loadSemesters() }
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
                if (viewingOther) {
                    Spacer(Modifier.width(8.dp))
                    Text("仅教务", fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                }
            }

            WeekHeader(
                week = week,
                isCurrent = !viewingOther && week == currentWeek,
                dateRange = if (viewingOther) null else dateRangeOf(week),
                onPrev = { scope.launch { pagerState.animateScrollToPage((week - 2).coerceAtLeast(0)) } },
                onNext = { scope.launch { pagerState.animateScrollToPage(week.coerceAtMost(TOTAL_WEEKS - 1)) } },
            )

            Row(Modifier.fillMaxWidth().height(HEADER_H)) {
                Spacer(Modifier.width(TIME_COL_W))
                for (d in 1..7) {
                    Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        val isToday = !viewingOther && week == currentWeek && d == todayDay
                        Text(
                            DAY_LABELS[d - 1],
                            fontSize = 11.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            color = if (isToday) c.primary else c.onBackgroundVariant,
                        )
                    }
                }
            }

            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (altLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(32.dp), size = 32.dp)
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val pageWeek = page + 1
                        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                            val rowH = maxHeight / 5f
                            val colW = (maxWidth - TIME_COL_W) / 7f

                            // 今日列底色
                            if (!viewingOther && pageWeek == currentWeek) {
                                Box(
                                    Modifier
                                        .offset(x = TIME_COL_W + colW * (todayDay - 1).toFloat())
                                        .width(colW)
                                        .fillMaxHeight()
                                        .background(c.primary.copy(alpha = 0.06f)),
                                )
                            }

                            // 行分割线
                            for (b in 1 until 5) {
                                Box(
                                    Modifier
                                        .offset(y = rowH * b.toFloat())
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(c.dividerLine.copy(alpha = 0.35f)),
                                )
                            }

                            // 时间标签
                            for (b in 1..5) {
                                Box(
                                    Modifier
                                        .width(TIME_COL_W)
                                        .offset(y = rowH * (b - 1).toFloat() + 3.dp),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    Text(
                                        BIG_TIMES[b - 1],
                                        fontSize = 10.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        color = c.onBackgroundVariant.copy(alpha = 0.6f),
                                    )
                                }
                            }

                            // 课程块：普通课占满大节整行；跨大节的课上下各错开半行
                            displayCourses.filter { it.week == pageWeek }.forEach { item ->
                                val col = (item.day - 1).coerceIn(0, 6)
                                val cross = item.span > 1
                                val top = if (cross) {
                                    rowH * (item.big - 1).toFloat() + rowH * 0.5f
                                } else {
                                    rowH * (item.big - 1).toFloat()
                                }
                                val height = if (cross) {
                                    rowH * (item.span.toFloat() - 0.5f)
                                } else {
                                    rowH
                                }
                                Box(
                                    Modifier
                                        .offset(x = TIME_COL_W + colW * col.toFloat(), y = top)
                                        .width(colW)
                                        .height(height)
                                        .padding(horizontal = 0.5.dp, vertical = 1.dp),
                                ) {
                                    CourseCard(item, Modifier.fillMaxSize()) { selected = item }
                                }
                            }

                            // 当前时间线：只在当前学期的当前周显示，位置随分钟移动
                            if (!viewingOther && pageWeek == currentWeek &&
                                currentWeek in 1..TOTAL_WEEKS && nowFraction != null
                            ) {
                                val lineY = maxHeight * nowFraction
                                androidx.compose.foundation.Canvas(
                                    Modifier
                                        .offset(x = TIME_COL_W, y = lineY - 1.dp)
                                        .width(colW * 7f)
                                        .height(2.dp),
                                ) {
                                    drawLine(
                                        color = c.primary.copy(alpha = 0.8f),
                                        start = Offset(0f, size.height / 2f),
                                        end = Offset(size.width, size.height / 2f),
                                        strokeWidth = 1.5.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(
                                            floatArrayOf(7.dp.toPx(), 5.dp.toPx()),
                                            0f,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    // 只有当前学期且当前日期落在学期内时才提供「回到本周」
                    if (!viewingOther && currentWeek in 1..TOTAL_WEEKS && week != currentWeek) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 14.dp)
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(c.primary)
                                .clickable {
                                    scope.launch {
                                        pagerState.animateScrollToPage((currentWeek - 1).coerceIn(0, TOTAL_WEEKS - 1))
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("今", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.onPrimary)
                        }
                    }
                }
            }
        }
        ScheduleSheet(
            peekHeight = SHEET_PEEK,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            TodayOverview(
                items = todayItems,
                dayLabel = DAY_LABELS[todayDay - 1],
                weekItems = if (viewingOther) {
                    displayCourses.filter { it.week == week }
                } else {
                    instances.filter { it.week == currentWeek }
                },
                todayDay = todayDay,
                viewingOther = viewingOther,
                semesterLabel = selectedSemester?.label.orEmpty(),
                totalSemesterCount = displayCourses.size,
                selectedWeek = week,
            )
        }
    }

    selected?.let { item ->
        CourseDetailDialog(
            item = item,
            all = displayCourses,
            onDismiss = { selected = null },
        )
    }

    if (showSemesterPicker) {
        MiuixAlertDialog(
            show = true,
            title = "选择学期",
            summary = if (viewingOther) "非当前学期仅显示教务课表" else null,
            confirmText = "关闭",
            onConfirm = { showSemesterPicker = false },
            onDismissRequest = { showSemesterPicker = false },
            dismissText = null,
        ) {
            val errorText = semestersError
            when {
                semestersLoading -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("学期列表读取中…", fontSize = 13.sp, color = c.onSurfaceVariantSummary)
                }
                errorText != null -> Column {
                    Text(errorText, fontSize = 13.sp, color = c.error)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "重试",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = c.primary,
                        modifier = Modifier
                            .clickable { scope.launch { loadSemesters() } }
                            .padding(vertical = 4.dp),
                    )
                }
                else -> Column(
                    Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                ) {
                    val ordered = semesters.firstOrNull { it.isCurrent }?.let { cur ->
                        listOf(cur) + semesters.reversed().filter { it.id != cur.id }
                    } ?: semesters.reversed()
                    ordered.forEach { sem ->
                        val isSelected = if (viewingOther) {
                            sem.id == selectedSemester?.id
                        } else {
                            sem.isCurrent
                        }
                        BasicComponent(
                            title = sem.label,
                            summary = when {
                                sem.isCurrent -> "当前学期"
                                isSelected -> "正在查看"
                                else -> null
                            },
                            titleColor = BasicComponentColors(
                                color = if (isSelected) c.primary else c.onSurface,
                                disabledColor = c.onSurface,
                            ),
                            onClick = { selectSemester(sem) },
                        )
                    }
                }
            }
        }
    }
}

/** 课表底部常驻抽屉：默认露出 peek 高度，拖动或点把手滑到顶展开（Miuix 风格） */
@Composable
private fun ScheduleSheet(
    peekHeight: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    var sheetHeightPx by remember { mutableIntStateOf(0) }
    val maxOffset = (sheetHeightPx - with(density) { peekHeight.roundToPx() }).coerceAtLeast(0)
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Box(
        modifier = modifier
            .onSizeChanged { sheetHeightPx = it.height }
            .offset { IntOffset(0, ((1f - progress.value) * maxOffset).roundToInt()) }
            .shadow(8.dp, shape)
            .clip(shape)
            .background(c.surfaceContainer)
            .pointerInput(maxOffset) {
                if (maxOffset <= 0) return@pointerInput
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val next = (progress.value - dragAmount / maxOffset).coerceIn(0f, 1f)
                        scope.launch { progress.snapTo(next) }
                    },
                    onDragEnd = { scope.launch { settleSheet(progress) } },
                    onDragCancel = { scope.launch { settleSheet(progress) } },
                )
            },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        scope.launch {
                            progress.animateTo(
                                targetValue = if (progress.value > 0.5f) 0f else 1f,
                                animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(c.onSurfaceVariantSummary.copy(alpha = 0.25f)),
                )
            }
            content()
        }
    }
}

private suspend fun settleSheet(progress: Animatable<Float, AnimationVector1D>) {
    val target = if (progress.value > 0.3f) 1f else 0f
    progress.animateTo(target, spring(dampingRatio = 0.85f, stiffness = 380f))
}

@Composable
private fun CourseDetailDialog(
    item: CourseInstance,
    all: List<CourseInstance>,
    onDismiss: () -> Unit,
) {
    val weeks = remember(item) {
        all.filter {
            it.course == item.course && it.day == item.day && it.big == item.big && it.room == item.room
        }.map { it.week }.distinct().sorted()
    }
    MiuixAlertDialog(
        show = true,
        title = item.course,
        confirmText = "关闭",
        onConfirm = onDismiss,
        onDismissRequest = onDismiss,
        dismissText = null,
    ) {
        DetailRow("教师", item.teacher.ifBlank { "未填写" })
        DetailRow("地点", item.room.ifBlank { "地点待定" })
        DetailRow(
            "时间",
            "周" + DAY_LABELS[item.day - 1] + " " + bigRangeText(item),
        )
        DetailRow("周次", compressWeeks(weeks))
        if (item.exp.isNotBlank()) DetailRow("实验", item.exp)
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(
            label,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.width(44.dp),
        )
        Text(
            value,
            fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun compressWeeks(weeks: List<Int>): String {
    if (weeks.isEmpty()) return "未安排"
    val ranges = mutableListOf<Pair<Int, Int>>()
    var start = weeks.first()
    var prev = weeks.first()
    for (w in weeks.drop(1)) {
        if (w == prev + 1) {
            prev = w
        } else {
            ranges += start to prev
            start = w
            prev = w
        }
    }
    ranges += start to prev
    val text = ranges.joinToString(",") { if (it.first == it.second) "${it.first}" else "${it.first}-${it.second}" }
    return "第 $text 周"
}

@Composable
private fun TodayOverview(
    items: List<CourseInstance>,
    dayLabel: String,
    weekItems: List<CourseInstance>,
    todayDay: Int,
    viewingOther: Boolean = false,
    semesterLabel: String = "",
    totalSemesterCount: Int = 0,
    selectedWeek: Int = 0,
) {
    val c = MiuixTheme.colorScheme
    if (viewingOther) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    semesterLabel.ifBlank { "非当前学期" },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "共 " + totalSemesterCount + " 节",
                    fontSize = 12.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "非当前学期仅显示教务课表",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = c.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(c.dividerLine.copy(alpha = 0.3f)),
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "第 " + selectedWeek + " 周",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = c.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "本周共 " + weekItems.size + " 节",
                fontSize = 11.sp,
                color = c.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 1..7) {
                    val count = weekItems.count { it.day == d }
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(c.surfaceContainerHigh)
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(DAY_LABELS[d - 1], fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            if (count == 0) "·" else count.toString(),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.onSurface,
                        )
                    }
                }
            }
        }
        return
    }
    // 每分钟对齐刷新：距下节课倒计时、已上节数、进行中状态都跟真实时间走，
    // 不再依赖切页触发重组（之前 remember 一次就冻住了）
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = LocalTime.now()
        }
    }
    val starts = listOf(
        LocalTime.of(8, 0), LocalTime.of(10, 0), LocalTime.of(14, 30),
        LocalTime.of(16, 30), LocalTime.of(19, 0),
    )
    val ends = listOf(
        LocalTime.of(9, 40), LocalTime.of(11, 40), LocalTime.of(16, 10),
        LocalTime.of(18, 10), LocalTime.of(20, 40),
    )
    val total = items.size
    val done = items.count { ends[(it.big - 1).coerceIn(0, 4)] <= now }
    val current = items.firstOrNull {
        val i = (it.big - 1).coerceIn(0, 4)
        starts[i] <= now && now <= ends[i]
    }
    val next = items.firstOrNull { starts[(it.big - 1).coerceIn(0, 4)] > now }

    val headline = when {
        total == 0 -> "今天没课，建议原地躺平，或者去图书馆卷别人。"
        current != null -> "正在上《" + current.course + "》，手机收一收，别被老师看见。"
        done >= total -> "今天的课全上完了，剩下的时间属于你自己了，冲！"
        next != null -> {
            val mins = java.time.Duration.between(now, starts[(next.big - 1).coerceIn(0, 4)]).toMinutes()
            "还有 " + mins + " 分钟才上《" + next.course + "》，再眯一会儿吧。"
        }
        else -> "课间休息，去接杯水，回来接着肝。"
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "今天 · 周" + dayLabel,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.onSurface,
            )
            Spacer(Modifier.weight(1f))
            if (total > 0) {
                Text(
                    total.toString() + " 节课 · 已上 " + done + " 节",
                    fontSize = 12.sp,
                    color = c.onSurfaceVariantSummary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            headline,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = c.onSurfaceVariantSummary,
        )
        if (items.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.forEach { course ->
                    val i = (course.big - 1).coerceIn(0, 4)
                    val state = when {
                        ends[i] <= now -> "已上"
                        starts[i] <= now -> "进行中"
                        else -> "未上"
                    }
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (state == "进行中") c.primary.copy(alpha = 0.14f)
                                else c.surfaceContainerHigh
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            "第" + course.big + "节 " + state,
                            fontSize = 10.sp,
                            color = if (state == "进行中") c.primary else c.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.dividerLine.copy(alpha = 0.3f)),
        )
        Spacer(Modifier.height(14.dp))

        val weekTotal = weekItems.size
        val weekDone = weekItems.count { item ->
            item.day < todayDay || (item.day == todayDay && ends[(item.big - 1).coerceIn(0, 4)] <= now)
        }
        Text("本周概览", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(
            "共 " + weekTotal + " 节 · 已上 " + weekDone + " 节 · 还剩 " + (weekTotal - weekDone) + " 节",
            fontSize = 11.sp,
            color = c.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (d in 1..7) {
                val count = weekItems.count { it.day == d }
                val isTodayCol = d == todayDay
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isTodayCol) c.primary.copy(alpha = 0.1f)
                            else c.surfaceContainerHigh
                        )
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        DAY_LABELS[d - 1],
                        fontSize = 10.sp,
                        color = if (isTodayCol) c.primary else c.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (count == 0) "·" else count.toString(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isTodayCol) c.primary else c.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekHeader(
    week: Int,
    isCurrent: Boolean,
    dateRange: String?,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(48.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = week > 1, onClick = onPrev),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "‹",
                fontSize = 20.sp,
                color = if (week > 1) c.primary else c.disabledOnSurface,
            )
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedContent(
                targetState = week,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "week",
            ) { w ->
                Text(
                    "第 $w 周",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    color = c.onBackground,
                )
            }
            if (!dateRange.isNullOrBlank()) {
                Text(dateRange, fontSize = 10.sp, color = c.onBackgroundVariant, lineHeight = 12.sp)
            }
        }
        Box(
            Modifier
                .width(48.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = week < TOTAL_WEEKS, onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "›",
                fontSize = 20.sp,
                color = if (week < TOTAL_WEEKS) c.primary else c.disabledOnSurface,
            )
        }
    }
}

/** "第 1 大节" / "第 1-2 大节" */
private fun bigRangeText(item: CourseInstance): String =
    if (item.span > 1) {
        val end = (item.big + item.span - 1).coerceAtMost(5)
        "第 " + item.big + "-" + end + " 大节  " + BIG_TIMES[item.big - 1] + "-" + BIG_ENDS[end - 1]
    } else {
        "第 " + item.big + " 大节  " + BIG_TIMES[item.big - 1] + "-" + BIG_ENDS[item.big - 1]
    }

@Composable
private fun CourseCard(item: CourseInstance, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(courseColor(item.course))
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 6.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    item.course,
                    fontSize = 11.sp,
                    lineHeight = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                (if (item.span > 1) "第" + item.big + "-" + (item.big + item.span - 1) + "节\n" else "") +
                    roomLabel(item.room),
                fontSize = 10.sp,
                lineHeight = 11.5.sp,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp, top = 1.dp),
            )
        }
    }
}

private fun roomLabel(room: String): String {
    if (room.isBlank()) return "地点待定"
    val noPrefix = room.substringAfterLast(' ')
    if (noPrefix.length <= 6) return noPrefix
    val m = Regex("([\\u4e00-\\u9fa5]{2,4}楼)([0-9]+.*)").find(noPrefix)
    if (m != null) {
        val building = m.groupValues[1]
        val tail = m.groupValues[2]
        val short = if (building.length > 3) building.takeLast(3) else building
        return short + tail
    }
    return noPrefix.takeLast(6)
}

/** 按课程类型分配固定色板，比按名字 hash 更协调。色值须与白字保持 ≥4.5:1（设计规范 §4.4），调整前先验算 */
private val FALLBACK_COLORS = listOf(
    Color(0xFF6372B3), Color(0xFF3E7E93), Color(0xFF627E3E),
    Color(0xFF986D3A), Color(0xFFA75F81), Color(0xFF507B90),
)

/**
 * 课程格子的实际用色：固定色板向主题主色和谐化，再压暗到白字对比度 ≥4.5:1（规范 §4.4）。
 * 只调色相偏移，课程之间的区分度仍然保留。
 */
@Composable
internal fun courseColor(name: String): Color =
    tuneForWhiteText(baseCourseColor(name), MiuixTheme.colorScheme.primary)

private fun tuneForWhiteText(base: Color, primary: Color): Color {
    var argb = Blend.harmonize(base.toArgb(), primary.toArgb())
    var guard = 0
    while (contrastRatio(argb, Color.White.toArgb()) < 4.5 && guard < 24) {
        val hct = Hct.fromInt(argb)
        argb = hct.withTone((hct.tone / 1.06).coerceAtLeast(0.0)).toInt()
        guard++
    }
    return Color(argb)
}

private fun contrastRatio(a: Int, b: Int): Double {
    val la = ColorUtils.calculateLuminance(a)
    val lb = ColorUtils.calculateLuminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

internal fun baseCourseColor(name: String): Color = when {
    name.contains("高等数学") || name.contains("数学") -> Color(0xFF5A6AC4)
    name.contains("线性") -> Color(0xFF377DA1)
    name.contains("外语") || name.contains("英语") -> Color(0xFF9C6B35)
    name.contains("思想政治") || name.contains("思想道德") || name.contains("形势") -> Color(0xFF338369)
    name.contains("体育") -> Color(0xFF278379)
    name.contains("心理") -> Color(0xFF7B62B0)
    name.contains("职业生涯") || name.contains("就业") -> Color(0xFFA9644A)
    name.contains("计算思维") -> Color(0xFF3F76B8)
    name.contains("人工智能") -> Color(0xFFA85A88)
    name.contains("实验") -> Color(0xFF626D9E)
    else -> {
        var h = 0
        for (c in name) h = h * 31 + c.code
        FALLBACK_COLORS[((h % FALLBACK_COLORS.size) + FALLBACK_COLORS.size) % FALLBACK_COLORS.size]
    }
}

private fun dateRangeOf(week: Int): String {
    val monday = TimetableRepository.mondayOf(week)
    val sunday = monday.plusDays(6)
    val f = DateTimeFormatter.ofPattern("M/d")
    return monday.format(f) + " - " + sunday.format(f)
}
