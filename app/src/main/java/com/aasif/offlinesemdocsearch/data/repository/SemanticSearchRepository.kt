package com.aasif.offlinesemdocsearch.data.repository

import com.aasif.offlinesemdocsearch.data.appsearch.LexicalSearchHit
import com.aasif.offlinesemdocsearch.data.appsearch.LexicalSearchIndex
import com.aasif.offlinesemdocsearch.data.local.DocumentChunkEntity
import com.aasif.offlinesemdocsearch.data.local.DocumentDao
import com.aasif.offlinesemdocsearch.data.local.DocumentEntity
import com.aasif.offlinesemdocsearch.data.local.IndexedChunkRecord
import com.aasif.offlinesemdocsearch.embedding.EmbeddingEngine
import com.aasif.offlinesemdocsearch.embedding.TextChunker
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class SemanticSearchResult(
    val documentId: String,
    val title: String,
    val snippet: String,
    val tags: String,
    val semanticScore: Float,
    val lexicalScore: Float,
    val combinedScore: Float
)

data class SearchResponse(
    val query: String,
    val results: List<SemanticSearchResult>,
    val latencyMs: Double,
    val indexedChunkCount: Int,
    val isLiteRtModelLoaded: Boolean
)

/**
 * Coordinates on-device vector indexing (LiteRT + Room + in-memory cache) and
 * full-text retrieval (AndroidX AppSearch) for sub-100 ms offline semantic search.
 */
