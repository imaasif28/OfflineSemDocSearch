package com.aasif.offlinesemdocsearch.embedding

import kotlin.math.sqrt

/**
 * Fast, allocation-conscious vector operations for on-device similarity search.
 */
object VectorMath {

    /**
     * Returns an L2-normalized copy of [vector]. If the norm is zero, returns a zero vector
     * of the same length.
     */
    fun l2Normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vector) {
            sumSq += v * v
        }
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-12f) {
            return FloatArray(vector.size)
        }
        val out = FloatArray(vector.size)
        val invNorm = 1.0f / norm
        for (i in vector.indices) {
            out[i] = vector[i] * invNorm
        }
        return out
    }

    /**
     * Computes the dot product between [a] and [b].
     * When both vectors are L2-normalized, this equals cosine similarity in [-1, 1].
     */
    fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until len) {
            sum += a[i] * b[i]
        }
        return sum
    }

    /**
     * Computes cosine similarity between two unnormalized vectors [a] and [b].
     */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        val len = minOf(a.size, b.size)
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until len) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        val denom = sqrt(normA) * sqrt(normB)
        return if (denom <= 1e-12) 0f else (dot / denom).toFloat()
    }
}
