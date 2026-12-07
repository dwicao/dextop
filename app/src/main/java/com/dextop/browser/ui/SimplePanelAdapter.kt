package com.dextop.browser.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.databinding.ItemListRowBinding

data class PanelRow(
    val id: String,
    val title: String,
    val subtitle: String,
    val payloadUrl: String,
    val deletable: Boolean = false
)

class SimplePanelAdapter(
    private var rows: List<PanelRow>,
    private val onClick: (PanelRow) -> Unit,
    private val onDelete: ((PanelRow) -> Unit)? = null
) : RecyclerView.Adapter<SimplePanelAdapter.RowViewHolder>() {

    fun updateRows(newRows: List<PanelRow>) {
        rows = newRows
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RowViewHolder {
        val binding = ItemListRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RowViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RowViewHolder, position: Int) {
        holder.bind(rows[position])
    }

    override fun getItemCount(): Int = rows.size

    inner class RowViewHolder(private val binding: ItemListRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(row: PanelRow) {
            binding.tvRowTitle.text = row.title
            binding.tvRowSubtitle.text = row.subtitle
            binding.root.setOnClickListener { onClick(row) }
            if (row.deletable && onDelete != null) {
                binding.btnRowDelete.visibility = View.VISIBLE
                binding.btnRowDelete.setOnClickListener { onDelete.invoke(row) }
            } else {
                binding.btnRowDelete.visibility = View.GONE
            }

            // Accessibility: contentDescription for TalkBack
            val rowLabel = buildString {
                append(row.title.ifBlank { row.subtitle })
                append(". ")
                append(row.subtitle)
                if (row.deletable) append(", dapat dihapus")
            }
            binding.root.contentDescription = rowLabel
            binding.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
            binding.root.apply { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) setScreenReaderFocusable(true) }

            binding.btnRowDelete.contentDescription = "Hapus ${row.title.ifBlank { row.subtitle }}"
            binding.btnRowDelete.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
        }
    }
}
