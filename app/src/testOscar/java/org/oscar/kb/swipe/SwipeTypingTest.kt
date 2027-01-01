// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.swipe

import android.app.Application
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.ShadowProximityInfo
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardElement
import helium314.keyboard.keyboard.KeyboardId
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.internal.KeyboardBuilder
import helium314.keyboard.keyboard.internal.KeyboardParams
import helium314.keyboard.keyboard.internal.UniqueKeysCache
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputMethodSubtype
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

/** Swipes over the real keyboards, from the middle of one key to the next. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowLocaleManagerCompat::class, ShadowInputMethodManager2::class, ShadowProximityInfo::class])
class SwipeTypingTest {
    private val latinIME = Robolectric.setupService(LatinIME::class.java)

    init {
        SwipeTyping.context = ApplicationProvider.getApplicationContext<Application>()
    }

    private fun language(tag: String) = SwipeLanguage(Locale.forLanguageTag(tag), 1f) { null }

    private fun subtype(tag: String, layout: String? = null): InputMethodSubtype =
        SubtypeSettings.getResourceSubtypesForLocale(Locale.forLanguageTag(tag))
            .first { layout == null || layout in it.extraValue }

    private fun keyboard(tag: String, layout: String? = null, element: KeyboardElement = KeyboardElement.ALPHABET): Keyboard {
        val params = KeyboardLayoutSet.Params()
        fun set(name: String, value: Any) =
            KeyboardLayoutSet.Params::class.java.getDeclaredField(name).apply { isAccessible = true }.set(params, value)
        set("editorInfo", EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT })
        set("subtype", RichInputMethodSubtype.get(subtype(tag, layout)))
        set("keyboardWidth", 1080)
        set("keyboardHeight", 700)
        return KeyboardBuilder(latinIME, KeyboardParams(UniqueKeysCache.NO_CACHE)).load(KeyboardId(element, params)).build()
    }

    /** Slides through the [keys], slower near each of them like a finger. */
    private fun swipe(keyboard: Keyboard, keys: String): InputPointers {
        val points = keys.map { letter ->
            val key = keyboard.sortedKeys.first { it.code == letter.code }
            key.x + key.width / 2f to key.y + key.height / 2f
        }
        val pointers = InputPointers(64)
        var time = 0
        for ((from, to) in points.zipWithNext()) {
            val steps = (hypot(to.first - from.first, to.second - from.second) / keyboard.mMostCommonKeyWidth * 5).toInt() + 3
            for (step in 0 until steps) {
                val part = (1 - cos(PI * step / steps)).toFloat() / 2
                pointers.addPointer((from.first + (to.first - from.first) * part).toInt(),
                    (from.second + (to.second - from.second) * part).toInt(), 0, time)
                time += 16
            }
        }
        pointers.addPointer(points.last().first.toInt(), points.last().second.toInt(), 0, time)
        return pointers
    }

    private fun words(tag: String, keyboard: Keyboard, keys: String, blockOffensive: Boolean = false, isBlocked: (String) -> Boolean = { false }) =
        SwipeTyping.suggest(listOf(language(tag)), swipe(keyboard, keys), keyboard, true, false, blockOffensive, isBlocked).map { it.mWord }

    private fun assertSwipes(tag: String, keyboard: Keyboard, vararg swipes: Pair<String, String>) {
        val wrong = swipes.mapNotNull { (keys, word) -> words(tag, keyboard, keys).take(3).let { if (word in it) null else "$word: $it" } }
        assertTrue(wrong.toString(), wrong.isEmpty())
    }

    @Test fun english() = assertSwipes("en-US", keyboard("en-US"),
        "helo" to "hello", "keyboard" to "keyboard", "thanks" to "thanks", "tomorow" to "tomorrow", "im" to "I'm", "india" to "India")

    @Test fun `Hindi in Latin letters`() = assertSwipes("hi-Latn", keyboard("en-US"),
        "namaste" to "namaste", "kaise" to "kaise", "nahi" to "nahi", "acha" to "acha", "tomorow" to "tomorrow")

    @Test fun `Hindi, with vowel signs, and letters that need shift or a long press`() = assertSwipes("hi", keyboard("hi", "hindi,"),
        "नमस्ते" to "नमस्ते", "पानी" to "पानी", "कितना" to "कितना", "बारत" to "भारत", "गर" to "घर", "परिवार" to "परिवार")

    @Test fun `Marathi, whose keyboard has no shift key`() = assertSwipes("mr-IN", keyboard("mr-IN"),
        "ाहे" to "आहे", "नाही" to "नाही", "पानी" to "पाणी", "करतो" to "करतो")

    @Test fun `every Hindi and Marathi layout can type the common words`() {
        for ((tag, layout) in listOf("hi" to "hindi,", "hi" to "hindi_compact", "mr-IN" to null)) {
            val keyboard = keyboard(tag, layout)
            val words = WordList.read(SwipeTyping.context.assets.open("swipe/${SwipeTyping.ownWords(Locale.forLanguageTag(tag))}.txt"))
            val keys = SwipeTyping.keysOf(keyboard).glideKeys
            val builder = org.oscar.kb.swipe.zefir.GlideLexicon.Builder(keys, Locale.forLanguageTag(tag))
            val common = (0 until words.size).filter { words.length(it) > 1 }.take(3000)
            common.forEach { builder.add(words.word(it), words.score(it)) }
            val share = builder.build().size() * 100 / common.size
            println("$tag $layout: $share% of the common words, letters ${SwipeTyping.keysOf(keyboard).letters}")
            assertTrue("$tag $layout: $share%", share >= 93)
        }
    }

    @Test fun `shift does not change the words`() {
        for (tag in listOf("hi", "mr-IN", "en-US")) {
            val plain = SwipeTyping.keysOf(keyboard(tag)).letters
            assertEquals(plain, SwipeTyping.keysOf(keyboard(tag, element = KeyboardElement.ALPHABET_MANUAL_SHIFTED)).letters)
        }
    }

    @Test fun `removed and offensive words are not shown`() {
        val keyboard = keyboard("en-US")
        assertFalse("hello" in words("en-US", keyboard, "helo") { it == "hello" })
        assertTrue("shit" in words("en-US", keyboard, "shit"))
        assertFalse("shit" in words("en-US", keyboard, "shit", blockOffensive = true))
    }

    @Test fun `a swipe that was read before gives the same words, on the same keyboard`() {
        val keyboard = keyboard("en-US")
        val first = words("en-US", keyboard, "helo")
        assertEquals(first, words("en-US", keyboard, "helo"))
        assertEquals("thanks", words("en-US", keyboard, "thanks").first())
        val pointers = swipe(keyboard, "helo")
        fun read(on: Keyboard) = SwipeTyping.suggest(listOf(language("en-US")), pointers, on, true, false, false) { false }.map { it.mWord }
        assertEquals(first, read(keyboard))
        assertFalse(first == read(keyboard("fr", "azerty")))
    }

    @Test fun `languages without own words need a dictionary`() {
        assertEquals("en", SwipeTyping.ownWords(Locale.forLanguageTag("en-IN")))
        assertEquals("hi", SwipeTyping.ownWords(Locale.forLanguageTag("hi-IN")))
        assertEquals("hi-Latn", SwipeTyping.ownWords(subtype("hi-Latn").locale()))
        assertNull(SwipeTyping.ownWords(Locale.forLanguageTag("ta")))
        assertEquals(emptyList<String>(), words("de", keyboard("en-US"), "helo"))
    }

    @Test fun `word lists are complete`() {
        for (name in listOf("en", "hi-Latn", "hi", "mr")) {
            val lines = SwipeTyping.context.assets.open("swipe/$name.txt").bufferedReader().readLines()
            val words = WordList.read(SwipeTyping.context.assets.open("swipe/$name.txt"))
            assertEquals(lines.size, words.size)
            assertEquals(lines.last(), "${words.word(words.size - 1)}\t${words.score(words.size - 1)}")
        }
    }
}
