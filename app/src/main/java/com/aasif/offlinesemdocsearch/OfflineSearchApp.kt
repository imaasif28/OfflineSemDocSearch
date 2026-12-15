package com.aasif.offlinesemdocsearch

import android.app.Application
import com.aasif.offlinesemdocsearch.data.appsearch.LocalAppSearchManager
import com.aasif.offlinesemdocsearch.data.local.SemanticDatabase
import com.aasif.offlinesemdocsearch.data.repository.SemanticSearchRepository
import com.aasif.offlinesemdocsearch.embedding.LiteRtEmbeddingEngine

class OfflineSearchApp : Application() {

    val database: SemanticDatabase by lazy {
        SemanticDatabase.getInstance(this)
    }

    val appSearchManager: LocalAppSearchManager by lazy {
        LocalAppSearchManager(this)
    }

    val embeddingEngine: LiteRtEmbeddingEngine by lazy {
        LiteRtEmbeddingEngine(this)
    }

    val repository: SemanticSearchRepository by lazy {
        SemanticSearchRepository(
            documentDao = database.documentDao(),
            appSearchIndex = appSearchManager,
            embeddingEngine = embeddingEngine
        )
    }

    override fun onTerminate() {
        super.onTerminate()
        embeddingEngine.close()
        appSearchManager.close()
    }
}
