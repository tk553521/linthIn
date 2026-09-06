package com.linthin.pinyinime.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.content.res.Configuration
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.linthin.pinyinime.R
import com.linthin.pinyinime.prefs.ImePrefs

class MainActivity : AppCompatActivity() {
    private lateinit var screen: HomeScreen
    private val inputMethods get() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen = HomeScreen(this)
        setContentView(screen)
        window.navigationBarColor = getColor(if (Build.VERSION.SDK_INT >= 26) R.color.app_bg else R.color.hero_bg)
        val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        screen.onEnable = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        screen.onSelect = { inputMethods.showInputMethodPicker() }
        screen.onOpenSettings = { section ->
            startActivity(Intent(this, SettingsActivity::class.java).putExtra("section", section))
        }
        screen.onTest = {
            screen.revealTestInput()
            screen.testInput.post { inputMethods.showSoftInput(screen.testInput, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The system IME picker is a dialog: selecting a keyboard does not resume the activity.
        if (hasFocus && ::screen.isInitialized) refreshStatus()
    }

    private fun refreshStatus() {
        val enabled = inputMethods.enabledInputMethodList.any {
            it.packageName == packageName && it.serviceName == "${packageName}.PinyinImeService"
        }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.let(ComponentName::unflattenFromString)
            ?.let { it.packageName == packageName && it.className == "${packageName}.PinyinImeService" } == true
        screen.refresh(enabled, current, ImePrefs(this))
    }
}
