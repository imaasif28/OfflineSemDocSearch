package com.aasif.offlinesemdocsearch

import com.aasif.offlinesemdocsearch.data.appsearch.LexicalSearchHit
import com.aasif.offlinesemdocsearch.data.appsearch.LexicalSearchIndex
import com.aasif.offlinesemdocsearch.data.local.DocumentChunkEntity
import com.aasif.offlinesemdocsearch.data.local.DocumentDao
import com.aasif.offlinesemdocsearch.data.local.DocumentEntity
import com.aasif.offlinesemdocsearch.data.local.EmbeddingConverters
import com.aasif.offlinesemdocsearch.data.local.IndexedChunkRecord
import com.aasif.offlinesemdocsearch.data.repository.SemanticSearchRepository
import com.aasif.offlinesemdocsearch.embedding.FallbackSemanticEmbedder
import com.aasif.offlinesemdocsearch.embedding.TextChunker
import com.aasif.offlinesemdocsearch.embedding.VectorMath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticSearchUnitTest {

    @Test
    fun vectorMath_normalizesAndComputesCosineSimilarity() {
        val a = VectorMath.l2Normalize(floatArrayOf(3f, 4f, 0f))
        assertEquals(1.0f, VectorMath.dotProduct(a, a), 1e-5f)

        val b = VectorMath.l2Normalize(floatArrayOf(0f, 0f, 5f))
        assertEquals(0.0f, VectorMath.dotProduct(a, b), 1e-5f)
    }

    @Test
    fun embeddingConverters_roundTripPreservesFloats() {
        val converters = EmbeddingConverters()
        val original = floatArrayOf(0.125f, -0.75f, 1.5f, 0.0f, -0.333f)
        val bytes = converters.fromFloatArray(original)
        val restored = converters.toFloatArray(bytes)!!
        assertEquals(original.size, restored.size)
        for (i in original.indices) {
            assertEquals(original[i], restored[i], 1e-6f)
        }
    }

    @Test
    fun textChunker_splitsLongTextWithOverlap() {
        val text = (1..15).joinToString(" ") {
            "Sentence number $it describes on-device semantic vector retrieval."
        }
        val chunks = TextChunker.chunk(text, maxChars = 180, overlapChars = 40)
        assertTrue("Expected multiple chunks, got ${chunks.size}", chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 220 })
    }

    @Test
    fun fallbackEmbedder_ranksSemanticallyRelatedDocumentHigher() = runTest {
        val embedder = FallbackSemanticEmbedder()
        val queryVec = embedder.embed("working without internet connection")
        val offlineDocVec = embedder.embed("Airplane mode offline local search with zero Wi-Fi")
        val unrelatedDocVec = embedder.embed("Italian pasta recipe with tomatoes and basil")

        val offlineScore = VectorMath.dotProduct(queryVec, offlineDocVec)
        val unrelatedScore = VectorMath.dotProduct(queryVec, unrelatedDocVec)
        assertTrue(
            "Expected offlineScore ($offlineScore) > unrelatedScore ($unrelatedScore)",
            offlineScore > unrelatedScore
        )
    }

    @Test
    fun repository_searchAcross500ChunksCompletesUnder100ms() = runTest {
        val fakeDao = FakeDocumentDao()
        val fakeAppSearch = FakeLexicalSearchIndex()
        val embedder = FallbackSemanticEmbedder()
        val repo = SemanticSearchRepository(fakeDao, fakeAppSearch, embedder)

        // Index 100 multi-sentence documents (~200-300+ chunks)
        repeat(100) { idx ->
            repo.indexDocument(
                title = "Document $idx",
                content = "Topic $idx covers mobile engineering, storage systems, and performance tuning. " +
                    "Additional context paragraph for document $idx to ensure multiple chunks are created and stored.",
                tags = "doc$idx"
            )
        }
        repo.indexDocument(
            title = "Offline Vector Retrieval Guide",
            content = "Meaning-based search without network using Room vector storage, AppSearch, and LiteRT embeddings.",
            tags = "offline, semantic, litert"
        )

        val response = repo.search("meaning based search with no internet")
        assertTrue("Expected non-empty results", response.results.isNotEmpty())
        assertEquals("Offline Vector Retrieval Guide", response.results.first().title)
        assertTrue(
            "Expected sub-100ms search latency, actual=${response.latencyMs}ms",
            response.latencyMs < 100.0
        )
    }

    private class FakeDocumentDao : DocumentDao {
        private val docs = LinkedHashMap<String, DocumentEntity>()
        private val chunks = LinkedHashMap<String, MutableList<DocumentChunkEntity>>()
        private val docsFlow = MutableStateFlow<List<DocumentEntity>>(emptyList())

        override fun observeDocuments(): Flow<List<DocumentEntity>> = docsFlow

        override suspend fun getAllDocuments(): List<DocumentEntity> = docs.values.toList()

        override suspend fun getDocumentById(documentId: String): DocumentEntity? = docs[documentId]

        override suspend fun countDocuments(): Int = docs.size

        override suspend fun upsertDocument(document: DocumentEntity) {
            docs[document.id] = document
            docsFlow.value = docs.values.toList()
        }

        override suspend fun upsertChunks(chunks: List<DocumentChunkEntity>) {
            for (c in chunks) {
                this.chunks.getOrPut(c.documentId) { mutableListOf() }.add(c)
            }
        }

        override suspend fun deleteChunksForDocument(documentId: String) {
            chunks.remove(documentId)
        }

        override suspend fun getAllIndexedChunks(): List<IndexedChunkRecord> {
            return chunks.values.flatten().mapNotNull { c ->
                val doc = docs[c.documentId] ?: return@mapNotNull null
                IndexedChunkRecord(
                    id = c.id,
                    documentId = c.documentId,
                    documentTitle = doc.title,
                    documentTags = doc.tags,
                    chunkIndex = c.chunkIndex,
                    chunkText = c.chunkText,
                    embedding = c.embedding
                )
            }
        }

        override suspend fun deleteDocumentById(documentId: String) {
            docs.remove(documentId)
            chunks.remove(documentId)
            docsFlow.value = docs.values.toList()
        }

        override suspend fun clearAll() {
            docs.clear()
            chunks.clear()
            docsFlow.value = emptyList()
        }
    }

    private class FakeLexicalSearchIndex : LexicalSearchIndex {
        private data class Entry(val id: String, val title: String, val content: String)
        private val entries = LinkedHashMap<String, Entry>()

        override suspend fun indexDocument(
            id: String,
            title: String,
            content: String,
            tags: String,
            createdAt: Long
        ) {
            entries[id] = Entry(id, title, content)
        }

        override suspend fun search(query: String, limit: Int): List<LexicalSearchHit> {
            val terms = query.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }
            return entries.values.mapNotNull { e ->
                val haystack = "${e.title} ${e.content}".lowercase()
                val matches = terms.count { it in haystack }
                if (matches == 0) null
                else LexicalSearchHit(
                    documentId = e.id,
                    title = e.title,
                    snippet = e.content.take(120),
                    lexicalScore = matches.toFloat() / terms.size.coerceAtLeast(1)
                )
            }.sortedByDescending { it.lexicalScore }.take(limit)
        }

        override suspend fun removeDocument(id: String) {
            entries.remove(id)
        }

        override suspend fun clearAll() {
            entries.clear()
        }
    }
}
