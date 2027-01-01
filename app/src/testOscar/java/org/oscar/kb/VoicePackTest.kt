package org.oscar.kb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.oscar.kb.speechRecognition.VoicePack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPOutputStream

class VoicePackTest {
    @Test fun `each language gets its own pack, others English`() {
        val (hindi, language) = VoicePack.forLocale(Locale.forLanguageTag("hi-IN"))
        assertEquals("hi", language)
        assertEquals("mr", VoicePack.forLocale(Locale("mr")).second)
        val (english, fallback) = VoicePack.forLocale(Locale.forLanguageTag("eo"))
        assertEquals("en", fallback)
        assertNotSame(hindi, english)
    }

    @Test fun `unpack checks the hash and can be cancelled`() {
        val data = ByteArray(300_000) { (it * 31).toByte() }
        val zipped = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(data) } }.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(zipped).joinToString("") { "%02x".format(it) }
        val out = File.createTempFile("voice", null)
        try {
            var last = 0
            VoicePack.unpack(zipped.inputStream(), hash, zipped.size.toLong(), out, { false }) { last = it }
            assertArrayEquals(data, out.readBytes())
            assertEquals(100, last)
            assertThrows(IOException::class.java) {
                VoicePack.unpack(zipped.inputStream(), "0".repeat(64), zipped.size.toLong(), out, { false }) {}
            }
            assertThrows(IOException::class.java) {
                VoicePack.unpack(zipped.inputStream(), hash, zipped.size.toLong(), out, { true }) {}
            }
        } finally {
            out.delete()
        }
    }
}
