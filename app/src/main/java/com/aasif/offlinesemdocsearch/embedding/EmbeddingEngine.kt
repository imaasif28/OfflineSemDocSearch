package com.aasif.offlinesemdocsearch.embedding

/**
 * Contract for on-device text embedding generators.
 * Implementations must produce L2-normalized dense vectors offline.
 */
interface EmbeddingEngine {
    /** Dimensionality of output embedding vectors. */
    val dimension: Int

    /** True when a hardware/LiteRT `.tflite` model file is actively loaded. */
    val isLiteRtModelLoaded: Boolean

    /** Generates an L2-normalized embedding vector for [text]. */
    suspend fun embed(text: String): FloatArray

    /** Releases native interpreter resources when no longer needed. */
    fun close() {}
}
