package com.hpu.timetable.ui.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.TimetableRepository
import com.hpu.timetable.data.currentAcademicStartYear
import com.hpu.timetable.data.enrollYearOptions
import com.hpu.timetable.data.gradeLabel
import com.hpu.timetable.ui.MiuixAlertDialog
import com.hpu.timetable.notify.Notify
import com.hpu.timetable.notify.NotifyScheduler
import com.hpu.timetable.notify.SchedulePlanner
import com.hpu.timetable.update.ApkInstaller
import com.hpu.timetable.update.ApkVerifier
import com.hpu.timetable.update.UpdateChecker
import com.hpu.timetable.update.UpdateDownloader
import com.hpu.timetable.update.UpdateInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponentColors
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private val LEAD_OPTIONS = listOf(5, 10, 15, 20, 30)
private val WEEK_DAY_OPTIONS = listOf("周六", "周日")
private val HOUR_OPTIONS = (6..22).map { String.format("%02d:00", it) }
private val THEME_MODE_VALUES = listOf("system", "light", "dark")
private val THEME_MODE_OPTIONS = listOf("跟随系统", "浅色", "深色")
private val ACCENT_OPTIONS = listOf("默认", "跟随壁纸取色")
private val QUOTE_SOURCE_LABELS = listOf("一言 · 综合", "一言 · 诗词", "一言 · 文学", "一言 · 网易云", "本地语录")

