// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import android.os.Looper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.event.Event
import helium314.keyboard.latin.inputlogic.replaceTextBeforeCursor
import helium314.keyboard.latin.inputlogic.textToImprove
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Replacing dictated or typed text with its improved version. Uses the text field of HeliBoard's InputLogicTest. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
    ShadowKeyboardSwitcher::class,
    ShadowFacilitator2::class,
])
class OscarTextTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)
    private val inputLogic = latinIME.oscarInputLogic
    private val text get() = ShadowInputMethodService.text

    @BeforeTest fun reset() {
        ShadowInputMethodService.reset()
        setText("")
    }

    @Test fun `improved text replaces the dictated text`() {
        setText("Before. ")
        latinIME.onTextInput("hello world ")
        assertTrue(inputLogic.replaceTextBeforeCursor("hello world ", "Hello, world! "))
        assertEquals("Before. Hello, world! ", text)
        checkCursor()
        type("ok")
        assertEquals("Before. Hello, world! ok", text)
    }

    @Test fun `improved text replaces a word being typed`() {
        type("helo")
        assertEquals("helo", inputLogic.textToImprove(4000))
        assertTrue(inputLogic.replaceTextBeforeCursor("helo", "Hello"))
        assertEquals("Hello", text)
        checkCursor()
    }

    @Test fun `improved text is dropped when the user went on`() {
        latinIME.onTextInput("hello world ")
        type("and")
        assertFalse(inputLogic.replaceTextBeforeCursor("hello world ", "Hello, world! "))
        assertEquals("hello world and", text)
        setText("another field")
        assertFalse(inputLogic.replaceTextBeforeCursor("hello world ", "Hello, world! "))
        assertEquals("another field", text)
    }

    @Test fun `text to improve starts with a whole word`() {
        assertNull(inputLogic.textToImprove(4000))
        setText("one two three")
        assertEquals("one two three", inputLogic.textToImprove(4000))
        assertEquals(" three", inputLogic.textToImprove(7))
        select(0, 3)
        assertNull(inputLogic.textToImprove(4000))
    }

    private fun type(word: String) = word.forEach {
        latinIME.onEvent(Event.createEventForCodePointFromUnknownSource(it.code))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun setText(newText: String) {
        ShadowInputMethodService.text = newText
        ShadowInputMethodService.composingStart = -1
        ShadowInputMethodService.composingEnd = -1
        select(newText.length, newText.length)
    }

    /** As if the user had just tapped into the field. */
    private fun select(start: Int, end: Int) {
        ShadowInputMethodService.selectionStart = start
        ShadowInputMethodService.selectionEnd = end
        val field = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            initialSelStart = start
            initialSelEnd = end
        }
        latinIME.mHandler.onStartInput(field, false)
        latinIME.mHandler.onStartInputView(field, false)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun checkCursor() {
        assertEquals(ShadowInputMethodService.selectionStart, inputLogic.mConnection.expectedSelectionStart)
        assertEquals(ShadowInputMethodService.selectionEnd, inputLogic.mConnection.expectedSelectionEnd)
        assertEquals(text, inputLogic.mConnection.getTextBeforeCursor(text.length, 0).toString())
    }
}
