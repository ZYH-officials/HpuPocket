package com.hpu.timetable.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class TodoItem(
    val id: Long,
    val title: String,
    val done: Boolean,
    /** yyyy-MM-dd，空串表示没有截止日期 */
    val due: String = "",
)

/** 本地待办，存在 SharedPreferences JSON 里 */
object TodoStore {
    private const val PREFS = "todo_store"
    private const val KEY = "todos_json"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(ctx: Context): List<TodoItem> = runCatching {
        val text = prefs(ctx).getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(text)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            TodoItem(
                id = o.optLong("id"),
                title = o.optString("title"),
                done = o.optBoolean("done"),
                due = o.optString("due"),
            ).takeIf { it.title.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    fun add(ctx: Context, title: String, due: String): TodoItem {
        val item = TodoItem(System.currentTimeMillis(), title.trim(), false, due.trim())
        save(ctx, list(ctx) + item)
        return item
    }

    fun toggle(ctx: Context, id: Long) {
        save(ctx, list(ctx).map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    fun remove(ctx: Context, id: Long) {
        save(ctx, list(ctx).filterNot { it.id == id })
    }

    private fun save(ctx: Context, items: List<TodoItem>) {
        val arr = JSONArray()
        items.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("done", t.done)
                    .put("due", t.due)
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
