package com.aasif.offlinesemdocsearch.data.appsearch

import androidx.appsearch.annotation.Document
import androidx.appsearch.app.AppSearchSchema

/**
 * AndroidX AppSearch schema entity for fast local full-text indexing and snippet extraction.
 */
@Document
data class AppSearchDocument(
    @Document.Namespace
    val namespace: String,

    @Document.Id
    val id: String,

    @Document.CreationTimestampMillis
    val creationTimestampMillis: Long,

    @Document.StringProperty(
        indexingType = AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES,
        tokenizerType = AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN
    )
    val title: String,

    @Document.StringProperty(
        indexingType = AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES,
        tokenizerType = AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN
    )
    val content: String,

    @Document.StringProperty(
        indexingType = AppSearchSchema.StringPropertyConfig.INDEXING_TYPE_PREFIXES,
        tokenizerType = AppSearchSchema.StringPropertyConfig.TOKENIZER_TYPE_PLAIN
    )
    val tags: String = ""
)
