package com.aasif.offlinesemdocsearch.embedding

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Deterministic, sub-millisecond on-device semantic feature-hashing embedder.
 *
 * Used automatically when no `.tflite` model asset is bundled (or in pure JVM unit tests),
 * combining normalized word tokens, character 3-grams, and lightweight concept-cluster
 * expansion so meaning-based queries (e.g. "no internet" <-> "offline", "meaning" <-> "semantic")
 * produce high cosine similarity without network access.
 */
class FallbackSemanticEmbedder(
    override val dimension: Int = DEFAULT_DIMENSION
) : EmbeddingEngine {

    override val isLiteRtModelLoaded: Boolean = false

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.Default) {
        embedSync(text)
    }

    fun embedSync(text: String): FloatArray {
        val vector = FloatArray(dimension)
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return vector

        for (token in tokens) {
            projectFeature(vector, "w:$token", weight = 1.6f)

            // Character 3-grams for morphological & typo resilience
            if (token.length >= 3) {
                for (i in 0..token.length - 3) {
                    projectFeature(vector, "g:${token.substring(i, i + 3)}", weight = 0.45f)
                }
            }

            // Concept cluster expansion for meaning-based matching
            CONCEPT_CLUSTERS[token]?.let { clusterId ->
                projectFeature(vector, "c:$clusterId", weight = 2.2f)
            }
        }

        // Bigram features to capture short phrases
        for (i in 0 until tokens.size - 1) {
            projectFeature(vector, "b:${tokens[i]}_${tokens[i + 1]}", weight = 1.1f)
        }

        return VectorMath.l2Normalize(vector)
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase(Locale.ROOT)
            .split(NON_ALNUM_REGEX)
            .filter { it.length >= 2 && it !in STOP_WORDS }
    }

    private fun projectFeature(vector: FloatArray, feature: String, weight: Float) {
        val h1 = fnv1a32(feature)
        val index = (h1 ushr 1) % dimension
        val sign = if ((h1 and 1) == 0) 1f else -1f
        vector[index] += sign * weight

        // Second hash projection reduces collisions (count-sketch style)
        val h2 = fnv1a32("2#$feature")
        val index2 = (h2 ushr 1) % dimension
        val sign2 = if ((h2 and 1) == 0) 1f else -1f
        vector[index2] += sign2 * (weight * 0.5f)
    }

    private fun fnv1a32(input: String): Int {
        var hash = -0x7ee3623b // 2166136261
        for (ch in input) {
            hash = hash xor ch.code
            hash *= 0x01000193 // 16777619
        }
        return hash
    }

    companion object {
        const val DEFAULT_DIMENSION = 128
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

        private val STOP_WORDS = setOf(
            "the", "and", "for", "with", "that", "this", "from", "are", "was", "were",
            "into", "your", "have", "has", "had", "not", "but", "can", "will", "all",
            "use", "using", "used", "how", "what", "when", "where", "which", "who"
        )

        private val CONCEPT_CLUSTERS: Map<String, String> = buildMap {
            fun addCluster(id: String, vararg words: String) {
                for (w in words) put(w, id)
            }
            addCluster("offline", "offline", "local", "ondevice", "device", "internet", "network", "connectivity", "airgapped", "wifi", "airplane")
            addCluster("semantic", "semantic", "meaning", "conceptual", "context", "intent", "synonym", "relevance", "similarity")
            addCluster("search", "search", "retrieval", "retrieve", "query", "find", "lookup", "ranking", "rank", "match", "appsearch")
            addCluster("vector", "vector", "vectors", "embedding", "embeddings", "cosine", "dot", "dense", "index", "indexing")
            addCluster("storage", "room", "sqlite", "database", "persist", "persistence", "store", "storage", "cache", "chunk", "chunks")
            addCluster("ml", "litert", "tflite", "tensorflow", "model", "inference", "neural", "transformer", "encoder", "ai")
            addCluster("performance", "fast", "latency", "millisecond", "milliseconds", "speed", "instant", "realtime", "sub100")
            addCluster("privacy", "privacy", "private", "secure", "security", "encrypted", "confidential", "cloud", "upload")
            addCluster("document", "document", "documents", "doc", "docs", "note", "notes", "pdf", "text", "article", "markdown")
        }
    }
}
