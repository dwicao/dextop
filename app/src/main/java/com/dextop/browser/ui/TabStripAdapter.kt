package com.dextop.browser.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.R
import com.dextop.browser.databinding.ItemTabBinding
import com.dextop.browser.tabs.BrowserTab

class TabStripAdapter(
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit
) : ListAdapter<TabStripAdapter.TabUiItem, TabStripAdapter.TabViewHolder>(DIFF_CALLBACK) {

    data class TabUiItem(
        val id: String,
        val title: String,
        val favicon: Bitmap?,
        val isPrivate: Boolean,
        val isActive: Boolean,
        val isLoading: Boolean
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabViewHolder {
        val binding = ItemTabBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TabViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TabViewHolder(private val binding: ItemTabBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: TabUiItem) {
            val ctx = binding.root.context
            binding.tvTabTitle.text = item.title
            binding.ivTabIcon.imageTintList = null
            if (item.favicon != null) {
                binding.ivTabIcon.setImageBitmap(item.favicon)
            } else {
                binding.ivTabIcon.setImageResource(
                    if (item.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe
                )
            }

            when {
                item.isActive && item.isPrivate -> {
                    binding.tabItemRoot.setBackgroundColor(
                        ContextCompat.getColor(ctx, R.color.dextop_tab_private)
                    )
                }
                item.isActive -> {
                    binding.tabItemRoot.setBackgroundResource(R.drawable.bg_tab_active)
                }
                else -> {
                    binding.tabItemRoot.setBackgroundResource(R.drawable.bg_tab_inactive)
                }
            }

            binding.tvTabTitle.alpha = if (item.isActive) 1.0f else 0.78f
            binding.btnCloseTab.alpha = if (item.isActive) 1.0f else 0.7f

            binding.tabItemRoot.setOnClickListener { onSelectTab(item.id) }
            binding.btnCloseTab.setOnClickListener { onCloseTab(item.id) }

            // Desktop mouse middle-click closes tab
            binding.tabItemRoot.setOnGenericMotionListener { _, event ->
                if (event.action == MotionEvent.ACTION_BUTTON_PRESS &&
                    event.isButtonPressed(MotionEvent.BUTTON_TERTIARY)
                ) {
                    onCloseTab(item.id)
                    true
                } else {
                    false
                }
            }
        }
    }

    companion object {
        fun fromTabs(tabs: List<BrowserTab>, activeTabId: String?): List<TabUiItem> =
            tabs.map {
                TabUiItem(
                    id = it.id,
                    title = it.title,
                    favicon = it.favicon,
                    isPrivate = it.isPrivate,
                    isActive = it.id == activeTabId,
                    isLoading = it.isLoading
                )
            }

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<TabUiItem>() {
            override fun areItemsTheSame(oldItem: TabUiItem, newItem: TabUiItem): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: TabUiItem, newItem: TabUiItem): Boolean =
                oldItem == newItem
        }
    }
}
