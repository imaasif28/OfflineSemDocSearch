package com.aasif.offlinesemdocsearch.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aasif.offlinesemdocsearch.OfflineSearchApp
import com.aasif.offlinesemdocsearch.data.local.DocumentEntity
import com.aasif.offlinesemdocsearch.data.repository.SemanticSearchResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: List<SemanticSearchResult> = emptyList(),
    val documents: List<DocumentEntity> = emptyList(),
    val lastLatencyMs: Double? = null,
    val indexedChunkCount: Int = 0,
    val isLiteRtModelLoaded: Boolean = false,
    val isInitializing: Boolean = true
)

class SearchViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as OfflineSearchApp).repository

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureInitialized()
            _uiState.update { it.copy(isInitializing = false) }
        }
        viewModelScope.launch {
            repository.observeDocuments().collect { docs ->
                _uiState.update { it.copy(documents = docs) }
            }
        }
    }

    fun onQueryChanged(query: String) {
        _uiState.update { it.copy(query = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            val response = repository.search(query)
            _uiState.update {
                it.copy(
                    results = response.results,
                    lastLatencyMs = if (query.isBlank()) null else response.latencyMs,
                    indexedChunkCount = response.indexedChunkCount,
                    isLiteRtModelLoaded = response.isLiteRtModelLoaded
                )
            }
        }
    }

    fun addDocument(title: String, content: String, tags: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            repository.indexDocument(title = title, content = content, tags = tags)
            val currentQuery = _uiState.value.query
            if (currentQuery.isNotBlank()) {
                onQueryChanged(currentQuery)
            }
        }
    }

    fun deleteDocument(documentId: String) {
        viewModelScope.launch {
            repository.deleteDocument(documentId)
            val currentQuery = _uiState.value.query
            if (currentQuery.isNotBlank()) {
                onQueryChanged(currentQuery)
            }
        }
    }
}
