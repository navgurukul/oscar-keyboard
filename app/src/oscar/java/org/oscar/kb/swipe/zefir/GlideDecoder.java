// SPDX-License-Identifier: GPL-3.0-only
// From Zefir, https://github.com/DezFix/Zefir (4f6b73ad). Only the package name was changed.
package org.oscar.kb.swipe.zefir;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Finds the words that a finger could have meant by gliding over the keyboard.
 * <p>
 * Every word has an ideal trace: a line through the centers of its keys. The decoder compares the drawn trace with
 * the ideal traces of all words that start and end near the right keys, and adds how common the word is.
 * It has no Android dependencies, so it is tested on a plain JVM.
 * <p>
 * Not thread-safe: use one instance per thread. {@link GlideLexicon} can be shared.
 */
public final class GlideDecoder {
    /** A word and its score: larger is better, only comparable within one gesture. */
    public static final class Candidate implements Comparable<Candidate> {
        public final String word;
        public final float score;

        Candidate(final String word, final float score) {
            this.word = word;
            this.score = score;
        }

        @Override
        public int compareTo(final Candidate other) {
            return Float.compare(other.score, score);
        }
    }

    /** Points that both traces are resampled to. */
    private static final int POINTS = 40;
    /** How far (in points) the two traces may drift apart when they are aligned. */
    private static final int BAND = 5;
    /** The first and the last key must be this close to the ends of the trace, in key widths. */
    private static final float START_RADIUS = 1.45f;
    private static final float END_RADIUS = 1.6f;
    /** Weight of the shape against the frequency of the word (0..255, a logarithmic scale). */
    private static final float SHAPE_WEIGHT = 26f;
    private static final float END_WEIGHT = 1.4f;
    private static final float LENGTH_WEIGHT = 3.5f;
    private static final float FREQUENCY_WEIGHT = 0.055f;

    private final GlideKeys keys;
    private final float[] inX = new float[POINTS];
    private final float[] inY = new float[POINTS];
    private final float[] wordX = new float[POINTS];
    private final float[] wordY = new float[POINTS];
    private final float[] cornerX = new float[GlideLexicon.MAX_WORD_LENGTH];
    private final float[] cornerY = new float[GlideLexicon.MAX_WORD_LENGTH];
    // the smallest box around the points of the drawn trace that a point of a word can be aligned with
    private final float[] minX = new float[POINTS];
    private final float[] maxX = new float[POINTS];
    private final float[] minY = new float[POINTS];
    private final float[] maxY = new float[POINTS];
    /** The least that the points of the word from this one to the last add to the cost. */
    private final float[] restCost = new float[POINTS + BAND + 1];
    private float[] row = new float[POINTS + 1];
    private float[] previousRow = new float[POINTS + 1];

    public GlideDecoder(final GlideKeys keys) {
        this.keys = keys;
    }

    /**
     * @param xs, ys the trace in the same units as the keys
     * @param size number of points in the trace
     * @return up to {@code max} words, best first
     */
    public List<Candidate> decode(final int[] xs, final int[] ys, final int size,
            final List<GlideLexicon> lexicons, final int max) {
        if (size < 2 || keys.isEmpty()) return Collections.emptyList();
        final float unit = keys.unit;
        final float[] x = new float[size];
        final float[] y = new float[size];
        for (int i = 0; i < size; i++) {
            x[i] = xs[i] / unit;
            y[i] = ys[i] / unit;
        }
        final float length = resample(x, y, size, inX, inY);
        findBoxes();
        final int[] starts = keys.near(inX[0], inY[0], START_RADIUS);
        final int[] ends = keys.near(inX[POINTS - 1], inY[POINTS - 1], END_RADIUS);

        final ArrayList<Candidate> best = new ArrayList<>(max + 1);
        for (final GlideLexicon lexicon : lexicons) {
            for (final int start : starts) {
                for (final int end : ends) {
                    final int[] bucket = lexicon.bucket(start, end);
                    if (bucket == null) continue;
                    for (final int index : bucket) {
                        final float frequency = FREQUENCY_WEIGHT * lexicon.frequency(index);
                        final float needed = best.size() < max ? Float.NEGATIVE_INFINITY : best.get(max - 1).score;
                        if (frequency <= needed) continue; // the shape can only lower the score
                        final float score = frequency - shapeCost(lexicon, index, length, frequency - needed);
                        if (score > needed) insert(best, new Candidate(lexicon.word(index), score), max);
                    }
                }
            }
        }
        return best;
    }

    private static void insert(final ArrayList<Candidate> best, final Candidate candidate, final int max) {
        for (int i = 0; i < best.size(); i++) {
            if (!best.get(i).word.equals(candidate.word)) continue;
            if (best.get(i).score >= candidate.score) return;
            best.remove(i);
            break;
        }
        final int found = Collections.binarySearch(best, candidate);
        best.add(found < 0 ? -found - 1 : found, candidate);
        if (best.size() > max) best.remove(max);
    }

