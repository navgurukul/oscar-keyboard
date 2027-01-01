// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.app.Activity
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.UncachedInputMethodManagerUtils

/** Oscar's own screens, the ones outside the keyboard and its settings. */
abstract class OscarActivity : AppCompatActivity() {
    /** Shows a layout whose root is oscar_screen, clear of the system bars and the keyboard. */
    protected fun showScreen(layout: Int) {
        enableEdgeToEdge()
        setContentView(layout)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.oscar_screen)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    protected fun onClick(id: Int, action: (View) -> Unit) = findViewById<View>(id).setOnClickListener(action)
}

internal val Activity.inputMethodManager get() = getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager
internal fun Activity.isOscarEnabled() = UncachedInputMethodManagerUtils.isThisImeEnabled(this, inputMethodManager)
internal fun Activity.isOscarSelected() = UncachedInputMethodManagerUtils.isThisImeCurrent(this, inputMethodManager)
