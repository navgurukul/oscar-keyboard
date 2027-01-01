// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.speechRecognition

import java.util.Locale

/**
 * Leaves out what people say but would not write: "um", words said twice by mistake, and "you know" or "I mean"
 * between commas. Works on the phone, without a model. It only takes words out; it never adds or changes one,
 * except for the capital and the full stop of a sentence that lost its first or last word.
 *
 * Only for English and Hindi: "um" and "er" are real words in other languages.
 *
 * The same rules as `rules()` in the script that the speech models are measured with. `tidy_speech.tsv` of the tests
 * has what the script answers, so change both or neither.
 */
object TidySpeech {
    private enum class Tag { KEEP, DELETE, DROP_COMMA }

    /** [language]: of the speech, as in [VoicePack.forLocale]. */
    fun tidy(text: String, language: String): String =
        if (language == "en" || language == "hi") withoutPhrases(withoutSlips(text)) else text

    // No \w, \b, \d or \s here: Android and the Java of the tests disagree about them outside English.
    private const val LETTER = "\\p{L}\\p{N}_"
    private const val WORD = "$LETTER\\u0900-\\u0963\\u0970-\\u097f"
    private val spaces = Regex("[\\p{Z}\\p{Cc}]+")
    private val edges = Regex("^[^$WORD]+|[^$WORD]+$")
    private val filler = Regex("u+m+|u+h+m*|e+r+m*|h+m+|m{2,}|a+h+|(?:उ|अ|ह|ऊ)(?:म्?)*म्म?|उ(?:म्?)+|अ(?:म्?)+|उ{2,}|अ{2,}|आ{2,}|उह+|अह+|अं+ह?|आह|एर|ह्म्म")
    private val opening = Regex("^[\"“«(\\[]")
    private val capitals = Regex("[A-Z]+")
    private val sentenceEnd = Regex("[.?!।]$")
    private val sentenceEndQuoted = Regex("[.?!।]+[\"”]?$")
    private val pause = Regex("[.,?!…।:;]$")
    private val digit = Regex("\\p{Nd}")

    /** Also units and a verb: fillers only at the start or after a pause. */
    private val maybeFillers = setOf("mm", "ah", "err")

    /** Words that nobody doubles on purpose. */
    private val stutters = ("i we you he she it they the a an to in on of and but if for is my your this with at so or are was will can " +
        "मैं हम तुम आप मुझे हमें यह ये है को का की के से में और अगर कि पर उसको उनको मेरा मेरे").split(' ').toSet()

    /** May end one part of a sentence and start the next: "I like it, it is good", "अच्छा है, है ना". */
    private val endings = "it you this in on is was are will can so है".split(' ').toSet()

    /** "over and over and over", "day after day after day" */
    private val links = "and after by upon to और पर से के दर".split(' ').toSet()
    private val clauseStarts = "and but so because that if और लेकिन कि तो".split(' ').toSet()

    /** A word without the punctuation around it. */
    private fun core(word: String) = edges.replace(word, "").lowercase(Locale.ROOT)

    private fun withoutSlips(text: String): String {
        val words = text.split(spaces).filter { it.isNotEmpty() }
        return if (words.isEmpty()) text else build(words, tag(words), text)
    }

    private fun tag(words: List<String>): Array<Tag> {
        val cores = words.map(::core)
        val tags = Array(words.size) { Tag.KEEP }

        fun isFiller(i: Int): Boolean {
            if (cores[i] == "हम" || !filler.matches(cores[i])) return false
            // the ER; an opening quote or bracket stays whole
            if (opening.containsMatchIn(words[i])) return false
            if (cores[i].length > 1 && capitals.matches(words[i].filter { it in 'a'..'z' || it in 'A'..'Z' })) return false
            return cores[i] !in maybeFillers || i == 0 || pause.containsMatchIn(words[i - 1])
        }
        fun startsClause(i: Int) = i == 0 || pause.containsMatchIn(words[i - 1]) || cores[i - 1] in clauseStarts

        for (i in words.indices) if (isFiller(i)) {
            tags[i] = Tag.DELETE
            var before = i - 1
            while (before >= 0 && tags[before] == Tag.DELETE) before--
            var after = i + 1
            while (after < words.size && isFiller(after)) after++
            if (before < 0 || !words[before].endsWith(',')) continue
            // "10, um, 15" keeps its comma
            val isList = after < words.size && digit.containsMatchIn(words[before]) && digit.containsMatchIn(words[after])
            if (!isList) tags[before] = Tag.DROP_COMMA
        }

        // "x y, x y" becomes "x y"; a single word only if nobody doubles it on purpose
        val kept = words.indices.filterTo(ArrayList()) { tags[it] != Tag.DELETE }
        fun isSaidTwice(at: Int, n: Int): Boolean {
            val first = kept[at]
            val last = kept[at + n - 1]
            for (k in at until at + n)
                if (cores[kept[k]].isEmpty() || cores[kept[k]] != cores[kept[k + n]]) return false
            if (sentenceEnd.containsMatchIn(words[last])) return false
            if (n == 1) {
                if (cores[first] !in stutters) return false
                if (words[first].endsWith(',') && cores[first] in endings && !startsClause(first)) return false
                if ((words[first] == "A" || words[first] == "A,") && !startsClause(first)) return false
            }
            if (n == 2) {
                if (at + 4 < kept.size && cores[kept[at + 4]] == cores[first] && cores[last] in links) return false
                if (at > 0 && cores[kept[at - 1]] == cores[last] && cores[first] in links) return false
            }
            return true
        }
        for (n in 4 downTo 1) {
            var at = 0
            while (at + 2 * n <= kept.size) {
                if (isSaidTwice(at, n)) {
                    val said = kept.subList(at, at + n)
                    said.forEach { tags[it] = Tag.DELETE }
                    said.clear()
                } else at++
            }
        }
        return tags
    }

