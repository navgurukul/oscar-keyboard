// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.Chronometer
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import org.oscar.kb.account.OscarAccount
import org.oscar.kb.account.OscarAccount.Improved
import org.oscar.kb.latin.setup.PromptHistory
import org.oscar.kb.reportError
import org.oscar.kb.service.SpeechRecognitionService
import org.oscar.kb.speechRecognition.VoicePack

/** Oscar's part of the suggestion strip: voice typing, copy, undo, and the button of the optional online extra. */
class VoiceStripView(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    /** The keyboard. */
    interface Host {
        fun onTextInput(rawText: String?)
        fun onCodeInput(codePoint: Int, x: Int, y: Int, isKeyRepeat: Boolean)

        /** The text before the cursor; null when there is none or some text is selected. */
        fun getTextToImprove(maxLength: Int): String?

        /** Returns false, without changing anything, when the original is no longer right before the cursor. */
        fun replaceTextBeforeCursor(original: String, replacement: String): Boolean
    }

    private enum class State {
        IDLE, RECORDING,
        /** The first use of a language: its voice pack is being downloaded, the microphone is off. */
        DOWNLOADING,
        /** The microphone is off, the last words are being recognised. */
        FINISHING
    }

    var host: Host? = null
    private var state = State.IDLE
    private var dictated: String? = null

    init {
        LayoutInflater.from(context).inflate(R.layout.oscar_voice_strip, this)
    }

    private val improveButton = findViewById<ImageView>(R.id.oscar_improve)
    private val icons = findViewById<View>(R.id.oscar_voice_icons)
    private val recordingRow = findViewById<View>(R.id.oscar_recording)
    private val time = findViewById<Chronometer>(R.id.oscar_time)
    private val message = findViewById<TextView>(R.id.oscar_message)

    init {
        val colors = Settings.getValues().mColors
        time.setTextColor(colors.get(ColorType.KEY_TEXT))
        fun icon(id: Int, action: () -> Unit) {
            val view = findViewById<ImageView>(id)
            colors.setColor(view, ColorType.TOOL_BAR_KEY)
            onClick(view, action)
        }
        icon(R.id.oscar_mic, ::startRecording)
        icon(R.id.oscar_copy, ::copy)
        icon(R.id.oscar_delete) { press(KeyCode.DELETE) }
        onClick(improveButton, ::improveTypedText)
        onClick(findViewById(R.id.oscar_done), ::finishRecording)
        onClick(findViewById(R.id.oscar_cancel), ::cancelRecording)
    }

    private fun onClick(view: View, action: () -> Unit) = view.setOnClickListener {
        AudioAndHapticFeedbackManager.getInstance()
            .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
        action()
    }

    private val results = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (state == State.IDLE) return // cancelled
            val note = intent.getStringExtra(SpeechRecognitionService.EXTRA_MESSAGE)
            val text = intent.getStringExtra(SpeechRecognitionService.EXTRA_TEXT)
            if (intent.getBooleanExtra(SpeechRecognitionService.EXTRA_DOWNLOADING, false)) {
                show(State.DOWNLOADING)
                time.text = note
                return
            }
            if (intent.getBooleanExtra(SpeechRecognitionService.EXTRA_ENDED, false)) show(State.IDLE, text ?: note)
            else if (state == State.FINISHING && !note.isNullOrEmpty()) show(state, note)
            if (text != null) type(text)
        }
    }

    private fun type(text: String) {
        dictated = text
        PromptHistory.add(context, text)
        val typed = "$text "
        host?.onTextInput(typed)
        // The words are there at once; the online extra may improve them a moment later.
        if (canImprove()) improve(typed, VoicePack.forLocale(currentLocale()).second, false)
    }

    private fun show(newState: State, note: String? = null) {
        state = newState
        icons.isVisible = state == State.IDLE
        recordingRow.isVisible = state == State.RECORDING || state == State.DOWNLOADING
        message.isVisible = !recordingRow.isVisible && !note.isNullOrEmpty()
        message.text = note
        if (state == State.RECORDING) {
            time.base = SystemClock.elapsedRealtime()
            time.start()
        } else {
            time.stop()
        }
        updateImproveButton()
        // recording and messages take the place of the suggestions
        val width = if (recordingRow.isVisible || message.isVisible) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT
        if (layoutParams != null && layoutParams.width != width)
            layoutParams = layoutParams.also { it.width = width }
    }

    private fun startRecording() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, R.string.oscar_voice_permission, Toast.LENGTH_LONG).show()
            return
        }
        dictated = null
        try {
            ContextCompat.startForegroundService(context, Intent(context, SpeechRecognitionService::class.java))
        } catch (e: RuntimeException) {
            reportError(e)
            show(State.IDLE, context.getString(R.string.oscar_voice_failed))
            return
        }
        show(State.RECORDING)
        if (canImprove()) OscarAccount.get(context)?.let { OscarAccount.prepareInBackground(it) }
    }

    /** Stops listening; the text arrives in [results] once the last words are recognised. */
    private fun finishRecording() {
        show(State.FINISHING, context.getString(R.string.oscar_voice_processing))
        context.startService(Intent(context, SpeechRecognitionService::class.java)
            .setAction(SpeechRecognitionService.ACTION_FINISH))
    }

    private fun cancelRecording() {
        context.stopService(Intent(context, SpeechRecognitionService::class.java))
        show(State.IDLE)
    }

    private fun copy() {
        val text = dictated
        if (text == null) {
            Toast.makeText(context, R.string.oscar_nothing_to_copy, Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Oscar", text))
        Toast.makeText(context, R.string.toast_msg_clipboard_copy, Toast.LENGTH_SHORT).show()
    }

    private fun press(code: Int) =
        host?.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)

    /** Makes room for suggestions again. */
    fun onUserTyped() {
        if (state != State.IDLE) return
        dictated = null
        showMessage(null)
    }

    private fun currentLocale() = RichInputMethodManager.getInstance().currentSubtypeLocale

    /** Whether the user turned the online extra on, and is not in a password field or incognito mode. */
    private fun canImprove() = OscarAccount.get(context)?.isEnabled == true && !Settings.getValues().mIncognitoModeEnabled

    private fun updateImproveButton() {
        improveButton.isVisible = state == State.IDLE && OscarAccount.get(context)?.isEnabled == true
    }

    /** The Oscar button. */
    private fun improveTypedText() {
        if (!canImprove()) {
            showMessage(R.string.oscar_online_private)
            return
        }
        val text = host?.getTextToImprove(MAX_IMPROVED_LENGTH)
        if (text == null) {
            showMessage(R.string.oscar_online_no_text)
            return
        }
        showMessage(R.string.oscar_online_improving)
        improve(text, currentLocale().language, true)
    }

    /** Replaces the text before the cursor when the server has improved it. [asked]: with the Oscar button, not by speaking. */
    private fun improve(text: String, language: String, asked: Boolean) {
        val account = OscarAccount.get(context) ?: return
        // Hindi typed or spoken on a Hinglish keyboard belongs in Latin letters
        val keyboardLanguage = OscarAccount.languageOf(currentLocale())
        OscarAccount.improveInBackground(account, text, if (keyboardLanguage == "hi-en") keyboardLanguage else language) { result ->
            when (result) {
                is Improved.Text ->
                    if (host?.replaceTextBeforeCursor(text, result.text) == true) {
                        if (asked) PromptHistory.add(context, text.trim()) // the original stays in the history
                        dictated = result.text.trim()
                        if (state == State.IDLE && message.isVisible) message.text = dictated
                    } else if (asked) showMessage(null) // the user went on typing
                Improved.NoCredits -> showMessage(R.string.oscar_online_no_credits)
                Improved.SignedOut -> showMessage(R.string.oscar_online_signed_out)
                Improved.Unchanged -> if (asked) showMessage(R.string.oscar_online_unchanged)
                Improved.Failed -> if (asked) showMessage(R.string.oscar_online_failed)
            }
        }
    }

    private fun showMessage(text: Int) = showMessage(context.getString(text))

    private fun showMessage(text: String?) {
        if (state == State.IDLE) show(state, text)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) updateImproveButton() // it may have been turned on or off in the settings
        // never keep listening, or type into another field, after the keyboard was closed
        // (a voice pack download may go on: it does not use the microphone)
        else if (state == State.RECORDING || state == State.FINISHING) cancelRecording()
        else onUserTyped()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        LocalBroadcastManager.getInstance(context).registerReceiver(results, IntentFilter(SpeechRecognitionService.ACTION_UPDATE))
    }

    override fun onDetachedFromWindow() {
        LocalBroadcastManager.getInstance(context).unregisterReceiver(results)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val MAX_IMPROVED_LENGTH = 4000
    }
}
