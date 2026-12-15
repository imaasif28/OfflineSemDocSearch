package com.aasif.offlinesemdocsearch.data.appsearch

import android.content.Context
import androidx.appsearch.app.AppSearchSession
import androidx.appsearch.app.PutDocumentsRequest
import androidx.appsearch.app.RemoveByDocumentIdRequest
import androidx.appsearch.app.SearchSpec
import androidx.appsearch.app.SetSchemaRequest
import androidx.appsearch.localstorage.LocalStorage
import androidx.concurrent.futures.await
import java.util.concurrent.Executors
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LexicalSearchHit(
    val documentId: String,
    val title: String,
    val snippet: String?,
    val lexicalScore: Float
)

interface LexicalSearchIndex {
    suspend fun indexDocument(
        id: String,
        title: String,
        content: String,
        tags: String,
        createdAt: Long
    )

    suspend fun search(query: String, limit: Int = 20): List<LexicalSearchHit>

    suspend fun removeDocument(id: String)

    suspend fun clearAll()

    fun close() {}
}

/**
 * Local on-device AndroidX AppSearch session manager for zero-network full-text indexing
 * and snippet extraction.
 */
class LocalAppSearchManager(
    context: Context,
    private val databaseName: String = DEFAULT_DB_NAME
) : LexicalSearchIndex {

    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val sessionMutex = Mutex()
    private var session: AppSearchSession? = null

    private suspend fun getOrCreateSession(): AppSearchSession = sessionMutex.withLock {
        session?.let { return it }
        val newSession = LocalStorage.createSearchSessionAsync(
            LocalStorage.SearchContext.Builder(appContext, databaseName)
                .build()
        ).await()

        val setSchemaRequest = SetSchemaRequest.Builder()
            .addDocumentClasses(AppSearchDocument::class.java)
            .build()
        newSession.setSchemaAsync(setSchemaRequest).await()

        session = newSession
        newSession
    }

    override suspend fun indexDocument(
        id: String,
        title: String,
        content: String,
        tags: String,
        createdAt: Long
    ) {
        val activeSession = getOrCreateSession()
        val doc = AppSearchDocument(
            namespace = NAMESPACE,
            id = id,
            creationTimestampMillis = createdAt,
            title = title,
            content = content,
            tags = tags
        )
        val request = PutDocumentsRequest.Builder()
            .addDocuments(doc)
            .build()
        activeSession.putAsync(request).await()
    }

    override suspend fun search(query: String, limit: Int): List<LexicalSearchHit> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val activeSession = getOrCreateSession()
        val searchSpec = SearchSpec.Builder()
            .addFilterNamespaces(NAMESPACE)
            .setTermMatch(SearchSpec.TERM_MATCH_PREFIX)
            .setRankingStrategy(SearchSpec.RANKING_STRATEGY_RELEVANCE_SCORE)
            .setResultCountPerPage(limit)
            .setSnippetCount(2)
            .setSnippetCountPerProperty(2)
            .setMaxSnippetSize(160)
            .build()

        val searchResults = activeSession.search(trimmed, searchSpec)
        val page = searchResults.nextPageAsync.await()
        searchResults.close()

        val maxRank = page.size.coerceAtLeast(1)
        return page.mapIndexedNotNull { idx, result ->
            val genericDoc = result.genericDocument
            val docId = genericDoc.id
            val title = genericDoc.getPropertyString("title") ?: return@mapIndexedNotNull null
            val snippet = result.matchInfos.firstOrNull()?.snippet?.toString()
            // Normalize rank-based lexical score into (0, 1]
            val normalizedScore = (maxRank - idx).toFloat() / maxRank.toFloat()
            LexicalSearchHit(
                documentId = docId,
                title = title,
                snippet = snippet,
                lexicalScore = normalizedScore
            )
        }
    }

    override suspend fun removeDocument(id: String) {
        val activeSession = getOrCreateSession()
        val request = RemoveByDocumentIdRequest.Builder(NAMESPACE)
            .addIds(id)
            .build()
        activeSession.removeAsync(request).await()
    }

    override suspend fun clearAll() {
        val activeSession = getOrCreateSession()
        val clearSpec = SearchSpec.Builder()
            .addFilterNamespaces(NAMESPACE)
            .build()
        activeSession.removeAsync("", clearSpec).await()
    }

    override fun close() {
        session?.close()
        session = null
        executor.shutdown()
    }

    companion object {
        const val DEFAULT_DB_NAME = "offline_semantic_appsearch"
        const val NAMESPACE = "documents"
    }
}
