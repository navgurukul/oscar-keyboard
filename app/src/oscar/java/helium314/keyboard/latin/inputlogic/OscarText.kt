// SPDX-License-Identifier: GPL-3.0-only
// Oscar's code. It is in this package only to see InputLogic's word composer.
package helium314.keyboard.latin.inputlogic

/**
 * The text before the cursor, at most [maxLength] characters and starting with a whole word, or null when there is
 * none or some text is selected.
 */
fun InputLogic.textToImprove(maxLength: Int): String? {
    if (mConnection.hasSelection()) return null
    val before = mConnection.getTextBeforeCursor(maxLength, 0)?.toString() ?: return null
    // a full-length text probably starts in the middle of a word
    val text = if (before.length < maxLength) before else before.dropWhile { !it.isWhitespace() }
    return text.ifBlank { null }
}

/**
 * Replaces text right before the cursor, if it is still there.
 *
 * @return false, without changing anything, when the user has typed, moved the cursor or left the field since.
 */
fun InputLogic.replaceTextBeforeCursor(original: String, replacement: String): Boolean {
    mConnection.beginBatchEdit()
    try {
        if (!mConnection.isConnected || mConnection.hasSelection() || mWordComposer.isCursorFrontOrMiddleOfComposingWord
                || original != mConnection.getTextBeforeCursor(original.length, 0)?.toString())
            return false
        finishInput()
        mConnection.deleteTextBeforeCursor(original.length)
        mConnection.commitText(replacement, 1)
        return true
    } finally {
        mConnection.endBatchEdit()
    }
}
