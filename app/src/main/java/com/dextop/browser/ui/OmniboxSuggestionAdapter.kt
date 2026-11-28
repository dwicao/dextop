package com.dextop.browser.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.R
import com.dextop.browser.data.OmniboxSuggestion
import com.dextop.browser.data.SuggestionSource
import com.dextop.browser.databinding.ItemOmniboxSuggestionBinding

class OmniboxSuggestionAdapter(
    private val onSelect: (OmniboxSuggestion) -> Unit
) : RecyclerView.Adapter<OmniboxSuggestionAdapter.SuggestionViewHolder>() {

    private var items: List<OmniboxSuggestion> = emptyList()
    private var selectedIndex: Int = -1

    fun submit(newItems: List<OmniboxSuggestion>) {
        items = newItems
        selectedIndex = -1
        notifyDataSetChanged()
    }

    fun moveSelection(delta: Int): OmniboxSuggestion? {
        if (items.isEmpty()) return null
        selectedIndex = when {
            selectedIndex < 0 -> if (delta >= 0) 0 else items.lastIndex
            else -> (selectedIndex + delta).coerceIn(0, items.lastIndex)
        }
        notifyDataSetChanged()
        return items[selectedIndex]
    }

    fun currentSelected(): OmniboxSuggestion? =
        items.getOrNull(selectedIndex)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SuggestionViewHolder {
        val binding = ItemOmniboxSuggestionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SuggestionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SuggestionViewHolder, position: Int) {
        holder.bind(items[position], position == selectedIndex)
    }

    override fun getItemCount(): Int = items.size

    inner class SuggestionViewHolder(private val binding: ItemOmniboxSuggestionBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: OmniboxSuggestion, isHighlighted: Boolean) {
            val ctx = binding.root.context
            binding.tvSuggestionTitle.text = item.title
            binding.tvSuggestionUrl.text = item.url

            val (iconRes, badgeText) = when (item.source) {
                SuggestionSource.BOOKMARK -> R.drawable.ic_star_filled to "Bookmark"
                SuggestionSource.OPEN_TAB -> R.drawable.ic_open_in_new to "Open Tab"
                SuggestionSource.HISTORY -> R.drawable.ic_globe to "History"
            }
            binding.ivSuggestionIcon.setImageResource(iconRes)
            binding.tvSuggestionBadge.text = badgeText

            if (isHighlighted) {
                binding.suggestionRowRoot.setBackgroundColor(
                    ContextCompat.getColor(ctx, R.color.dextop_accent_soft)
                )
            } else {
                val outValue = android.util.TypedValue()
                ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                binding.suggestionRowRoot.setBackgroundResource(outValue.resourceId)
            }

            binding.suggestionRowRoot.setOnClickListener { onSelect(item) }
        }
    }
}
