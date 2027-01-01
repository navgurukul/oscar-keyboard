// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import android.Manifest
import android.app.Application
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.oscar.kb.latin.LatinIME
import org.oscar.kb.latin.VoiceStripView
import org.oscar.kb.service.SpeechRecognitionService
import org.oscar.kb.speechRecognition.SpeechRecognition.Update
import org.oscar.kb.speechRecognition.TidySetting
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the voice service reports has to reach the text field through the strip. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class])
class VoiceTypingTest {
    private val typed = mutableListOf<String>()
    private val keys = mutableListOf<Int>()
    private lateinit var strip: VoiceStripView
    private lateinit var service: SpeechRecognitionService

    @Before fun setUp() {
        val latinIME = Robolectric.setupService(LatinIME::class.java) // loads the settings the strip needs
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        strip = VoiceStripView(ContextThemeWrapper(latinIME, R.style.KeyboardTheme_LXX_Base), null)
        strip.host = object : VoiceStripView.Host {
            override fun onTextInput(rawText: String?) { typed.add(rawText!!) }
            override fun onCodeInput(codePoint: Int, x: Int, y: Int, isKeyRepeat: Boolean) { keys.add(codePoint) }
            override fun getTextToImprove(maxLength: Int) = null
            override fun replaceTextBeforeCursor(original: String, replacement: String) = false
        }
        VoiceStripView::class.java.getDeclaredMethod("onAttachedToWindow").apply { isAccessible = true }.invoke(strip)
        service = Robolectric.setupService(SpeechRecognitionService::class.java)
    }

    @Test fun `dictated words are typed once, at the end`() {
        tap(R.id.oscar_mic)
        assertTrue(isShown(R.id.oscar_recording))
        publish(Update.Partial("hello"))
        assertEquals(emptyList<String>(), typed)
        tap(R.id.oscar_done)
        assertEquals("Writing what you said…", message())
        publish(Update.Done("hello world", "en"))
        assertEquals(listOf("hello world "), typed)
        assertEquals("hello world", message())
        publish(Update.Done("late", "en")) // the session is over
        assertEquals(listOf("hello world "), typed)
        strip.onUserTyped()
        assertFalse(isShown(R.id.oscar_message))
        assertTrue(isShown(R.id.oscar_mic))
    }

    @Test fun `what was said is tidied, unless that is turned off`() {
        fun say(text: String, language: String): String? {
            typed.clear()
            tap(R.id.oscar_mic)
            publish(Update.Done(text, language))
            return typed.singleOrNull()
        }
        assertEquals("I think we should go. ", say("Um, I think we, we should go.", "en"))
        assertEquals("um carro ", say("um carro", "pt"))
        assertEquals(null, say("Um.", "en"))
        assertEquals("Didn't hear anything. Tap the mic and try again.", message())
        TidySetting.set(service, false)
        assertEquals("Um, I think we, we should go. ", say("Um, I think we, we should go.", "en"))
    }

    @Test fun `nothing is typed after cancelling`() {
        tap(R.id.oscar_mic)
        tap(R.id.oscar_cancel)
        publish(Update.Done("hello", "en"))
        assertEquals(emptyList<String>(), typed)
        assertFalse(isShown(R.id.oscar_message))
        assertFalse(isShown(R.id.oscar_recording))
    }

    @Test fun `closing the keyboard stops listening`() {
        tap(R.id.oscar_mic)
        VoiceStripView::class.java.getDeclaredMethod("onWindowVisibilityChanged", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(strip, View.GONE)
        publish(Update.Done("hello", "en"))
        assertEquals(emptyList<String>(), typed)
        assertFalse(isShown(R.id.oscar_recording))
    }

    @Test fun `without permission nothing starts`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(Manifest.permission.RECORD_AUDIO)
        tap(R.id.oscar_mic)
        assertFalse(isShown(R.id.oscar_recording))
    }

    @Test fun `delete button deletes, and the Oscar button is off at first`() {
        tap(R.id.oscar_delete)
        assertEquals(listOf(KeyCode.DELETE), keys)
        assertFalse(isShown(R.id.oscar_improve))
    }

    private fun tap(id: Int) = assertTrue(strip.findViewById<View>(id).performClick())
    private fun isShown(id: Int) = strip.findViewById<View>(id).isVisible
    private fun message() = strip.findViewById<TextView>(R.id.oscar_message).text.toString()

    private fun publish(update: Update) {
        SpeechRecognitionService::class.java.getDeclaredMethod("publish", Update::class.java)
            .apply { isAccessible = true }.invoke(service, update)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