/**
 * 设置页：课表/考试的导入手段和退登录都收在这里。
 * 每一项都带一句说明，避免「点了不知道会发生什么」。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    themeMode: String = "system",
    onThemeChange: (String) -> Unit = {},
    themeMonet: Boolean = false,
    onThemeMonetChange: (Boolean) -> Unit = {},
    onImportLab: () -> Unit,
    onImportLabWeb: () -> Unit,
    onImportJson: (String) -> Unit,
    onPasteExam: (String) -> Unit,
    onLogout: () -> Unit,
    onOpenAbout: () -> Unit = {},
    onTimetableSourceChange: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {},
    onNamePrefChange: () -> Unit = {},
    onQuoteSourceChange: () -> Unit = {},
) {
    var pastingLab by remember { mutableStateOf(false) }
    var labInput by remember { mutableStateOf("") }
    var pastingExam by remember { mutableStateOf(false) }
    var examInput by remember { mutableStateOf("") }
    var confirmingLogout by remember { mutableStateOf(false) }
    var showingWidget by remember { mutableStateOf(false) }
    var widgetPinFailed by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateInfo?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    var timetableSource by remember { mutableStateOf(Settings.timetableSource(ctx)) }
    val yearOptions = remember { enrollYearOptions() }
    val yearItems = remember { yearOptions.map { gradeLabel(it) } + "无" }
    var enrollYear by remember {
        val saved = Settings.enrollYear(ctx)
        mutableStateOf(if (saved > 0 || Settings.enrollYearSet(ctx)) saved else 0)
    }
    var nameMode by remember { mutableStateOf(Settings.nameMode(ctx)) }
    var customName by remember { mutableStateOf(Settings.customName(ctx)) }
    var editingName by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var quoteSource by remember { mutableStateOf(Settings.quoteSource(ctx)) }
    var libTesting by remember { mutableStateOf(false) }
    var libTestResult by remember { mutableStateOf<String?>(null) }
    var customMirrors by remember { mutableStateOf(Settings.updateMirrors(ctx)) }
    var showingMirrors by remember { mutableStateOf(false) }
    var mirrorInput by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var downloadVersion by remember { mutableStateOf("") }
    var downloadInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var downloadDone by remember { mutableLongStateOf(0L) }
    var downloadTotal by remember { mutableLongStateOf(0L) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var readyApk by remember { mutableStateOf<java.io.File?>(null) }
    var downloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun openUpdateInBrowser(url: String) {
        runCatching { uriHandler.openUri(url) }
            .onFailure { toast(ctx, "打不开浏览器") }
    }

    // 参考 AutoJs6：只有界面在前台时才自动调起安装器；放在后台下完就停在「更新已就绪」，回来再点安装
    fun hostResumed(): Boolean =
        (ctx as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
            ?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        downloading = false
        downloadDone = 0L
        downloadTotal = 0L
    }

    fun startUpdateDownload(info: UpdateInfo) {
        cancelDownload()
        downloadInfo = info
        downloadVersion = info.version
        downloadDone = 0L
        downloadTotal = if (info.size > 0L) info.size else 0L
        downloadError = null
        readyApk = null
        downloading = true
        downloadJob = scope.launch {
            val result = UpdateDownloader.download(
                ctx = ctx,
                url = info.url,
                fileName = "HpuPocket-" + info.version + ".apk",
                onProgress = { done, total ->
                    downloadDone = done
                    downloadTotal = total
                },
                expectedSha256 = info.sha256,
                expectedSize = info.size,
            )
            result.onSuccess { file ->
                downloading = false
                // 下载器保证字节与 GitHub 摘要一致；安装前再核对包名、版本号和签名证书
                ApkVerifier.verify(ctx, file, info)
                    .onSuccess { meta ->
                        com.hpu.timetable.AppLog.event("update", "verify ok vc=" + meta.versionCode)
                        readyApk = file
                        if (hostResumed() && ApkInstaller.canInstall(ctx) && ApkInstaller.install(ctx, file)) {
                            readyApk = null
                        }
                    }
                    .onFailure { e ->
                        downloading = false
                        if (e is CancellationException) throw e
                        try {
                            file.delete()
                        } catch (_: Exception) {
                        }
                        com.hpu.timetable.AppLog.event(
                            "update",
                            "verify fail err=" + (e.message ?: e.javaClass.simpleName).take(80),
                        )
                        downloadError = e.message ?: "安装包校验失败"
                    }
            }.onFailure { e ->
                downloading = false
                if (e !is CancellationException) {
                    downloadError = e.message ?: "下载失败"
                }
            }
        }
    }

    // 从相册选一张图，复制到 filesDir 当「我的」页背景
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching { saveProfileBackground(ctx, uri) }
                    .onSuccess { toast(ctx, "背景图已更新") }
                    .onFailure { toast(ctx, "换图失败：" + (it.message ?: "未知错误")) }
            }
        }
    }

    // 导出日志：用户选保存位置，写入脱敏日志快照
    val logExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(com.hpu.timetable.FileLog.snapshot().toByteArray())
                        } ?: error("无法写入文件")
                    }
                }.onSuccess { toast(ctx, "日志已导出") }
                    .onFailure { toast(ctx, "导出失败：" + (it.message ?: "未知错误")) }
            }
        }
    }

    // 通知设置
    var classOn by remember { mutableStateOf(Settings.classReminderEnabled(ctx)) }
    var lead by remember { mutableIntStateOf(Settings.classLeadMinutes(ctx)) }
    var weekOn by remember { mutableStateOf(Settings.weekSummaryEnabled(ctx)) }
    var weekDay by remember { mutableIntStateOf(Settings.weekSummaryDay(ctx)) }
    var weekMinute by remember { mutableIntStateOf(Settings.weekSummaryMinute(ctx)) }

    fun replan() = runCatching { NotifyScheduler.rescheduleAll(ctx) }

    // 从系统授权页回来时刷新「白名单」状态显示
    var bgTick by remember { mutableIntStateOf(0) }
    DisposableEffect(ctx) {
        val owner = ctx as? androidx.lifecycle.LifecycleOwner
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) bgTick++
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    BackHandler { onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = "设置",
                largeTitle = "设置",
                scrollBehavior = scrollBehavior,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = "返回",
                        )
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 28.dp,
                start = 12.dp,
                end = 12.dp,
            ),
        ) {
            section("通知") {
                SwitchPreference(
                    title = "上课提醒",
                    summary = "课前提醒，显示课程和教室",
                    checked = classOn,
                    onCheckedChange = { on ->
                        classOn = on
                        Settings.setClassReminderEnabled(ctx, on)
                        replan()
                    },
                )
                AnimatedVisibility(
                    visible = classOn,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
                ) {
                    OverlayDropdownPreference(
                        title = "提前时间",
                        items = LEAD_OPTIONS.map { "$it 分钟" },
                        selectedIndex = LEAD_OPTIONS.indexOf(lead).coerceAtLeast(0),
                        onSelectedIndexChange = { i ->
                            lead = LEAD_OPTIONS[i]
                            Settings.setClassLeadMinutes(ctx, lead)
                            replan()
                        },
                    )
                }
                SwitchPreference(
                    title = "每周课表概览",
                    summary = "周末提醒下周的课和考试",
                    checked = weekOn,
                    onCheckedChange = { on ->
                        weekOn = on
                        Settings.setWeekSummaryEnabled(ctx, on)
                        replan()
                    },
                )
                AnimatedVisibility(
                    visible = weekOn,
                    enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
                ) {
                    Column {
                        OverlayDropdownPreference(
                            title = "提醒日",
                            items = WEEK_DAY_OPTIONS,
                            selectedIndex = if (weekDay == 6) 0 else 1,
                            onSelectedIndexChange = { i ->
                                weekDay = if (i == 0) 6 else 7
                                Settings.setWeekSummarySchedule(ctx, weekDay, weekMinute)
                                replan()
                            },
                        )
                        OverlayDropdownPreference(
                            title = "提醒时间",
                            items = HOUR_OPTIONS,
                            selectedIndex = (weekMinute / 60 - 6).coerceIn(0, HOUR_OPTIONS.lastIndex),
                            onSelectedIndexChange = { i ->
                                weekMinute = (i + 6) * 60
                                Settings.setWeekSummarySchedule(ctx, weekDay, weekMinute)
                                replan()
                            },
                        )
                    }
                }

                // 保活两件套：闹钟本身是精确的，但小米等 ROM 的省电策略会延迟/吞掉广播，
                // 不进白名单、不开自启，提醒就可能迟到甚至丢
                val batteryOk = remember(bgTick) { isIgnoringBattery(ctx) }
                ArrowPreference(
                    title = "电池优化白名单",
                    summary = if (batteryOk) "闹钟可准时响（已允许）" else "允许后锁屏也能准时提醒",
                    onClick = { requestIgnoreBattery(ctx) },
                )
                ArrowPreference(
                    title = "自启动管理",
                    summary = "清后台后提醒不丢",
                    onClick = { openAutoStartSettings(ctx) },
                )
            }

            section("外观") {
                OverlayDropdownPreference(
                    title = "深色模式",
                    items = THEME_MODE_OPTIONS,
                    selectedIndex = THEME_MODE_VALUES.indexOf(themeMode).coerceAtLeast(0),
                    onSelectedIndexChange = { onThemeChange(THEME_MODE_VALUES[it]) },
                )
                OverlayDropdownPreference(
                    title = "主题色",
                    summary = if (themeMonet) "跟随壁纸取色（Monet）" else "Miuix 默认配色",
                    items = ACCENT_OPTIONS,
                    selectedIndex = if (themeMonet) 1 else 0,
                    onSelectedIndexChange = { onThemeMonetChange(it == 1) },
                )
                ArrowPreference(
                    title = "桌面小组件",
                    summary = "今天的课和教室，放在桌面随时看",
                    onClick = { showingWidget = true },
                )
                ArrowPreference(
                    title = "更换背景图",
                    summary = "用在「我的」页顶部",
                    onClick = { bgPicker.launch("image/*") },
                )
                ArrowPreference(
                    title = "恢复默认背景",
                    onClick = {
                        runCatching { profileBackgroundFile(ctx).delete() }
                        toast(ctx, "已恢复默认背景")
                    },
                )
            }

            section("课表") {
                OverlayDropdownPreference(
                    title = "课表来源",
                    summary = if (timetableSource == "jw") "只显示教务课表" else "教务课表 + 实验课表",
                    items = listOf("教务 + 实验", "仅教务"),
                    selectedIndex = if (timetableSource == "jw") 1 else 0,
                    onSelectedIndexChange = { i ->
                        val v = if (i == 1) "jw" else "all"
                        timetableSource = v
                        Settings.setTimetableSource(ctx, v)
                        onTimetableSourceChange()
                    },
                )
                OverlayDropdownPreference(
                    title = "入学年级",
                    summary = if (enrollYear > 0) "只显示该年级及之后的学期" else "不筛选学期",
                    items = yearItems,
                    selectedIndex = yearOptions.indexOf(enrollYear)
                        .let { if (enrollYear > 0 && it >= 0) it else yearItems.lastIndex },
                    onSelectedIndexChange = { i ->
                        enrollYear = if (i == yearItems.lastIndex) 0 else yearOptions.getOrElse(i) { 0 }
                        Settings.setEnrollYear(ctx, enrollYear)
                    },
                )
            }

            section("称呼") {
                OverlayDropdownPreference(
                    title = "显示方式",
                    summary = when (nameMode) {
                        "account" -> "显示学号"
                        "custom" -> "自定义昵称"
                        else -> "自动获取姓名"
                    },
                    items = listOf("自动获取", "使用学号", "自定义"),
                    selectedIndex = when (nameMode) {
                        "account" -> 1
                        "custom" -> 2
                        else -> 0
                    },
                    onSelectedIndexChange = { i ->
                        nameMode = when (i) {
                            1 -> "account"
                            2 -> "custom"
                            else -> "auto"
                        }
                        Settings.setNameMode(ctx, nameMode)
                        onNamePrefChange()
                    },
                )
                AnimatedVisibility(
                    visible = nameMode == "custom",
                    enter = fadeIn(tween(180)) + expandVertically(tween(200)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(150)),
                ) {
                    ArrowPreference(
                        title = "昵称",
                        summary = customName.ifBlank { "未设置" },
                        onClick = {
                            nameInput = customName
                            editingName = true
                        },
                    )
                }
            }

            section("一言") {
                val quoteIndex = Settings.QUOTE_SOURCE_VALUES.indexOf(quoteSource).coerceAtLeast(0)
                OverlayDropdownPreference(
                    title = "来源",
                    summary = QUOTE_SOURCE_LABELS.getOrElse(quoteIndex) { QUOTE_SOURCE_LABELS.first() },
                    items = QUOTE_SOURCE_LABELS,
                    selectedIndex = quoteIndex,
                    onSelectedIndexChange = { i ->
                        quoteSource = Settings.QUOTE_SOURCE_VALUES.getOrElse(i) { "hitokoto" }
                        Settings.setQuoteSource(ctx, quoteSource)
                        onQuoteSourceChange()
                    },
                )
            }

            section("实验课表") {
                val labState = TimetableRepository.labSemesterState(ctx)
                val labSavedAt = TimetableRepository.labSavedSemester(ctx)
                ArrowPreference(
                    title = "自动导入",
                    summary = when (labState) {
                        TimetableRepository.LabSemester.NONE -> "未导入"
                        TimetableRepository.LabSemester.CURRENT -> "已导入（本学期）"
                        TimetableRepository.LabSemester.STALE ->
                            "已导入，但属于 " + labSavedAt + " 学期，需重新导入"
                    },
                    onClick = onImportLab,
                )
                ArrowPreference(
                    title = "网页导入",
                    summary = "自动导入失败时用",
                    onClick = onImportLabWeb,
                )
                ArrowPreference(
                    title = "粘贴 JSON",
                    summary = "自动导入失败时用",
                    onClick = { labInput = ""; pastingLab = true },
                )
            }

            section("考试安排") {
                ArrowPreference(
                    title = "粘贴页面源码",
                    summary = "自动获取失败时用",
                    onClick = { examInput = ""; pastingExam = true },
                )
            }

            section("诊断") {
                ArrowPreference(
                    title = "导出日志",
                    summary = "出问题时导出排查",
                    onClick = {
                        val stamp = java.time.LocalDateTime.now()
                            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
                        logExporter.launch("hpupocket-log-$stamp.txt")
                    },
                )
            }

            // 开发者选项只在 dev 分支开放（BuildConfig.DEV_OPTIONS）
            if (com.hpu.timetable.BuildConfig.DEV_OPTIONS) {
                section("开发者选项") {
                    ArrowPreference(
                        title = "重看使用导引",
                        summary = "再走一遍首次启动的导引页",
                        onClick = {
                            Settings.setOnboardingSeen(ctx, false)
                            onReplayOnboarding()
                        },
                    )
                    ArrowPreference(
                        title = "测试图书馆只读接口",
                        summary = if (libTesting) "正在通过 CAS 登录态拉取…" else "场馆、阅览室、座位图、我的预约",
                        onClick = {
                            if (libTesting) return@ArrowPreference
                            libTesting = true
                            scope.launch {
                                val result = com.hpu.timetable.data.auth.SessionGate.run(
                                    ctx, allowLogin = true, notifyGlobal = false,
                                ) {
                                    val lib = com.hpu.timetable.data.lib.LibClient(ctx)
                                    val filters = lib.fetchFilters().getOrThrow()
                                    val building = filters.buildings.firstOrNull() ?: error("没有可选场馆")
                                    val date = filters.dates.firstOrNull() ?: java.time.LocalDate.now().toString()
                                    val floors = lib.fetchFloors(building.id).getOrThrow()
                                    val rooms = lib.fetchRoomStats(building.id, date).getOrThrow()
                                    val room = rooms.firstOrNull()
                                    val layout = room?.let { lib.fetchLayout(it.roomId, date).getOrThrow() }
                                    val user = lib.fetchUser().getOrThrow()
                                    val current = lib.fetchCurrentReservations().getOrThrow()
                                    val history = lib.fetchHistory(1, 20).getOrThrow()
                                    val violations = lib.fetchViolations().getOrThrow()
                                    buildString {
                                        append("场馆 ").append(filters.buildings.size)
                                        append("：").append(filters.buildings.joinToString("、") { it.name }.take(60)).append("\n")
                                        append("日期 ").append(filters.dates.take(3).joinToString("、")).append("\n")
                                        append("楼层 ").append(floors.size).append("，阅览室 ").append(rooms.size).append("\n")
                                        if (room != null) {
                                            append("示例 ").append(room.room).append("：空闲 ")
                                            append(room.free).append("/").append(room.totalSeats).append("\n")
                                        }
                                        if (layout != null) {
                                            append("座位图 ").append(layout.seats.size).append(" 座，空闲 ")
                                            append(layout.seats.count { it.available }).append("\n")
                                        }
                                        append("用户 ").append(user.name.ifBlank { user.username })
                                        append("，违约 ").append(user.violationCount).append("\n")
                                        append("当前预约 ").append(current.size).append("，历史 ")
                                        append(history.reservations.size).append("（共 ").append(history.total ?: "?").append("）\n")
                                        append("违约记录 ").append(violations.size)
                                    }
                                }
                                libTesting = false
                                libTestResult = result.getOrElse { e ->
                                    "失败：" + when (e) {
                                        is com.hpu.timetable.data.auth.ReloginCooldownException ->
                                            "刚重登过，" + e.waitSeconds + " 秒后再试"
                                        is com.hpu.timetable.data.auth.SessionExpiredException ->
                                            "登录已过期，且无法自动重登"
                                        else -> e.message ?: "未知错误"
                                    }
                                }
                            }
                        },
                    )
                    ArrowPreference(
                        title = "测试周概览通知",
                        onClick = {
                            val s = SchedulePlanner.nextWeekSummary(ctx)
                            if (s == null) toast(ctx, "下周没课，正式推送时不会发") else {
                                Notify.postWeekSummary(ctx, s)
                                toast(ctx, "已发送")
                            }
                        },
                    )
                    ArrowPreference(
                        title = "测试上课提醒通知",
                        onClick = {
                            val slot = SchedulePlanner.upcomingClasses(ctx).firstOrNull()
                            if (slot != null) {
                                Notify.postClassReminder(ctx, slot.course, slot.start.toLocalTime(), lead, slot.course.week)
                            } else {
                                val demo = com.hpu.timetable.data.CourseInstance(
                                    week = 1, day = 1, big = 1, course = "示例课程",
                                    teacher = "示例老师", room = "示例教室 101", exp = "",
                                )
                                Notify.postClassReminder(ctx, demo, java.time.LocalTime.of(8, 0), lead, 1)
                            }
                            toast(ctx, "已发送")
                        },
                    )
                    ArrowPreference(
                        title = "模拟会话过期",
                        summary = "清会话，保留缓存和密码",
                        onClick = {
                            com.hpu.timetable.data.auth.PersistCookieJar(ctx).clear()
                            Settings.setLastSessionCheck(ctx, 0L) // 已无启动检测，保留以兼容旧数据
                            toast(ctx, "已清除，重开 App 生效")
                        },
                    )
                    ArrowPreference(
                        title = "测试验证码识别",
                        onClick = {
                            scope.launch {
                                val text = runCatching {
                                    val cas = com.hpu.timetable.data.auth.CasClient(
                                        com.hpu.timetable.data.auth.PersistCookieJar(ctx)
                                    )
                                    cas.openLoginPage()
                                    val cap = cas.fetchCaptcha()
                                    val bytes = android.util.Base64.decode(
                                        cap.base64.split(",").last(), android.util.Base64.DEFAULT
                                    )
                                    val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    bmp?.let { com.hpu.timetable.data.auth.CaptchaSolver.solve(it) }
                                }.getOrNull()
                                com.hpu.timetable.AppLog.d("HPU_CAPTCHA", "solve=" + text)
                                toast(ctx, if (text != null) "识别结果：$text" else "没认出来，会退回手动")
                            }
                        },
                    )
                }
            }

            section("关于") {
                ArrowPreference(
                    title = "检查更新",
                    summary = if (updateChecking) "正在检查…" else "当前 v" + UpdateChecker.currentVersion(),
                    onClick = {
                        if (!updateChecking) {
                            updateChecking = true
                            scope.launch {
                                val r = UpdateChecker.check(ctx)
                                updateChecking = false
                                r.onSuccess { info ->
                                    if (info != null) updateResult = info
                                    else toast(ctx, "已是最新版本")
                                }.onFailure {
                                    toast(ctx, "检查失败：" + (it.message ?: "网络错误"))
                                }
                            }
                        }
                    },
                )
                ArrowPreference(
                    title = "下载镜像",
                    summary = if (customMirrors.isEmpty()) {
                        "内置 " + UpdateDownloader.builtInMirrors.size + " 个节点，自动测速 + 8 路并发"
                    } else {
                        "自定义 " + customMirrors.size + " 个 + 内置 " +
                            UpdateDownloader.builtInMirrors.size + " 个，自动测速"
                    },
                    onClick = {
                        customMirrors = Settings.updateMirrors(ctx)
                        mirrorInput = ""
                        showingMirrors = true
                    },
                )
                ArrowPreference(
                    title = "关于河理课表",
                    summary = "版本与数据来源",
                    onClick = onOpenAbout,
                )
            }

            section("账号") {
                ArrowPreference(
                    title = "退出登录",
                    summary = "清除登录状态和课表缓存",
                    titleColor = BasicComponentColors(
                        color = MiuixTheme.colorScheme.error,
                        disabledColor = MiuixTheme.colorScheme.disabledOnSurface,
                    ),
                    onClick = { confirmingLogout = true },
                )
            }
        }
    }

    libTestResult?.let { msg ->
        MiuixAlertDialog(
            show = true,
            title = "图书馆只读测试",
            summary = msg,
            confirmText = "关闭",
            onConfirm = { libTestResult = null },
            onDismissRequest = { libTestResult = null },
            dismissText = null,
        )
    }

    if (editingName) {
        MiuixAlertDialog(
            show = true,
            title = "更改昵称",
            confirmText = "保存",
            onConfirm = {
                val trimmed = nameInput.trim().take(12)
                customName = trimmed
                Settings.setCustomName(ctx, trimmed)
                editingName = false
                onNamePrefChange()
            },
            onDismissRequest = { editingName = false },
        ) {
            TextField(
                value = nameInput,
                onValueChange = { nameInput = it.take(12) },
                label = "昵称",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (pastingLab) {
        MiuixAlertDialog(
            show = true,
            title = "粘贴实验平台课表 JSON",
            summary = "实验平台课表页 → F12 → Network → listStuYearterm → 复制响应",
            confirmText = "导入",
            onConfirm = {
                if (labInput.isNotBlank()) onImportJson(labInput.trim())
                pastingLab = false
            },
            onDismissRequest = { pastingLab = false },
        ) {
            TextField(
                value = labInput,
                onValueChange = { labInput = it },
                label = "JSON",
                minLines = 4,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (pastingExam) {
        MiuixAlertDialog(
            show = true,
            title = "粘贴考试页面 HTML",
            summary = "教务「我的考试」→ 查看网页源代码 → 全选复制",
            confirmText = "解析",
            onConfirm = {
                if (examInput.isNotBlank()) onPasteExam(examInput)
                pastingExam = false
            },
            onDismissRequest = { pastingExam = false },
        ) {
            TextField(
                value = examInput,
                onValueChange = { examInput = it },
                label = "HTML",
                minLines = 4,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showingWidget) {
        MiuixAlertDialog(
            show = true,
            title = "桌面小组件",
            summary = "在桌面显示今天的课程、教室和明天的预告，课多时卡片内可上下滑动。" +
                "放在桌面后长按可拖成 2×2 到 4×6。",
            confirmText = "添加到桌面",
            onConfirm = {
                showingWidget = false
                addWidgetToHome(ctx) { widgetPinFailed = true }
            },
            dismissText = "关闭",
            onDismissRequest = { showingWidget = false },
        )
    }

    if (widgetPinFailed) {
        MiuixAlertDialog(
            show = true,
            title = "无法自动添加",
            summary = "可以长按桌面空白处，从「小组件」里手动添加。" +
                "小米/红米若仍不出现，请允许「桌面快捷方式」。",
            confirmText = "去设置",
            onConfirm = {
                widgetPinFailed = false
                openShortcutPermission(ctx)
            },
            dismissText = "知道了",
            onDismissRequest = { widgetPinFailed = false },
        )
    }

    updateResult?.let { info ->
        val canInApp = UpdateDownloader.isApkUrl(info.url)
        MiuixAlertDialog(
            show = true,
            title = "发现新版本 " + info.version,
            confirmText = if (canInApp) "下载更新" else "去下载",
            onConfirm = {
                updateResult = null
                if (canInApp) startUpdateDownload(info) else openUpdateInBrowser(info.url)
            },
            dismissText = "以后再说",
            onDismissRequest = { updateResult = null },
        ) {
            if (info.prerelease) {
                Text(
                    "预发行版",
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            if (info.size > 0L) {
                Text(
                    "安装包 " + String.format(java.util.Locale.ROOT, "%.1f MB", info.size / 1048576.0) +
                        if (info.sha256 != null) " · 下载后校验 SHA-256 与签名" else " · 下载后校验签名",
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                info.notes.trim().ifBlank { "更新内容见发行页" }.take(800),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
            )
        }
    }

    if (downloading) {
        val c = MiuixTheme.colorScheme
        val progress = if (downloadTotal > 0L) {
            (downloadDone.toFloat() / downloadTotal.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val status = when {
            downloadTotal > 0L && downloadDone == 0L ->
                "v" + downloadVersion + " · 正在并发测速选择最快镜像…"
            downloadTotal > 0L ->
                "v" + downloadVersion + " · " + (progress * 100).toInt() + "%"
            else ->
                "v" + downloadVersion + " · " + String.format(java.util.Locale.ROOT, "%.1f MB", downloadDone / 1048576.0)
        }
        MiuixAlertDialog(
            show = true,
            title = "正在下载更新",
            summary = status,
            confirmText = "取消",
            onConfirm = { cancelDownload() },
            onDismissRequest = { cancelDownload() },
            dismissText = null,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(c.surfaceContainerHigh),
            ) {
                if (progress > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(c.primary),
                    )
                }
            }
        }
    }

    readyApk?.let { file ->
        // 从系统授权页回来（ON_RESUME 让 bgTick 变化）时重新判断，直接显示「安装」
        val canInstall = remember(file, bgTick) { ApkInstaller.canInstall(ctx) }
        MiuixAlertDialog(
            show = true,
            title = "更新已就绪",
            summary = if (canInstall) {
                "HpuPocket-" + downloadVersion + " 已下载完成，并通过完整性校验"
            } else {
                "已下载并通过校验；需要允许安装未知应用才能继续"
            },
            confirmText = if (canInstall) "安装" else "去授权",
            onConfirm = {
                if (ApkInstaller.canInstall(ctx)) {
                    if (ApkInstaller.install(ctx, file)) readyApk = null else toast(ctx, "调不起系统安装器")
                } else {
                    ApkInstaller.openPermissionSettings(ctx)
                }
            },
            dismissText = "稍后",
            onDismissRequest = { readyApk = null },
        )
    }

    downloadError?.let { err ->
        MiuixAlertDialog(
            show = true,
            title = "更新未完成",
            summary = err + "\n可以改用浏览器下载",
            confirmText = "浏览器打开",
            onConfirm = {
                downloadError = null
                downloadInfo?.let { openUpdateInBrowser(it.url) }
            },
            dismissText = "关闭",
            onDismissRequest = { downloadError = null },
        )
    }

    if (showingMirrors) {
        val c = MiuixTheme.colorScheme
        MiuixAlertDialog(
            show = true,
            title = "更新下载镜像",
            summary = "下载前并发测速选最快节点，8 路分段并行；失败自动换源，GitHub 官方兜底",
            confirmText = "添加",
            onConfirm = {
                val v = mirrorInput.trim()
                when {
                    !v.startsWith("http://") && !v.startsWith("https://") ->
                        toast(ctx, "请输入 http(s) 开头的镜像地址")
                    v in customMirrors -> toast(ctx, "已存在")
                    else -> {
                        customMirrors = customMirrors + v
                        Settings.setUpdateMirrors(ctx, customMirrors)
                        mirrorInput = ""
                        toast(ctx, "已添加")
                    }
                }
            },
            dismissText = "关闭",
            onDismissRequest = { showingMirrors = false },
        ) {
            if (customMirrors.isEmpty()) {
                Text("还没有自定义镜像", fontSize = 12.sp, color = c.onSurfaceVariantSummary)
            } else {
                customMirrors.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            m,
                            fontSize = 12.sp,
                            color = c.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "移除",
                            fontSize = 12.sp,
                            color = c.error,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    customMirrors = customMirrors - m
                                    Settings.setUpdateMirrors(ctx, customMirrors)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Text(
                "内置 " + UpdateDownloader.builtInMirrors.size + " 个镜像：" +
                    UpdateDownloader.builtInMirrors.joinToString("、") { it.removePrefix("https://").trimEnd('/') },
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = c.onSurfaceVariantSummary,
            )
            TextField(
                value = mirrorInput,
                onValueChange = { mirrorInput = it },
                label = "镜像地址前缀，如 https://ghproxy.net/",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (confirmingLogout) {
        MiuixAlertDialog(
            show = true,
            title = "退出登录？",
            summary = "清除登录状态和课表缓存，实验课表数据保留。",
            confirmText = "退出",
            onConfirm = {
                confirmingLogout = false
                onLogout()
            },
            onDismissRequest = { confirmingLogout = false },
            danger = true,
        )
    }
}

/** 一段设置：SmallTitle + 整组内容放进一张 Card（照 HuaweiPods 的 section 写法） */
private fun LazyListScope.section(title: String, content: @Composable () -> Unit) {
    item(key = title) {
        SmallTitle(
            text = title,
            insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        )
        Card { content() }
    }
}

