// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin

import android.view.View
import android.view.inputmethod.EditorInfo
import helium314.keyboard.event.Event
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.DictionaryFacilitatorImpl
import helium314.keyboard.latin.R
import helium314.keyboard.latin.inputlogic.replaceTextBeforeCursor
import helium314.keyboard.latin.inputlogic.textToImprove
import helium314.keyboard.latin.oscarInputLogic
import helium314.keyboard.latin.settings.Settings
import org.oscar.kb.swipe.SwipeTyping

/**
 * HeliBoard's keyboard with Oscar's voice strip. Android remembers a keyboard by the name of this class: renaming or
 * moving it switches Oscar off on every phone that has it.
 */
class LatinIME : helium314.keyboard.latin.LatinIME(), VoiceStripView.Host {
    private var voiceStrip: VoiceStripView? = null

    override fun onCreate() {
        SwipeTyping.context = applicationContext
        super.onCreate()
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        prepareSwipeTyping()
    }

    override fun onUpdateMainDictionaryAvailability(isMainDictionaryAvailable: Boolean) {
        super.onUpdateMainDictionaryAvailability(isMainDictionaryAvailable)
        prepareSwipeTyping() // the language has changed
    }

    private fun prepareSwipeTyping() {
        val languages = (oscarInputLogic.mDictionaryFacilitator as? DictionaryFacilitatorImpl)?.swipeLanguages() ?: return
        val keyboard = KeyboardSwitcher.getInstance().keyboard ?: return
        if (Settings.getValues()?.mGestureInputEnabled == true) SwipeTyping.prepare(languages, keyboard)
    }

    override fun updateSuggestionStripView(view: View) {
        super.updateSuggestionStripView(view)
        voiceStrip = view.findViewById<VoiceStripView>(R.id.oscar_voice_strip)?.also { it.host = this }
    }

    override fun onEvent(event: Event) {
        super.onEvent(event)
        if (event.codePoint > 0 || event.keyCode == KeyCode.DELETE) voiceStrip?.onUserTyped()
    }

    override fun getTextToImprove(maxLength: Int) = oscarInputLogic.textToImprove(maxLength)

    override fun replaceTextBeforeCursor(original: String, replacement: String) =
        oscarInputLogic.replaceTextBeforeCursor(original, replacement)
}
