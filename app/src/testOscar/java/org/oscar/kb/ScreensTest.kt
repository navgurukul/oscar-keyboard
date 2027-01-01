// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.oscar.kb.account.OnlineSettingsActivity
import org.oscar.kb.latin.setup.HomeActivity
import org.oscar.kb.latin.setup.PromptHistoryActivity
import org.oscar.kb.latin.setup.SetupActivity
import org.oscar.kb.latin.setup.SetupStepsActivity
import org.oscar.kb.latin.setup.TextActivity
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Oscar's own screens open, and lead to the right ones. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class])
class ScreensTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private inline fun <reified T : Activity> open(intent: Intent? = null): T =
        Robolectric.buildActivity(T::class.java, intent).setup().get().also { shadowOf(Looper.getMainLooper()).idle() }

    private fun Activity.tap(id: Int) = assertTrue(findViewById<View>(id).performClick())
    private fun Activity.next() = shadowOf(this).nextStartedActivity?.component?.className

    @Test fun `the welcome is shown once`() {
        val first = open<SetupActivity>()
        assertNull(first.next())
        first.tap(R.id.oscar_get_started)
        assertEquals(SetupStepsActivity::class.java.name, first.next())
        val second = open<SetupActivity>()
        assertEquals(SetupStepsActivity::class.java.name, second.next())
        assertTrue(second.isFinishing)
    }

    @Test fun `people who saw the old welcome do not see it again`() {
        app.getSharedPreferences("keyboard_prefs", Context.MODE_PRIVATE).edit { putBoolean("setup_complete", true) }
        assertEquals(SetupStepsActivity::class.java.name, open<SetupActivity>().next())
    }

    @Test fun `home has a field to try the keyboard, and back closes it`() {
        val home = open<HomeActivity>()
        val field = home.findViewById<View>(R.id.et_openOscar)
        assertFalse(field.isVisible)
        home.tap(R.id.iv_oscar)
        assertTrue(field.isVisible)
        home.onBackPressedDispatcher.onBackPressed()
        assertFalse(field.isVisible)
        assertFalse(home.isFinishing)
    }

    @Test fun `texts, history and settings open`() {
        val text = open<TextActivity>(Intent().putExtra(TextActivity.EXTRA_TITLE, R.string.oscar_privacy_title)
            .putExtra(TextActivity.EXTRA_TEXT, R.string.oscar_privacy_policy))
        assertTrue("Improve my words online" in text.findViewById<TextView>(R.id.oscar_text_body).text)
        open<PromptHistoryActivity>()
        open<OnlineSettingsActivity>()
        open<SettingsActivity>()
    }
}
