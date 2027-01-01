// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.checkVersionUpgrade
import helium314.keyboard.latin.common.encodeBase36
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.JniUtils
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.mainLayoutName
import helium314.keyboard.latin.utils.prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.oscar.kb.latin.LatinIME
import org.oscar.kb.latin.VoiceStripView
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** People who already have Oscar AI Keyboard 2.4 keep what they set up, and what Android remembers about it. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class])
class UpdateTest {
    private val context: Context = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = context.prefs()

    /** The settings as version 2.4 (14) stored them. */
    private fun installOldVersion(more: SharedPreferences.Editor.() -> Unit = {}) {
        stop()
        prefs.edit {
            clear()
            putInt("version_code", 14)
            putString("enabled_subtypes", "hi:hindi;en-US:qwerty;bn-IN:bengali;de:qwerty")
            putString("selected_subtype", "hi:hindi")
            putString("additional_subtypes", "de:qwerty:AsciiCapable")
            putBoolean("gesture_input", true)
            putBoolean("auto_correction", true)
            more()
        }
    }

    /** Settings outlives the app in tests, and would act on what the old version writes. */
    private fun stop() =
        Settings::class.java.getDeclaredField("mSettingsValues").apply { isAccessible = true }.set(Settings.getInstance(), null)

    /** The first start of the new version. */
    private fun start() {
        stop()
        ApplicationProvider.getApplicationContext<Application>().onCreate()
    }

    private fun enabled() = SubtypeSettings.getEnabledSubtypes().map { it.locale().toLanguageTag() to it.mainLayoutName() }

    @Test fun `languages and layouts stay`() {
        installOldVersion()
        start()
        assertEquals(BuildConfig.HELIBOARD_VERSION_CODE, prefs.getInt("version_code", 0))
        assertEquals(setOf("hi" to "hindi", "en-US" to "qwerty", "bn-IN" to "bengali_inscript", "de" to "qwerty"),
            enabled().map { it.first to (it.second ?: "qwerty") }.toSet())
        val selected = SubtypeSettings.getSelectedSubtype(prefs)
        assertEquals("hi", selected.locale().toLanguageTag())
        assertTrue(prefs.getBoolean(Settings.PREF_AUTO_CORRECTION, false))

        val all = prefs.all.toMap()
        assertFalse(all.keys.any { it.startsWith("oscar_old_") })
        start() // the next one
        val next = prefs.all.toMap()
        // HeliBoard finds out which emojis the phone has in background, sometimes after the first start
        assertEquals("", (all.keys + next.keys - "emoji_max_sdk").filter { all[it] != next[it] }.joinToString { "$it: ${all[it]} -> ${next[it]}" })
    }

    @Test fun `a layout made by the user stays`() {
        val name = "custom.hi.${encodeBase36("mine")}."
        val old = File(context.createDeviceProtectedStorageContext().filesDir, "layouts/$name")
        old.parentFile!!.mkdirs()
        old.writeText("a\nb\nc\n\nd\ne\nf")
        installOldVersion {
            putString("additional_subtypes", "hi:$name:")
            putString("enabled_subtypes", "hi:$name")
            putString("selected_subtype", "hi:$name")
        }
        start()
        assertEquals(listOf("hi" to name), enabled().distinct())
        assertEquals("a\nb\nc\n\nd\ne\nf", File(old.parentFile, "main/$name").readText())
    }

    @Test fun `swipe typing was on, and its library is gone`() {
        val library = File(context.filesDir, "libjni_latinimegoogle_arm64-v8a.so")
        library.writeText("x")
        installOldVersion()
        start()
        assertFalse(library.exists())
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        assertTrue(JniUtils.sHaveGestureLib) // our own swipe typing needs none
        assertTrue(Settings.getValues().mGestureInputEnabled)
        val view = latinIME.onCreateInputView()
        assertNotNull(view)
        assertNotNull(KeyboardSwitcher.getInstance().mainKeyboardView)
        assertEquals("hi", RichInputMethodManager.getInstance().currentSubtypeLocale.toLanguageTag())
    }

    @Test fun `new installs and later versions are left alone`() {
        prefs.edit { clear() }
        checkVersionUpgrade(context)
        assertEquals(BuildConfig.HELIBOARD_VERSION_CODE, prefs.getInt("version_code", 0))
        prefs.edit { putInt("version_code", 3801) }
        org.oscar.kb.latin.SettingsVersion.prepare(context)
        assertEquals(3801, prefs.getInt("version_code", 0))
    }

    @Test fun `Android finds the keyboard, spell checker and icon`() {
        assertEquals("com.oscar.aikeyboard", BuildConfig.APPLICATION_ID)
        val manager = context.packageManager
        fun services(action: String) = manager.queryIntentServices(Intent(action).setPackage("com.oscar.aikeyboard"), PackageManager.MATCH_ALL)
            .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name).flattenToShortString() }
        assertEquals(listOf("com.oscar.aikeyboard/org.oscar.kb.latin.LatinIME"), services("android.view.InputMethod"))
        assertEquals(listOf("com.oscar.aikeyboard/org.oscar.kb.latin.spellcheck.AndroidSpellCheckerService"),
            services("android.service.textservice.SpellCheckerService"))
        val icons = manager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("com.oscar.aikeyboard"), PackageManager.MATCH_ALL)
        assertEquals(listOf("org.oscar.kb.latin.setup.SetupActivity"), icons.map { it.activityInfo.name })
        assertEquals("Oscar AI Keyboard", context.applicationInfo.loadLabel(manager).toString())
    }

    @Test fun `the strip has Oscar's voice typing`() {
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        val view = latinIME.onCreateInputView()
        FrameLayout(context).addView(view)
        latinIME.updateSuggestionStripView(view)
        val strip = view.findViewById<VoiceStripView>(R.id.oscar_voice_strip)
        assertEquals(latinIME, strip.host)
        assertEquals(View.VISIBLE, strip.visibility)
    }
}
