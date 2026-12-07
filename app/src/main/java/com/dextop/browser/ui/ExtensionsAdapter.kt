package com.dextop.browser.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.dextop.browser.R
import com.dextop.browser.databinding.ItemExtensionRowBinding
import org.mozilla.geckoview.WebExtension

class ExtensionsAdapter(
    private var items: List<WebExtension>,
    private var actions: Map<String, WebExtension.Action>,
    private val onToggleEnabled: (WebExtension, Boolean) -> Unit,
    private val onTogglePrivate: (WebExtension, Boolean) -> Unit,
    private val onOpenAction: (WebExtension) -> Unit,
    private val onOpenOptions: (WebExtension) -> Unit,
    private val onUninstall: (WebExtension) -> Unit
) : RecyclerView.Adapter<ExtensionsAdapter.ExtViewHolder>() {

    fun update(newItems: List<WebExtension>, newActions: Map<String, WebExtension.Action>) {
        items = newItems
        actions = newActions
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ExtViewHolder {
        val binding = ItemExtensionRowBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ExtViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ExtViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ExtViewHolder(private val binding: ItemExtensionRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(ext: WebExtension) {
            val meta = ext.metaData
            val title = meta?.name?.takeIf { it.isNotBlank() } ?: ext.id
            val version = meta?.version?.takeIf { it.isNotBlank() }?.let { "v$it" }.orEmpty()
            val desc = meta?.description?.takeIf { it.isNotBlank() } ?: ext.id

            binding.tvExtName.text = listOf(title, version).filter { it.isNotBlank() }.joinToString(" ")
            binding.tvExtDesc.text = desc

            binding.ivExtIcon.setImageResource(R.drawable.ic_extension)
            meta?.icon?.getBitmap(96)?.accept(
                { bmp ->
                    if (bmp != null) {
                        binding.ivExtIcon.setImageBitmap(bmp)
                        binding.ivExtIcon.imageTintList = null
                    }
                },
                { _ -> }
            )

            binding.switchExtEnabled.setOnCheckedChangeListener(null)
            binding.switchExtEnabled.isChecked = meta?.enabled ?: true
            binding.switchExtEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggleEnabled(ext, isChecked)
            }

            val allowedPrivate = meta?.allowedInPrivateBrowsing == true
            binding.btnExtPrivate.text = if (allowedPrivate) "Private: ON" else "Private: OFF"
            binding.btnExtPrivate.setOnClickListener {
                onTogglePrivate(ext, !allowedPrivate)
            }

            val hasOptions = !meta?.optionsPageUrl.isNullOrBlank()
            val isEnabled = meta?.enabled != false
            binding.btnExtOpen.visibility = if (isEnabled) View.VISIBLE else View.GONE
            binding.btnExtOpen.setOnClickListener {
                onOpenAction(ext)
            }
            binding.btnExtOptions.visibility = if (isEnabled) View.VISIBLE else View.GONE
            binding.btnExtOptions.text = if (hasOptions) "Dashboard" else "Settings"
            binding.btnExtOptions.setOnClickListener {
                onOpenOptions(ext)
            }

            binding.root.setOnClickListener {
                if (isEnabled) {
                    onOpenAction(ext)
                }
            }

            binding.btnExtRemove.setOnClickListener {
                onUninstall(ext)
            }

            // Accessibility: contentDescription for TalkBack
            val enabledLabel = if (meta?.enabled != false) "diaktifkan" else "dimatikan"
            val privateLabel = if (allowedPrivate) "diizinkan di mode pribadi" else "tidak diizinkan di mode pribadi"
            val extLabel = buildString {
                append("Ekstensi $title. ")
                if (version.isNotEmpty()) append("$version. ")
                append("$desc. Status: $enabledLabel. $privateLabel.")
            }
            binding.root.contentDescription = extLabel
            binding.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
            binding.root.apply { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) setScreenReaderFocusable(true) }

            binding.ivExtIcon.contentDescription = "Ikon ekstensi $title"
            binding.ivExtIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.switchExtEnabled.contentDescription = if (meta?.enabled != false) {
                "Matikan ekstensi $title"
            } else {
                "Nyalakan ekstensi $title"
            }
            binding.switchExtEnabled.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnExtPrivate.contentDescription = if (allowedPrivate) {
                "Batalkan izin ekstensi $title di mode pribadi"
            } else {
                "Izinkan ekstensi $title di mode pribadi"
            }
            binding.btnExtPrivate.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnExtOpen.contentDescription = "Buka aksi ekstensi $title"
            binding.btnExtOpen.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnExtOptions.contentDescription = if (hasOptions) {
                "Buka dashboard ekstensi $title"
            } else {
                "Buka pengaturan ekstensi $title"
            }
            binding.btnExtOptions.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)

            binding.btnExtRemove.contentDescription = "Uninstall ekstensi $title"
            binding.btnExtRemove.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES)
        }
    }
}
