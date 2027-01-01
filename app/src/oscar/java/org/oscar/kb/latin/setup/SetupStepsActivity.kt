// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.core.view.isVisible
import helium314.keyboard.latin.R

/** Helps to turn the keyboard on and choose it. Goes straight to the home screen when that is done. */
class SetupStepsActivity : OscarActivity() {
    private val hints = listOf(R.id.oscar_enable_hint, R.id.oscar_select_hint, R.id.oscar_try_hint)

    private val inputMethodChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = showProgress()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isOscarEnabled() && isOscarSelected()) {
            openHome()
            return
        }
        showScreen(R.layout.oscar_setup)
        onClick(R.id.oscar_enable) {
            showHint(R.id.oscar_enable_hint)
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        onClick(R.id.oscar_select) {
            showHint(R.id.oscar_select_hint)
            if (isOscarEnabled()) inputMethodManager.showInputMethodPicker()
            else askToEnable()
        }
        onClick(R.id.oscar_try) {
            if (isOscarEnabled() && isOscarSelected()) openHome()
            else askToEnable()
        }
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(inputMethodChanged, IntentFilter(Intent.ACTION_INPUT_METHOD_CHANGED))
    }

    override fun onStop() {
        unregisterReceiver(inputMethodChanged)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        showProgress()
    }

    private fun showProgress() {
        if (isFinishing) return
        if (isOscarEnabled()) markDone(findViewById(R.id.oscar_enable))
        if (isOscarSelected()) markDone(findViewById(R.id.oscar_select))
    }

    private fun markDone(button: Button) {
        button.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E0E0E0"))
        button.setTextColor(Color.GRAY)
        button.setCompoundDrawablesWithIntrinsicBounds(R.drawable.oscar_ic_check, 0, 0, 0)
    }

    private fun showHint(id: Int) = hints.forEach { findViewById<View>(it).isVisible = it == id }

    private fun askToEnable() = Toast.makeText(this, R.string.oscar_enable_hint, Toast.LENGTH_SHORT).show()

    private fun openHome() {
        startActivity(Intent(this, HomeActivity::class.java))
        finish()
    }
}
