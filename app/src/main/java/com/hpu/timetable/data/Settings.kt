package com.hpu.timetable.data

import android.content.Context
import java.time.LocalDate

/** 可配置项，存在 SharedPreferences */
object Settings {
    private const val KEY_START = "semester_start"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_MONET = "theme_monet"
    private const val PREFS = "hpu_settings"

    private const val KEY_CLASS_ON = "notify_class_on"
    private const val KEY_CLASS_LEAD = "notify_class_lead"
    private const val KEY_WEEK_ON = "notify_week_on"
    private const val KEY_WEEK_DAY = "notify_week_day"
    private const val KEY_WEEK_MIN = "notify_week_min"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun semesterStart(ctx: Context): LocalDate {
        val raw = prefs(ctx).getString(KEY_START, null) ?: DEFAULT_START
        return runCatching { LocalDate.parse(raw) }.getOrDefault(LocalDate.parse(DEFAULT_START))
    }

    fun setSemesterStart(ctx: Context, date: LocalDate) {
        prefs(ctx).edit().putString(KEY_START, date.toString()).apply()
    }

    // ---------- 外观 ----------

    /** system / light / dark */
    fun themeMode(ctx: Context): String =
        prefs(ctx).getString(KEY_THEME, "system") ?: "system"

    fun setThemeMode(ctx: Context, mode: String) {
        prefs(ctx).edit().putString(KEY_THEME, mode).apply()
    }

    /** 主题色是否跟随系统壁纸（Monet）；false 为 Miuix 默认配色 */
    fun themeMonet(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_MONET, false)

