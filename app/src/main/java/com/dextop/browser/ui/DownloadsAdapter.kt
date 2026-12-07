package com.dextop.browser.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.data.DownloadRangePlanner
import com.dextop.browser.data.DownloadRecord
import com.dextop.browser.data.DownloadStatus
import com.dextop.browser.databinding.ItemDownloadRowBinding

class DownloadsAdapter(
    private var items: List<DownloadRecord>,
    private val onPrimaryAction: (DownloadRecord) -> Unit,
    private val onRemove: (DownloadRecord) -> Unit
) : RecyclerView.Adapter<DownloadsAdapter.DownloadViewHolder>() {

    fun updateItems(newItems: List<DownloadRecord>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadViewHolder {
        val binding = ItemDownloadRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DownloadViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DownloadViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class DownloadViewHolder(private val binding: ItemDownloadRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DownloadRecord) {
            binding.tvDownloadName.text = item.filename

            val sizeText = if (item.totalBytes > 0L) {
                "${DownloadRangePlanner.formatBytes(item.downloadedBytes)} / ${DownloadRangePlanner.formatBytes(item.totalBytes)} (${item.progressPercent}%)"
            } else {
                DownloadRangePlanner.formatBytes(item.downloadedBytes)
            }

            val threadsLabel = if (item.supportsRange && item.connections > 1) {
                "${item.connections} connections"
            } else {
                "1 connection"
            }

            val subtitle = when (item.status) {
                DownloadStatus.QUEUED -> "Starting… • $threadsLabel"
                DownloadStatus.RUNNING -> {
                    val speed = DownloadRangePlanner.formatSpeed(item.speedBytesPerSec)
                    val remaining = (item.totalBytes - item.downloadedBytes).coerceAtLeast(0L)
                    val eta = DownloadRangePlanner.formatEta(remaining, item.speedBytesPerSec)
                    listOfNotNull(
                        sizeText,
                        threadsLabel,
                        speed.takeIf { it.isNotEmpty() },
                        eta.takeIf { it.isNotEmpty() }?.let { "ETA $it" }
                    ).joinToString(" • ")
                }
                DownloadStatus.PAUSED -> "Paused • $sizeText • $threadsLabel"
                DownloadStatus.COMPLETED -> "Completed • ${DownloadRangePlanner.formatBytes(item.totalBytes.coerceAtLeast(item.downloadedBytes))}"
                DownloadStatus.FAILED -> "Failed: ${item.errorMessage.ifBlank { "Network error" }} • $sizeText"
                DownloadStatus.CANCELED -> "Canceled"
            }
            binding.tvDownloadMeta.text = subtitle

            when (item.status) {
                DownloadStatus.QUEUED -> {
                    binding.pbDownloadProgress.visibility = View.VISIBLE
                    binding.pbDownloadProgress.isIndeterminate = true
                    binding.btnDownloadPrimary.text = "Pause"
                }
                DownloadStatus.RUNNING -> {
                    binding.pbDownloadProgress.visibility = View.VISIBLE
                    binding.pbDownloadProgress.isIndeterminate = item.totalBytes <= 0L
                    binding.pbDownloadProgress.progress = item.progressPercent
                    binding.btnDownloadPrimary.text = "Pause"
                }
                DownloadStatus.PAUSED -> {
                    binding.pbDownloadProgress.visibility = View.VISIBLE
                    binding.pbDownloadProgress.isIndeterminate = false
                    binding.pbDownloadProgress.progress = item.progressPercent
                    binding.btnDownloadPrimary.text = "Resume"
                }
                DownloadStatus.FAILED -> {
                    binding.pbDownloadProgress.visibility = View.VISIBLE
                    binding.pbDownloadProgress.isIndeterminate = false
                    binding.pbDownloadProgress.progress = item.progressPercent
                    binding.btnDownloadPrimary.text = "Retry"
                }
                DownloadStatus.COMPLETED -> {
                    binding.pbDownloadProgress.visibility = View.GONE
                    binding.btnDownloadPrimary.text = "Open"
                }
                DownloadStatus.CANCELED -> {
                    binding.pbDownloadProgress.visibility = View.GONE
                    binding.btnDownloadPrimary.text = "Retry"
                }
            }

            binding.btnDownloadPrimary.setOnClickListener { onPrimaryAction(item) }
            binding.btnDownloadRemove.setOnClickListener { onRemove(item) }

            // Accessibility: contentDescription for TalkBack
            val statusLabel = when (item.status) {
                DownloadStatus.QUEUED -> "Antrean"
                DownloadStatus.RUNNING -> "Sedang diunduh"
                DownloadStatus.PAUSED -> "Dijeda"
                DownloadStatus.COMPLETED -> "Selesai"
                DownloadStatus.FAILED -> "Gagal: ${item.errorMessage.ifBlank { "Kesalahan jaringan" }}"
                DownloadStatus.CANCELED -> "Dibatalkan"
            }
            val downloadLabel = buildString {
                append("Unduhan ${item.filename}. ")
                append(statusLabel)
                append(". $sizeText")
            }
            binding.root.contentDescription = downloadLabel
            binding.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
            binding.root.apply { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) setScreenReaderFocusable(true) }

            binding.btnDownloadPrimary.contentDescription = when (item.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> "Jeda unduhan ${item.filename}"
                DownloadStatus.PAUSED -> "Lanjutkan unduhan ${item.filename}"
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> "Coba lagi unduhan ${item.filename}"
                DownloadStatus.COMPLETED -> "Buka unduhan ${item.filename}"
            }
            binding.btnDownloadPrimary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnDownloadRemove.contentDescription = "Hapus unduhan ${item.filename}"
            binding.btnDownloadRemove.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
        }
    }
}
