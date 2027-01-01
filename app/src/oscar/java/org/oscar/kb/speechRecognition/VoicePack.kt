package org.oscar.kb.speechRecognition

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream

/** A speech model and the languages it knows. Downloaded once, then works offline. */
class VoicePack private constructor(private val model: Download, val languages: Set<String>) {

    /** A gzipped file at the pinned tinyasr commit; [sha256] is of the gzipped file. */
    private class Download(val name: String, val sha256: String, val bytes: Long)

    fun modelFile(dir: File) = File(dir, "${model.sha256.take(16)}-${model.name}")

    fun isInstalled(dir: File) = modelFile(dir).isFile && vadFile(dir).isFile

    /** Blocks. [progress] gets 0..100; return true from [cancelled] to stop. */
    @Throws(IOException::class)
    fun install(dir: File, cancelled: () -> Boolean, progress: (Int) -> Unit) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        if (!vadFile(dir).isFile) fetch(VAD, vadFile(dir), cancelled) {}
        if (!modelFile(dir).isFile) fetch(model, modelFile(dir), cancelled, progress)
    }

    companion object {
        // Keep in step with the tinyasr commit in native/voice/Cargo.toml.
        private const val BASE_URL =
            "https://raw.githubusercontent.com/dkaraush/tinyasr/c2e03f26442ab2e4b9e14c3919a85eede2f86d84/models/"

        private val VAD = Download("silero_vad.onnx",
            "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13", 1_936_861)

        private val ENGLISH = VoicePack(Download("en-ru-uk.tzf",
            "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", 33_400_935), setOf("en", "ru", "uk"))

        private val PACKS = listOf(
            ENGLISH,
            VoicePack(Download("hi-mr-ur.tzf",
                "5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840", 31_845_599), setOf("hi", "mr", "ur")),
            VoicePack(Download("bn.tzf",
                "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", 35_834_382), setOf("bn")),
            VoicePack(Download("ta-te-kn-ml.tzf",
                "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", 38_749_394), setOf("ta", "te", "kn", "ml")),
            VoicePack(Download("gu-bn-pa-si-or-as.tzf",
                "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", 38_290_793), setOf("gu", "pa", "si", "or", "as")),
        )

        /** The pack and tinyasr language for the keyboard's language; English when there is none for it. */
        fun forLocale(locale: Locale): Pair<VoicePack, String> {
            val language = locale.language
            val pack = PACKS.firstOrNull { language in it.languages } ?: return ENGLISH to "en"
            return pack to language
        }

        fun vadFile(dir: File) = File(dir, "${VAD.sha256.take(16)}-${VAD.name}")

        private fun fetch(file: Download, target: File, cancelled: () -> Boolean, progress: (Int) -> Unit) {
            val part = File(target.path + ".part")
            try {
                val request = Request.Builder().url("$BASE_URL${file.name}.gz").build()
                OkHttpClient().newCall(request).execute().use { response ->
                    val body = response.body
                    if (!response.isSuccessful || body == null) throw IOException("download failed: ${response.code}")
                    unpack(body.byteStream(), file.sha256, file.bytes, part, cancelled, progress)
                }
                if (!part.renameTo(target)) throw IOException("cannot save ${target.name}")
            } finally {
                part.delete()
            }
        }

        /** Unzips [input] to [output]; throws unless the gzipped bytes match [sha256]. */
        internal fun unpack(input: java.io.InputStream, sha256: String, bytes: Long, output: File,
                            cancelled: () -> Boolean, progress: (Int) -> Unit) {
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            var shown = -1
            val counted = object : java.io.FilterInputStream(DigestInputStream(input, digest)) {
                override fun read(): Int = super.read().also { if (it >= 0) count(1) }
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }
                private fun count(n: Int) {
                    if (cancelled()) throw IOException("cancelled")
                    read += n
                    val percent = (read * 100 / bytes).toInt().coerceAtMost(100)
                    if (percent != shown) progress(percent)
                    shown = percent
                }
            }
            output.outputStream().use { out -> GZIPInputStream(counted, 64 * 1024).copyTo(out, 64 * 1024) }
            val rest = ByteArray(8192)
            while (counted.read(rest, 0, rest.size) >= 0) { /* hash anything after the gzip data too */ }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != sha256) throw IOException("downloaded file is damaged")
        }
    }
}
