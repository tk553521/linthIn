package com.linthin.pinyinime.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.google.android.material.button.MaterialButton
import com.linthin.pinyinime.R
import com.linthin.pinyinime.engine.UserDictionary
import com.linthin.pinyinime.engine.UserPhrases
import com.linthin.pinyinime.prefs.ImePrefs

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.settings_title)

        val prefs = ImePrefs(this)

        val fuzzy = findViewById<SwitchCompat>(R.id.switch_fuzzy)
        val spaceCommit = findViewById<SwitchCompat>(R.id.switch_space_commit)
        val showComposing = findViewById<SwitchCompat>(R.id.switch_show_composing)
        val clipboardSuggest = findViewById<SwitchCompat>(R.id.switch_clipboard_suggest)
        val clearBtn = findViewById<MaterialButton>(R.id.btn_clear_user_dict)

        fuzzy.isChecked = prefs.fuzzyPinyin
        spaceCommit.isChecked = prefs.spaceCommit
        showComposing.isChecked = prefs.showComposing
        clipboardSuggest.isChecked = prefs.clipboardSuggest

        // Whole-row tap toggles the switch; the row itself stays out of the
        // TalkBack focus order (only the Switch is focusable/read aloud).
        findViewById<android.view.View>(R.id.row_fuzzy).setOnClickListener { fuzzy.performClick() }
        findViewById<android.view.View>(R.id.row_space_commit).setOnClickListener { spaceCommit.performClick() }
        findViewById<android.view.View>(R.id.row_show_composing).setOnClickListener { showComposing.performClick() }
        findViewById<android.view.View>(R.id.row_clipboard_suggest).setOnClickListener { clipboardSuggest.performClick() }

        fuzzy.setOnCheckedChangeListener { _, checked -> prefs.fuzzyPinyin = checked }
        spaceCommit.setOnCheckedChangeListener { _, checked -> prefs.spaceCommit = checked }
        showComposing.setOnCheckedChangeListener { _, checked -> prefs.showComposing = checked }
        clipboardSuggest.setOnCheckedChangeListener { _, checked -> prefs.clipboardSuggest = checked }

        clearBtn.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.clear_user_dict_title)
                .setMessage(R.string.clear_user_dict_message)
                .setPositiveButton(R.string.clear_user_dict_confirm) { _, _ ->
                    UserDictionary.get(this).clear()
                    UserPhrases.get(this).clear()
                    Toast.makeText(this, R.string.pref_cleared, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.clear_user_dict_cancel, null)
                .show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
