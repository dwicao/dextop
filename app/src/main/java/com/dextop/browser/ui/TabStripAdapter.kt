package com.dextop.browser.ui

import android.graphics.Bitmap
import android.os.SystemClock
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
import java.util.Collections
import kotlin.math.abs
import kotlin.math.roundToInt

class TabStripAdapter(
    private val onSelectTab: (String) -> Unit,
    private val onCloseTab: (String) -> Unit,
    private val onTabContextMenu: (tabId: String, anchor: View) -> Unit,
    private val onRequestDragStart: (RecyclerView.ViewHolder) -> Unit = {}
) : ListAdapter<TabStripAdapter.TabUiItem, TabStripAdapter.TabViewHolder>(DIFF_CALLBACK) {

    // --- Drag-to-reorder state -------------------------------------------------
    // While a drag is active the adapter renders a local shadow list that
    // ItemTouchHelper mutates directly (swap + notifyItemMoved). Incoming
    // submitList calls (StateFlow emissions from page loads etc.) are buffered
    // so the AsyncListDiffer cannot fight the drag, then flushed on drop;
    // TabManager then applies the dropped order as the source of truth.
    private var dragList: MutableList<TabUiItem>? = null
    private var pendingSubmitDuringDrag: List<TabUiItem>? = null
    private var pendingCommitCallbackDuringDrag: Runnable? = null

    var isDragging: Boolean = false
        private set

    private fun itemAt(position: Int): TabUiItem? =
        dragList?.getOrNull(position) ?: runCatching { getItem(position) }.getOrNull()

    override fun getItemCount(): Int = dragList?.size ?: super.getItemCount()

    override fun submitList(list: List<TabUiItem>?) {
        if (dragList != null) {
            pendingSubmitDuringDrag = list
            pendingCommitCallbackDuringDrag = null
            return
        }
        super.submitList(list)
    }

    override fun submitList(list: List<TabUiItem>?, commitCallback: Runnable?) {
        if (dragList != null) {
            pendingSubmitDuringDrag = list
            pendingCommitCallbackDuringDrag = commitCallback
            return
        }
        super.submitList(list, commitCallback)
    }

    fun beginDragSession() {
        if (dragList == null) {
            dragList = currentList.toMutableList()
        }
        isDragging = true
    }

    fun swapDuringDrag(fromPosition: Int, toPosition: Int): Boolean {
        val list = dragList ?: return false
        if (fromPosition !in list.indices || toPosition !in list.indices || fromPosition == toPosition) {
            return false
        }
        Collections.swap(list, fromPosition, toPosition)
        notifyItemMoved(fromPosition, toPosition)
        return true
    }

    /** Ends the drag session and returns the dropped tab-id order. */
    fun endDragSession(): List<String> {
        val ids = dragList?.map { it.id }.orEmpty()
        val pending = pendingSubmitDuringDrag
        val pendingCallback = pendingCommitCallbackDuringDrag
        dragList = null
        pendingSubmitDuringDrag = null
        pendingCommitCallbackDuringDrag = null
        isDragging = false
        if (pending != null) {
            super.submitList(pending, pendingCallback)
        }
        return ids
    }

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
        itemAt(position)?.let { holder.bind(it) }
    }

    inner class TabViewHolder(private val binding: ItemTabBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val density: Float = binding.root.resources.displayMetrics.density

        // Long-press drag state (see touch listener below).
        private var touchDownX = 0f
        private var touchDownTimeMs = 0L
        private var touchToolType = MotionEvent.TOOL_TYPE_FINGER
        private var touchActive = false
        private var dragStarted = false
        private var longPressFired = false

        /**
         * Resolves the tab id for this holder. Falls back to the bind-time tag
         * when the adapter position is temporarily NO_POSITION (e.g. right
         * after resume/layout), so a tap then is not silently dropped.
         */
        private fun resolveTabId(): String? {
            val pos = bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                itemAt(pos)?.let { return it.id }
            }
            return binding.tabItemRoot.tag as? String
        }

        private fun resolveCloseTabId(): String? {
            val pos = bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                itemAt(pos)?.let { return it.id }
            }
            return binding.btnCloseTab.tag as? String
        }

        init {
            val slopPx = (10 * density).roundToInt()
            binding.tabItemRoot.setOnClickListener {
                if (isDragging || dragStarted) return@setOnClickListener
                resolveTabId()?.let(onSelectTab)
            }
            binding.btnCloseTab.setOnClickListener {
                if (isDragging) return@setOnClickListener
                val tabId = resolveCloseTabId() ?: return@setOnClickListener
                val pos = bindingAdapterPosition
                val pinned = if (pos != RecyclerView.NO_POSITION) {
                    itemAt(pos)?.isPinned == true
                } else {
                    false
                }
                if (!pinned) {
                    onCloseTab(tabId)
                }
            }
            binding.tabItemRoot.setOnLongClickListener {
                if (dragStarted) return@setOnLongClickListener true
                if (!touchActive) {
                    // Accessibility long-click without a touch stream: open
                    // the context menu immediately.
                    val tabId = resolveTabId() ?: return@setOnLongClickListener false
                    onTabContextMenu(tabId, binding.tabItemRoot)
                    return@setOnLongClickListener true
                }
                // Touch long-press: only arm it here. If the finger/mouse now
                // moves, the touch listener starts a drag instead; the menu
                // opens on release when no drag happened.
                longPressFired = true
                true
            }
            // Hold-then-move starts a drag-reorder; a stationary long hold
            // released in place still opens the context menu. Mouse/stylus
            // drags (DeX) need no hold time — a moved press is explicit intent.
            binding.tabItemRoot.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        touchDownX = event.rawX
                        touchDownTimeMs = SystemClock.uptimeMillis()
                        touchToolType = event.getToolType(event.actionIndex)
                        touchActive = true
                        dragStarted = false
                        longPressFired = false
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (dragStarted || isDragging) {
                            dragStarted = true
                            true
                        } else {
                            val heldMs = SystemClock.uptimeMillis() - touchDownTimeMs
                            val holdReady =
                                touchToolType == MotionEvent.TOOL_TYPE_MOUSE ||
                                    touchToolType == MotionEvent.TOOL_TYPE_STYLUS ||
                                    heldMs >= LONG_PRESS_DRAG_MS
                            if (holdReady && abs(event.rawX - touchDownX) > slopPx) {
                                dragStarted = true
                                onRequestDragStart(this@TabViewHolder)
                                true
                            } else {
                                false
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val wasDrag = dragStarted
                        val heldMs = SystemClock.uptimeMillis() - touchDownTimeMs
                        val movedLittle = abs(event.rawX - touchDownX) <= slopPx
                        val wasLongPress = longPressFired || heldMs >= LONG_PRESS_MENU_MS
                        val isUp = event.actionMasked == MotionEvent.ACTION_UP
                        val tabId = resolveTabId()
                        dragStarted = false
                        touchActive = false
                        longPressFired = false
                        if (!wasDrag && isUp && wasLongPress && movedLittle) {
                            if (tabId != null) {
                                onTabContextMenu(tabId, binding.tabItemRoot)
                            }
                            true
                        } else {
                            wasDrag
                        }
                    }
                    else -> dragStarted
                }
            }
            // Desktop mouse middle-click closes unpinned tab; right-click opens tab context menu
            binding.tabItemRoot.setOnGenericMotionListener { _, event ->
                if (event.action != MotionEvent.ACTION_BUTTON_PRESS) return@setOnGenericMotionListener false
                val pos = bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnGenericMotionListener false
                val tab = itemAt(pos) ?: return@setOnGenericMotionListener false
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
            // Bind-time tags: click fallback when bindingAdapterPosition is
            // transiently NO_POSITION (resume/layout races).
            binding.tabItemRoot.tag = item.id
            binding.btnCloseTab.tag = item.id

            // Pinned tabs are favicon-only (Chrome-style): 40dp wide, no title,
            // no pin/close affordances. The pinned state stays in the a11y
            // label and the context menu.
            val targetWidth = ((if (item.isPinned) 40 else 172) * density).roundToInt()
            if (binding.tabItemRoot.layoutParams.width != targetWidth) {
                binding.tabItemRoot.layoutParams = binding.tabItemRoot.layoutParams.apply {
                    width = targetWidth
                }
            }
            val startPadPx = ((if (item.isPinned) 12 else 8) * density).roundToInt()
            if (binding.tabItemRoot.paddingStart != startPadPx) {
                binding.tabItemRoot.setPaddingRelative(
                    startPadPx,
                    binding.tabItemRoot.paddingTop,
                    binding.tabItemRoot.paddingEnd,
                    binding.tabItemRoot.paddingBottom
                )
            }
            binding.tvTabTitle.visibility = if (item.isPinned) View.GONE else View.VISIBLE
            binding.ivTabPin.visibility = View.GONE

            val displayTitle = when {
                item.hasCrashed -> "⚠ ${item.title}"
                item.isMuted -> "🔇 ${item.title}"
                item.isMediaPlaying -> "🔊 ${item.title}"
                else -> item.title
            }
            binding.tvTabTitle.text = displayTitle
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
        /** Hold this long (then move) with touch/stylus to start a tab drag. */
        const val LONG_PRESS_DRAG_MS = 200L

        /** Stationary hold at least this long, released in place, opens the context menu. */
        const val LONG_PRESS_MENU_MS = 450L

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
