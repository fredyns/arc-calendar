package id.fredyns.calendar_watch.data

import android.content.Context
import android.content.res.Configuration
import id.fredyns.calendar_watch.render.DialPalette

/** Pilihan tema: gelap, terang, atau mengikuti sistem. Berlaku untuk aplikasi, widget, dan wallpaper. */
enum class ThemeMode { DARK, LIGHT, SYSTEM }

object AppTheme {
    private const val PREFS = "appearance"
    private const val KEY = "theme"

    fun mode(context: Context): ThemeMode =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM

    fun setMode(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
    }

    fun isDark(context: Context): Boolean = when (mode(context)) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun palette(context: Context): DialPalette = if (isDark(context)) DialPalette.DARK else DialPalette.LIGHT
}
