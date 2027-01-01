// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.swipe

import java.io.InputStream

/**
 * Words with a score of 1 to 255 for how common they are, on a logarithmic scale. They are in flat arrays, because a
 * hundred thousand strings take several times as much memory.
 */
class WordList(expectedWords: Int = 1 shl 10) {
    private var text = CharArray(expectedWords * 8)
    private var start = IntArray(expectedWords + 1)
    private var scores = ByteArray(expectedWords)

    var size = 0
        private set

    fun add(word: CharSequence, score: Int) = add(word, 0, word.length, score)

    private fun add(source: CharSequence, from: Int, to: Int, score: Int) {
        val begin = start[size]
        val end = begin + to - from
        if (end > text.size) text = text.copyOf(maxOf(end, text.size * 2))
        if (size == scores.size) {
            scores = scores.copyOf(size * 2)
            start = start.copyOf(size * 2 + 1)
        }
        for (i in from until to) text[begin + i - from] = source[i]
        scores[size] = score.coerceIn(1, 255).toByte()
        start[++size] = end
    }

    fun length(index: Int) = start[index + 1] - start[index]

    fun char(index: Int, position: Int) = text[start[index] + position]

    fun score(index: Int) = scores[index].toInt() and 0xff

    fun word(index: Int) = String(text, start[index], length(index))

    companion object {
        /** Reads lines of a word, a tab and its score. */
        fun read(stream: InputStream): WordList {
            val content = stream.use { it.readBytes() }.toString(Charsets.UTF_8)
            val words = WordList(content.length / 11 + 1)
            var line = 0
            while (line < content.length) {
                val tab = content.indexOf('\t', line)
                if (tab < 0) break
                var score = 0
                var end = tab + 1
                while (end < content.length && content[end] in '0'..'9') score = score * 10 + (content[end++] - '0')
                if (tab > line) words.add(content, line, tab, score)
                line = content.indexOf('\n', end) + 1
                if (line == 0) break
            }
            return words
        }
    }
}
