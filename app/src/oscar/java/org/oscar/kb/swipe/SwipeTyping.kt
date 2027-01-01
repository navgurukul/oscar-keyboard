// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.swipe

import android.content.Context
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.RichInputMethodManager
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.dictionary.contentId
import helium314.keyboard.latin.dictionary.visitWords
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SuggestionResults
import org.oscar.kb.swipe.keytrace.SwipeBeam
import org.oscar.kb.swipe.keytrace.SwipeNet
import org.oscar.kb.swipe.zefir.GlideDecoder
import org.oscar.kb.swipe.zefir.GlideLexicon
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** One of the languages that are typed at the same time. [weight] is lower for those that were not used lately. */
class SwipeLanguage(val locale: Locale, val weight: Float, val dictionary: (type: String) -> Dictionary?)

/**
 * Finds the words that were swiped, on the phone and without Google's library. HeliBoard asks here in place of its
 * dictionaries, see docs/UPSTREAM.md.
 *
 * English and Hindi in Latin letters use the network of KeyTrace. Everything else uses the decoder of Zefir, which
 * compares the shape of the swipe with the words of the language. For Hindi and Marathi we bring the words along; other
 * languages use the dictionary of the keyboard.
 */
object SwipeTyping {
    private const val TAG = "SwipeTyping"
    private const val MIN_LETTERS = 10
    private const val MAX_RESULTS = 18
    /** When the finger is lifted while the words are still being read, waiting is better than losing the word. */
    private const val MAX_WAIT_MS = 4000L
    private const val MAX_WORD_LISTS = 4
    private const val PERSONAL_MAX_AGE_NS = 30_000_000_000L
    /** The history also has typos that were typed once. */
    private const val MIN_HISTORY_FREQUENCY = 120
    private const val MIN_PERSONAL_SCORE = 120
    private const val MAX_PERSONAL_SCORE = 160

    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "swipe-words").apply {
            priority = Thread.MIN_PRIORITY
            isDaemon = true
        }
    }

    /** Words prepared for one of the decoders. */
    private class Prepared(val beam: SwipeBeam?, val lexicon: GlideLexicon?)

    private class Personal(val prepared: Future<Prepared?>, val time: Long, val previous: Prepared?)

    /** What a swipe was read as. */
    private class Read(val trace: List<IntArray>, val places: String, val words: List<Prepared>, val candidates: List<Candidate>) {
        fun isFor(trace: List<IntArray>, places: String, words: List<Prepared>) = places == this.places && words == this.words &&
            trace.indices.all { trace[it].contentEquals(this.trace[it]) }
    }

    /** Stands for the dictionary of languages that have none. */
    private val swipedWords = Dictionary.PhonyDictionary(Dictionary.TYPE_MAIN)
    private val wordLists = LinkedHashMap<String, Future<Prepared?>>(8, 0.75f, true)
    private val personal = LinkedHashMap<String, Personal>(8, 0.75f, true)
    private val lastRead = ConcurrentHashMap<Locale, Read>()
    private val network by lazy { NeuralDecoder(asset("encoder.bin").use { SwipeNet.load(it) }) }
    private val offensive by lazy { asset("offensive.txt").bufferedReader().use { it.readLines().toHashSet() } }

    /** Set by the keyboard before anything else is used. */
    lateinit var context: Context

    private fun asset(name: String) = context.assets.open("swipe/$name")

    /** The words we bring along, or null for languages that use the dictionary of the keyboard. */
    internal fun ownWords(locale: Locale): String? = when (locale.language) {
        "en" -> "en"
        "hi" -> if (isLatinHindi(locale)) "hi-Latn" else "hi"
        "mr" -> "mr"
        else -> null
    }

    private fun isLatinHindi(locale: Locale) = locale.language == "hi" && (locale.script == "Latn" || locale.country == "ZZ")

    /** True if swiping works in the current language without a dictionary. */
    @JvmStatic
    fun hasOwnWords(): Boolean = try {
        ownWords(RichInputMethodManager.getInstance().currentSubtypeLocale) != null
    } catch (_: RuntimeException) {
        false // the keyboard is not ready
    }

    /** Reads the words in background, so that the first swipe does not have to wait. Cheap, can be called often. */
    fun prepare(languages: List<SwipeLanguage>, keyboard: Keyboard) {
        val keys = keysOf(keyboard)
        if (keys.count < MIN_LETTERS) return
        val isNeural = isNeural(languages, keys)
        if (isNeural) worker.execute { network }
        for (language in languages) {
            wordsOf(language, keys, isNeural)
            personalOf(language, keys, isNeural)
        }
    }

    /**
     * @param isLast the finger was lifted. Before that, the words are only shown.
     * @param isBlocked for words that the user removed
     */
    fun suggest(
        languages: List<SwipeLanguage>, pointers: InputPointers, keyboard: Keyboard, isLast: Boolean,
        isBeginningOfSentence: Boolean, blockOffensive: Boolean, isBlocked: (String) -> Boolean
    ): SuggestionResults {
        val results = SuggestionResults(SuggestedWords.MAX_SUGGESTIONS, isBeginningOfSentence, false)
        val keys = keysOf(keyboard)
        if (keys.count < MIN_LETTERS) return results
        val trace = oneFinger(pointers)
        val isNeural = isNeural(languages, keys)
        for (language in languages) {
            val words = listOfNotNull(wordsOf(language, keys, isNeural)?.get(isLast), personalOf(language, keys, isNeural))
            if (words.isEmpty()) continue
            val candidates = read(language.locale, trace, keys, words, isNeural)
            val source = language.dictionary(Dictionary.TYPE_MAIN) ?: swipedWords
            val suggestions = candidates
                .filterNot { isBlocked(it.word) || blockOffensive && it.word.lowercase() in offensive }
                .map {
                    SuggestedWordInfo(it.word, "", toDictionaryScore(it.score, language.weight), SuggestedWordInfo.KIND_CORRECTION,
                        source, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
                }
            results.addAll(suggestions)
            results.mRawSuggestions?.addAll(suggestions)
        }
        return results
    }

    /** While the finger rests, and when it is lifted, HeliBoard asks again and again for the same swipe: that is read once. */
    private fun read(locale: Locale, trace: InputPointers, keys: SwipeKeys, words: List<Prepared>, isNeural: Boolean): List<Candidate> {
        val size = trace.pointerSize
        val points = listOf(trace.xCoordinates.copyOf(size), trace.yCoordinates.copyOf(size), trace.times.copyOf(size))
        lastRead[locale]?.takeIf { it.isFor(points, keys.places, words) }?.let { return it.candidates }
        val candidates = if (isNeural) {
            network.decode(points[0], points[1], points[2], size, keys.latinCentres()!!, keys.latinBox(), words.mapNotNull { it.beam })
        } else {
            GlideDecoder(keys.glideKeys).decode(points[0], points[1], size, words.mapNotNull { it.lexicon }, MAX_RESULTS)
                .map { Candidate(it.word, it.score) }
        }
        lastRead[locale] = Read(points, keys.places, words, candidates)
        return candidates
    }

    /** The rest of the keyboard expects scores in the range of HeliBoard's own decoder. */
    private fun toDictionaryScore(score: Float, weight: Float) = ((2_000_000 + score * 70_000) * weight).toInt().coerceAtLeast(1)

    private fun isNeural(languages: List<SwipeLanguage>, keys: SwipeKeys) =
        languages.all { it.locale.language == "en" || isLatinHindi(it.locale) } && keys.latinCentres() != null

    /** The points of the first finger: the others could be a second swipe. */
    private fun oneFinger(pointers: InputPointers): InputPointers {
        val size = pointers.pointerSize
        val ids = pointers.pointerIds
        if ((1 until size).all { ids[it] == ids[0] }) return pointers
        val one = InputPointers(size)
        for (i in 0 until size)
            if (ids[i] == ids[0]) one.addPointer(pointers.xCoordinates[i], pointers.yCoordinates[i], ids[i], pointers.times[i])
        return one
    }

    internal fun keysOf(keyboard: Keyboard): SwipeKeys {
        val letters = keyboard.sortedKeys.filter { isLetter(it.code) }.map { key ->
            val more = key.popupKeys.orEmpty().mapNotNull { popup -> popup?.mCode?.takeIf(::isLetter)?.toChar() }
            LetterKey(key.code.toChar(), key.x + key.width / 2, key.y + key.height / 2, more)
        }
        return SwipeKeys(letters, keyboard.mMostCommonKeyWidth, keyboard.mMostCommonKeyHeight)
    }

    /** Vowel signs count as letters: in Indian scripts they have their own keys. */
    private fun isLetter(code: Int) = code in 1..0xffff && (Character.isLetter(code) || when (Character.getType(code).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    })

    // -------------- words ---------------

    private fun wordsOf(language: SwipeLanguage, keys: SwipeKeys, isNeural: Boolean): Future<Prepared?>? {
        val own = ownWords(language.locale)
        val dictionary = if (own == null) language.dictionary(Dictionary.TYPE_MAIN) ?: return null else null
        val key = "${own ?: dictionary!!.contentId} ${language.locale} ${if (isNeural) "" else keys.letters}"
        synchronized(wordLists) {
            // without a result the dictionary was closed while it was read
            wordLists[key]?.let { if (!it.isDone || it.get(true) != null) return it }
            val future = worker.submit<Prepared?> {
                val start = System.nanoTime()
                val words = if (own != null) WordList.read(asset("$own.txt")) else read(dictionary!!) ?: return@submit null
                prepare(words, language.locale, keys, isNeural)
                    .also { Log.i(TAG, "${language.locale}: ${words.size} words in ${(System.nanoTime() - start) / 1_000_000} ms") }
            }
            wordLists[key] = future
            while (wordLists.size > MAX_WORD_LISTS) wordLists.remove(wordLists.keys.first())
            return future
        }
    }

    private fun prepare(words: WordList, locale: Locale, keys: SwipeKeys, isNeural: Boolean): Prepared {
        if (isNeural) return Prepared(SwipeBeam.build(words), null)
        val builder = GlideLexicon.Builder(keys.glideKeys, locale)
        for (i in 0 until words.size) builder.add(words.word(i), words.score(i))
        return Prepared(null, builder.build())
    }

    /** All words of a dictionary of the keyboard, or null if it was closed. */
    private fun read(dictionary: Dictionary): WordList? {
        val words = WordList(1 shl 16)
        // frequency 0 is for words that should not be suggested
        val isComplete = dictionary.visitWords { word, frequency -> if (frequency > 0) words.add(word, frequency) }
        return if (isComplete) words else null
    }

    /** Words the user has typed or added. They change all the time, so they are read again after a while. */
    private fun personalOf(language: SwipeLanguage, keys: SwipeKeys, isNeural: Boolean): Prepared? {
        val key = "${language.locale} ${if (isNeural) "" else keys.letters}"
        synchronized(personal) {
            val known = personal[key]
            val current = known?.let { if (it.prepared.isDone) it.prepared.get(false) ?: it.previous else it.previous }
            if (known != null && (!known.prepared.isDone || System.nanoTime() - known.time < PERSONAL_MAX_AGE_NS)) return current
            val dictionaries = listOf(Dictionary.TYPE_USER, Dictionary.TYPE_USER_HISTORY, Dictionary.TYPE_CONTACTS, Dictionary.TYPE_APPS)
                .mapNotNull(language.dictionary)
            val future = worker.submit<Prepared?> {
                val words = WordList()
                for (dictionary in dictionaries) {
                    val isHistory = dictionary.mDictType == Dictionary.TYPE_USER_HISTORY
                    dictionary.visitWords { word, frequency ->
                        // with other letters, the network would take "café" for "caf"
                        if ((!isHistory || frequency >= MIN_HISTORY_FREQUENCY) && (!isNeural || word.all(::isLatin)))
                            words.add(word, frequency.coerceIn(MIN_PERSONAL_SCORE, MAX_PERSONAL_SCORE))
                    }
                }
                prepare(words, language.locale, keys, isNeural)
            }
            personal[key] = Personal(future, System.nanoTime(), current)
            while (personal.size > MAX_WORD_LISTS) personal.remove(personal.keys.first())
            return current
        }
    }

    private fun isLatin(letter: Char) = letter in 'a'..'z' || letter in 'A'..'Z' || letter == '\'' || letter == '-'

    private fun Future<Prepared?>.get(mayWait: Boolean): Prepared? = try {
        if (isDone || mayWait) get(MAX_WAIT_MS, TimeUnit.MILLISECONDS) else null
    } catch (_: TimeoutException) {
        Log.w(TAG, "words are not ready")
        null
    } catch (e: ExecutionException) {
        Log.e(TAG, "can't read words", e)
        null
    }
}
