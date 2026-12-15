package com.aasif.offlinesemdocsearch.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.aasif.offlinesemdocsearch.data.repository.SemanticSearchResult
import com.aasif.offlinesemdocsearch.databinding.ItemSearchResultBinding
import java.util.Locale

class SearchResultAdapter :
    ListAdapter<SemanticSearchResult, SearchResultAdapter.ResultViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ResultViewHolder {
        val binding = ItemSearchResultBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ResultViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ResultViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class ResultViewHolder(
        private val binding: ItemSearchResultBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: SemanticSearchResult) {
            binding.textTitle.text = item.title
            binding.textSnippet.text = item.snippet
            binding.textScore.text = String.format(
                Locale.US,
                "Match %.0f%%  •  Semantic %.2f  |  AppSearch %.2f",
                item.combinedScore * 100f,
                item.semanticScore,
                item.lexicalScore
            )
            binding.textTags.text = item.tags.ifBlank { "offline-doc" }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<SemanticSearchResult>() {
        override fun areItemsTheSame(
            oldItem: SemanticSearchResult,
            newItem: SemanticSearchResult
        ): Boolean = oldItem.documentId == newItem.documentId

        override fun areContentsTheSame(
            oldItem: SemanticSearchResult,
            newItem: SemanticSearchResult
        ): Boolean = oldItem == newItem
    }
}
