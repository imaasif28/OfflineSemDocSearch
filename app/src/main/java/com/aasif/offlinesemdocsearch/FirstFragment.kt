package com.aasif.offlinesemdocsearch

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.aasif.offlinesemdocsearch.databinding.FragmentFirstBinding
import com.aasif.offlinesemdocsearch.ui.SearchResultAdapter
import com.aasif.offlinesemdocsearch.ui.SearchViewModel
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Primary offline semantic search screen backed by Room, AndroidX AppSearch, and LiteRT.
 */
class FirstFragment : Fragment() {

    private var _binding: FragmentFirstBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SearchViewModel by activityViewModels()
    private val adapter = SearchResultAdapter()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFirstBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.recyclerResults.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerResults.adapter = adapter

        binding.editSearchQuery.doAfterTextChanged { editable ->
            viewModel.onQueryChanged(editable?.toString().orEmpty())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    adapter.submitList(state.results)

                    val engineLabel = if (state.isLiteRtModelLoaded) {
                        "LiteRT"
                    } else {
                        "LiteRT-Fallback"
                    }
                    binding.textStatus.text = when {
                        state.isInitializing -> "Indexing offline corpus…"
                        state.lastLatencyMs != null -> String.format(
                            Locale.US,
                            "%d results in %.1f ms • %d docs • %d chunks (%s)",
                            state.results.size,
                            state.lastLatencyMs,
                            state.documents.size,
                            state.indexedChunkCount,
                            engineLabel
                        )
                        else -> "${state.documents.size} offline documents indexed • Ready ($engineLabel)"
                    }

                    val showEmpty = !state.isInitializing && state.results.isEmpty()
                    binding.textEmptyState.isVisible = showEmpty
                    binding.textEmptyState.text = if (state.query.isBlank()) {
                        getString(R.string.search_empty_prompt)
                    } else {
                        "No semantic matches found for \"${state.query}\"."
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
