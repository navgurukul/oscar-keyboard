// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.swipe

import org.oscar.kb.swipe.zefir.GlideKeys
import java.text.Normalizer
import kotlin.math.max

/** One key with a letter: its centre in pixels, and the letters behind a long press. */
class LetterKey(val letter: Char, val x: Int, val y: Int, val more: List<Char> = emptyList())

/** Where the letters are on the keyboard that is shown, for both decoders. */
class SwipeKeys(keys: List<LetterKey>, private val keyWidth: Int, private val keyHeight: Int) {
    private val keys: Map<Char, LetterKey>
    val glideKeys: GlideKeys

    init {
        val shown = LinkedHashMap<Char, LetterKey>()
        for (key in keys) if (!isDot(key.letter)) shown.putIfAbsent(key.letter.lowercaseChar(), key)
        // with shift, an Indian keyboard has other letters on the same keys: words must not depend on that
        val own = LinkedHashMap<Char, LetterKey>()
        for ((letter, key) in shown) {
            val plain = withoutShift(letter)
            own.putIfAbsent(if (plain != null && plain !in shown) plain else letter, key)
        }
        this.keys = own
        glideKeys = GlideKeys(own.keys.toCharArray(), own.values.map { it.x }.toIntArray(), own.values.map { it.y }.toIntArray(),
            keyWidth, keyHeight, lettersOnSharedKeys(own))
    }

    val count get() = keys.size

    /** Words have to be prepared again when these change. */
    val letters = this.keys.keys.sorted().joinToString("")

    /** A swipe means other words when these change. */
    val places = this.keys.entries.joinToString(" ") { "${it.key}${it.value.x},${it.value.y}" } + " $keyWidth $keyHeight"

    /** Centres of the keys a to z as x, y, x, y… in a box around these keys, or null if one is missing. */
    fun latinCentres(): FloatArray? {
        val latin = ('a'..'z').map { keys[it] ?: return null }
        return FloatArray(2 * latin.size) {
            val key = latin[it / 2]
            if (it % 2 == 0) (key.x - left(latin)) / width(latin) else (key.y - top(latin)) / height(latin)
        }
    }

    /** The box used by [latinCentres]: left, top, width and height in pixels. */
    fun latinBox(): FloatArray {
        val latin = keys.filterKeys { it in 'a'..'z' }.values
        return floatArrayOf(left(latin), top(latin), width(latin), height(latin))
    }

    private fun left(keys: Collection<LetterKey>) = keys.minOf { it.x } - keyWidth / 2f
    private fun top(keys: Collection<LetterKey>) = keys.minOf { it.y } - keyHeight / 2f
    private fun width(keys: Collection<LetterKey>) = max(1f, keys.maxOf { it.x } + keyWidth / 2f - left(keys))
    private fun height(keys: Collection<LetterKey>) = max(1f, keys.maxOf { it.y } + keyHeight / 2f - top(keys))

    private fun lettersOnSharedKeys(own: Map<Char, LetterKey>): Map<Char, Char> {
        val shared = HashMap<Char, Char>()
        for ((letter, key) in own) {
            for (more in key.more) {
                val lower = more.lowercaseChar()
                // accents are handled by the decoder, which knows more of them than the long press shows
                if (lower !in own && isIndian(lower)) shared.putIfAbsent(lower, letter)
            }
        }
        val blocks = own.keys.filter(::isIndian).map { it.code and 0x7f.inv() }.toSet()
        for (block in blocks) {
            for (offset in 0..0x7f) {
                val letter = (block + offset).toChar()
                val plain = withoutShift(letter) ?: continue
                if (letter !in own && plain in own) shared.putIfAbsent(letter, plain)
                // a keyboard with only the vowel letters has their signs on the same keys
                if (plain !in own && letter in own) shared.putIfAbsent(plain, letter)
            }
        }
        // letters with a dot in one piece: क़ is on the key of क
        for (letter in '\u0958'..'\u095f') {
            val base = Normalizer.normalize(letter.toString(), Normalizer.Form.NFD)[0]
            if (letter in own) continue
            if (base in own) shared[letter] = base else shared[base]?.let { shared[letter] = it }
        }
        return shared
    }

    companion object {
        private fun isIndian(letter: Char) = letter in '\u0900'..'\u0d7f'

        /** Letters that Indian keyboards type with shift, and the letter of the same key without it. */
        private const val WITH_SHIFT = "आाइिईीउुऊूऋृऍॅऎॆएेऐैऑॉऒॊओोऔौअ्खकघगछचझजठटढडथतधदफपभबणमऩनऱरळवशलषसँंःहृयञन"

        /** The dot under a letter, as in ड़. It has the key of ञ on the Hindi keyboard, but nobody swipes to it. */
        private fun isDot(letter: Char) = isIndian(letter) && letter.code and 0x7f == 0x3c

        /** The scripts of India have the same letters at the same places of their Unicode blocks. */
        internal fun withoutShift(letter: Char): Char? {
            if (!isIndian(letter)) return null
            val block = letter.code and 0x7f.inv()
            val devanagari = (0x0900 + letter.code - block).toChar()
            for (i in WITH_SHIFT.indices step 2)
                if (WITH_SHIFT[i] == devanagari) return (block + WITH_SHIFT[i + 1].code - 0x0900).toChar()
            return null
        }
    }
}
