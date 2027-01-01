// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.content.edit
import helium314.keyboard.latin.R

/** The app's icon opens this. Home screens remember it by its name. Shows a welcome the first time. */
class SetupActivity : OscarActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("keyboard_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean(PREF_WELCOMED, false)) {
            goOn()
            return
        }
        showScreen(R.layout.oscar_welcome)
        onClick(R.id.oscar_get_started) {
            prefs.edit { putBoolean(PREF_WELCOMED, true) }
            goOn()
        }
    }

    private fun goOn() {
        startActivity(Intent(this, SetupStepsActivity::class.java))
        finish()
    }

    private companion object {
        const val PREF_WELCOMED = "setup_complete"
    }
}