private fun toast(ctx: android.content.Context, msg: String) {
    android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
}

/** 请求桌面固定小组件；系统返回 false 时才提示手动添加 */
private fun addWidgetToHome(ctx: android.content.Context, onFailed: () -> Unit) {
    val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
    val provider = android.content.ComponentName(
        ctx, com.hpu.timetable.widget.ScheduleWidget::class.java
    )
    val requested = runCatching { mgr.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
    if (!requested) onFailed()
}

/** 直达小米权限编辑页；打不开就退回应用详情页 */
private fun openShortcutPermission(ctx: android.content.Context) {
    val intents = buildList {
        if (android.os.Build.BRAND.lowercase() in listOf("xiaomi", "redmi", "poco")) {
            add(
                android.content.Intent("miui.intent.action.APP_PERM_EDITOR")
                    .setClassName(
                        "com.miui.securitycenter",
                        "com.miui.permcenter.permissions.PermissionsEditorActivity",
                    )
                    .putExtra("extra_pkgname", ctx.packageName)
            )
        }
        add(
            android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + ctx.packageName),
            )
        )
    }
    for (intent in intents) {
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(intent) }.isSuccess) return
    }
    toast(ctx, "请到应用信息 → 权限管理里允许「桌面快捷方式」")
}

/** 是否已在电池优化白名单里 */
private fun isIgnoringBattery(ctx: android.content.Context): Boolean =
    ctx.getSystemService(android.os.PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(ctx.packageName) ?: false

/** 弹系统「忽略电池优化」授权框；个别机型没有这个框就退回系统设置页 */
private fun requestIgnoreBattery(ctx: android.content.Context) {
    val ok = runCatching {
        ctx.startActivity(
            android.content.Intent(
                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                android.net.Uri.parse("package:" + ctx.packageName),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
    if (!ok) {
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { toast(ctx, "请手动到系统设置里允许后台运行") }
    }
}

/** 按品牌直达各家「自启动管理」页；认不出的机型退回应用详情页 */
private fun openAutoStartSettings(ctx: android.content.Context) {
    val brand = android.os.Build.BRAND.lowercase()
    val maker = android.os.Build.MANUFACTURER.lowercase()
    val candidates = when {
        brand in listOf("xiaomi", "redmi", "poco") || maker == "xiaomi" -> listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        brand in listOf("huawei", "honor") || maker in listOf("huawei", "honor") -> listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        )
        brand in listOf("oppo", "oneplus", "realme") || maker in listOf("oppo", "oneplus", "realme") -> listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
        )
        brand in listOf("vivo", "iqoo") || maker == "vivo" -> listOf(
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManagerActivity",
        )
        else -> emptyList() // 三星/Pixel 等没有自启动概念，直接退应用详情页
    }
    for ((pkg, cls) in candidates) {
        val ok = runCatching {
            ctx.startActivity(
                android.content.Intent().setClassName(pkg, cls)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (ok) return
    }
    runCatching {
        ctx.startActivity(
            android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + ctx.packageName),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { toast(ctx, "请手动到系统设置里允许自启动") }
}
