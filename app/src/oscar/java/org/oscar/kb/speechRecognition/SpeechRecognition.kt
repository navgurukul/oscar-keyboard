package org.oscar.kb.speechRecognition

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import helium314.keyboard.latin.utils.Log
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * One voice typing session: records until [finish], recognising on the phone while the user speaks.
 * [onUpdate] is called on background threads; the last call is always [Update.Done], [Update.PackReady] or
 * [Update.Failed], except after [cancel], when nothing more is reported.
 */
class SpeechRecognition(private val context: Context, locale: Locale, private val onUpdate: (Update) -> Unit) {

    sealed class Update {
        /** First use of a language: its voice pack is being downloaded. */
        data class Downloading(val percent: Int) : Update()
        /** The pack was just installed. Nothing was recorded: the user has to tap the mic again. */
        object PackReady : Update()
        data class Partial(val text: String) : Update()
        /** Everything that was said, as in [VoicePack.forLocale]'s language; empty when no speech was heard. */
        data class Done(val text: String, val language: String) : Update()
        data class Failed(val reason: Reason) : Update()
    }

    enum class Reason { DOWNLOAD, MICROPHONE, RECOGNITION }

    private val dir = File(context.filesDir, "voice")
    private val packAndLanguage = VoicePack.forLocale(locale)
    @Volatile private var finishing = false
    @Volatile private var cancelled = false

    fun start() {
        thread(name = "voice-recognition") { run() }
    }

    fun finish() {
        finishing = true
    }

    fun cancel() {
        cancelled = true
    }

    private fun report(update: Update) {
        if (!cancelled) onUpdate(update)
    }

    private fun run() {
        val (pack, language) = packAndLanguage
        if (!pack.isInstalled(dir)) {
            try {
                report(Update.Downloading(0))
                pack.install(dir, { cancelled }) { report(Update.Downloading(it)) }
                report(Update.PackReady)
            } catch (e: IOException) {
                Log.w(TAG, "voice pack download failed", e)
                report(Update.Failed(Reason.DOWNLOAD))
            }
            return
        }
        // Recording starts before the model is loaded, so the first words are not lost.
        val audio = LinkedBlockingQueue<ShortArray>()
        val recorder = openMicrophone()
        if (recorder == null) {
            report(Update.Failed(Reason.MICROPHONE))
            return
        }
        var recordingFailed = false
        val recording = thread(name = "voice-recording") {
            try {
                var samples = 0
                while (!finishing && !cancelled && samples < MAX_SAMPLES) {
                    val chunk = ShortArray(CHUNK)
                    val n = recorder.read(chunk, 0, CHUNK)
                    if (n < 0) {
                        recordingFailed = true
                        break
                    }
                    if (n > 0) audio.put(chunk.copyOf(n))
                    samples += n
                }
            } finally {
                recorder.release()
                audio.put(END)
            }
        }
        try {
            val words = SavedWords.forLanguage(context, language)
            TinyAsr(pack.modelFile(dir), VoicePack.vadFile(dir), language, threads(), words).use { asr ->
                var shown = ""
                while (!cancelled) {
                    val chunk = audio.take()
                    if (chunk === END) break
                    asr.push(FloatArray(chunk.size) { chunk[it] / 32768f }, chunk.size)
                    val text = asr.text()
                    if (text != shown) report(Update.Partial(text))
                    shown = text
                }
                if (cancelled) return
                asr.finish()
                val text = asr.text().trim()
                if (text.isEmpty() && recordingFailed) report(Update.Failed(Reason.MICROPHONE))
                else report(Update.Done(text, language))
            }
        } catch (e: Throwable) { // also UnsatisfiedLinkError: the keyboard must keep working without voice
            Log.e(TAG, "voice recognition failed", e)
            report(Update.Failed(Reason.RECOGNITION))
        } finally {
            finishing = true
            recording.join()
        }
    }

    @SuppressLint("MissingPermission") // checked before the service is started
    private fun openMicrophone(): AudioRecord? {
        var recorder: AudioRecord? = null
        try {
            val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, SAMPLE_RATE * 2))
            if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                recorder.startRecording()
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) return recorder
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot open the microphone", e)
        }
        recorder?.release()
        return null
    }

    /** Steps wait for the slowest core, so only about as many threads as a phone has fast cores. */
    private fun threads() = (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 2)

    private companion object {
        const val TAG = "SpeechRecognition"
        const val SAMPLE_RATE = 16_000
        const val CHUNK = SAMPLE_RATE / 10
        const val MAX_SAMPLES = SAMPLE_RATE * 60 * 10 // stops by itself if the user forgets about it
        val END = ShortArray(0)
    }
}
