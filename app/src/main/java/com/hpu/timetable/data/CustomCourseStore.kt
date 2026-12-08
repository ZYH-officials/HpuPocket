package com.hpu.timetable.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CustomCourse(
    val id: Long,
    val course: String,
    val teacher: String,
    val room: String,
    /** 1..7，周一到周日 */
    val day: Int,
    /** 1..5，第几大节 */
    val big: Int,
    /** 连上几个大节，big + span - 1 <= 5 */
    val span: Int,
    val weekStart: Int,
    val weekEnd: Int,
    /** 0 全部、1 单周、2 双周 */
    val parity: Int,
)

/** 手动添加的课程，合并进课表后和教务/实验课一起展示 */
object CustomCourseStore {
    private const val PREFS = "custom_courses"
    private const val KEY = "courses_json"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<CustomCourse> = runCatching {
        val text = prefs(ctx).getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(text)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            CustomCourse(
                id = o.optLong("id"),
                course = o.optString("course"),
                teacher = o.optString("teacher"),
                room = o.optString("room"),
                day = o.optInt("day", 1),
                big = o.optInt("big", 1),
                span = o.optInt("span", 1),
                weekStart = o.optInt("weekStart", 1),
                weekEnd = o.optInt("weekEnd", 20),
                parity = o.optInt("parity", 0),
            ).takeIf { it.course.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    fun add(ctx: Context, course: CustomCourse) {
        save(ctx, list(ctx) + course.copy(id = System.currentTimeMillis()))
    }

    fun remove(ctx: Context, id: Long) {
        save(ctx, list(ctx).filterNot { it.id == id })
    }

    /** 把手动课程展开成每周实例，追加在 base 之后 */
    fun merge(ctx: Context, base: List<CourseInstance>): List<CourseInstance> {
        val customs = list(ctx)
        if (customs.isEmpty()) return base
        val out = ArrayList(base)
        customs.forEach { c ->
            for (w in c.weekStart..c.weekEnd) {
                if (c.parity == 1 && w % 2 == 0) continue
                if (c.parity == 2 && w % 2 == 1) continue
                out += CourseInstance(
                    week = w,
                    day = c.day,
                    big = c.big,
                    course = c.course,
                    teacher = c.teacher,
                    room = c.room,
                    exp = "",
                    span = c.span,
                    slotFrom = 0,
                    slotTo = 0,
                    customId = c.id,
                )
            }
        }
        return out
    }

    private fun save(ctx: Context, items: List<CustomCourse>) {
        val arr = JSONArray()
        items.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("course", c.course)
                    .put("teacher", c.teacher)
                    .put("room", c.room)
                    .put("day", c.day)
                    .put("big", c.big)
                    .put("span", c.span)
                    .put("weekStart", c.weekStart)
                    .put("weekEnd", c.weekEnd)
                    .put("parity", c.parity)
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
