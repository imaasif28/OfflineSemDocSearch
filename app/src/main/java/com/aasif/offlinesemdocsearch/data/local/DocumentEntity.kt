package com.aasif.offlinesemdocsearch.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Persisted document metadata and full text stored locally in Room.
 */
@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String,
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