    /** How different the word's ideal trace is from the drawn one. May return infinity once it exceeds the limit. */
    private float shapeCost(final GlideLexicon lexicon, final int index, final float inputLength, final float limit) {
        int corners = 0;
        int last = -1;
        float wordLength = 0;
        for (int i = lexicon.start(index); i < lexicon.start(index + 1); i++) {
            final int key = lexicon.key(i);
            if (key == last) continue; // a doubled letter does not change the trace
            last = key;
            cornerX[corners] = keys.x(key);
            cornerY[corners] = keys.y(key);
            if (corners > 0)
                wordLength += distance(cornerX[corners] - cornerX[corners - 1], cornerY[corners] - cornerY[corners - 1]);
            corners++;
        }
        // Fingers cut corners, so the drawn trace is usually a bit shorter than the ideal one.
        final float ratio = (float) Math.log((inputLength + 1.5f) / (wordLength * 0.96f + 1.5f));
        float cost = LENGTH_WEIGHT * ratio * ratio * 4f;
        cost += END_WEIGHT * (squared(inX[0] - cornerX[0], inY[0] - cornerY[0])
                + squared(inX[POINTS - 1] - cornerX[corners - 1], inY[POINTS - 1] - cornerY[corners - 1]));
        if (cost >= limit) return Float.POSITIVE_INFINITY;

        if (corners == 1) {
            Arrays.fill(wordX, cornerX[0]);
            Arrays.fill(wordY, cornerY[0]);
        } else {
            resample(cornerX, cornerY, corners, wordX, wordY);
        }
        return cost + align((limit - cost) * POINTS / SHAPE_WEIGHT) * SHAPE_WEIGHT / POINTS;
    }

    private void findBoxes() {
        for (int i = 0; i < POINTS; i++) {
            minX[i] = maxX[i] = inX[i];
            minY[i] = maxY[i] = inY[i];
            for (int j = Math.max(0, i - BAND); j <= Math.min(POINTS - 1, i + BAND); j++) {
                minX[i] = Math.min(minX[i], inX[j]);
                maxX[i] = Math.max(maxX[i], inX[j]);
                minY[i] = Math.min(minY[i], inY[j]);
                maxY[i] = Math.max(maxY[i], inY[j]);
            }
        }
    }

    /**
     * Dynamic time warping inside a narrow band.
     * Every point of the word is aligned with something, so its distance to the box is a part of the cost that can't be
     * avoided. Most words are dropped by the sum of these distances, which is much faster than the alignment.
     */
    private float align(final float exactLimit) {
        final float limit = exactLimit * 1.001f; // rounding must not drop a word that fits
        float rest = 0;
        for (int i = POINTS - 1; i >= 0; i--) {
            final float dx = Math.max(0f, Math.max(minX[i] - wordX[i], wordX[i] - maxX[i]));
            final float dy = Math.max(0f, Math.max(minY[i] - wordY[i], wordY[i] - maxY[i]));
            rest += squared(dx, dy);
            if (rest >= limit) return Float.POSITIVE_INFINITY;
            restCost[i] = rest;
        }
        Arrays.fill(previousRow, Float.POSITIVE_INFINITY);
        previousRow[0] = 0;
        for (int i = 0; i < POINTS; i++) {
            Arrays.fill(row, Float.POSITIVE_INFINITY);
            final int from = Math.max(0, i - BAND);
            final int to = Math.min(POINTS - 1, i + BAND);
            float rowBest = Float.POSITIVE_INFINITY;
            for (int j = from; j <= to; j++) {
                final float before = Math.min(previousRow[j], Math.min(previousRow[j + 1], row[j]));
                final float value = before + squared(inX[i] - wordX[j], inY[i] - wordY[j]);
                row[j + 1] = value;
                if (value < rowBest) rowBest = value;
            }
            if (rowBest + restCost[i + BAND + 1] >= limit) return Float.POSITIVE_INFINITY;
            final float[] swap = previousRow;
            previousRow = row;
            row = swap;
        }
        return previousRow[POINTS];
    }

    /** Places {@link #POINTS} points evenly along the line. Returns the length of the line. */
    private static float resample(final float[] x, final float[] y, final int size, final float[] outX, final float[] outY) {
        float length = 0;
        for (int i = 1; i < size; i++) length += distance(x[i] - x[i - 1], y[i] - y[i - 1]);
        final float step = length / (POINTS - 1);
        outX[0] = x[0];
        outY[0] = y[0];
        int segment = 1;
        float segmentStart = 0;
        float segmentLength = distance(x[1] - x[0], y[1] - y[0]);
        for (int i = 1; i < POINTS - 1; i++) {
            final float target = step * i;
            while (segment < size - 1 && segmentStart + segmentLength < target) {
                segmentStart += segmentLength;
                segment++;
                segmentLength = distance(x[segment] - x[segment - 1], y[segment] - y[segment - 1]);
            }
            final float part = segmentLength > 0 ? Math.min(1f, (target - segmentStart) / segmentLength) : 0;
            outX[i] = x[segment - 1] + (x[segment] - x[segment - 1]) * part;
            outY[i] = y[segment - 1] + (y[segment] - y[segment - 1]) * part;
        }
        outX[POINTS - 1] = x[size - 1];
        outY[POINTS - 1] = y[size - 1];
        return length;
    }

    private static float distance(final float dx, final float dy) {
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static float squared(final float dx, final float dy) {
        return dx * dx + dy * dy;
    }
}
