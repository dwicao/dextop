package com.dextop.browser.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.R
import com.dextop.browser.databinding.ItemTabBinding
import com.dextop.browser.tabs.BrowserTab
import kotlin.math.roundToInt

class TabStripAdapter(
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onTabContextMenu: (tabId: String, anchor: View) -> Unit
) : ListAdapter<TabStripAdapter.TabUiItem, TabStripAdapter.TabViewHolder>(DIFF_CALLBACK) {

    data class TabUiItem(
        val id: String,
        val title: String,
        val favicon: Bitmap?,
        val isPrivate: Boolean,
        val isPinned: Boolean,
        val isActive: Boolean,
        val isHibernated: Boolean = false,
        val isMediaPlaying: Boolean = false,
        val isMuted: Boolean = false,
        val hasCrashed: Boolean = false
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

        private val density: Float = binding.root.resources.displayMetrics.density

        init {
            binding.tabItemRoot.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onSelectTab(getItem(pos).id)
                }
            }
            binding.btnCloseTab.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    val tab = getItem(pos)
                    if (!tab.isPinned) {
                        onCloseTab(tab.id)
                    }
                }
            }
            binding.tabItemRoot.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onTabContextMenu(getItem(pos).id, binding.tabItemRoot)
                    true
                } else {
                    false
                }
            }
            // Desktop mouse middle-click closes unpinned tab; right-click opens tab context menu
            binding.tabItemRoot.setOnGenericMotionListener { _, event ->
                if (event.action != MotionEvent.ACTION_BUTTON_PRESS) return@setOnGenericMotionListener false
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnGenericMotionListener false
                val tab = getItem(pos)
                when {
                    event.isButtonPressed(MotionEvent.BUTTON_TERTIARY) -> {
                        if (!tab.isPinned) {
                            onCloseTab(tab.id)
                        }
                        true
                    }
                    event.isButtonPressed(MotionEvent.BUTTON_SECONDARY) -> {
                        onTabContextMenu(tab.id, binding.tabItemRoot)
                        true
                    }
                    else -> false
                }
            }
        }

        fun bind(item: TabUiItem) {
            val targetWidth = ((if (item.isPinned) 124 else 172) * density).roundToInt()
            if (binding.tabItemRoot.layoutParams.width != targetWidth) {
                binding.tabItemRoot.layoutParams = binding.tabItemRoot.layoutParams.apply {
                    width = targetWidth
                }
            }

            val displayTitle = when {
                item.hasCrashed -> "⚠ ${item.title}"
                item.isMuted -> "🔇 ${item.title}"
                item.isMediaPlaying -> "🔊 ${item.title}"
                else -> item.title
            }
            binding.tvTabTitle.text = displayTitle
            binding.ivTabPin.visibility = if (item.isPinned) View.VISIBLE else View.GONE
            binding.btnCloseTab.visibility = if (item.isPinned) View.GONE else View.VISIBLE

            binding.ivTabIcon.imageTintList = null
            binding.ivTabIcon.alpha = if (item.isHibernated) 0.5f else 1.0f
            if (item.favicon != null) {
                binding.ivTabIcon.setImageBitmap(item.favicon)
            } else {
                binding.ivTabIcon.setImageResource(
                    if (item.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe
                )
            }

            binding.tabItemRoot.setBackgroundResource(
                when {
                    item.isActive && item.isPrivate -> R.drawable.bg_tab_active_private
                    item.isActive -> R.drawable.bg_tab_active
                    else -> R.drawable.bg_tab_inactive
                }
            )

            binding.tvTabTitle.alpha = when {
                item.isHibernated -> 0.52f
                item.isActive -> 1.0f
                else -> 0.78f
            }
            binding.btnCloseTab.alpha = if (item.isActive) 1.0f else 0.7f

            // Accessibility: contentDescription for TalkBack
            val tabLabel = buildString {
                if (item.isPrivate) append("Tab pribadi. ")
                else append("Tab. ")
                append(item.title.ifBlank { "Tanpa judul" })
                if (item.isPinned) append(", disematkan")
                if (item.isActive) append(", aktif")
                if (item.isHibernated) append(", ditidurkan")
                if (item.isMediaPlaying) append(", memutar media")
                if (item.isMuted) insert(0, "Dimatikan suara. ")
                if (item.hasCrashed) append(", mengalami crash")
            }
            binding.tabItemRoot.contentDescription = tabLabel
            binding.tabItemRoot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
            binding.tabItemRoot.apply { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) setScreenReaderFocusable(true) }

            binding.ivTabIcon.contentDescription = "Ikon situs ${item.title.ifBlank { "tab" }}"
            binding.ivTabIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnCloseTab.contentDescription = if (item.isPinned) {
                "Tab disematkan, tidak dapat ditutup"
            } else {
                "Tutup tab ${item.title.ifBlank { "ini" }}"
            }
            binding.btnCloseTab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.ivTabPin.contentDescription = if (item.isPinned) {
                "Batalkan semat tab"
            } else {
                "Sematkan tab"
            }
            binding.ivTabPin.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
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
                    isPinned = it.isPinned,
                    isActive = it.id == activeTabId,
                    isHibernated = it.isHibernated,
                    isMediaPlaying = it.isMediaPlaying,
                    isMuted = it.isMuted,
                    hasCrashed = it.hasCrashed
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
