// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.os.Bundle
import android.widget.TextView
import helium314.keyboard.latin.R

/** The terms of use or the privacy policy. */
class TextActivity : OscarActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showScreen(R.layout.oscar_text)
        findViewById<TextView>(R.id.oscar_text_title).setText(intent.getIntExtra(EXTRA_TITLE, 0))
        findViewById<TextView>(R.id.oscar_text_body).setText(intent.getIntExtra(EXTRA_TEXT, 0))
        onClick(R.id.oscar_text_title) { finish() }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
    }
}
