package com.aasif.offlinesemdocsearch.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [DocumentEntity::class, DocumentChunkEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(EmbeddingConverters::class)
abstract class SemanticDatabase : RoomDatabase() {

    abstract fun documentDao(): DocumentDao

    companion object {
        @Volatile
        private var instance: SemanticDatabase? = null

        fun getInstance(context: Context): SemanticDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SemanticDatabase::class.java,
                    "offline_semantic_docs.db"
                ).build().also { instance = it }
            }
        }
    }
}
