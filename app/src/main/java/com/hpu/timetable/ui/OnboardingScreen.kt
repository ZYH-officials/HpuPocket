package com.hpu.timetable.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.currentAcademicStartYear
import com.hpu.timetable.data.enrollYearOptions
import com.hpu.timetable.data.gradeLabel
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BookCourseSchedule
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.EducationTraining
import top.yukonga.miuix.kmp.icon.symbol.Profile
import top.yukonga.miuix.kmp.icon.symbol.Rocket
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

private const val PAGE_GRADE = 3
private const val PAGE_NAME = 4
private const val PAGE_PREF = 5

private val THEME_MODE_VALUES = listOf("system", "light", "dark")
private val THEME_MODE_LABELS = listOf("跟随系统", "浅色", "深色")
private val NAME_MODE_VALUES = listOf("auto", "account", "custom")
private val NAME_MODE_LABELS = listOf("自动获取", "使用学号", "自定义")

private data class GuidePage(
    val icon: VariableSymbol,
    val title: String,
    val body: String,
)

private val PAGES = listOf(
    GuidePage(
        icon = MiuixIcons.Symbol.BookCourseSchedule,
        title = "欢迎使用河理课表",
        body = "教务课表、实验安排、作业与宿舍电量，\n一个 App 全装下，离线也能看。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.Schedule,
        title = "首页与课表",
        body = "首页看正在上的课、下节课和各类提醒；\n课表页左右滑切换周次，上拖底部抽屉展开本周概览，\n点顶部学期名还能看其它学期的教务课表。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.Profile,
        title = "我的与设置",
        body = "在「我的」改学期起点、更新课表；\n设置页管理称呼、主题、课表来源、入学年级、通知、\n作业账号、宿舍电量与背景图。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.EducationTraining,
        title = "你是哪一级？",
        body = "只保留你入学后的学期；\n选「无」则不筛选学期。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.Edit,
        title = "怎么称呼你？",
        body = "首页和「我的」显示的称呼，\n可自动获取姓名，也可使用学号或自定义。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.Theme,
        title = "按你的习惯来",
        body = "先挑一个顺眼的主题和课表来源，\n之后在设置里随时能改。",
    ),
    GuidePage(
        icon = MiuixIcons.Symbol.Rocket,
        title = "开始之前",
        body = "用统一身份认证登录后会自动同步课表；\n建议在设置里开启电池优化白名单与自启动，\n上课提醒才不会被系统延迟。",
    ),
)