    fun setThemeMonet(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_MONET, on).apply()
    }

    // ---------- 通知设置 ----------

    /** 上课前提醒开关 */
    fun classReminderEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_CLASS_ON, true)

    fun setClassReminderEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_CLASS_ON, on).apply()
    }

    /** 提前多少分钟（5/10/15/20/30） */
    fun classLeadMinutes(ctx: Context): Int = prefs(ctx).getInt(KEY_CLASS_LEAD, 15)

    fun setClassLeadMinutes(ctx: Context, minutes: Int) {
        prefs(ctx).edit().putInt(KEY_CLASS_LEAD, minutes).apply()
    }

    /** 每周课表概览开关 */
    fun weekSummaryEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_WEEK_ON, true)

    fun setWeekSummaryEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_WEEK_ON, on).apply()
    }

    /** 周概览的星期：6=周六，7=周日（只允许这两天） */
    fun weekSummaryDay(ctx: Context): Int = prefs(ctx).getInt(KEY_WEEK_DAY, 7).let { if (it == 6) 6 else 7 }

    /** 周概览的触发时刻，按当天 0 点起的分钟数 */
    fun weekSummaryMinute(ctx: Context): Int = prefs(ctx).getInt(KEY_WEEK_MIN, 9 * 60)

    fun setWeekSummarySchedule(ctx: Context, day: Int, minute: Int) {
        prefs(ctx).edit()
            .putInt(KEY_WEEK_DAY, if (day == 6) 6 else 7)
            .putInt(KEY_WEEK_MIN, minute.coerceIn(0, 23 * 60 + 59))
            .apply()
    }

    // ---------- 公告 ----------

    fun noticeReadIds(ctx: Context): Set<String> {
        val p = prefs(ctx)
        val saved = p.getStringSet("notice_read_ids", null)
        if (saved != null) return saved.toSet()
        // 兼容早期单条已读记录
        val legacy = p.getString("notice_read_id", "") ?: ""
        return if (legacy.isBlank()) emptySet() else setOf(legacy)
    }

    fun markNoticeRead(ctx: Context, id: String) {
        if (id.isBlank()) return
        val ids = HashSet(noticeReadIds(ctx))
        ids += id
        prefs(ctx).edit().putStringSet("notice_read_ids", ids).apply()
    }

    // ---------- 会话检查 ----------

    /** 上次检查会话的时间戳（毫秒），用来做节流 */
    fun lastSessionCheck(ctx: Context): Long = prefs(ctx).getLong("session_check_at", 0L)

    fun setLastSessionCheck(ctx: Context, at: Long) {
        prefs(ctx).edit().putLong("session_check_at", at).apply()
    }

    /** 上次自动重登失败的时刻，0 表示上次是成功的/没试过；用来做 60 秒冷却 */
    fun lastAutoLogin(ctx: Context): Long = prefs(ctx).getLong("auto_login_at", 0L)

    fun setLastAutoLogin(ctx: Context, at: Long) {
        prefs(ctx).edit().putLong("auto_login_at", at).apply()
    }

    // ---------- 首次启动引导 ----------

    fun onboardingSeen(ctx: Context): Boolean = prefs(ctx).getBoolean("onboarding_seen", false)

    fun setOnboardingSeen(ctx: Context, seen: Boolean) {
        prefs(ctx).edit().putBoolean("onboarding_seen", seen).apply()
    }

    // ---------- 入学年级 ----------

    /** 入学年份，如 2026；0 表示不筛选（选「无」或未设置） */
    fun enrollYear(ctx: Context): Int = prefs(ctx).getInt("enroll_year", 0)

    /** 是否主动选过（区分「还没选过」和明确选了「无」） */
    fun enrollYearSet(ctx: Context): Boolean = prefs(ctx).getBoolean("enroll_year_set", false)

    fun setEnrollYear(ctx: Context, year: Int) {
        prefs(ctx).edit()
            .putInt("enroll_year", year.coerceAtLeast(0))
            .putBoolean("enroll_year_set", true)
            .apply()
    }

    // ---------- 称呼 ----------

    /** auto = 登录后自动获取真实姓名；account = 使用学号；custom = 自定义昵称 */
    fun nameMode(ctx: Context): String {
        val raw = prefs(ctx).getString("name_mode", "auto")
        return if (raw == "account" || raw == "custom") raw else "auto"
    }

    fun setNameMode(ctx: Context, mode: String) {
        prefs(ctx).edit().putString("name_mode", if (mode == "account" || mode == "custom") mode else "auto").apply()
    }

    fun customName(ctx: Context): String = prefs(ctx).getString("custom_name", "").orEmpty()

    fun setCustomName(ctx: Context, name: String) {
        prefs(ctx).edit().putString("custom_name", name.trim()).apply()
    }

    // ---------- 一言来源 ----------

    /** hitokoto=综合；hitokoto:i/d/j=诗词/文学/网易云；local=本地语录 */
    fun quoteSource(ctx: Context): String {
        val raw = prefs(ctx).getString("quote_source", "hitokoto")
        return if (raw != null && raw in QUOTE_SOURCE_VALUES) raw else "hitokoto"
    }

    fun setQuoteSource(ctx: Context, source: String) {
        val v = if (source in QUOTE_SOURCE_VALUES) source else "hitokoto"
        prefs(ctx).edit().putString("quote_source", v).apply()
    }

    val QUOTE_SOURCE_VALUES = listOf("hitokoto", "hitokoto:i", "hitokoto:d", "hitokoto:j", "local")

    // ---------- 更新下载镜像 ----------

    /** 用户自定义的镜像前缀（一行一个），内置镜像另在 UpdateDownloader 里 */
    fun updateMirrors(ctx: Context): List<String> =
        prefs(ctx).getString("update_mirrors", "").orEmpty()
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    fun setUpdateMirrors(ctx: Context, mirrors: List<String>) {
        prefs(ctx).edit()
            .putString(
                "update_mirrors",
                mirrors.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n"),
            )
            .apply()
    }

    // ---------- 课表来源 ----------

    /** "all" = 教务 + 实验；"jw" = 只显示教务课表 */
    fun timetableSource(ctx: Context): String =
        if (prefs(ctx).getString("timetable_source", "all") == "jw") "jw" else "all"

    fun setTimetableSource(ctx: Context, source: String) {
        prefs(ctx).edit().putString("timetable_source", if (source == "jw") "jw" else "all").apply()
    }

    // ---------- 微后勤电量摘要 ----------

    /** 首页电量卡展示的最近一次余额摘要，如「3号楼302 · 照明剩余电量 23.45」 */
    fun whqSummary(ctx: Context): String = prefs(ctx).getString("whq_summary", "").orEmpty()

    fun setWhqSummary(ctx: Context, summary: String) {
        prefs(ctx).edit().putString("whq_summary", summary).apply()
    }

    const val DEFAULT_START = "2026-08-31"
}

/** 当前学年开始年份：8 月及以后算新学年 */
fun currentAcademicStartYear(today: LocalDate = LocalDate.now()): Int =
    if (today.monthValue >= 8) today.year else today.year - 1

/** 可选入学年份：当前学年往前 5 届，新的在前 */
fun enrollYearOptions(today: LocalDate = LocalDate.now()): List<Int> {
    val start = currentAcademicStartYear(today)
    return (start downTo start - 4).toList()
}

/** 「2026 级 · 大一」；超过大四只显示「2022 级」 */
fun gradeLabel(year: Int, today: LocalDate = LocalDate.now()): String {
    val diff = currentAcademicStartYear(today) - year
    val name = when (diff) {
        0 -> "大一"
        1 -> "大二"
        2 -> "大三"
        3 -> "大四"
        else -> ""
    }
    return if (name.isBlank()) "$year 级" else "$year 级 · $name"
}
