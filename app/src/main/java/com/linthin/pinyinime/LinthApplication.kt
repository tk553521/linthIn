package com.linthin.pinyinime

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.linthin.pinyinime.prefs.ImePrefs

class LinthApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(
            when (ImePrefs(this).themeMode) {
                ImePrefs.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ImePrefs.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
