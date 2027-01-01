// SPDX-License-Identifier: GPL-3.0-only AND MIT
// After SwipeNeuralDecoder of KeyTrace, https://github.com/philara/KeyTrace (ff7d6cc7), Copyright (c) 2026 Parth Parekh.
package org.oscar.kb.swipe

import org.oscar.kb.swipe.keytrace.SwipeBeam
import org.oscar.kb.swipe.keytrace.SwipeNet

/** A word that a swipe could mean. Scores can only be compared within one swipe. */
class Candidate(val word: String, val score: Float)

/** Reads words from swipes over the letters a to z. The network also uses the time, so it can tell "to" from "too". */
class NeuralDecoder(private val net: SwipeNet) {
    private val trace = FloatArray(SwipeNet.T_IN * 2)
    private var evenX = FloatArray(0)
    private var evenY = FloatArray(0)
    private val words = arrayOfNulls<String>(MAX_RESULTS)
    private val scores = FloatArray(MAX_RESULTS)

    /**
     * @param centres from [SwipeKeys.latinCentres]
     * @param box from [SwipeKeys.latinBox]
     * @param times in milliseconds
     * @return best first
     */
    @Synchronized
    fun decode(xs: IntArray, ys: IntArray, times: IntArray, size: Int, centres: FloatArray, box: FloatArray, beams: List<SwipeBeam>): List<Candidate> {
        if (!resample(xs, ys, times, size, box)) return emptyList()
        val keyX = FloatArray(SwipeNet.ALPHABET) { centres[2 * it] }
        val keyY = FloatArray(SwipeNet.ALPHABET) { centres[2 * it + 1] }
        net.forward(trace, SwipeNet.basisFor(keyX, keyY))
        val best = LinkedHashMap<String, Float>()
        for (beam in beams) {
            for (i in 0 until beam.search(net.emissions, BEAM_WIDTH, words, scores))
                best.merge(words[i]!!, scores[i], ::maxOf)
        }
        return best.map { Candidate(it.key, it.value) }.sortedByDescending { it.score }.take(MAX_RESULTS)
    }

    /**
     * Fills [trace] with points at even steps of time, by way of 60 points per second. The network learned from traces
     * made exactly like this, any difference makes it worse without an error.
     */
    private fun resample(xs: IntArray, ys: IntArray, times: IntArray, size: Int, box: FloatArray): Boolean {
        if (size < 2) return false
        val duration = times[size - 1] - times[0]
        if (duration <= 0) return false
        val count = (duration / 1000.0 * POINTS_PER_SECOND).toInt().coerceAtMost(MAX_POINTS) + 1
        val even = count.coerceAtLeast(2)
        if (evenX.size < even) {
            evenX = FloatArray(even)
            evenY = FloatArray(even)
        }
        var i = 0
        for (point in 0 until even) {
            val time = duration.toFloat() * point / (even - 1)
            while (i < size - 2 && times[i + 1] - times[0] <= time) i++
            val from = (times[i] - times[0]).toFloat()
            val to = (times[i + 1] - times[0]).toFloat()
            val part = if (to > from) ((time - from) / (to - from)).coerceIn(0f, 1f) else 1f
            evenX[point] = xs[i] + (xs[i + 1] - xs[i]) * part
            evenY[point] = ys[i] + (ys[i + 1] - ys[i]) * part
        }
        for (point in 0 until SwipeNet.T_IN) {
            val position = (even - 1).toFloat() * point / (SwipeNet.T_IN - 1)
            val before = position.toInt().coerceAtMost(even - 2)
            val part = position - before
            val x = evenX[before] + (evenX[before + 1] - evenX[before]) * part
            val y = evenY[before] + (evenY[before + 1] - evenY[before]) * part
            trace[point * 2] = (x - box[0]) / box[2]
            trace[point * 2 + 1] = (y - box[1]) / box[3]
        }
        return true
    }

    private companion object {
        const val POINTS_PER_SECOND = 60.0
        const val MAX_POINTS = 60 * 60
        const val BEAM_WIDTH = 50
        const val MAX_RESULTS = 8
    }
}
