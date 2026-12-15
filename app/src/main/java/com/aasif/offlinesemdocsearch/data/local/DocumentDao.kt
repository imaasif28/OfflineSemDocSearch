package com.aasif.offlinesemdocsearch.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * Projection combining chunk vector data with its parent document title for fast in-memory
 * index hydration.
 */
data class IndexedChunkRecord(
    val id: String,
    val documentId: String,
    val documentTitle: String,
    val documentTags: String,
    val chunkIndex: Int,
    val chunkText: String,
    val embedding: FloatArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IndexedChunkRecord) return false
        return id == other.id &&
            documentId == other.documentId &&
            chunkIndex == other.chunkIndex &&
            embedding.contentEquals(other.embedding)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + documentId.hashCode()
        result = 31 * result + chunkIndex
        result = 31 * result + embedding.contentHashCode()
        return result
    }
}

@Dao
interface DocumentDao {

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    suspend fun getAllDocuments(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id = :documentId LIMIT 1")
    suspend fun getDocumentById(documentId: String): DocumentEntity?

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun countDocuments(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: DocumentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChunks(chunks: List<DocumentChunkEntity>)

    @Query("DELETE FROM document_chunks WHERE documentId = :documentId")
    suspend fun deleteChunksForDocument(documentId: String)

    @Transaction
    suspend fun replaceDocumentWithChunks(
        document: DocumentEntity,
        chunks: List<DocumentChunkEntity>
    ) {
        upsertDocument(document)
        deleteChunksForDocument(document.id)
        if (chunks.isNotEmpty()) {
            upsertChunks(chunks)
        }
    }

    @Query(
        """
        SELECT c.id, c.documentId, d.title AS documentTitle, d.tags AS documentTags,
               c.chunkIndex, c.chunkText, c.embedding
        FROM document_chunks c
        INNER JOIN documents d ON c.documentId = d.id
        ORDER BY c.documentId, c.chunkIndex
        """
    )
    suspend fun getAllIndexedChunks(): List<IndexedChunkRecord>

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun deleteDocumentById(documentId: String)

    @Query("DELETE FROM documents")
    suspend fun clearAll()
}
