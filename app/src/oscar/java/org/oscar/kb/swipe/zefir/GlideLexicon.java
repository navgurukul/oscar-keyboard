// SPDX-License-Identifier: GPL-3.0-only
// From Zefir, https://github.com/DezFix/Zefir (4f6b73ad). Only the package name was changed.
package org.oscar.kb.swipe.zefir;

import java.util.Arrays;
import java.util.Locale;

/** Words prepared for the decoder: grouped by the first and the last key, stored in flat arrays to save memory. */
public final class GlideLexicon {
    static final int MAX_WORD_LENGTH = 48;
    static final int MAX_WORDS = 300_000;

    private final char[] text;
    private final int[] textStart;
    private final byte[] keys;
    private final int[] keyStart;
    private final byte[] frequencies;
    private final int[][] buckets;
    private final int keyCount;
    private final GlideKeys preparedFor;

    private GlideLexicon(final Builder builder) {
        text = Arrays.copyOf(builder.text, builder.textStart[builder.count]);
        textStart = Arrays.copyOf(builder.textStart, builder.count + 1);
        keys = Arrays.copyOf(builder.keys, builder.keyStart[builder.count]);
        keyStart = Arrays.copyOf(builder.keyStart, builder.count + 1);
        frequencies = Arrays.copyOf(builder.frequencies, builder.count);
        preparedFor = builder.layout;
        keyCount = builder.layout.count();
        final int[] sizes = new int[keyCount * keyCount];
        for (int i = 0; i < builder.count; i++) sizes[bucketOf(i)]++;
        buckets = new int[keyCount * keyCount][];
        for (int i = 0; i < sizes.length; i++) if (sizes[i] > 0) buckets[i] = new int[sizes[i]];
        for (int i = builder.count - 1; i >= 0; i--) {
            final int bucket = bucketOf(i);
            buckets[bucket][--sizes[bucket]] = i;
        }
    }

    private int bucketOf(final int index) {
        return keys[keyStart[index]] * keyCount + keys[keyStart[index + 1] - 1];
    }

    int[] bucket(final int firstKey, final int lastKey) {
        return buckets[firstKey * keyCount + lastKey];
    }

    int start(final int index) {
        return keyStart[index];
    }

    int key(final int position) {
        return keys[position];
    }

    int frequency(final int index) {
        return frequencies[index] & 0xff;
    }

    String word(final int index) {
        return new String(text, textStart[index], textStart[index + 1] - textStart[index]);
    }

    public int size() {
        return frequencies.length;
    }

    /** False if the letters on the keyboard have changed and the words have to be prepared again. */
    public boolean fits(final GlideKeys layout) {
        return preparedFor.hasSameLetters(layout);
    }

    public static final class Builder {
        private final GlideKeys layout;
        private final Locale locale;
        private char[] text = new char[1 << 16];
        private int[] textStart = new int[1 << 13];
        private byte[] keys = new byte[1 << 16];
        private int[] keyStart = new int[1 << 13];
        private byte[] frequencies = new byte[1 << 13];
        private int count = 0;
        private int minFrequency = 0;

        public Builder(final GlideKeys layout, final Locale locale) {
            this.layout = layout;
            this.locale = locale;
        }

        /** Single letters are left out: they are typed with a tap. */
        public void add(final String word, final int frequency) {
            if (word.length() < 2 || word.length() > MAX_WORD_LENGTH || frequency < minFrequency) return;
            if (count >= MAX_WORDS) removeRareWords();
            final byte[] wordKeys = layout.keysOf(word, locale);
            if (wordKeys == null || wordKeys.length < 2 || wordKeys.length > MAX_WORD_LENGTH) return;
            if (count + 2 > textStart.length) {
                textStart = Arrays.copyOf(textStart, textStart.length * 2);
                keyStart = Arrays.copyOf(keyStart, keyStart.length * 2);
                frequencies = Arrays.copyOf(frequencies, frequencies.length * 2);
            }
            final int textEnd = textStart[count] + word.length();
            if (textEnd > text.length) text = Arrays.copyOf(text, text.length * 2);
            word.getChars(0, word.length(), text, textStart[count]);
            final int keyEnd = keyStart[count] + wordKeys.length;
            if (keyEnd > keys.length) keys = Arrays.copyOf(keys, keys.length * 2);
            System.arraycopy(wordKeys, 0, keys, keyStart[count], wordKeys.length);
            frequencies[count] = (byte) Math.max(0, Math.min(255, frequency));
            count++;
            textStart[count] = textEnd;
            keyStart[count] = keyEnd;
        }

        // some dictionaries have more than a million words, most of them are never used
        private void removeRareWords() {
            final int[] sizes = new int[256];
            for (int i = 0; i < count; i++) sizes[frequencies[i] & 0xff]++;
            int removed = 0;
            while (removed < MAX_WORDS / 10) removed += sizes[minFrequency++];
            int kept = 0;
            for (int i = 0; i < count; i++) {
                if ((frequencies[i] & 0xff) < minFrequency) continue;
                final int textLength = textStart[i + 1] - textStart[i];
                final int keyLength = keyStart[i + 1] - keyStart[i];
                System.arraycopy(text, textStart[i], text, textStart[kept], textLength);
                System.arraycopy(keys, keyStart[i], keys, keyStart[kept], keyLength);
                frequencies[kept] = frequencies[i];
                kept++;
                textStart[kept] = textStart[kept - 1] + textLength;
                keyStart[kept] = keyStart[kept - 1] + keyLength;
            }
            count = kept;
        }

        public GlideLexicon build() {
            return new GlideLexicon(this);
        }
    }
}
