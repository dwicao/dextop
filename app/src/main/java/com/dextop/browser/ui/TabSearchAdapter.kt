package com.dextop.browser.ui

import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.R
import com.dextop.browser.databinding.ItemTabSearchRowBinding
import com.dextop.browser.tabs.BrowserTab

class TabSearchAdapter(
    private var items: List<BrowserTab>,
    private var activeTabId: String?,
    private val onSelectTab: (BrowserTab) -> Unit,
    private val onTogglePin: (BrowserTab) -> Unit,
    private val onCloseTab: (BrowserTab) -> Unit,
    private val onContextMenu: (BrowserTab, View) -> Unit
) : RecyclerView.Adapter<TabSearchAdapter.SearchTabViewHolder>() {

    fun update(newItems: List<BrowserTab>, newActiveTabId: String?) {
        items = newItems
        activeTabId = newActiveTabId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SearchTabViewHolder {
        val binding = ItemTabSearchRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return SearchTabViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SearchTabViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class SearchTabViewHolder(private val binding: ItemTabSearchRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(tab: BrowserTab) {
            val ctx = binding.root.context
            val isActive = tab.id == activeTabId

            binding.tvSearchTabTitle.text = if (isActive) "• ${tab.title}" else tab.title
            binding.tvSearchTabUrl.text = tab.url.ifBlank { "about:blank" }
            binding.tvSearchTabTitle.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (isActive) R.color.dextop_accent else R.color.dextop_text_primary
                )
            )

            binding.ivSearchTabFavicon.imageTintList = null
            if (tab.favicon != null) {
                binding.ivSearchTabFavicon.setImageBitmap(tab.favicon)
            } else {
                binding.ivSearchTabFavicon.setImageResource(
                    if (tab.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe
                )
            }

            binding.ivSearchTabPin.visibility = if (tab.isPinned) View.VISIBLE else View.GONE
            binding.btnSearchTabPin.alpha = if (tab.isPinned) 1.0f else 0.45f

            binding.tabSearchRowRoot.setOnClickListener { onSelectTab(tab) }
            binding.btnSearchTabPin.setOnClickListener { onTogglePin(tab) }
            binding.btnSearchTabClose.setOnClickListener { onCloseTab(tab) }
            binding.tabSearchRowRoot.setOnLongClickListener {
                onContextMenu(tab, binding.tabSearchRowRoot)
                true
            }
            binding.tabSearchRowRoot.setOnGenericMotionListener { _, event ->
                if (event.action == MotionEvent.ACTION_BUTTON_PRESS &&
                    event.isButtonPressed(MotionEvent.BUTTON_SECONDARY)
                ) {
                    onContextMenu(tab, binding.tabSearchRowRoot)
                    true
                } else {
                    false
                }
            }

            // Accessibility: contentDescription for TalkBack
            val tabLabel = buildString {
                if (tab.isPrivate) append("Tab pribadi. ")
                else append("Tab. ")
                append(tab.title.ifBlank { "Tanpa judul" })
                append(". ${tab.url.ifBlank { "about:blank" }}")
                if (tab.isPinned) append(", disematkan")
                if (isActive) append(", aktif")
                if (tab.isHibernated) append(", ditidurkan")
            }
            binding.tabSearchRowRoot.contentDescription = tabLabel
            binding.tabSearchRowRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
            binding.tabSearchRowRoot.apply { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) setScreenReaderFocusable(true) }

            binding.ivSearchTabFavicon.contentDescription = "Ikon situs ${tab.title.ifBlank { "tab" }}"
            binding.ivSearchTabFavicon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnSearchTabPin.contentDescription = if (tab.isPinned) {
                "Batalkan semat tab ${tab.title.ifBlank { "ini" }}"
            } else {
                "Sematkan tab ${tab.title.ifBlank { "ini" }}"
            }
            binding.btnSearchTabPin.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnSearchTabClose.contentDescription = "Tutup tab ${tab.title.ifBlank { "ini" }}"
            binding.btnSearchTabClose.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
        }
    }
}