class SemanticSearchRepository(
    private val documentDao: DocumentDao,
    private val appSearchIndex: LexicalSearchIndex,
    private val embeddingEngine: EmbeddingEngine,
    private val vectorCache: VectorIndexCache = VectorIndexCache()
) {

    @Volatile
    private var isCacheHydrated = false

    fun observeDocuments(): Flow<List<DocumentEntity>> = documentDao.observeDocuments()

    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        if (!isCacheHydrated) {
            hydrateCache()
        }
        if (documentDao.countDocuments() == 0) {
            seedDefaultCorpus()
        }
    }

    suspend fun hydrateCache() = withContext(Dispatchers.IO) {
        val records = documentDao.getAllIndexedChunks()
        vectorCache.replaceAll(records)
        isCacheHydrated = true
    }

    suspend fun indexDocument(
        title: String,
        content: String,
        tags: String = "",
        documentId: String = UUID.randomUUID().toString()
    ): DocumentEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val doc = DocumentEntity(
            id = documentId,
            title = title.trim(),
            content = content.trim(),
            tags = tags.trim(),
            createdAt = now,
            updatedAt = now
        )

        val rawChunks = TextChunker.chunk("${doc.title}. ${doc.content}")
        val chunkEntities = rawChunks.mapIndexed { index, chunkText ->
            val embedding = embeddingEngine.embed(chunkText)
            DocumentChunkEntity(
                id = "${doc.id}_chunk_$index",
                documentId = doc.id,
                chunkIndex = index,
                chunkText = chunkText,
                embedding = embedding,
                dimension = embedding.size,
                createdAt = now
            )
        }

        documentDao.replaceDocumentWithChunks(doc, chunkEntities)
        vectorCache.upsertDocumentChunks(
            doc.id,
            chunkEntities.map { chunk ->
                IndexedChunkRecord(
                    id = chunk.id,
                    documentId = doc.id,
                    documentTitle = doc.title,
                    documentTags = doc.tags,
                    chunkIndex = chunk.chunkIndex,
                    chunkText = chunk.chunkText,
                    embedding = chunk.embedding
                )
            }
        )
        isCacheHydrated = true

        appSearchIndex.indexDocument(
            id = doc.id,
            title = doc.title,
            content = doc.content,
            tags = doc.tags,
            createdAt = now
        )

        doc
    }

    suspend fun deleteDocument(documentId: String) = withContext(Dispatchers.IO) {
        documentDao.deleteDocumentById(documentId)
        vectorCache.removeDocument(documentId)
        appSearchIndex.removeDocument(documentId)
    }

    /**
     * Performs hybrid semantic + lexical search completely offline.
     * Typically completes in < 15 ms using the in-memory vector cache + AppSearch.
     */
    suspend fun search(query: String, limit: Int = 10): SearchResponse {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return SearchResponse(
                query = query,
                results = emptyList(),
                latencyMs = 0.0,
                indexedChunkCount = vectorCache.size,
                isLiteRtModelLoaded = embeddingEngine.isLiteRtModelLoaded
            )
        }

        if (!isCacheHydrated) {
            hydrateCache()
        }

        val startNanos = System.nanoTime()

        val (vectorMatches, lexicalHits) = coroutineScope {
            val vectorDeferred = async(Dispatchers.Default) {
                val queryEmbedding = embeddingEngine.embed(trimmed)
                vectorCache.searchTopDocuments(queryEmbedding, limit = limit * 2)
            }
            val lexicalDeferred = async(Dispatchers.IO) {
                runCatching { appSearchIndex.search(trimmed, limit = limit * 2) }
                    .getOrDefault(emptyList())
            }
            vectorDeferred.await() to lexicalDeferred.await()
        }

        val lexicalByDoc = lexicalHits.associateBy { it.documentId }
        val vectorByDoc = vectorMatches.associateBy { it.record.documentId }
        val candidateIds = (vectorByDoc.keys + lexicalByDoc.keys).distinct()

        val fusedResults = candidateIds.mapNotNull { docId ->
            val vecMatch = vectorByDoc[docId]
            val lexHit: LexicalSearchHit? = lexicalByDoc[docId]

            val title = vecMatch?.record?.documentTitle ?: lexHit?.title ?: return@mapNotNull null
            val snippet = lexHit?.snippet?.takeIf { it.isNotBlank() }
                ?: vecMatch?.record?.chunkText
                ?: ""
            val tags = vecMatch?.record?.documentTags ?: ""

            val semanticScore = (vecMatch?.score ?: 0f).coerceIn(0f, 1f)
            val lexicalScore = (lexHit?.lexicalScore ?: 0f).coerceIn(0f, 1f)
            val combined = (SEMANTIC_WEIGHT * semanticScore) + (LEXICAL_WEIGHT * lexicalScore)

            if (combined < MIN_SCORE_THRESHOLD) return@mapNotNull null

            SemanticSearchResult(
                documentId = docId,
                title = title,
                snippet = snippet,
                tags = tags,
                semanticScore = semanticScore,
                lexicalScore = lexicalScore,
                combinedScore = combined
            )
        }.sortedByDescending { it.combinedScore }
            .take(limit)

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0

        return SearchResponse(
            query = trimmed,
            results = fusedResults,
            latencyMs = elapsedMs,
            indexedChunkCount = vectorCache.size,
            isLiteRtModelLoaded = embeddingEngine.isLiteRtModelLoaded
        )
    }

    private suspend fun seedDefaultCorpus() {
        DEFAULT_CORPUS.forEach { (id, title, content, tags) ->
            indexDocument(title = title, content = content, tags = tags, documentId = id)
        }
    }

    companion object {
        private const val SEMANTIC_WEIGHT = 0.78f
        private const val LEXICAL_WEIGHT = 0.22f
        private const val MIN_SCORE_THRESHOLD = 0.05f

        private data class SeedDoc(
            val id: String,
            val title: String,
            val content: String,
            val tags: String
        )

        private val DEFAULT_CORPUS = listOf(
            SeedDoc(
                id = "seed_offline_vectors",
                title = "On-Device Vector Indexing Architecture",
                content = "Store document chunks and L2-normalized dense embeddings locally in Room SQLite. " +
                    "Hydrate an in-memory vector cache on startup so cosine similarity dot products execute in under 10 milliseconds without any network dependency.",
                tags = "room, vectors, offline, architecture"
            ),
            SeedDoc(
                id = "seed_appsearch_hybrid",
                title = "AndroidX AppSearch Local Retrieval",
                content = "AndroidX AppSearch provides an inverted full-text index on device with prefix matching and highlighted snippets. " +
                    "Combining AppSearch lexical scores with LiteRT semantic similarity improves precision for exact identifiers and conceptual queries alike.",
                tags = "appsearch, lexical, snippets, retrieval"
            ),
            SeedDoc(
                id = "seed_litert_embeddings",
                title = "LiteRT Text Embedding Inference",
                content = "LiteRT runs quantized neural embedding models directly on mobile CPU or NPU hardware. " +
                    "Zero-copy memory mapping via FileChannel keeps model startup fast and protects user privacy because private documents never leave the phone.",
                tags = "litert, embeddings, privacy, inference"
            ),
            SeedDoc(
                id = "seed_flight_notes",
                title = "Airplane Mode Field Research Notes",
                content = "When working in remote areas without Wi-Fi or cellular connectivity, researchers need instant conceptual lookup across manuals, PDFs, and field logs. " +
                    "Sub-100 ms local search ensures responsive workflows even in strict airgapped environments.",
                tags = "offline, connectivity, latency, field-notes"
            ),
            SeedDoc(
                id = "seed_encryption_privacy",
                title = "Private Knowledge Base Security",
                content = "Sensitive legal, medical, and personal notes should remain encrypted on local storage rather than uploaded to cloud vector databases. " +
                    "Local semantic indexing eliminates cloud API costs and third-party data exposure.",
                tags = "privacy, security, local-storage"
            )
        )
    }
}
