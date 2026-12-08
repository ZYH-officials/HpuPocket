package com.hpu.timetable.data

import android.content.Context

/** 自定义主题色种子（ARGB）。未设置时跟随系统动态取色。 */
object ThemeStore {
    private const val PREFS = "theme_store"
    private const val KEY_SEED = "seed_argb"
    private const val KEY_STYLE = "palette_style"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun seed(ctx: Context): Int? =
        prefs(ctx).takeIf { it.contains(KEY_SEED) }?.getInt(KEY_SEED, 0)

    fun setSeed(ctx: Context, argb: Int?) {
        val editor = prefs(ctx).edit()
        if (argb == null) editor.remove(KEY_SEED) else editor.putInt(KEY_SEED, argb)
        editor.apply()
    }

    /** 色彩浓度档位：tonalSpot / vibrant / expressive */
    fun style(ctx: Context): String =
        prefs(ctx).getString(KEY_STYLE, "tonalSpot") ?: "tonalSpot"

    fun setStyle(ctx: Context, style: String) {
        prefs(ctx).edit().putString(KEY_STYLE, style).apply()
    }
}
