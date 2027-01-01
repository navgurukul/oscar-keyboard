// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.dictionary

import com.android.inputmethod.latin.visitWords

private const val WORDS_AT_ONCE = 1000

/**
 * For Oscar's swipe typing: goes through all words with their frequencies. Takes seconds for a large dictionary.
 * @return false if words are missing, because the dictionary is closed or not loaded
 */
fun Dictionary.visitWords(visit: (String, Int) -> Unit): Boolean = when (this) {
    is DictionaryCollection -> mDictionaries.all { it.mDictType != Dictionary.TYPE_MAIN || it.visitWords(visit) }
    is ReadOnlyBinaryDictionary -> visitAll(visit)
    is ExpandableBinaryDictionary -> visitAll(visit)
    else -> true
}

private fun ReadOnlyBinaryDictionary.visitAll(visit: (String, Int) -> Unit): Boolean {
    var token = 0
    do {
        // closing must not wait for all words. They never change, so it's safe to continue later.
        mLock.readLock().lock()
        try {
            if (!isValidDictionary) return false
            token = mBinaryDictionary.visitWords(token, WORDS_AT_ONCE, visit)
        } finally {
            mLock.readLock().unlock()
        }
    } while (token != 0)
    return true
}

private fun ExpandableBinaryDictionary.visitAll(visit: (String, Int) -> Unit): Boolean {
    reloadDictionaryIfRequired()
    readLock().lock()
    try {
        // everything at once, because words may be added when the lock is released
        val dictionary = mBinaryDictionary?.takeIf { it.isValidDictionary } ?: return false
        dictionary.visitWords(0, 100_000, visit)
        return true
    } finally {
        readLock().unlock()
    }
}

/** The same for dictionaries with the same words, also after a dictionary was closed and opened again. */
val Dictionary.contentId: String get() = when (this) {
    is DictionaryCollection -> mDictionaries.filter { it.mDictType == Dictionary.TYPE_MAIN }.joinToString { it.contentId }
    is ReadOnlyBinaryDictionary -> hash
    else -> ""
}.ifEmpty { System.identityHashCode(this).toString() }
