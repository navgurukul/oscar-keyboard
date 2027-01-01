// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.UserDictionary
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.oscar.kb.speechRecognition.SavedWords
import org.oscar.kb.speechRecognition.TinyAsr
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.lang.reflect.Modifier

@RunWith(RobolectricTestRunner::class)
class SavedWordsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `words of the language and of all languages, newest first`() {
        val phone = phoneDictionary()
        phone.save("Priyansh", "en_IN")
        phone.save("NavGurukul", null)
        phone.save("प्रियांश", "hi_IN")
        phone.save("Dharamshala", "en")
        phone.save("Müller", "de")
        phone.save(" Sarjapur\n Road ", "en_US")
        phone.save("NavGurukul", "en_IN")
        phone.save("", "en")
        phone.save("x".repeat(200), "en")
        assertEquals(listOf("NavGurukul", "Sarjapur Road", "Dharamshala", "Priyansh"), SavedWords.forLanguage(context, "en"))
        assertEquals(listOf("प्रियांश", "NavGurukul"), SavedWords.forLanguage(context, "hi"))
    }

    @Test fun `no more words than the engine reads`() {
        val phone = phoneDictionary()
        for (i in 1..100) phone.save("word$i", "en_IN")
        val words = SavedWords.forLanguage(context, "en")
        assertEquals(SavedWords.MAX, words.size)
        assertEquals("word100", words.first())
    }

    @Test fun `a phone without a dictionary, or that forbids it, has no words`() {
        assertEquals(emptyList<String>(), SavedWords.forLanguage(context, "en"))
        ShadowContentResolver.registerProviderInternal(UserDictionary.AUTHORITY, object : PhoneDictionary() {
            override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
                throw SecurityException("not allowed")
        })
        assertEquals(emptyList<String>(), SavedWords.forLanguage(context, "en"))
    }

    /** They are built on GitHub and copied here by hand, so they can be older than the code. */
    @Test fun `the built libraries have all functions that the app calls`() {
        val functions = TinyAsr::class.java.declaredMethods.filter { Modifier.isNative(it.modifiers) }.map { it.name }
        assertTrue(functions.contains("nativeSetWords"))
        val libraries = File("src/oscar/jniLibs").listFiles()!!.map { File(it, "liboscar_voice.so") }
        assertEquals(4, libraries.size)
        for (library in libraries) {
            val content = library.readBytes().toString(Charsets.ISO_8859_1)
            for (function in functions)
                assertTrue("$library has no $function", content.contains("Java_org_oscar_kb_speechRecognition_TinyAsr_$function"))
        }
    }

    private fun phoneDictionary() = PhoneDictionary().also { ShadowContentResolver.registerProviderInternal(UserDictionary.AUTHORITY, it) }

    private open class PhoneDictionary : ContentProvider() {
        private val db = SQLiteDatabase.create(null).apply {
            execSQL("CREATE TABLE words (_id INTEGER PRIMARY KEY, word TEXT, locale TEXT)")
        }

        fun save(word: String, locale: String?) {
            db.insert("words", null, ContentValues().apply { put("word", word); put("locale", locale) })
        }

        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor =
            db.query("words", columns, where, args, null, null, order)
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }
}