/** 首次安装的使用导引：全屏分页，看完或跳过后不再出现 */
@Composable
fun OnboardingScreen(
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    themeMonet: Boolean,
    onThemeMonetChange: (Boolean) -> Unit,
    onDone: () -> Unit,
) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current
    val pagerState = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val yearOptions = remember { enrollYearOptions() }
    val gradeChoices = remember { yearOptions + 0 }
    var enrollYear by remember {
        val saved = Settings.enrollYear(ctx)
        mutableStateOf(
            if (saved > 0 || Settings.enrollYearSet(ctx)) saved else currentAcademicStartYear()
        )
    }
    var source by remember { mutableStateOf(Settings.timetableSource(ctx)) }
    var nameMode by remember { mutableStateOf(Settings.nameMode(ctx)) }
    var customName by remember { mutableStateOf(Settings.customName(ctx)) }

    val breathe = rememberInfiniteTransition(label = "breathe")
    val iconScale by breathe.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "iconScale",
    )

    fun finish() {
        Settings.setEnrollYear(ctx, enrollYear)
        Settings.setTimetableSource(ctx, source)
        Settings.setNameMode(ctx, nameMode)
        Settings.setCustomName(ctx, customName)
        onDone()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.surface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .height(36.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            SkipAction(
                visible = pagerState.currentPage < PAGES.lastIndex,
                onSkip = { finish() },
            )
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) { page ->
            val p = PAGES[page]
            val compact = page == PAGE_GRADE || page == PAGE_NAME || page == PAGE_PREF
            val offset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp)
                    .graphicsLayer {
                        val a = abs(offset).coerceIn(0f, 1f)
                        alpha = 1f - a * 0.55f
                        val s = 1f - a * 0.08f
                        scaleX = s
                        scaleY = s
                        translationY = a * 18.dp.toPx()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .size(if (compact) 100.dp else 128.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                    alpha = 0.35f + (iconScale - 1f) / 0.06f * 0.65f
                                }
                                .clip(CircleShape)
                                .background(c.primary.copy(alpha = 0.07f)),
                        )
                        Box(
                            Modifier
                                .size(if (compact) 80.dp else 104.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                                .clip(CircleShape)
                                .background(c.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(p.icon),
                                contentDescription = null,
                                tint = c.primary,
                                modifier = Modifier.size(if (compact) 42.dp else 54.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
                    Text(
                        p.title,
                        fontSize = if (compact) 20.sp else 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                    )
                    Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
                    Text(
                        p.body,
                        fontSize = if (compact) 13.sp else 14.sp,
                        lineHeight = if (compact) 20.sp else 22.sp,
                        color = c.onSurfaceVariantSummary,
                        textAlign = TextAlign.Center,
                    )
                    if (page == PAGE_GRADE) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            gradeChoices.chunked(2).forEach { row ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    row.forEach { y ->
                                        ChoiceChip(
                                            label = if (y == 0) "无" else gradeLabel(y),
                                            selected = y == enrollYear,
                                            onClick = {
                                                enrollYear = y
                                                Settings.setEnrollYear(ctx, y)
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    if (page == PAGE_NAME) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            ChoiceRow(
                                options = NAME_MODE_LABELS,
                                selectedIndex = NAME_MODE_VALUES.indexOf(nameMode).coerceAtLeast(0),
                                onSelect = { i ->
                                    nameMode = NAME_MODE_VALUES[i]
                                    Settings.setNameMode(ctx, nameMode)
                                },
                            )
                            AnimatedVisibility(
                                visible = nameMode == "custom",
                                enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                                exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
                            ) {
                                TextField(
                                    value = customName,
                                    onValueChange = { customName = it.take(12) },
                                    label = "昵称",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    if (page == PAGE_PREF) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PreferenceGroup("深色模式") {
                                ChoiceRow(
                                    options = THEME_MODE_LABELS,
                                    selectedIndex = THEME_MODE_VALUES.indexOf(themeMode).coerceAtLeast(0),
                                    onSelect = { i -> onThemeModeChange(THEME_MODE_VALUES[i]) },
                                )
                            }
                            PreferenceGroup("主题色") {
                                ChoiceRow(
                                    options = listOf("默认", "跟随壁纸取色"),
                                    selectedIndex = if (themeMonet) 1 else 0,
                                    onSelect = { i -> onThemeMonetChange(i == 1) },
                                )
                            }
                            PreferenceGroup("课表来源") {
                                ChoiceRow(
                                    options = listOf("教务 + 实验", "仅教务"),
                                    selectedIndex = if (source == "jw") 1 else 0,
                                    onSelect = { i ->
                                        source = if (i == 1) "jw" else "all"
                                        Settings.setTimetableSource(ctx, source)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 18.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(PAGES.size) { i ->
                val selected = i == pagerState.currentPage
                val dotWidth by animateDpAsState(
                    targetValue = if (selected) 18.dp else 6.dp,
                    animationSpec = tween(220),
                    label = "dotWidth",
                )
                val dotColor by animateColorAsState(
                    targetValue = if (selected) c.primary else c.dividerLine,
                    animationSpec = tween(220),
                    label = "dotColor",
                )
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(dotWidth)
                        .clip(RoundedCornerShape(3.dp))
                        .background(dotColor),
                )
            }
        }
        Button(
            onClick = {
                if (pagerState.currentPage == PAGES.lastIndex) {
                    finish()
                } else {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp).height(52.dp),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text(
                if (pagerState.currentPage == PAGES.lastIndex) "开始使用" else "下一步",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SkipAction(visible: Boolean, onSkip: () -> Unit) {
    val c = MiuixTheme.colorScheme
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(160)),
        exit = fadeOut(tween(120)),
    ) {
        Text(
            "跳过",
            fontSize = 14.sp,
            color = c.onSurfaceVariantSummary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onSkip)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun PreferenceGroup(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        content()
    }
}

@Composable
private fun ChoiceRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            ChoiceChip(
                label = label,
                selected = i == selectedIndex,
                onClick = { onSelect(i) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MiuixTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) c.primary else c.surfaceContainerHigh,
        animationSpec = tween(180),
        label = "chipBg",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) c.onPrimary else c.onSurface,
        animationSpec = tween(180),
        label = "chipFg",
    )
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            maxLines = 1,
        )
    }
}
