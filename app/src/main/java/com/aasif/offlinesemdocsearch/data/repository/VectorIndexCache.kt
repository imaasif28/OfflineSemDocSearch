package com.aasif.offlinesemdocsearch.data.repository

import com.aasif.offlinesemdocsearch.data.local.IndexedChunkRecord
import com.aasif.offlinesemdocsearch.embedding.VectorMath

data class VectorMatch(
    val record: IndexedChunkRecord,
    val score: Float
)

/**
 * Lock-free snapshot-based in-memory vector cache hydrated from Room.
 *
 * Performing cosine similarity (dot product over pre-normalized vectors) in memory
 * avoids SQLite disk I/O during search and keeps query latency well under 100 ms.
 */
class VectorIndexCache {

    @Volatile
    private var snapshot: List<IndexedChunkRecord> = emptyList()

    val size: Int
        get() = snapshot.size

    fun replaceAll(records: List<IndexedChunkRecord>) {
        snapshot = records.toList()
    }

    fun upsertDocumentChunks(documentId: String, records: List<IndexedChunkRecord>) {
        val updated = snapshot.filterNot { it.documentId == documentId } + records
        snapshot = updated
    }

    fun removeDocument(documentId: String) {
        snapshot = snapshot.filterNot { it.documentId == documentId }
    }

    fun clear() {
        snapshot = emptyList()
    }

    /**
     * Scores all cached chunks against [queryEmbedding] and returns the top chunk per document
     * sorted by descending similarity score.
     */
    fun searchTopDocuments(queryEmbedding: FloatArray, limit: Int): List<VectorMatch> {
        val current = snapshot
        if (current.isEmpty() || queryEmbedding.isEmpty()) return emptyList()

        val bestPerDoc = HashMap<String, VectorMatch>(current.size / 2 + 1)
        for (record in current) {
            val score = VectorMath.dotProduct(queryEmbedding, record.embedding)
            val existing = bestPerDoc[record.documentId]
            if (existing == null || score > existing.score) {
                bestPerDoc[record.documentId] = VectorMatch(record, score)
            }
        }

        return bestPerDoc.values
            .sortedByDescending { it.score }
            .take(limit)
    }
}
