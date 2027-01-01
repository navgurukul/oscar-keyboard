// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.speechRecognition

import android.content.Context
import android.provider.UserDictionary.Words
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.preferences.Preference
import java.util.Locale

/** The names and words people saved in the phone's personal dictionary, which voice typing should expect. */
object SavedWords {
    private const val TAG = "SavedWords"
    /** tinyasr reads no more than this. */
    const val MAX = 64
    private const val MAX_LENGTH = 48

    /** The newest [MAX] words saved for [language], in any country, or for all languages. They stay on the phone. */
    fun forLanguage(context: Context, language: String): List<String> {
        val wanted = Locale(language).language
        val words = LinkedHashSet<String>()
        try {
            context.contentResolver.query(Words.CONTENT_URI, arrayOf(Words.WORD, Words.LOCALE), null, null, "${Words._ID} DESC")?.use {
                while (words.size < MAX && it.moveToNext()) {
                    val word = it.getString(0)?.trim()?.replace(SPACES, " ") ?: continue
                    val locale = it.getString(1)
                    if (word.isEmpty() || word.length > MAX_LENGTH) continue
                    if (locale.isNullOrEmpty() || locale.constructLocale().language == wanted) words.add(word)
                }
            }
        } catch (e: Exception) { // some phones have no such dictionary or don't let us read it: voice typing works without
            Log.w(TAG, "cannot read the personal dictionary", e)
        }
        return words.toList()
    }

    private val SPACES = Regex("[\\p{Z}\\p{Cc}]+")
}

/** A line in HeliBoard's main settings screen. It opens the personal dictionary, which is hard to find otherwise. */
@Composable
fun SavedWordsPreference() {
    Preference(
        name = stringResource(R.string.oscar_saved_words),
        description = stringResource(R.string.oscar_saved_words_summary),
        onClick = { SettingsDestination.navigateTo(SettingsDestination.PersonalDictionaries) },
        icon = R.drawable.ic_dictionary
    ) { NextScreenIcon() }
}
