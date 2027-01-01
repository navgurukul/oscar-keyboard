// SPDX-License-Identifier: GPL-3.0-only
// From Zefir, https://github.com/DezFix/Zefir (4f6b73ad). Changed: letters that share a key are given to the constructor (see SwipeKeys).
package org.oscar.kb.swipe.zefir;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/** Where the letters are on the current keyboard. Coordinates are measured in average key sizes. */
public final class GlideKeys {
    private final char[] letters; // sorted
    private final float[] xs;
    private final float[] ys;
    /** Size of one unit in the coordinates that were passed to the constructor. */
    public final float unit;

    /** Letters without an own key, with the letter whose key they are on. */
    private final Map<Character, Character> shared;

    /**
     * @param letters lower case letters of the keys
     * @param centerX, centerY centers of the keys, in pixels
     * @param shared letters that are typed with shift or a long press, and the letter of their key
     */
    public GlideKeys(final char[] letters, final int[] centerX, final int[] centerY, final int keyWidth, final int keyHeight,
            final Map<Character, Character> shared) {
        this.shared = shared;
        final Integer[] order = new Integer[letters.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Character.compare(letters[a], letters[b]));
        unit = Math.max(1f, (float) Math.sqrt((double) keyWidth * keyHeight));
        this.letters = new char[letters.length];
        xs = new float[letters.length];
        ys = new float[letters.length];
        for (int i = 0; i < order.length; i++) {
            this.letters[i] = letters[order[i]];
            xs[i] = centerX[order[i]] / unit;
            ys[i] = centerY[order[i]] / unit;
        }
    }

    public boolean isEmpty() {
        return letters.length == 0;
    }

    public int count() {
        return letters.length;
    }

    float x(final int key) {
        return xs[key];
    }

    float y(final int key) {
        return ys[key];
    }

    int[] near(final float x, final float y, final float radius) {
        final int[] found = new int[letters.length];
        int count = 0;
        for (int i = 0; i < letters.length; i++) {
            final float dx = xs[i] - x;
            final float dy = ys[i] - y;
            if (dx * dx + dy * dy <= radius * radius) found[count++] = i;
        }
        return Arrays.copyOf(found, count);
    }

    private int find(final char letter) {
        final int index = Arrays.binarySearch(letters, letter);
        return index < 0 ? -1 : index;
    }

    /**
     * The keys a finger passes to write the word, or null if the word can't be written with this layout.
     * Letters that hide behind a long press use the key they belong to: ё is on е, é is on e.
     * Apostrophes and hyphens are skipped, as in don't.
     */
    byte[] keysOf(final String word, final Locale locale) {
        final String lower = word.toLowerCase(locale);
        final byte[] result = new byte[lower.length()];
        int count = 0;
        for (int i = 0; i < lower.length(); i++) {
            final char c = lower.charAt(i);
            int key = find(c);
            if (key < 0) {
                if (c == '\'' || c == '’' || c == '-' || c == 'ʼ' || isDot(c)) continue;
                final Character onKey = shared.get(c);
                key = find(onKey != null ? onKey : baseLetter(c));
                if (key < 0) return null;
            }
            result[count++] = (byte) key;
        }
        return count == 0 ? null : Arrays.copyOf(result, count);
    }

    /** The dot under a letter of an Indian script, as in ड़: nobody moves the finger to it. */
    private static boolean isDot(final char c) {
        return c >= 0x900 && c < 0xd80 && (c & 0x7f) == 0x3c;
    }

    private static char baseLetter(final char c) {
        switch (c) {
            case 'ъ': return 'ь';
            case 'ґ': return 'г';
            case 'ß': return 's';
            case 'ł': return 'l';
            case 'ø': return 'o';
            case 'æ': return 'a';
            case 'œ': return 'o';
            case 'ı': return 'i';
            case 'đ': return 'd';
            default: return Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
        }
    }

    /** True if words prepared for the other keys can be used with these. */
    boolean hasSameLetters(final GlideKeys other) {
        return Arrays.equals(letters, other.letters);
    }
}
