package com.rush.flashcards.ui.theme

import android.content.Context

/**
 * Synchronous SharedPreferences-backed store for theme selection and text scale.
 * Guarantees the saved theme is available before the first Compose frame renders,
 * defaulting to Black Glossy with zero temporary flash on app cold start.
 */
object RushThemePreferences {
    private const val PREFS_NAME = "rush_theme_prefs"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_TEXT_SCALE = "text_scale"

    fun getSavedThemeMode(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_THEME_MODE, null)?.takeIf { it.isNotBlank() }
    }

    fun saveThemeMode(context: Context, mode: String, commitSync: Boolean = false) {
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode)
        if (commitSync) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    fun getSavedTextScale(context: Context, fallback: Float = 1.0f): Float {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getFloat(KEY_TEXT_SCALE, fallback).coerceIn(0.85f, 1.35f)
    }

    fun saveTextScale(context: Context, scale: Float, commitSync: Boolean = false) {
        val clamped = scale.coerceIn(0.85f, 1.35f)
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_TEXT_SCALE, clamped)
        if (commitSync) {
            editor.commit()
        } else {
            editor.apply()
        }
    }

    fun resolveStartupThemeKey(cachedMode: String?, dbMode: String?): String {
        return cachedMode?.takeIf { it.isNotBlank() }
            ?: dbMode?.takeIf { it.isNotBlank() }
            ?: "system"
    }

    fun resolveThemeForStartup(savedMode: String?, systemDark: Boolean): RushAppTheme {
        return RushAppTheme.fromKey(resolveStartupThemeKey(savedMode, null), systemDark)
    }
}
