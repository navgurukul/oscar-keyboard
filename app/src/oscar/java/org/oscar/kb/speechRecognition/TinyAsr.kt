package org.oscar.kb.speechRecognition

import java.io.Closeable
import java.io.File

/**
 * One recording, recognised on the phone by tinyasr (see native/voice). Use from a single thread.
 * [words] are names and words to expect, at most [SavedWords.MAX].
 */
class TinyAsr(model: File, vad: File, language: String, threads: Int, words: List<String>) : Closeable {
    private var handle = nativeCreate(model.path, vad.path, language, threads)

    init {
        if (words.isNotEmpty()) nativeSetWords(handle, words.joinToString("\n"))
    }

    /** 16 kHz mono audio in [-1, 1]. */
    fun push(pcm: FloatArray, length: Int) = nativePush(open(), pcm, length)

    /** No more audio: the next [text] includes the last words. */
    fun finish() = nativeFinish(open())

    /** Everything recognised so far. Does the recognition work, so it can take a while. */
    fun text(): String = nativeText(open())

    override fun close() {
        if (handle != 0L) nativeFree(handle)
        handle = 0L
    }

    private fun open(): Long = handle.also { check(it != 0L) { "recogniser is closed" } }

    companion object {
        init {
            System.loadLibrary("oscar_voice")
        }

        @JvmStatic private external fun nativeCreate(model: String, vad: String, language: String, threads: Int): Long
        @JvmStatic private external fun nativeSetWords(handle: Long, lines: String)
        @JvmStatic private external fun nativePush(handle: Long, pcm: FloatArray, length: Int)
        @JvmStatic private external fun nativeFinish(handle: Long)
        @JvmStatic private external fun nativeText(handle: Long): String
        @JvmStatic private external fun nativeFree(handle: Long)
    }
}
