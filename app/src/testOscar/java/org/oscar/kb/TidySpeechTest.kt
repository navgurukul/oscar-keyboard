// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.oscar.kb.speechRecognition.TidySpeech.tidy

/** What is left out of speech, and what has to stay. */
class TidySpeechTest {
    @Test fun `what nobody would write is left out`() {
        assertEquals("I think we should go.", tidy("Um, I think we, we should go.", "en"))
        assertEquals("But I lost my wallet.", tidy("But I, you know, lost my wallet.", "en"))
        assertEquals("You should rest.", tidy("You should, you should, you should rest.", "en"))
        assertEquals("मैं office जा रहा हूँ।", tidy("मैं office मैं office जा रहा हूँ।", "hi"))
        assertEquals("", tidy("Um.", "en"))
        assertEquals("", tidy("", "en"))
    }

    @Test fun `real words stay`() {
        for (text in listOf("Do you know the answer?", "It is at 4, I mean, 5.", "No, no, that's fine.", "ER doctors work at night.",
            "Again and again he made the same mistake.")) assertEquals(text, tidy(text, "en"))
        for (text in listOf("साथ साथ चलते हैं।", "पाँच पाँच मिनट रुको।", "अच्छा है, है ना?")) assertEquals(text, tidy(text, "hi"))
    }

    @Test fun `other languages stay as they are`() {
        assertEquals("um carro, um carro", tidy("um carro, um carro", "pt"))
        assertEquals("er ist da", tidy("er ist da", "de"))
        assertEquals("हम्म बरोबर", tidy("हम्म बरोबर", "mr"))
    }

    /** Language, what was said, and the answer of the script that the speech models are measured with. */
    @Test fun `gives the same answers as the script`() {
        val lines = javaClass.getResourceAsStream("/tidy_speech.tsv")!!.bufferedReader().readLines().map { it.split('\t') }
        assertTrue(lines.size > 1000)
        val different = lines.filter { (language, said, expected) -> tidy(said, if (language == "mix") "hi" else language) != expected }
        assertEquals("", different.take(20).joinToString("\n") { (language, said, expected) -> "$said\n  $expected\n  ${tidy(said, if (language == "mix") "hi" else language)}" })
    }
}
