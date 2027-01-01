// SPDX-License-Identifier: GPL-3.0-only
package com.android.inputmethod.latin

import helium314.keyboard.latin.common.StringUtils

/**
 * For Oscar's swipe typing: goes through up to [count] words with their frequencies. [BinaryDictionary.getNextWordProperty]
 * also reads everything else about a word, which takes much longer.
 * @param token 0 to start, then the previous result
 * @return where to continue, or 0 after the last word
 */
fun BinaryDictionary.visitWords(token: Int, count: Int, visit: (String, Int) -> Unit): Int {
    val codePoints = IntArray(48) // the longest word of the native code
    val isBeginningOfSentence = BooleanArray(1)
    var next = token
    repeat(count) {
        next = BinaryDictionary.getNextWordNative(mNativeDict, next, codePoints, isBeginningOfSentence)
        val word = StringUtils.getStringFromNullTerminatedCodePointArray(codePoints)
        if (!isBeginningOfSentence[0] && word.isNotEmpty()) visit(word, getFrequency(word))
        if (next == 0) return 0
    }
    return next
}