    private fun build(words: List<String>, tags: Array<Tag>, original: String): String {
        val result = ArrayList<String>()
        var capital = false // the next word now starts the sentence
        for (i in words.indices) {
            var word = words[i]
            if (tags[i] == Tag.DELETE) {
                val previousEnds = result.isNotEmpty() && sentenceEnd.containsMatchIn(result.last())
                if (word[0].isUpperCase() && previousEnds) capital = true
                // the sentence now ends with the word before
                val end = if (".." in word || word.endsWith('…')) null else sentenceEndQuoted.find(word)
                if (end != null && result.isNotEmpty() && !previousEnds)
                    result[result.lastIndex] = result.last().trimEnd(',', ';') + end.value
                continue
            }
            if (tags[i] == Tag.DROP_COMMA) word = word.trimEnd(',')
            if (word.isEmpty()) continue
            if (capital) word = word.replaceFirstChar { it.uppercase(Locale.ROOT) }
            capital = false
            result.add(word)
        }
        val text = result.joinToString(" ")
        // the first letter, perhaps after a quote
        val first = text.indexOfFirst { it in 'a'..'z' || it in 'A'..'Z' }
        if (!original[0].isUpperCase() || first !in 0..1) return text
        return text.replaceRange(first, first + 1, text[first].uppercase(Locale.ROOT))
    }

    private val phraseBefore = Regex("(^|[,.!?…] )(?:you know|i mean)(?:, (?:you know|i mean))*, +", RegexOption.IGNORE_CASE)
    private val phraseAtEnd = Regex("(?:, (?:you know|i mean))+(?=[.?!…]|$)", RegexOption.IGNORE_CASE)
    private val correction = Regex("^(?:[^ ]+ ){0,2}(?:[^ ]*\\p{Nd}|(?!I(?![$LETTER]))[A-Z])")
    private val commaAfterSmallWord = Regex("(?<![$LETTER])(i|we|you|he|she|it|they|the|a|an|to|of|is|are|was|were|but|and|should|can|could|will|" +
        "would|have|has|do|did|that|if|so|in|on|at|for|with|my|your), (?=$INSIDE)", RegexOption.IGNORE_CASE)

    // mark where a phrase was; not in the text, which has no control characters after withoutSlips
    private const val INSIDE = "\u0001"
    private const val AT_START = "\u0000"

    private fun withoutPhrases(text: String): String {
        var result = phraseBefore.replace(text) {
            val before = it.groupValues[1]
            when {
                before != ", " -> before + AT_START
                // "at 4, I mean, 5" and "Tuesday, I mean, Friday" are corrections
                it.value.contains("mean", ignoreCase = true) && correction.containsMatchIn(text.substring(it.range.last + 1)) -> it.value
                else -> before + INSIDE
            }
        }
        result = phraseAtEnd.replace(result, "")
        // "I, you know, lost it" becomes "I lost it"
        result = commaAfterSmallWord.replace(result) { it.groupValues[1] + " " }.replace(INSIDE, "")
        // the next word takes over the capital
        while (true) {
            val mark = result.indexOf(AT_START)
            if (mark < 0) break
            result = result.substring(0, mark) + result.substring(mark + 1).replaceFirstChar { it.uppercase(Locale.ROOT) }
        }
        return if (result.all { it in " .,?!…" }) text else result
    }
}
